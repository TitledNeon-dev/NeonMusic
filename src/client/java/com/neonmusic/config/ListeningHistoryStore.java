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
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Persistent Recently Played track history saved cleanly in config/neonmusic_history.json.
 * Uses ordered serialized disk writes so rapid track skips can never race or overwrite newer state.
 */
public class ListeningHistoryStore {
	private static final int MAX_RECENT_TRACKS = 24;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type TRACK_LIST_TYPE = new TypeToken<List<TrackInfo>>() {}.getType();

	private final Path filePath;
	private final Object fileLock = new Object();
	private final List<TrackInfo> recentTracks = new ArrayList<>();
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
		}
		saveAsync();
	}

	public synchronized List<TrackInfo> getRecentTracks() {
		return List.copyOf(recentTracks);
	}

	public void clear() {
		synchronized (this) {
			recentTracks.clear();
		}
		saveAsync();
	}

	private void load() {
		if (filePath == null || !Files.exists(filePath)) return;
		synchronized (fileLock) {
			try {
				String json = Files.readString(filePath, StandardCharsets.UTF_8);
				List<TrackInfo> loaded = GSON.fromJson(json, TRACK_LIST_TYPE);
				if (loaded != null) {
					synchronized (this) {
						recentTracks.clear();
						for (TrackInfo t : loaded) {
							if (t != null && t.id() != null && !t.id().isBlank() && t.title() != null) {
								recentTracks.add(t);
								if (recentTracks.size() >= MAX_RECENT_TRACKS) break;
							}
						}
					}
				}
			} catch (Exception ignored) {
			}
		}
	}

	/**
	 * Writes the latest snapshot synchronously under fileLock (never raced by older async writes).
	 */
	public void saveNow() {
		if (filePath == null) return;
		synchronized (fileLock) {
			List<TrackInfo> latest = getRecentTracks();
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
