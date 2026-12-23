package com.neonmusic.api.model;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record LyricsData(
	String trackId,
	boolean synced,
	List<LyricLine> lines,
	String writers
) {
	private static final Pattern LRC_TIME_TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]");
	private static final Pattern ENHANCED_WORD_TAG = Pattern.compile("<(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?>");

	public record LyricLine(
		int index,
		long startMs,
		long endMs,
		String text
	) {
		public List<String> words() {
			if (text == null || text.isBlank()) {
				return List.of();
			}
			String[] raw = text.trim().split("\\s+");
			List<String> out = new ArrayList<>(raw.length);
			for (String w : raw) {
				if (!w.isBlank()) {
					out.add(w);
				}
			}
			return out;
		}
	}

	public static LyricsData empty(String trackId) {
		return new LyricsData(trackId, false, List.of(), "");
	}

	public boolean isEmpty() {
		return lines == null || lines.isEmpty();
	}

	/**
	 * Finds the active line index for a given playback position in ms, or -1 if before the first line.
	 */
	public int findActiveLineIndex(long positionMs) {
		if (lines.isEmpty()) {
			return -1;
		}
		int lo = 0;
		int hi = lines.size() - 1;
		int ans = -1;
		while (lo <= hi) {
			int mid = (lo + hi) >>> 1;
			if (lines.get(mid).startMs() <= positionMs) {
				ans = mid;
				lo = mid + 1;
			} else {
				hi = mid - 1;
			}
		}
		return ans;
	}

	/**
	 * Parses standard and enhanced LRC lyrics text.
	 */
	public static LyricsData parseLrc(String trackId, String rawLrc, long trackDurationMs, String writers) {
		if (rawLrc == null || rawLrc.isBlank()) {
			return empty(trackId);
		}
		record RawEntry(long startMs, String text) {}
		List<RawEntry> entries = new ArrayList<>();

		String[] rawLines = rawLrc.split("\\r?\\n");
		for (String rawLine : rawLines) {
			String trimmed = rawLine.trim();
			if (trimmed.isEmpty()) {
				continue;
			}
			Matcher m = LRC_TIME_TAG.matcher(trimmed);
			List<Long> timestamps = new ArrayList<>();
			int lastMatchEnd = 0;
			while (m.find()) {
				long mins = Long.parseLong(m.group(1));
				long secs = Long.parseLong(m.group(2));
				long millis = parseFractionMillis(m.group(3));
				timestamps.add(mins * 60_000L + secs * 1_000L + millis);
				lastMatchEnd = m.end();
			}
			if (timestamps.isEmpty()) {
				continue;
			}
			String lyricText = trimmed.substring(lastMatchEnd).trim();
			// Strip enhanced inline word timestamps if present
			lyricText = ENHANCED_WORD_TAG.matcher(lyricText).replaceAll("").replaceAll("\\s+", " ").trim();
			if (lyricText.isEmpty() || lyricText.equals("♪") || lyricText.equals("...")) {
				continue;
			}
			for (long ts : timestamps) {
				entries.add(new RawEntry(ts, lyricText));
			}
		}

		if (entries.isEmpty()) {
			return parsePlainText(trackId, rawLrc, trackDurationMs, writers);
		}

		entries.sort(Comparator.comparingLong(RawEntry::startMs));
		List<LyricLine> parsed = new ArrayList<>(entries.size());
		for (int i = 0; i < entries.size(); i++) {
			long start = entries.get(i).startMs();
			long nextStart = (i + 1 < entries.size())
				? entries.get(i + 1).startMs()
				: (trackDurationMs > start ? trackDurationMs : start + 4500L);
			long end = Math.max(start + 1200L, Math.min(nextStart, start + 7500L));
			parsed.add(new LyricLine(i, start, end, entries.get(i).text()));
		}

		return new LyricsData(trackId, true, List.copyOf(parsed), writers == null ? "" : writers);
	}

	/**
	 * Fallback for plain unsynced lyrics: evenly distributes non-empty lines across the song.
	 */
	public static LyricsData parsePlainText(String trackId, String rawText, long trackDurationMs, String writers) {
		if (rawText == null || rawText.isBlank()) {
			return empty(trackId);
		}
		List<String> nonEmpty = new ArrayList<>();
		for (String line : rawText.split("\\r?\\n")) {
			String clean = LRC_TIME_TAG.matcher(line).replaceAll("").trim();
			if (!clean.isEmpty()) {
				nonEmpty.add(clean);
			}
		}
		if (nonEmpty.isEmpty()) {
			return empty(trackId);
		}
		long usableDuration = trackDurationMs > 15_000L ? trackDurationMs : nonEmpty.size() * 3500L;
		long introOffset = Math.min(8000L, (long) (usableDuration * 0.06));
		long outroOffset = Math.min(8000L, (long) (usableDuration * 0.06));
		long span = Math.max(5000L, usableDuration - introOffset - outroOffset);
		double step = (double) span / nonEmpty.size();

		List<LyricLine> lines = new ArrayList<>(nonEmpty.size());
		for (int i = 0; i < nonEmpty.size(); i++) {
			long start = introOffset + Math.round(i * step);
			long end = introOffset + Math.round((i + 1) * step);
			lines.add(new LyricLine(i, start, Math.max(start + 1400L, end), nonEmpty.get(i)));
		}
		return new LyricsData(trackId, false, List.copyOf(lines), writers == null ? "" : writers);
	}

	private static long parseFractionMillis(String frac) {
		if (frac == null || frac.isEmpty()) {
			return 0L;
		}
		return switch (frac.length()) {
			case 1 -> Long.parseLong(frac) * 100L;
			case 2 -> Long.parseLong(frac) * 10L;
			default -> Long.parseLong(frac.substring(0, 3));
		};
	}
}
