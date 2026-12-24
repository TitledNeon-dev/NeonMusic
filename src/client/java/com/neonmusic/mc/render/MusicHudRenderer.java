package com.neonmusic.mc.render;

import com.neonmusic.api.model.LyricsData;
import com.neonmusic.api.model.TrackInfo;
import com.neonmusic.audio.Mp3AudioEngine;
import com.neonmusic.audio.MusicPlayerController;
import com.neonmusic.config.NeonMusicConfig;
import com.neonmusic.lyrics.CustomTrackThemeStore;
import com.neonmusic.lyrics.SpecialTrackTheme;
import com.neonmusic.mc.CoverTextureManager;
import com.neonmusic.mc.compat.McCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.MutableComponent;

import java.util.function.Supplier;

/**
 * Sleek native-app quality Yandex Music HUD player (v2.0).
 * Features:
 * - 4 styles: Yandex Card, Compact Bar, Dynamic Pill, and Spinning Vinyl Disc
 * - Smooth animated album-art color crossfade + hardware-antialiased blurred glass backdrops
 * - Smooth marquee scrolling for long track titles/artists
 * - Live buffering shimmer wave on the progress bar
 * - Floating Volume OSD pill + subtle winter frost corner vignette during Let It Snow
 */
public class MusicHudRenderer {
	public record HudBounds(int x, int y, int width, int height, float baseW, float baseH, float scale) {
		public boolean contains(double mx, double my) {
			return mx >= x && mx <= x + width && my >= y && my <= y + height;
		}
	}

	private final MusicPlayerController controller;
	private final CoverTextureManager covers;
	private Supplier<SpecialTrackTheme> activeThemeSupplier = () -> SpecialTrackTheme.NONE;
	private Supplier<CustomTrackThemeStore.CustomThemeEntry> activeCustomThemeSupplier = () -> null;

	private volatile String toastText = "";
	private volatile long toastUntilMs = 0L;
	private volatile TrackInfo bannerTrack = null;
	private volatile long bannerUntilMs = 0L;
	private volatile float osdVolume = 0.65f;
	private volatile long volumeOsdUntilMs = 0L;
	private final float[] spectrumPeaks = new float[16];

	// Smooth animation state
	private int smoothAccent = UiRenderHelper.YM_YELLOW;
	private int smoothAccent2 = UiRenderHelper.YM_LIKE_RED;
	private float vinylAngleRad = 0.0f;
	private float vinylSpeed = 0.0f;
	private float frostAlpha = 0.0f;
	private float smoothBeatPulse = 0.0f;
	private long lastFrameNano = 0L;

	private record MarqueeState(String text, long startedAtMs) {}
	private final java.util.Map<String, MarqueeState> marqueeStates = new java.util.HashMap<>();

	public MusicHudRenderer(MusicPlayerController controller, CoverTextureManager covers) {
		this.controller = controller;
		this.covers = covers;
	}

	public void setActiveThemeSupplier(Supplier<SpecialTrackTheme> supplier) {
		this.activeThemeSupplier = supplier != null ? supplier : () -> SpecialTrackTheme.NONE;
	}

	public void setActiveCustomThemeSupplier(Supplier<CustomTrackThemeStore.CustomThemeEntry> supplier) {
		this.activeCustomThemeSupplier = supplier != null ? supplier : () -> null;
	}

	public void showToast(String message, long durationMs) {
		this.toastText = message == null ? "" : message;
		this.toastUntilMs = System.currentTimeMillis() + Math.max(1500L, durationMs);
	}

	public void showTrackBanner(TrackInfo track) {
		if (track == null) return;
		this.bannerTrack = track;
		this.bannerUntilMs = System.currentTimeMillis() + 3400L;
	}

	public void showVolumeOsd(float volume) {
		this.osdVolume = Math.max(0.0f, Math.min(1.0f, volume));
		this.volumeOsdUntilMs = System.currentTimeMillis() + 1700L;
	}

	public HudBounds computeBounds(int screenW, int screenH) {
		NeonMusicConfig cfg = controller.config();
		float baseW = cfg.hudWidth;
		float baseH = switch (cfg.hudStyle) {
			case YANDEX_CARD -> cfg.hudShowLyricsPreview ? 78.0f : 64.0f;
			case COMPACT -> 46.0f;
			case GLASS_PILL -> 38.0f;
			case VINYL_DISC -> cfg.hudShowLyricsPreview ? 74.0f : 62.0f;
			case SPECTRUM_BAR -> 64.0f;
		};
		float scale = cfg.hudScale;
		int scaledW = Math.max(40, Math.round(baseW * scale));
		int scaledH = Math.max(24, Math.round(baseH * scale));

		int maxX = Math.max(0, screenW - scaledW);
		int maxY = Math.max(0, screenH - scaledH);
		int x = Math.round(cfg.hudXPercent * maxX);
		int y = Math.round(cfg.hudYPercent * maxY);
		return new HudBounds(x, y, scaledW, scaledH, baseW, baseH, scale);
	}

	public void renderHudOverlay(GuiGraphicsExtractor g) {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || g.guiRenderState.isHudHidden) {
			return;
		}
		RetinaUiAssets.ensureInitialized();
		tickSmoothVisuals();

		NeonMusicConfig cfg = controller.config();
		// Subtle personal winter frost corner shimmer while Let It Snow! snowfall is active
		if (cfg.lyrics3dAtmosphericEffects && cfg.hudWinterFrostOverlay && frostAlpha > 0.01f) {
			renderWinterFrostVignette(g, g.guiWidth(), g.guiHeight(), frostAlpha);
		}
		// Optional beat-reactive album-colored screen edge glow on heavy bass hits (v1.3.2)
		if (cfg.hudBeatVignette && smoothBeatPulse > 0.02f) {
			renderBeatEdgeVignette(g, g.guiWidth(), g.guiHeight(), smoothAccent, smoothAccent2, smoothBeatPulse);
		}

		renderVolumeOsd(g, mc.font, g.guiWidth());
		renderTrackChangeBanner(g, mc.font, g.guiWidth());
		renderToast(g, mc.font, g.guiWidth());

		if (!cfg.hudEnabled) {
			return;
		}
		if (cfg.hudHideOnDebugF3 && McCompat.isDebugOverlayVisible()) {
			return;
		}
		if (McCompat.currentScreen() instanceof com.neonmusic.mc.screen.HudEditorScreen) {
			return;
		}
		TrackInfo track = controller.getCurrentTrack();
		if (track == null && !cfg.hudShowWhenIdle) {
			return;
		}
		renderPlayerAtConfiguredPos(g, false);
	}

	private void tickSmoothVisuals() {
		long now = System.nanoTime();
		float dt = lastFrameNano == 0L ? 0.016f : Math.min(0.06f, Math.max(0.001f, (now - lastFrameNano) / 1_000_000_000.0f));
		lastFrameNano = now;

		TrackInfo track = controller.getCurrentTrack();
		String coverUrl = track != null ? track.coverUrl(200) : null;
		CoverTextureManager.CoverEntry coverEntry = coverUrl != null ? covers.getOrLoad(coverUrl) : null;
		int targetAccent = coverEntry != null ? coverEntry.primaryColor() : UiRenderHelper.YM_YELLOW;
		int targetAccent2 = coverEntry != null ? coverEntry.secondaryColor() : UiRenderHelper.YM_LIKE_RED;

		float colorT = Math.min(1.0f, dt * 5.0f);
		smoothAccent = UiRenderHelper.lerpColor(smoothAccent, targetAccent, colorT);
		smoothAccent2 = UiRenderHelper.lerpColor(smoothAccent2, targetAccent2, colorT);

		boolean spinning = controller.audio().isPlaying();
		float targetSpeed = spinning ? 1.55f : 0.0f;
		vinylSpeed += (targetSpeed - vinylSpeed) * Math.min(1.0f, dt * 4.2f);
		vinylAngleRad = (vinylAngleRad + vinylSpeed * dt) % (float) (Math.PI * 2.0);

		CustomTrackThemeStore.CustomThemeEntry custom = activeCustomThemeSupplier.get();
		boolean snowActive = activeThemeSupplier.get().hasFrostVignette()
			|| (custom != null && custom.resolvedAtmosphere() == CustomTrackThemeStore.Atmosphere.SNOW);
		float targetFrost = snowActive ? 1.0f : 0.0f;
		frostAlpha += (targetFrost - frostAlpha) * Math.min(1.0f, dt * 1.4f);

		float rawBeat = controller.audio().isPlaying() ? Math.max(0.0f, (controller.audio().getBeatEnergy() - 0.30f) / 0.70f) : 0.0f;
		if (rawBeat > smoothBeatPulse) {
			smoothBeatPulse += (rawBeat - smoothBeatPulse) * Math.min(1.0f, dt * 16.0f);
		} else {
			smoothBeatPulse += (rawBeat - smoothBeatPulse) * Math.min(1.0f, dt * 4.2f);
		}
	}

	public void renderPlayerAtConfiguredPos(GuiGraphicsExtractor g, boolean editorPreview) {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null) return;
		RetinaUiAssets.ensureInitialized();
		if (editorPreview) {
			tickSmoothVisuals();
		}
		Font font = mc.font;
		HudBounds bounds = computeBounds(g.guiWidth(), g.guiHeight());
		NeonMusicConfig cfg = controller.config();

		TrackInfo track = controller.getCurrentTrack();
		Mp3AudioEngine audio = controller.audio();
		float opacity = cfg.hudOpacity;

		String coverUrl = track != null ? track.coverUrl(200) : null;
		CoverTextureManager.CoverEntry coverEntry = coverUrl != null ? covers.getOrLoad(coverUrl) : null;
		int accent = cfg.hudHighContrast ? UiRenderHelper.ensureHighContrast(smoothAccent) : smoothAccent;
		int accent2 = cfg.hudHighContrast ? UiRenderHelper.ensureHighContrast(smoothAccent2) : smoothAccent2;
		if (cfg.hudHighContrast) {
			opacity = Math.max(0.95f, opacity);
		}

		float beat = audio.getBeatEnergy();
		float[] bands = audio.getVisualizerBandsSnapshot();
		boolean isPlaying = audio.isPlaying();
		boolean isBuffering = audio.isBuffering();

		if (editorPreview && track == null) {
			long now = System.currentTimeMillis();
			beat = 0.25f + 0.20f * (float) Math.sin(now * 0.005);
			for (int i = 0; i < bands.length; i++) {
				bands[i] = 0.20f + 0.55f * (float) Math.abs(Math.sin(now * 0.0045 + i * 0.55));
			}
			isPlaying = true;
			isBuffering = false;
			vinylAngleRad = (float) ((now * 0.0014) % (Math.PI * 2.0));
		}

		g.pose().pushMatrix();
		g.pose().translate(bounds.x(), bounds.y());
		g.pose().scale(bounds.scale(), bounds.scale());

		int w = Math.round(bounds.baseW());
		int h = Math.round(bounds.baseH());

		switch (cfg.hudStyle) {
			case YANDEX_CARD -> renderYandexCard(g, font, bounds, w, h, opacity, track, coverEntry, accent, accent2, beat, bands, isPlaying, isBuffering, editorPreview);
			case COMPACT -> renderCompactBar(g, font, bounds, w, h, opacity, track, coverEntry, accent, accent2, beat, bands, isBuffering, editorPreview);
			case GLASS_PILL -> renderDynamicPill(g, font, bounds, w, h, opacity, track, coverEntry, accent, accent2, beat, bands, isBuffering, editorPreview);
			case VINYL_DISC -> renderVinylCard(g, font, bounds, w, h, opacity, track, coverEntry, accent, accent2, beat, bands, isPlaying, isBuffering, editorPreview);
			case SPECTRUM_BAR -> renderSpectrumBarCard(g, font, bounds, w, h, opacity, track, coverEntry, accent, accent2, beat, bands, isBuffering, editorPreview);
		}

		g.pose().popMatrix();
	}

	private void renderYandexCard(
		GuiGraphicsExtractor g, Font font, HudBounds bounds, int w, int h, float opacity,
		TrackInfo track, CoverTextureManager.CoverEntry cover,
		int accent, int accent2, float beat, float[] bands,
		boolean isPlaying, boolean isBuffering, boolean editorPreview
	) {
		NeonMusicConfig cfg = controller.config();
		int radius = cfg.hudCornerRadius;

		if (cfg.hudAlbumGlow) {
			int glowA = Math.round((42 + beat * 40) * opacity);
			RetinaUiAssets.drawRadialGlow(g, 34, h / 2, 56, 46, UiRenderHelper.withAlpha(accent, glowA));
		}

		if (!cfg.hudHighContrast && cfg.hudUseBlurredBackdrop && cover != null && cover.blurredBackdrop() != null) {
			RetinaUiAssets.blitFull(g, cover.blurredBackdrop(), 0, 0, w, h, UiRenderHelper.withAlpha(0xFFFFFF, opacity));
		} else {
			RetinaUiAssets.drawSmoothRoundedRect(g, 0, 0, w, h, radius, UiRenderHelper.withAlpha(cfg.hudHighContrast ? 0x09090D : 0x131317, opacity));
			RetinaUiAssets.drawSmoothRoundedBorder(g, 0, 0, w, h, radius, UiRenderHelper.withAlpha(0xFFFFFF, (cfg.hudHighContrast ? 0.36f : 0.10f) * opacity));
		}

		int coverSize = 44;
		drawCoverArt(g, 8, 8, coverSize, cover, accent, accent2);

		int tx = 62;
		int rightW = w - tx - 10;

		int rightIconsW = 0;
		if (track != null && controller.isTrackLiked(track)) {
			RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.HEART_FILLED, w - 19, 9, 10, UiRenderHelper.YM_LIKE_RED);
			rightIconsW += 14;
		}
		if (cfg.lyrics3dEnabled && track != null && controller.getCurrentLyrics() != null && !controller.getCurrentLyrics().isEmpty()) {
			RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.CUBE_3D, w - 19 - rightIconsW, 9, 10, UiRenderHelper.withAlpha(accent, 0.92f));
			rightIconsW += 14;
		}

		String contextLabel = resolveContextLabel(track, editorPreview);
		int ctxColor = (controller.isWaveMode() || (editorPreview && track == null)) ? UiRenderHelper.YM_YELLOW : UiRenderHelper.YM_TEXT_MUTED;
		int ctxX = tx;
		if (controller.isWaveMode() || (editorPreview && track == null)) {
			RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.WAVE, tx, 9, 9, UiRenderHelper.YM_YELLOW);
			ctxX += 12;
		}
		g.text(font, UiRenderHelper.fitUiText(font, contextLabel, rightW - rightIconsW - (ctxX - tx), ctxColor),
			ctxX, 9, ctxColor, false);

		String title = track != null ? track.title() : (editorPreview ? "Звёздное лето — Специальный микс" : "Ничего не играет");
		String artist = track != null ? track.artistsDisplay()
			: (editorPreview ? "NeonMusic • Перетащите плеер" : "Нажмите [M] чтобы открыть плеер");

		int visW = cfg.hudAudioVisualizer ? 30 : 0;
		int mutedCol = cfg.hudHighContrast ? 0xFFD6D6E2 : UiRenderHelper.YM_TEXT_MUTED;
		drawMarqueeText(g, font, "title", title, tx, 21, rightW, cfg.hudHighContrast ? 0xFFFFFFFF : UiRenderHelper.YM_TEXT, cfg.hudMarqueeScroll, false);
		drawMarqueeText(g, font, "artist", artist, tx, 33, rightW - visW, mutedCol, cfg.hudMarqueeScroll, false);

		if (cfg.hudAudioVisualizer) {
			drawSmoothEqualizer(g, w - 34, 31, 24, 11, bands, UiRenderHelper.YM_YELLOW, accent, 5);
		}

		long posMs = track != null ? controller.audio().getPositionMs() : (editorPreview ? 84_000L : 0L);
		long durMs = track != null ? Math.max(1L, track.durationMs()) : (editorPreview ? 215_000L : 1L);
		float progress = track != null || editorPreview ? Math.min(1.0f, (float) posMs / durMs) : 0.0f;

		int barY = 56;
		RetinaUiAssets.Icon stateIcon = isPlaying ? RetinaUiAssets.Icon.PAUSE : RetinaUiAssets.Icon.PLAY;
		RetinaUiAssets.drawIcon(g, stateIcon, 9, barY - 3, 8, UiRenderHelper.YM_TEXT);

		MutableComponent lt = UiRenderHelper.uiText(UiRenderHelper.formatTime(posMs), UiRenderHelper.YM_TEXT_MUTED);
		MutableComponent rt = UiRenderHelper.uiText((track != null || editorPreview) ? UiRenderHelper.formatTime(durMs) : "0:00", UiRenderHelper.YM_TEXT_MUTED);
		int ltW = font.width(lt);
		int rtW = font.width(rt);
		int barX = 21 + ltW + 5;
		int barW = Math.max(24, w - barX - rtW - 14);

		g.text(font, lt, 21, barY - 3, UiRenderHelper.YM_TEXT_MUTED, false);
		drawProgressOrShimmer(g, barX, barY, barW, 3, progress, isBuffering, UiRenderHelper.YM_YELLOW);
		g.text(font, rt, w - 9 - rtW, barY - 3, UiRenderHelper.YM_TEXT_MUTED, false);

		if (cfg.hudShowLyricsPreview) {
			String lyricLine = resolveActiveLyricLine(posMs, editorPreview);
			if (!lyricLine.isBlank()) {
				drawMarqueeText(g, font, "lyric", lyricLine, 10, 65, w - 20, UiRenderHelper.YM_YELLOW_HOVER, cfg.hudMarqueeScroll, true);
			} else {
				String hint = track != null ? "Нажмите [M] • [H] редактор" : "Нажмите [M] чтобы открыть";
				g.text(font, UiRenderHelper.fitUiText(font, hint, w - 20, UiRenderHelper.YM_TEXT_DIM),
					10, 65, UiRenderHelper.YM_TEXT_DIM, false);
			}
		}
	}

	/**
	 * 4th HUD Style: Spinning Vinyl Disc player with rotating album record grooves & center art!
	 */
	private void renderVinylCard(
		GuiGraphicsExtractor g, Font font, HudBounds bounds, int w, int h, float opacity,
		TrackInfo track, CoverTextureManager.CoverEntry cover,
		int accent, int accent2, float beat, float[] bands,
		boolean isPlaying, boolean isBuffering, boolean editorPreview
	) {
		NeonMusicConfig cfg = controller.config();
		int radius = Math.max(14, cfg.hudCornerRadius);

		if (cfg.hudAlbumGlow) {
			RetinaUiAssets.drawRadialGlow(g, 32, h / 2, 52, 44, UiRenderHelper.withAlpha(accent, Math.round((44 + beat * 42) * opacity)));
		}

		if (!cfg.hudHighContrast && cfg.hudUseBlurredBackdrop && cover != null && cover.blurredBackdrop() != null) {
			RetinaUiAssets.blitFull(g, cover.blurredBackdrop(), 0, 0, w, h, UiRenderHelper.withAlpha(0xFFFFFF, opacity));
		} else {
			RetinaUiAssets.drawSmoothRoundedRect(g, 0, 0, w, h, radius, UiRenderHelper.withAlpha(cfg.hudHighContrast ? 0x09090D : 0x111116, opacity));
			RetinaUiAssets.drawSmoothRoundedBorder(g, 0, 0, w, h, radius, UiRenderHelper.withAlpha(0xFFFFFF, (cfg.hudHighContrast ? 0.36f : 0.12f) * opacity));
		}

		// Spinning 46x46 vinyl disc on the left
		int discSize = 46;
		int discX = 8;
		int discY = (cfg.hudShowLyricsPreview ? 7 : (h - discSize) / 2);
		int cx = discX + discSize / 2;
		int cy = discY + discSize / 2;

		// Outer vinyl platter + subtle groove rings
		RetinaUiAssets.drawCircle(g, discX, discY, discSize, 0xFF0A0A0D);
		RetinaUiAssets.drawCircle(g, discX + 3, discY + 3, discSize - 6, 0xFF191920);
		RetinaUiAssets.drawCircle(g, discX + 5, discY + 5, discSize - 10, 0xFF0E0E13);
		RetinaUiAssets.drawCircle(g, discX + 8, discY + 8, discSize - 16, UiRenderHelper.withAlpha(accent, 0.35f));

		// Rotating center album label!
		g.pose().pushMatrix();
		g.pose().translate(cx, cy);
		g.pose().rotate(vinylAngleRad);
		int labelSize = 24;
		drawCoverArt(g, -labelSize / 2, -labelSize / 2, labelSize, cover, accent, accent2);
		// Spindle hole in dead center
		RetinaUiAssets.drawCircle(g, -3, -3, 6, 0xFF0A0A0D);
		RetinaUiAssets.drawCircle(g, -1, -1, 2, 0xCCFFFFFF);
		g.pose().popMatrix();

		int tx = discX + discSize + 10;
		int rightW = w - tx - 10;
		String title = track != null ? track.title() : (editorPreview ? "Звёздное лето" : "Ничего не играет");
		String artist = track != null ? track.artistsDisplay() : (editorPreview ? "Виниловый режим" : "Нажмите [M]");

		drawMarqueeText(g, font, "title", title, tx, 11, rightW - 14, UiRenderHelper.YM_TEXT, cfg.hudMarqueeScroll, false);
		if (track != null && controller.isTrackLiked(track)) {
			RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.HEART_FILLED, w - 19, 10, 10, UiRenderHelper.YM_LIKE_RED);
		}
		int visW = cfg.hudAudioVisualizer ? 30 : 0;
		drawMarqueeText(g, font, "artist", artist, tx, 23, rightW - visW, UiRenderHelper.YM_TEXT_MUTED, cfg.hudMarqueeScroll, false);
		if (cfg.hudAudioVisualizer) {
			drawSmoothEqualizer(g, w - 34, 21, 24, 12, bands, UiRenderHelper.YM_YELLOW, accent, 5);
		}

		long posMs = track != null ? controller.audio().getPositionMs() : (editorPreview ? 84_000L : 0L);
		long durMs = track != null ? Math.max(1L, track.durationMs()) : (editorPreview ? 215_000L : 1L);
		float progress = track != null || editorPreview ? Math.min(1.0f, (float) posMs / durMs) : 0.0f;
		drawProgressOrShimmer(g, tx, 40, rightW, 3, progress, isBuffering, accent);

		MutableComponent lt = UiRenderHelper.uiText(UiRenderHelper.formatTime(posMs), UiRenderHelper.YM_TEXT_DIM);
		MutableComponent rt = UiRenderHelper.uiText((track != null || editorPreview) ? UiRenderHelper.formatTime(durMs) : "0:00", UiRenderHelper.YM_TEXT_DIM);
		g.text(font, lt, tx, 46, UiRenderHelper.YM_TEXT_DIM, false);
		g.text(font, rt, tx + rightW - font.width(rt), 46, UiRenderHelper.YM_TEXT_DIM, false);

		if (cfg.hudShowLyricsPreview) {
			String lyricLine = resolveActiveLyricLine(posMs, editorPreview);
			if (!lyricLine.isBlank()) {
				drawMarqueeText(g, font, "lyric", lyricLine, 10, 61, w - 20, UiRenderHelper.YM_YELLOW_HOVER, cfg.hudMarqueeScroll, true);
			} else {
				String hint = track != null ? "Нажмите [M] • [H] редактор" : "Нажмите [M] чтобы открыть";
				g.text(font, UiRenderHelper.fitUiText(font, hint, w - 20, UiRenderHelper.YM_TEXT_DIM),
					10, 61, UiRenderHelper.YM_TEXT_DIM, false);
			}
		}
	}

	private void renderCompactBar(
		GuiGraphicsExtractor g, Font font, HudBounds bounds, int w, int h, float opacity,
		TrackInfo track, CoverTextureManager.CoverEntry cover,
		int accent, int accent2, float beat, float[] bands,
		boolean isBuffering, boolean editorPreview
	) {
		NeonMusicConfig cfg = controller.config();
		int radius = Math.min(cfg.hudCornerRadius, 14);
		if (cfg.hudAlbumGlow) {
			RetinaUiAssets.drawRadialGlow(g, 24, h / 2, 42, 32, UiRenderHelper.withAlpha(accent, Math.round((34 + beat * 32) * opacity)));
		}
		if (!cfg.hudHighContrast && cfg.hudUseBlurredBackdrop && cover != null && cover.blurredBackdrop() != null) {
			RetinaUiAssets.blitFull(g, cover.blurredBackdrop(), 0, 0, w, h, UiRenderHelper.withAlpha(0xFFFFFF, opacity));
		} else {
			RetinaUiAssets.drawSmoothRoundedRect(g, 0, 0, w, h, radius, UiRenderHelper.withAlpha(cfg.hudHighContrast ? 0x09090D : 0x131317, opacity));
			RetinaUiAssets.drawSmoothRoundedBorder(g, 0, 0, w, h, radius, UiRenderHelper.withAlpha(0xFFFFFF, (cfg.hudHighContrast ? 0.36f : 0.10f) * opacity));
		}

		drawCoverArt(g, 6, 5, 32, cover, accent, accent2);

		int tx = 46;
		int tw = w - tx - (cfg.hudAudioVisualizer ? 36 : 10);
		String title = track != null ? track.title() : (editorPreview ? "Звёздное лето" : "Яндекс Музыка");
		String artist = track != null ? track.artistsDisplay() : (editorPreview ? "Компактный режим" : "Нажмите [M]");

		drawMarqueeText(g, font, "title", title, tx, 9, tw, UiRenderHelper.YM_TEXT, cfg.hudMarqueeScroll, false);
		drawMarqueeText(g, font, "artist", artist, tx, 21, tw, UiRenderHelper.YM_TEXT_MUTED, cfg.hudMarqueeScroll, false);

		if (cfg.hudAudioVisualizer) {
			drawSmoothEqualizer(g, w - 32, 13, 24, 14, bands, UiRenderHelper.YM_YELLOW, accent, 5);
		}

		long posMs = track != null ? controller.audio().getPositionMs() : (editorPreview ? 84_000L : 0L);
		long durMs = track != null ? Math.max(1L, track.durationMs()) : (editorPreview ? 215_000L : 1L);
		float progress = track != null || editorPreview ? Math.min(1.0f, (float) posMs / durMs) : 0.0f;
		drawProgressOrShimmer(g, 8, h - 5, w - 16, 2, progress, isBuffering, UiRenderHelper.YM_YELLOW);
	}

	private void renderDynamicPill(
		GuiGraphicsExtractor g, Font font, HudBounds bounds, int w, int h, float opacity,
		TrackInfo track, CoverTextureManager.CoverEntry cover,
		int accent, int accent2, float beat, float[] bands,
		boolean isBuffering, boolean editorPreview
	) {
		NeonMusicConfig cfg = controller.config();
		int radius = h / 2;
		if (cfg.hudAlbumGlow) {
			RetinaUiAssets.drawRadialGlow(g, 20, h / 2, 34, 26, UiRenderHelper.withAlpha(accent, Math.round((32 + beat * 36) * opacity)));
		}
		if (cfg.hudUseBlurredBackdrop && cover != null && cover.blurredBackdrop() != null) {
			RetinaUiAssets.blitFull(g, cover.blurredBackdrop(), 0, 0, w, h, UiRenderHelper.withAlpha(0xFFFFFF, opacity));
		} else {
			RetinaUiAssets.drawSmoothRoundedRect(g, 0, 0, w, h, radius, UiRenderHelper.withAlpha(0x0E0E12, opacity));
			RetinaUiAssets.drawSmoothRoundedBorder(g, 0, 0, w, h, radius, UiRenderHelper.withAlpha(0xFFFFFF, 0.12f * opacity));
		}

		int covSize = h - 10;
		drawCoverArt(g, 6, 5, covSize, cover, accent, accent2);

		int tx = 6 + covSize + 8;
		int tw = w - tx - (cfg.hudAudioVisualizer ? 38 : 14);
		String title = track != null ? track.title() : (editorPreview ? "Звёздное лето" : "NeonMusic");
		String artist = track != null ? track.artistsDisplay() : (editorPreview ? "Капсула" : "Яндекс Музыка [M]");

		drawMarqueeText(g, font, "title", title, tx, 7, tw, UiRenderHelper.YM_TEXT, cfg.hudMarqueeScroll, false);
		drawMarqueeText(g, font, "artist", artist, tx, 18, tw, UiRenderHelper.YM_TEXT_MUTED, cfg.hudMarqueeScroll, false);

		if (cfg.hudAudioVisualizer) {
			drawSmoothEqualizer(g, w - 34, 11, 22, 13, bands, UiRenderHelper.YM_YELLOW, accent, 5);
		}

		long posMs = track != null ? controller.audio().getPositionMs() : (editorPreview ? 84_000L : 0L);
		long durMs = track != null ? Math.max(1L, track.durationMs()) : (editorPreview ? 215_000L : 1L);
		float progress = track != null || editorPreview ? Math.min(1.0f, (float) posMs / durMs) : 0.0f;
		drawProgressOrShimmer(g, 14, h - 3, w - 28, 2, progress, isBuffering, UiRenderHelper.YM_YELLOW);
	}

	/**
	 * 5th HUD Style (Global Update v1.1.0): Wide 16-band real-time Goertzel DFT Spectrum Bar with peak-hold caps!
	 */
	private void renderSpectrumBarCard(
		GuiGraphicsExtractor g, Font font, HudBounds bounds, int w, int h, float opacity,
		TrackInfo track, CoverTextureManager.CoverEntry cover,
		int accent, int accent2, float beat, float[] bands,
		boolean isBuffering, boolean editorPreview
	) {
		NeonMusicConfig cfg = controller.config();
		int radius = cfg.hudCornerRadius;
		if (cfg.hudAlbumGlow) {
			RetinaUiAssets.drawRadialGlow(g, w / 2, h / 2, w / 2 + 12, 34, UiRenderHelper.withAlpha(accent, Math.round((30 + beat * 36) * opacity)));
		}
		if (!cfg.hudHighContrast && cfg.hudUseBlurredBackdrop && cover != null && cover.blurredBackdrop() != null) {
			RetinaUiAssets.blitFull(g, cover.blurredBackdrop(), 0, 0, w, h, UiRenderHelper.withAlpha(0xFFFFFF, opacity));
		} else {
			RetinaUiAssets.drawSmoothRoundedRect(g, 0, 0, w, h, radius, UiRenderHelper.withAlpha(cfg.hudHighContrast ? 0x09090D : 0x101016, opacity));
			RetinaUiAssets.drawSmoothRoundedBorder(g, 0, 0, w, h, radius, UiRenderHelper.withAlpha(0xFFFFFF, (cfg.hudHighContrast ? 0.36f : 0.12f) * opacity));
		}

		// Top row: cover + title/artist + timestamps
		drawCoverArt(g, 8, 7, 26, cover, accent, accent2);
		int tx = 40;
		int tw = w - tx - 44;
		String title = track != null ? track.title() : (editorPreview ? "Звёздное лето" : "Спектр-бар");
		String artist = track != null ? track.artistsDisplay() : (editorPreview ? "16-полосный Goertzel DFT" : "Нажмите [M]");
		drawMarqueeText(g, font, "title", title, tx, 8, tw, UiRenderHelper.YM_TEXT, cfg.hudMarqueeScroll, false);
		drawMarqueeText(g, font, "artist", artist, tx, 20, tw, UiRenderHelper.YM_TEXT_MUTED, cfg.hudMarqueeScroll, false);

		long posMs = track != null ? controller.audio().getPositionMs() : (editorPreview ? 84_000L : 0L);
		long durMs = track != null ? Math.max(1L, track.durationMs()) : (editorPreview ? 215_000L : 1L);
		MutableComponent timeC = UiRenderHelper.uiText(UiRenderHelper.formatTime(posMs), UiRenderHelper.YM_YELLOW);
		g.text(font, timeC, w - 8 - font.width(timeC), 14, UiRenderHelper.YM_YELLOW, false);

		// Full-width 16-band dancing spectrum with smooth peak caps!
		int spX = 8, spY = 36, spW = w - 16, spH = 19;
		int bars = Math.min(16, bands.length);
		int gap = 2;
		int barW = Math.max(2, (spW - gap * (bars - 1)) / bars);
		for (int i = 0; i < bars; i++) {
			float lvl = bands[i];
			if (lvl > spectrumPeaks[i]) spectrumPeaks[i] = lvl;
			else spectrumPeaks[i] = Math.max(lvl, spectrumPeaks[i] - 0.015f);

			int bh = Math.max(2, Math.round(2 + lvl * (spH - 3)));
			int bx = spX + i * (barW + gap);
			int by = spY + spH - bh;
			int col = UiRenderHelper.lerpColor(UiRenderHelper.YM_YELLOW, accent, (float) i / Math.max(1, bars - 1));
			RetinaUiAssets.drawSmoothRoundedRect(g, bx, by, barW, bh, 1, col);

			int peakY = spY + spH - Math.max(2, Math.round(2 + spectrumPeaks[i] * (spH - 3))) - 2;
			RetinaUiAssets.drawSmoothRoundedRect(g, bx, Math.max(spY, peakY), barW, 2, 1, 0xCCFFFFFF);
		}

		float progress = track != null || editorPreview ? Math.min(1.0f, (float) posMs / durMs) : 0.0f;
		drawProgressOrShimmer(g, 8, h - 5, w - 16, 2, progress, isBuffering, UiRenderHelper.YM_YELLOW);
	}

	/**
	 * Smooth, sub-pixel seamless marquee ticker anchored strictly in local HUD coordinates.
	 * NOTE: MC 26.4 GuiGraphicsExtractor.enableScissor() automatically applies g.pose() (translate + scale),
	 * so scissor coordinates MUST be local HUD coords (never pre-transformed by bounds.x()/bounds.scale()!).
	 * Resets cleanly to offset 0 whenever the track title or lyric line changes.
	 */
	private void drawMarqueeText(
		GuiGraphicsExtractor g, Font font, String slotKey,
		String text, int localX, int localY, int maxWidth, int color, boolean allowMarquee, boolean fastLyric
	) {
		if (text == null || text.isEmpty() || maxWidth <= 8) return;
		MutableComponent full = UiRenderHelper.uiText(text, color);
		int fullW = font.width(full);
		if (!allowMarquee || fullW <= maxWidth) {
			g.text(font, UiRenderHelper.fitUiText(font, text, maxWidth, color), localX, localY, color, false);
			return;
		}

		long now = System.currentTimeMillis();
		MarqueeState prev = marqueeStates.get(slotKey);
		if (prev == null || !text.equals(prev.text())) {
			prev = new MarqueeState(text, now);
			marqueeStates.put(slotKey, prev);
		}

		int gap = 28;
		int loopDist = fullW + gap;
		double speedPxPerSec = fastLyric ? 34.0 : 24.0;
		double pauseSec = fastLyric ? 0.55 : 1.35;
		double scrollSec = loopDist / speedPxPerSec;
		double cycleSec = pauseSec + scrollSec;

		double elapsedSec = Math.max(0.0, (now - prev.startedAtMs()) * 0.001) % cycleSec;
		double offset = (elapsedSec <= pauseSec) ? 0.0 : ((elapsedSec - pauseSec) * speedPxPerSec);

		// Local-space scissor box (GuiGraphicsExtractor applies the active HUD translate + scale matrix!)
		g.enableScissor(localX, localY - 2, localX + maxWidth, localY + font.lineHeight + 3);
		g.pose().pushMatrix();
		g.pose().translate(-(float) offset, 0.0f);
		g.text(font, full, localX, localY, color, false);
		if (offset > 0.5 && (localX + loopDist - offset) < (localX + maxWidth)) {
			g.text(font, full, localX + loopDist, localY, color, false);
		}
		g.pose().popMatrix();
		g.disableScissor();
	}

	private static void drawProgressOrShimmer(
		GuiGraphicsExtractor g, int x, int y, int w, int h, float progress, boolean buffering, int fillCol
	) {
		if (!buffering) {
			UiRenderHelper.drawProgressBar(g, x, y, w, h, progress, 0x33FFFFFF, fillCol, false);
			return;
		}
		int r = Math.max(1, h / 2);
		RetinaUiAssets.drawSmoothRoundedRect(g, x, y, w, h, r, 0x2EFFFFFF);
		float phase = (System.currentTimeMillis() % 1100L) / 1100.0f;
		int segW = Math.max(14, Math.round(w * 0.34f));
		int segX = x + Math.round((w - segW) * phase);
		RetinaUiAssets.drawSmoothRoundedRect(g, segX, y, segW, h, r, fillCol);
	}

	private String resolveContextLabel(TrackInfo track, boolean editorPreview) {
		long sleepRem = controller.getSleepTimerRemainingSec();
		String sleepPrefix = sleepRem > 0L ? ("Сон " + UiRenderHelper.formatTime(sleepRem * 1000L) + " • ") : "";
		String loopPrefix = controller.audio().isLoopActive() ? "A–B • " : "";
		NeonMusicConfig.SpeedMode sm = controller.config().speedMode;
		String speedPrefix = (sm != null && sm != NeonMusicConfig.SpeedMode.NORMAL)
			? (String.format(java.util.Locale.ROOT, "%.2fx • ", sm.rate())) : "";
		String fxPrefix = (controller.config().audio8dMode ? "8D • " : "")
			+ (controller.config().reverbPreset != null && controller.config().reverbPreset != NeonMusicConfig.ReverbPreset.OFF ? "Rev • " : "");
		int liveBpm = controller.config().hudShowBpm ? controller.audio().getEstimatedBpm() : 0;
		String bpmPrefix = liveBpm > 0 ? (liveBpm + " BPM • ") : "";
		String prefix = sleepPrefix + loopPrefix + speedPrefix + fxPrefix + bpmPrefix;
		if (track == null && !editorPreview) {
			return prefix + (controller.isLoggedIn() ? "Яндекс Музыка" : "Войдите через [M]");
		}
		CustomTrackThemeStore.CustomThemeEntry activeCustom = activeCustomThemeSupplier.get();
		if (activeCustom != null) {
			return prefix + activeCustom.displayBadge();
		}
		SpecialTrackTheme activeSpecial = activeThemeSupplier.get();
		if (activeSpecial != SpecialTrackTheme.NONE && !activeSpecial.displayBadge().isBlank()) {
			return prefix + activeSpecial.displayBadge();
		}
		if (controller.isWaveMode() || (editorPreview && track == null)) {
			return prefix + "Моя волна";
		}
		if (!controller.getCurrentContextName().isBlank()) {
			return prefix + controller.getCurrentContextName();
		}
		return prefix + "Яндекс Музыка";
	}

	public static void drawCoverArt(
		GuiGraphicsExtractor g, int x, int y, int size,
		CoverTextureManager.CoverEntry cover, int accent, int accent2
	) {
		if (cover != null && cover.texture() != null) {
			RetinaUiAssets.blitFull(g, cover.texture(), x, y, size, size, 0xFFFFFFFF);
		} else {
			RetinaUiAssets.drawSmoothRoundedRect(g, x, y, size, size, Math.max(4, size / 6), 0xFF1F1F26);
			int iconS = Math.max(10, size / 2);
			RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.NOTE,
				x + (size - iconS) / 2, y + (size - iconS) / 2, iconS, UiRenderHelper.YM_YELLOW);
		}
	}

	private static void drawSmoothEqualizer(
		GuiGraphicsExtractor g, int x, int y, int w, int h,
		float[] bands, int c1, int c2, int bars
	) {
		int gap = 2;
		int barW = Math.max(2, (w - gap * (bars - 1)) / bars);
		int stride = Math.max(1, bands.length / bars);
		for (int i = 0; i < bars; i++) {
			float level = bands[Math.min(bands.length - 1, i * stride)];
			int barH = Math.max(2, Math.round(2 + level * (h - 2)));
			int bx = x + i * (barW + gap);
			int by = y + h - barH;
			int col = UiRenderHelper.lerpColor(c1, c2, (float) i / Math.max(1, bars - 1));
			RetinaUiAssets.drawSmoothRoundedRect(g, bx, by, barW, barH, 1, col);
		}
	}

	/**
	 * Ultra-subtle frosty ice vignette at the 4 corners during Let It Snow! personal snowfall.
	 */
	private static void renderWinterFrostVignette(GuiGraphicsExtractor g, int sw, int sh, float alpha) {
		int col = UiRenderHelper.withAlpha(0xFF9BE8FF, alpha * 0.22f);
		int rx = Math.max(90, sw / 4);
		int ry = Math.max(70, sh / 3);
		RetinaUiAssets.drawRadialGlow(g, 0, 0, rx, ry, col);
		RetinaUiAssets.drawRadialGlow(g, sw, 0, rx, ry, col);
		RetinaUiAssets.drawRadialGlow(g, 0, sh, rx, ry, col);
		RetinaUiAssets.drawRadialGlow(g, sw, sh, rx, ry, col);
	}

	private static void renderBeatEdgeVignette(GuiGraphicsExtractor g, int sw, int sh, int c1, int c2, float pulse) {
		int col1 = UiRenderHelper.withAlpha(c1, pulse * 0.24f);
		int col2 = UiRenderHelper.withAlpha(c2, pulse * 0.20f);
		int rx = Math.max(95, Math.round(sw * (0.20f + pulse * 0.08f)));
		int ry = Math.max(75, Math.round(sh * (0.24f + pulse * 0.10f)));
		RetinaUiAssets.drawRadialGlow(g, 0, sh / 2, rx, ry, col1);
		RetinaUiAssets.drawRadialGlow(g, sw, sh / 2, rx, ry, col2);
		RetinaUiAssets.drawRadialGlow(g, sw / 2, sh, rx * 2, ry / 2, col1);
	}

	private String resolveActiveLyricLine(long posMs, boolean editorPreview) {
		if (editorPreview && controller.getCurrentTrack() == null) {
			return "И звёзды падают в ладони на бегу...";
		}
		TrackInfo track = controller.getCurrentTrack();
		LyricsData lyr = controller.getCurrentLyrics();
		if (track == null || lyr == null || lyr.isEmpty()) return "";
		if (!track.id().equals(controller.audio().getPlayingTrackId())) return "";
		if (!com.neonmusic.api.YandexMusicApi.stripAlbumId(track.id()).equals(lyr.trackId())) return "";
		if (!lyr.synced() && !controller.config().lyrics3dIncludeUnsynced) return "";
		long syncPos = posMs + controller.config().getEffectiveLyricOffsetMs(track.id());
		int idx = lyr.findActiveLineIndex(syncPos);
		if (idx < 0) {
			if (lyr.synced() && !lyr.lines().isEmpty()) {
				LyricsData.LyricLine first = lyr.lines().get(0);
				if (first.startMs() - syncPos <= 3500L) {
					return first.text();
				}
				return "Вступление...";
			}
			return "";
		}
		if (idx >= lyr.lines().size()) return "";
		return lyr.lines().get(idx).text();
	}

	private void renderVolumeOsd(GuiGraphicsExtractor g, Font font, int screenW) {
		long now = System.currentTimeMillis();
		if (now >= volumeOsdUntilMs) return;
		long rem = volumeOsdUntilMs - now;
		float alpha = rem < 320L ? (rem / 320.0f) : 1.0f;

		int boxW = 148;
		int boxH = 26;
		int x = (screenW - boxW) / 2;
		int y = (toastUntilMs > now && !toastText.isBlank()) ? 42 : 14;

		RetinaUiAssets.drawSmoothRoundedRect(g, x, y, boxW, boxH, 13, UiRenderHelper.withAlpha(0x131318, 0.94f * alpha));
		RetinaUiAssets.drawSmoothRoundedBorder(g, x, y, boxW, boxH, 13, UiRenderHelper.withAlpha(0xFFFFFF, 0.14f * alpha));
		RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.VOLUME, x + 10, y + 7, 12, UiRenderHelper.withAlpha(UiRenderHelper.YM_YELLOW, alpha));

		int pct = Math.round(osdVolume * 100);
		MutableComponent pctC = UiRenderHelper.uiText(pct + "%", UiRenderHelper.withAlpha(UiRenderHelper.YM_TEXT, alpha));
		int pctW = font.width(pctC);
		int barX = x + 28;
		int barW = boxW - 38 - pctW - 6;
		UiRenderHelper.drawProgressBar(g, barX, y + 11, Math.max(30, barW), 4, osdVolume,
			UiRenderHelper.withAlpha(0xFFFFFF, 0.22f * alpha), UiRenderHelper.withAlpha(UiRenderHelper.YM_YELLOW, alpha), false);
		g.text(font, pctC, x + boxW - 10 - pctW, y + 9, UiRenderHelper.withAlpha(UiRenderHelper.YM_TEXT, alpha), false);
	}

	private void renderTrackChangeBanner(GuiGraphicsExtractor g, Font font, int screenW) {
		long now = System.currentTimeMillis();
		TrackInfo t = bannerTrack;
		if (t == null || now >= bannerUntilMs) return;
		long elapsed = 3400L - (bannerUntilMs - now);
		long rem = bannerUntilMs - now;
		float slideIn = Math.min(1.0f, elapsed / 240.0f);
		float fadeOut = rem < 420L ? (rem / 420.0f) : 1.0f;
		float ease = slideIn * slideIn * (3.0f - 2.0f * slideIn);
		float alpha = ease * fadeOut;
		if (alpha <= 0.02f) return;

		int boxW = 216, boxH = 38;
		int x = (screenW - boxW) / 2;
		int y = (int) Math.round(-22 + 34 * ease);

		String covUrl = t.coverUrl(200);
		CoverTextureManager.CoverEntry cov = covUrl != null ? covers.getOrLoad(covUrl) : null;
		int accent = cov != null ? cov.primaryColor() : UiRenderHelper.YM_YELLOW;

		RetinaUiAssets.drawSmoothRoundedRect(g, x, y, boxW, boxH, 12, UiRenderHelper.withAlpha(0x131318, 0.94f * alpha));
		RetinaUiAssets.drawSmoothRoundedBorder(g, x, y, boxW, boxH, 12, UiRenderHelper.withAlpha(accent, 0.55f * alpha));
		drawCoverArt(g, x + 6, y + 6, 26, cov, accent, UiRenderHelper.YM_LIKE_RED);

		g.text(font, UiRenderHelper.fitUiText(font, t.title(), boxW - 46, UiRenderHelper.withAlpha(UiRenderHelper.YM_TEXT, alpha)),
			x + 38, y + 8, UiRenderHelper.withAlpha(UiRenderHelper.YM_TEXT, alpha), false);
		SpecialTrackTheme st = SpecialTrackTheme.detect(t);
		String sub = (st != SpecialTrackTheme.NONE) ? (t.artistsDisplay() + " • " + st.displayBadge()) : t.artistsDisplay();
		int subCol = (st != SpecialTrackTheme.NONE) ? UiRenderHelper.YM_YELLOW : UiRenderHelper.YM_TEXT_MUTED;
		g.text(font, UiRenderHelper.fitUiText(font, sub, boxW - 46, UiRenderHelper.withAlpha(subCol, alpha)),
			x + 38, y + 20, UiRenderHelper.withAlpha(subCol, alpha), false);
	}

	private void renderToast(GuiGraphicsExtractor g, Font font, int screenW) {
		long now = System.currentTimeMillis();
		if (toastText.isBlank() || now >= toastUntilMs) return;
		long rem = toastUntilMs - now;
		float alpha = rem < 400L ? (rem / 400.0f) : 1.0f;
		MutableComponent msg = UiRenderHelper.uiText(toastText, UiRenderHelper.YM_TEXT);
		int tw = font.width(msg);
		int boxW = tw + 34;
		int boxH = 24;
		int x = (screenW - boxW) / 2;
		int y = 12;

		RetinaUiAssets.drawSmoothRoundedRect(g, x, y, boxW, boxH, 12, UiRenderHelper.withAlpha(0x141418, 0.94f * alpha));
		RetinaUiAssets.drawSmoothRoundedBorder(g, x, y, boxW, boxH, 12, UiRenderHelper.withAlpha(0xFFFFFF, 0.14f * alpha));
		RetinaUiAssets.drawCircle(g, x + 9, y + 8, 8, UiRenderHelper.withAlpha(UiRenderHelper.YM_YELLOW, alpha));
		g.text(font, msg, x + 22, y + 8, UiRenderHelper.withAlpha(UiRenderHelper.YM_TEXT, alpha), false);
	}

	// ==================== Interactive Chat-Open HUD Controls (v1.0.5) ====================

	public void renderInteractiveChatControls(GuiGraphicsExtractor g) {
		NeonMusicConfig cfg = controller.config();
		if (!cfg.hudEnabled) return;
		TrackInfo track = controller.getCurrentTrack();
		if (track == null && !cfg.hudShowWhenIdle) return;

		HudBounds hb = computeBounds(g.guiWidth(), g.guiHeight());
		int mx = g.mouseX(), my = g.mouseY();
		if (!hb.contains(mx, my)) return;

		RetinaUiAssets.ensureInitialized();
		// Sleek frosted dark hover overlay with 5 centered vector transport controls + live seekbar & volume pill!
		RetinaUiAssets.drawSmoothRoundedRect(g, hb.x(), hb.y(), hb.width(), hb.height(), 12, 0xD20D0D12);
		RetinaUiAssets.drawSmoothRoundedBorder(g, hb.x(), hb.y(), hb.width(), hb.height(), 12, 0x66FFDB4D);

		boolean hasSeek = track != null && track.durationMs() > 0L && hb.height() >= 34;
		int cy = hb.y() + hb.height() / 2 - (hasSeek ? 4 : 0);
		int cx = hb.x() + hb.width() / 2;
		int step = Math.min(34, Math.max(22, hb.width() / 6));
		boolean playing = controller.audio().isPlaying();
		boolean liked = controller.isTrackLiked(track);

		drawMiniBtn(g, cx - step * 2, cy, 18, RetinaUiAssets.Icon.PREV, UiRenderHelper.YM_TEXT, mx, my, false);
		drawMiniBtn(g, cx - step, cy, 22, playing ? RetinaUiAssets.Icon.PAUSE : RetinaUiAssets.Icon.PLAY, 0xFF111114, mx, my, true);
		drawMiniBtn(g, cx, cy, 18, RetinaUiAssets.Icon.NEXT, UiRenderHelper.YM_TEXT, mx, my, false);
		drawMiniBtn(g, cx + step, cy, 18, liked ? RetinaUiAssets.Icon.HEART_FILLED : RetinaUiAssets.Icon.HEART_OUTLINE,
			liked ? UiRenderHelper.YM_LIKE_RED : UiRenderHelper.YM_TEXT, mx, my, false);
		drawMiniBtn(g, cx + step * 2, cy, 18, RetinaUiAssets.Icon.SLIDERS, UiRenderHelper.YM_YELLOW, mx, my, false);

		// Compact live volume badge in top-right (wheel up/down adjusts volume!)
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.font != null && hb.width() >= 140) {
			boolean muted = controller.isMuted();
			String volLabel = muted ? "MUTE" : (Math.round(controller.audio().getVolume() * 100) + "%");
			int volCol = muted ? UiRenderHelper.YM_LIKE_RED : UiRenderHelper.YM_YELLOW;
			MutableComponent vc = UiRenderHelper.uiText(volLabel, volCol);
			g.text(mc.font, vc, hb.x() + hb.width() - mc.font.width(vc) - 8, hb.y() + 5, volCol, false);
		}

		// Interactive clickable seekbar along bottom edge of hovered HUD!
		if (hasSeek) {
			int sbX = hb.x() + 10;
			int sbW = Math.max(24, hb.width() - 20);
			int sbY = hb.y() + hb.height() - 8;
			boolean sbHover = mx >= sbX - 2 && mx <= sbX + sbW + 2 && my >= sbY - 5 && my <= sbY + 7;
			float prog = Math.min(1.0f, (float) controller.audio().getPositionMs() / Math.max(1L, track.durationMs()));
			UiRenderHelper.drawProgressBar(g, sbX, sbY, sbW, sbHover ? 4 : 3, prog, 0x38FFFFFF, UiRenderHelper.YM_YELLOW, sbHover);
		}
	}

	private static void drawMiniBtn(GuiGraphicsExtractor g, int cx, int cy, int diam, RetinaUiAssets.Icon icon, int iconCol, int mx, int my, boolean yellowFill) {
		int x = cx - diam / 2, y = cy - diam / 2;
		boolean hover = mx >= x - 2 && mx <= x + diam + 2 && my >= y - 2 && my <= y + diam + 2;
		int bg = yellowFill ? (hover ? UiRenderHelper.YM_YELLOW_HOVER : UiRenderHelper.YM_YELLOW) : (hover ? 0x55FFFFFF : 0x26FFFFFF);
		RetinaUiAssets.drawCircle(g, x, y, diam, bg);
		int is = Math.max(9, diam / 2);
		RetinaUiAssets.drawIcon(g, icon, cx - is / 2, cy - is / 2, is, iconCol);
	}

	public boolean handleChatHudClick(net.minecraft.client.input.MouseButtonEvent event, int screenW, int screenH, Runnable openHubAction) {
		if (!event.isLeftMouse()) return false;
		NeonMusicConfig cfg = controller.config();
		if (!cfg.hudEnabled) return false;
		HudBounds hb = computeBounds(screenW, screenH);
		double mx = event.x(), my = event.y();
		if (!hb.contains(mx, my)) return false;

		TrackInfo track = controller.getCurrentTrack();
		boolean hasSeek = track != null && track.durationMs() > 0L && hb.height() >= 34;

		// Clickable seekbar along bottom edge of HUD when Chat is open
		if (hasSeek) {
			int sbX = hb.x() + 10;
			int sbW = Math.max(24, hb.width() - 20);
			int sbY = hb.y() + hb.height() - 8;
			if (mx >= sbX - 2 && mx <= sbX + sbW + 2 && my >= sbY - 5 && my <= sbY + 7) {
				double ratio = Math.max(0.0, Math.min(1.0, (mx - sbX) / Math.max(1.0, sbW)));
				long targetMs = Math.round(ratio * track.durationMs());
				controller.seekToMs(targetMs);
				showToast("Перемотка: " + UiRenderHelper.formatTime(targetMs), 1500L);
				return true;
			}
		}

		int cy = hb.y() + hb.height() / 2 - (hasSeek ? 4 : 0);
		int cx = hb.x() + hb.width() / 2;
		int step = Math.min(34, Math.max(22, hb.width() / 6));
		int hitR = Math.max(11, step / 2);

		if (Math.abs(my - cy) <= 16) {
			if (Math.abs(mx - (cx - step * 2)) <= hitR) { controller.previousTrack(); return true; }
			if (Math.abs(mx - (cx - step)) <= hitR) { controller.togglePlayPause(); return true; }
			if (Math.abs(mx - cx) <= hitR) { controller.nextTrack(); return true; }
			if (Math.abs(mx - (cx + step)) <= hitR) { controller.toggleLikeCurrentTrack(); return true; }
			if (Math.abs(mx - (cx + step * 2)) <= hitR) { if (openHubAction != null) openHubAction.run(); return true; }
		}
		if (openHubAction != null) openHubAction.run();
		return true;
	}

	public boolean handleChatHudScroll(double mx, double my, double scrollY, int screenW, int screenH) {
		if (!controller.config().hudEnabled) return false;
		HudBounds hb = computeBounds(screenW, screenH);
		if (!hb.contains(mx, my)) return false;
		float delta = scrollY > 0 ? 0.05f : -0.05f;
		float next = Math.max(0.0f, Math.min(1.0f, Math.round((controller.audio().getVolume() + delta) * 20.0f) / 20.0f));
		controller.setVolume(next);
		controller.config().save();
		showVolumeOsd(next);
		return true;
	}
}
