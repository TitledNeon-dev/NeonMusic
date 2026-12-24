package com.neonmusic.mc.compat;

import com.neonmusic.NeonMusicClient;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.function.Consumer;

/**
 * Global Update v1.2.0 — Future-Proof Minecraft Compatibility Adapter (MC 26.4).
 * Centralizes version-sensitive Mojang / Fabric API calls in one single file so
 * upgrading NeonMusic to MC 26.5, 26.6, or 27.x requires minimal localized edits!
 */
public final class McCompat {
	private McCompat() {}

	public static Identifier modId(String path) {
		return Identifier.fromNamespaceAndPath(NeonMusicClient.MOD_ID, path);
	}

	public static void setScreen(Screen screen) {
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.gui != null) {
			mc.gui.setScreen(screen);
		}
	}

	public static Screen currentScreen() {
		Minecraft mc = Minecraft.getInstance();
		return (mc != null && mc.gui != null) ? mc.gui.screen() : null;
	}

	/**
	 * Returns true ONLY when the player explicitly toggled the F3 debug screen open!
	 * NOTE: Never use mc.getDebugOverlay().showDebugScreen() in MC 26.4 — Mojang changed it to return true
	 * whenever ANY ALWAYS_ON debug entry (e.g. FPS counter) is enabled, which hides the HUD permanently.
	 */
	public static boolean isDebugOverlayVisible() {
		Minecraft mc = Minecraft.getInstance();
		return mc != null && mc.debugEntries != null && mc.debugEntries.isOverlayVisible();
	}

	public static void setClipboard(String text) {
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.keyboardHandler != null) {
			mc.keyboardHandler.setClipboard(text == null ? "" : text);
		}
	}

	public static String getClipboard() {
		Minecraft mc = Minecraft.getInstance();
		return (mc != null && mc.keyboardHandler != null) ? mc.keyboardHandler.getClipboard() : "";
	}

	public static void sendClientChat(Component message) {
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.player != null && message != null) {
			mc.player.sendSystemMessage(message);
		}
	}

	public static void stopVanillaMusic() {
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.getMusicManager() != null) {
			mc.getMusicManager().stopPlaying();
		}
	}

	public static void registerHudAfterChat(String elementPath, HudElement element) {
		HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT, modId(elementPath), element);
	}

	public static void registerWorldSubmitCollector(Consumer<LevelSubmitContext> collector) {
		LevelRenderEvents.COLLECT_SUBMITS.register(collector::accept);
	}

	public static com.neonmusic.audio.WorldVibeDetector.WorldContext captureWorldContext() {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.level == null || mc.player == null) {
			return null;
		}
		String dim = mc.level.dimension() != null ? mc.level.dimension().toString() : "overworld";
		long clockTicks = mc.level.getOverworldClockTime();
		boolean raining = mc.level.isRaining();
		boolean thundering = mc.level.isThundering();
		boolean flyingOrRiding = mc.player.isFallFlying() || mc.player.isPassenger();
		boolean underwater = mc.player.isUnderWater();
		return new com.neonmusic.audio.WorldVibeDetector.WorldContext(
			dim, clockTicks, raining, thundering, flyingOrRiding, underwater
		);
	}
}
