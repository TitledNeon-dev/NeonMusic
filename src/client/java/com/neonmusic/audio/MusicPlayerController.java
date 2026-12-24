package com.neonmusic.audio;

import com.neonmusic.NeonMusicClient;
import com.neonmusic.api.YandexAuthService;
import com.neonmusic.api.YandexMusicApi;
import com.neonmusic.api.model.AccountInfo;
import com.neonmusic.api.model.LyricsData;
import com.neonmusic.api.model.PlaylistInfo;
import com.neonmusic.api.model.TrackInfo;
import com.neonmusic.config.ListeningHistoryStore;
import com.neonmusic.config.NeonMusicConfig;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Central coordinator for Yandex Music account, library, My Wave (Rotor), playback queue, and synced lyrics.
 */
public class MusicPlayerController {
	public enum RepeatMode {
		OFF("Повтор: выкл"),
		ALL("Повтор: очередь"),
		ONE("Повтор: трек");

		private final String label;

		RepeatMode(String label) {
			this.label = label;
		}

		public String label() {
			return label;
		}

		public RepeatMode next() {
			RepeatMode[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}
	}

	private final NeonMusicConfig config;
	private final YandexMusicApi api;
	private final Mp3AudioEngine audio;
	private final ListeningHistoryStore history;
	private final ExecutorService executor;

	private record CachedAudioUrl(String url, long expiresAtMs) {}
	private final Map<String, CachedAudioUrl> prefetchedAudioUrls = new ConcurrentHashMap<>();

	private volatile AccountInfo account;
	private volatile boolean authLoading = false;
	private volatile String statusMessage = "";
	private volatile long nextReconnectAttemptMs = 0L;
	private volatile int reconnectBackoffSec = 10;
	private volatile long sleepTimerEndsAtMs = 0L;
	private volatile boolean muted = false;
	private volatile float preMuteVolume = 0.65f;
	private long lastStatsTickMs = 0L;
	private long listeningAccumMs = 0L;
	private int unsavedListeningSec = 0;

	// Cached library
	private final List<TrackInfo> likedTracks = new CopyOnWriteArrayList<>();
	private final Set<String> likedTrackIds = Collections.synchronizedSet(new HashSet<>());
	private final List<PlaylistInfo> playlists = new CopyOnWriteArrayList<>();
	private final List<TrackInfo> chartTracks = new CopyOnWriteArrayList<>();
	private volatile boolean libraryLoading = false;

	// Playback queue & Wave state
	private final List<TrackInfo> queue = new ArrayList<>();
	private int queueIndex = -1;
	private volatile TrackInfo currentTrack = null;
	private volatile LyricsData currentLyrics = null;
	private volatile String currentContextName = "";
	private volatile boolean waveMode = false;
	private volatile String waveStation = "user:onyourwave";
	private volatile String waveSessionId = "";
	private volatile String waveBatchId = "";
	private volatile boolean waveFetching = false;
	private final Set<String> waveSeenIds = Collections.synchronizedSet(new HashSet<>());
	private final List<String> waveRecentIds = Collections.synchronizedList(new ArrayList<>());
	private final Map<String, LyricsData> lyricsCache = new ConcurrentHashMap<>();

	private volatile boolean shuffle = false;
	private volatile RepeatMode repeatMode = RepeatMode.OFF;

	private final AtomicInteger playGeneration = new AtomicInteger(0);

	// Listeners
	private final List<Consumer<TrackInfo>> trackListeners = new CopyOnWriteArrayList<>();
	private final List<Consumer<LyricsData>> lyricsListeners = new CopyOnWriteArrayList<>();
	private final List<Consumer<String>> toastListeners = new CopyOnWriteArrayList<>();

	public MusicPlayerController(NeonMusicConfig config) {
		this.config = config;
		this.api = new YandexMusicApi(config.yandexToken);
		this.audio = new Mp3AudioEngine();
		this.audio.setVolume(config.volume);
		this.audio.setBassBoost(config.bassBoost);
		applyEqPreset(config.eqPreset);
		applySpeedMode(config.speedMode);
		applyReverbPreset(config.reverbPreset);
		setSpatial8d(config.audio8dMode);
		this.audio.setAutoNormalize(config.audioAutoNormalize);
		this.history = new ListeningHistoryStore(config.getConfigDir());
		this.executor = Executors.newCachedThreadPool(r -> {
			Thread t = new Thread(r, "NeonMusic-Worker");
			t.setDaemon(true);
			return t;
		});

		this.audio.setOnTrackFinished(this::handleTrackCompleted);
		this.audio.setOnError(err -> {
			statusMessage = "Ошибка воспроизведения: " + err;
			notifyToast("Ошибка аудио: " + err);
		});
	}

	public NeonMusicConfig config() { return config; }
	public YandexMusicApi api() { return api; }
	public Mp3AudioEngine audio() { return audio; }

	public AccountInfo getAccount() { return account; }
	public boolean isLoggedIn() { return account != null && api.hasToken(); }
	public boolean isAuthLoading() { return authLoading; }
	public boolean isLibraryLoading() { return libraryLoading; }
	public String getStatusMessage() { return statusMessage; }

	public TrackInfo getCurrentTrack() { return currentTrack; }
	public LyricsData getCurrentLyrics() { return currentLyrics; }
	public String getCurrentContextName() { return currentContextName; }
	public boolean isWaveMode() { return waveMode; }
	public String getWaveStation() { return waveStation; }
	public boolean isShuffle() { return shuffle; }
	public RepeatMode getRepeatMode() { return repeatMode; }

	public List<TrackInfo> getLikedTracks() { return List.copyOf(likedTracks); }
	public List<PlaylistInfo> getPlaylists() { return List.copyOf(playlists); }
	public List<TrackInfo> getChartTracks() { return List.copyOf(chartTracks); }
	public List<TrackInfo> getRecentTracks() { return history.getRecentTracks(); }
	public List<TrackInfo> getTopTracks(int limit) { return history.getTopTracks(limit); }
	public int getTrackPlayCount(TrackInfo track) { return track != null ? history.getPlayCount(track.id()) : 0; }
	public ListeningHistoryStore.TopArtist getTopArtist() { return history.getTopArtist(); }
	public long getTotalPlays() { return history.getTotalPlays(); }
	public long getTotalListeningSeconds() { return history.getTotalListeningSeconds(); }
	public void clearRecentHistory() { history.clear(); }
	public void clearAllListeningStats() { history.clearAllStats(); }

	public void tickListeningStats() {
		if (!audio.isPlaying() || currentTrack == null) {
			lastStatsTickMs = 0L;
			return;
		}
		long now = System.currentTimeMillis();
		if (lastStatsTickMs <= 0L) {
			lastStatsTickMs = now;
			return;
		}
		long dt = now - lastStatsTickMs;
		lastStatsTickMs = now;
		if (dt <= 0L || dt > 5000L) return;
		listeningAccumMs += dt;
		if (listeningAccumMs >= 1000L) {
			long sec = listeningAccumMs / 1000L;
			listeningAccumMs %= 1000L;
			history.addListeningSeconds(sec);
			unsavedListeningSec += (int) sec;
			if (unsavedListeningSec >= 60) {
				unsavedListeningSec = 0;
				history.flushAsync();
			}
		}
	}

	public synchronized List<TrackInfo> getQueueSnapshot() {
		return List.copyOf(queue);
	}

	public synchronized int getQueueIndex() {
		return queueIndex;
	}

	public boolean isTrackLiked(TrackInfo track) {
		return track != null && likedTrackIds.contains(YandexMusicApi.stripAlbumId(track.id()));
	}

	public void addTrackListener(Consumer<TrackInfo> listener) { trackListeners.add(listener); }
	public void addLyricsListener(Consumer<LyricsData> listener) { lyricsListeners.add(listener); }
	public void addToastListener(Consumer<String> listener) { toastListeners.add(listener); }

	public void notifyToast(String msg) {
		for (var l : toastListeners) {
			try { l.accept(msg); } catch (Exception ignored) {}
		}
	}

	// ==================== Auth & Library ====================

	public void setSleepTimerMinutes(int minutes) {
		if (minutes <= 0) {
			sleepTimerEndsAtMs = 0L;
			audio.setExternalGainScale(1.0f);
			notifyToast("Таймер сна отменён");
			return;
		}
		sleepTimerEndsAtMs = System.currentTimeMillis() + minutes * 60_000L;
		audio.setExternalGainScale(1.0f);
		notifyToast("Таймер сна: " + minutes + " мин (плавное затухание)");
	}

	public long getSleepTimerRemainingSec() {
		if (sleepTimerEndsAtMs <= 0L) return 0L;
		return Math.max(0L, (sleepTimerEndsAtMs - System.currentTimeMillis()) / 1000L);
	}

	public void tickSleepTimer() {
		long end = sleepTimerEndsAtMs;
		if (end <= 0L) return;
		long remMs = end - System.currentTimeMillis();
		if (remMs <= 0L) {
			sleepTimerEndsAtMs = 0L;
			audio.pause();
			audio.setExternalGainScale(1.0f);
			notifyToast("Таймер сна сработал — музыка на паузе");
		} else if (remMs < 10_000L) {
			audio.setExternalGainScale(Math.max(0.02f, remMs / 10_000.0f));
		} else {
			audio.setExternalGainScale(1.0f);
		}
	}

	public void tickAutoReconnect() {
		if (!api.hasToken() || isLoggedIn() || authLoading) return;
		long now = System.currentTimeMillis();
		if (nextReconnectAttemptMs > 0L && now >= nextReconnectAttemptMs) {
			nextReconnectAttemptMs = now + 60_000L;
			connectWithToken(config.yandexToken, false);
		}
	}

	public void initializeWithSavedToken() {
		if (!api.hasToken()) {
			return;
		}
		connectWithToken(config.yandexToken, false);
	}

	public void connectWithToken(String rawToken, boolean saveAndToast) {
		String clean = YandexMusicApi.normalizeToken(rawToken);
		if (clean.isBlank()) return;
		authLoading = true;
		statusMessage = "Подключаемся к Яндекс Музыке...";
		api.setToken(clean);

		executor.execute(() -> {
			try {
				AccountInfo info = api.getAccountStatus();
				this.account = info;
				this.reconnectBackoffSec = 10;
				this.nextReconnectAttemptMs = 0L;
				if (saveAndToast) {
					config.yandexToken = clean;
					config.showLoginPromptOnFirstJoin = false;
					config.save();
					notifyToast("Яндекс Музыка подключена: " + info.bestName());
				}
				statusMessage = "В сети: " + info.bestName();
				authLoading = false;
				refreshLibraryAsync();
			} catch (Exception e) {
				this.account = null;
				authLoading = false;
				this.nextReconnectAttemptMs = System.currentTimeMillis() + reconnectBackoffSec * 1000L;
				this.reconnectBackoffSec = Math.min(60, reconnectBackoffSec * 2);
				statusMessage = "Ошибка входа: " + friendlyError(e);
				if (saveAndToast) {
					notifyToast("Не удалось войти: " + e.getMessage());
				}
			}
		});
	}

	public void logout() {
		audio.stop();
		currentTrack = null;
		currentLyrics = null;
		for (var l : trackListeners) {
			try { l.accept(null); } catch (Exception ignored) {}
		}
		account = null;
		api.setToken("");
		config.yandexToken = "";
		config.save();
		likedTracks.clear();
		likedTrackIds.clear();
		playlists.clear();
		synchronized (this) {
			queue.clear();
			queueIndex = -1;
		}
		statusMessage = "Вы вышли из аккаунта";
		notifyToast("Вы вышли из Яндекс Музыки");
	}

	public void refreshLibraryAsync() {
		if (!isLoggedIn() || libraryLoading) return;
		libraryLoading = true;
		executor.execute(() -> {
			try {
				Set<String> ids = api.getLikedTrackIds();
				likedTrackIds.clear();
				likedTrackIds.addAll(ids);

				List<TrackInfo> liked = api.getLikedTracks(150);
				likedTracks.clear();
				likedTracks.addAll(liked);
			} catch (Exception ignored) {
			}
			try {
				List<PlaylistInfo> pls = api.getUserPlaylists();
				playlists.clear();
				playlists.addAll(pls);
			} catch (Exception ignored) {
			}
			try {
				List<TrackInfo> chart = api.getChartTracks();
				chartTracks.clear();
				chartTracks.addAll(chart);
			} catch (Exception ignored) {
			}
			libraryLoading = false;
		});
	}

	public void loadPlaylistTracksAsync(PlaylistInfo playlist, Consumer<PlaylistInfo> callback) {
		executor.execute(() -> {
			try {
				PlaylistInfo full = api.getPlaylistWithTracks(playlist.ownerUid(), playlist.kind());
				callback.accept(full != null ? full : playlist);
			} catch (Exception e) {
				notifyToast("Не удалось открыть плейлист: " + e.getMessage());
				callback.accept(playlist);
			}
		});
	}

	public void searchTracksAsync(String query, Consumer<List<TrackInfo>> callback) {
		executor.execute(() -> {
			try {
				List<TrackInfo> results = api.searchTracks(query, 0);
				callback.accept(results);
			} catch (Exception e) {
				notifyToast("Ошибка поиска: " + e.getMessage());
				callback.accept(List.of());
			}
		});
	}

	// ==================== My Wave (Моя волна) ====================

	public void startTrackWave(TrackInfo seed) {
		if (seed == null) {
			notifyToast("Сначала выберите трек");
			return;
		}
		String cleanId = YandexMusicApi.stripAlbumId(seed.id());
		startMyWave("track:" + cleanId, "Волна: " + seed.title());
		notifyToast("Запущена «Волна по треку»: " + seed.title());
	}

	public void startMyWave(String station, String displayName) {
		if (!isLoggedIn()) {
			notifyToast("Сначала войдите в Яндекс Музыку");
			return;
		}
		String st = (station == null || station.isBlank()) ? "user:onyourwave" : station;
		this.waveMode = true;
		this.waveStation = st;
		this.waveSessionId = "";
		this.waveBatchId = "";
		this.waveSeenIds.clear();
		this.waveRecentIds.clear();
		this.currentContextName = displayName != null && !displayName.isBlank() ? displayName : "Моя волна";
		this.statusMessage = "Запускаем «" + currentContextName + "»...";

		executor.execute(() -> {
			try {
				YandexMusicApi.RotorBatch batch = api.startWaveSession(st);
				if (batch.tracks().isEmpty()) {
					NeonMusicClient.LOGGER.warn("Wave session {} returned 0 tracks", st);
					notifyToast("Не удалось загрузить треки Моей волны");
					return;
				}
				this.waveSessionId = batch.sessionId();
				this.waveBatchId = batch.batchId();
				api.sendRotorFeedback(st, waveSessionId, "radioStarted", waveBatchId, null, null);

				synchronized (this) {
					queue.clear();
					for (TrackInfo t : batch.tracks()) {
						if (waveSeenIds.add(t.id())) {
							queue.add(t);
						}
					}
					queueIndex = 0;
				}
				if (!queue.isEmpty()) {
					playTrackAtIndex(0, true);
				}
			} catch (Exception e) {
				NeonMusicClient.LOGGER.error("Failed to start My Wave station {}", st, e);
				statusMessage = "Ошибка Моей волны: " + e.getMessage();
				notifyToast("Ошибка Моей волны: " + e.getMessage());
			}
		});
	}

	private void fetchMoreWaveTracksAsync(String lastTrackId) {
		if (!waveMode || waveFetching) return;
		waveFetching = true;
		executor.execute(() -> {
			try {
				List<String> recent;
				synchronized (waveRecentIds) {
					int from = Math.max(0, waveRecentIds.size() - 15);
					recent = new ArrayList<>(waveRecentIds.subList(from, waveRecentIds.size()));
				}
				if (lastTrackId != null && !lastTrackId.isBlank() && !recent.contains(lastTrackId)) {
					recent.add(lastTrackId);
				}
				YandexMusicApi.RotorBatch batch = (waveSessionId != null && !waveSessionId.isBlank())
					? api.nextWaveSessionTracks(waveSessionId, recent)
					: api.getWaveTracks(waveStation, lastTrackId);
				if (!batch.sessionId().isBlank()) {
					waveSessionId = batch.sessionId();
				}
				if (!batch.batchId().isBlank()) {
					waveBatchId = batch.batchId();
				}
				synchronized (this) {
					for (TrackInfo t : batch.tracks()) {
						if (waveSeenIds.add(t.id())) {
							queue.add(t);
						}
					}
				}
			} catch (Exception e) {
				NeonMusicClient.LOGGER.warn("Failed to fetch next My Wave batch", e);
			} finally {
				waveFetching = false;
			}
		});
	}

	// ==================== Queue & Playback Controls ====================

	public void playTrackList(List<TrackInfo> tracks, int startIndex, String contextName) {
		if (tracks == null || tracks.isEmpty()) return;
		this.waveMode = false;
		this.currentContextName = contextName == null ? "" : contextName;
		synchronized (this) {
			queue.clear();
			queue.addAll(tracks);
			queueIndex = Math.max(0, Math.min(startIndex, queue.size() - 1));
		}
		playTrackAtIndex(queueIndex, false);
	}

	public void playTrackListShuffled(List<TrackInfo> tracks, String contextName) {
		if (tracks == null || tracks.isEmpty()) return;
		List<TrackInfo> shuffled = new ArrayList<>(tracks);
		Collections.shuffle(shuffled);
		this.shuffle = true;
		playTrackList(shuffled, 0, contextName);
		notifyToast("Запущено вперемешку: " + (contextName == null ? "плейлист" : contextName));
	}

	/**
	 * Fetches a Yandex track by ID and immediately starts playing it synced to targetSeekMs ("Слушать вместе!").
	 */
	public void playTrackByIdAtPositionAsync(String trackId, long targetSeekMs, String contextName) {
		if (trackId == null || trackId.isBlank() || !isLoggedIn()) return;
		String cleanId = YandexMusicApi.stripAlbumId(trackId);
		executor.execute(() -> {
			try {
				List<TrackInfo> found = api.getTracksByIds(List.of(cleanId));
				if (found == null || found.isEmpty()) {
					notifyToast("Трек недоступен в вашем регионе/подписке");
					return;
				}
				TrackInfo t = found.get(0);
				long startedAt = System.currentTimeMillis();
				playTrackList(List.of(t), 0, contextName);
				if (targetSeekMs > 1500L) {
					for (int i = 0; i < 14; i++) {
						Thread.sleep(200L);
						if (currentTrack == null || !YandexMusicApi.stripAlbumId(currentTrack.id()).equals(cleanId)) return;
						if (audio.isActive() && !audio.isBuffering()) {
							long elapsed = System.currentTimeMillis() - startedAt;
							audio.seekToMs(Math.min(Math.max(0L, t.durationMs() - 1000L), targetSeekMs + elapsed));
							break;
						}
					}
				}
			} catch (Exception e) {
				notifyToast("Не удалось синхронизироваться: " + friendlyError(e));
			}
		});
	}

	public void playQueueIndex(int index) {
		synchronized (this) {
			if (index < 0 || index >= queue.size()) return;
			queueIndex = index;
		}
		playTrackAtIndex(index, waveMode);
	}

	public void togglePlayPause() {
		if (currentTrack == null) {
			if (!queue.isEmpty()) {
				playQueueIndex(Math.max(0, queueIndex));
			} else if (isLoggedIn()) {
				startMyWave("user:onyourwave", "Моя волна");
			}
			return;
		}
		audio.togglePause();
	}

	public void nextTrack() {
		advanceToNextTrack(true);
	}

	/**
	 * Trains Yandex Music's My Wave (Rotor) recommendation engine with a dislike signal
	 * and immediately transitions to the next track without emitting a duplicate skip event.
	 */
	public void dislikeCurrentWaveTrack() {
		if (!isLoggedIn()) {
			notifyToast("Сначала войдите в Яндекс Музыку");
			return;
		}
		TrackInfo prev = currentTrack;
		if (prev == null) {
			notifyToast("Нет активного трека");
			return;
		}
		double playedSec = audio.getPositionMs() / 1000.0;
		String cleanId = YandexMusicApi.stripAlbumId(prev.id());
		likedTrackIds.remove(cleanId);
		likedTracks.removeIf(x -> YandexMusicApi.stripAlbumId(x.id()).equals(cleanId));

		boolean inWave = waveMode;
		String st = waveStation;
		String sid = waveSessionId;
		String bid = waveBatchId;
		executor.execute(() -> {
			if (inWave) {
				api.sendRotorFeedback(st, sid, "dislike", bid, prev.compositeId(), playedSec);
			}
			try {
				api.dislikeTrack(cleanId);
			} catch (Exception ignored) {
			}
		});
		notifyToast(inWave
			? "Дизлайк — «Моя волна» учтёт вкус"
			: "Дизлайк отправлен: " + prev.title());
		advanceToNextTrack(false);
	}

	private void advanceToNextTrack(boolean sendSkipFeedback) {
		TrackInfo prev = currentTrack;
		double playedSec = audio.getPositionMs() / 1000.0;
		if (sendSkipFeedback && waveMode && prev != null) {
			executor.execute(() -> api.sendRotorFeedback(waveStation, waveSessionId, "skip", waveBatchId, prev.compositeId(), playedSec));
		}

		int targetIndex;
		synchronized (this) {
			if (queue.isEmpty()) return;
			if (shuffle && queue.size() > 1) {
				int r;
				do {
					r = (int) (Math.random() * queue.size());
				} while (r == queueIndex);
				targetIndex = r;
			} else if (queueIndex + 1 < queue.size()) {
				targetIndex = queueIndex + 1;
			} else if (repeatMode == RepeatMode.ALL) {
				targetIndex = 0;
			} else if (waveMode) {
				fetchMoreWaveTracksAsync(prev != null ? prev.compositeId() : null);
				return;
			} else {
				return;
			}
			queueIndex = targetIndex;
		}
		playTrackAtIndex(targetIndex, waveMode);
	}

	public void previousTrack() {
		if (audio.getPositionMs() > 3500L) {
			audio.seekToMs(0L);
			return;
		}
		int targetIndex;
		synchronized (this) {
			if (queue.isEmpty()) return;
			if (queueIndex > 0) {
				targetIndex = queueIndex - 1;
			} else if (repeatMode == RepeatMode.ALL) {
				targetIndex = queue.size() - 1;
			} else {
				audio.seekToMs(0L);
				return;
			}
			queueIndex = targetIndex;
		}
		playTrackAtIndex(targetIndex, waveMode);
	}

	public void seekToMs(long ms) {
		audio.seekToMs(ms);
	}

	public void setVolume(float volume) {
		float clamped = Math.max(0.0f, Math.min(1.0f, volume));
		if (clamped > 0.001f) {
			muted = false;
			preMuteVolume = clamped;
		}
		config.volume = clamped;
		audio.setVolume(clamped);
	}

	public boolean isMuted() {
		return muted || audio.getVolume() <= 0.001f;
	}

	public boolean toggleMute() {
		if (!muted && audio.getVolume() > 0.001f) {
			preMuteVolume = audio.getVolume();
			muted = true;
			config.volume = 0.0f;
			audio.setVolume(0.0f);
			config.save();
			return true;
		} else {
			float restore = preMuteVolume > 0.02f ? preMuteVolume : 0.65f;
			muted = false;
			config.volume = restore;
			audio.setVolume(restore);
			config.save();
			return false;
		}
	}

	public void setBassBoost(float boost) {
		float clamped = Math.max(0.0f, Math.min(1.0f, boost));
		config.bassBoost = clamped;
		audio.setBassBoost(clamped);
	}

	public void applyEqPreset(NeonMusicConfig.EqPreset preset) {
		NeonMusicConfig.EqPreset p = preset != null ? preset : NeonMusicConfig.EqPreset.FLAT;
		config.eqPreset = p;
		audio.setEqGains(p.lowGain(), p.midGain(), p.highGain());
	}

	public void applySpeedMode(NeonMusicConfig.SpeedMode mode) {
		NeonMusicConfig.SpeedMode m = mode != null ? mode : NeonMusicConfig.SpeedMode.NORMAL;
		config.speedMode = m;
		audio.setPlaybackRate(m.rate());
	}

	public void applyReverbPreset(NeonMusicConfig.ReverbPreset preset) {
		NeonMusicConfig.ReverbPreset p = preset != null ? preset : NeonMusicConfig.ReverbPreset.OFF;
		config.reverbPreset = p;
		audio.setReverb(p.wetMix(), p.feedback(), p.damping());
	}

	public void setSpatial8d(boolean enabled) {
		config.audio8dMode = enabled;
		audio.setSpatial8d(enabled);
	}

	public boolean toggleSlowedReverbCombo() {
		boolean alreadyOn = config.speedMode == NeonMusicConfig.SpeedMode.SLOWED
			&& config.reverbPreset == NeonMusicConfig.ReverbPreset.SPACE;
		if (alreadyOn) {
			applySpeedMode(NeonMusicConfig.SpeedMode.NORMAL);
			applyReverbPreset(NeonMusicConfig.ReverbPreset.OFF);
			return false;
		} else {
			applySpeedMode(NeonMusicConfig.SpeedMode.SLOWED);
			applyReverbPreset(NeonMusicConfig.ReverbPreset.SPACE);
			return true;
		}
	}

	public void setAutoNormalize(boolean enabled) {
		config.audioAutoNormalize = enabled;
		audio.setAutoNormalize(enabled);
	}

	public boolean markAbLoopStart() {
		if (currentTrack == null || !audio.isActive()) return false;
		audio.setLoopStartMs(audio.getPositionMs());
		return true;
	}

	public boolean markAbLoopEnd() {
		if (currentTrack == null || !audio.isActive()) return false;
		return audio.setLoopEndMs(audio.getPositionMs());
	}

	public void clearAbLoop() {
		audio.clearLoop();
	}

	public synchronized void playNextInQueue(TrackInfo track) {
		if (track == null) return;
		if (queue.isEmpty()) {
			queue.add(track);
			queueIndex = 0;
			playTrackAtIndex(0, false);
			return;
		}
		int insertAt = Math.min(queue.size(), Math.max(0, queueIndex + 1));
		queue.add(insertAt, track);
		notifyToast("Следующим: " + track.title());
	}

	public synchronized void removeFromQueue(int idx) {
		if (idx < 0 || idx >= queue.size()) return;
		if (idx == queueIndex) {
			if (queue.size() == 1) {
				queue.clear();
				queueIndex = -1;
				audio.stop();
				currentTrack = null;
				currentLyrics = null;
				for (var l : trackListeners) {
					try { l.accept(null); } catch (Exception ignored) {}
				}
				return;
			}
			queue.remove(idx);
			if (queueIndex >= queue.size()) queueIndex = 0;
			playTrackAtIndex(queueIndex, waveMode);
			return;
		}
		queue.remove(idx);
		if (idx < queueIndex) {
			queueIndex--;
		}
	}

	public synchronized void clearQueueKeepCurrent() {
		if (queue.isEmpty()) return;
		TrackInfo cur = (queueIndex >= 0 && queueIndex < queue.size()) ? queue.get(queueIndex) : null;
		queue.clear();
		if (cur != null) {
			queue.add(cur);
			queueIndex = 0;
		} else {
			queueIndex = -1;
		}
		notifyToast("Очередь очищена");
	}

	public synchronized void shuffleUpcomingQueue() {
		if (queue.size() <= queueIndex + 2) return;
		List<TrackInfo> tail = new ArrayList<>(queue.subList(queueIndex + 1, queue.size()));
		Collections.shuffle(tail);
		for (int i = 0; i < tail.size(); i++) {
			queue.set(queueIndex + 1 + i, tail.get(i));
		}
		notifyToast("Очередь перемешана");
	}

	public void toggleShuffle() {
		shuffle = !shuffle;
	}

	public void cycleRepeatMode() {
		repeatMode = repeatMode.next();
	}

	public void toggleLikeCurrentTrack() {
		TrackInfo t = currentTrack;
		if (t != null) {
			toggleLikeTrack(t);
		}
	}

	public void toggleLikeTrack(TrackInfo track) {
		if (!isLoggedIn() || track == null) return;
		String cleanId = YandexMusicApi.stripAlbumId(track.id());
		boolean wasLiked = likedTrackIds.contains(cleanId);
		if (wasLiked) {
			likedTrackIds.remove(cleanId);
			likedTracks.removeIf(x -> YandexMusicApi.stripAlbumId(x.id()).equals(cleanId));
		} else {
			likedTrackIds.add(cleanId);
			likedTracks.add(0, track);
		}
		boolean isActiveInWave = waveMode && currentTrack != null
			&& YandexMusicApi.stripAlbumId(currentTrack.id()).equals(cleanId);
		double playedSec = isActiveInWave ? audio.getPositionMs() / 1000.0 : 0.0;
		String st = waveStation;
		String sid = waveSessionId;
		String bid = waveBatchId;
		executor.execute(() -> {
			try {
				if (wasLiked) {
					api.unlikeTrack(cleanId);
					if (isActiveInWave) {
						api.sendRotorFeedback(st, sid, "unlike", bid, track.compositeId(), playedSec);
					}
				} else {
					api.likeTrack(cleanId);
					if (isActiveInWave) {
						api.sendRotorFeedback(st, sid, "like", bid, track.compositeId(), playedSec);
					}
				}
			} catch (Exception e) {
				notifyToast("Не удалось обновить лайк");
			}
		});
	}

	private void handleTrackCompleted() {
		TrackInfo finished = currentTrack;
		if (waveMode && finished != null) {
			double durSec = finished.durationMs() / 1000.0;
			executor.execute(() -> api.sendRotorFeedback(waveStation, waveSessionId, "trackFinished", waveBatchId, finished.compositeId(), durSec));
		}
		if (repeatMode == RepeatMode.ONE && finished != null) {
			playTrackAtIndex(queueIndex, waveMode);
			return;
		}
		nextTrack();
	}

	private void playTrackAtIndex(int idx, boolean fromWave) {
		TrackInfo track;
		TrackInfo nextTrack1 = null;
		TrackInfo nextTrack2 = null;
		int remaining;
		synchronized (this) {
			if (idx < 0 || idx >= queue.size()) return;
			track = queue.get(idx);
			remaining = queue.size() - 1 - idx;
			if (idx + 1 < queue.size()) nextTrack1 = queue.get(idx + 1);
			if (idx + 2 < queue.size()) nextTrack2 = queue.get(idx + 2);
		}

		final int gen = playGeneration.incrementAndGet();
		// CRITICAL: stop previous track synchronously BEFORE switching track/lyrics so old song's clock
		// or lyrics can NEVER leak into the new track while the new MP3 URL resolves!
		audio.stop();
		this.currentTrack = track;
		String cleanTrackId = YandexMusicApi.stripAlbumId(track.id());
		LyricsData cachedLyrics = lyricsCache.get(cleanTrackId);
		if (cachedLyrics != null && !cleanTrackId.equals(cachedLyrics.trackId())) {
			cachedLyrics = null;
		}
		this.currentLyrics = cachedLyrics;
		this.statusMessage = "Загрузка: " + track.title();
		history.recordPlayed(track);

		if (fromWave) {
			waveRecentIds.add(track.compositeId());
			executor.execute(() -> api.sendRotorFeedback(waveStation, waveSessionId, "trackStarted", waveBatchId, track.compositeId(), null));
			if (remaining <= 2) {
				fetchMoreWaveTracksAsync(track.compositeId());
			}
		}

		for (var l : trackListeners) {
			try { l.accept(track); } catch (Exception ignored) {}
		}

		// Load lyrics immediately (instant if prefetched!) + prefetch next 2 tracks in background
		if (cachedLyrics != null) {
			for (var l : lyricsListeners) {
				try { l.accept(cachedLyrics); } catch (Exception ignored) {}
			}
		} else {
			executor.execute(() -> {
				LyricsData lyrics = api.getTrackLyrics(track.id(), track.durationMs());
				lyricsCache.put(cleanTrackId, lyrics);
				if (playGeneration.get() == gen) {
					this.currentLyrics = lyrics;
					for (var l : lyricsListeners) {
						try { l.accept(lyrics); } catch (Exception ignored) {}
					}
				}
			});
		}
		prefetchLyrics(nextTrack1);
		prefetchLyrics(nextTrack2);
		prefetchAudioUrl(nextTrack1);

		// Resolve direct MP3 URL (instant if prefetched!) with automatic 1x CDN retry on transient hiccup
		executor.execute(() -> {
			try {
				String directUrl = resolveAudioUrlWithCache(track.id(), false);
				if (playGeneration.get() != gen) return;
				audio.playStream(track.id(), () -> openAudioStreamWithRetry(track.id(), directUrl), track.durationMs());
				statusMessage = track.title() + " — " + track.artistsDisplay();
			} catch (Exception e) {
				NeonMusicClient.LOGGER.error("Failed to play track {} ({})", track.title(), track.id(), e);
				if (playGeneration.get() == gen) {
					statusMessage = "Ошибка загрузки трека: " + friendlyError(e);
					notifyToast("Не удалось загрузить: " + track.title());
				}
			}
		});
	}

	private String resolveAudioUrlWithCache(String trackId, boolean forceFresh) throws IOException, InterruptedException {
		String cleanId = YandexMusicApi.stripAlbumId(trackId);
		if (!forceFresh) {
			CachedAudioUrl cached = prefetchedAudioUrls.get(cleanId);
			if (cached != null && System.currentTimeMillis() < cached.expiresAtMs()) {
				return cached.url();
			}
		}
		IOException lastIo = null;
		for (int attempt = 0; attempt < 2; attempt++) {
			try {
				String url = api.getDirectAudioUrl(trackId);
				prefetchedAudioUrls.put(cleanId, new CachedAudioUrl(url, System.currentTimeMillis() + 180_000L));
				return url;
			} catch (IOException io) {
				lastIo = io;
				if (attempt == 0) Thread.sleep(280L);
			}
		}
		throw lastIo != null ? lastIo : new IOException("Не удалось получить ссылку на аудио");
	}

	private void prefetchAudioUrl(TrackInfo t) {
		if (t == null) return;
		String cleanId = YandexMusicApi.stripAlbumId(t.id());
		CachedAudioUrl existing = prefetchedAudioUrls.get(cleanId);
		if (existing != null && System.currentTimeMillis() + 30_000L < existing.expiresAtMs()) return;
		executor.execute(() -> {
			try {
				if (prefetchedAudioUrls.size() > 24) prefetchedAudioUrls.clear();
				String url = api.getDirectAudioUrl(t.id());
				prefetchedAudioUrls.put(cleanId, new CachedAudioUrl(url, System.currentTimeMillis() + 180_000L));
			} catch (Exception ignored) {
			}
		});
	}

	private InputStream openAudioStreamWithRetry(String trackId, String initialUrl) {
		try {
			return api.openStream(initialUrl).body();
		} catch (Exception firstErr) {
			// Cached CDN link may have expired or hit a transient edge node — refresh URL once automatically!
			try {
				String freshUrl = resolveAudioUrlWithCache(trackId, true);
				return api.openStream(freshUrl).body();
			} catch (IOException | InterruptedException e) {
				throw new RuntimeException(friendlyError(e), e);
			}
		}
	}

	private static String friendlyError(Throwable t) {
		if (t == null || t.getMessage() == null) return "сетевая ошибка";
		String m = t.getMessage();
		if (m.contains("401") || m.contains("Unauthorized")) return "истёк вход в Яндекс (войдите заново)";
		if (m.contains("403")) return "трек недоступен в этом регионе/подписке";
		if (m.contains("429")) return "слишком много запросов, подождите секунду";
		if (m.contains("timed out") || m.contains("Timeout")) return "превышено время ожидания сети";
		return m.length() > 60 ? m.substring(0, 57) + "..." : m;
	}

	private void prefetchLyrics(TrackInfo t) {
		if (t == null) return;
		String cleanId = YandexMusicApi.stripAlbumId(t.id());
		if (lyricsCache.containsKey(cleanId)) return;
		executor.execute(() -> {
			try {
				if (lyricsCache.size() > 80) lyricsCache.clear();
				lyricsCache.putIfAbsent(cleanId, api.getTrackLyrics(t.id(), t.durationMs()));
			} catch (Exception ignored) {
			}
		});
	}

	public void shutdown() {
		audio.stop();
		prefetchedAudioUrls.clear();
		lyricsCache.clear();
		history.shutdown();
		executor.shutdownNow();
	}
}
