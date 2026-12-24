package com.neonmusic.net;

import com.neonmusic.NeonMusicClient;
import com.neonmusic.api.YandexMusicApi;
import com.neonmusic.api.model.LyricsData;
import com.neonmusic.api.model.TrackInfo;
import com.neonmusic.audio.MusicPlayerController;
import com.neonmusic.config.NeonMusicConfig;
import com.neonmusic.lyrics.WorldLyricsManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;

import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.StandardSocketOptions;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Global Update v1.3.1 — Rock-Solid Multiplayer Overhead Music Presence Manager!
 *
 * Uses PER-PLAYER dynamic MQTT subscriptions (neonmusic/v1/p/<lowercaseName>) based on players actually
 * standing in your current Minecraft world (mc.level.players()), PLUS topic-free multi-interface LAN
 * UDP multicast (239.255.77.88:44789 with IP_MULTICAST_LOOP enabled across every UP network adapter!).
 *
 * This completely eliminates LAN host-vs-guest / proxy-alias room hash mismatches — works identically
 * across:
 * 1) Two Minecraft windows on the SAME PC (Open to LAN / localhost / 192.168.x.x)
 * 2) Two PCs on LAN / Wi-Fi / Radmin VPN / ZeroTier
 * 3) Any online Minecraft server (vanilla, Paper, Fabric, FunTime, Hypixel, etc.) — ZERO server mod needed!
 */
public class MusicPresenceManager {
	public static final int LAN_PORT = 44789;
	public static final String LAN_MULTICAST_GROUP = "239.255.77.88";
	private static final String LAN_MAGIC_PREFIX = "NM1\n";
	private static final long REMOTE_EXPIRE_MS = 14_000L;
	private static final long HEARTBEAT_INTERVAL_MS = 2_000L;
	private static final long MIN_PUBLISH_GAP_MS = 280L;

	public record RemotePlayerMusic(
		PresencePayload payload,
		long receivedAtMs
	) {
		public boolean isExpired(long nowMs) {
			return nowMs - receivedAtMs > REMOTE_EXPIRE_MS;
		}
	}

	private final MusicPlayerController controller;
	private final WorldLyricsManager lyricsManager;
	private final MqttPresenceClient mqtt;

	private final Map<String, RemotePlayerMusic> byUuid = new ConcurrentHashMap<>();
	private final Map<String, RemotePlayerMusic> byLowerName = new ConcurrentHashMap<>();
	private final Set<String> watchedPlayerNames = ConcurrentHashMap.newKeySet();
	private final Set<String> notifiedPlayersThisSession = ConcurrentHashMap.newKeySet();
	private final AtomicBoolean lanRunning = new AtomicBoolean(false);
	private final AtomicBoolean forcePublishNextTick = new AtomicBoolean(false);

	private volatile String localPlayerNormName = "";
	private volatile String selfPublishTopic = "";
	private volatile MulticastSocket lanSocket = null;
	private volatile Thread lanThread = null;

	// Change-detection for responsive low-bandwidth publishing
	private volatile long lastPublishMs = 0L;
	private volatile String lastPublishedTrackId = "";
	private volatile boolean lastPublishedPlaying = false;
	private volatile String lastPublishedLyric = "";
	private volatile long lastPublishedPosMs = -10_000L;
	private volatile boolean sentClearForDisabled = false;

	public MusicPresenceManager(MusicPlayerController controller, WorldLyricsManager lyricsManager) {
		this.controller = controller;
		this.lyricsManager = lyricsManager;
		this.mqtt = new MqttPresenceClient(
			buildBrokerList(controller.config()),
			this::handleIncomingBytes,
			() -> forcePublishNextTick.set(true)
		);
	}

	private static List<MqttPresenceClient.BrokerEndpoint> buildBrokerList(NeonMusicConfig cfg) {
		if (cfg != null && cfg.presenceRelayHost != null && !cfg.presenceRelayHost.isBlank()) {
			String raw = cfg.presenceRelayHost.trim();
			String host = raw;
			int port = 1883;
			boolean tls = false;
			if (host.startsWith("tls://") || host.startsWith("ssl://")) {
				tls = true;
				port = 8883;
				host = host.substring(6);
			} else if (host.startsWith("tcp://")) {
				host = host.substring(6);
			}
			int colon = host.lastIndexOf(':');
			if (colon > 0) {
				try {
					port = Integer.parseInt(host.substring(colon + 1));
					host = host.substring(0, colon);
				} catch (NumberFormatException ignored) {}
			}
			List<MqttPresenceClient.BrokerEndpoint> list = new ArrayList<>();
			list.add(new MqttPresenceClient.BrokerEndpoint(host, port, tls));
			list.addAll(MqttPresenceClient.DEFAULT_BROKERS);
			return list;
		}
		return MqttPresenceClient.DEFAULT_BROKERS;
	}

	// ==================== Lifecycle Hooks ====================

	public void onJoinWorld(Minecraft mc) {
		clearRemotePlayers();
		watchedPlayerNames.clear();
		notifiedPlayersThisSession.clear();
		mqtt.clearSubscriptions();
		this.lastPublishMs = 0L;
		this.sentClearForDisabled = false;
		this.forcePublishNextTick.set(true);

		if (mc != null && mc.player != null) {
			this.localPlayerNormName = sanitizePlayerKey(mc.player.getName().getString());
			this.selfPublishTopic = playerTopic(mc.player.getName().getString());
		}

		startLanListener();
		if (controller.config().overheadEnabled || controller.config().overheadShareMyMusic) {
			mqtt.start();
		}
	}

	public void onDisconnectWorld(Minecraft mc) {
		if (mc != null && mc.player != null && !selfPublishTopic.isBlank()) {
			publishClear(mc.player.getUUID().toString(), mc.player.getName().getString());
		}
		mqtt.disconnect();
		stopLanListener();
		clearRemotePlayers();
		watchedPlayerNames.clear();
		notifiedPlayersThisSession.clear();
		localPlayerNormName = "";
		selfPublishTopic = "";
	}

	public void shutdown() {
		mqtt.disconnect();
		stopLanListener();
		clearRemotePlayers();
		watchedPlayerNames.clear();
	}

	public void clearRemotePlayers() {
		byUuid.clear();
		byLowerName.clear();
	}

	public boolean isRelayConnected() {
		return mqtt.isConnected();
	}

	public boolean isLanActive() {
		return lanRunning.get();
	}

	public String getConnectedBrokerLabel() {
		return mqtt.getConnectedBrokerLabel();
	}

	public int getWatchedPlayerCount() {
		return watchedPlayerNames.size();
	}

	// ==================== Tick, Dynamic Player Subscriptions & Broadcast ====================

	public void tick(Minecraft mc) {
		long now = System.currentTimeMillis();
		pruneExpired(now);

		if (mc == null || mc.player == null || mc.level == null) return;
		NeonMusicConfig cfg = controller.config();

		String myUuid = mc.player.getUUID().toString();
		String myName = mc.player.getName().getString();
		String myNormName = sanitizePlayerKey(myName);
		localPlayerNormName = myNormName;
		selfPublishTopic = playerTopic(myName);

		boolean needNetwork = cfg.overheadEnabled || cfg.overheadShareMyMusic;
		if (!needNetwork) {
			if (!sentClearForDisabled) {
				publishClear(myUuid, myName);
				sentClearForDisabled = true;
			}
			if (mqtt.isConnected()) mqtt.disconnect();
			return;
		}

		// Ensure transports are running
		if (!lanRunning.get()) startLanListener();
		if (!mqtt.isConnected()) mqtt.start();

		// Dynamically watch ONLY players physically present in our current Minecraft world!
		if (cfg.overheadEnabled) {
			Set<String> presentNow = new HashSet<>();
			for (AbstractClientPlayer p : mc.level.players()) {
				if (p == null || p == mc.player) continue;
				String key = sanitizePlayerKey(p.getName().getString());
				if (!key.isBlank() && !key.equals(myNormName)) {
					presentNow.add(key);
				}
			}
			boolean newPlayerArrived = false;
			for (String key : presentNow) {
				if (watchedPlayerNames.add(key)) {
					mqtt.subscribe(playerTopic(key));
					newPlayerArrived = true;
					NeonMusicClient.LOGGER.info("NeonMusic watching nearby player '{}' on {}", key, playerTopic(key));
				}
			}
			for (String oldKey : List.copyOf(watchedPlayerNames)) {
				if (!presentNow.contains(oldKey)) {
					watchedPlayerNames.remove(oldKey);
					mqtt.unsubscribe(playerTopic(oldKey));
				}
			}
			if (newPlayerArrived) {
				// Immediately re-broadcast our track so the arriving player sees our overhead player in < 0.3s!
				forcePublishNextTick.set(true);
			}
		}

		if (!cfg.overheadShareMyMusic) {
			if (!sentClearForDisabled) {
				publishClear(myUuid, myName);
				sentClearForDisabled = true;
			}
			return;
		}
		sentClearForDisabled = false;

		PresencePayload payload = buildLocalPayload(myUuid, myName);
		boolean forced = forcePublishNextTick.getAndSet(false);
		boolean trackChanged = !payload.trackId().equals(lastPublishedTrackId);
		boolean playChanged = payload.playing() != lastPublishedPlaying;
		boolean lyricChanged = !payload.lyricLine().equals(lastPublishedLyric);
		boolean seekJumped = payload.hasTrack() && Math.abs(payload.positionMs() - (lastPublishedPosMs + (now - lastPublishMs))) > 2200L;
		boolean heartbeatDue = (now - lastPublishMs) >= HEARTBEAT_INTERVAL_MS;

		if (forced || trackChanged || playChanged || seekJumped || ((lyricChanged || heartbeatDue) && (now - lastPublishMs) >= MIN_PUBLISH_GAP_MS)) {
			if (!payload.hasTrack() && lastPublishedTrackId.isEmpty() && !trackChanged && !forced) {
				return;
			}
			lastPublishMs = now;
			lastPublishedTrackId = payload.trackId();
			lastPublishedPlaying = payload.playing();
			lastPublishedLyric = payload.lyricLine();
			lastPublishedPosMs = payload.positionMs();
			broadcastPayload(payload);
		}
	}

	/**
	 * Builds a live PresencePayload for the local player (used both for network broadcast AND for F5 self-view!).
	 */
	public PresencePayload buildLocalPayload(String uuid, String name) {
		TrackInfo track = controller.getCurrentTrack();
		if (track == null) {
			return PresencePayload.emptyClear(uuid, name);
		}
		boolean playing = controller.audio().isPlaying();
		long posMs = track.id().equals(controller.audio().getPlayingTrackId()) ? controller.audio().getPositionMs() : 0L;
		String lyricLine = resolveLocalLyricLine(track, posMs);
		String badge = resolveLocalBadge();
		float beat = playing ? controller.audio().getBeatEnergy() : 0.0f;

		return new PresencePayload(
			PresencePayload.PROTOCOL_VERSION,
			uuid,
			name,
			YandexMusicApi.stripAlbumId(track.id()),
			track.albumId() == null ? "" : track.albumId(),
			track.title(),
			track.artistsDisplay(),
			track.coverUri() == null ? "" : track.coverUri(),
			track.durationMs(),
			posMs,
			playing,
			System.currentTimeMillis(),
			lyricLine,
			badge,
			beat
		);
	}

	private String resolveLocalLyricLine(TrackInfo track, long posMs) {
		if (!controller.config().overheadShowLyrics) return "";
		LyricsData lyr = controller.getCurrentLyrics();
		if (lyr == null || lyr.isEmpty()) return "";
		if (!YandexMusicApi.stripAlbumId(track.id()).equals(lyr.trackId())) return "";
		if (!lyr.synced() && !controller.config().lyrics3dIncludeUnsynced) return "";
		long syncPos = posMs + controller.config().getEffectiveLyricOffsetMs(track.id());
		int idx = lyr.findActiveLineIndex(syncPos);
		if (idx < 0 || idx >= lyr.lines().size()) return "";
		return lyr.lines().get(idx).text();
	}

	private String resolveLocalBadge() {
		var custom = lyricsManager != null ? lyricsManager.getActiveCustomTheme() : null;
		if (custom != null) return custom.displayBadge();
		var special = lyricsManager != null ? lyricsManager.getActiveTheme() : null;
		if (special != null && !special.displayBadge().isBlank()) return special.displayBadge();
		if (controller.isWaveMode()) return "Моя волна";
		return "";
	}

	private void publishClear(String uuid, String name) {
		broadcastPayload(PresencePayload.emptyClear(uuid, name));
	}

	private void broadcastPayload(PresencePayload payload) {
		if (payload == null) return;
		byte[] jsonBytes = payload.toJson().getBytes(StandardCharsets.UTF_8);
		String topic = !selfPublishTopic.isBlank() ? selfPublishTopic : playerTopic(payload.name());
		if (!topic.isBlank()) {
			mqtt.publish(topic, jsonBytes);
		}
		sendLanMulticast(jsonBytes);
	}

	// ==================== Incoming Presence Lookup ====================

	public void ingestPayload(PresencePayload payload, long nowMs) {
		if (payload == null || payload.uuid().isBlank()) return;
		String normUuid = payload.uuid().toLowerCase(Locale.ROOT);
		String normName = sanitizePlayerKey(payload.name());
		if (!payload.hasTrack()) {
			byUuid.remove(normUuid);
			if (!normName.isBlank()) byLowerName.remove(normName);
			return;
		}
		boolean firstSeen = !byLowerName.containsKey(normName);
		RemotePlayerMusic rec = new RemotePlayerMusic(payload, nowMs);
		byUuid.put(normUuid, rec);
		if (!normName.isBlank()) {
			byLowerName.put(normName, rec);
		}
		if (firstSeen) {
			NeonMusicClient.LOGGER.info("NeonMusic received live music from '{}': {} - {}", payload.name(), payload.title(), payload.artist());
			if (!normName.isBlank()
				&& !normName.equals(localPlayerNormName)
				&& controller.config().overheadEnabled
				&& controller.config().overheadJoinToasts
				&& notifiedPlayersThisSession.add(normName)) {
				controller.notifyToast("♪ " + payload.name() + " слушает «" + payload.title() + "» — /nm listen " + payload.name());
			}
		}
	}

	/**
	 * Looks up a nearby player's live music state by UUID first, falling back to sanitized lowercase username
	 * so it works identically on licensed Mojang servers AND offline/TLauncher/LAN worlds!
	 */
	public RemotePlayerMusic getPlayerMusic(UUID uuid, String playerName) {
		long now = System.currentTimeMillis();
		if (uuid != null) {
			RemotePlayerMusic r = byUuid.get(uuid.toString().toLowerCase(Locale.ROOT));
			if (r != null && !r.isExpired(now)) return r;
		}
		if (playerName != null && !playerName.isBlank()) {
			RemotePlayerMusic r = byLowerName.get(sanitizePlayerKey(playerName));
			if (r != null && !r.isExpired(now)) return r;
		}
		return null;
	}

	public List<RemotePlayerMusic> getActiveRemotePlayers(UUID excludeSelf, String excludeName) {
		long now = System.currentTimeMillis();
		String selfUuid = excludeSelf != null ? excludeSelf.toString().toLowerCase(Locale.ROOT) : "";
		String selfName = excludeName != null ? sanitizePlayerKey(excludeName) : "";
		List<RemotePlayerMusic> out = new ArrayList<>();
		for (var e : byLowerName.entrySet()) {
			if (!selfName.isBlank() && e.getKey().equals(selfName)) continue;
			RemotePlayerMusic r = e.getValue();
			if (!selfUuid.isBlank() && r.payload().uuid().equalsIgnoreCase(selfUuid)) continue;
			if (!r.isExpired(now) && r.payload().hasTrack()) {
				out.add(r);
			}
		}
		return out;
	}

	public void pruneExpired(long nowMs) {
		byUuid.entrySet().removeIf(e -> e.getValue().isExpired(nowMs));
		byLowerName.entrySet().removeIf(e -> e.getValue().isExpired(nowMs));
	}

	/**
	 * "Listen Together" (/nm listen <player>): starts playing the exact Yandex track another
	 * NeonMusic player is listening to, seeking directly to their live interpolated timestamp!
	 */
	public void listenAlongWithPlayer(String targetName) {
		if (targetName == null || targetName.isBlank()) {
			controller.notifyToast("Укажите ник игрока: /nm listen <ник>");
			return;
		}
		if (!controller.isLoggedIn()) {
			controller.notifyToast("Сначала войдите в Яндекс Музыку ([M])");
			return;
		}
		RemotePlayerMusic target = getPlayerMusic(null, targetName.trim());
		if (target == null || !target.payload().hasTrack()) {
			controller.notifyToast("У игрока «" + targetName + "» сейчас не играет трек в NeonMusic");
			return;
		}
		PresencePayload p = target.payload();
		long targetSeekMs = p.estimatedPositionMs(System.currentTimeMillis());
		controller.notifyToast("Подключаемся к " + p.name() + ": " + p.title());
		controller.playTrackByIdAtPositionAsync(p.trackId(), targetSeekMs, "С " + p.name());
	}

	/**
	 * 1-Click "Listen Along" helper: tunes directly into the first active nearby NeonMusic player!
	 */
	public boolean listenAlongWithFirstNearbyPlayer(UUID selfUuid, String selfName) {
		List<RemotePlayerMusic> remotes = getActiveRemotePlayers(selfUuid, selfName);
		if (remotes.isEmpty()) {
			controller.notifyToast("Рядом пока нет игроков с включённой музыкой NeonMusic");
			return false;
		}
		RemotePlayerMusic target = remotes.get(0);
		listenAlongWithPlayer(target.payload().name());
		return true;
	}

	private void handleIncomingBytes(String topic, byte[] data) {
		if (data == null || data.length == 0 || data.length > 2048) return;
		String json = new String(data, StandardCharsets.UTF_8);
		PresencePayload p = PresencePayload.fromJson(json);
		if (p != null) {
			ingestPayload(p, System.currentTimeMillis());
		}
	}

	// ==================== Topic-Free Multi-Interface LAN Multicast ====================

	private void startLanListener() {
		if (!lanRunning.compareAndSet(false, true)) return;
		Thread t = new Thread(() -> {
			try {
				MulticastSocket sock = new MulticastSocket(null);
				sock.setReuseAddress(true);
				sock.bind(new InetSocketAddress(LAN_PORT));
				sock.setSoTimeout(2000);
				try {
					sock.setOption(StandardSocketOptions.IP_MULTICAST_LOOP, true);
				} catch (Exception ignored) {}

				InetAddress group = InetAddress.getByName(LAN_MULTICAST_GROUP);
				InetSocketAddress groupAddr = new InetSocketAddress(group, LAN_PORT);
				int joined = 0;
				try {
					Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
					while (ifaces != null && ifaces.hasMoreElements()) {
						NetworkInterface ni = ifaces.nextElement();
						try {
							if (!ni.isUp() || !ni.supportsMulticast()) continue;
							sock.joinGroup(groupAddr, ni);
							joined++;
						} catch (Exception ignored) {
						}
					}
				} catch (Exception ignored) {
				}
				if (joined == 0) {
					try { sock.joinGroup(groupAddr, null); } catch (Exception ignored) {}
				}

				this.lanSocket = sock;
				byte[] buf = new byte[2200];
				while (lanRunning.get() && !sock.isClosed()) {
					try {
						DatagramPacket pkt = new DatagramPacket(buf, buf.length);
						sock.receive(pkt);
						String raw = new String(pkt.getData(), pkt.getOffset(), pkt.getLength(), StandardCharsets.UTF_8);
						if (!raw.startsWith(LAN_MAGIC_PREFIX)) continue;
						PresencePayload p = PresencePayload.fromJson(raw.substring(LAN_MAGIC_PREFIX.length()));
						if (p != null) {
							ingestPayload(p, System.currentTimeMillis());
						}
					} catch (java.net.SocketTimeoutException ignored) {
					} catch (Exception e) {
						if (!lanRunning.get()) break;
					}
				}
			} catch (Exception e) {
				NeonMusicClient.LOGGER.info("NeonMusic LAN multicast unavailable: {}", e.getMessage());
			} finally {
				lanRunning.set(false);
				closeLanSocket();
			}
		}, "NeonMusic-PresenceLAN");
		t.setDaemon(true);
		this.lanThread = t;
		t.start();
	}

	private void sendLanMulticast(byte[] jsonBytes) {
		if (!lanRunning.get()) return;
		try {
			byte[] frame = (LAN_MAGIC_PREFIX + new String(jsonBytes, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
			if (frame.length > 2100) return;
			InetAddress group = InetAddress.getByName(LAN_MULTICAST_GROUP);
			try (MulticastSocket ms = new MulticastSocket()) {
				ms.setTimeToLive(2);
				try { ms.setOption(StandardSocketOptions.IP_MULTICAST_LOOP, true); } catch (Exception ignored) {}
				int sent = 0;
				Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
				while (ifaces != null && ifaces.hasMoreElements()) {
					NetworkInterface ni = ifaces.nextElement();
					try {
						if (!ni.isUp() || !ni.supportsMulticast()) continue;
						ms.setOption(StandardSocketOptions.IP_MULTICAST_IF, ni);
						ms.send(new DatagramPacket(frame, frame.length, group, LAN_PORT));
						sent++;
					} catch (Exception ignored) {
					}
				}
				if (sent == 0) {
					ms.send(new DatagramPacket(frame, frame.length, group, LAN_PORT));
				}
			}
		} catch (Exception ignored) {
		}
	}

	private void stopLanListener() {
		lanRunning.set(false);
		closeLanSocket();
		Thread t = lanThread;
		if (t != null) t.interrupt();
	}

	private void closeLanSocket() {
		MulticastSocket s = lanSocket;
		lanSocket = null;
		if (s != null) {
			try { s.close(); } catch (Exception ignored) {}
		}
	}

	// ==================== Per-Player Topic Key ====================

	public static String sanitizePlayerKey(String playerName) {
		if (playerName == null) return "";
		StringBuilder sb = new StringBuilder();
		for (char c : playerName.trim().toLowerCase(Locale.ROOT).toCharArray()) {
			if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-') {
				sb.append(c);
			}
		}
		return sb.toString();
	}

	public static String playerTopic(String playerName) {
		String key = sanitizePlayerKey(playerName);
		return key.isBlank() ? "" : ("neonmusic/v1/p/" + key);
	}
}
