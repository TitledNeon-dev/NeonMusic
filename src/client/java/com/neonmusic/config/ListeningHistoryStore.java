package com.neonmusic.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.neonmusic.api.YandexMusicApi;
import com.neonmusic.api.model.TrackInfo;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Persistent Recently Played history + Personal Listening Analytics (Top Hits, Play Counts,
 * Favorite Artist, and Total Listening Time) saved in config/neonmusic_history.json.
 * Fully backward-compatible with legacy array-format history files.
 */
public class ListeningHistoryStore {
	public record TopArtist(String name, int plays) {}

	private static final class HistoryData {
		int schemaVersion = 2;
		List<TrackInfo> recentTracks = new ArrayList<>();
		Map<String, Integer> trackPlayCounts = new LinkedHashMap<>();
		Map<String, TrackInfo> knownTracks = new LinkedHashMap<>();
		Map<String, Integer> artistPlayCounts = new LinkedHashMap<>();
		long totalPlays = 0L;
		long totalListeningSeconds = 0L;
	}

	private static final int MAX_RECENT_TRACKS = 24;
	private static final int MAX_KNOWN_TRACKS = 140;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type TRACK_LIST_TYPE = new TypeToken<List<TrackInfo>>() {}.getType();

	private final Path filePath;
	private final Object fileLock = new Object();
	private final List<TrackInfo> recentTracks = new ArrayList<>();
	private final Map<String, Integer> trackPlayCounts = new HashMap<>();
	private final Map<String, TrackInfo> knownTracks = new HashMap<>();
	private final Map<String, Integer> artistPlayCounts = new HashMap<>();
	private long totalPlays = 0L;
	private long totalListeningSeconds = 0L;

	private final ExecutorService saveExecutor = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "NeonMusic-HistoryIO");
		t.setDaemon(true);
		return t;
	});

	public ListeningHistoryStore(Path configDir) {
		this.filePath = configDir != null ? configDir.resolve("neonmusic_history.json") : null;
		load();
	}

	public void recordPlayed(TrackInfo track) {
		if (track == null || track.id() == null || track.id().isBlank()) return;
		String cleanId = YandexMusicApi.stripAlbumId(track.id());
		synchronized (this) {
			recentTracks.removeIf(t -> t != null && YandexMusicApi.stripAlbumId(t.id()).equals(cleanId));
			recentTracks.add(0, track);
			while (recentTracks.size() > MAX_RECENT_TRACKS) {
				recentTracks.remove(recentTracks.size() - 1);
			}
			trackPlayCounts.merge(cleanId, 1, Integer::sum);
			knownTracks.put(cleanId, track);
			totalPlays++;

			if (track.artists() != null && !track.artists().isEmpty()) {
				for (String a : track.artists()) {
					if (a != null && !a.isBlank()) {
						artistPlayCounts.merge(a.trim(), 1, Integer::sum);
					}
				}
			} else if (track.artistsDisplay() != null && !track.artistsDisplay().isBlank()) {
				artistPlayCounts.merge(track.artistsDisplay().trim(), 1, Integer::sum);
			}
			pruneKnownTracksLocked();
		}
		saveAsync();
	}

	public synchronized void addListeningSeconds(long seconds) {
		if (seconds <= 0L) return;
		totalListeningSeconds += seconds;
	}

	public void flushAsync() {
		saveAsync();
	}

	public synchronized List<TrackInfo> getRecentTracks() {
		return List.copyOf(recentTracks);
	}

	public synchronized List<TrackInfo> getTopTracks(int limit) {
		if (limit <= 0 || trackPlayCounts.isEmpty()) return List.of();
		Map<String, Integer> recencyRank = new HashMap<>();
		for (int i = 0; i < recentTracks.size(); i++) {
			recencyRank.put(YandexMusicApi.stripAlbumId(recentTracks.get(i).id()), i);
		}
		return trackPlayCounts.entrySet().stream()
			.filter(e -> e.getValue() != null && e.getValue() > 0 && knownTracks.containsKey(e.getKey()))
			.sorted((a, b) -> {
				int cmp = Integer.compare(b.getValue(), a.getValue());
				if (cmp != 0) return cmp;
				int ra = recencyRank.getOrDefault(a.getKey(), Integer.MAX_VALUE);
				int rb = recencyRank.getOrDefault(b.getKey(), Integer.MAX_VALUE);
				return Integer.compare(ra, rb);
			})
			.limit(limit)
			.map(e -> knownTracks.get(e.getKey()))
			.toList();
	}

	public synchronized int getPlayCount(String trackId) {
		if (trackId == null || trackId.isBlank()) return 0;
		return trackPlayCounts.getOrDefault(YandexMusicApi.stripAlbumId(trackId), 0);
	}

	public synchronized TopArtist getTopArtist() {
		return artistPlayCounts.entrySet().stream()
			.filter(e -> e.getKey() != null && !e.getKey().isBlank() && e.getValue() != null && e.getValue() > 0)
			.max(Comparator.comparingInt(Map.Entry::getValue))
			.map(e -> new TopArtist(e.getKey(), e.getValue()))
			.orElse(null);
	}

	public synchronized long getTotalPlays() {
		return totalPlays;
	}

	public synchronized long getTotalListeningSeconds() {
		return totalListeningSeconds;
	}

	public void clear() {
		synchronized (this) {
			recentTracks.clear();
		}
		saveAsync();
	}

	public void clearAllStats() {
		synchronized (this) {
			recentTracks.clear();
			trackPlayCounts.clear();
			knownTracks.clear();
			artistPlayCounts.clear();
			totalPlays = 0L;
			totalListeningSeconds = 0L;
		}
		saveAsync();
	}

	public static String formatListeningDuration(long totalSeconds) {
		long sec = Math.max(0L, totalSeconds);
		long hours = sec / 3600L;
		long mins = (sec % 3600L) / 60L;
		if (hours > 0L) {
			return hours + " ч " + mins + " мин";
		}
		if (mins > 0L) {
			return mins + " мин";
		}
		return sec + " сек";
	}

	private void pruneKnownTracksLocked() {
		if (knownTracks.size() <= MAX_KNOWN_TRACKS) return;
		Set<String> keep = new HashSet<>();
		for (TrackInfo t : recentTracks) {
			keep.add(YandexMusicApi.stripAlbumId(t.id()));
		}
		trackPlayCounts.entrySet().stream()
			.sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
			.limit(MAX_KNOWN_TRACKS - keep.size())
			.forEach(e -> keep.add(e.getKey()));
		knownTracks.keySet().retainAll(keep);
	}

	private void load() {
		if (filePath == null || !Files.exists(filePath)) return;
		synchronized (fileLock) {
			try {
				String json = Files.readString(filePath, StandardCharsets.UTF_8);
				if (json == null) return;
				String trimmed = json.trim();
				if (trimmed.isEmpty()) return;

				if (trimmed.startsWith("[")) {
					// Legacy v1 array format — migrate cleanly while seeding play stats!
					List<TrackInfo> loaded = GSON.fromJson(trimmed, TRACK_LIST_TYPE);
					if (loaded != null) {
						synchronized (this) {
							recentTracks.clear();
							for (TrackInfo t : loaded) {
								if (t != null && t.id() != null && !t.id().isBlank() && t.title() != null) {
									if (recentTracks.size() < MAX_RECENT_TRACKS) {
										recentTracks.add(t);
									}
									String cid = YandexMusicApi.stripAlbumId(t.id());
									knownTracks.putIfAbsent(cid, t);
									trackPlayCounts.merge(cid, 1, Integer::sum);
									totalPlays++;
									if (t.artists() != null && !t.artists().isEmpty()) {
										for (String a : t.artists()) {
											if (a != null && !a.isBlank()) {
												artistPlayCounts.merge(a.trim(), 1, Integer::sum);
											}
										}
									}
								}
							}
						}
					}
				} else {
					HistoryData data = GSON.fromJson(trimmed, HistoryData.class);
					if (data != null) {
						synchronized (this) {
							recentTracks.clear();
							if (data.recentTracks != null) {
								for (TrackInfo t : data.recentTracks) {
									if (t != null && t.id() != null && !t.id().isBlank() && t.title() != null) {
										recentTracks.add(t);
										knownTracks.putIfAbsent(YandexMusicApi.stripAlbumId(t.id()), t);
										if (recentTracks.size() >= MAX_RECENT_TRACKS) break;
									}
								}
							}
							trackPlayCounts.clear();
							if (data.trackPlayCounts != null) {
								for (var e : data.trackPlayCounts.entrySet()) {
									if (e.getKey() != null && e.getValue() != null && e.getValue() > 0) {
										trackPlayCounts.put(YandexMusicApi.stripAlbumId(e.getKey()), e.getValue());
									}
								}
							}
							if (data.knownTracks != null) {
								for (var e : data.knownTracks.entrySet()) {
									TrackInfo t = e.getValue();
									if (e.getKey() != null && t != null && t.id() != null && t.title() != null) {
										knownTracks.put(YandexMusicApi.stripAlbumId(e.getKey()), t);
									}
								}
							}
							artistPlayCounts.clear();
							if (data.artistPlayCounts != null) {
								for (var e : data.artistPlayCounts.entrySet()) {
									if (e.getKey() != null && !e.getKey().isBlank() && e.getValue() != null && e.getValue() > 0) {
										artistPlayCounts.put(e.getKey(), e.getValue());
									}
								}
							}
							totalPlays = Math.max(0L, data.totalPlays);
							totalListeningSeconds = Math.max(0L, data.totalListeningSeconds);
						}
					}
				}
			} catch (Exception ignored) {
			}
		}
	}

	private synchronized HistoryData snapshotData() {
		HistoryData d = new HistoryData();
		d.schemaVersion = 2;
		d.recentTracks = new ArrayList<>(recentTracks);
		d.trackPlayCounts = new LinkedHashMap<>(trackPlayCounts);
		d.knownTracks = new LinkedHashMap<>(knownTracks);
		d.artistPlayCounts = new LinkedHashMap<>(artistPlayCounts);
		d.totalPlays = totalPlays;
		d.totalListeningSeconds = totalListeningSeconds;
		return d;
	}

	/**
	 * Writes the latest snapshot synchronously under fileLock (never raced by older async writes).
	 */
	public void saveNow() {
		if (filePath == null) return;
		synchronized (fileLock) {
			HistoryData latest = snapshotData();
			try {
				Files.createDirectories(filePath.getParent());
				Files.writeString(filePath, GSON.toJson(latest), StandardCharsets.UTF_8);
			} catch (Exception ignored) {
			}
		}
	}

	private void saveAsync() {
		if (filePath == null || saveExecutor.isShutdown()) return;
		saveExecutor.execute(this::saveNow);
	}

	public void shutdown() {
		saveNow();
		saveExecutor.shutdown();
	}
}
