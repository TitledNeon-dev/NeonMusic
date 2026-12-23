package com.neonmusic.api.model;

import java.util.List;
import java.util.Objects;

public record TrackInfo(
	String id,
	String albumId,
	String title,
	List<String> artists,
	String albumTitle,
	long durationMs,
	String coverUri,
	boolean hasSyncedLyrics,
	boolean hasLyrics,
	boolean available
) {
	public String compositeId() {
		if (albumId != null && !albumId.isBlank()) {
			return id + ":" + albumId;
		}
		return id;
	}

	public String shareUrl() {
		String cleanId = id == null ? "" : (id.contains(":") ? id.substring(0, id.indexOf(':')) : id);
		if (albumId != null && !albumId.isBlank()) {
			return "https://music.yandex.ru/album/" + albumId + "/track/" + cleanId;
		}
		return "https://music.yandex.ru/track/" + cleanId;
	}

	public String artistsDisplay() {
		if (artists == null || artists.isEmpty()) {
			return "Неизвестный исполнитель";
		}
		return String.join(", ", artists);
	}

	/**
	 * Converts Yandex Music coverUri template (e.g. "avatars.yandex.net/get-music-content/.../%%")
	 * into a concrete HTTPS image URL.
	 */
	public String coverUrl(int sizePx) {
		if (coverUri == null || coverUri.isBlank()) {
			return null;
		}
		String clean = coverUri.trim();
		if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
			clean = "https://" + clean;
		}
		String dim = sizePx + "x" + sizePx;
		if (clean.contains("%%")) {
			return clean.replace("%%", dim);
		}
		return clean;
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) return true;
		if (!(o instanceof TrackInfo that)) return false;
		return Objects.equals(id, that.id);
	}

	@Override
	public int hashCode() {
		return Objects.hash(id);
	}
}
