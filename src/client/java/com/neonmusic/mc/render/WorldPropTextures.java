package com.neonmusic.mc.render;

import com.neonmusic.NeonMusicClient;
import net.minecraft.resources.Identifier;

/**
 * Native bilinear-filtered 256x256 asset texture identifiers for all 3D world-space lyric props.
 * Managed directly by Minecraft's TextureManager (survives F3+T resource reloads cleanly).
 */
public final class WorldPropTextures {
	public static final Identifier SOLID_WHITE = id("solid_white");
	public static final Identifier SOFT_GLOW = id("soft_glow");
	public static final Identifier RUST_GEAR = id("rust_gear");
	public static final Identifier SNOWFLAKE = id("snowflake");
	public static final Identifier HOLIDAY_STAR = id("holiday_star");
	public static final Identifier GRUNGE_SMILEY = id("grunge_smiley");
	public static final Identifier CHROME_SHIELD = id("chrome_shield");
	public static final Identifier NEON_MOON = id("neon_moon");
	public static final Identifier CITRUS_SLICE = id("citrus_slice");
	public static final Identifier SUNSET_DISC = id("sunset_disc");
	public static final Identifier CHERRY_BLOSSOM = id("cherry_blossom");
	public static final Identifier NEON_SKULL = id("neon_skull");
	public static final Identifier WHITE_STAR = id("white_star");
	public static final Identifier CASSETTE_TAPE = id("cassette_tape");
	public static final Identifier WINE_EMBLEM = id("wine_emblem");

	private WorldPropTextures() {}

	private static Identifier id(String name) {
		return Identifier.fromNamespaceAndPath(NeonMusicClient.MOD_ID, "textures/props/" + name + ".png");
	}

	public static void ensureInitialized() {
		// Native mod resources — loaded automatically by Minecraft TextureManager.
	}
}
