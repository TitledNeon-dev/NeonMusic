package com.neonmusic.audio;

import com.neonmusic.api.model.TrackInfo;

import java.util.Locale;

/**
 * Dynamic Minecraft World DJ (v1.3.6):
 * Maps the player's current Minecraft dimension, weather, time of day, and movement state
 * to a curated Yandex Music "My Wave" station, plus formats clean shareable lyric quotes.
 */
public final class WorldVibeDetector {
	public record WorldContext(
		String dimensionKey,
		long clockTimeTicks,
		boolean raining,
		boolean thundering,
		boolean flyingOrRiding,
		boolean underwater
	) {}

	public record SuggestedVibe(
		String station,
		String displayName,
		String chipLabel,
		int accentColor
	) {}

	private WorldVibeDetector() {}

	public static SuggestedVibe resolveVibe(WorldContext ctx) {
		if (ctx == null) {
			return new SuggestedVibe("user:onyourwave", "Моя волна", "Мир: Для вас", 0xFFFFDB4D);
		}
		String dim = ctx.dimensionKey() == null ? "" : ctx.dimensionKey().toLowerCase(Locale.ROOT);
		if (dim.contains("nether")) {
			return new SuggestedVibe("genre:rock", "Незер • Рок", "Незер: Рок", 0xFFFF5E3A);
		}
		if (dim.contains("end")) {
			return new SuggestedVibe("genre:electronics", "Энд • Электроника", "Энд: Космос", 0xFFA26BFF);
		}
		if (ctx.flyingOrRiding()) {
			return new SuggestedVibe("activity:driving", "В пути • Драйв", "В пути: Драйв", 0xFFFF9A3C);
		}
		if (ctx.underwater()) {
			return new SuggestedVibe("mood:calm", "Глубина • Спокойное", "Глубина: Чилл", 0xFF3FD8FF);
		}
		if (ctx.thundering()) {
			return new SuggestedVibe("mood:energetic", "Гроза • Бодрое", "Гроза: Драйв", 0xFFFF5E78);
		}
		if (ctx.raining()) {
			return new SuggestedVibe("mood:calm", "Дождь • Спокойное", "Дождь: Чилл", 0xFF54D2FF);
		}
		long tod = Math.floorMod(ctx.clockTimeTicks(), 24_000L);
		if (tod >= 13_000L && tod < 23_000L) {
			return new SuggestedVibe("mood:calm", "Ночь • Спокойное", "Ночь: Спокойно", 0xFF7B88FF);
		}
		if (tod >= 11_500L || tod < 1_000L) {
			return new SuggestedVibe("user:onyourwave", "Закат • Моя волна", "Закат: Волна", 0xFFFFB24D);
		}
		return new SuggestedVibe("mood:energetic", "День • Бодрое", "День: Бодрое", 0xFFFFDB4D);
	}

	public static String formatLyricQuote(String lyricLine, TrackInfo track) {
		String cleanLine = lyricLine == null ? "" : lyricLine.trim();
		if (track == null) {
			return cleanLine.isEmpty() ? "" : ("«" + cleanLine + "»");
		}
		if (cleanLine.isEmpty()) {
			return "♪ " + track.title() + " — " + track.artistsDisplay();
		}
		return "«" + cleanLine + "» — " + track.artistsDisplay() + " — " + track.title();
	}
}
