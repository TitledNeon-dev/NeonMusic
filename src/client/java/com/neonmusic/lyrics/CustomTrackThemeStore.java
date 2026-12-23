package com.neonmusic.lyrics;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.neonmusic.api.YandexMusicApi;
import com.neonmusic.api.model.TrackInfo;
import com.neonmusic.config.NeonMusicConfig;
import com.neonmusic.mc.render.UiRenderHelper;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Global Update v1.2.0 — Custom 3D Track Theme Studio!
 * Lets players assign any custom 3D physics engine, 3D volumetric prop, stage lighting effect,
 * personal world atmosphere, and accent color to ANY track in Yandex Music, persisted cleanly
 * in config/neonmusic_custom_themes.json.
 */
public class CustomTrackThemeStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type MAP_TYPE = new TypeToken<Map<String, CustomThemeEntry>>() {}.getType();

	public enum Atmosphere {
		NONE("Нет"),
		SNOW("Снегопад"),
		CHERRY("Сакура"),
		RAIN("Ночной дождь"),
		EMBERS("Искры огня"),
		SPARKS("Электро-разряды"),
		STARLIGHT("Звёздная пыль");

		private final String label;
		Atmosphere(String label) { this.label = label; }
		public String label() { return label; }
		public Atmosphere next() {
			Atmosphere[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}

		public static Atmosphere parse(String raw) {
			if (raw == null || raw.isBlank()) return NONE;
			String s = raw.trim().toUpperCase(Locale.ROOT);
			for (Atmosphere a : values()) {
				if (a.name().equals(s)) return a;
			}
			return NONE;
		}

		public void tick(ClientLevel level, Vec3 playerPos, float beatEnergy, boolean intense) {
			if (level == null || playerPos == null || this == NONE) return;
			switch (this) {
				case SNOW -> {
					int n = intense ? 22 : 12;
					for (int i = 0; i < n; i++) {
						double a = Math.random() * Math.PI * 2.0, r = 1.6 + Math.random() * 10.5;
						level.addParticle(ParticleTypes.SNOWFLAKE,
							playerPos.x + Math.cos(a) * r, playerPos.y + 1.0 + Math.random() * 6.5, playerPos.z + Math.sin(a) * r,
							0.02 + (Math.random() - 0.5) * 0.02, -(0.04 + Math.random() * 0.03), 0.015);
					}
				}
				case CHERRY -> {
					int n = intense ? 14 : 7;
					for (int i = 0; i < n; i++) {
						double a = Math.random() * Math.PI * 2.0, r = 1.6 + Math.random() * 10.0;
						level.addParticle(ParticleTypes.CHERRY_LEAVES,
							playerPos.x + Math.cos(a) * r, playerPos.y + 1.2 + Math.random() * 6.0, playerPos.z + Math.sin(a) * r,
							0.025 + (Math.random() - 0.5) * 0.02, -0.025, 0.015);
					}
				}
				case RAIN -> {
					int n = intense ? 22 : 13;
					for (int i = 0; i < n; i++) {
						double a = Math.random() * Math.PI * 2.0, r = 1.5 + Math.random() * 10.0;
						level.addParticle(ParticleTypes.FALLING_WATER,
							playerPos.x + Math.cos(a) * r, playerPos.y + 1.6 + Math.random() * 6.5, playerPos.z + Math.sin(a) * r,
							0.0, -0.22, 0.0);
					}
				}
				case EMBERS -> {
					int n = (beatEnergy > 0.42f || intense) ? 6 : 2;
					for (int i = 0; i < n; i++) {
						double a = Math.random() * Math.PI * 2.0, r = 2.8 + Math.random() * 9.5;
						level.addParticle(i % 2 == 0 ? ParticleTypes.FLAME : ParticleTypes.SMALL_FLAME,
							playerPos.x + Math.cos(a) * r, playerPos.y + Math.random() * 2.5, playerPos.z + Math.sin(a) * r,
							(Math.random() - 0.5) * 0.025, 0.035 + Math.random() * 0.04, (Math.random() - 0.5) * 0.025);
					}
				}
				case SPARKS -> {
					int n = (beatEnergy > 0.40f || intense) ? 7 : 3;
					for (int i = 0; i < n; i++) {
						double a = Math.random() * Math.PI * 2.0, r = 2.4 + Math.random() * 9.0;
						level.addParticle(ParticleTypes.ELECTRIC_SPARK,
							playerPos.x + Math.cos(a) * r, playerPos.y + 0.5 + Math.random() * 4.5, playerPos.z + Math.sin(a) * r,
							(Math.random() - 0.5) * 0.07, (Math.random() - 0.2) * 0.05, (Math.random() - 0.5) * 0.07);
					}
				}
				case STARLIGHT -> {
					int n = intense ? 7 : 3;
					for (int i = 0; i < n; i++) {
						double a = Math.random() * Math.PI * 2.0, r = 2.2 + Math.random() * 9.5;
						level.addParticle(i % 2 == 0 ? ParticleTypes.END_ROD : ParticleTypes.GLOW,
							playerPos.x + Math.cos(a) * r, playerPos.y + 0.6 + Math.random() * 4.5, playerPos.z + Math.sin(a) * r,
							(Math.random() - 0.5) * 0.02, 0.018 + Math.random() * 0.02, (Math.random() - 0.5) * 0.02);
					}
				}
				case NONE -> {}
			}
		}
	}

	public enum StudioPreset {
		CYBER_RAVE("cyber", "Кибер-рейв",
			SpecialTrackTheme.AnimStyle.GLITCH_PULSE, SpecialTrackTheme.PropKind.CHROME_SHIELD,
			SpecialTrackTheme.StageEffect.CLUB_LASERS, Atmosphere.SPARKS, 0xFF19F0FF, 0xFFFF2E88, true, true),
		WINTER_MAGIC("winter", "Зимняя магия",
			SpecialTrackTheme.AnimStyle.SNOW_WALTZ, SpecialTrackTheme.PropKind.SNOW_CRYSTAL,
			SpecialTrackTheme.StageEffect.TRIPLE_RING, Atmosphere.SNOW, 0xFF9BE8FF, 0xFF3E8EE0, true, false),
		RUST_FIRE("rust", "Огненный рейд",
			SpecialTrackTheme.AnimStyle.RUST_SLAM, SpecialTrackTheme.PropKind.RUST_C4,
			SpecialTrackTheme.StageEffect.RAID_BEAM, Atmosphere.EMBERS, 0xFFFF5E1A, 0xFFFFB838, true, false),
		SAKURA_DREAM("sakura", "Сакура и сны",
			SpecialTrackTheme.AnimStyle.DREAM_ASCEND, SpecialTrackTheme.PropKind.CHERRY_BLOSSOM,
			SpecialTrackTheme.StageEffect.NONE, Atmosphere.CHERRY, 0xFFFF9BD2, 0xFF9D7BFF, false, false),
		GOLDEN_LUXURY("luxury", "Золотой люкс",
			SpecialTrackTheme.AnimStyle.SPEED_DASH, SpecialTrackTheme.PropKind.DIAMOND_GEM,
			SpecialTrackTheme.StageEffect.SPECTRUM_PILLARS, Atmosphere.STARLIGHT, 0xFFFFDB4D, 0xFF1EE87A, true, false),
		NEON_GLITCH("glitch", "Ночной глитч",
			SpecialTrackTheme.AnimStyle.BOOM_EXPLODE, SpecialTrackTheme.PropKind.BOOM_STAR,
			SpecialTrackTheme.StageEffect.LIGHTHOUSE_BEAM, Atmosphere.RAIN, 0xFF9D7BFF, 0xFFFF4D9E, true, true);

		private final String key;
		private final String label;
		private final SpecialTrackTheme.AnimStyle anim;
		private final SpecialTrackTheme.PropKind prop;
		private final SpecialTrackTheme.StageEffect stage;
		private final Atmosphere atmo;
		private final int primary;
		private final int secondary;
		private final boolean shockwave;
		private final boolean glitch;

		StudioPreset(
			String key, String label,
			SpecialTrackTheme.AnimStyle anim, SpecialTrackTheme.PropKind prop,
			SpecialTrackTheme.StageEffect stage, Atmosphere atmo,
			int primary, int secondary, boolean shockwave, boolean glitch
		) {
			this.key = key;
			this.label = label;
			this.anim = anim;
			this.prop = prop;
			this.stage = stage;
			this.atmo = atmo;
			this.primary = primary;
			this.secondary = secondary;
			this.shockwave = shockwave;
			this.glitch = glitch;
		}

		public String key() { return key; }
		public String label() { return label; }

		public CustomThemeEntry toEntry() {
			return new CustomThemeEntry(
				label, anim.name(), prop.name(), stage.name(), atmo.name(),
				primary, secondary, shockwave, glitch
			);
		}

		public static StudioPreset byKey(String raw) {
			if (raw == null || raw.isBlank()) return null;
			String k = raw.trim().toLowerCase(Locale.ROOT);
			for (StudioPreset p : values()) {
				if (p.key.equals(k) || p.name().equalsIgnoreCase(k)) return p;
			}
			return null;
		}
	}

	public record CustomThemeEntry(
		String label,
		String animStyle,
		String propKind,
		String stageEffect,
		String atmosphere,
		int primaryColor,
		int secondaryColor,
		boolean shockwaveRing,
		boolean chromaticGlitch
	) {
		public SpecialTrackTheme.AnimStyle resolvedAnim() {
			if (animStyle != null) {
				try { return SpecialTrackTheme.AnimStyle.valueOf(animStyle.trim().toUpperCase(Locale.ROOT)); } catch (Exception ignored) {}
			}
			return SpecialTrackTheme.AnimStyle.STANDARD;
		}

		public SpecialTrackTheme.PropKind resolvedProp() {
			if (propKind != null) {
				try { return SpecialTrackTheme.PropKind.valueOf(propKind.trim().toUpperCase(Locale.ROOT)); } catch (Exception ignored) {}
			}
			return SpecialTrackTheme.PropKind.NONE;
		}

		public SpecialTrackTheme.StageEffect resolvedStage() {
			if (stageEffect != null) {
				try { return SpecialTrackTheme.StageEffect.valueOf(stageEffect.trim().toUpperCase(Locale.ROOT)); } catch (Exception ignored) {}
			}
			return SpecialTrackTheme.StageEffect.NONE;
		}

		public Atmosphere resolvedAtmosphere() {
			return Atmosphere.parse(atmosphere);
		}

		public String displayBadge() {
			return (label != null && !label.isBlank()) ? ("Своя 3D: " + label) : "Своя 3D-тема";
		}

		public SpecialTrackTheme.WordStyling toWordStyling(int fallbackPrimary, int fallbackSecondary, float beatEnergy, boolean isAccent) {
			int p = primaryColor != 0 ? UiRenderHelper.ensureReadableContrast(primaryColor) : fallbackPrimary;
			int s = secondaryColor != 0 ? UiRenderHelper.ensureReadableContrast(secondaryColor, 0.18f) : fallbackSecondary;
			float sc = isAccent ? 1.22f : (beatEnergy > 0.50f ? 1.14f : 1.06f);
			boolean ring = shockwaveRing && (isAccent || beatEnergy > 0.45f);
			return new SpecialTrackTheme.WordStyling(
				p, s, 0xFFF8F8FC, sc,
				resolvedAnim(),
				(NeonMusicConfig.LyricFontStyle) null,
				resolvedProp(),
				resolvedStage(),
				ring, p,
				chromaticGlitch && (isAccent || beatEnergy > 0.48f),
				resolvedAnim() == SpecialTrackTheme.AnimStyle.BOOM_EXPLODE && isAccent,
				false
			);
		}
	}

	private final Path filePath;
	private final Map<String, CustomThemeEntry> themes = new ConcurrentHashMap<>();

	public CustomTrackThemeStore(Path configDir) {
		this.filePath = configDir != null ? configDir.resolve("neonmusic_custom_themes.json") : null;
		load();
	}

	public CustomThemeEntry getForTrack(TrackInfo track) {
		if (track == null || track.id() == null || track.id().isBlank()) return null;
		return getForTrackId(track.id());
	}

	public CustomThemeEntry getForTrackId(String trackId) {
		if (trackId == null || trackId.isBlank()) return null;
		return themes.get(YandexMusicApi.stripAlbumId(trackId));
	}

	public void putForTrack(String trackId, CustomThemeEntry entry) {
		if (trackId == null || trackId.isBlank()) return;
		String clean = YandexMusicApi.stripAlbumId(trackId);
		if (entry == null) {
			themes.remove(clean);
		} else {
			themes.put(clean, entry);
		}
		save();
	}

	public void removeForTrack(String trackId) {
		if (trackId == null || trackId.isBlank()) return;
		themes.remove(YandexMusicApi.stripAlbumId(trackId));
		save();
	}

	public int size() {
		return themes.size();
	}

	private void load() {
		if (filePath == null || !Files.exists(filePath)) return;
		try {
			String raw = Files.readString(filePath, StandardCharsets.UTF_8);
			Map<String, CustomThemeEntry> loaded = GSON.fromJson(raw, MAP_TYPE);
			if (loaded != null) {
				themes.clear();
				for (var e : loaded.entrySet()) {
					if (e.getKey() != null && !e.getKey().isBlank() && e.getValue() != null) {
						themes.put(YandexMusicApi.stripAlbumId(e.getKey()), e.getValue());
					}
				}
			}
		} catch (Exception ignored) {
		}
	}

	public synchronized void save() {
		if (filePath == null) return;
		try {
			Files.createDirectories(filePath.getParent());
			Map<String, CustomThemeEntry> snapshot = new LinkedHashMap<>(themes);
			Files.writeString(filePath, GSON.toJson(snapshot), StandardCharsets.UTF_8);
		} catch (Exception ignored) {
		}
	}
}
