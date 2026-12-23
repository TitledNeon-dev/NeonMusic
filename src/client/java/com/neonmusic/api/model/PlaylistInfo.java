package com.neonmusic.api.model;

import java.util.List;

public record PlaylistInfo(
	long ownerUid,
	long kind,
	String title,
	String description,
	int trackCount,
	String coverUri,
	List<TrackInfo> tracks
) {
	public String coverUrl(int sizePx) {
		if (coverUri == null || coverUri.isBlank()) {
			return null;
		}
		String clean = coverUri.trim();
		if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
			clean = "https://" + clean;
		}
		return clean.contains("%%") ? clean.replace("%%", sizePx + "x" + sizePx) : clean;
	}
}
