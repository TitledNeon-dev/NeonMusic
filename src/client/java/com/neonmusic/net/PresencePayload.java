package com.neonmusic.net;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/**
 * Compact, strictly privacy-safe presence payload shared between NeonMusic players on the same server/LAN.
 * Contains ONLY public track metadata, playback progress, and current lyric line — NEVER auth tokens or account info!
 */
public record PresencePayload(
	int v,
	String uuid,
	String name,
	String trackId,
	String albumId,
	String title,
	String artist,
	String coverUri,
	long durationMs,
	long positionMs,
	boolean playing,
	long sentAtMs,
	String lyricLine,
	String badge,
	float beat
) {
	public static final int PROTOCOL_VERSION = 1;
	private static final Gson GSON = new GsonBuilder().create();

	public boolean hasTrack() {
		return trackId != null && !trackId.isBlank() && title != null && !title.isBlank();
	}

	/**
	 * Smoothly interpolates the remote player's current playback timestamp at 60 FPS using local wall clock!
	 */
	public long estimatedPositionMs(long nowMs) {
		if (!hasTrack()) return 0L;
		long pos = Math.max(0L, positionMs);
		if (playing && sentAtMs > 0L) {
			long elapsed = Math.max(0L, Math.min(15_000L, nowMs - sentAtMs));
			pos += elapsed;
		}
		if (durationMs > 0L) {
			pos = Math.min(pos, durationMs);
		}
		return pos;
	}

	public String coverUrl(int sizePx) {
		if (coverUri == null || coverUri.isBlank()) return null;
		String clean = coverUri.replace("%%", sizePx + "x" + sizePx);
		if (clean.startsWith("http://") || clean.startsWith("https://")) {
			return clean;
		}
		return "https://" + clean;
	}

	public String toJson() {
		return GSON.toJson(this);
	}

	public static PresencePayload fromJson(String raw) {
		if (raw == null || raw.isBlank() || raw.length() > 2048) return null;
		try {
			PresencePayload p = GSON.fromJson(raw, PresencePayload.class);
			if (p == null || p.uuid == null || p.uuid.isBlank()) return null;
			return new PresencePayload(
				p.v <= 0 ? PROTOCOL_VERSION : p.v,
				clampLen(p.uuid, 48),
				clampLen(p.name, 32),
				clampLen(p.trackId, 48),
				clampLen(p.albumId, 48),
				clampLen(p.title, 96),
				clampLen(p.artist, 96),
				clampLen(p.coverUri, 180),
				Math.max(0L, p.durationMs),
				Math.max(0L, p.positionMs),
				p.playing,
				p.sentAtMs,
				clampLen(p.lyricLine, 120),
				clampLen(p.badge, 40),
				Math.max(0.0f, Math.min(1.0f, Float.isNaN(p.beat) ? 0.0f : p.beat))
			);
		} catch (Exception e) {
			return null;
		}
	}

	public static PresencePayload emptyClear(String uuid, String name) {
		return new PresencePayload(
			PROTOCOL_VERSION, uuid, name, "", "", "", "", "",
			0L, 0L, false, System.currentTimeMillis(), "", "", 0.0f
		);
	}

	private static String clampLen(String s, int max) {
		if (s == null) return "";
		String t = s.trim();
		return t.length() <= max ? t : t.substring(0, max);
	}
}
