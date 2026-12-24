package com.neonmusic.mc.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.neonmusic.audio.MusicPlayerController;
import com.neonmusic.config.NeonMusicConfig;
import com.neonmusic.mc.CoverTextureManager;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;

/**
 * 3D World Holographic Goertzel DFT Visualizer 2.0 (v1.3.7):
 * Supports 3 selectable 3D visual styles colored dynamically from the active album cover:
 * - RING: 32-bar rotating spectrum ring at feet + expanding bass shockwave ground ripples
 * - HALO: Floating double-ribbon luminous wave orbiting gently around chest height
 * - AURORA: Towering translucent northern-lights audio curtains drifting softly around you
 */
public final class WorldSpectrumVisualizer {
	private static final int MAX_RIPPLES = 4;
	private static final long[] rippleStartMs = new long[MAX_RIPPLES];
	private static int rippleCursor = 0;
	private static long lastRippleTriggerMs = 0L;

	private WorldSpectrumVisualizer() {}

	public static void collectSpectrumRing(
		LevelSubmitContext context,
		MusicPlayerController controller,
		CoverTextureManager covers
	) {
		NeonMusicConfig cfg = controller.config();
		if (!cfg.world3dSpectrumRing) return;
		if (!controller.audio().isPlaying()) return;

		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.player == null) return;

		float[] bands = controller.audio().getVisualizerBandsSnapshot();
		float beat = controller.audio().getBeatEnergy();
		long nowMs = System.currentTimeMillis();

		// Trigger expanding ground bass shockwave ripple on strong kick hits!
		if (beat > 0.62f && nowMs - lastRippleTriggerMs > 280L) {
			lastRippleTriggerMs = nowMs;
			rippleStartMs[rippleCursor] = nowMs;
			rippleCursor = (rippleCursor + 1) % MAX_RIPPLES;
		}

		Vec3 camPos = context.levelState().cameraRenderState.pos;
		Vec3 playerPos = mc.player.position();
		Vec3 rel = new Vec3(playerPos.x - camPos.x, playerPos.y + 0.08 - camPos.y, playerPos.z - camPos.z);

		var track = controller.getCurrentTrack();
		String coverUrl = track != null ? track.coverUrl(200) : null;
		int c1 = coverUrl != null ? covers.getAccentColor(coverUrl) : UiRenderHelper.YM_YELLOW;
		int c2 = coverUrl != null ? covers.getSecondaryColor(coverUrl) : 0xFF2EE8FF;

		float scale = Math.max(0.60f, Math.min(1.80f, cfg.world3dSpectrumScale));
		NeonMusicConfig.WorldSpectrumStyle style = cfg.world3dSpectrumStyle != null
			? cfg.world3dSpectrumStyle : NeonMusicConfig.WorldSpectrumStyle.RING;

		PoseStack poseStack = context.poseStack();
		OrderedSubmitNodeCollector out = context.submitNodeCollector().order(18);
		double rotOffset = (nowMs * 0.00055) % (Math.PI * 2.0);

		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y, rel.z);
		out.submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			switch (style) {
				case RING -> renderRingAndRipples(m, vc, bands, beat, scale, c1, c2, rotOffset, nowMs);
				case HALO -> renderNeonHalo(m, vc, bands, beat, scale, c1, c2, rotOffset, nowMs);
				case AURORA -> renderAuroraCurtains(m, vc, bands, beat, scale, c1, c2, rotOffset, nowMs);
			}
		});
		poseStack.popPose();
	}

	private static void renderRingAndRipples(
		Matrix4fc m, VertexConsumer vc, float[] bands, float beat, float scale,
		int c1, int c2, double rotOffset, long nowMs
	) {
		int bars = 32;
		float baseRadius = (1.75f + beat * 0.14f) * scale;
		float halfBarW = 0.045f * scale;
		float r1 = ((c1 >> 16) & 0xFF) / 255.0f;
		float g1 = ((c1 >> 8) & 0xFF) / 255.0f;
		float b1 = (c1 & 0xFF) / 255.0f;

		for (int i = 0; i < bars; i++) {
			double a0 = rotOffset + (i * 2.0 * Math.PI) / bars;
			double a1 = rotOffset + ((i + 1) * 2.0 * Math.PI) / bars;
			float x0 = (float) Math.cos(a0) * baseRadius, z0 = (float) Math.sin(a0) * baseRadius;
			float x1 = (float) Math.cos(a1) * baseRadius, z1 = (float) Math.sin(a1) * baseRadius;
			float x0o = (float) Math.cos(a0) * (baseRadius + 0.07f * scale), z0o = (float) Math.sin(a0) * (baseRadius + 0.07f * scale);
			float x1o = (float) Math.cos(a1) * (baseRadius + 0.07f * scale), z1o = (float) Math.sin(a1) * (baseRadius + 0.07f * scale);

			vc.addVertex(m, x0, 0.0f, z0).setColor(r1, g1, b1, 0.36f);
			vc.addVertex(m, x0o, 0.0f, z0o).setColor(r1, g1, b1, 0.08f);
			vc.addVertex(m, x1o, 0.0f, z1o).setColor(r1, g1, b1, 0.08f);
			vc.addVertex(m, x1, 0.0f, z1).setColor(r1, g1, b1, 0.36f);

			int bandIdx = (i < 16) ? i : (31 - i);
			float level = bands[Math.min(bands.length - 1, bandIdx)];
			float h = (0.08f + level * 1.15f) * scale;
			int col = UiRenderHelper.lerpColor(c1, c2, (float) bandIdx / 15.0f);
			float r = ((col >> 16) & 0xFF) / 255.0f;
			float g = ((col >> 8) & 0xFF) / 255.0f;
			float b = (col & 0xFF) / 255.0f;

			float tx = (float) -Math.sin(a0) * halfBarW;
			float tz = (float) Math.cos(a0) * halfBarW;
			float ax = x0 - tx, az = z0 - tz;
			float bx = x0 + tx, bz = z0 + tz;
			float alphaBase = 0.42f + level * 0.48f;

			addDoubleSidedQuad(m, vc, ax, 0.02f, az, bx, 0.02f, bz, bx, 0.02f + h, bz, ax, 0.02f + h, az,
				r, g, b, alphaBase, alphaBase * 0.24f);
		}

		// Expanding bass shockwave ripple rings!
		for (long start : rippleStartMs) {
			if (start <= 0L) continue;
			long age = nowMs - start;
			if (age < 0L || age > 950L) continue;
			float t = age / 950.0f;
			float ease = 1.0f - (1.0f - t) * (1.0f - t);
			float rad = (1.65f + ease * 2.75f) * scale;
			float width = (0.09f + (1.0f - t) * 0.06f) * scale;
			float a = (1.0f - t) * (1.0f - t) * 0.42f;
			int rc = UiRenderHelper.lerpColor(c1, c2, t);
			float rr = ((rc >> 16) & 0xFF) / 255.0f;
			float rg = ((rc >> 8) & 0xFF) / 255.0f;
			float rb = (rc & 0xFF) / 255.0f;
			for (int i = 0; i < bars; i++) {
				double a0 = (i * 2.0 * Math.PI) / bars;
				double a1 = ((i + 1) * 2.0 * Math.PI) / bars;
				float x0i = (float) Math.cos(a0) * rad, z0i = (float) Math.sin(a0) * rad;
				float x1i = (float) Math.cos(a1) * rad, z1i = (float) Math.sin(a1) * rad;
				float x0o = (float) Math.cos(a0) * (rad + width), z0o = (float) Math.sin(a0) * (rad + width);
				float x1o = (float) Math.cos(a1) * (rad + width), z1o = (float) Math.sin(a1) * (rad + width);
				vc.addVertex(m, x0i, 0.01f, z0i).setColor(rr, rg, rb, a);
				vc.addVertex(m, x0o, 0.01f, z0o).setColor(rr, rg, rb, 0.02f);
				vc.addVertex(m, x1o, 0.01f, z1o).setColor(rr, rg, rb, 0.02f);
				vc.addVertex(m, x1i, 0.01f, z1i).setColor(rr, rg, rb, a);
			}
		}
	}

	private static void renderNeonHalo(
		Matrix4fc m, VertexConsumer vc, float[] bands, float beat, float scale,
		int c1, int c2, double rotOffset, long nowMs
	) {
		int segs = 48;
		float rad = (1.85f + beat * 0.16f) * scale;
		float baseY = 1.25f + (float) Math.sin(nowMs * 0.0022) * 0.08f;
		double waveT = nowMs * 0.0034;

		for (int i = 0; i < segs; i++) {
			double a0 = rotOffset + (i * 2.0 * Math.PI) / segs;
			double a1 = rotOffset + ((i + 1) * 2.0 * Math.PI) / segs;

			int b0 = (i % 16);
			int b1 = ((i + 1) % 16);
			float l0 = bands[Math.min(bands.length - 1, b0)];
			float l1 = bands[Math.min(bands.length - 1, b1)];

			float y0 = baseY + (float) Math.sin(a0 * 3.0 + waveT) * 0.14f * scale;
			float y1 = baseY + (float) Math.sin(a1 * 3.0 + waveT) * 0.14f * scale;
			float amp0 = (0.06f + l0 * 0.42f) * scale;
			float amp1 = (0.06f + l1 * 0.42f) * scale;

			float x0 = (float) Math.cos(a0) * rad, z0 = (float) Math.sin(a0) * rad;
			float x1 = (float) Math.cos(a1) * rad, z1 = (float) Math.sin(a1) * rad;

			int col = UiRenderHelper.lerpColor(c1, c2, (float) (0.5 + 0.5 * Math.sin(a0 * 2.0)));
			float r = ((col >> 16) & 0xFF) / 255.0f;
			float g = ((col >> 8) & 0xFF) / 255.0f;
			float b = (col & 0xFF) / 255.0f;
			float alpha = 0.34f + Math.max(l0, l1) * 0.48f;

			addDoubleSidedQuad(m, vc, x0, y0 - amp0, z0, x1, y1 - amp1, z1, x1, y1 + amp1, z1, x0, y0 + amp0, z0,
				r, g, b, alpha * 0.40f, alpha * 0.40f);
			// Crisp bright center core ribbon
			float core = 0.025f * scale;
			addDoubleSidedQuad(m, vc, x0, y0 - core, z0, x1, y1 - core, z1, x1, y1 + core, z1, x0, y0 + core, z0,
				1.0f, 1.0f, 1.0f, alpha * 0.85f, alpha * 0.85f);
		}
	}

	private static void renderAuroraCurtains(
		Matrix4fc m, VertexConsumer vc, float[] bands, float beat, float scale,
		int c1, int c2, double rotOffset, long nowMs
	) {
		int segs = 36;
		float rad = 3.1f * scale;
		double drift = nowMs * 0.0014;

		for (int i = 0; i < segs; i++) {
			double a0 = rotOffset * 0.4 + (i * 2.0 * Math.PI) / segs;
			double a1 = rotOffset * 0.4 + ((i + 1) * 2.0 * Math.PI) / segs;

			int b0 = i % 16;
			int b1 = (i + 1) % 16;
			float l0 = bands[Math.min(bands.length - 1, b0)];
			float l1 = bands[Math.min(bands.length - 1, b1)];

			float rOff0 = rad + (float) Math.sin(a0 * 4.0 + drift) * 0.28f * scale;
			float rOff1 = rad + (float) Math.sin(a1 * 4.0 + drift) * 0.28f * scale;
			float x0 = (float) Math.cos(a0) * rOff0, z0 = (float) Math.sin(a0) * rOff0;
			float x1 = (float) Math.cos(a1) * rOff1, z1 = (float) Math.sin(a1) * rOff1;

			float baseY = 0.35f;
			float top0 = baseY + (1.25f + l0 * 2.15f + beat * 0.35f) * scale;
			float top1 = baseY + (1.25f + l1 * 2.15f + beat * 0.35f) * scale;

			int col = UiRenderHelper.lerpColor(c1, c2, (float) (0.5 + 0.5 * Math.sin(a0 * 2.0 + drift * 0.7)));
			float r = ((col >> 16) & 0xFF) / 255.0f;
			float g = ((col >> 8) & 0xFF) / 255.0f;
			float b = (col & 0xFF) / 255.0f;
			float alphaBot = 0.22f + Math.max(l0, l1) * 0.28f;

			addDoubleSidedQuad(m, vc, x0, baseY, z0, x1, baseY, z1, x1, top1, z1, x0, top0, z0,
				r, g, b, alphaBot, 0.02f);
		}
	}

	private static void addDoubleSidedQuad(
		Matrix4fc m, VertexConsumer vc,
		float ax, float ay, float az,
		float bx, float by, float bz,
		float cx, float cy, float cz,
		float dx, float dy, float dz,
		float r, float g, float b,
		float alphaBot, float alphaTop
	) {
		vc.addVertex(m, ax, ay, az).setColor(r, g, b, alphaBot);
		vc.addVertex(m, bx, by, bz).setColor(r, g, b, alphaBot);
		vc.addVertex(m, cx, cy, cz).setColor(r, g, b, alphaTop);
		vc.addVertex(m, dx, dy, dz).setColor(r, g, b, alphaTop);

		vc.addVertex(m, dx, dy, dz).setColor(r, g, b, alphaTop);
		vc.addVertex(m, cx, cy, cz).setColor(r, g, b, alphaTop);
		vc.addVertex(m, bx, by, bz).setColor(r, g, b, alphaBot);
		vc.addVertex(m, ax, ay, az).setColor(r, g, b, alphaBot);
	}
}
