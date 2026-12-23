package com.neonmusic.mc.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.neonmusic.audio.MusicPlayerController;
import com.neonmusic.config.NeonMusicConfig;
import com.neonmusic.mc.CoverTextureManager;
import com.neonmusic.net.MusicPresenceManager;
import com.neonmusic.net.PresencePayload;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;

/**
 * Global Update v1.3.0 — True 3D Floating Yandex Music Player Above Players' Heads!
 * Renders a crisp frosted-glass floating music player right above any nearby player who has NeonMusic
 * (and above yourself in Third-Person F5 when enabled):
 * - Real 256x256 album cover art & blurred atmospheric glass backdrop (via ExternalTextureProvider)
 * - Track title, artist, live 60 FPS interpolated progress bar & duration (e.g. 1:14 / 3:02)
 * - Play/Pause vector indicator, animated 5-band equalizer, active 3D-theme/Wave badge
 * - Live synced current lyric line in glowing Yandex Yellow!
 */
public class OverheadPlayerRenderer {
	private static final float BASE_PX_SCALE = 0.0084f;
	private static final int CARD_W = 224;
	private static final int CARD_H_FULL = 74;
	private static final int CARD_H_COMPACT = 58;

	private final MusicPlayerController controller;
	private final CoverTextureManager covers;
	private final MusicPresenceManager presence;
	private volatile Vec3 demoAnchorPos = null;
	private volatile long demoUntilMs = 0L;

	public OverheadPlayerRenderer(
		MusicPlayerController controller,
		CoverTextureManager covers,
		MusicPresenceManager presence
	) {
		this.controller = controller;
		this.covers = covers;
		this.presence = presence;
	}

	public void triggerDemoPreview(Minecraft mc) {
		if (mc == null || mc.player == null) return;
		Vec3 eye = mc.player.getEyePosition();
		Vec3 look = mc.player.getLookAngle();
		Vec3 horiz = new Vec3(look.x, 0.0, look.z);
		horiz = horiz.lengthSqr() < 1e-4 ? new Vec3(0.0, 0.0, 1.0) : horiz.normalize();
		Vec3 candidate = eye.add(horiz.scale(2.6)).add(0.0, 0.45, 0.0);
		if (mc.level != null && mc.level.getBlockState(net.minecraft.core.BlockPos.containing(candidate)).isSolidRender()) {
			candidate = eye.add(0.0, 1.25, 0.0);
		}
		this.demoAnchorPos = candidate;
		this.demoUntilMs = System.currentTimeMillis() + 20_000L;
	}

	public void collectOverheadPlayers(LevelSubmitContext context) {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.level == null || mc.font == null) return;
		NeonMusicConfig cfg = controller.config();
		if (!cfg.overheadEnabled && !cfg.overheadShowSelf) return;

		var cam = context.levelState().cameraRenderState;
		Vec3 camPos = cam.pos;
		float partialTick = cam.cameraEntityPartialTicks;
		long nowMs = System.currentTimeMillis();
		double maxDist = Math.max(8.0, Math.min(48.0, cfg.overheadMaxDistance));
		double maxDistSq = maxDist * maxDist;

		boolean firstPersonNow = cam.isFirstPerson && mc.options.getCameraType().isFirstPerson();

		// Optional demo card (/nm overhead demo): hovers above player head in F5 or in front in 1st person!
		if (demoAnchorPos != null && nowMs < demoUntilMs && mc.player != null) {
			PresencePayload demoPayload = presence.buildLocalPayload(mc.player.getUUID().toString(), mc.player.getName().getString());
			if (!demoPayload.hasTrack()) {
				demoPayload = new PresencePayload(
					1, mc.player.getUUID().toString(), mc.player.getName().getString(),
					"115640238", "26657825", "Клановая жизнь", "forestdump",
					"avatars.yandex.net/get-music-content/16469857/4a400e90.a.26657825-3/%%",
					168_220L, (nowMs % 168_000L), true, nowMs,
					"Я таскаю с рейдов лут...", "3D-тема: Rust", 0.65f
				);
			}
			boolean showLyr = cfg.overheadShowLyrics && demoPayload.lyricLine() != null && !demoPayload.lyricLine().isBlank();
			int cH = showLyr ? CARD_H_FULL : CARD_H_COMPACT;
			float sc = BASE_PX_SCALE * cfg.overheadScale;
			Vec3 anchor;
			if (!firstPersonNow) {
				Vec3 pPos = mc.player.getPosition(partialTick);
				anchor = new Vec3(pPos.x, pPos.y + mc.player.getBbHeight() + cfg.overheadHeightOffset + (cH * sc) * 0.5, pPos.z);
			} else {
				anchor = demoAnchorPos;
			}
			Vec3 rel = anchor.subtract(camPos);
			renderFloatingPlayerCard(
				context.poseStack(), context.submitNodeCollector(), mc.font,
				rel, camPos, anchor,
				demoPayload, controller.audio().isPlaying() ? controller.audio().getVisualizerBandsSnapshot() : null,
				cH, showLyr, sc, 1.0f, nowMs
			);
		}

		for (AbstractClientPlayer player : mc.level.players()) {
			if (player == null || !player.isAlive() || player.isInvisible()) continue;

			boolean isSelf = (player == mc.player);
			if (isSelf) {
				if (!cfg.overheadShowSelf || firstPersonNow) continue;
			} else {
				if (!cfg.overheadEnabled) continue;
			}

			PresencePayload payload;
			float[] eqBands = null;
			if (isSelf) {
				payload = presence.buildLocalPayload(player.getUUID().toString(), player.getName().getString());
				if (payload.playing()) {
					eqBands = controller.audio().getVisualizerBandsSnapshot();
				}
			} else {
				var remote = presence.getPlayerMusic(player.getUUID(), player.getName().getString());
				if (remote == null) continue;
				payload = remote.payload();
			}
			if (payload == null || !payload.hasTrack()) continue;

			Vec3 entityPos = player.getPosition(partialTick);
			boolean showLyricRow = cfg.overheadShowLyrics && payload.lyricLine() != null && !payload.lyricLine().isBlank();
			int cardH = showLyricRow ? CARD_H_FULL : CARD_H_COMPACT;
			float pxScale = BASE_PX_SCALE * cfg.overheadScale;
			double worldCardH = cardH * pxScale;

			Vec3 anchorPos = new Vec3(
				entityPos.x,
				entityPos.y + player.getBbHeight() + cfg.overheadHeightOffset + worldCardH * 0.5,
				entityPos.z
			);

			Vec3 rel = anchorPos.subtract(camPos);
			double distSq = rel.lengthSqr();
			if (distSq < 0.35 * 0.35 || distSq > maxDistSq) continue;

			double dist = Math.sqrt(distSq);
			float fadeStart = (float) (maxDist * 0.72);
			float distAlpha = dist > fadeStart
				? (float) Math.max(0.0, 1.0 - (dist - fadeStart) / Math.max(1.0, maxDist - fadeStart))
				: 1.0f;
			float sneakAlpha = player.isShiftKeyDown() ? 0.52f : 1.0f;
			float alpha = distAlpha * sneakAlpha;
			if (alpha <= 0.04f) continue;

			renderFloatingPlayerCard(
				context.poseStack(), context.submitNodeCollector(), mc.font,
				rel, camPos, anchorPos,
				payload, eqBands, cardH, showLyricRow, pxScale, alpha, nowMs
			);
		}
	}

	private void renderFloatingPlayerCard(
		PoseStack poseStack,
		SubmitNodeCollector collector,
		Font font,
		Vec3 rel,
		Vec3 camPos,
		Vec3 anchorPos,
		PresencePayload payload,
		float[] realBands,
		int cardH,
		boolean showLyricRow,
		float pxScale,
		float alpha,
		long nowMs
	) {
		String covUrl = payload.coverUrl(200);
		CoverTextureManager.CoverEntry cover = covUrl != null ? covers.getOrLoad(covUrl) : null;
		int accent = cover != null ? cover.primaryColor() : UiRenderHelper.YM_YELLOW;
		int accent2 = cover != null ? cover.secondaryColor() : UiRenderHelper.YM_LIKE_RED;

		long posMs = payload.estimatedPositionMs(nowMs);
		long durMs = Math.max(1L, payload.durationMs());
		float progress = Math.max(0.0f, Math.min(1.0f, (float) posMs / durMs));
		float beat = payload.playing() ? payload.beat() : 0.0f;

		// Smooth billboard orientation facing camera (gentle pitch tilt so it never flips upside-down)
		Vec3 toCam = camPos.subtract(anchorPos);
		double horizDist = Math.max(0.001, Math.hypot(toCam.x, toCam.z));
		float yawDeg = (float) Math.toDegrees(Math.atan2(toCam.x, toCam.z));
		float pitchDeg = (float) Math.max(-24.0, Math.min(24.0, Math.toDegrees(Math.atan2(toCam.y, horizDist)) * 0.45));

		// Subtle breathing float bob
		double bobY = Math.sin(nowMs * 0.0024 + payload.uuid().hashCode() * 0.13) * 0.028;

		poseStack.pushPose();
		poseStack.translate(rel.x, rel.y + bobY, rel.z);
		poseStack.rotateDegrees(Axis.YP, yawDeg);
		poseStack.rotateDegrees(Axis.XP, -pitchDeg);

		// Verified Mojang 2D-pixel-to-3D-world transform:
		// +X = viewer RIGHT, +Y = viewer DOWN, +Z = toward camera!
		poseStack.rotateDegrees(Axis.YP, 180.0f);
		poseStack.scale(-pxScale, -pxScale, -pxScale);
		poseStack.translate(-CARD_W * 0.5f, -cardH * 0.5f, 0.0f);

		// 1. Soft album-colored ambient aura behind the card
		int glowCol = UiRenderHelper.withAlpha(accent, alpha * (0.28f + beat * 0.16f));
		collector.order(10).submitCustomGeometry(poseStack, RenderTypes.text(WorldPropTextures.SOFT_GLOW), (pose, vc) ->
			emitCardQuad(pose.pose(), vc, -26f, -18f, CARD_W + 26f, cardH + 18f, -2.0f, glowCol));

		// 2. Frosted blurred album backdrop (or sleek obsidian glass matte fallback)
		Identifier bgTex = (cover != null && cover.worldBlurId() != null)
			? cover.worldBlurId()
			: WorldPropTextures.SOLID_WHITE;
		int bgTint = (cover != null && cover.worldBlurId() != null)
			? UiRenderHelper.withAlpha(0xFFFFFFFF, alpha * 0.94f)
			: UiRenderHelper.withAlpha(0xFF101016, alpha * 0.90f);
		collector.order(12).submitCustomGeometry(poseStack, RenderTypes.text(bgTex), (pose, vc) ->
			emitCardQuad(pose.pose(), vc, 0f, 0f, CARD_W, cardH, 0.0f, bgTint));

		// 3. Subtle hairline border + progress track/fill + Play/Pause vector glyph + 5-bar live equalizer
		final int barX = 24;
		final int barY = 50;
		final int barW = CARD_W - 72;
		final float barH = 3.0f;
		final float progClamped = progress;
		final boolean playing = payload.playing();
		final float eqBeat = beat;
		final int eqAccent = accent;
		final int eqAccent2 = accent2;
		final int borderCol = UiRenderHelper.withAlpha(accent, alpha * 0.42f);
		final int trackBgCol = UiRenderHelper.withAlpha(0xFFFFFFFF, alpha * 0.22f);
		final int trackFillCol = UiRenderHelper.withAlpha(UiRenderHelper.YM_YELLOW, alpha * 0.96f);
		final int stateCol = UiRenderHelper.withAlpha(0xFFF5F5F7, alpha * 0.95f);

		final boolean hasRoundedBackdrop = (cover != null && cover.worldBlurId() != null);
		collector.order(16).submitCustomGeometry(poseStack, RenderTypes.text(WorldPropTextures.SOLID_WHITE), (pose, vc) -> {
			Matrix4fc m = pose.pose();
			float z = 0.6f;

			// Draw clean hairline frame only on rectangular fallback (rounded blurred backdrop already has its own smooth rounded glass rim!)
			if (!hasRoundedBackdrop) {
				float t = 1.2f;
				emitSolidRect(m, vc, 0f, 0f, CARD_W, t, z, borderCol);
				emitSolidRect(m, vc, 0f, cardH - t, CARD_W, cardH, z, borderCol);
				emitSolidRect(m, vc, 0f, t, t, cardH - t, z, borderCol);
				emitSolidRect(m, vc, CARD_W - t, t, CARD_W, cardH - t, z, borderCol);
			}

			// Play / Pause crisp vector icon on bottom-left (no missing Unicode glyphs!)
			if (playing) {
				emitSolidRect(m, vc, 9f, barY - 2.5f, 11.4f, barY + 4.8f, z, stateCol);
				emitSolidRect(m, vc, 13.4f, barY - 2.5f, 15.8f, barY + 4.8f, z, stateCol);
			} else {
				// Clean right-pointing play triangle (degenerate quad)
				int light = LightCoordsUtil.FULL_BRIGHT;
				vc.addVertex(m, 9.5f, barY - 2.8f, z).setColor(stateCol).setUv(0.5f, 0.5f).setLight(light);
				vc.addVertex(m, 9.5f, barY + 5.2f, z).setColor(stateCol).setUv(0.5f, 0.5f).setLight(light);
				vc.addVertex(m, 16.2f, barY + 1.2f, z).setColor(stateCol).setUv(0.5f, 0.5f).setLight(light);
				vc.addVertex(m, 16.2f, barY + 1.2f, z).setColor(stateCol).setUv(0.5f, 0.5f).setLight(light);
			}

			// Progress bar track + fill
			emitSolidRect(m, vc, barX, barY, barX + barW, barY + barH, z, trackBgCol);
			float fillW = Math.max(2.0f, barW * progClamped);
			if (progClamped > 0.002f) {
				emitSolidRect(m, vc, barX, barY, barX + fillW, barY + barH, z + 0.1f, trackFillCol);
			}

			// 5-bar animated equalizer on the right side!
			int eqX = CARD_W - 34;
			int eqBottomY = 40;
			int eqMaxH = 13;
			for (int i = 0; i < 5; i++) {
				float lvl;
				if (!playing) {
					lvl = 0.14f;
				} else if (realBands != null && realBands.length >= 16) {
					lvl = realBands[Math.min(15, i * 3 + 1)];
				} else {
					double wave = Math.abs(Math.sin(nowMs * 0.0068 + i * 1.15));
					double wave2 = Math.abs(Math.cos(nowMs * 0.0041 + i * 0.72));
					lvl = (float) Math.min(1.0, (0.24 + wave * 0.52 + wave2 * 0.24) * (0.55 + eqBeat * 0.65));
				}
				float bh = Math.max(2.2f, 2.2f + lvl * (eqMaxH - 2.2f));
				float bx = eqX + i * 5.0f;
				int barCol = UiRenderHelper.withAlpha(UiRenderHelper.lerpColor(UiRenderHelper.YM_YELLOW, eqAccent, i / 4.0f), alpha * 0.95f);
				if (i == 4 && eqBeat > 0.5f) {
					barCol = UiRenderHelper.withAlpha(eqAccent2, alpha * 0.96f);
				}
				emitSolidRect(m, vc, bx, eqBottomY - bh, bx + 3.1f, eqBottomY, z, barCol);
			}

			// Album cover fallback dark tile + crisp golden musical note glyph while cover is loading
			if (cover == null || cover.worldCoverId() == null) {
				emitSolidRect(m, vc, 8f, 7f, 44f, 43f, z, UiRenderHelper.withAlpha(0xFF1F1F28, alpha * 0.95f));
				int noteCol = UiRenderHelper.withAlpha(UiRenderHelper.YM_YELLOW, alpha * 0.95f);
				emitSolidRect(m, vc, 22f, 16f, 33f, 19f, z + 0.1f, noteCol);   // beam
				emitSolidRect(m, vc, 22f, 16f, 24.4f, 32f, z + 0.1f, noteCol); // left stem
				emitSolidRect(m, vc, 30.6f, 16f, 33f, 30f, z + 0.1f, noteCol); // right stem
				emitSolidRect(m, vc, 18.5f, 29.5f, 24.4f, 34f, z + 0.1f, noteCol); // left head
				emitSolidRect(m, vc, 27.1f, 27.5f, 33f, 32f, z + 0.1f, noteCol);   // right head
			}
		});

		// 4. Real 256x256 Rounded Album Cover Art on the left!
		if (cover != null && cover.worldCoverId() != null) {
			int covTint = UiRenderHelper.withAlpha(0xFFFFFFFF, alpha);
			collector.order(18).submitCustomGeometry(poseStack, RenderTypes.text(cover.worldCoverId()), (pose, vc) ->
				emitCardQuad(pose.pose(), vc, 8f, 7f, 44f, 43f, 0.85f, covTint));
		}

		// 5. Crisp Typography Layer (Badge, Title, Artist, Duration, Live Synced Lyric Line)
		OrderedSubmitNodeCollector textOut = collector.order(22);
		poseStack.pushPose();
		poseStack.translate(0.0f, 0.0f, 1.35f);

		int tx = 51;
		int maxMetaW = CARD_W - tx - 10;

		// Top micro-line: active badge ("Моя волна" / "3D-тема: Rust") or "Яндекс Музыка"
		String headerLabel = (payload.badge() != null && !payload.badge().isBlank())
			? payload.badge()
			: (playing ? "Яндекс Музыка" : "На паузе");
		int headerCol = UiRenderHelper.withAlpha(playing ? UiRenderHelper.YM_YELLOW : UiRenderHelper.YM_TEXT_MUTED, alpha);
		submitFittedText(poseStack, textOut, font, headerLabel, tx, 8f, maxMetaW, headerCol, 0.82f);

		// Track title (bright white)
		int titleCol = UiRenderHelper.withAlpha(0xFFF6F6FA, alpha);
		submitFittedText(poseStack, textOut, font, payload.title(), tx, 18.5f, maxMetaW, titleCol, 1.0f);

		// Artist (clean silver, leaves room for equalizer bars on the right)
		int artistCol = UiRenderHelper.withAlpha(0xFFB4B4C2, alpha);
		submitFittedText(poseStack, textOut, font, payload.artist(), tx, 30.5f, maxMetaW - 34, artistCol, 0.90f);

		// Right-side timestamp "1:14/3:02"
		String timeStr = UiRenderHelper.formatTime(posMs) + "/" + UiRenderHelper.formatTime(durMs);
		int timeCol = UiRenderHelper.withAlpha(0xFFD0D0DC, alpha * 0.92f);
		submitFittedText(poseStack, textOut, font, timeStr, barX + barW + 4, 48.0f, 42, timeCol, 0.72f);

		// Live synced lyric line along the bottom of the card!
		if (showLyricRow) {
			int lyricCol = UiRenderHelper.withAlpha(UiRenderHelper.YM_YELLOW_HOVER, alpha);
			submitFittedText(poseStack, textOut, font, payload.lyricLine(), 9f, 59.5f, CARD_W - 18, lyricCol, 0.92f);
		}

		poseStack.popPose();
		poseStack.popPose();
	}

	private static void submitFittedText(
		PoseStack poseStack, OrderedSubmitNodeCollector out, Font font,
		String text, float x, float y, int maxWidthPx, int argb, float textScale
	) {
		if (text == null || text.isBlank() || (argb >>> 24) < 6) return;
		int scaledLimit = Math.max(16, Math.round(maxWidthPx / Math.max(0.3f, textScale)));
		MutableComponent comp = UiRenderHelper.fitUiText(font, text, scaledLimit, argb & 0x00FFFFFF);
		FormattedCharSequence seq = comp.getVisualOrderText();

		poseStack.pushPose();
		poseStack.translate(x, y, 0.0f);
		if (Math.abs(textScale - 1.0f) > 0.005f) {
			poseStack.scale(textScale, textScale, 1.0f);
		}
		out.submitText(
			poseStack, 0.0f, 0.0f, seq,
			false, Font.DisplayMode.NORMAL, LightCoordsUtil.FULL_BRIGHT,
			argb, 0, 0
		);
		poseStack.popPose();
	}

	private static void emitCardQuad(Matrix4fc m, VertexConsumer vc, float x0, float y0, float x1, float y1, float z, int argb) {
		int light = LightCoordsUtil.FULL_BRIGHT;
		// Front face (top-left -> bottom-left -> bottom-right -> top-right in Y-down local space)
		vc.addVertex(m, x0, y0, z).setColor(argb).setUv(0f, 0f).setLight(light);
		vc.addVertex(m, x0, y1, z).setColor(argb).setUv(0f, 1f).setLight(light);
		vc.addVertex(m, x1, y1, z).setColor(argb).setUv(1f, 1f).setLight(light);
		vc.addVertex(m, x1, y0, z).setColor(argb).setUv(1f, 0f).setLight(light);
		// Double-sided fallback so culling never hides the card at any angle
		vc.addVertex(m, x1, y0, z).setColor(argb).setUv(1f, 0f).setLight(light);
		vc.addVertex(m, x1, y1, z).setColor(argb).setUv(1f, 1f).setLight(light);
		vc.addVertex(m, x0, y1, z).setColor(argb).setUv(0f, 1f).setLight(light);
		vc.addVertex(m, x0, y0, z).setColor(argb).setUv(0f, 0f).setLight(light);
	}

	private static void emitSolidRect(Matrix4fc m, VertexConsumer vc, float x0, float y0, float x1, float y1, float z, int argb) {
		int light = LightCoordsUtil.FULL_BRIGHT;
		vc.addVertex(m, x0, y0, z).setColor(argb).setUv(0.5f, 0.5f).setLight(light);
		vc.addVertex(m, x0, y1, z).setColor(argb).setUv(0.5f, 0.5f).setLight(light);
		vc.addVertex(m, x1, y1, z).setColor(argb).setUv(0.5f, 0.5f).setLight(light);
		vc.addVertex(m, x1, y0, z).setColor(argb).setUv(0.5f, 0.5f).setLight(light);

		vc.addVertex(m, x1, y0, z).setColor(argb).setUv(0.5f, 0.5f).setLight(light);
		vc.addVertex(m, x1, y1, z).setColor(argb).setUv(0.5f, 0.5f).setLight(light);
		vc.addVertex(m, x0, y1, z).setColor(argb).setUv(0.5f, 0.5f).setLight(light);
		vc.addVertex(m, x0, y0, z).setColor(argb).setUv(0.5f, 0.5f).setLight(light);
	}
}
