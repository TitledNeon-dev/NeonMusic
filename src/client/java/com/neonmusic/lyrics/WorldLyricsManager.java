package com.neonmusic.lyrics;

import com.neonmusic.api.YandexMusicApi;
import com.neonmusic.api.model.LyricsData;
import com.neonmusic.api.model.TrackInfo;
import com.neonmusic.audio.Mp3AudioEngine;
import com.neonmusic.audio.MusicPlayerController;
import com.neonmusic.config.NeonMusicConfig;
import com.neonmusic.mc.CoverTextureManager;
import com.neonmusic.mc.render.UiRenderHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Zero-leak, tight-sync kinetic 3D lyric choreographer + special per-track visual atmosphere controller.
 * Enforces strict triple-lock validation (currentTrack == playingAudioTrack == lyricsTrack) so old song
 * lyrics can NEVER bleed into a newly started track, and paces word chunks by natural human singing speed!
 */
public class WorldLyricsManager {
	private static final int MAX_ACTIVE_PARTICLES = 36;
	private static final Set<String> GLUE_PREFIXES = Set.of(
		"и", "в", "во", "на", "не", "ни", "с", "со", "к", "ко", "у", "о", "об", "а", "но", "да",
		"по", "из", "от", "до", "за", "при", "про", "без", "под", "над", "я", "ты", "мы", "вы", "он",
		"a", "an", "the", "in", "on", "at", "to", "of", "for", "and", "or", "but", "i", "my", "no"
	);

	private final MusicPlayerController controller;
	private final CoverTextureManager covers;
	private final CustomTrackThemeStore customThemes;
	private final List<WorldLyricParticle> activeParticles = new CopyOnWriteArrayList<>();

	// Sync cursor
	private volatile String lastTrackId = "";
	private int lastTriggeredLineIdx = -1;
	private int lastTriggeredChunkIdx = -1;
	private long lastAudioPosMs = -1L;
	private long lastLyricSpawnMs = 0L;
	private long lastBeatPropSpawnMs = 0L;
	private int spawnSequence = 0;

	// Special track atmosphere & timed staged preview queue
	private volatile SpecialTrackTheme previewTheme = SpecialTrackTheme.NONE;
	private volatile long previewThemeUntilMs = 0L;
	private volatile boolean chorusIntenseNow = false;
	private final List<ScheduledPreview> pendingPreviews = new CopyOnWriteArrayList<>();

	private record ScheduledPreview(
		long spawnAtMs,
		List<String> lines,
		String fullLine,
		int chunkIdx,
		int chunkTotal,
		int primary,
		int secondary,
		long lifeMs,
		float extraScale,
		boolean isAccent,
		SpecialTrackTheme theme
	) {}

	// Smoothed 3D motion tracking (supports walking, sprinting, boats, AND Elytra flight!)
	private Vec3 prevPlayerPos = null;
	private Vec3 smoothedMoveDir = Vec3.ZERO;
	private double smoothedSpeed = 0.0;
	private double smoothedVertSpeed = 0.0;

	public WorldLyricsManager(MusicPlayerController controller, CoverTextureManager covers) {
		this(controller, covers, null);
	}

	public WorldLyricsManager(MusicPlayerController controller, CoverTextureManager covers, CustomTrackThemeStore customThemes) {
		this.controller = controller;
		this.covers = covers;
		this.customThemes = customThemes;
	}

	public CustomTrackThemeStore getCustomThemes() {
		return customThemes;
	}

	public CustomTrackThemeStore.CustomThemeEntry getActiveCustomTheme() {
		if (!controller.config().lyrics3dSpecialAnimations || customThemes == null) {
			return null;
		}
		if (previewTheme != SpecialTrackTheme.NONE && System.currentTimeMillis() < previewThemeUntilMs) {
			return null;
		}
		TrackInfo t = controller.getCurrentTrack();
		if (t == null || !controller.audio().isPlaying() || !t.id().equals(controller.audio().getPlayingTrackId())) {
			return null;
		}
		return customThemes.getForTrack(t);
	}

	public List<WorldLyricParticle> getActiveParticles() {
		return activeParticles;
	}

	public void clear() {
		activeParticles.clear();
		pendingPreviews.clear();
		previewTheme = SpecialTrackTheme.NONE;
		previewThemeUntilMs = 0L;
		lastTriggeredLineIdx = -1;
		lastTriggeredChunkIdx = -1;
		lastAudioPosMs = -1L;
		chorusIntenseNow = false;
	}

	/**
	 * Immediately clears old song's lyrics and resets all sync cursors on track switch.
	 */
	public void onTrackChanged(TrackInfo newTrack) {
		lastTrackId = newTrack != null ? newTrack.id() : "";
		activeParticles.clear();
		pendingPreviews.clear();
		previewTheme = SpecialTrackTheme.NONE;
		previewThemeUntilMs = 0L;
		lastTriggeredLineIdx = -1;
		lastTriggeredChunkIdx = -1;
		lastAudioPosMs = -1L;
		chorusIntenseNow = false;
	}

	public SpecialTrackTheme getActiveTheme() {
		if (!controller.config().lyrics3dSpecialAnimations) {
			return SpecialTrackTheme.NONE;
		}
		if (previewTheme != SpecialTrackTheme.NONE && System.currentTimeMillis() < previewThemeUntilMs) {
			return previewTheme;
		}
		TrackInfo t = controller.getCurrentTrack();
		if (t == null || !controller.audio().isPlaying() || !t.id().equals(controller.audio().getPlayingTrackId())) {
			return SpecialTrackTheme.NONE;
		}
		return SpecialTrackTheme.detect(t);
	}

	public void spawnTestPhrase() {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.player == null) return;
		SpecialTrackTheme active = getActiveTheme();
		if (active != SpecialTrackTheme.NONE) {
			spawnThemePreview(active);
			return;
		}
		TrackInfo t = controller.getCurrentTrack();
		String coverUrl = t != null ? t.coverUrl(200) : null;
		int primary = coverUrl != null ? covers.getAccentColor(coverUrl) : UiRenderHelper.YM_YELLOW;
		int secondary = coverUrl != null ? covers.getSecondaryColor(coverUrl) : UiRenderHelper.YM_LIKE_RED;

		long life = Math.round(controller.config().lyrics3dLifetimeSeconds * 1000.0f);
		spawnChoreographed(mc.level, mc.player, List.of("МЫ БЕЖИМ"), "мы бежим", 0, 3,
			primary, secondary, life, 1.15f, false, SpecialTrackTheme.NONE);
		spawnChoreographed(mc.level, mc.player, List.of("СКВОЗЬ НОЧЬ"), "сквозь ночь", 1, 3,
			primary, secondary, life + 350L, 1.28f, true, SpecialTrackTheme.NONE);
		spawnChoreographed(mc.level, mc.player, List.of("ОБОЙДИ МЕНЯ!"), "обойди меня!", 2, 3,
			secondary, primary, life + 700L, 1.10f, false, SpecialTrackTheme.NONE);
	}

	/**
	 * Stages a rhythmic 3-beat preview sequence (1.15s apart) so the user watches the full 3D animation,
	 * shockwaves, spinning 3D props, and personal atmosphere unfold cleanly without words colliding!
	 */
	public void spawnThemePreview(SpecialTrackTheme theme) {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.player == null || mc.level == null) return;
		this.activeParticles.clear();
		this.pendingPreviews.clear();
		this.previewTheme = theme;
		this.previewThemeUntilMs = System.currentTimeMillis() + 10000L;
		this.chorusIntenseNow = true;

		long now = System.currentTimeMillis();
		long life = Math.max(4200L, Math.round(controller.config().lyrics3dLifetimeSeconds * 1000.0f));
		List<String> lines = theme.previewLines();
		if (lines == null || lines.isEmpty()) {
			spawnTestPhrase();
			return;
		}
		for (int i = 0; i < lines.size(); i++) {
			String ln = lines.get(i);
			SpecialTrackTheme.WordStyling st = theme.styleForWord(ln, ln, i, 0.72f, true);
			int pCol = st.primaryColor() != 0 ? st.primaryColor() : UiRenderHelper.YM_YELLOW;
			int sCol = st.secondaryColor() != 0 ? st.secondaryColor() : UiRenderHelper.YM_LIKE_RED;
			pendingPreviews.add(new ScheduledPreview(
				now + i * 1150L,
				List.of(ln),
				ln,
				i,
				lines.size(),
				pCol,
				sCol,
				life,
				1.18f,
				true,
				theme
			));
		}
	}

	/**
	 * Updates smoothed motion AND ticks client-only per-track atmosphere visuals (personal snowfall, embers, sparks!) at 20Hz.
	 */
	public void tickMotionAndAtmosphere(Minecraft mc) {
		if (mc == null || mc.player == null || mc.level == null) {
			prevPlayerPos = null;
			return;
		}
		Vec3 curPos = mc.player.position();
		if (prevPlayerPos != null) {
			Vec3 delta = curPos.subtract(prevPlayerPos);
			Vec3 horiz = new Vec3(delta.x, 0.0, delta.z);
			double speed = horiz.length();
			if (speed > 0.002 && speed < 8.0) {
				smoothedSpeed = smoothedSpeed * 0.65 + speed * 0.35;
				smoothedVertSpeed = smoothedVertSpeed * 0.70 + Math.max(-2.5, Math.min(2.5, delta.y)) * 0.30;
				Vec3 dir = horiz.normalize();
				smoothedMoveDir = smoothedMoveDir.lengthSqr() < 0.01
					? dir
					: smoothedMoveDir.scale(0.62).add(dir.scale(0.38)).normalize();
			} else {
				smoothedSpeed *= 0.78;
				smoothedVertSpeed *= 0.75;
			}
		}
		prevPlayerPos = curPos;

		// Drain staged /nm preview phrases cleanly over time
		if (!pendingPreviews.isEmpty()) {
			long now = System.currentTimeMillis();
			for (ScheduledPreview sp : pendingPreviews) {
				if (now >= sp.spawnAtMs()) {
					pendingPreviews.remove(sp);
					spawnChoreographed(mc.level, mc.player, sp.lines(), sp.fullLine(), sp.chunkIdx(), sp.chunkTotal(),
						sp.primary(), sp.secondary(), sp.lifeMs(), sp.extraScale(), sp.isAccent(), sp.theme());
				}
			}
		}

		// Client-only world atmosphere (custom studio theme takes priority, else built-in special theme)
		if (controller.config().lyrics3dAtmosphericEffects) {
			CustomTrackThemeStore.CustomThemeEntry custom = getActiveCustomTheme();
			if (custom != null) {
				custom.resolvedAtmosphere().tick(mc.level, curPos, controller.audio().getBeatEnergy(), chorusIntenseNow);
			} else {
				SpecialTrackTheme theme = getActiveTheme();
				if (theme != SpecialTrackTheme.NONE) {
					theme.tickWorldAtmosphere(mc.level, curPos, controller.audio().getBeatEnergy(), chorusIntenseNow);
				}
			}
		}
	}

	/**
	 * Render-framerate lyric trigger with strict triple-lock track validation & natural vocal pacing.
	 */
	public void syncAndSpawn(Minecraft mc) {
		long nowMs = System.currentTimeMillis();
		activeParticles.removeIf(p -> p.isExpired(nowMs));

		if (mc == null || mc.player == null || mc.level == null) return;
		NeonMusicConfig cfg = controller.config();
		if (!cfg.lyrics3dEnabled) return;

		Mp3AudioEngine audio = controller.audio();
		TrackInfo track = controller.getCurrentTrack();
		LyricsData lyrics = controller.getCurrentLyrics();

		// STRICT TRIPLE-LOCK: never spawn lyrics while buffering, paused, or if track/audio/lyrics IDs diverge!
		if (track == null || !audio.isPlaying() || audio.isBuffering()) return;
		if (!track.id().equals(audio.getPlayingTrackId())) return;

		if (!track.id().equals(lastTrackId)) {
			onTrackChanged(track);
		}

		CustomTrackThemeStore.CustomThemeEntry activeCustom = (cfg.lyrics3dSpecialAnimations && customThemes != null)
			? customThemes.getForTrack(track) : null;
		SpecialTrackTheme activeSpecial = (activeCustom == null && cfg.lyrics3dSpecialAnimations)
			? SpecialTrackTheme.detect(track) : SpecialTrackTheme.NONE;
		float beatNow = audio.getBeatEnergy();

		// Instrumental / zero-lyrics beat-reactive 3D visual prop burst for special or custom-studio tracks!
		boolean noSyncedLyrics = (lyrics == null || lyrics.isEmpty() || (!lyrics.synced() && !cfg.lyrics3dIncludeUnsynced));
		if ((activeSpecial != SpecialTrackTheme.NONE || activeCustom != null)
			&& (noSyncedLyrics || nowMs - lastLyricSpawnMs > 3600L)
			&& beatNow > 0.50f
			&& nowMs - lastBeatPropSpawnMs > 1450L) {
			lastBeatPropSpawnMs = nowMs;
			String sampleHint = (activeSpecial != SpecialTrackTheme.NONE && !activeSpecial.previewLines().isEmpty())
				? activeSpecial.previewLines().get(spawnSequence % activeSpecial.previewLines().size()) : "";
			String coverUrl0 = track.coverUrl(200);
			spawnChoreographed(mc.level, mc.player, List.of(), sampleHint, 0, 1,
				covers.getAccentColor(coverUrl0), covers.getSecondaryColor(coverUrl0),
				Math.max(2200L, Math.round(cfg.lyrics3dLifetimeSeconds * 800.0f)),
				1.10f, true, activeSpecial);
		}

		if (lyrics == null || lyrics.isEmpty()) return;
		if (!YandexMusicApi.stripAlbumId(track.id()).equals(lyrics.trackId())) return;
		if (!lyrics.synced() && !cfg.lyrics3dIncludeUnsynced) return;

		long rawPosMs = audio.getPositionMs();
		// Detect backward seek OR large forward jump (> 2.5s) -> clear stale words and realign cleanly
		if (lastAudioPosMs >= 0 && (rawPosMs + 600L < lastAudioPosMs || rawPosMs - lastAudioPosMs > 2500L)) {
			activeParticles.clear();
			lastTriggeredLineIdx = -1;
			lastTriggeredChunkIdx = -1;
		}
		lastAudioPosMs = rawPosMs;

		long syncPosMs = rawPosMs + cfg.getEffectiveLyricOffsetMs(track.id());
		int lineIdx = lyrics.findActiveLineIndex(syncPosMs);
		if (lineIdx < 0 || lineIdx >= lyrics.lines().size()) {
			return;
		}

		LyricsData.LyricLine line = lyrics.lines().get(lineIdx);
		// Don't retroactively spawn a line if we jumped/started way after the line already finished!
		if (lastTriggeredLineIdx == -1 && syncPosMs > line.startMs() + 2600L) {
			lastTriggeredLineIdx = lineIdx;
			lastTriggeredChunkIdx = 999;
			return;
		}

		SpecialTrackTheme theme = cfg.lyrics3dSpecialAnimations ? SpecialTrackTheme.detect(track) : SpecialTrackTheme.NONE;
		updateChorusIntensity(theme, line.text());

		String coverUrl = track.coverUrl(200);
		int primary = covers.getAccentColor(coverUrl);
		int secondary = covers.getSecondaryColor(coverUrl);
		float beat = audio.getBeatEnergy();

		if (cfg.lyrics3dMode == NeonMusicConfig.LyricsMode.PHRASES) {
			if (lineIdx != lastTriggeredLineIdx) {
				lastTriggeredLineIdx = lineIdx;
				lastTriggeredChunkIdx = -1;
				List<String> wrapped = wrapIntoBalancedLines(line.text(), 22);
				long life = Math.round(cfg.lyrics3dLifetimeSeconds * 1000.0f);
				boolean accentWord = beat > 0.45f || line.text().endsWith("!");
				spawnChoreographed(mc.level, mc.player, wrapped, line.text(), 0, 1,
					primary, secondary, life, accentWord ? 1.15f : 1.0f, accentWord, theme);
			}
			return;
		}

		// KINETIC_WORDS or ARC: paced by NATURAL HUMAN SINGING SPEED so words land right on vocals
		// even before long instrumental solos!
		if (lineIdx != lastTriggeredLineIdx) {
			lastTriggeredLineIdx = lineIdx;
			lastTriggeredChunkIdx = -1;
		}

		List<String> chunks = buildRhythmicChunks(line.text());
		if (chunks.isEmpty()) return;

		long nextLineStart = (lineIdx + 1 < lyrics.lines().size())
			? lyrics.lines().get(lineIdx + 1).startMs()
			: line.endMs();
		long lineGapMs = Math.max(450L, nextLineStart - line.startMs());
		// Estimate natural vocal delivery time (~68ms per character, clamped 700ms..3600ms)
		long naturalVocalMs = Math.max(700L, Math.min(3600L, 420L + line.text().length() * 68L));
		long spreadMs = Math.max(300L, Math.min((long) (lineGapMs * 0.78), naturalVocalMs));

		long elapsed = Math.max(0L, syncPosMs - line.startMs());
		int targetChunk = (int) Math.min(chunks.size() - 1, (elapsed * chunks.size()) / Math.max(1L, spreadMs));

		while (lastTriggeredChunkIdx < targetChunk) {
			lastTriggeredChunkIdx++;
			String chunk = chunks.get(lastTriggeredChunkIdx);
			boolean isEmphatic = (lastTriggeredChunkIdx == chunks.size() - 1 && chunks.size() >= 3)
				|| beat > 0.50f
				|| chunk.contains("!");
			float emphasisScale = isEmphatic ? 1.20f : (chunk.length() <= 6 ? 1.10f : 0.98f);
			long life = Math.round(cfg.lyrics3dLifetimeSeconds * 1000.0f);
			spawnChoreographed(mc.level, mc.player, List.of(chunk), line.text(), lastTriggeredChunkIdx, chunks.size(),
				primary, secondary, life, emphasisScale, isEmphatic, theme);
		}
	}

	private void updateChorusIntensity(SpecialTrackTheme theme, String lineText) {
		if (theme == SpecialTrackTheme.NONE || lineText == null) {
			chorusIntenseNow = false;
			return;
		}
		String ln = lineText.toLowerCase(Locale.ROOT);
		chorusIntenseNow = switch (theme) {
			case LET_IT_SNOW -> ln.contains("let it snow");
			case RUST_CLAN -> ln.contains("клановая жизнь") || ln.contains("рейд") || ln.contains("разъёб");
			case NIRVANA_GRUNGE -> ln.contains("lights out") || ln.contains("entertain")
				|| ln.contains("dangerous") || ln.contains("contagious") || ln.contains("denial") || ln.contains("yeah");
			case ODINOCHESTVO -> ln.contains("забери") || ln.contains("весна") || ln.contains("лето") || ln.contains("теплом") || ln.contains("улыбаюсь");
			case POHOZHI_BLIZZARD -> ln.contains("похожи") || ln.contains("снег") || ln.contains("холод") || ln.contains("вьюг");
			case WHITEK3D_BOOM -> ln.contains("boom") || ln.contains("врум") || ln.contains("рай");
			case ARMORCLUB_2 -> ln.contains("project x") || ln.contains("armor") || ln.contains("8-1-2") || ln.contains("клуб");
			case SPB_RAIN_812 -> ln.contains("8-1-2") || ln.contains("дожд") || ln.contains("керосин") || ln.contains("вино");
			case DONT_TOUCH -> ln.contains("touch") || ln.contains("валют") || ln.contains("бабк") || ln.contains("кобальт");
			case REZINKA -> ln.contains("ненавижу") || ln.contains("резинк") || ln.contains("ванн");
			case SLEEP_MODE -> ln.contains("source") || ln.contains("маяк") || ln.contains("звезд");
			case SONIC_JEANS -> ln.contains("соник") || ln.contains("монет") || ln.contains("свисают");
			case FRUKTOVY -> ln.contains("фруктов") || ln.contains("лазер") || ln.contains("свэг");
			case NONE -> false;
			default -> controller.audio().getBeatEnergy() > 0.45f;
		};
	}

	private void spawnChoreographed(
		ClientLevel level, LocalPlayer player, List<String> lines, String fullLineText,
		int chunkIndex, int chunkTotal,
		int primary, int secondary,
		long lifetimeMs, float extraScale, boolean isAccent,
		SpecialTrackTheme theme
	) {
		NeonMusicConfig cfg = controller.config();
		Vec3 eyePos = player.getEyePosition();
		Vec3 look = player.getLookAngle();
		Vec3 horizLook = new Vec3(look.x, 0.0, look.z);
		horizLook = horizLook.lengthSqr() < 1e-4 ? new Vec3(0.0, 0.0, 1.0) : horizLook.normalize();

		boolean moving = smoothedSpeed > 0.035 && smoothedMoveDir.lengthSqr() > 0.1;
		Vec3 forward;
		if (moving) {
			double moveWeight = Math.min(0.75, smoothedSpeed * 3.2);
			Vec3 blended = smoothedMoveDir.scale(moveWeight).add(horizLook.scale(1.0 - moveWeight));
			forward = blended.lengthSqr() > 1e-4 ? blended.normalize() : horizLook;
		} else {
			forward = horizLook;
		}
		Vec3 right = new Vec3(-forward.z, 0.0, forward.x).normalize();

		int seq = spawnSequence++;
		float sideSign = (seq % 2 == 0) ? -1.0f : 1.0f;

		Vec3 candidate;
		float inwardTurnDeg;
		float subtleRoll;

		if (cfg.lyrics3dMode == NeonMusicConfig.LyricsMode.ARC) {
			float frac = chunkTotal <= 1 ? 0.5f : (float) chunkIndex / (chunkTotal - 1);
			double angleRad = (frac - 0.5) * 1.15;
			double dist = cfg.lyrics3dDistance + (moving ? Math.min(3.5, smoothedSpeed * 12.0) : 0.4);
			Vec3 archDir = forward.scale(Math.cos(angleRad)).add(right.scale(Math.sin(angleRad)));
			double archHeight = cfg.lyrics3dHeightOffset + 0.55 + Math.sin(frac * Math.PI) * 1.35;
			candidate = eyePos.add(archDir.scale(dist)).add(0.0, archHeight, 0.0);
			inwardTurnDeg = 0.0f;
			subtleRoll = (float) ((0.5 - frac) * 9.0);
		} else if (moving) {
			// Scales smoothly up to Elytra/boat flight speed so words always appear ahead of your camera!
			double speedAhead = Math.min(10.5, smoothedSpeed * 15.0);
			double chunkDepthStep = (chunkIndex % 3) * 0.75;
			double forwardDist = Math.max(2.2, cfg.lyrics3dDistance + speedAhead + chunkDepthStep - 0.3);
			double lateral = sideSign * (cfg.lyrics3dLateralSpread + (seq % 3) * 0.42 + Math.min(1.4, smoothedSpeed * 1.1));
			double flightVertLead = Math.max(-2.4, Math.min(2.4, smoothedVertSpeed * 6.0));
			double waveHeight = cfg.lyrics3dHeightOffset + flightVertLead + ((seq % 4) - 1.2) * 0.40 + look.y * Math.min(1.8, forwardDist * 0.25);

			candidate = eyePos
				.add(forward.scale(forwardDist))
				.add(right.scale(lateral))
				.add(0.0, waveHeight, 0.0);
			inwardTurnDeg = sideSign * 22.0f;
			subtleRoll = sideSign * (isAccent ? 4.2f : 2.5f);
		} else {
			double sweepAngle = (chunkTotal <= 1)
				? (sideSign * (0.28 + (seq % 3) * 0.14))
				: (((float) chunkIndex / Math.max(1, chunkTotal - 1) - 0.5) * 1.05);
			double dist = cfg.lyrics3dDistance + (seq % 2) * 0.55;
			Vec3 ray = forward.scale(Math.cos(sweepAngle)).add(right.scale(Math.sin(sweepAngle)));
			double elev = cfg.lyrics3dHeightOffset + Math.cos(sweepAngle * 1.5) * 0.45 + ((seq % 3) - 1) * 0.35 + look.y * 1.2;
			candidate = eyePos.add(ray.scale(dist)).add(0.0, elev, 0.0);
			inwardTurnDeg = sideSign * 10.0f;
			subtleRoll = sideSign * 2.4f;
		}

		Vec3 separated = resolveNonOverlappingPos(candidate, right, forward);
		Vec3 finalPos = resolveAirSpace(level, eyePos, separated);

		Vec3 toPlayer = eyePos.subtract(finalPos);
		double horizDist = Math.max(0.001, Math.hypot(toPlayer.x, toPlayer.z));
		float facingYaw = (float) Math.toDegrees(Math.atan2(toPlayer.x, toPlayer.z));
		float finalYaw = facingYaw + inwardTurnDeg;
		float rawPitch = (float) Math.toDegrees(Math.atan2(toPlayer.y, horizDist));
		float finalPitch = Math.max(-20.0f, Math.min(20.0f, rawPitch * 0.45f));

		Vec3 slideOffset = new Vec3(0.0, -0.32, 0.0).add(forward.scale(0.35));

		// Resolve colors & special / custom-studio animation metadata
		String joined = String.join(" ", lines);
		TrackInfo curTrack = controller.getCurrentTrack();
		CustomTrackThemeStore.CustomThemeEntry customEntry = (theme == SpecialTrackTheme.NONE && cfg.lyrics3dSpecialAnimations && customThemes != null)
			? customThemes.getForTrack(curTrack) : null;
		boolean usingCustom = (customEntry != null);

		SpecialTrackTheme.WordStyling themeStyle = usingCustom
			? customEntry.toWordStyling(primary, secondary, controller.audio().getBeatEnergy(), isAccent)
			: theme.styleForWord(joined, fullLineText, seq, controller.audio().getBeatEnergy(), isAccent);

		int pCol, sCol, faceOverride;
		float finalScale;
		if (usingCustom || theme != SpecialTrackTheme.NONE) {
			pCol = themeStyle.primaryColor();
			sCol = themeStyle.secondaryColor();
			faceOverride = themeStyle.faceColor();
			finalScale = extraScale * themeStyle.extraScale();
		} else {
			int[] themed = resolveThemeColors(cfg.lyrics3dColorTheme, primary, secondary, seq, isAccent);
			pCol = themed[0];
			sCol = themed[1];
			faceOverride = 0;
			finalScale = extraScale;
		}

		SpecialTrackTheme.AnimStyle resolvedAnim = (usingCustom || theme != SpecialTrackTheme.NONE)
			? themeStyle.animStyle()
			: switch (cfg.lyrics3dDefaultPhysics) {
				case HEAVY_SLAM -> SpecialTrackTheme.AnimStyle.RUST_SLAM;
				case DREAM_FLOAT -> SpecialTrackTheme.AnimStyle.DREAM_ASCEND;
				case SNOW_WALTZ -> SpecialTrackTheme.AnimStyle.SNOW_WALTZ;
				case SPEED_DASH -> SpecialTrackTheme.AnimStyle.SPEED_DASH;
				case JUICY_BOUNCE -> SpecialTrackTheme.AnimStyle.JUICY_BOUNCE;
				case BOOM_PUNCH -> SpecialTrackTheme.AnimStyle.BOOM_EXPLODE;
				case CYBER_GLITCH -> SpecialTrackTheme.AnimStyle.GLITCH_PULSE;
				default -> SpecialTrackTheme.AnimStyle.STANDARD;
			};

		WorldLyricParticle particle = new WorldLyricParticle(
			lines,
			finalPos,
			slideOffset,
			finalYaw,
			finalPitch,
			subtleRoll,
			System.currentTimeMillis(),
			lifetimeMs,
			cfg.lyrics3dFadeOutSeconds,
			finalScale,
			pCol,
			sCol,
			faceOverride,
			(seq * 1.618f) % 6.28f,
			cfg.lyrics3dDriftSpeed,
			isAccent,
			resolvedAnim,
			themeStyle.fontOverride(),
			themeStyle.propKind(),
			themeStyle.stageEffect(),
			themeStyle.shockwaveRing(),
			themeStyle.ringColor(),
			themeStyle.chromaticGlitch()
		);

		if (!lines.isEmpty()) {
			lastLyricSpawnMs = System.currentTimeMillis();
		}
		activeParticles.add(particle);
		int maxAllowed = Math.max(8, Math.min(48, cfg.lyrics3dMaxActive));
		while (activeParticles.size() > maxAllowed) {
			activeParticles.remove(0);
		}

		if (cfg.lyrics3dSparkles && level != null) {
			theme.spawnWordImpactParticles(level, finalPos, right, themeStyle);
		}
	}

	private static int[] resolveThemeColors(NeonMusicConfig.LyricColorTheme theme, int albumPrimary, int albumSecondary, int seq, boolean isAccent) {
		if (theme == null) theme = NeonMusicConfig.LyricColorTheme.ALBUM;
		return switch (theme) {
			case YANDEX_YELLOW -> new int[]{UiRenderHelper.YM_YELLOW, 0xFFFF6B35};
			case PURE_WHITE -> new int[]{0xFFE6E6F0, 0xFF7A7A90};
			case NEON_RAINBOW -> {
				float hue = ((seq * 0.13f) % 1.0f);
				int c1 = 0xFF000000 | (java.awt.Color.HSBtoRGB(hue, 0.85f, 1.0f) & 0xFFFFFF);
				int c2 = 0xFF000000 | (java.awt.Color.HSBtoRGB((hue + 0.16f) % 1.0f, 0.90f, 0.90f) & 0xFFFFFF);
				yield new int[]{c1, c2};
			}
			case ALBUM -> {
				int p = isAccent ? UiRenderHelper.lerpColor(albumPrimary, UiRenderHelper.YM_YELLOW, 0.32f)
					: ((seq % 3 == 2) ? albumSecondary : albumPrimary);
				int s = (seq % 3 == 2) ? albumPrimary : albumSecondary;
				yield new int[]{p, s};
			}
		};
	}

	/**
	 * Prevents newly spawned 3D words from overlapping/clipping into recently spawned active words!
	 */
	private Vec3 resolveNonOverlappingPos(Vec3 candidate, Vec3 right, Vec3 forward) {
		Vec3 pos = candidate;
		long now = System.currentTimeMillis();
		for (int attempt = 0; attempt < 4; attempt++) {
			boolean collision = false;
			for (WorldLyricParticle existing : activeParticles) {
				if (existing.isExpired(now)) continue;
				Vec3 exPos = existing.currentWorldPos(now, 0.0f);
				double dx = pos.x - exPos.x;
				double dz = pos.z - exPos.z;
				double dy = pos.y - exPos.y;
				double horizSq = dx * dx + dz * dz;
				// Keep at least ~2.4 blocks horizontal OR ~1.15 blocks vertical clearance so words never collide
				if (horizSq < 2.4 * 2.4 && Math.abs(dy) < 1.15) {
					collision = true;
					double pushY = (dy >= -0.05) ? 1.15 : -0.95;
					double pushSide = ((attempt % 2 == 0) ? 1.0 : -1.0) * 1.15;
					pos = pos.add(right.scale(pushSide)).add(0.0, pushY, 0.0).add(forward.scale(0.35));
					break;
				}
			}
			if (!collision) break;
		}
		return pos;
	}

	private static Vec3 resolveAirSpace(Level level, Vec3 eyePos, Vec3 target) {
		if (level == null) return target;
		if (!level.getBlockState(BlockPos.containing(target)).isSolidRender()) {
			return target;
		}
		for (int up = 1; up <= 2; up++) {
			Vec3 higher = target.add(0.0, up * 0.85, 0.0);
			if (!level.getBlockState(BlockPos.containing(higher)).isSolidRender()) {
				return higher;
			}
		}
		for (double t = 0.80; t >= 0.35; t -= 0.12) {
			Vec3 closer = eyePos.lerp(target, t);
			if (!level.getBlockState(BlockPos.containing(closer)).isSolidRender()) {
				return closer;
			}
		}
		return target;
	}

	public static List<String> buildRhythmicChunks(String line) {
		if (line == null || line.isBlank()) return List.of();
		String[] raw = line.trim().split("\\s+");
		List<String> chunks = new ArrayList<>();
		String pendingPrefix = null;

		for (int i = 0; i < raw.length; i++) {
			String w = raw[i];
			String norm = w.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
			boolean isTinyGlue = (norm.length() <= 2 || GLUE_PREFIXES.contains(norm)) && i < raw.length - 1;
			if (pendingPrefix != null) {
				chunks.add(pendingPrefix + " " + w);
				pendingPrefix = null;
			} else if (isTinyGlue) {
				pendingPrefix = w;
			} else {
				chunks.add(w);
			}
		}
		if (pendingPrefix != null) {
			if (!chunks.isEmpty()) {
				int last = chunks.size() - 1;
				chunks.set(last, chunks.get(last) + " " + pendingPrefix);
			} else {
				chunks.add(pendingPrefix);
			}
		}
		return chunks;
	}

	public static List<String> wrapIntoBalancedLines(String text, int maxCharsPerLine) {
		if (text == null || text.isBlank()) return List.of();
		String clean = text.trim();
		if (clean.length() <= maxCharsPerLine) return List.of(clean);
		String[] words = clean.split("\\s+");
		if (words.length <= 1) return List.of(clean);

		int half = clean.length() / 2;
		StringBuilder first = new StringBuilder();
		StringBuilder second = new StringBuilder();
		boolean onSecond = false;
		for (String w : words) {
			if (!onSecond && !first.isEmpty() && first.length() + w.length() + 1 > half + 3) {
				onSecond = true;
			}
			StringBuilder target = onSecond ? second : first;
			if (!target.isEmpty()) target.append(' ');
			target.append(w);
		}
		List<String> out = new ArrayList<>(2);
		if (!first.isEmpty()) out.add(first.toString());
		if (!second.isEmpty()) out.add(second.toString());
		return out;
	}
}
