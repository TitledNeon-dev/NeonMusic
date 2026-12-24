package com.neonmusic.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Persistent JSON configuration for NeonMusic (saved in config/neonmusic.json).
 */
public class NeonMusicConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final int CURRENT_CONFIG_VERSION = 7;

	public int configVersion = CURRENT_CONFIG_VERSION;

	public enum HudStyle {
		YANDEX_CARD("Карточка Яндекс"),
		COMPACT("Компактный бар"),
		GLASS_PILL("Динамическая капсула"),
		VINYL_DISC("Виниловая пластинка"),
		SPECTRUM_BAR("Спектр-бар 16x");

		private final String label;
		HudStyle(String label) { this.label = label; }
		public String label() { return label; }
		public HudStyle next() {
			HudStyle[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}
	}

	public enum LyricsMode {
		KINETIC_WORDS("Поток слов"),
		PHRASES("Фразы"),
		ARC("Караоке-арка");

		private final String label;
		LyricsMode(String label) { this.label = label; }
		public String label() { return label; }
		public LyricsMode next() {
			LyricsMode[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}
	}

	public enum LyricFontStyle {
		UNBOUNDED("Unbounded", "lyrics_unbounded"),
		NEON_SCRIPT("Pacifico Неон", "lyrics_neon_script"),
		POSTER("Rubik Poster", "lyrics_poster"),
		HANDWRITTEN("Caveat", "lyrics_hand"),
		VANILLA("Ванильный", "");

		private final String label;
		private final String fontName;
		LyricFontStyle(String label, String fontName) {
			this.label = label;
			this.fontName = fontName;
		}
		public String label() { return label; }
		public String fontName() { return fontName; }
		public LyricFontStyle next() {
			LyricFontStyle[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}
	}

	public enum LyricColorTheme {
		ALBUM("Под обложку"),
		YANDEX_YELLOW("Яндекс Жёлтый"),
		PURE_WHITE("Чистый белый"),
		NEON_RAINBOW("Радужный неон");

		private final String label;
		LyricColorTheme(String label) { this.label = label; }
		public String label() { return label; }
		public LyricColorTheme next() {
			LyricColorTheme[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}
	}

	public enum DefaultPhysics {
		KINETIC_POP("Кинетик"),
		HEAVY_SLAM("Тяжёлый удар"),
		DREAM_FLOAT("Полёт во сне"),
		SNOW_WALTZ("Плавный вальс"),
		SPEED_DASH("Скоростной рывок"),
		JUICY_BOUNCE("Упругий баунс"),
		BOOM_PUNCH("Взрывной поп"),
		CYBER_GLITCH("Кибер-глитч");

		private final String label;
		DefaultPhysics(String label) { this.label = label; }
		public String label() { return label; }
		public DefaultPhysics next() {
			DefaultPhysics[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}
	}

	public enum EqPreset {
		FLAT("Стандарт", 1.0f, 1.0f, 1.0f),
		BASS_HEAVY("Глубокий бас", 1.55f, 0.94f, 1.04f),
		PHONK_TRAP("Phonk / Trap", 1.65f, 0.85f, 1.28f),
		ROCK_GRUNGE("Рок / Гранж", 1.25f, 1.18f, 1.26f),
		VOCAL_CLEAR("Чистый вокал", 0.88f, 1.32f, 1.12f),
		NIGHT_LOFI("Ночной Lo-Fi", 1.20f, 0.92f, 0.58f);

		private final String label;
		private final float lowGain, midGain, highGain;
		EqPreset(String label, float lowGain, float midGain, float highGain) {
			this.label = label;
			this.lowGain = lowGain;
			this.midGain = midGain;
			this.highGain = highGain;
		}
		public String label() { return label; }
		public float lowGain() { return lowGain; }
		public float midGain() { return midGain; }
		public float highGain() { return highGain; }
		public EqPreset next() {
			EqPreset[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}
	}

	public enum SpeedMode {
		NORMAL("Обычная (1.0x)", 1.00f, "normal"),
		SLOWED("Slowed (0.82x)", 0.82f, "slowed"),
		CHILL("Chill (0.90x)", 0.90f, "chill"),
		SPED_UP("Sped Up (1.15x)", 1.15f, "spedup"),
		NIGHTCORE("Nightcore (1.25x)", 1.25f, "nightcore");

		private final String label;
		private final float rate;
		private final String cmdKey;
		SpeedMode(String label, float rate, String cmdKey) {
			this.label = label;
			this.rate = rate;
			this.cmdKey = cmdKey;
		}
		public String label() { return label; }
		public float rate() { return rate; }
		public String cmdKey() { return cmdKey; }
		public SpeedMode next() {
			SpeedMode[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}
		public static SpeedMode byKey(String key) {
			if (key == null || key.isBlank()) return NORMAL;
			String k = key.trim().toLowerCase(java.util.Locale.ROOT);
			for (SpeedMode m : values()) {
				if (m.cmdKey.equals(k) || m.name().equalsIgnoreCase(k)) return m;
			}
			return NORMAL;
		}
	}

	public enum ReverbPreset {
		OFF("Выкл", 0.0f, 0.0f, 0.26f, "off"),
		ROOM("Комната", 0.18f, 0.56f, 0.30f, "room"),
		HALL("Концерт", 0.30f, 0.74f, 0.26f, "hall"),
		SPACE("Космос (S+R)", 0.42f, 0.83f, 0.22f, "space");

		private final String label;
		private final float wetMix, feedback, damping;
		private final String cmdKey;
		ReverbPreset(String label, float wetMix, float feedback, float damping, String cmdKey) {
			this.label = label;
			this.wetMix = wetMix;
			this.feedback = feedback;
			this.damping = damping;
			this.cmdKey = cmdKey;
		}
		public String label() { return label; }
		public float wetMix() { return wetMix; }
		public float feedback() { return feedback; }
		public float damping() { return damping; }
		public String cmdKey() { return cmdKey; }
		public ReverbPreset next() {
			ReverbPreset[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}
		public static ReverbPreset byKey(String key) {
			if (key == null || key.isBlank()) return OFF;
			String k = key.trim().toLowerCase(java.util.Locale.ROOT);
			for (ReverbPreset p : values()) {
				if (p.cmdKey.equals(k) || p.name().equalsIgnoreCase(k)) return p;
			}
			return OFF;
		}
	}

	public enum WorldSpectrumStyle {
		RING("Кольцо спектра", "ring"),
		HALO("Неоновая корона", "halo"),
		AURORA("Северное сияние", "aurora");

		private final String label;
		private final String cmdKey;
		WorldSpectrumStyle(String label, String cmdKey) {
			this.label = label;
			this.cmdKey = cmdKey;
		}
		public String label() { return label; }
		public String cmdKey() { return cmdKey; }
		public WorldSpectrumStyle next() {
			WorldSpectrumStyle[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}
		public static WorldSpectrumStyle byKey(String key) {
			if (key == null || key.isBlank()) return RING;
			String k = key.trim().toLowerCase(java.util.Locale.ROOT);
			for (WorldSpectrumStyle s : values()) {
				if (s.cmdKey.equals(k) || s.name().equalsIgnoreCase(k)) return s;
			}
			return RING;
		}
	}

	// Auth
	public String yandexToken = "";
	public boolean showLoginPromptOnFirstJoin = true;

	// Audio & General
	public float volume = 0.65f;
	public float bassBoost = 0.0f;
	public EqPreset eqPreset = EqPreset.FLAT;
	public SpeedMode speedMode = SpeedMode.NORMAL;
	public ReverbPreset reverbPreset = ReverbPreset.OFF;
	public boolean audio8dMode = false;
	public boolean audioAutoNormalize = false;
	public boolean duckMinecraftMusic = true;
	public boolean notifyOnTrackChange = false;
	public boolean pauseOnGamePause = false;
	public boolean pauseOnDisconnect = true;
	public List<String> recentSearches = new ArrayList<>();
	public Map<String, Integer> perTrackOffsets = new HashMap<>();

	// HUD Player layout & style (normalized 0..1 anchor)
	public boolean hudEnabled = true;
	public float hudXPercent = 0.015f;
	public float hudYPercent = 0.025f;
	public float hudScale = 1.0f;
	public float hudWidth = 236.0f;
	public float hudOpacity = 0.88f;
	public int hudCornerRadius = 12;
	public HudStyle hudStyle = HudStyle.YANDEX_CARD;
	public boolean hudUseBlurredBackdrop = true;
	public boolean hudAlbumGlow = true;
	public boolean hudAudioVisualizer = true;
	public boolean hudShowLyricsPreview = true;
	public boolean hudShowWhenIdle = true;
	public boolean hudMarqueeScroll = true;
	public boolean hudWinterFrostOverlay = true;
	public boolean hudHideOnDebugF3 = true;
	public boolean hudHighContrast = false;
	public boolean hudBeatVignette = false;
	public boolean hudShowBpm = true;

	// 3D Volumetric World Lyrics
	public boolean lyrics3dEnabled = true;
	public LyricsMode lyrics3dMode = LyricsMode.KINETIC_WORDS;
	public LyricFontStyle lyrics3dFont = LyricFontStyle.UNBOUNDED;
	public LyricColorTheme lyrics3dColorTheme = LyricColorTheme.ALBUM;
	public DefaultPhysics lyrics3dDefaultPhysics = DefaultPhysics.KINETIC_POP;
	public float lyrics3dScale = 1.35f;
	public float lyrics3dDistance = 4.0f;
	public float lyrics3dHeightOffset = 0.60f;
	public float lyrics3dLateralSpread = 1.35f;
	public int lyrics3dExtrusionLayers = 16;
	public float lyrics3dExtrusionDepth = 0.24f;
	public float lyrics3dLifetimeSeconds = 3.4f;
	public float lyrics3dFadeOutSeconds = 0.65f;
	public float lyrics3dDriftSpeed = 0.025f;
	public int lyrics3dOffsetMs = 120;
	public boolean lyrics3dBeatPulse = true;
	public boolean lyrics3dSparkles = true;
	public boolean lyrics3dSpecialAnimations = true;
	public boolean lyrics3dAtmosphericEffects = true;
	public boolean lyrics3dIncludeUnsynced = false;
	public boolean lyrics3dDoubleSidedReadable = true;
	public int lyrics3dMaxActive = 28;
	public boolean lyrics3dAdaptiveLod = true;
	public boolean world3dSpectrumRing = false;
	public WorldSpectrumStyle world3dSpectrumStyle = WorldSpectrumStyle.RING;
	public float world3dSpectrumScale = 1.0f;

	// Multiplayer Overhead 3D Player (Global Update v1.3.0)
	public boolean overheadEnabled = true;
	public boolean overheadShareMyMusic = true;
	public boolean overheadShowSelf = true;
	public boolean overheadShowLyrics = true;
	public boolean overheadJoinToasts = true;
	public float overheadScale = 1.0f;
	public float overheadHeightOffset = 0.74f;
	public float overheadMaxDistance = 26.0f;
	public String presenceRelayHost = "";

	private transient Path filePath;

	public static NeonMusicConfig load(Path configDir) {
		Path path = configDir.resolve("neonmusic.json");
		NeonMusicConfig cfg = new NeonMusicConfig();
		if (Files.exists(path)) {
			try {
				String json = Files.readString(path, StandardCharsets.UTF_8);
				NeonMusicConfig loaded = GSON.fromJson(json, NeonMusicConfig.class);
				if (loaded != null) {
					cfg = loaded;
					if (cfg.configVersion < 2) {
						cfg.lyrics3dMode = LyricsMode.KINETIC_WORDS;
						cfg.lyrics3dFont = LyricFontStyle.UNBOUNDED;
						cfg.lyrics3dScale = 1.35f;
						cfg.lyrics3dDistance = 4.0f;
						cfg.lyrics3dExtrusionLayers = 16;
						cfg.lyrics3dExtrusionDepth = 0.24f;
						cfg.lyrics3dOffsetMs = 220;
						cfg.lyrics3dSparkles = true;
					}
					if (cfg.configVersion < 3) {
						cfg.lyrics3dLifetimeSeconds = 3.4f;
						cfg.lyrics3dFadeOutSeconds = 0.65f;
						cfg.lyrics3dLateralSpread = 1.35f;
						cfg.lyrics3dDriftSpeed = 0.025f;
						cfg.lyrics3dColorTheme = LyricColorTheme.ALBUM;
						cfg.hudCornerRadius = 12;
						cfg.hudUseBlurredBackdrop = true;
					}
					if (cfg.configVersion < 4) {
						cfg.lyrics3dOffsetMs = 120;
						cfg.lyrics3dIncludeUnsynced = false;
						cfg.lyrics3dSpecialAnimations = true;
						cfg.lyrics3dAtmosphericEffects = true;
					}
					if (cfg.configVersion < 5) {
						cfg.hudMarqueeScroll = true;
						cfg.hudWinterFrostOverlay = true;
						cfg.bassBoost = 0.0f;
					}
					if (cfg.configVersion < 6) {
						if (cfg.eqPreset == null) cfg.eqPreset = EqPreset.FLAT;
					}
					if (cfg.configVersion < 7) {
						cfg.overheadEnabled = true;
						cfg.overheadShareMyMusic = true;
						cfg.overheadShowSelf = true;
						cfg.overheadShowLyrics = true;
						cfg.overheadJoinToasts = true;
						cfg.overheadScale = 1.0f;
						cfg.overheadHeightOffset = 0.74f;
						cfg.overheadMaxDistance = 26.0f;
						if (cfg.presenceRelayHost == null) cfg.presenceRelayHost = "";
						cfg.configVersion = CURRENT_CONFIG_VERSION;
					}
				}
			} catch (Exception ignored) {
			}
		}
		cfg.filePath = path;
		cfg.clampAll();
		cfg.save();
		return cfg;
	}

	public void clampAll() {
		if (yandexToken == null) yandexToken = "";
		if (hudStyle == null) hudStyle = HudStyle.YANDEX_CARD;
		if (lyrics3dMode == null) lyrics3dMode = LyricsMode.KINETIC_WORDS;
		if (lyrics3dFont == null) lyrics3dFont = LyricFontStyle.UNBOUNDED;
		if (lyrics3dColorTheme == null) lyrics3dColorTheme = LyricColorTheme.ALBUM;
		if (lyrics3dDefaultPhysics == null) lyrics3dDefaultPhysics = DefaultPhysics.KINETIC_POP;
		if (eqPreset == null) eqPreset = EqPreset.FLAT;
		if (speedMode == null) speedMode = SpeedMode.NORMAL;
		if (reverbPreset == null) reverbPreset = ReverbPreset.OFF;
		if (world3dSpectrumStyle == null) world3dSpectrumStyle = WorldSpectrumStyle.RING;
		if (recentSearches == null) recentSearches = new ArrayList<>();
		if (perTrackOffsets == null) perTrackOffsets = new HashMap<>();
		while (recentSearches.size() > 8) recentSearches.remove(recentSearches.size() - 1);

		volume = clamp(volume, 0.0f, 1.0f);
		bassBoost = clamp(bassBoost, 0.0f, 1.0f);
		hudXPercent = clamp(hudXPercent, 0.0f, 1.0f);
		hudYPercent = clamp(hudYPercent, 0.0f, 1.0f);
		hudScale = clamp(hudScale, 0.55f, 2.2f);
		hudWidth = clamp(hudWidth, 165.0f, 360.0f);
		hudOpacity = clamp(hudOpacity, 0.2f, 1.0f);
		hudCornerRadius = Math.max(4, Math.min(20, hudCornerRadius));

		lyrics3dScale = clamp(lyrics3dScale, 0.55f, 2.8f);
		lyrics3dDistance = clamp(lyrics3dDistance, 2.2f, 10.0f);
		lyrics3dHeightOffset = clamp(lyrics3dHeightOffset, -0.6f, 3.0f);
		lyrics3dLateralSpread = clamp(lyrics3dLateralSpread, 0.5f, 3.5f);
		lyrics3dExtrusionLayers = Math.max(4, Math.min(24, lyrics3dExtrusionLayers));
		lyrics3dExtrusionDepth = clamp(lyrics3dExtrusionDepth, 0.05f, 0.45f);
		lyrics3dLifetimeSeconds = clamp(lyrics3dLifetimeSeconds, 1.2f, 10.0f);
		lyrics3dFadeOutSeconds = clamp(lyrics3dFadeOutSeconds, 0.15f, 1.8f);
		lyrics3dDriftSpeed = clamp(lyrics3dDriftSpeed, 0.0f, 0.14f);
		lyrics3dOffsetMs = Math.max(-500, Math.min(600, lyrics3dOffsetMs));
		lyrics3dMaxActive = Math.max(8, Math.min(48, lyrics3dMaxActive));
		world3dSpectrumScale = clamp(world3dSpectrumScale, 0.60f, 1.80f);

		if (presenceRelayHost == null) presenceRelayHost = "";
		overheadScale = clamp(overheadScale, 0.60f, 1.80f);
		overheadHeightOffset = clamp(overheadHeightOffset, 0.35f, 1.60f);
		overheadMaxDistance = clamp(overheadMaxDistance, 8.0f, 48.0f);
	}

	public synchronized void save() {
		clampAll();
		if (filePath == null) return;
		try {
			Files.createDirectories(filePath.getParent());
			Files.writeString(filePath, GSON.toJson(this), StandardCharsets.UTF_8);
		} catch (IOException ignored) {
		}
	}

	public void resetHudDefaults() {
		hudEnabled = true;
		hudXPercent = 0.015f;
		hudYPercent = 0.025f;
		hudScale = 1.0f;
		hudWidth = 236.0f;
		hudOpacity = 0.88f;
		hudCornerRadius = 12;
		hudStyle = HudStyle.YANDEX_CARD;
		hudUseBlurredBackdrop = true;
		hudAlbumGlow = true;
		hudAudioVisualizer = true;
		hudShowLyricsPreview = true;
		hudShowWhenIdle = true;
		hudMarqueeScroll = true;
		hudWinterFrostOverlay = true;
		hudHideOnDebugF3 = true;
		hudHighContrast = false;
		hudBeatVignette = false;
		hudShowBpm = true;
	}

	public Path getConfigDir() {
		return filePath != null ? filePath.getParent() : null;
	}

	public int getEffectiveLyricOffsetMs(String trackId) {
		int base = lyrics3dOffsetMs;
		if (trackId == null || trackId.isBlank() || perTrackOffsets == null) return base;
		String clean = com.neonmusic.api.YandexMusicApi.stripAlbumId(trackId);
		return base + perTrackOffsets.getOrDefault(clean, 0);
	}

	public synchronized void setTrackOffsetMs(String trackId, int deltaMs) {
		if (trackId == null || trackId.isBlank()) return;
		if (perTrackOffsets == null) perTrackOffsets = new HashMap<>();
		String clean = com.neonmusic.api.YandexMusicApi.stripAlbumId(trackId);
		int clamped = Math.max(-1500, Math.min(1500, deltaMs));
		if (clamped == 0) {
			perTrackOffsets.remove(clean);
		} else {
			perTrackOffsets.put(clean, clamped);
		}
		save();
	}

	public synchronized void recordSearchQuery(String query) {
		if (query == null) return;
		String clean = query.trim();
		if (clean.length() < 2) return;
		if (recentSearches == null) recentSearches = new ArrayList<>();
		recentSearches.removeIf(s -> s.equalsIgnoreCase(clean));
		recentSearches.add(0, clean);
		while (recentSearches.size() > 6) {
			recentSearches.remove(recentSearches.size() - 1);
		}
		save();
	}

	public void applyQuickPreset(String presetName) {
		switch (presetName) {
			case "minimal" -> {
				hudStyle = HudStyle.GLASS_PILL;
				hudWidth = 212.0f;
				hudScale = 0.92f;
				hudOpacity = 0.82f;
				hudAlbumGlow = false;
				hudAudioVisualizer = true;
			}
			case "vinyl" -> {
				hudStyle = HudStyle.VINYL_DISC;
				hudWidth = 248.0f;
				hudScale = 1.0f;
				hudOpacity = 0.90f;
				hudUseBlurredBackdrop = true;
				hudAlbumGlow = true;
				hudAudioVisualizer = true;
			}
			default -> resetHudDefaults();
		}
	}

	public void resetLyricsDefaults() {
		lyrics3dEnabled = true;
		lyrics3dMode = LyricsMode.KINETIC_WORDS;
		lyrics3dFont = LyricFontStyle.UNBOUNDED;
		lyrics3dColorTheme = LyricColorTheme.ALBUM;
		lyrics3dDefaultPhysics = DefaultPhysics.KINETIC_POP;
		lyrics3dScale = 1.35f;
		lyrics3dDistance = 4.0f;
		lyrics3dHeightOffset = 0.60f;
		lyrics3dLateralSpread = 1.35f;
		lyrics3dExtrusionLayers = 16;
		lyrics3dExtrusionDepth = 0.24f;
		lyrics3dLifetimeSeconds = 3.4f;
		lyrics3dFadeOutSeconds = 0.65f;
		lyrics3dDriftSpeed = 0.025f;
		lyrics3dOffsetMs = 120;
		lyrics3dBeatPulse = true;
		lyrics3dSparkles = true;
		lyrics3dSpecialAnimations = true;
		lyrics3dAtmosphericEffects = true;
		lyrics3dIncludeUnsynced = false;
		lyrics3dDoubleSidedReadable = true;
		lyrics3dMaxActive = 28;
		lyrics3dAdaptiveLod = true;
		world3dSpectrumStyle = WorldSpectrumStyle.RING;
		world3dSpectrumScale = 1.0f;
	}

	public void resetOverheadDefaults() {
		overheadEnabled = true;
		overheadShareMyMusic = true;
		overheadShowSelf = true;
		overheadShowLyrics = true;
		overheadJoinToasts = true;
		overheadScale = 1.0f;
		overheadHeightOffset = 0.74f;
		overheadMaxDistance = 26.0f;
	}

	public void resetAllKeepToken() {
		resetHudDefaults();
		resetLyricsDefaults();
		resetOverheadDefaults();
		volume = 0.65f;
		bassBoost = 0.0f;
		eqPreset = EqPreset.FLAT;
		speedMode = SpeedMode.NORMAL;
		reverbPreset = ReverbPreset.OFF;
		audio8dMode = false;
		audioAutoNormalize = false;
		duckMinecraftMusic = true;
		notifyOnTrackChange = false;
		pauseOnGamePause = false;
		pauseOnDisconnect = true;
	}

	/**
	 * Exports shareable HUD + 3D + Audio settings JSON while strictly stripping yandexToken & personal search history!
	 */
	public String exportStyleProfileJson() {
		NeonMusicConfig copy = GSON.fromJson(GSON.toJson(this), NeonMusicConfig.class);
		if (copy == null) return "{}";
		copy.yandexToken = "";
		copy.recentSearches = new ArrayList<>();
		return GSON.toJson(copy);
	}

	/**
	 * Imports a shared HUD + 3D style JSON profile while strictly preserving the local user's token & search history.
	 */
	public boolean importStyleProfileJson(String rawJson) {
		if (rawJson == null || rawJson.isBlank()) return false;
		try {
			NeonMusicConfig in = GSON.fromJson(rawJson, NeonMusicConfig.class);
			if (in == null) return false;
			this.hudEnabled = in.hudEnabled;
			this.hudXPercent = in.hudXPercent;
			this.hudYPercent = in.hudYPercent;
			this.hudScale = in.hudScale;
			this.hudWidth = in.hudWidth;
			this.hudOpacity = in.hudOpacity;
			this.hudCornerRadius = in.hudCornerRadius;
			this.hudStyle = in.hudStyle;
			this.hudUseBlurredBackdrop = in.hudUseBlurredBackdrop;
			this.hudAlbumGlow = in.hudAlbumGlow;
			this.hudAudioVisualizer = in.hudAudioVisualizer;
			this.hudShowLyricsPreview = in.hudShowLyricsPreview;
			this.hudShowWhenIdle = in.hudShowWhenIdle;
			this.hudMarqueeScroll = in.hudMarqueeScroll;
			this.hudWinterFrostOverlay = in.hudWinterFrostOverlay;
			this.hudHideOnDebugF3 = in.hudHideOnDebugF3;
			this.hudHighContrast = in.hudHighContrast;
			this.hudBeatVignette = in.hudBeatVignette;
			this.hudShowBpm = in.hudShowBpm;
			this.lyrics3dEnabled = in.lyrics3dEnabled;
			this.lyrics3dMode = in.lyrics3dMode;
			this.lyrics3dFont = in.lyrics3dFont;
			this.lyrics3dColorTheme = in.lyrics3dColorTheme;
			this.lyrics3dDefaultPhysics = in.lyrics3dDefaultPhysics;
			this.lyrics3dScale = in.lyrics3dScale;
			this.lyrics3dDistance = in.lyrics3dDistance;
			this.lyrics3dHeightOffset = in.lyrics3dHeightOffset;
			this.lyrics3dLateralSpread = in.lyrics3dLateralSpread;
			this.lyrics3dExtrusionLayers = in.lyrics3dExtrusionLayers;
			this.lyrics3dExtrusionDepth = in.lyrics3dExtrusionDepth;
			this.lyrics3dLifetimeSeconds = in.lyrics3dLifetimeSeconds;
			this.lyrics3dFadeOutSeconds = in.lyrics3dFadeOutSeconds;
			this.lyrics3dDriftSpeed = in.lyrics3dDriftSpeed;
			this.lyrics3dOffsetMs = in.lyrics3dOffsetMs;
			this.lyrics3dBeatPulse = in.lyrics3dBeatPulse;
			this.lyrics3dSparkles = in.lyrics3dSparkles;
			this.lyrics3dSpecialAnimations = in.lyrics3dSpecialAnimations;
			this.lyrics3dAtmosphericEffects = in.lyrics3dAtmosphericEffects;
			this.lyrics3dIncludeUnsynced = in.lyrics3dIncludeUnsynced;
			this.lyrics3dDoubleSidedReadable = in.lyrics3dDoubleSidedReadable;
			this.lyrics3dMaxActive = in.lyrics3dMaxActive;
			this.lyrics3dAdaptiveLod = in.lyrics3dAdaptiveLod;
			this.bassBoost = in.bassBoost;
			this.eqPreset = in.eqPreset;
			if (in.speedMode != null) this.speedMode = in.speedMode;
			if (in.reverbPreset != null) this.reverbPreset = in.reverbPreset;
			this.audio8dMode = in.audio8dMode;
			this.audioAutoNormalize = in.audioAutoNormalize;
			this.world3dSpectrumRing = in.world3dSpectrumRing;
			if (in.world3dSpectrumStyle != null) this.world3dSpectrumStyle = in.world3dSpectrumStyle;
			if (in.world3dSpectrumScale > 0.1f) this.world3dSpectrumScale = in.world3dSpectrumScale;
			this.overheadEnabled = in.overheadEnabled;
			this.overheadShowSelf = in.overheadShowSelf;
			this.overheadShowLyrics = in.overheadShowLyrics;
			this.overheadJoinToasts = in.overheadJoinToasts;
			this.overheadScale = in.overheadScale;
			this.overheadHeightOffset = in.overheadHeightOffset;
			this.overheadMaxDistance = in.overheadMaxDistance;
			clampAll();
			save();
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	private static float clamp(float v, float min, float max) {
		if (Float.isNaN(v)) return min;
		return Math.max(min, Math.min(max, v));
	}
}
