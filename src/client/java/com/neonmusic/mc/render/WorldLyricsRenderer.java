package com.neonmusic.mc.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.neonmusic.audio.MusicPlayerController;
import com.neonmusic.config.NeonMusicConfig;
import com.neonmusic.lyrics.WorldLyricParticle;
import com.neonmusic.lyrics.WorldLyricsManager;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Renders chunky 3D volumetric extruded world-space typography PLUS true 3D custom visual props:
 * - Rotating 3D Rust C4 with blinking LED, 3D Sulfur crystal, 3D Code Lock, 3D metallic Rust Gear
 * - Spinning extruded 3D Winter Snowflakes & Holiday Stars for Let It Snow
 * - 90s Grunge Acid-Yellow 3D Smiley, VHS cyan/magenta chromatic split, 3D lightning arcs & shockwaves
 */
public class WorldLyricsRenderer {
	private static final float BASE_WORLD_GLYPH_SCALE = 0.068f;

	private final MusicPlayerController controller;
	private final WorldLyricsManager manager;

	public WorldLyricsRenderer(MusicPlayerController controller, WorldLyricsManager manager) {
		this.controller = controller;
		this.manager = manager;
	}

	public void collectWorldLyrics(LevelSubmitContext context) {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.font == null) return;

		manager.syncAndSpawn(mc);

		NeonMusicConfig cfg = controller.config();
		if (!cfg.lyrics3dEnabled) return;

		List<WorldLyricParticle> particles = manager.getActiveParticles();
		if (particles.isEmpty()) return;

		Font font = mc.font;
		PoseStack poseStack = context.poseStack();
		SubmitNodeCollector collector = context.submitNodeCollector();
		Vec3 camPos = context.levelState().cameraRenderState.pos;
		long nowMs = System.currentTimeMillis();
		float beat = controller.audio().getBeatEnergy();
		float[] spectrum = controller.audio().getVisualizerBandsSnapshot();
		float beatPulse = cfg.lyrics3dBeatPulse ? (1.0f + beat * 0.14f) : 1.0f;

		int layers = Math.max(6, Math.min(24, cfg.lyrics3dExtrusionLayers));
		float totalDepth = cfg.lyrics3dExtrusionDepth;

		for (WorldLyricParticle p : particles) {
			float alpha = p.computeAlpha(nowMs);
			if (alpha <= 0.02f) continue;

			Vec3 worldPos = p.currentWorldPos(nowMs, beat);
			Vec3 rel = worldPos.subtract(camPos);
			double distSq = rel.lengthSqr();
			if (distSq > 72.0 * 72.0) continue;

			// Smooth cinematic fade-out when flying directly through a word (0.42..1.15 blocks)
			double dist = Math.sqrt(distSq);
			float nearFade;
			if (dist < 0.42) {
				continue;
			} else if (dist < 1.15) {
				float nf = (float) ((dist - 0.42) / 0.73);
				nearFade = nf * nf * (3.0f - 2.0f * nf);
			} else {
				nearFade = 1.0f;
			}
			float farFade = dist > 46.0
				? (float) Math.max(0.0, 1.0 - (dist - 46.0) / 26.0)
				: 1.0f;
			float finalAlpha = alpha * nearFade * farFade;
			if (finalAlpha <= 0.02f) continue;

			float worldScale = BASE_WORLD_GLYPH_SCALE * cfg.lyrics3dScale * p.computeAnimScale(nowMs, beat) * beatPulse;
			if (worldScale <= 0.001f) continue;

			float yawDeg = p.currentYawDeg(nowMs);
			double yawRad = Math.toRadians(yawDeg);
			Vec3 frontNormal = new Vec3(Math.sin(yawRad), 0.0, Math.cos(yawRad));
			Vec3 toCam = camPos.subtract(worldPos);
			boolean viewingFromFront = toCam.dot(frontNormal) >= 0.0;

			poseStack.pushPose();
			poseStack.translate(rel.x, rel.y, rel.z);
			poseStack.rotateDegrees(Axis.YP, yawDeg);
			poseStack.rotateDegrees(Axis.XP, -p.basePitchDeg);
			poseStack.rotateDegrees(Axis.ZP, p.currentRollDeg(nowMs, beat));

			NeonMusicConfig.LyricFontStyle fontStyle = (p.fontOverride != null) ? p.fontOverride : cfg.lyrics3dFont;

			int lineCount = p.lines.size();
			if (lineCount == 0) {
				// Pure 3D beat-reactive sculpture (zero-lyrics special tracks & instrumental solos!)
				WorldPropRenderer.renderPropsAndEffects(poseStack, collector, p, 0.0f, 0.35f, finalAlpha, nowMs, beat, spectrum);
				poseStack.popPose();
				continue;
			}
			FormattedCharSequence[] seqs = new FormattedCharSequence[lineCount];
			int[] widths = new int[lineCount];
			int maxPixelWidth = 0;
			for (int i = 0; i < lineCount; i++) {
				MutableComponent comp = UiRenderHelper.lyricsText(p.lines.get(i), fontStyle);
				seqs[i] = comp.getVisualOrderText();
				widths[i] = font.width(seqs[i]);
				if (widths[i] > maxPixelWidth) maxPixelWidth = widths[i];
			}

			int lineStepY = font.lineHeight + 3;
			float totalHeight = (lineCount - 1) * lineStepY + font.lineHeight;
			float startY = -totalHeight * 0.5f;

			// Render true 3D volumetric props, expanding shockwave rings, raid beam & 3D EQ pillars around the word!
			float halfWWorld = (maxPixelWidth * 0.5f) * worldScale;
			float halfHWorld = (totalHeight * 0.5f) * worldScale;
			WorldPropRenderer.renderPropsAndEffects(poseStack, collector, p, halfWWorld, halfHWorld, finalAlpha, nowMs, beat, spectrum);

			// Adaptive distance LOD: halves extrusion layers cleanly for distant words (up to 50% GPU savings!)
			int effectiveLayers = layers;
			if (cfg.lyrics3dAdaptiveLod) {
				if (dist > 28.0) effectiveLayers = Math.max(4, layers / 3);
				else if (dist > 16.0) effectiveLayers = Math.max(5, layers / 2);
			}

			// Front volumetric text stack
			renderVolumetricStack(
				poseStack, collector, seqs, widths, startY, lineStepY,
				worldScale, effectiveLayers, totalDepth, finalAlpha,
				p, nowMs, beat, true, viewingFromFront, cfg.lyrics3dDoubleSidedReadable
			);

			// Back volumetric text stack
			renderVolumetricStack(
				poseStack, collector, seqs, widths, startY, lineStepY,
				worldScale, effectiveLayers, totalDepth, finalAlpha,
				p, nowMs, beat, false, !viewingFromFront, cfg.lyrics3dDoubleSidedReadable
			);

			poseStack.popPose();
		}
	}

	private static void renderVolumetricStack(
		PoseStack poseStack,
		SubmitNodeCollector collector,
		FormattedCharSequence[] seqs,
		int[] widths,
		float startY,
		int lineStepY,
		float worldScale,
		int layers,
		float totalDepth,
		float alpha,
		WorldLyricParticle p,
		long nowMs,
		float beat,
		boolean isFrontSide,
		boolean isCameraFacingThisSide,
		boolean doubleSidedReadable
	) {
		poseStack.pushPose();
		if (!isFrontSide) {
			poseStack.rotateDegrees(Axis.YP, 180.0f);
		}

		// Verified Mojang TextDisplayRenderer 3D text transform
		poseStack.rotateDegrees(Axis.YP, 180.0f);
		poseStack.scale(-worldScale, -worldScale, -worldScale);

		float halfDepthLocal = (totalDepth * 0.5f) / worldScale;
		int sideSlices = Math.max(4, layers);

		// 90s Grunge Chromatic Split Ghost Layers (cleanly behind outer face for vivid non-clipping glow!)
		if (p.chromaticGlitch && (isFrontSide || doubleSidedReadable)) {
			float jitter = (float) (1.3 + beat * 2.5 + Math.sin(nowMs * 0.045) * 0.85);
			int cyanGhost = UiRenderHelper.withAlpha(0xFF00F0FF, alpha * 0.62f);
			int magentaGhost = UiRenderHelper.withAlpha(0xFFFF2468, alpha * 0.62f);
			OrderedSubmitNodeCollector ghostCol = collector.order(isCameraFacingThisSide ? 28 : 2);

			poseStack.pushPose();
			poseStack.translate(-jitter, -jitter * 0.35f, halfDepthLocal - 0.25f);
			for (int i = 0; i < seqs.length; i++) {
				ghostCol.submitText(poseStack, -widths[i] * 0.5f, startY + i * lineStepY, seqs[i],
					false, Font.DisplayMode.NORMAL, LightCoordsUtil.FULL_BRIGHT, cyanGhost, 0, 0);
			}
			poseStack.popPose();

			poseStack.pushPose();
			poseStack.translate(jitter, jitter * 0.35f, halfDepthLocal - 0.35f);
			for (int i = 0; i < seqs.length; i++) {
				ghostCol.submitText(poseStack, -widths[i] * 0.5f, startY + i * lineStepY, seqs[i],
					false, Font.DisplayMode.NORMAL, LightCoordsUtil.FULL_BRIGHT, magentaGhost, 0, 0);
			}
			poseStack.popPose();
		}

		for (int layer = 0; layer < sideSlices; layer++) {
			float t = (float) layer / (sideSlices - 1);
			float zLocal = -halfDepthLocal + t * (halfDepthLocal * 2.0f);

			boolean isOuterFace = (layer == sideSlices - 1);
			boolean isBevelRim = (layer == sideSlices - 2);
			int layerRgb;
			float layerAlpha;
			int outlineCol = 0;

			if (isOuterFace) {
				if (isFrontSide || doubleSidedReadable) {
					if (p.faceColorOverride != 0) {
						layerRgb = p.faceColorOverride;
					} else {
						layerRgb = p.isAccentWord
							? UiRenderHelper.lerpColor(0xFFFFFFFF, UiRenderHelper.YM_YELLOW, 0.28f)
							: UiRenderHelper.lerpColor(0xFFFFFFFF, p.primaryColor, 0.08f);
					}
					layerAlpha = alpha;
					outlineCol = UiRenderHelper.withAlpha(UiRenderHelper.darken(p.primaryColor, 0.24f), alpha * 0.94f);
				} else {
					layerRgb = UiRenderHelper.darken(p.secondaryColor, 0.42f);
					layerAlpha = alpha * 0.96f;
					outlineCol = UiRenderHelper.withAlpha(0xFF09090D, alpha * 0.82f);
				}
			} else if (isBevelRim) {
				layerRgb = UiRenderHelper.lerpColor(p.primaryColor, 0xFFFFFFFF, 0.32f);
				layerAlpha = alpha * 0.94f;
			} else if (layer == 0) {
				// Crisp dark shadow backplate rim so white/pastel lyrics pop against bright daylight sky & snow!
				layerRgb = UiRenderHelper.darken(p.secondaryColor, 0.16f);
				layerAlpha = alpha * 0.88f;
				outlineCol = UiRenderHelper.withAlpha(0xFF07070B, alpha * 0.78f);
			} else {
				float depthShade = 0.20f + 0.72f * t;
				int grad = UiRenderHelper.lerpColor(p.secondaryColor, p.primaryColor, t);
				layerRgb = UiRenderHelper.darken(grad, depthShade);
				layerAlpha = alpha * (0.72f + 0.24f * t);
			}

			int argb = UiRenderHelper.withAlpha(layerRgb, layerAlpha);
			if ((argb >>> 24) < 6) continue;

			poseStack.pushPose();
			poseStack.translate(0.0f, 0.0f, zLocal);

			int order = (isCameraFacingThisSide ? 30 : 0) + layer;
			OrderedSubmitNodeCollector ordered = collector.order(order);

			for (int i = 0; i < seqs.length; i++) {
				float drawX = -widths[i] * 0.5f;
				float drawY = startY + i * lineStepY;
				ordered.submitText(
					poseStack,
					drawX,
					drawY,
					seqs[i],
					false,
					Font.DisplayMode.NORMAL,
					LightCoordsUtil.FULL_BRIGHT,
					argb,
					0,
					outlineCol
				);
			}

			poseStack.popPose();
		}

		poseStack.popPose();
	}
}
