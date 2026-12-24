package com.neonmusic.mc;

import com.mojang.blaze3d.platform.NativeImage;
import com.neonmusic.api.YandexMusicApi;
import com.neonmusic.mc.compat.McCompat;
import com.neonmusic.mc.render.RetinaUiAssets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.ConvolveOp;
import java.awt.image.Kernel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * Downloads Yandex Music album covers asynchronously with persistent disk caching and automatic transient retry.
 * Builds two hardware-bilinear-filtered GPU textures:
 * 1) Crisp 256x256 supersampled rounded album art
 * 2) Softly blurred atmospheric dark backdrop derived directly from the real album art
 * Plus vibrant primary/secondary palette extraction for ambient lighting and 3D volumetric lyrics.
 */
public class CoverTextureManager {
	private static final int MAX_CACHED_COVERS = 64;
	private static final int MAX_DISK_COVERS = 160;
	private static final long RETRY_COOLDOWN_MS = 30_000L;
	private static final int DEFAULT_ACCENT = 0xFFFFDB4D;
	private static final int DEFAULT_SECONDARY = 0xFFFF5A79;

	public record CoverEntry(
		TextureResources texture,
		TextureResources blurredBackdrop,
		Identifier worldCoverId,
		Identifier worldBlurId,
		int primaryColor,
		int secondaryColor
	) {}

	private final YandexMusicApi api;
	private final Path diskCacheDir;
	private final ExecutorService loader;
	private final Map<String, CoverEntry> cache = new LinkedHashMap<>(32, 0.75f, true);
	private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
	private final Map<String, Long> failedCooldownUntil = new ConcurrentHashMap<>();
	private final AtomicLong worldTexSeq = new AtomicLong(1L);
	private volatile boolean closed = false;

	public CoverTextureManager(YandexMusicApi api) {
		this(api, null);
	}

	public CoverTextureManager(YandexMusicApi api, Path configDir) {
		this.api = api;
		this.diskCacheDir = configDir != null ? configDir.resolve("neonmusic_cache").resolve("covers") : null;
		this.loader = Executors.newFixedThreadPool(3, r -> {
			Thread t = new Thread(r, "NeonMusic-CoverLoader");
			t.setDaemon(true);
			return t;
		});
		if (this.diskCacheDir != null) {
			loader.execute(this::pruneDiskCache);
		}
	}

	public CoverEntry getOrLoad(String url) {
		if (closed || url == null || url.isBlank()) {
			return null;
		}
		synchronized (cache) {
			CoverEntry existing = cache.get(url);
			if (existing != null) {
				return existing;
			}
		}
		Long retryAfter = failedCooldownUntil.get(url);
		if (retryAfter != null && System.currentTimeMillis() < retryAfter) {
			return null;
		}
		if (!inFlight.add(url)) {
			return null;
		}

		try {
			loader.execute(() -> {
				boolean handoffToRenderThread = false;
				try {
					if (closed) return;
					byte[] raw = readFromDiskCache(url);
					if (raw == null || raw.length == 0) {
						raw = api.retrieveBytes(url);
						writeToDiskCache(url, raw);
					}
					if (closed) return;
					BufferedImage src = ImageIO.read(new ByteArrayInputStream(raw));
					if (src == null) {
						failedCooldownUntil.put(url, System.currentTimeMillis() + RETRY_COOLDOWN_MS);
						return;
					}
					int[] palette = extractVibrantPalette(src);
					BufferedImage rounded = renderRoundedCover(src, 256, 34);
					BufferedImage blurred = renderAtmosphericBackdrop(src, 160, 72);

					byte[] coverPng = toPng(rounded);
					byte[] blurPng = toPng(blurred);

					if (closed) return;
					Minecraft mc = Minecraft.getInstance();
					if (mc == null) return;
					handoffToRenderThread = true;
					mc.execute(() -> {
						TextureResources coverTex = null;
						TextureResources blurTex = null;
						Identifier coverWorldId = null;
						Identifier blurWorldId = null;
						try {
							if (closed) return;
							synchronized (cache) {
								if (cache.containsKey(url)) {
									return;
								}
							}
							long seq = worldTexSeq.getAndIncrement();
							String uniqueSuffix = buildUniqueTextureKey(seq, url);
							var sampler = RetinaUiAssets.linearSampler();
							try (NativeImage niCover = NativeImage.read(coverPng)) {
								coverTex = TextureResources.from2dImage(
									() -> "neonmusic_cover_" + uniqueSuffix,
									niCover, sampler
								);
							}
							try (NativeImage niBlur = NativeImage.read(blurPng)) {
								blurTex = TextureResources.from2dImage(
									() -> "neonmusic_blur_" + uniqueSuffix,
									niBlur, sampler
								);
							}

							var texMgr = mc.getTextureManager();
							if (texMgr != null) {
								coverWorldId = McCompat.modId("dynamic/cover_" + uniqueSuffix);
								blurWorldId = McCompat.modId("dynamic/blur_" + uniqueSuffix);
								texMgr.registerProvider(coverWorldId, new ExternalTextureProvider(coverTex));
								texMgr.registerProvider(blurWorldId, new ExternalTextureProvider(blurTex));
								texMgr.getTexture(coverWorldId);
								texMgr.getTexture(blurWorldId);
							}

							failedCooldownUntil.remove(url);
							CoverEntry entry = new CoverEntry(coverTex, blurTex, coverWorldId, blurWorldId, palette[0], palette[1]);
							CoverEntry replaced = null;
							synchronized (cache) {
								if (closed) {
									closeEntry(entry);
									return;
								}
								replaced = cache.put(url, entry);
								evictIfNeeded();
							}
							if (replaced != null) {
								closeEntry(replaced);
							}
						} catch (Exception e) {
							closeEntry(new CoverEntry(coverTex, blurTex, coverWorldId, blurWorldId, 0, 0));
							failedCooldownUntil.put(url, System.currentTimeMillis() + RETRY_COOLDOWN_MS);
						} finally {
							// CRITICAL: keep url in inFlight until cache.put() completes on the Render thread!
							inFlight.remove(url);
						}
					});
				} catch (Exception e) {
					failedCooldownUntil.put(url, System.currentTimeMillis() + RETRY_COOLDOWN_MS);
				} finally {
					if (!handoffToRenderThread) {
						inFlight.remove(url);
					}
				}
			});
		} catch (java.util.concurrent.RejectedExecutionException ignored) {
			inFlight.remove(url);
		}
		return null;
	}

	/**
	 * Builds a strictly unique Identifier-safe key per GPU texture upload so releasing a replaced
	 * or evicted CoverEntry can NEVER accidentally release a live TextureManager registration.
	 */
	public static String buildUniqueTextureKey(long sequence, String url) {
		int hash = url != null ? url.hashCode() : 0;
		return Long.toUnsignedString(sequence) + "_" + Integer.toHexString(hash);
	}

	private Path cacheFileForUrl(String url) {
		if (diskCacheDir == null) return null;
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			byte[] h = md.digest(url.getBytes(StandardCharsets.UTF_8));
			StringBuilder sb = new StringBuilder(24);
			for (int i = 0; i < 12; i++) {
				sb.append(String.format("%02x", h[i]));
			}
			return diskCacheDir.resolve(sb + ".img");
		} catch (Exception e) {
			return diskCacheDir.resolve(Integer.toHexString(url.hashCode()) + ".img");
		}
	}

	private byte[] readFromDiskCache(String url) {
		Path p = cacheFileForUrl(url);
		if (p == null || !Files.exists(p)) return null;
		try {
			byte[] data = Files.readAllBytes(p);
			return data.length > 64 ? data : null;
		} catch (Exception ignored) {
			return null;
		}
	}

	private void writeToDiskCache(String url, byte[] data) {
		Path p = cacheFileForUrl(url);
		if (p == null || data == null || data.length < 64) return;
		try {
			Files.createDirectories(diskCacheDir);
			Files.write(p, data);
		} catch (Exception ignored) {
		}
	}

	private void pruneDiskCache() {
		if (diskCacheDir == null || !Files.isDirectory(diskCacheDir)) return;
		try (Stream<Path> s = Files.list(diskCacheDir)) {
			List<Path> files = s.filter(Files::isRegularFile).toList();
			if (files.size() <= MAX_DISK_COVERS) return;
			List<Path> sorted = files.stream()
				.sorted(Comparator.comparingLong(p -> {
					try { return Files.getLastModifiedTime(p).toMillis(); } catch (Exception e) { return 0L; }
				}))
				.toList();
			int toDelete = sorted.size() - MAX_DISK_COVERS;
			for (int i = 0; i < toDelete; i++) {
				try { Files.deleteIfExists(sorted.get(i)); } catch (Exception ignored) {}
			}
		} catch (Exception ignored) {
		}
	}

	public int getAccentColor(String url) {
		CoverEntry e = getOrLoad(url);
		return e != null ? e.primaryColor() : DEFAULT_ACCENT;
	}

	public int getSecondaryColor(String url) {
		CoverEntry e = getOrLoad(url);
		return e != null ? e.secondaryColor() : DEFAULT_SECONDARY;
	}

	private void evictIfNeeded() {
		while (cache.size() > MAX_CACHED_COVERS) {
			Iterator<Map.Entry<String, CoverEntry>> it = cache.entrySet().iterator();
			if (it.hasNext()) {
				CoverEntry oldest = it.next().getValue();
				it.remove();
				closeEntry(oldest);
			}
		}
	}

	private static void closeEntry(CoverEntry e) {
		if (e == null) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.getTextureManager() != null) {
			try { if (e.worldCoverId() != null) mc.getTextureManager().release(e.worldCoverId()); } catch (Exception ignored) {}
			try { if (e.worldBlurId() != null) mc.getTextureManager().release(e.worldBlurId()); } catch (Exception ignored) {}
		}
		try { if (e.texture() != null) e.texture().close(); } catch (Exception ignored) {}
		try { if (e.blurredBackdrop() != null) e.blurredBackdrop().close(); } catch (Exception ignored) {}
	}

	public void close() {
		closed = true;
		loader.shutdownNow();
		inFlight.clear();
		Minecraft mc = Minecraft.getInstance();
		if (mc != null) {
			mc.execute(() -> {
				synchronized (cache) {
					for (CoverEntry e : cache.values()) {
						closeEntry(e);
					}
					cache.clear();
				}
			});
		}
	}

	private static byte[] toPng(BufferedImage img) throws Exception {
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		ImageIO.write(img, "PNG", baos);
		return baos.toByteArray();
	}

	private static BufferedImage renderRoundedCover(BufferedImage src, int size, int arc) {
		BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		g.setClip(new RoundRectangle2D.Float(1f, 1f, size - 2f, size - 2f, arc, arc));
		g.drawImage(src, 0, 0, size, size, null);
		g.dispose();
		return out;
	}

	/**
	 * Creates a moody, softly blurred atmospheric rounded backdrop from the album art —
	 * gives the HUD mini-player a true native Yandex/Apple Music frosted glass look!
	 */
	private static BufferedImage renderAtmosphericBackdrop(BufferedImage src, int w, int h) {
		// Downscale to tiny 24x24 then upscale smoothly + box blur for rich natural bokeh wash
		BufferedImage tiny = new BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB);
		Graphics2D gt = tiny.createGraphics();
		gt.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		gt.drawImage(src, 0, 0, 24, 24, null);
		gt.dispose();

		BufferedImage expanded = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D ge = expanded.createGraphics();
		ge.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		ge.drawImage(tiny, -12, -12, w + 24, h + 24, null);
		ge.dispose();

		// Smooth 7x7 gaussian-like blur pass
		float[] kData = new float[25];
		for (int i = 0; i < 25; i++) kData[i] = 1.0f / 25.0f;
		ConvolveOp blur = new ConvolveOp(new Kernel(5, 5, kData), ConvolveOp.EDGE_NO_OP, null);
		BufferedImage blurred = blur.filter(expanded, null);

		// Compose into a crisp rounded glass rectangle darkened into deep Yandex charcoal with cover color bleed
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setClip(new RoundRectangle2D.Float(1f, 1f, w - 2f, h - 2f, 24f, 24f));
		g.setColor(new Color(14, 14, 18, 255));
		g.fillRect(0, 0, w, h);

		// Blend blurred album art subtly (brighter on left behind cover, moody on right behind text for crisp readability)
		g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.42f));
		g.drawImage(blurred, 0, 0, w, h, null);

		g.setComposite(AlphaComposite.SrcOver);
		g.setPaint(new GradientPaint(0, 0, new Color(12, 12, 16, 130), w, h, new Color(10, 10, 14, 225)));
		g.fillRect(0, 0, w, h);

		// Ultra-subtle inner top highlight (native macOS / Win11 acrylic glass edge)
		g.setColor(new Color(255, 255, 255, 26));
		g.draw(new RoundRectangle2D.Float(1.5f, 1.5f, w - 3f, h - 3f, 23f, 23f));
		g.dispose();
		return out;
	}

	private static int[] extractVibrantPalette(BufferedImage img) {
		int w = img.getWidth();
		int h = img.getHeight();
		int stepX = Math.max(1, w / 24);
		int stepY = Math.max(1, h / 24);

		float[] hsb = new float[3];
		int bestPrimary = DEFAULT_ACCENT;
		float bestPrimaryScore = -1f;
		int bestSecondary = DEFAULT_SECONDARY;
		float bestSecondaryScore = -1f;
		float primaryHue = 0.13f;

		for (int y = 0; y < h; y += stepY) {
			for (int x = 0; x < w; x += stepX) {
				int rgb = img.getRGB(x, y);
				Color.RGBtoHSB((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, hsb);
				if (hsb[2] < 0.22f || hsb[1] < 0.18f) continue;
				float score = hsb[1] * 1.4f + (1.0f - Math.abs(hsb[2] - 0.72f)) * 0.9f;
				if (score > bestPrimaryScore) {
					bestPrimaryScore = score;
					primaryHue = hsb[0];
					bestPrimary = boostColor(hsb[0], hsb[1], hsb[2]);
				}
			}
		}

		for (int y = 0; y < h; y += stepY) {
			for (int x = 0; x < w; x += stepX) {
				int rgb = img.getRGB(x, y);
				Color.RGBtoHSB((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, hsb);
				if (hsb[2] < 0.20f || hsb[1] < 0.15f) continue;
				float hueDist = Math.abs(hsb[0] - primaryHue);
				hueDist = Math.min(hueDist, 1.0f - hueDist);
				float score = hsb[1] * 1.1f + hueDist * 2.2f + (1.0f - Math.abs(hsb[2] - 0.65f)) * 0.6f;
				if (score > bestSecondaryScore && hueDist > 0.08f) {
					bestSecondaryScore = score;
					bestSecondary = boostColor(hsb[0], hsb[1], hsb[2]);
				}
			}
		}

		if (bestSecondaryScore < 0f) {
			bestSecondary = boostColor((primaryHue + 0.14f) % 1.0f, 0.75f, 0.92f);
		}
		bestPrimary = com.neonmusic.mc.render.UiRenderHelper.ensureReadableContrast(bestPrimary);
		bestSecondary = com.neonmusic.mc.render.UiRenderHelper.ensureReadableContrast(bestSecondary, 0.18f);
		return new int[]{bestPrimary, bestSecondary};
	}

	private static int boostColor(float h, float s, float b) {
		float ns = Math.max(0.58f, Math.min(0.95f, s * 1.16f));
		float nb = Math.max(0.78f, Math.min(1.0f, b * 1.18f));
		return 0xFF000000 | (Color.HSBtoRGB(h, ns, nb) & 0x00FFFFFF);
	}
}
