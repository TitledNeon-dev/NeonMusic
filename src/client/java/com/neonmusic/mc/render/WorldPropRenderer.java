package com.neonmusic.mc.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.neonmusic.lyrics.SpecialTrackTheme;
import com.neonmusic.lyrics.WorldLyricParticle;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import org.joml.Matrix4fc;

/**
 * Renders 20 true 3D volumetric props, expanding shockwave rings, sweeping club lasers,
 * lighthouse beams, raid flares, crackling grunge arcs, and live Goertzel 3D EQ pillars!
 */
public final class WorldPropRenderer {
	private WorldPropRenderer() {}

	public static void renderPropsAndEffects(
		PoseStack poseStack,
		SubmitNodeCollector collector,
		WorldLyricParticle p,
		float wordHalfWidthWorld,
		float wordHalfHeightWorld,
		float alpha,
		long nowMs,
		float beat,
		float[] spectrumBands
	) {
		WorldPropTextures.ensureInitialized();
		float age = p.ageSeconds(nowMs);

		// 0) Subtle readability aura behind emphasized/special 3D words
		if ((p.isAccentWord || p.propKind != SpecialTrackTheme.PropKind.NONE) && alpha > 0.08f) {
			poseStack.pushPose();
			poseStack.translate(0.0f, 0.0f, -0.18f);
			poseStack.scale(Math.max(1.2f, wordHalfWidthWorld * 1.45f), Math.max(0.75f, wordHalfHeightWorld * 1.8f), 1.0f);
			renderSoftGlowQuad(poseStack, collector.order(16), 1.0f, p.primaryColor, alpha * 0.24f);
			poseStack.popPose();
		}

		// 1) Expanding 3D luminous shockwave ring (+ secondary echo, + 3rd ring for TRIPLE_RING!)
		if (p.shockwaveRing && age < 0.85f) {
			emitShockwaveRing(poseStack, collector.order(22), age, 0.0f, 0.72f, wordHalfWidthWorld, p.ringColor, alpha * 0.85f, 0.14f);
			if (age > 0.10f) {
				emitShockwaveRing(poseStack, collector.order(21), age, 0.10f, 0.68f, wordHalfWidthWorld, p.secondaryColor, alpha * 0.44f, 0.06f);
			}
			if (p.stageEffect == SpecialTrackTheme.StageEffect.TRIPLE_RING && age > 0.20f) {
				emitShockwaveRing(poseStack, collector.order(20), age, 0.20f, 0.65f, wordHalfWidthWorld, 0xFFFFE53B, alpha * 0.55f, 0.07f);
			}
		}

		// 2) Dedicated 3D Stage Lighting Effects
		switch (p.stageEffect) {
			case RAID_BEAM -> {
				if (age < 1.15f) {
					renderVerticalBeam(poseStack, collector.order(19), (1.0f - age / 1.15f) * alpha, 1.0f, 0.25f, 0.12f, 3.6f);
				}
			}
			case CLUB_LASERS -> renderSweepingClubLasers(poseStack, collector.order(19), wordHalfWidthWorld, alpha, nowMs, beat);
			case LIGHTHOUSE_BEAM -> renderLighthouseBeam(poseStack, collector.order(19), alpha, nowMs);
			case SPECTRUM_PILLARS -> {
				if (spectrumBands != null && spectrumBands.length >= 8 && alpha > 0.12f) {
					render3dSpectrumPillars(poseStack, collector.order(25), wordHalfWidthWorld, wordHalfHeightWorld, spectrumBands, alpha, beat);
				}
			}
			default -> {}
		}

		// 3) Crackling 3D electric lightning arcs on chromatic glitch drops
		if (p.chromaticGlitch && alpha > 0.12f) {
			renderGrungeLightningArcs(poseStack, collector.order(24), wordHalfWidthWorld, wordHalfHeightWorld, alpha, nowMs, beat, p.bobPhase);
		}

		// 4) Dedicated 3D sculpted prop cleanly floating beside the word
		if (p.propKind == null || p.propKind == SpecialTrackTheme.PropKind.NONE) {
			return;
		}

		float sideSign = ((int) Math.floor(p.bobPhase * 10.0f) % 2 == 0) ? 1.0f : -1.0f;
		float propScale = Math.min(1.0f, age / 0.20f);
		float smoothScale = propScale * propScale * (3.0f - 2.0f * propScale);
		float offsetX = sideSign * (wordHalfWidthWorld + 0.54f);
		float offsetY = (float) Math.sin(age * 2.6f + p.bobPhase) * 0.12f + 0.08f;

		poseStack.pushPose();
		poseStack.translate(offsetX, offsetY, 0.0f);
		poseStack.scale(smoothScale, smoothScale, smoothScale);

		switch (p.propKind) {
			case RUST_C4 -> render3dRustC4(poseStack, collector, alpha, nowMs, age);
			case RUST_CODELOCK -> render3dRustCodeLock(poseStack, collector, alpha, nowMs, age);
			case RUST_SULFUR -> render3dCrystalOctahedron(poseStack, collector, alpha, age, 0xFFFFEE66, 0xFFFFC826, 0xFFD98816, 0xFFA6520E, 0.20f, 0.34f);
			case ICE_SHARD -> render3dCrystalOctahedron(poseStack, collector, alpha, age, 0xFFFFFFFF, 0xFF8EF0FF, 0xFF32A8FF, 0xFF1452C4, 0.15f, 0.42f);
			case DIAMOND_GEM -> render3dCrystalOctahedron(poseStack, collector, alpha, age, 0xFFFFFFFF, 0xFF66EEFF, 0xFF3378FF, 0xFF1E3298, 0.24f, 0.32f);
			case BOOM_STAR -> render3dBoomStar(poseStack, collector, alpha, age, beat);
			case CASH_STACK -> render3dCashStack(poseStack, collector, alpha, age);
			case SONIC_RING -> render3dSpinningRing(poseStack, collector, alpha, age, 0xFFFFDF38, 0xFFD99A14, 185.0f);
			case HAIR_TIE_RING -> render3dSpinningRing(poseStack, collector, alpha, age, 0xFFFF78A8, 0xFFC43B72, 90.0f);
			case RUST_GEAR -> renderExtruded3dEmblem(poseStack, collector, WorldPropTextures.RUST_GEAR,
				0.40f, 0.10f, 7, 0xFFCE422B, alpha, age * 42.0f, (float) Math.sin(age * 1.8) * 18.0f, age * 72.0f);
			case SNOW_CRYSTAL -> renderExtruded3dEmblem(poseStack, collector, WorldPropTextures.SNOWFLAKE,
				0.36f, 0.07f, 6, 0xFF7AD9FF, alpha, age * 55.0f, (float) Math.sin(age * 2.0) * 20.0f, age * 38.0f);
			case SNOW_STAR -> {
				renderSoftGlowQuad(poseStack, collector.order(20), 0.56f, 0xFFFFCC55, alpha * 0.55f);
				renderExtruded3dEmblem(poseStack, collector, WorldPropTextures.HOLIDAY_STAR,
					0.36f, 0.07f, 6, 0xFFFFB830, alpha, age * 48.0f, (float) Math.cos(age * 1.7) * 16.0f, -age * 26.0f);
			}
			case NIRVANA_SMILEY -> {
				renderSoftGlowQuad(poseStack, collector.order(20), 0.55f, 0xFFFFE81F, alpha * 0.42f);
				float rockTilt = (float) Math.sin(age * 9.0 + p.bobPhase) * (10.0f + beat * 14.0f);
				renderExtruded3dEmblem(poseStack, collector, WorldPropTextures.GRUNGE_SMILEY,
					0.42f, 0.09f, 7, 0xFFFFE81F, alpha, age * 65.0f, rockTilt * 0.5f, rockTilt);
			}
			case NIRVANA_BOLT -> renderLuminousBoltProp(poseStack, collector.order(36), alpha, nowMs, beat);
			case CHROME_SHIELD -> renderExtruded3dEmblem(poseStack, collector, WorldPropTextures.CHROME_SHIELD,
				0.40f, 0.10f, 7, 0xFF2EE8FF, alpha, age * 75.0f, (float) Math.sin(age * 2.5) * 14.0f, 0.0f);
			case NEON_MOON -> {
				renderSoftGlowQuad(poseStack, collector.order(20), 0.52f, 0xFFC58CFF, alpha * 0.44f);
				renderExtruded3dEmblem(poseStack, collector, WorldPropTextures.NEON_MOON,
					0.38f, 0.07f, 6, 0xFFB078FF, alpha, age * 38.0f, (float) Math.sin(age * 1.4) * 12.0f, (float) Math.sin(age * 2.0) * 10.0f);
			}
			case CITRUS_SLICE -> renderExtruded3dEmblem(poseStack, collector, WorldPropTextures.CITRUS_SLICE,
				0.39f, 0.09f, 7, 0xFF8CFF33, alpha, age * 55.0f, 12.0f, age * 95.0f);
			case SUNSET_DISC -> {
				renderSoftGlowQuad(poseStack, collector.order(20), 0.56f, 0xFFFF8833, alpha * 0.48f);
				renderExtruded3dEmblem(poseStack, collector, WorldPropTextures.SUNSET_DISC,
					0.40f, 0.07f, 6, 0xFFFF6644, alpha, age * 32.0f, (float) Math.sin(age * 1.2) * 10.0f, 0.0f);
			}
			case CHERRY_BLOSSOM -> {
				renderSoftGlowQuad(poseStack, collector.order(20), 0.52f, 0xFFFF98CC, alpha * 0.45f);
				renderExtruded3dEmblem(poseStack, collector, WorldPropTextures.CHERRY_BLOSSOM,
					0.38f, 0.07f, 6, 0xFFFF7AB8, alpha, age * 48.0f, (float) Math.sin(age * 2.0) * 20.0f, age * 40.0f);
			}
			case NEON_SKULL -> renderExtruded3dEmblem(poseStack, collector, WorldPropTextures.NEON_SKULL,
				0.40f, 0.10f, 7, 0xFF7BFF52, alpha, age * 70.0f, (float) Math.sin(age * 5.0) * 12.0f, (float) Math.cos(age * 6.0) * 8.0f);
			case WHITE_STAR -> {
				renderSoftGlowQuad(poseStack, collector.order(20), 0.58f, 0xFFFFC0E0, alpha * 0.50f);
				renderExtruded3dEmblem(poseStack, collector, WorldPropTextures.WHITE_STAR,
					0.40f, 0.07f, 6, 0xFFFFB2D8, alpha, age * 62.0f, (float) Math.sin(age * 2.1) * 16.0f, -age * 28.0f);
			}
			case CASSETTE_TAPE -> renderExtruded3dEmblem(poseStack, collector, WorldPropTextures.CASSETTE_TAPE,
				0.40f, 0.10f, 7, 0xFFFF5C9E, alpha, age * 58.0f, (float) Math.sin(age * 2.4) * 16.0f, (float) Math.cos(age * 2.0) * 8.0f);
			case WINE_EMBLEM -> {
				renderSoftGlowQuad(poseStack, collector.order(20), 0.52f, 0xFFD91E48, alpha * 0.45f);
				renderExtruded3dEmblem(poseStack, collector, WorldPropTextures.WINE_EMBLEM,
					0.38f, 0.09f, 7, 0xFFD91E48, alpha, age * 64.0f, 14.0f, (float) Math.sin(age * 1.8) * 8.0f);
			}
			case NONE -> {}
		}

		poseStack.popPose();
	}

	private static void emitShockwaveRing(
		PoseStack poseStack, OrderedSubmitNodeCollector out,
		float age, float delay, float dur, float halfW, int rgb, float maxAlpha, float maxThick
	) {
		float local = age - delay;
		if (local < 0.0f || local >= dur) return;
		float prog = local / dur;
		float eased = 1.0f - (1.0f - prog) * (1.0f - prog) * (1.0f - prog);
		float radius = Math.max(0.50f, halfW * 0.42f) + eased * (1.40f + halfW * 0.40f);
		float thick = (1.0f - prog) * maxThick + 0.025f;
		float a = (1.0f - prog) * (1.0f - prog) * maxAlpha;
		if (a > 0.02f) {
			renderLuminousRing(poseStack, out, radius, thick, rgb, a);
		}
	}

	// ==================== True 3D Sculpted Geometric Props ====================

	private static void render3dCashStack(PoseStack poseStack, SubmitNodeCollector collector, float alpha, float age) {
		poseStack.pushPose();
		poseStack.rotateDegrees(Axis.YP, age * 95.0f);
		poseStack.rotateDegrees(Axis.XP, 20.0f + (float) Math.sin(age * 3.0) * 10.0f);
		renderSoftGlowQuad(poseStack, collector.order(22), 0.48f, 0xFF1EE87A, alpha * 0.42f);

		collector.order(38).submitCustomGeometry(poseStack, RenderTypes.text(WorldPropTextures.SOLID_WHITE), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			// Stacked emerald dollar brick
			drawBox(m, vc, -0.26f, -0.10f, -0.13f, 0.26f, 0.10f, 0.13f, 0xFF28B862, alpha);
			// Crisp pale-mint top bill trim
			drawBox(m, vc, -0.23f, 0.10f, -0.10f, 0.23f, 0.112f, 0.10f, 0xFFA6F5C4, alpha);
			// Luxury gleaming gold currency strap around the center
			drawBox(m, vc, -0.065f, -0.112f, -0.142f, 0.065f, 0.118f, 0.142f, 0xFFFFD84D, alpha);
		});
		poseStack.popPose();
	}

	private static void render3dSpinningRing(
		PoseStack poseStack, SubmitNodeCollector collector, float alpha, float age,
		int outerRgb, int innerRgb, float rpmDegPerSec
	) {
		poseStack.pushPose();
		poseStack.rotateDegrees(Axis.YP, age * rpmDegPerSec);
		poseStack.rotateDegrees(Axis.XP, 16.0f);
		renderSoftGlowQuad(poseStack, collector.order(22), 0.46f, outerRgb, alpha * 0.40f);

		collector.order(38).submitCustomGeometry(poseStack, RenderTypes.text(WorldPropTextures.SOLID_WHITE), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			int segs = 18;
			float rOut = 0.30f, rIn = 0.21f, halfZ = 0.055f;
			int cBright = UiRenderHelper.withAlpha(outerRgb, alpha);
			int cSide = UiRenderHelper.withAlpha(innerRgb, alpha);
			for (int i = 0; i < segs; i++) {
				double a0 = (i * 2.0 * Math.PI) / segs;
				double a1 = ((i + 1) * 2.0 * Math.PI) / segs;
				float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
				float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
				// Front & back flat ring faces
				emitQuad(m, vc, c0 * rIn, s0 * rIn, halfZ, c0 * rOut, s0 * rOut, halfZ, c1 * rOut, s1 * rOut, halfZ, c1 * rIn, s1 * rIn, halfZ, cBright);
				emitQuad(m, vc, c1 * rIn, s1 * rIn, -halfZ, c1 * rOut, s1 * rOut, -halfZ, c0 * rOut, s0 * rOut, -halfZ, c0 * rIn, s0 * rIn, -halfZ, cBright);
				// Outer & inner rim walls (real 3D thickness!)
				emitQuad(m, vc, c0 * rOut, s0 * rOut, -halfZ, c0 * rOut, s0 * rOut, halfZ, c1 * rOut, s1 * rOut, halfZ, c1 * rOut, s1 * rOut, -halfZ, cSide);
				emitQuad(m, vc, c1 * rIn, s1 * rIn, -halfZ, c1 * rIn, s1 * rIn, halfZ, c0 * rIn, s0 * rIn, halfZ, c0 * rIn, s0 * rIn, -halfZ, cSide);
			}
		});
		poseStack.popPose();
	}

	private static void render3dBoomStar(PoseStack poseStack, SubmitNodeCollector collector, float alpha, float age, float beat) {
		poseStack.pushPose();
		float pulse = 1.0f + beat * 0.28f;
		poseStack.scale(pulse, pulse, pulse);
		poseStack.rotateDegrees(Axis.YP, age * 140.0f);
		poseStack.rotateDegrees(Axis.ZP, age * 90.0f);
		renderSoftGlowQuad(poseStack, collector.order(22), 0.54f, 0xFFFF6622, alpha * 0.55f);

		collector.order(38).submitCustomGeometry(poseStack, RenderTypes.text(WorldPropTextures.SOLID_WHITE), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			// Intersecting 3-axis fiery starburst spikes
			drawBox(m, vc, -0.34f, -0.06f, -0.06f, 0.34f, 0.06f, 0.06f, 0xFFFF5E1A, alpha);
			drawBox(m, vc, -0.06f, -0.34f, -0.06f, 0.06f, 0.34f, 0.06f, 0xFFFFE53B, alpha);
			drawBox(m, vc, -0.06f, -0.06f, -0.34f, 0.06f, 0.06f, 0.34f, 0xFF19F0FF, alpha);
			drawBox(m, vc, -0.14f, -0.14f, -0.14f, 0.14f, 0.14f, 0.14f, 0xFFFFFFFF, alpha);
		});
		poseStack.popPose();
	}

	private static void render3dRustC4(PoseStack poseStack, SubmitNodeCollector collector, float alpha, long nowMs, float age) {
		poseStack.pushPose();
		poseStack.rotateDegrees(Axis.YP, age * 85.0f);
		poseStack.rotateDegrees(Axis.XP, 16.0f + (float) Math.sin(age * 3.0) * 10.0f);
		poseStack.rotateDegrees(Axis.ZP, -12.0f);

		boolean ledOn = ((nowMs / 160L) % 2L) == 0L;
		collector.order(38).submitCustomGeometry(poseStack, RenderTypes.text(WorldPropTextures.SOLID_WHITE), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			drawBox(m, vc, -0.24f, -0.15f, -0.11f, 0.24f, 0.15f, 0.11f, 0xFF7B7456, alpha);
			drawBox(m, vc, -0.17f, -0.162f, -0.122f, -0.10f, 0.162f, 0.122f, 0xFF262426, alpha);
			drawBox(m, vc, 0.10f, -0.162f, -0.122f, 0.17f, 0.162f, 0.122f, 0xFF262426, alpha);
			drawBox(m, vc, -0.09f, -0.10f, 0.11f, 0.09f, 0.10f, 0.145f, 0xFF3E3B3E, alpha);
			drawBox(m, vc, -0.09f, -0.10f, -0.145f, 0.09f, 0.10f, -0.11f, 0xFF3E3B3E, alpha);
			drawBox(m, vc, -0.065f, 0.015f, 0.145f, 0.065f, 0.075f, 0.158f, 0xFF1A3322, alpha);
			int ledCol = ledOn ? 0xFFFF2211 : 0xFF55110B;
			drawBox(m, vc, 0.025f, -0.075f, 0.145f, 0.070f, -0.030f, 0.166f, ledCol, alpha);
			drawBox(m, vc, -0.070f, -0.075f, -0.166f, -0.025f, -0.030f, -0.145f, ledCol, alpha);
			drawBox(m, vc, -0.03f, 0.15f, -0.03f, 0.03f, 0.21f, 0.03f, 0xFFD96532, alpha);
		});

		if (ledOn) {
			poseStack.pushPose();
			poseStack.translate(0.05f, -0.05f, 0.18f);
			renderSoftGlowQuad(poseStack, collector.order(40), 0.22f, 0xFFFF2A18, alpha * 0.90f);
			poseStack.popPose();
		}
		poseStack.popPose();
	}

	private static void render3dRustCodeLock(PoseStack poseStack, SubmitNodeCollector collector, float alpha, long nowMs, float age) {
		poseStack.pushPose();
		poseStack.rotateDegrees(Axis.YP, age * 65.0f);
		poseStack.rotateDegrees(Axis.XP, (float) Math.sin(age * 2.2) * 14.0f);

		boolean unlockedGreen = ((nowMs / 450L) % 2L) == 0L;
		int ledCol = unlockedGreen ? 0xFF2BFF70 : 0xFFFF2E2E;

		collector.order(38).submitCustomGeometry(poseStack, RenderTypes.text(WorldPropTextures.SOLID_WHITE), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			drawBox(m, vc, -0.16f, -0.21f, -0.07f, 0.16f, 0.21f, 0.07f, 0xFF3E3D42, alpha);
			drawBox(m, vc, -0.12f, -0.16f, 0.07f, 0.12f, 0.05f, 0.09f, 0xFF232226, alpha);
			for (int r = 0; r < 3; r++) {
				for (int c = 0; c < 3; c++) {
					float bx = -0.085f + c * 0.068f;
					float by = -0.135f + r * 0.062f;
					drawBox(m, vc, bx, by, 0.09f, bx + 0.040f, by + 0.036f, 0.105f, 0xFFB8B0A6, alpha);
				}
			}
			drawBox(m, vc, -0.09f, 0.09f, 0.07f, 0.09f, 0.155f, 0.105f, ledCol, alpha);
			drawBox(m, vc, -0.09f, 0.09f, -0.105f, 0.09f, 0.155f, -0.07f, ledCol, alpha);
		});

		poseStack.pushPose();
		poseStack.translate(0.0f, 0.12f, 0.12f);
		renderSoftGlowQuad(poseStack, collector.order(40), 0.24f, ledCol, alpha * 0.75f);
		poseStack.popPose();
		poseStack.popPose();
	}

	private static void render3dCrystalOctahedron(
		PoseStack poseStack, SubmitNodeCollector collector, float alpha, float age,
		int cTopBright, int cTopMid, int cBotMid, int cBotDark, float radXZ, float radY
	) {
		poseStack.pushPose();
		poseStack.rotateDegrees(Axis.YP, age * 95.0f);
		poseStack.rotateDegrees(Axis.ZP, 18.0f + (float) Math.sin(age * 2.5) * 12.0f);

		renderSoftGlowQuad(poseStack, collector.order(22), 0.48f, cTopMid, alpha * 0.45f);

		collector.order(38).submitCustomGeometry(poseStack, RenderTypes.text(WorldPropTextures.SOLID_WHITE), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			drawTriAsQuad(m, vc, 0, radY, 0,  -radXZ, 0, 0,   0, 0, radXZ,   cTopBright, alpha);
			drawTriAsQuad(m, vc, 0, radY, 0,   0, 0, radXZ,   radXZ, 0, 0,   cTopMid, alpha);
			drawTriAsQuad(m, vc, 0, radY, 0,   radXZ, 0, 0,   0, 0, -radXZ,  cTopBright, alpha);
			drawTriAsQuad(m, vc, 0, radY, 0,   0, 0, -radXZ, -radXZ, 0, 0,   cTopMid, alpha);
			drawTriAsQuad(m, vc, 0, -radY, 0,  0, 0, radXZ,  -radXZ, 0, 0,   cBotMid, alpha);
			drawTriAsQuad(m, vc, 0, -radY, 0,  radXZ, 0, 0,   0, 0, radXZ,   cBotDark, alpha);
			drawTriAsQuad(m, vc, 0, -radY, 0,  0, 0, -radXZ,  radXZ, 0, 0,   cBotMid, alpha);
			drawTriAsQuad(m, vc, 0, -radY, 0, -radXZ, 0, 0,   0, 0, -radXZ,  cBotDark, alpha);
		});
		poseStack.popPose();
	}

	private static void renderExtruded3dEmblem(
		PoseStack poseStack, SubmitNodeCollector collector, Identifier textureId,
		float halfSize, float thickness, int slices, int edgeTintRgb,
		float alpha, float rotY, float rotX, float rotZ
	) {
		poseStack.pushPose();
		poseStack.rotateDegrees(Axis.YP, rotY);
		poseStack.rotateDegrees(Axis.XP, rotX);
		poseStack.rotateDegrees(Axis.ZP, rotZ);

		collector.order(38).submitCustomGeometry(poseStack, RenderTypes.text(textureId), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			float halfZ = thickness * 0.5f;
			for (int i = 0; i < slices; i++) {
				float t = slices <= 1 ? 0.5f : (float) i / (slices - 1);
				float z = -halfZ + t * thickness;
				boolean isFace = (i == 0 || i == slices - 1);
				int col = isFace
					? UiRenderHelper.withAlpha(0xFFFFFFFF, alpha)
					: UiRenderHelper.withAlpha(UiRenderHelper.darken(edgeTintRgb, 0.55f + 0.35f * (1.0f - Math.abs(t - 0.5f) * 2.0f)), alpha * 0.90f);
				emitTexturedQuadDoubleSided(m, vc, -halfSize, -halfSize, halfSize, halfSize, z, col);
			}
		});
		poseStack.popPose();
	}

	// ==================== Luminous 3D Stage Effects ====================

	private static void renderVerticalBeam(PoseStack poseStack, OrderedSubmitNodeCollector out, float alpha, float r, float g, float b, float hTop) {
		out.submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			float w = 0.14f, aBase = alpha * 0.52f;
			for (int p = 0; p < 2; p++) {
				float x0 = p == 0 ? -w : 0.0f, x1 = p == 0 ? w : 0.0f;
				float z0 = p == 0 ? 0.0f : -w, z1 = p == 0 ? 0.0f : w;
				vc.addVertex(m, x0, -0.3f, z0).setColor(r, g, b, aBase);
				vc.addVertex(m, x1, -0.3f, z1).setColor(r, g, b, aBase);
				vc.addVertex(m, x1, hTop, z1).setColor(r, Math.min(1f, g + 0.3f), b, 0.0f);
				vc.addVertex(m, x0, hTop, z0).setColor(r, Math.min(1f, g + 0.3f), b, 0.0f);

				vc.addVertex(m, x0, hTop, z0).setColor(r, Math.min(1f, g + 0.3f), b, 0.0f);
				vc.addVertex(m, x1, hTop, z1).setColor(r, Math.min(1f, g + 0.3f), b, 0.0f);
				vc.addVertex(m, x1, -0.3f, z1).setColor(r, g, b, aBase);
				vc.addVertex(m, x0, -0.3f, z0).setColor(r, g, b, aBase);
			}
		});
	}

	private static void renderSweepingClubLasers(PoseStack poseStack, OrderedSubmitNodeCollector out, float halfW, float alpha, long nowMs, float beat) {
		double t = nowMs * 0.0032;
		float a = alpha * (0.35f + beat * 0.45f);
		if (a < 0.04f) return;
		out.submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			float sweep1 = (float) Math.sin(t) * 2.2f;
			float sweep2 = (float) Math.cos(t * 1.2) * 2.2f;
			emitGlowRibbonDoubleSided(m, vc, -halfW - 0.3f, -1.2f, sweep1, 2.4f, 0.055f, 0.18f, 0.92f, 1.0f, a);
			emitGlowRibbonDoubleSided(m, vc, halfW + 0.3f, -1.2f, sweep2, 2.4f, 0.055f, 1.0f, 0.18f, 0.90f, a);
		});
	}

	private static void renderLighthouseBeam(PoseStack poseStack, OrderedSubmitNodeCollector out, float alpha, long nowMs) {
		poseStack.pushPose();
		poseStack.rotateDegrees(Axis.YP, (float) ((nowMs * 0.09) % 360.0));
		out.submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			float a = alpha * 0.48f;
			// Dual sweeping warm lighthouse searchlight cones
			for (int dir = -1; dir <= 1; dir += 2) {
				vc.addVertex(m, 0, -0.06f, 0).setColor(1.0f, 0.92f, 0.52f, a);
				vc.addVertex(m, 0, 0.06f, 0).setColor(1.0f, 0.92f, 0.52f, a);
				vc.addVertex(m, dir * 3.8f, 0.55f, 0).setColor(0.55f, 0.88f, 1.0f, 0.0f);
				vc.addVertex(m, dir * 3.8f, -0.55f, 0).setColor(0.55f, 0.88f, 1.0f, 0.0f);

				vc.addVertex(m, dir * 3.8f, -0.55f, 0).setColor(0.55f, 0.88f, 1.0f, 0.0f);
				vc.addVertex(m, dir * 3.8f, 0.55f, 0).setColor(0.55f, 0.88f, 1.0f, 0.0f);
				vc.addVertex(m, 0, 0.06f, 0).setColor(1.0f, 0.92f, 0.52f, a);
				vc.addVertex(m, 0, -0.06f, 0).setColor(1.0f, 0.92f, 0.52f, a);
			}
		});
		poseStack.popPose();
	}

	private static void renderLuminousRing(PoseStack poseStack, OrderedSubmitNodeCollector out, float radius, float thickness, int rgb, float alpha) {
		float r = ((rgb >> 16) & 0xFF) / 255.0f;
		float g = ((rgb >> 8) & 0xFF) / 255.0f;
		float b = (rgb & 0xFF) / 255.0f;
		float rIn = Math.max(0.05f, radius - thickness * 0.5f);
		float rOut = radius + thickness * 0.5f;
		int segs = 28;
		out.submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			for (int i = 0; i < segs; i++) {
				double a0 = (i * 2.0 * Math.PI) / segs, a1 = ((i + 1) * 2.0 * Math.PI) / segs;
				float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
				float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
				vc.addVertex(m, c0 * rIn, s0 * rIn, 0).setColor(r, g, b, alpha);
				vc.addVertex(m, c0 * rOut, s0 * rOut, 0).setColor(r, g, b, alpha * 0.15f);
				vc.addVertex(m, c1 * rOut, s1 * rOut, 0).setColor(r, g, b, alpha * 0.15f);
				vc.addVertex(m, c1 * rIn, s1 * rIn, 0).setColor(r, g, b, alpha);

				vc.addVertex(m, c1 * rIn, s1 * rIn, 0).setColor(r, g, b, alpha);
				vc.addVertex(m, c1 * rOut, s1 * rOut, 0).setColor(r, g, b, alpha * 0.15f);
				vc.addVertex(m, c0 * rOut, s0 * rOut, 0).setColor(r, g, b, alpha * 0.15f);
				vc.addVertex(m, c0 * rIn, s0 * rIn, 0).setColor(r, g, b, alpha);
			}
		});
	}

	private static void renderGrungeLightningArcs(
		PoseStack poseStack, OrderedSubmitNodeCollector out,
		float halfW, float halfH, float alpha, long nowMs, float beat, float seed
	) {
		long step = nowMs / 65L;
		float a = alpha * (0.45f + beat * 0.45f);
		if (a < 0.05f) return;
		out.submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			for (int side = -1; side <= 1; side += 2) {
				float xBase = side * (halfW + 0.16f), yPrev = -halfH * 0.9f, xPrev = xBase;
				float colR = side < 0 ? 0.18f : 1.0f, colG = side < 0 ? 0.92f : 0.91f, colB = side < 0 ? 1.0f : 0.12f;
				for (int s = 1; s <= 5; s++) {
					float t = (float) s / 5.0f;
					float yNext = -halfH * 0.9f + t * (halfH * 1.8f);
					float hash = (float) Math.sin(step * 17.3 + s * 41.7 + side * 9.1 + seed * 13.0);
					float xNext = xBase + hash * (0.18f + beat * 0.16f);
					emitGlowRibbonDoubleSided(m, vc, xPrev, yPrev, xNext, yNext, 0.042f, colR, colG, colB, a);
					xPrev = xNext;
					yPrev = yNext;
				}
			}
		});
	}

	private static void render3dSpectrumPillars(
		PoseStack poseStack, OrderedSubmitNodeCollector out,
		float halfW, float halfH, float[] bands, float alpha, float beat
	) {
		float a = alpha * (0.55f + beat * 0.35f);
		if (a < 0.05f) return;
		out.submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			for (int side = -1; side <= 1; side += 2) {
				for (int i = 0; i < 4; i++) {
					float lvl = Math.max(0.18f, bands[Math.min(bands.length - 1, i * 3)]);
					float bx = side * (halfW + 0.26f + i * 0.11f);
					float bh = (0.20f + lvl * (halfH * 1.45f + 0.35f));
					float r = side < 0 ? 0.18f : 1.0f, g = side < 0 ? 0.92f : 0.91f, b = side < 0 ? 1.0f : 0.12f;
					emitGlowRibbonDoubleSided(m, vc, bx, -bh * 0.5f, bx, bh * 0.5f, 0.032f, r, g, b, a);
				}
			}
		});
	}

	private static void renderLuminousBoltProp(PoseStack poseStack, OrderedSubmitNodeCollector out, float alpha, long nowMs, float beat) {
		poseStack.pushPose();
		poseStack.rotateDegrees(Axis.YP, (float) Math.sin(nowMs * 0.005) * 28.0f);
		float s = 0.85f + beat * 0.25f;
		poseStack.scale(s, s, s);
		out.submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			float a = alpha * 0.92f;
			emitGlowRibbonDoubleSided(m, vc, 0.08f, 0.36f, -0.10f, 0.04f, 0.065f, 1.0f, 0.92f, 0.14f, a);
			emitGlowRibbonDoubleSided(m, vc, -0.10f, 0.04f, 0.09f, 0.02f, 0.060f, 0.20f, 0.92f, 1.0f, a);
			emitGlowRibbonDoubleSided(m, vc, 0.09f, 0.02f, -0.07f, -0.36f, 0.065f, 1.0f, 0.92f, 0.14f, a);
		});
		poseStack.popPose();
	}

	private static void renderSoftGlowQuad(PoseStack poseStack, OrderedSubmitNodeCollector out, float halfSize, int rgb, float alpha) {
		int col = UiRenderHelper.withAlpha(rgb, alpha);
		out.submitCustomGeometry(poseStack, RenderTypes.text(WorldPropTextures.SOFT_GLOW), (pose, vc) ->
			emitTexturedQuadDoubleSided(pose.pose(), vc, -halfSize, -halfSize, halfSize, halfSize, 0.0f, col));
	}

	private static void emitTexturedQuadDoubleSided(Matrix4fc m, VertexConsumer vc, float x0, float y0, float x1, float y1, float z, int argb) {
		int light = LightCoordsUtil.FULL_BRIGHT;
		vc.addVertex(m, x0, y1, z).setColor(argb).setUv(0f, 0f).setLight(light);
		vc.addVertex(m, x0, y0, z).setColor(argb).setUv(0f, 1f).setLight(light);
		vc.addVertex(m, x1, y0, z).setColor(argb).setUv(1f, 1f).setLight(light);
		vc.addVertex(m, x1, y1, z).setColor(argb).setUv(1f, 0f).setLight(light);

		vc.addVertex(m, x1, y1, z).setColor(argb).setUv(0f, 0f).setLight(light);
		vc.addVertex(m, x1, y0, z).setColor(argb).setUv(0f, 1f).setLight(light);
		vc.addVertex(m, x0, y0, z).setColor(argb).setUv(1f, 1f).setLight(light);
		vc.addVertex(m, x0, y1, z).setColor(argb).setUv(1f, 0f).setLight(light);
	}

	private static void emitGlowRibbonDoubleSided(
		Matrix4fc m, VertexConsumer vc, float x0, float y0, float x1, float y1, float halfThick,
		float r, float g, float b, float a
	) {
		float dx = x1 - x0, dy = y1 - y0, len = (float) Math.hypot(dx, dy);
		if (len < 1e-4f) return;
		float nx = -dy / len * halfThick, ny = dx / len * halfThick;
		vc.addVertex(m, x0 - nx, y0 - ny, 0).setColor(r, g, b, a);
		vc.addVertex(m, x0 + nx, y0 + ny, 0).setColor(r, g, b, a);
		vc.addVertex(m, x1 + nx, y1 + ny, 0).setColor(r, g, b, a);
		vc.addVertex(m, x1 - nx, y1 - ny, 0).setColor(r, g, b, a);

		vc.addVertex(m, x1 - nx, y1 - ny, 0).setColor(r, g, b, a);
		vc.addVertex(m, x1 + nx, y1 + ny, 0).setColor(r, g, b, a);
		vc.addVertex(m, x0 + nx, y0 + ny, 0).setColor(r, g, b, a);
		vc.addVertex(m, x0 - nx, y0 - ny, 0).setColor(r, g, b, a);
	}

	private static void drawBox(Matrix4fc m, VertexConsumer vc, float x0, float y0, float z0, float x1, float y1, float z1, int baseRgb, float alpha) {
		int cTop = UiRenderHelper.withAlpha(UiRenderHelper.lerpColor(baseRgb, 0xFFFFFFFF, 0.22f), alpha);
		int cFront = UiRenderHelper.withAlpha(baseRgb, alpha);
		int cSide = UiRenderHelper.withAlpha(UiRenderHelper.darken(baseRgb, 0.78f), alpha);
		int cBot = UiRenderHelper.withAlpha(UiRenderHelper.darken(baseRgb, 0.56f), alpha);
		emitQuad(m, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, cFront);
		emitQuad(m, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, cFront);
		emitQuad(m, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, cSide);
		emitQuad(m, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, cSide);
		emitQuad(m, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, cTop);
		emitQuad(m, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, cBot);
	}

	private static void drawTriAsQuad(
		Matrix4fc m, VertexConsumer vc,
		float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2,
		int rgb, float alpha
	) {
		emitQuad(m, vc, x0, y0, z0, x1, y1, z1, x2, y2, z2, x2, y2, z2, UiRenderHelper.withAlpha(rgb, alpha));
	}

	private static void emitQuad(
		Matrix4fc m, VertexConsumer vc,
		float x0, float y0, float z0, float x1, float y1, float z1,
		float x2, float y2, float z2, float x3, float y3, float z3, int argb
	) {
		int light = LightCoordsUtil.FULL_BRIGHT;
		vc.addVertex(m, x0, y0, z0).setColor(argb).setUv(0.5f, 0.5f).setLight(light);
		vc.addVertex(m, x1, y1, z1).setColor(argb).setUv(0.5f, 0.5f).setLight(light);
		vc.addVertex(m, x2, y2, z2).setColor(argb).setUv(0.5f, 0.5f).setLight(light);
		vc.addVertex(m, x3, y3, z3).setColor(argb).setUv(0.5f, 0.5f).setLight(light);

		vc.addVertex(m, x3, y3, z3).setColor(argb).setUv(0.5f, 0.5f).setLight(light);
		vc.addVertex(m, x2, y2, z2).setColor(argb).setUv(0.5f, 0.5f).setLight(light);
		vc.addVertex(m, x1, y1, z1).setColor(argb).setUv(0.5f, 0.5f).setLight(light);
		vc.addVertex(m, x0, y0, z0).setColor(argb).setUv(0.5f, 0.5f).setLight(light);
	}
}
