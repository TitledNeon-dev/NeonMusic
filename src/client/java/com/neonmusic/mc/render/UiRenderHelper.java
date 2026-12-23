package com.neonmusic.mc.render;

import com.neonmusic.config.NeonMusicConfig;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

import java.awt.Desktop;
import java.net.URI;

/**
 * Authentic Yandex Music dark matte palette, custom display fonts, and hardware-antialiased 2D drawing helpers.
 */
public final class UiRenderHelper {
	public static final FontDescription.Resource UI_FONT =
		new FontDescription.Resource(Identifier.fromNamespaceAndPath("neonmusic", "ui"));
	public static final FontDescription.Resource FONT_UNBOUNDED =
		new FontDescription.Resource(Identifier.fromNamespaceAndPath("neonmusic", "lyrics_unbounded"));
	public static final FontDescription.Resource FONT_NEON_SCRIPT =
		new FontDescription.Resource(Identifier.fromNamespaceAndPath("neonmusic", "lyrics_neon_script"));
	public static final FontDescription.Resource FONT_POSTER =
		new FontDescription.Resource(Identifier.fromNamespaceAndPath("neonmusic", "lyrics_poster"));
	public static final FontDescription.Resource FONT_HAND =
		new FontDescription.Resource(Identifier.fromNamespaceAndPath("neonmusic", "lyrics_hand"));

	// Authentic 2026 Yandex Music Desktop Palette (clean obsidian & warm yellow — zero neon slop!)
	public static final int YM_YELLOW = 0xFFFFDB4D;
	public static final int YM_YELLOW_HOVER = 0xFFFFE577;
	public static final int YM_GOLD = 0xFFFFC11F;
	public static final int YM_CANVAS = 0xFF0B0B0D;
	public static final int YM_SIDEBAR = 0xFF121215;
	public static final int YM_SURFACE = 0xFF19191D;
	public static final int YM_SURFACE_HOVER = 0xFF232329;
	public static final int YM_HAIRLINE = 0x22FFFFFF;
	public static final int YM_TEXT = 0xFFF5F5F7;
	public static final int YM_TEXT_MUTED = 0xFF8C8C96;
	public static final int YM_TEXT_DIM = 0xFF5D5D66;
	public static final int YM_LIKE_RED = 0xFFFF4663;
	public static final int YM_GREEN = 0xFF39D98A;

	private UiRenderHelper() {}

	public static MutableComponent uiText(String text) {
		return Component.literal(text == null ? "" : text).setStyle(Style.EMPTY.withFont(UI_FONT));
	}

	public static MutableComponent uiText(String text, int rgbColor) {
		return Component.literal(text == null ? "" : text)
			.setStyle(Style.EMPTY.withFont(UI_FONT).withColor(rgbColor & 0xFFFFFF));
	}

	public static MutableComponent lyricsText(String text, NeonMusicConfig.LyricFontStyle style) {
		String safe = text == null ? "" : text;
		if (style == null || style == NeonMusicConfig.LyricFontStyle.VANILLA) {
			return Component.literal(safe);
		}
		FontDescription.Resource fd = switch (style) {
			case UNBOUNDED -> FONT_UNBOUNDED;
			case NEON_SCRIPT -> FONT_NEON_SCRIPT;
			case POSTER -> FONT_POSTER;
			case HANDWRITTEN -> FONT_HAND;
			case VANILLA -> null;
		};
		return fd != null
			? Component.literal(safe).setStyle(Style.EMPTY.withFont(fd))
			: Component.literal(safe);
	}

	/**
	 * Hardware-antialiased smooth rounded rectangle via RetinaUiAssets 9-slice.
	 */
	public static void fillRoundedRect(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int color) {
		RetinaUiAssets.drawSmoothRoundedRect(g, x, y, w, h, radius, color);
	}

	/**
	 * Hardware-antialiased subtle rounded hairline border.
	 */
	public static void drawRoundedOutline(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int color) {
		RetinaUiAssets.drawSmoothRoundedBorder(g, x, y, w, h, radius, color);
	}

	/**
	 * True gaussian soft radial glow (zero banded rectangles!).
	 */
	public static void drawSoftGlow(GuiGraphicsExtractor g, int x, int y, int w, int h, int rgbColor, int alpha255, int spread) {
		int cx = x + w / 2;
		int cy = y + h / 2;
		RetinaUiAssets.drawRadialGlow(g, cx, cy, w / 2 + spread, h / 2 + spread, withAlpha(rgbColor, alpha255));
	}

	/**
	 * Sleek antialiased Yandex Music progress / volume bar with smooth circular knob.
	 */
	public static void drawProgressBar(
		GuiGraphicsExtractor g, int x, int y, int w, int h,
		float progress, int trackBg, int fillColor, boolean showKnob
	) {
		float p = Math.max(0.0f, Math.min(1.0f, progress));
		int r = Math.max(1, h / 2);
		RetinaUiAssets.drawSmoothRoundedRect(g, x, y, w, h, r, trackBg);
		int fillW = Math.round(w * p);
		if (fillW > 0) {
			RetinaUiAssets.drawSmoothRoundedRect(g, x, y, Math.max(h, fillW), h, r, fillColor);
		}
		if (showKnob) {
			int d = h + 5;
			int kx = x + Math.max(0, Math.min(w, fillW)) - d / 2;
			int ky = y + h / 2 - d / 2;
			RetinaUiAssets.drawCircle(g, kx, ky, d, 0xFFFFFFFF);
		}
	}

	/**
	 * Clean flat modern button (replaces clunky vanilla Minecraft stone buttons!).
	 */
	public static void drawModernButton(
		GuiGraphicsExtractor g, Font font,
		int x, int y, int w, int h, int radius,
		String label, int bgNormal, int bgHover, int textColor,
		boolean hovered
	) {
		int bg = hovered ? bgHover : bgNormal;
		RetinaUiAssets.drawSmoothRoundedRect(g, x, y, w, h, radius, bg);
		MutableComponent c = fitUiText(font, label, w - 12, textColor);
		int tw = font.width(c);
		g.text(font, c, x + (w - tw) / 2, y + (h - font.lineHeight) / 2 + 1, textColor, false);
	}

	public static MutableComponent fitUiText(Font font, String raw, int maxWidth, int rgbColor) {
		if (raw == null || raw.isEmpty() || maxWidth <= 8) {
			return uiText("", rgbColor);
		}
		MutableComponent full = uiText(raw, rgbColor);
		if (font.width(full) <= maxWidth) {
			return full;
		}
		String ellipsis = "...";
		int ellW = font.width(uiText(ellipsis, rgbColor));
		int target = Math.max(4, maxWidth - ellW);
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < raw.length(); i++) {
			sb.append(raw.charAt(i));
			if (font.width(uiText(sb.toString(), rgbColor)) > target) {
				if (!sb.isEmpty()) sb.deleteCharAt(sb.length() - 1);
				break;
			}
		}
		return uiText(sb.toString().trim() + ellipsis, rgbColor);
	}

	public static String formatTime(long ms) {
		long totalSec = Math.max(0L, ms / 1000L);
		long mins = totalSec / 60L;
		long secs = totalSec % 60L;
		return String.format("%d:%02d", mins, secs);
	}

	public static int withAlpha(int rgb, float alpha01) {
		int a = Math.max(0, Math.min(255, Math.round(alpha01 * 255.0f)));
		return (a << 24) | (rgb & 0x00FFFFFF);
	}

	public static int withAlpha(int rgb, int alpha255) {
		int a = Math.max(0, Math.min(255, alpha255));
		return (a << 24) | (rgb & 0x00FFFFFF);
	}

	public static int lerpColor(int c1, int c2, float t) {
		t = Math.max(0.0f, Math.min(1.0f, t));
		int a1 = (c1 >>> 24) & 0xFF, r1 = (c1 >>> 16) & 0xFF, g1 = (c1 >>> 8) & 0xFF, b1 = c1 & 0xFF;
		int a2 = (c2 >>> 24) & 0xFF, r2 = (c2 >>> 16) & 0xFF, g2 = (c2 >>> 8) & 0xFF, b2 = c2 & 0xFF;
		int a = Math.round(a1 + (a2 - a1) * t);
		int r = Math.round(r1 + (r2 - r1) * t);
		int g = Math.round(g1 + (g2 - g1) * t);
		int b = Math.round(b1 + (b2 - b1) * t);
		return (a << 24) | (r << 16) | (g << 8) | b;
	}

	public static int darken(int color, float factor) {
		int a = (color >>> 24) & 0xFF;
		int r = Math.round(((color >>> 16) & 0xFF) * factor);
		int g = Math.round(((color >>> 8) & 0xFF) * factor);
		int b = Math.round((color & 0xFF) * factor);
		return (a << 24) | (Math.min(255, r) << 16) | (Math.min(255, g) << 8) | Math.min(255, b);
	}

	/**
	 * WCAG 2.1 linearized relative luminance in [0.0, 1.0].
	 */
	public static double relativeLuminance(int argb) {
		double r = linearizeChannel(((argb >>> 16) & 0xFF) / 255.0);
		double g = linearizeChannel(((argb >>> 8) & 0xFF) / 255.0);
		double b = linearizeChannel((argb & 0xFF) / 255.0);
		return 0.2126 * r + 0.7152 * g + 0.0722 * b;
	}

	private static double linearizeChannel(double c) {
		return c <= 0.03928 ? (c / 12.92) : Math.pow((c + 0.055) / 1.055, 2.4);
	}

	/**
	 * WCAG 2.1 contrast ratio in [1.0, 21.0].
	 */
	public static double contrastRatio(int fgArgb, int bgArgb) {
		double l1 = relativeLuminance(fgArgb);
		double l2 = relativeLuminance(bgArgb);
		double hi = Math.max(l1, l2);
		double lo = Math.min(l1, l2);
		return (hi + 0.05) / (lo + 0.05);
	}

	/**
	 * Guarantees readable contrast on dark HUD & 3D lyrics backdrops (WCAG AA >= 4.8:1 on #121216),
	 * preserving hue for vibrant album colors while lifting pitch-black or deep-navy covers safely.
	 */
	public static int ensureReadableContrast(int argb) {
		return ensureReadableContrast(argb, 0.24f);
	}

	/**
	 * Stricter WCAG AAA-level contrast lift (>= 8.5:1 on #121216) for High-Contrast HUD mode.
	 */
	public static int ensureHighContrast(int argb) {
		return ensureReadableContrast(argb, 0.45f);
	}

	public static int ensureReadableContrast(int argb, float minLuminance) {
		int alpha = argb & 0xFF000000;
		if (alpha == 0) alpha = 0xFF000000;
		if (relativeLuminance(argb) >= minLuminance) {
			return alpha | (argb & 0x00FFFFFF);
		}
		int r = (argb >>> 16) & 0xFF;
		int g = (argb >>> 8) & 0xFF;
		int b = argb & 0xFF;
		float[] hsb = java.awt.Color.RGBtoHSB(r, g, b, null);
		// If essentially achromatic near-black, lift to warm crisp silver-white
		if (hsb[1] < 0.08f && hsb[2] < 0.15f) {
			return alpha | (minLuminance >= 0.40f ? 0xFFF2F2F8 : 0xFFC8C8D6);
		}
		// Step 1: maximize brightness while keeping rich hue
		float sat = Math.min(0.86f, Math.max(0.28f, hsb[1]));
		int lifted = alpha | (java.awt.Color.HSBtoRGB(hsb[0], sat, 1.0f) & 0x00FFFFFF);
		if (relativeLuminance(lifted) >= minLuminance) {
			return lifted;
		}
		// Step 2: blend smoothly toward white for inherently dark hues (e.g. deep cobalt/violet)
		for (int step = 1; step <= 12; step++) {
			int cand = lerpColor(lifted, alpha | 0x00FFFFFF, step / 12.0f);
			if (relativeLuminance(cand) >= minLuminance) {
				return alpha | (cand & 0x00FFFFFF);
			}
		}
		return alpha | 0x00F5F5FA;
	}

	public static void openUrlInBrowser(String url) {
		if (url == null || url.isBlank()) return;
		try {
			if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
				Desktop.getDesktop().browse(URI.create(url));
				return;
			}
		} catch (Exception ignored) {
		}
		String os = System.getProperty("os.name", "").toLowerCase();
		try {
			if (os.contains("win")) {
				new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
			} else if (os.contains("mac")) {
				new ProcessBuilder("open", url).start();
			} else {
				new ProcessBuilder("xdg-open", url).start();
			}
		} catch (Exception ignored) {
		}
	}
}
