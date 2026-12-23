package com.neonmusic.lyrics;

import com.neonmusic.config.NeonMusicConfig;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * A single chunky 3D volumetric kinetic lyric sculpture anchored in fixed world coordinates.
 * Supports 9 distinct motion physics engines + 20 true 3D props + stage lighting effects!
 */
public class WorldLyricParticle {
	public final List<String> lines;
	public final Vec3 anchorPos;
	public final Vec3 slideOriginOffset;
	public final float baseYawDeg;
	public final float basePitchDeg;
	public final float baseRollDeg;
	public final long spawnTimeMs;
	public final long lifetimeMs;
	public final float fadeOutSeconds;
	public final float scaleMultiplier;
	public final int primaryColor;
	public final int secondaryColor;
	public final int faceColorOverride;
	public final float bobPhase;
	public final float driftUpPerSec;
	public final boolean isAccentWord;

	// Special track theme choreography metadata
	public final SpecialTrackTheme.AnimStyle animStyle;
	public final NeonMusicConfig.LyricFontStyle fontOverride;
	public final SpecialTrackTheme.PropKind propKind;
	public final SpecialTrackTheme.StageEffect stageEffect;
	public final boolean shockwaveRing;
	public final int ringColor;
	public final boolean chromaticGlitch;

	public WorldLyricParticle(
		List<String> lines,
		Vec3 anchorPos,
		Vec3 slideOriginOffset,
		float baseYawDeg,
		float basePitchDeg,
		float baseRollDeg,
		long spawnTimeMs,
		long lifetimeMs,
		float fadeOutSeconds,
		float scaleMultiplier,
		int primaryColor,
		int secondaryColor,
		int faceColorOverride,
		float bobPhase,
		float driftUpPerSec,
		boolean isAccentWord,
		SpecialTrackTheme.AnimStyle animStyle,
		NeonMusicConfig.LyricFontStyle fontOverride,
		SpecialTrackTheme.PropKind propKind,
		SpecialTrackTheme.StageEffect stageEffect,
		boolean shockwaveRing,
		int ringColor,
		boolean chromaticGlitch
	) {
		this.lines = lines;
		this.anchorPos = anchorPos;
		this.slideOriginOffset = slideOriginOffset;
		this.baseYawDeg = baseYawDeg;
		this.basePitchDeg = basePitchDeg;
		this.baseRollDeg = baseRollDeg;
		this.spawnTimeMs = spawnTimeMs;
		this.lifetimeMs = Math.max(900L, lifetimeMs);
		this.fadeOutSeconds = Math.max(0.15f, Math.min(fadeOutSeconds, (this.lifetimeMs / 1000.0f) * 0.65f));
		this.scaleMultiplier = scaleMultiplier;
		this.primaryColor = primaryColor;
		this.secondaryColor = secondaryColor;
		this.faceColorOverride = faceColorOverride;
		this.bobPhase = bobPhase;
		this.driftUpPerSec = driftUpPerSec;
		this.isAccentWord = isAccentWord;
		this.animStyle = animStyle == null ? SpecialTrackTheme.AnimStyle.STANDARD : animStyle;
		this.fontOverride = fontOverride;
		this.propKind = propKind == null ? SpecialTrackTheme.PropKind.NONE : propKind;
		this.stageEffect = stageEffect == null ? SpecialTrackTheme.StageEffect.NONE : stageEffect;
		this.shockwaveRing = shockwaveRing;
		this.ringColor = ringColor;
		this.chromaticGlitch = chromaticGlitch;
	}

	public float ageSeconds(long nowMs) {
		return Math.max(0.0f, (nowMs - spawnTimeMs) / 1000.0f);
	}

	public boolean isExpired(long nowMs) {
		return nowMs - spawnTimeMs >= lifetimeMs;
	}

	public float computeAlpha(long nowMs) {
		float age = ageSeconds(nowMs);
		float total = lifetimeMs / 1000.0f;
		float fadeInDur = (animStyle == SpecialTrackTheme.AnimStyle.SNOW_WALTZ || animStyle == SpecialTrackTheme.AnimStyle.DREAM_ASCEND)
			? 0.16f : 0.07f;
		float fadeIn = Math.min(1.0f, age / fadeInDur);
		float remaining = Math.max(0.0f, total - age);
		float fadeOut = Math.min(1.0f, remaining / fadeOutSeconds);
		return smoothstep(fadeIn) * smoothstep(fadeOut);
	}

	public float computeAnimScale(long nowMs, float beatEnergy) {
		float age = ageSeconds(nowMs);
		float sIn;
		switch (animStyle) {
			case RUST_SLAM -> {
				float t = Math.min(1.0f, age / 0.13f);
				if (t < 1.0f) {
					float inv = 1.0f - t;
					sIn = 1.0f + inv * inv * 0.60f;
				} else if (age < 0.28f) {
					float bt = (age - 0.13f) / 0.15f;
					sIn = 1.0f - (float) Math.sin(bt * Math.PI) * 0.08f;
				} else {
					sIn = 1.0f;
				}
			}
			case BOOM_EXPLODE -> {
				// Explosive nitro punch: zooms rapidly from 0.15 -> 1.48x -> crisp snap back to 1.0x!
				if (age < 0.11f) {
					float t = age / 0.11f;
					sIn = 0.15f + 1.33f * smoothstep(t);
				} else if (age < 0.30f) {
					float t = (age - 0.11f) / 0.19f;
					sIn = 1.48f - 0.48f * smoothstep(t);
				} else {
					sIn = 1.0f + beatEnergy * 0.10f;
				}
			}
			case JUICY_BOUNCE -> {
				// Elastic jelly spring bounce!
				if (age < 0.42f) {
					sIn = 1.0f - (float) (Math.exp(-age * 9.5) * Math.cos(age * 24.0) * 0.72);
				} else {
					sIn = 1.0f + (float) Math.sin(age * 5.0 + bobPhase) * 0.04f;
				}
			}
			case SPEED_DASH -> {
				float t = Math.min(1.0f, age / 0.10f);
				sIn = 0.45f + 0.55f * (1.0f - (1.0f - t) * (1.0f - t));
			}
			case DREAM_ASCEND, SNOW_WALTZ -> {
				float t = Math.min(1.0f, age / 0.28f);
				sIn = 0.55f + 0.45f * smoothstep(t);
			}
			case GRUNGE_DISTORT, GLITCH_PULSE -> {
				float t = Math.min(1.0f, age / 0.10f);
				float inv = 1.0f - t;
				sIn = 0.35f + 0.65f * (1.0f - inv * inv) + (float) Math.sin(t * Math.PI) * 0.18f;
				if (chromaticGlitch && beatEnergy > 0.32f) {
					sIn *= (1.0f + beatEnergy * 0.12f);
				}
			}
			default -> {
				float t = Math.min(1.0f, age / 0.15f);
				if (t < 1.0f) {
					float inv = 1.0f - t;
					sIn = 0.22f + 0.78f * (1.0f - inv * inv * inv) + (float) Math.sin(t * Math.PI) * 0.14f;
				} else {
					sIn = 1.0f;
				}
			}
		}

		float remaining = Math.max(0.0f, (lifetimeMs / 1000.0f) - age);
		float sOut = remaining < fadeOutSeconds
			? (0.76f + 0.24f * smoothstep(remaining / fadeOutSeconds))
			: 1.0f;
		return Math.max(0.01f, sIn * sOut * scaleMultiplier);
	}

	public Vec3 currentWorldPos(long nowMs, float beatEnergy) {
		float age = ageSeconds(nowMs);
		return switch (animStyle) {
			case RUST_SLAM -> {
				float dropT = Math.min(1.0f, age / 0.12f);
				float dropRem = 1.0f - dropT;
				double dropY = 0.72 * dropRem * dropRem;
				double shakeX = 0.0, shakeY = 0.0;
				if (age > 0.11f && age < 0.36f) {
					float decay = 1.0f - (age - 0.11f) / 0.25f;
					shakeX = Math.sin(age * 115.0) * 0.075 * decay;
					shakeY = Math.cos(age * 95.0) * 0.055 * decay;
				}
				yield new Vec3(anchorPos.x + shakeX, anchorPos.y + dropY + shakeY + Math.sin(age * 1.4 + bobPhase) * 0.03, anchorPos.z);
			}
			case SNOW_WALTZ -> {
				double glideDown = Math.max(0.0, 0.75 - age * 0.32);
				double swayX = Math.sin(age * 1.65 + bobPhase) * 0.26;
				double swayZ = Math.cos(age * 1.35 + bobPhase) * 0.18;
				yield new Vec3(anchorPos.x + swayX, anchorPos.y + glideDown - age * 0.11, anchorPos.z + swayZ);
			}
			case DREAM_ASCEND -> {
				// Weightless lucid float slowly ascending with dreamy horizontal drift
				double rise = age * (0.14 + driftUpPerSec);
				double swayX = Math.sin(age * 1.2 + bobPhase) * 0.20;
				double swayZ = Math.cos(age * 1.0 + bobPhase) * 0.14;
				yield new Vec3(anchorPos.x + swayX, anchorPos.y - 0.35 * Math.exp(-age * 4.5) + rise, anchorPos.z + swayZ);
			}
			case SPEED_DASH -> {
				// Zips horizontally in from the side like Sonic!
				float dashT = Math.min(1.0f, age / 0.14f);
				double rem = (1.0 - dashT) * (1.0 - dashT) * (1.0 - dashT);
				double dirSign = (Math.sin(bobPhase) >= 0) ? 1.0 : -1.0;
				yield new Vec3(
					anchorPos.x + dirSign * rem * 1.65,
					anchorPos.y + Math.sin(age * 2.8 + bobPhase) * 0.07 + age * driftUpPerSec,
					anchorPos.z + slideOriginOffset.z * rem
				);
			}
			case BOOM_EXPLODE -> {
				double recoil = age < 0.25f ? Math.sin((age / 0.25f) * Math.PI) * 0.14 : 0.0;
				yield new Vec3(
					anchorPos.x + Math.sin(age * 70.0) * recoil * 0.5,
					anchorPos.y + recoil + age * driftUpPerSec,
					anchorPos.z
				);
			}
			case JUICY_BOUNCE -> {
				double bounceY = Math.abs(Math.sin(age * 3.8 + bobPhase)) * 0.14;
				yield new Vec3(anchorPos.x, anchorPos.y + bounceY + age * driftUpPerSec, anchorPos.z);
			}
			case GRUNGE_DISTORT, GLITCH_PULSE -> {
				float slideT = Math.min(1.0f, age / 0.12f);
				float easeRem = (1.0f - slideT) * (1.0f - slideT);
				double amp = (chromaticGlitch ? 0.045 : 0.020) * (0.45 + beatEnergy * 1.6);
				// GLITCH_PULSE snaps in crisp quantized steps for VHS digital stutter
				double phaseT = animStyle == SpecialTrackTheme.AnimStyle.GLITCH_PULSE ? Math.floor(age * 16.0) / 16.0 : age;
				double jx = Math.sin(phaseT * 97.0 + bobPhase) * amp;
				double jy = Math.cos(phaseT * 83.0 + bobPhase * 2.0) * amp;
				yield new Vec3(
					anchorPos.x + slideOriginOffset.x * easeRem + jx,
					anchorPos.y + slideOriginOffset.y * easeRem + jy + age * driftUpPerSec,
					anchorPos.z + slideOriginOffset.z * easeRem
				);
			}
			default -> {
				float slideT = Math.min(1.0f, age / 0.18f);
				float slideRem = 1.0f - slideT;
				float easeRem = slideRem * slideRem * slideRem;
				double bobY = Math.sin(age * 1.9 + bobPhase) * 0.08 + age * driftUpPerSec;
				yield new Vec3(
					anchorPos.x + slideOriginOffset.x * easeRem,
					anchorPos.y + slideOriginOffset.y * easeRem + bobY,
					anchorPos.z + slideOriginOffset.z * easeRem
				);
			}
		};
	}

	public float currentYawDeg(long nowMs) {
		float age = ageSeconds(nowMs);
		if (animStyle == SpecialTrackTheme.AnimStyle.SNOW_WALTZ || animStyle == SpecialTrackTheme.AnimStyle.DREAM_ASCEND) {
			return baseYawDeg + (float) Math.sin(age * 1.5 + bobPhase) * 9.5f;
		}
		return baseYawDeg;
	}

	public float currentRollDeg(long nowMs, float beatEnergy) {
		float age = ageSeconds(nowMs);
		return switch (animStyle) {
			case RUST_SLAM -> {
				if (age > 0.11f && age < 0.34f) {
					float decay = 1.0f - (age - 0.11f) / 0.23f;
					yield baseRollDeg + (float) Math.sin(age * 90.0) * 4.5f * decay;
				}
				yield baseRollDeg;
			}
			case SNOW_WALTZ, DREAM_ASCEND -> baseRollDeg + (float) Math.sin(age * 1.8 + bobPhase) * 5.2f;
			case SPEED_DASH -> baseRollDeg + (age < 0.22f ? (1.0f - age / 0.22f) * 14.0f : 0.0f);
			case JUICY_BOUNCE -> baseRollDeg + (float) Math.sin(age * 4.2 + bobPhase) * 4.0f;
			case GRUNGE_DISTORT, GLITCH_PULSE -> baseRollDeg + (float) Math.sin(age * 62.0 + bobPhase) * (1.8f + beatEnergy * 3.8f);
			default -> baseRollDeg + (float) Math.sin(age * 1.5 + bobPhase) * 1.4f;
		};
	}

	private static float smoothstep(float x) {
		float c = Math.max(0.0f, Math.min(1.0f, x));
		return c * c * (3.0f - 2.0f * c);
	}
}
