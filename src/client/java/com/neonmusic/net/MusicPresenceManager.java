package com.neonmusic.net;

import com.neonmusic.NeonMusicClient;
import com.neonmusic.api.YandexMusicApi;
import com.neonmusic.api.model.LyricsData;
import com.neonmusic.api.model.TrackInfo;
import com.neonmusic.audio.MusicPlayerController;
import com.neonmusic.config.NeonMusicConfig;
import com.neonmusic.lyrics.WorldLyricsManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Global Update v1.3.0 — Real-Time Multiplayer Overhead Music Presence Manager!
 * Synchronizes now-playing track, album cover, live progress bar, and current synced lyric line
 * between all NeonMusic players on the SAME Minecraft server (vanilla, Paper, Fabric, proxy, or LAN)
 * with ZERO server-side mod required!
 *
 * Dual transport:
 * 1) Pure-Java MQTT 3.1.1 over TLS/TCP (works on any internet multiplayer server worldwide)
 * 2) Zero-config LAN / Virtual-LAN UDP Multicast + Broadcast (works offline, LAN, Radmin, ZeroTier)
 */
public class MusicPresenceManager {
	private static final int LAN_PORT = 44789;
	private static final String LAN_MULTICAST_GROUP = "239.255.77.88";
	private static final long REMOTE_EXPIRE_MS = 13_000L;
	private static final long HEARTBEAT_INTERVAL_MS = 2_400L;
	private static final long MIN_PUBLISH_GAP_MS = 320L;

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
	private final AtomicBoolean lanRunning = new AtomicBoolean(false);

	private volatile String currentRoomKey = "";
	private volatile String currentTopic = "";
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
		this.mqtt = new MqttPresenceClient(buildBrokerList(controller.config()), this::handleIncomingBytes);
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
		String roomKey = resolveCurrentRoomKey(mc);
		this.currentRoomKey = roomKey;
		this.currentTopic = computeRoomTopic(roomKey);
		this.lastPublishMs = 0L;
		this.sentClearForDisabled = false;

		startLanListener();
		if (controller.config().overheadEnabled || controller.config().overheadShareMyMusic) {
			mqtt.connectAndSubscribe(currentTopic);
		}
	}

	public void onDisconnectWorld(Minecraft mc) {
		if (mc != null && mc.player != null && !currentTopic.isBlank()) {
			publishClear(mc.player.getUUID().toString(), mc.player.getName().getString());
		}
		mqtt.disconnect();
		stopLanListener();
		clearRemotePlayers();
		currentRoomKey = "";
		currentTopic = "";
	}

	public void shutdown() {
		mqtt.disconnect();
		stopLanListener();
		clearRemotePlayers();
	}

	public void clearRemotePlayers() {
		byUuid.clear();
		byLowerName.clear();
	}

	public boolean isRelayConnected() {
		return mqtt.isConnected();
	}

	public String getConnectedBrokerLabel() {
		return mqtt.getConnectedBrokerLabel();
	}

	public String getRoomShortId() {
		if (currentTopic == null || currentTopic.isBlank()) return "offline";
		int idx = currentTopic.lastIndexOf('/');
		return idx >= 0 ? currentTopic.substring(idx + 1) : currentTopic;
	}

	// ==================== Tick & Broadcast ====================

	public void tick(Minecraft mc) {
		long now = System.currentTimeMillis();
		pruneExpired(now);

		if (mc == null || mc.player == null || mc.level == null) return;
		NeonMusicConfig cfg = controller.config();

		boolean needNetwork = cfg.overheadEnabled || cfg.overheadShareMyMusic;
		if (!needNetwork) {
			if (!sentClearForDisabled && !currentTopic.isBlank()) {
				publishClear(mc.player.getUUID().toString(), mc.player.getName().getString());
				sentClearForDisabled = true;
			}
			if (mqtt.isConnected()) mqtt.disconnect();
			return;
		}

		// Ensure connected to active server room
		if (!currentTopic.isBlank() && !mqtt.isConnected()) {
			mqtt.connectAndSubscribe(currentTopic);
		}

		String myUuid = mc.player.getUUID().toString();
		String myName = mc.player.getName().getString();

		if (!cfg.overheadShareMyMusic) {
			if (!sentClearForDisabled) {
				publishClear(myUuid, myName);
				sentClearForDisabled = true;
			}
			return;
		}
		sentClearForDisabled = false;

		PresencePayload payload = buildLocalPayload(myUuid, myName);
		boolean trackChanged = !payload.trackId().equals(lastPublishedTrackId);
		boolean playChanged = payload.playing() != lastPublishedPlaying;
		boolean lyricChanged = !payload.lyricLine().equals(lastPublishedLyric);
		boolean seekJumped = payload.hasTrack() && Math.abs(payload.positionMs() - (lastPublishedPosMs + (now - lastPublishMs))) > 2200L;
		boolean heartbeatDue = (now - lastPublishMs) >= HEARTBEAT_INTERVAL_MS;

		if (trackChanged || playChanged || seekJumped || ((lyricChanged || heartbeatDue) && (now - lastPublishMs) >= MIN_PUBLISH_GAP_MS)) {
			// If stopped/idle and we already sent an idle packet recently, skip redundant empty heartbeats
			if (!payload.hasTrack() && lastPublishedTrackId.isEmpty() && !trackChanged) {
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
		if (currentTopic.isBlank() || payload == null) return;
		byte[] jsonBytes = payload.toJson().getBytes(StandardCharsets.UTF_8);
		mqtt.publish(currentTopic, jsonBytes);
		sendLanDatagram(currentTopic, jsonBytes);
	}

	// ==================== Incoming Presence Lookup ====================

	public void ingestPayload(PresencePayload payload, long nowMs) {
		if (payload == null || payload.uuid().isBlank()) return;
		String normUuid = payload.uuid().toLowerCase(Locale.ROOT);
		String normName = payload.name().toLowerCase(Locale.ROOT);
		if (!payload.hasTrack()) {
			byUuid.remove(normUuid);
			if (!normName.isBlank()) byLowerName.remove(normName);
			return;
		}
		RemotePlayerMusic rec = new RemotePlayerMusic(payload, nowMs);
		byUuid.put(normUuid, rec);
		if (!normName.isBlank()) {
			byLowerName.put(normName, rec);
		}
	}

	/**
	 * Looks up a nearby player's live music state by UUID first, falling back to lowercase username
	 * so it works identically on licensed Mojang servers AND offline/TLauncher servers!
	 */
	public RemotePlayerMusic getPlayerMusic(UUID uuid, String playerName) {
		long now = System.currentTimeMillis();
		if (uuid != null) {
			RemotePlayerMusic r = byUuid.get(uuid.toString().toLowerCase(Locale.ROOT));
			if (r != null && !r.isExpired(now)) return r;
		}
		if (playerName != null && !playerName.isBlank()) {
			RemotePlayerMusic r = byLowerName.get(playerName.toLowerCase(Locale.ROOT));
			if (r != null && !r.isExpired(now)) return r;
		}
		return null;
	}

	public List<RemotePlayerMusic> getActiveRemotePlayers(UUID excludeSelf) {
		long now = System.currentTimeMillis();
		String selfStr = excludeSelf != null ? excludeSelf.toString().toLowerCase(Locale.ROOT) : "";
		List<RemotePlayerMusic> out = new ArrayList<>();
		for (var e : byUuid.entrySet()) {
			if (e.getKey().equals(selfStr)) continue;
			RemotePlayerMusic r = e.getValue();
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

	private void handleIncomingBytes(String topic, byte[] data) {
		if (data == null || data.length == 0 || data.length > 2048) return;
		String json = new String(data, StandardCharsets.UTF_8);
		PresencePayload p = PresencePayload.fromJson(json);
		if (p != null) {
			ingestPayload(p, System.currentTimeMillis());
		}
	}

	// ==================== LAN / Virtual-LAN UDP Multicast + Broadcast ====================

	private void startLanListener() {
		if (!lanRunning.compareAndSet(false, true)) return;
		Thread t = new Thread(() -> {
			try {
				MulticastSocket sock = new MulticastSocket(null);
				sock.setReuseAddress(true);
				sock.bind(new InetSocketAddress(LAN_PORT));
				sock.setSoTimeout(2000);
				try {
					InetAddress group = InetAddress.getByName(LAN_MULTICAST_GROUP);
					sock.joinGroup(new InetSocketAddress(group, LAN_PORT), null);
				} catch (Exception ignored) {
				}
				this.lanSocket = sock;
				byte[] buf = new byte[2200];
				while (lanRunning.get() && !sock.isClosed()) {
					try {
						DatagramPacket pkt = new DatagramPacket(buf, buf.length);
						sock.receive(pkt);
						String raw = new String(pkt.getData(), pkt.getOffset(), pkt.getLength(), StandardCharsets.UTF_8);
						int sep = raw.indexOf('\n');
						if (sep <= 0) continue;
						String pktTopic = raw.substring(0, sep);
						if (!pktTopic.equals(currentTopic)) continue;
						PresencePayload p = PresencePayload.fromJson(raw.substring(sep + 1));
						if (p != null) {
							ingestPayload(p, System.currentTimeMillis());
						}
					} catch (java.net.SocketTimeoutException ignored) {
					} catch (Exception e) {
						if (!lanRunning.get()) break;
					}
				}
			} catch (Exception e) {
				NeonMusicClient.LOGGER.debug("NeonMusic LAN presence socket unavailable: {}", e.getMessage());
			} finally {
				lanRunning.set(false);
				closeLanSocket();
			}
		}, "NeonMusic-PresenceLAN");
		t.setDaemon(true);
		this.lanThread = t;
		t.start();
	}

	private void sendLanDatagram(String topic, byte[] jsonBytes) {
		if (!lanRunning.get()) return;
		try {
			byte[] frame = (topic + "\n" + new String(jsonBytes, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
			if (frame.length > 2100) return;
			try (DatagramSocket ds = new DatagramSocket()) {
				ds.setBroadcast(true);
				try {
					ds.send(new DatagramPacket(frame, frame.length, InetAddress.getByName(LAN_MULTICAST_GROUP), LAN_PORT));
				} catch (Exception ignored) {}
				try {
					ds.send(new DatagramPacket(frame, frame.length, InetAddress.getByName("255.255.255.255"), LAN_PORT));
				} catch (Exception ignored) {}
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

	// ==================== Server Room Isolation ====================

	public static String resolveCurrentRoomKey(Minecraft mc) {
		if (mc == null) return "local:default";
		ServerData sd = mc.getCurrentServer();
		if (sd != null && sd.ip != null && !sd.ip.isBlank()) {
			return normalizeServerAddress(sd.ip);
		}
		if (mc.isLocalServer() && mc.getSingleplayerServer() != null) {
			return "lan:" + mc.getSingleplayerServer().getWorldData().getLevelName().toLowerCase(Locale.ROOT);
		}
		return "local:singleplayer";
	}

	public static String normalizeServerAddress(String rawIp) {
		if (rawIp == null || rawIp.isBlank()) return "local:default";
		String s = rawIp.trim().toLowerCase(Locale.ROOT);
		if (s.endsWith(":25565")) {
			s = s.substring(0, s.length() - 6);
		}
		while (s.endsWith(".")) {
			s = s.substring(0, s.length() - 1);
		}
		return "srv:" + s;
	}

	public static String computeRoomTopic(String roomKey) {
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			byte[] hash = md.digest(("neonmusic-room-v1:" + roomKey).getBytes(StandardCharsets.UTF_8));
			StringBuilder sb = new StringBuilder(16);
			for (int i = 0; i < 8; i++) {
				sb.append(String.format("%02x", hash[i]));
			}
			return "neonmusic/v1/r/" + sb;
		} catch (Exception e) {
			return "neonmusic/v1/r/" + Integer.toHexString(roomKey.hashCode());
		}
	}
}
