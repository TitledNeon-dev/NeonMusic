package com.neonmusic.mc.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.texture.TextureResources;
import org.joml.Matrix3x2f;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.GeneralPath;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.EnumMap;
import java.util.Map;

/**
 * Hardware-accelerated Retina (supersampled + bilinear LINEAR filtered) UI asset bank for Minecraft 26.4.
 * Replaces pixelated scanlines and missing Unicode symbols with silky-smooth 9-slice rounded surfaces,
 * gaussian radial glows, and crisp antialiased vector icons drawn natively via Vulkan/RenderPearl BlitRenderState.
 */
public final class RetinaUiAssets {
	public enum Icon {
		PLAY,
		PAUSE,
		NEXT,
		PREV,
		HEART_OUTLINE,
		HEART_FILLED,
		SHUFFLE,
		REPEAT,
		REPEAT_ONE,
		WAVE,
		SEARCH,
		PLAYLIST,
		CHART,
		QUEUE,
		VOLUME,
		SLIDERS,
		CUBE_3D,
		REFRESH,
		LOGOUT,
		BACK,
		NOTE,
		YANDEX_MARK
	}

	private static boolean initialized = false;
	private static TextureResources roundedRect9;
	private static TextureResources roundedBorder9;
	private static TextureResources circleTex;
	private static TextureResources radialGlowTex;
	private static final Map<Icon, TextureResources> icons = new EnumMap<>(Icon.class);

	private RetinaUiAssets() {}

	public static GpuSampler linearSampler() {
		return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
	}

	public static synchronized void ensureInitialized() {
		if (initialized) return;
		initialized = true;
		try {
			roundedRect9 = uploadImage("neonmusic_9slice_fill", buildRoundedRect9Slice(false));
			roundedBorder9 = uploadImage("neonmusic_9slice_border", buildRoundedRect9Slice(true));
			circleTex = uploadImage("neonmusic_circle", buildCircle());
			radialGlowTex = uploadImage("neonmusic_radial_glow", buildRadialGlow());
			for (Icon icon : Icon.values()) {
				icons.put(icon, uploadImage("neonmusic_icon_" + icon.name().toLowerCase(), buildIcon(icon)));
			}
		} catch (Exception e) {
			com.neonmusic.NeonMusicClient.LOGGER.error("Failed to bake RetinaUiAssets", e);
		}
	}

	public static synchronized void closeAll() {
		closeQuietly(roundedRect9);
		closeQuietly(roundedBorder9);
		closeQuietly(circleTex);
		closeQuietly(radialGlowTex);
		for (TextureResources r : icons.values()) {
			closeQuietly(r);
		}
		icons.clear();
		roundedRect9 = null;
		roundedBorder9 = null;
		circleTex = null;
		radialGlowTex = null;
		initialized = false;
	}

	private static void closeQuietly(TextureResources r) {
		if (r != null) {
			try { r.close(); } catch (Exception ignored) {}
		}
	}

	// ==================== Low-level Tinted Blit ====================

	public static void blitTinted(
		GuiGraphicsExtractor g, TextureResources tex,
		int x0, int y0, int x1, int y1,
		float u0, float u1, float v0, float v1,
		int argb
	) {
		if (tex == null || x1 <= x0 || y1 <= y0 || (argb >>> 24) == 0) return;
		// IMPORTANT: use addGuiElement (NOT addBlitToCurrentLayer) so Minecraft 26.4's
		// findAppropriateNode(bounds) properly layers overlapping icons ON TOP of circles/hover pills!
		g.guiRenderState.addGuiElement(new BlitRenderState(
			GuiPipeline.TEXTURED,
			TextureSetup.singleTexture(tex.textureView(), tex.sampler()),
			new Matrix3x2f(g.pose()),
			x0, y0, x1, y1,
			u0, u1, v0, v1,
			argb,
			g.scissorStack.peek()
		));
	}

	public static void blitFull(GuiGraphicsExtractor g, TextureResources tex, int x, int y, int w, int h, int argb) {
		blitTinted(g, tex, x, y, x + w, y + h, 0.0f, 1.0f, 0.0f, 1.0f, argb);
	}

	// ==================== High-level Silky Primitives ====================

	public static void drawIcon(GuiGraphicsExtractor g, Icon icon, int x, int y, int size, int argb) {
		ensureInitialized();
		TextureResources tex = icons.get(icon);
		if (tex != null) {
			blitFull(g, tex, x, y, size, size, argb);
		}
	}

	public static void drawCircle(GuiGraphicsExtractor g, int x, int y, int diameter, int argb) {
		ensureInitialized();
		blitFull(g, circleTex, x, y, diameter, diameter, argb);
	}

	public static void drawRadialGlow(GuiGraphicsExtractor g, int centerX, int centerY, int radiusX, int radiusY, int argb) {
		ensureInitialized();
		blitFull(g, radialGlowTex, centerX - radiusX, centerY - radiusY, radiusX * 2, radiusY * 2, argb);
	}

	/**
	 * Draws a hardware-antialiased 9-slice rounded rectangle with zero stair-step pixelation!
	 */
	public static void drawSmoothRoundedRect(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int argb) {
		ensureInitialized();
		if (w <= 0 || h <= 0 || (argb >>> 24) == 0) return;
		if (roundedRect9 == null || radius <= 0) {
			g.fill(x, y, x + w, y + h, argb);
			return;
		}
		draw9Slice(g, roundedRect9, x, y, w, h, radius, argb);
	}

	public static void drawSmoothRoundedBorder(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int argb) {
		ensureInitialized();
		if (w <= 2 || h <= 2 || (argb >>> 24) == 0 || roundedBorder9 == null) return;
		draw9Slice(g, roundedBorder9, x, y, w, h, Math.max(2, radius), argb);
	}

	private static void draw9Slice(GuiGraphicsExtractor g, TextureResources tex, int x, int y, int w, int h, int radius, int argb) {
		int r = Math.max(1, Math.min(radius, Math.min(w / 2, h / 2)));
		// The baked 128x128 9-slice texture has corner radius = 32px -> UV split at 0.25 and 0.75
		float u1 = 0.25f, u2 = 0.75f;
		int x0 = x, x1 = x + r, x2 = x + w - r, x3 = x + w;
		int y0 = y, y1 = y + r, y2 = y + h - r, y3 = y + h;

		// Top row
		blitTinted(g, tex, x0, y0, x1, y1, 0f, u1, 0f, u1, argb);
		blitTinted(g, tex, x1, y0, x2, y1, u1, u2, 0f, u1, argb);
		blitTinted(g, tex, x2, y0, x3, y1, u2, 1f, 0f, u1, argb);
		// Middle row
		blitTinted(g, tex, x0, y1, x1, y2, 0f, u1, u1, u2, argb);
		blitTinted(g, tex, x1, y1, x2, y2, u1, u2, u1, u2, argb);
		blitTinted(g, tex, x2, y1, x3, y2, u2, 1f, u1, u2, argb);
		// Bottom row
		blitTinted(g, tex, x0, y2, x1, y3, 0f, u1, u2, 1f, argb);
		blitTinted(g, tex, x1, y2, x2, y3, u1, u2, u2, 1f, argb);
		blitTinted(g, tex, x2, y2, x3, y3, u2, 1f, u2, 1f, argb);
	}

	// ==================== Texture Baking (Java2D High-DPI Antialiased) ====================

	private static TextureResources uploadImage(String label, BufferedImage img) throws Exception {
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		ImageIO.write(img, "PNG", baos);
		NativeImage ni = NativeImage.read(baos.toByteArray());
		try {
			return TextureResources.from2dImage(() -> label, ni, linearSampler());
		} finally {
			ni.close();
		}
	}

	private static Graphics2D createHqGraphics(BufferedImage img) {
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		return g;
	}

	private static BufferedImage buildRoundedRect9Slice(boolean borderOnly) {
		int s = 128;
		BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = createHqGraphics(img);
		g.setColor(Color.WHITE);
		if (borderOnly) {
			g.setStroke(new BasicStroke(3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.draw(new RoundRectangle2D.Float(2f, 2f, s - 4f, s - 4f, 62f, 62f));
		} else {
			g.fill(new RoundRectangle2D.Float(1f, 1f, s - 2f, s - 2f, 64f, 64f));
		}
		g.dispose();
		return img;
	}

	private static BufferedImage buildCircle() {
		int s = 128;
		BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = createHqGraphics(img);
		g.setColor(Color.WHITE);
		g.fill(new Ellipse2D.Float(2f, 2f, s - 4f, s - 4f));
		g.dispose();
		return img;
	}

	private static BufferedImage buildRadialGlow() {
		int s = 256;
		BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = createHqGraphics(img);
		RadialGradientPaint paint = new RadialGradientPaint(
			new Point2D.Float(s * 0.5f, s * 0.5f),
			s * 0.49f,
			new float[]{0.0f, 0.35f, 0.70f, 1.0f},
			new Color[]{
				new Color(255, 255, 255, 255),
				new Color(255, 255, 255, 165),
				new Color(255, 255, 255, 45),
				new Color(255, 255, 255, 0)
			}
		);
		g.setPaint(paint);
		g.fillRect(0, 0, s, s);
		g.dispose();
		return img;
	}

	private static BufferedImage buildIcon(Icon icon) {
		int s = 96;
		BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = createHqGraphics(img);
		g.setColor(Color.WHITE);
		BasicStroke stroke = new BasicStroke(7.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
		BasicStroke medStroke = new BasicStroke(6.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
		g.setStroke(stroke);

		switch (icon) {
			case PLAY -> {
				GeneralPath p = new GeneralPath();
				p.moveTo(30, 18);
				p.lineTo(76, 48);
				p.lineTo(30, 78);
				p.closePath();
				g.fill(p);
				g.setStroke(new BasicStroke(6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.draw(p);
			}
			case PAUSE -> {
				g.fill(new RoundRectangle2D.Float(24, 18, 17, 60, 8, 8));
				g.fill(new RoundRectangle2D.Float(55, 18, 17, 60, 8, 8));
			}
			case NEXT -> {
				GeneralPath p = new GeneralPath();
				p.moveTo(19, 21);
				p.lineTo(59, 48);
				p.lineTo(19, 75);
				p.closePath();
				g.fill(p);
				g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.draw(p);
				g.fill(new RoundRectangle2D.Float(67, 20, 11, 56, 5, 5));
			}
			case PREV -> {
				g.fill(new RoundRectangle2D.Float(18, 20, 11, 56, 5, 5));
				GeneralPath p = new GeneralPath();
				p.moveTo(77, 21);
				p.lineTo(37, 48);
				p.lineTo(77, 75);
				p.closePath();
				g.fill(p);
				g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.draw(p);
			}
			case HEART_OUTLINE, HEART_FILLED -> {
				GeneralPath h = new GeneralPath();
				h.moveTo(48, 80);
				h.curveTo(48, 80, 13, 58, 13, 34);
				h.curveTo(13, 20, 24, 14, 34, 14);
				h.curveTo(41, 14, 46, 18, 48, 24);
				h.curveTo(50, 18, 55, 14, 62, 14);
				h.curveTo(72, 14, 83, 20, 83, 34);
				h.curveTo(83, 58, 48, 80, 48, 80);
				h.closePath();
				if (icon == Icon.HEART_FILLED) {
					g.fill(h);
				} else {
					g.setStroke(new BasicStroke(7.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
					g.draw(h);
				}
			}
			case SHUFFLE -> {
				g.setStroke(medStroke);
				GeneralPath p1 = new GeneralPath();
				p1.moveTo(14, 30);
				p1.curveTo(38, 30, 46, 66, 78, 66);
				g.draw(p1);
				GeneralPath p2 = new GeneralPath();
				p2.moveTo(14, 66);
				p2.curveTo(38, 66, 46, 30, 78, 30);
				g.draw(p2);
				// Arrow heads
				g.draw(new Line2D.Float(68, 20, 80, 30));
				g.draw(new Line2D.Float(68, 40, 80, 30));
				g.draw(new Line2D.Float(68, 56, 80, 66));
				g.draw(new Line2D.Float(68, 76, 80, 66));
			}
			case REPEAT, REPEAT_ONE -> {
				g.setStroke(medStroke);
				g.draw(new Arc2D.Float(18, 22, 60, 52, 20, 145, Arc2D.OPEN));
				g.draw(new Arc2D.Float(18, 22, 60, 52, 200, 145, Arc2D.OPEN));
				// Top-right arrow
				g.draw(new Line2D.Float(66, 18, 77, 29));
				g.draw(new Line2D.Float(63, 34, 77, 29));
				// Bottom-left arrow
				g.draw(new Line2D.Float(30, 78, 19, 67));
				g.draw(new Line2D.Float(33, 62, 19, 67));
				if (icon == Icon.REPEAT_ONE) {
					g.fill(new RoundRectangle2D.Float(45, 39, 6, 19, 3, 3));
					g.fill(new RoundRectangle2D.Float(41, 41, 7, 5, 2, 2));
				}
			}
			case WAVE -> {
				// Sleek Yandex-style organic concentric wave ripples + core spark
				g.setStroke(new BasicStroke(6.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.fill(new Ellipse2D.Float(36, 36, 24, 24));
				g.draw(new Arc2D.Float(22, 22, 52, 52, 25, 130, Arc2D.OPEN));
				g.draw(new Arc2D.Float(22, 22, 52, 52, 205, 130, Arc2D.OPEN));
				g.setStroke(new BasicStroke(5.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.draw(new Arc2D.Float(10, 10, 76, 76, 35, 110, Arc2D.OPEN));
				g.draw(new Arc2D.Float(10, 10, 76, 76, 215, 110, Arc2D.OPEN));
			}
			case SEARCH -> {
				g.setStroke(new BasicStroke(7.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.draw(new Ellipse2D.Float(17, 17, 46, 46));
				g.draw(new Line2D.Float(57, 57, 79, 79));
			}
			case PLAYLIST -> {
				g.fill(new RoundRectangle2D.Float(16, 22, 64, 9, 5, 5));
				g.fill(new RoundRectangle2D.Float(16, 43, 48, 9, 5, 5));
				g.fill(new RoundRectangle2D.Float(16, 64, 34, 9, 5, 5));
				g.fill(new Ellipse2D.Float(56, 56, 22, 22));
			}
			case CHART -> {
				g.fill(new RoundRectangle2D.Float(16, 52, 16, 28, 6, 6));
				g.fill(new RoundRectangle2D.Float(40, 20, 16, 60, 6, 6));
				g.fill(new RoundRectangle2D.Float(64, 36, 16, 44, 6, 6));
			}
			case QUEUE -> {
				g.fill(new RoundRectangle2D.Float(16, 23, 64, 9, 5, 5));
				g.fill(new RoundRectangle2D.Float(16, 44, 64, 9, 5, 5));
				g.fill(new RoundRectangle2D.Float(16, 65, 44, 9, 5, 5));
			}
			case VOLUME -> {
				GeneralPath sp = new GeneralPath();
				sp.moveTo(16, 37);
				sp.lineTo(31, 37);
				sp.lineTo(50, 21);
				sp.lineTo(50, 75);
				sp.lineTo(31, 59);
				sp.lineTo(16, 59);
				sp.closePath();
				g.fill(sp);
				g.setStroke(new BasicStroke(6.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.draw(new Arc2D.Float(46, 31, 22, 34, -45, 90, Arc2D.OPEN));
				g.draw(new Arc2D.Float(54, 19, 30, 58, -45, 90, Arc2D.OPEN));
			}
			case SLIDERS -> {
				g.setStroke(new BasicStroke(6.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.draw(new Line2D.Float(16, 26, 80, 26));
				g.draw(new Line2D.Float(16, 48, 80, 48));
				g.draw(new Line2D.Float(16, 70, 80, 70));
				g.fill(new Ellipse2D.Float(28, 17, 18, 18));
				g.fill(new Ellipse2D.Float(54, 39, 18, 18));
				g.fill(new Ellipse2D.Float(34, 61, 18, 18));
			}
			case CUBE_3D -> {
				g.setStroke(new BasicStroke(6.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				// Isometric 3D hexagon cube
				GeneralPath hex = new GeneralPath();
				hex.moveTo(48, 13);
				hex.lineTo(80, 31);
				hex.lineTo(80, 65);
				hex.lineTo(48, 83);
				hex.lineTo(16, 65);
				hex.lineTo(16, 31);
				hex.closePath();
				g.draw(hex);
				g.draw(new Line2D.Float(48, 48, 48, 83));
				g.draw(new Line2D.Float(48, 48, 80, 31));
				g.draw(new Line2D.Float(48, 48, 16, 31));
			}
			case REFRESH -> {
				g.setStroke(new BasicStroke(7.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.draw(new Arc2D.Float(18, 18, 60, 60, 30, 285, Arc2D.OPEN));
				g.draw(new Line2D.Float(74, 18, 76, 36));
				g.draw(new Line2D.Float(58, 35, 76, 36));
			}
			case LOGOUT -> {
				g.setStroke(new BasicStroke(6.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.draw(new Arc2D.Float(16, 18, 44, 60, 70, 220, Arc2D.OPEN));
				g.draw(new Line2D.Float(44, 48, 80, 48));
				g.draw(new Line2D.Float(67, 34, 81, 48));
				g.draw(new Line2D.Float(67, 62, 81, 48));
			}
			case BACK -> {
				g.setStroke(new BasicStroke(7.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.draw(new Line2D.Float(58, 20, 30, 48));
				g.draw(new Line2D.Float(30, 48, 58, 76));
			}
			case NOTE -> {
				g.fill(new Ellipse2D.Float(22, 58, 22, 18));
				g.fill(new RoundRectangle2D.Float(38, 20, 8, 46, 4, 4));
				g.fill(new RoundRectangle2D.Float(38, 18, 34, 11, 5, 5));
				g.fill(new RoundRectangle2D.Float(64, 18, 8, 38, 4, 4));
				g.fill(new Ellipse2D.Float(48, 50, 22, 18));
			}
			case YANDEX_MARK -> {
				// Clean music wave bars inside circular mark
				g.fill(new RoundRectangle2D.Float(18, 38, 11, 20, 5, 5));
				g.fill(new RoundRectangle2D.Float(34, 24, 11, 48, 5, 5));
				g.fill(new RoundRectangle2D.Float(50, 16, 11, 64, 5, 5));
				g.fill(new RoundRectangle2D.Float(66, 32, 11, 32, 5, 5));
			}
		}

		g.dispose();
		return img;
	}
}
