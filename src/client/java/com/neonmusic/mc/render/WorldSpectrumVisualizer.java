package com.neonmusic.mc.render;

import com.mojang.blaze3d.vertex.PoseStack;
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
 * Global Update v1.1.0 Feature:
 * Renders a sleek 32-bar luminous 3D holographic Goertzel DFT spectrum ring orbiting gently
 * around the player's feet in real time, colored dynamically to match the current album cover!
 */
public final class WorldSpectrumVisualizer {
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
		Vec3 camPos = context.levelState().cameraRenderState.pos;
		Vec3 playerPos = mc.player.position();
		Vec3 rel = new Vec3(playerPos.x - camPos.x, playerPos.y + 0.08 - camPos.y, playerPos.z - camPos.z);

		var track = controller.getCurrentTrack();
		String coverUrl = track != null ? track.coverUrl(200) : null;
		int c1 = coverUrl != null ? covers.getAccentColor(coverUrl) : UiRenderHelper.YM_YELLOW;
		int c2 = coverUrl != null ? covers.getSecondaryColor(coverUrl) : 0xFF2EE8FF;

		PoseStack poseStack = context.poseStack();
		OrderedSubmitNodeCollector out = context.submitNodeCollector().order(18);
		double rotOffset = (System.currentTimeMillis() * 0.00055) % (Math.PI * 2.0);
		float baseRadius = 1.75f + beat * 0.14f;

		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y, rel.z);
		out.submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			int bars = 32;
			float halfBarW = 0.045f;

			// Base luminous ground ring
			float r1 = ((c1 >> 16) & 0xFF) / 255.0f;
			float g1 = ((c1 >> 8) & 0xFF) / 255.0f;
			float b1 = (c1 & 0xFF) / 255.0f;
			for (int i = 0; i < bars; i++) {
				double a0 = rotOffset + (i * 2.0 * Math.PI) / bars;
				double a1 = rotOffset + ((i + 1) * 2.0 * Math.PI) / bars;
				float x0 = (float) Math.cos(a0) * baseRadius, z0 = (float) Math.sin(a0) * baseRadius;
				float x1 = (float) Math.cos(a1) * baseRadius, z1 = (float) Math.sin(a1) * baseRadius;
				float x0o = (float) Math.cos(a0) * (baseRadius + 0.06f), z0o = (float) Math.sin(a0) * (baseRadius + 0.06f);
				float x1o = (float) Math.cos(a1) * (baseRadius + 0.06f), z1o = (float) Math.sin(a1) * (baseRadius + 0.06f);

				vc.addVertex(m, x0, 0.0f, z0).setColor(r1, g1, b1, 0.35f);
				vc.addVertex(m, x0o, 0.0f, z0o).setColor(r1, g1, b1, 0.08f);
				vc.addVertex(m, x1o, 0.0f, z1o).setColor(r1, g1, b1, 0.08f);
				vc.addVertex(m, x1, 0.0f, z1).setColor(r1, g1, b1, 0.35f);

				// Vertical mirrored Goertzel spectrum pillar!
				int bandIdx = (i < 16) ? i : (31 - i);
				float level = bands[Math.min(bands.length - 1, bandIdx)];
				float h = 0.08f + level * 1.15f;
				int col = UiRenderHelper.lerpColor(c1, c2, (float) bandIdx / 15.0f);
				float r = ((col >> 16) & 0xFF) / 255.0f;
				float g = ((col >> 8) & 0xFF) / 255.0f;
				float b = (col & 0xFF) / 255.0f;

				float tx = (float) -Math.sin(a0) * halfBarW;
				float tz = (float) Math.cos(a0) * halfBarW;
				float ax = x0 - tx, az = z0 - tz;
				float bx = x0 + tx, bz = z0 + tz;
				float alphaBase = 0.42f + level * 0.48f;

				// Front face
				vc.addVertex(m, ax, 0.02f, az).setColor(r, g, b, alphaBase);
				vc.addVertex(m, bx, 0.02f, bz).setColor(r, g, b, alphaBase);
				vc.addVertex(m, bx, 0.02f + h, bz).setColor(r, g, b, alphaBase * 0.25f);
				vc.addVertex(m, ax, 0.02f + h, az).setColor(r, g, b, alphaBase * 0.25f);
				// Back face
				vc.addVertex(m, ax, 0.02f + h, az).setColor(r, g, b, alphaBase * 0.25f);
				vc.addVertex(m, bx, 0.02f + h, bz).setColor(r, g, b, alphaBase * 0.25f);
				vc.addVertex(m, bx, 0.02f, bz).setColor(r, g, b, alphaBase);
				vc.addVertex(m, ax, 0.02f, az).setColor(r, g, b, alphaBase);
			}
		});
		poseStack.popPose();
	}
}
