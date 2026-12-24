package com.neonmusic;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.neonmusic.api.YandexAuthService;
import com.neonmusic.api.YandexMusicApi;
import com.neonmusic.audio.MusicPlayerController;
import com.neonmusic.audio.WorldVibeDetector;
import com.neonmusic.config.ListeningHistoryStore;
import com.neonmusic.config.NeonMusicConfig;
import com.neonmusic.lyrics.CustomTrackThemeStore;
import com.neonmusic.lyrics.SpecialTrackTheme;
import com.neonmusic.lyrics.WorldLyricsManager;
import com.neonmusic.mc.CoverTextureManager;
import com.neonmusic.mc.compat.McCompat;
import com.neonmusic.mc.render.MusicHudRenderer;
import com.neonmusic.mc.render.OverheadPlayerRenderer;
import com.neonmusic.mc.render.RetinaUiAssets;
import com.neonmusic.mc.render.UiRenderHelper;
import com.neonmusic.mc.render.WorldLyricsRenderer;
import com.neonmusic.mc.render.WorldSpectrumVisualizer;
import com.neonmusic.mc.screen.HudEditorScreen;
import com.neonmusic.mc.screen.MusicBrowserScreen;
import com.neonmusic.mc.screen.YandexLoginScreen;
import com.neonmusic.net.MusicPresenceManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;

/**
 * Main Fabric client entrypoint for NeonMusic (Minecraft 26.4).
 */
public class NeonMusicClient implements ClientModInitializer {
	public static final String MOD_ID = "neonmusic";
	public static final Logger LOGGER = LoggerFactory.getLogger("NeonMusic");

	private static NeonMusicClient instance;

	private NeonMusicConfig config;
	private MusicPlayerController controller;
	private YandexAuthService authService;
	private CoverTextureManager covers;
	private MusicHudRenderer hudRenderer;
	private CustomTrackThemeStore customThemes;
	private WorldLyricsManager lyricsManager;
	private WorldLyricsRenderer lyricsRenderer;
	private MusicPresenceManager presenceManager;
	private OverheadPlayerRenderer overheadRenderer;

	private KeyMapping keyOpenHub;
	private KeyMapping keyPlayPause;
	private KeyMapping keyNext;
	private KeyMapping keyPrev;
	private KeyMapping keyLike;
	private KeyMapping keyToggle3d;
	private KeyMapping keyHudEditor;
	private KeyMapping keyVolUp;
	private KeyMapping keyVolDown;

	private boolean loginMessageSentThisSession = false;
	private int pendingLoginPromptTicks = -1;
	private int vanillaMusicDuckCooldown = 0;
	private boolean autoPausedByGameMenu = false;

	public static NeonMusicClient getInstance() {
		return instance;
	}

	@Override
	public void onInitializeClient() {
		instance = this;
		LOGGER.info("Initializing NeonMusic for Minecraft 26.4...");

		var configDir = FabricLoader.getInstance().getConfigDir();
		this.config = NeonMusicConfig.load(configDir);
		this.controller = new MusicPlayerController(config);
		this.covers = new CoverTextureManager(controller.api(), configDir);
		this.hudRenderer = new MusicHudRenderer(controller, covers);
		this.customThemes = new CustomTrackThemeStore(configDir);
		this.lyricsManager = new WorldLyricsManager(controller, covers, customThemes);
		this.hudRenderer.setActiveThemeSupplier(lyricsManager::getActiveTheme);
		this.hudRenderer.setActiveCustomThemeSupplier(lyricsManager::getActiveCustomTheme);
		this.lyricsRenderer = new WorldLyricsRenderer(controller, lyricsManager);
		this.presenceManager = new MusicPresenceManager(controller, lyricsManager);
		this.overheadRenderer = new OverheadPlayerRenderer(controller, covers, presenceManager);

		this.authService = new YandexAuthService(
			token -> controller.connectWithToken(token, true),
			state -> {}
		);

		controller.addToastListener(msg -> hudRenderer.showToast(msg, 3600L));
		controller.addTrackListener(track -> {
			lyricsManager.onTrackChanged(track);
			if (track != null) {
				String url = track.coverUrl(200);
				if (url != null) covers.getOrLoad(url);
				if (config.notifyOnTrackChange) {
					hudRenderer.showTrackBanner(track);
				}
			}
		});

		registerKeyMappings();
		registerHudAndWorldRenderers();
		registerCommands();
		registerLifecycleHooks();

		// Auto-connect if the user already signed in previously
		if (controller.api().hasToken()) {
			controller.initializeWithSavedToken();
		}
	}

	private void registerKeyMappings() {
		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "keys"));

		keyOpenHub = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.neonmusic.open_hub", InputConstants.Type.KEYBOARD, InputConstants.KEY_M, category));
		keyPlayPause = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.neonmusic.play_pause", InputConstants.Type.KEYBOARD, InputConstants.KEY_K, category));
		keyNext = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.neonmusic.next", InputConstants.Type.KEYBOARD, InputConstants.KEY_RBRACKET, category));
		keyPrev = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.neonmusic.prev", InputConstants.Type.KEYBOARD, InputConstants.KEY_LBRACKET, category));
		keyLike = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.neonmusic.like", InputConstants.Type.KEYBOARD, InputConstants.KEY_L, category));
		keyToggle3d = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.neonmusic.toggle_3d", InputConstants.Type.KEYBOARD, InputConstants.KEY_O, category));
		keyHudEditor = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.neonmusic.hud_editor", InputConstants.Type.KEYBOARD, InputConstants.KEY_H, category));
		keyVolUp = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.neonmusic.vol_up", InputConstants.Type.KEYBOARD, InputConstants.KEY_EQUALS, category));
		keyVolDown = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.neonmusic.vol_down", InputConstants.Type.KEYBOARD, InputConstants.KEY_MINUS, category));
	}

	private void registerHudAndWorldRenderers() {
		// Customizable Yandex Music HUD overlay (via version-isolated McCompat)
		McCompat.registerHudAfterChat("player_hud", hudRenderer::renderHudOverlay);

		// True 3D Volumetric World-Space Lyrics + 3D Spectrum Ring + Multiplayer Overhead Players (v1.3.0)
		McCompat.registerWorldSubmitCollector(ctx -> {
			WorldSpectrumVisualizer.collectSpectrumRing(ctx, controller, covers);
			overheadRenderer.collectOverheadPlayers(ctx);
			lyricsRenderer.collectWorldLyrics(ctx);
		});

		// Interactive HUD hover controls + mouse-wheel volume when Chat (T) is open!
		ScreenEvents.AFTER_INIT.register((client, screen, sw, sh) -> {
			if (screen instanceof ChatScreen) {
				ScreenEvents.afterExtract(screen).register((s, g) -> hudRenderer.renderInteractiveChatControls(g));
				ScreenMouseEvents.allowMouseClick(screen).register((s, ev) ->
					!hudRenderer.handleChatHudClick(ev, s.width, s.height, this::openMainUi));
				ScreenMouseEvents.allowMouseScroll(screen).register((s, mx, my, sx, sy) ->
					!hudRenderer.handleChatHudScroll(mx, my, sy, s.width, s.height));
			}
		});
	}

	private void registerCommands() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			var root = buildCommandNode("neonmusic");
			var alias = buildCommandNode("nm");
			dispatcher.register(root);
			dispatcher.register(alias);
		});
	}

	private com.mojang.brigadier.builder.LiteralArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> buildCommandNode(String name) {
		return ClientCommands.literal(name)
			.executes(ctx -> {
				openMainUi();
				return 1;
			})
			.then(ClientCommands.literal("login").executes(ctx -> {
				openLoginScreen();
				return 1;
			}))
			.then(ClientCommands.literal("hud").executes(ctx -> {
				openHudEditor();
				return 1;
			}))
			.then(ClientCommands.literal("wave").executes(ctx -> {
				if (controller.isLoggedIn()) {
					controller.startMyWave("user:onyourwave", "Моя волна");
				} else {
					openLoginScreen();
				}
				return 1;
			}))
			.then(ClientCommands.literal("radio").executes(ctx -> {
				if (controller.isLoggedIn()) {
					controller.startTrackWave(controller.getCurrentTrack());
				} else {
					openLoginScreen();
				}
				return 1;
			}))
			.then(ClientCommands.literal("pause").executes(ctx -> {
				controller.togglePlayPause();
				return 1;
			}))
			.then(ClientCommands.literal("next").executes(ctx -> {
				controller.nextTrack();
				return 1;
			}))
			.then(ClientCommands.literal("prev").executes(ctx -> {
				controller.previousTrack();
				return 1;
			}))
			.then(ClientCommands.literal("like").executes(ctx -> {
				controller.toggleLikeCurrentTrack();
				hudRenderer.showToast("Лайк обновлён", 1800L);
				return 1;
			}))
			.then(ClientCommands.literal("dislike").executes(ctx -> {
				controller.dislikeCurrentWaveTrack();
				return 1;
			}))
			.then(ClientCommands.literal("share").executes(ctx -> {
				var cur = controller.getCurrentTrack();
				if (cur == null) {
					hudRenderer.showToast("Нет активного трека", 1800L);
					return 1;
				}
				String url = cur.shareUrl();
				McCompat.setClipboard(url);
				hudRenderer.showToast("Скопировано: " + cur.title(), 2400L);
				return 1;
			}))
			.then(ClientCommands.literal("mute").executes(ctx -> {
				boolean nowMuted = controller.toggleMute();
				hudRenderer.showVolumeOsd(controller.audio().getVolume());
				hudRenderer.showToast(nowMuted ? "Звук выключен (Mute)" : "Звук включён: " + Math.round(controller.audio().getVolume() * 100) + "%", 1800L);
				return 1;
			}))
			.then(ClientCommands.literal("now").executes(ctx -> {
				sendNowPlayingCardToChat();
				return 1;
			}))
			.then(ClientCommands.literal("np").executes(ctx -> {
				sendNowPlayingCardToChat();
				return 1;
			}))
			.then(ClientCommands.literal("quote").executes(ctx -> {
				sendCurrentLyricQuote();
				return 1;
			}))
			.then(ClientCommands.literal("worldvibe").executes(ctx -> {
				triggerWorldDjWave();
				return 1;
			}))
			.then(ClientCommands.literal("dj").executes(ctx -> {
				triggerWorldDjWave();
				return 1;
			}))
			.then(buildStatsCommandNode())
			.then(ClientCommands.literal("lyrics").executes(ctx -> {
				config.lyrics3dEnabled = !config.lyrics3dEnabled;
				config.save();
				hudRenderer.showToast("3D-текст песен: " + (config.lyrics3dEnabled ? "ВКЛ" : "ВЫКЛ"), 2200L);
				return 1;
			}))
			.then(ClientCommands.literal("test3d").executes(ctx -> {
				lyricsManager.spawnTestPhrase();
				return 1;
			}))
			.then(buildPreviewCommandNode())
			.then(buildThemeStudioCommandNode())
			.then(buildOverheadCommandNode())
			.then(buildListenCommandNode("listen"))
			.then(buildListenCommandNode("sync"))
			.then(ClientCommands.literal("vol")
				.then(ClientCommands.argument("percent", IntegerArgumentType.integer(0, 100)).executes(ctx -> {
					int pct = IntegerArgumentType.getInteger(ctx, "percent");
					controller.setVolume(pct / 100.0f);
					config.save();
					hudRenderer.showVolumeOsd(controller.audio().getVolume());
					return 1;
				}))
			)
			.then(ClientCommands.literal("bass")
				.then(ClientCommands.argument("percent", IntegerArgumentType.integer(0, 100)).executes(ctx -> {
					int pct = IntegerArgumentType.getInteger(ctx, "percent");
					controller.setBassBoost(pct / 100.0f);
					config.save();
					hudRenderer.showToast("Bass Boost: " + pct + "%", 2200L);
					return 1;
				}))
			)
			.then(ClientCommands.literal("eq").executes(ctx -> {
				NeonMusicConfig.EqPreset next = config.eqPreset.next();
				controller.applyEqPreset(next);
				config.save();
				hudRenderer.showToast("Эквалайзер: " + next.label(), 2200L);
				return 1;
			}))
			.then(buildSpeedCommandNode())
			.then(buildReverbCommandNode())
			.then(ClientCommands.literal("8d").executes(ctx -> {
				boolean next = !config.audio8dMode;
				controller.setSpatial8d(next);
				config.save();
				hudRenderer.showToast("8D-звук вокруг головы: " + (next ? "ВКЛ" : "ВЫКЛ"), 2200L);
				return 1;
			}))
			.then(ClientCommands.literal("slowedreverb").executes(ctx -> {
				boolean on = controller.toggleSlowedReverbCombo();
				config.save();
				hudRenderer.showToast(on ? "Включён вайб: Slowed (0.82x) + Reverb!" : "Slowed + Reverb выключен", 2400L);
				return 1;
			}))
			.then(ClientCommands.literal("sr").executes(ctx -> {
				boolean on = controller.toggleSlowedReverbCombo();
				config.save();
				hudRenderer.showToast(on ? "Включён вайб: Slowed (0.82x) + Reverb!" : "Slowed + Reverb выключен", 2400L);
				return 1;
			}))
			.then(ClientCommands.literal("normalize").executes(ctx -> {
				boolean next = !config.audioAutoNormalize;
				controller.setAutoNormalize(next);
				config.save();
				hudRenderer.showToast("Авто-выравнивание громкости (AGC): " + (next ? "ВКЛ" : "ВЫКЛ"), 2200L);
				return 1;
			}))
			.then(ClientCommands.literal("agc").executes(ctx -> {
				boolean next = !config.audioAutoNormalize;
				controller.setAutoNormalize(next);
				config.save();
				hudRenderer.showToast("Авто-выравнивание громкости (AGC): " + (next ? "ВКЛ" : "ВЫКЛ"), 2200L);
				return 1;
			}))
			.then(buildAbLoopCommandNode())
			.then(buildRingCommandNode())
			.then(ClientCommands.literal("sleep")
				.then(ClientCommands.argument("minutes", IntegerArgumentType.integer(0, 240)).executes(ctx -> {
					int min = IntegerArgumentType.getInteger(ctx, "minutes");
					controller.setSleepTimerMinutes(min);
					return 1;
				}))
			)
			.then(ClientCommands.literal("seek")
				.then(ClientCommands.argument("seconds", IntegerArgumentType.integer(0, 7200)).executes(ctx -> {
					int sec = IntegerArgumentType.getInteger(ctx, "seconds");
					controller.seekToMs(sec * 1000L);
					hudRenderer.showToast("Перемотка: " + UiRenderHelper.formatTime(sec * 1000L), 1800L);
					return 1;
				}))
			)
			.then(ClientCommands.literal("offset")
				.then(ClientCommands.argument("ms", IntegerArgumentType.integer(-500, 600)).executes(ctx -> {
					int ms = IntegerArgumentType.getInteger(ctx, "ms");
					config.lyrics3dOffsetMs = ms;
					config.save();
					hudRenderer.showToast("Глобальный сдвиг 3D-текста: " + (ms >= 0 ? "+" : "") + ms + " мс", 2200L);
					return 1;
				}))
			)
			.then(ClientCommands.literal("trackoffset")
				.then(ClientCommands.argument("ms", IntegerArgumentType.integer(-1500, 1500)).executes(ctx -> {
					var cur = controller.getCurrentTrack();
					if (cur == null) {
						hudRenderer.showToast("Нет активного трека", 1800L);
						return 1;
					}
					int ms = IntegerArgumentType.getInteger(ctx, "ms");
					config.setTrackOffsetMs(cur.id(), ms);
					hudRenderer.showToast("Сдвиг для «" + cur.title() + "»: " + (ms == 0 ? "сброшен" : ((ms > 0 ? "+" : "") + ms + " мс")), 2600L);
					return 1;
				}))
			)
			.then(ClientCommands.literal("play")
				.executes(ctx -> {
					controller.togglePlayPause();
					return 1;
				})
				.then(ClientCommands.argument("query", StringArgumentType.greedyString()).executes(ctx -> {
					String query = StringArgumentType.getString(ctx, "query");
					if (!controller.isLoggedIn()) {
						hudRenderer.showToast("Сначала войдите в Яндекс Музыку ([M])", 2800L);
						return 1;
					}
					hudRenderer.showToast("Ищем: " + query + "...", 2000L);
					config.recordSearchQuery(query);
					controller.searchTracksAsync(query, results -> {
						if (results != null && !results.isEmpty()) {
							controller.playTrackList(results, 0, "Поиск: " + query);
						} else {
							hudRenderer.showToast("Ничего не найдено: " + query, 2800L);
						}
					});
					return 1;
				}))
			);
	}

	private com.mojang.brigadier.builder.LiteralArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> buildStatsCommandNode() {
		return ClientCommands.literal("stats")
			.executes(ctx -> {
				sendListeningStatsToChat();
				return 1;
			})
			.then(ClientCommands.literal("play").executes(ctx -> {
				var tops = controller.getTopTracks(24);
				if (tops.isEmpty()) {
					hudRenderer.showToast("Топ-хиты пока пусты — послушайте несколько треков!", 2400L);
				} else {
					controller.playTrackList(tops, 0, "Мои Топ-хиты");
					hudRenderer.showToast("Включены ваши Топ-хиты (" + tops.size() + ")", 2200L);
				}
				return 1;
			}))
			.then(ClientCommands.literal("reset").executes(ctx -> {
				controller.clearAllListeningStats();
				hudRenderer.showToast("Статистика прослушиваний сброшена", 2200L);
				return 1;
			}));
	}

	private com.mojang.brigadier.builder.LiteralArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> buildAbLoopCommandNode() {
		return ClientCommands.literal("loop")
			.executes(ctx -> {
				if (controller.audio().isLoopActive()) {
					controller.clearAbLoop();
					hudRenderer.showToast("Петля A–B отключена", 1800L);
				} else if (controller.audio().getLoopStartMs() < 0L) {
					if (controller.markAbLoopStart()) {
						hudRenderer.showToast("Точка A: " + UiRenderHelper.formatTime(controller.audio().getLoopStartMs()) + " — введите /nm loop для точки B", 2600L);
					} else {
						hudRenderer.showToast("Сначала включите трек", 1800L);
					}
				} else {
					if (controller.markAbLoopEnd()) {
						hudRenderer.showToast("Петля A–B активна: "
							+ UiRenderHelper.formatTime(controller.audio().getLoopStartMs()) + " – "
							+ UiRenderHelper.formatTime(controller.audio().getLoopEndMs()), 2600L);
					} else {
						hudRenderer.showToast("Подождите хотя бы 1 секунду после точки A", 2200L);
					}
				}
				return 1;
			})
			.then(ClientCommands.literal("a").executes(ctx -> {
				if (controller.markAbLoopStart()) {
					hudRenderer.showToast("Точка A установлена: " + UiRenderHelper.formatTime(controller.audio().getLoopStartMs()), 2200L);
				} else {
					hudRenderer.showToast("Сначала включите трек", 1800L);
				}
				return 1;
			}))
			.then(ClientCommands.literal("b").executes(ctx -> {
				if (controller.markAbLoopEnd()) {
					hudRenderer.showToast("Петля A–B активна: "
						+ UiRenderHelper.formatTime(controller.audio().getLoopStartMs()) + " – "
						+ UiRenderHelper.formatTime(controller.audio().getLoopEndMs()), 2600L);
				} else {
					hudRenderer.showToast("Сначала поставьте точку A (/nm loop a) минимум за 1 сек до B", 2400L);
				}
				return 1;
			}))
			.then(ClientCommands.literal("clear").executes(ctx -> {
				controller.clearAbLoop();
				hudRenderer.showToast("Петля A–B отключена", 1800L);
				return 1;
			}))
			.then(ClientCommands.literal("off").executes(ctx -> {
				controller.clearAbLoop();
				hudRenderer.showToast("Петля A–B отключена", 1800L);
				return 1;
			}));
	}

	private com.mojang.brigadier.builder.LiteralArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> buildRingCommandNode() {
		var node = ClientCommands.literal("ring").executes(ctx -> {
			config.world3dSpectrumRing = !config.world3dSpectrumRing;
			config.save();
			hudRenderer.showToast("3D-визуализатор (" + config.world3dSpectrumStyle.label() + "): "
				+ (config.world3dSpectrumRing ? "ВКЛ" : "ВЫКЛ"), 2200L);
			return 1;
		});
		for (NeonMusicConfig.WorldSpectrumStyle style : NeonMusicConfig.WorldSpectrumStyle.values()) {
			node.then(ClientCommands.literal(style.cmdKey()).executes(ctx -> {
				config.world3dSpectrumStyle = style;
				config.world3dSpectrumRing = true;
				config.save();
				hudRenderer.showToast("3D-визуализатор: " + style.label(), 2200L);
				return 1;
			}));
		}
		return node;
	}

	private com.mojang.brigadier.builder.LiteralArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> buildReverbCommandNode() {
		var node = ClientCommands.literal("reverb").executes(ctx -> {
			NeonMusicConfig.ReverbPreset next = config.reverbPreset.next();
			controller.applyReverbPreset(next);
			config.save();
			hudRenderer.showToast("Реверберация: " + next.label(), 2200L);
			return 1;
		});
		for (NeonMusicConfig.ReverbPreset p : NeonMusicConfig.ReverbPreset.values()) {
			node.then(ClientCommands.literal(p.cmdKey()).executes(ctx -> {
				controller.applyReverbPreset(p);
				config.save();
				hudRenderer.showToast("Реверберация: " + p.label(), 2200L);
				return 1;
			}));
		}
		return node;
	}

	private com.mojang.brigadier.builder.LiteralArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> buildSpeedCommandNode() {
		var node = ClientCommands.literal("speed").executes(ctx -> {
			NeonMusicConfig.SpeedMode next = config.speedMode.next();
			controller.applySpeedMode(next);
			config.save();
			hudRenderer.showToast("Скорость: " + next.label(), 2200L);
			return 1;
		});
		for (NeonMusicConfig.SpeedMode m : NeonMusicConfig.SpeedMode.values()) {
			node.then(ClientCommands.literal(m.cmdKey()).executes(ctx -> {
				controller.applySpeedMode(m);
				config.save();
				hudRenderer.showToast("Скорость: " + m.label(), 2200L);
				return 1;
			}));
		}
		return node;
	}

	private com.mojang.brigadier.builder.LiteralArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> buildPreviewCommandNode() {
		var node = ClientCommands.literal("preview");
		for (SpecialTrackTheme theme : SpecialTrackTheme.allSpecial()) {
			node.then(ClientCommands.literal(theme.previewKey()).executes(ctx -> {
				lyricsManager.spawnThemePreview(theme);
				hudRenderer.showToast("Превью " + theme.displayBadge(), 3000L);
				return 1;
			}));
		}
		return node;
	}

	private com.mojang.brigadier.builder.LiteralArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> buildThemeStudioCommandNode() {
		var node = ClientCommands.literal("theme")
			.then(ClientCommands.literal("clear").executes(ctx -> {
				var cur = controller.getCurrentTrack();
				if (cur == null) { hudRenderer.showToast("Нет активного трека", 1800L); return 1; }
				customThemes.removeForTrack(cur.id());
				hudRenderer.showToast("3D-тема трека сброшена", 2200L);
				return 1;
			}))
			.then(ClientCommands.literal("custom")
				.then(ClientCommands.argument("anim", StringArgumentType.word())
					.then(ClientCommands.argument("prop", StringArgumentType.word())
						.then(ClientCommands.argument("atmo", StringArgumentType.word()).executes(ctx -> {
							var cur = controller.getCurrentTrack();
							if (cur == null) { hudRenderer.showToast("Нет активного трека", 1800L); return 1; }
							String anim = StringArgumentType.getString(ctx, "anim").toUpperCase(java.util.Locale.ROOT);
							String prop = StringArgumentType.getString(ctx, "prop").toUpperCase(java.util.Locale.ROOT);
							String atmo = StringArgumentType.getString(ctx, "atmo").toUpperCase(java.util.Locale.ROOT);
							var entry = new CustomTrackThemeStore.CustomThemeEntry(
								"Кастом", anim, prop, SpecialTrackTheme.StageEffect.NONE.name(), atmo,
								0, 0, true, false
							);
							customThemes.putForTrack(cur.id(), entry);
							hudRenderer.showToast("Своя 3D-тема сохранена для «" + cur.title() + "»", 2800L);
							lyricsManager.spawnTestPhrase();
							return 1;
						})))));
		for (CustomTrackThemeStore.StudioPreset preset : CustomTrackThemeStore.StudioPreset.values()) {
			node.then(ClientCommands.literal(preset.key()).executes(ctx -> {
				var cur = controller.getCurrentTrack();
				if (cur == null) { hudRenderer.showToast("Нет активного трека", 1800L); return 1; }
				customThemes.putForTrack(cur.id(), preset.toEntry());
				hudRenderer.showToast("«" + cur.title() + "» → " + preset.label(), 2800L);
				lyricsManager.spawnTestPhrase();
				return 1;
			}));
		}
		return node;
	}

	private com.mojang.brigadier.builder.LiteralArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> buildOverheadCommandNode() {
		return ClientCommands.literal("overhead")
			.executes(ctx -> {
				config.overheadEnabled = !config.overheadEnabled;
				config.save();
				hudRenderer.showToast("Плееры над головами: " + (config.overheadEnabled ? "ВКЛ" : "ВЫКЛ"), 2200L);
				return 1;
			})
			.then(ClientCommands.literal("share").executes(ctx -> {
				config.overheadShareMyMusic = !config.overheadShareMyMusic;
				config.save();
				hudRenderer.showToast("Показывать мой трек другим: " + (config.overheadShareMyMusic ? "ВКЛ" : "ВЫКЛ"), 2200L);
				return 1;
			}))
			.then(ClientCommands.literal("self").executes(ctx -> {
				config.overheadShowSelf = !config.overheadShowSelf;
				config.save();
				hudRenderer.showToast("Плеер над собой (F5): " + (config.overheadShowSelf ? "ВКЛ" : "ВЫКЛ"), 2200L);
				return 1;
			}))
			.then(ClientCommands.literal("status").executes(ctx -> {
				sendOverheadStatusToChat();
				return 1;
			}))
			.then(ClientCommands.literal("demo").executes(ctx -> {
				overheadRenderer.triggerDemoPreview(Minecraft.getInstance());
				hudRenderer.showToast("Демо 3D-плеера над головой перед вами (15 сек)!", 2800L);
				return 1;
			}));
	}

	private com.mojang.brigadier.builder.LiteralArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> buildListenCommandNode(String literal) {
		return ClientCommands.literal(literal)
			.executes(ctx -> {
				Minecraft mc = Minecraft.getInstance();
				var selfId = (mc != null && mc.player != null) ? mc.player.getUUID() : null;
				var selfName = (mc != null && mc.player != null) ? mc.player.getName().getString() : "";
				presenceManager.listenAlongWithFirstNearbyPlayer(selfId, selfName);
				return 1;
			})
			.then(ClientCommands.argument("player", StringArgumentType.word())
				.suggests((ctx, builder) -> {
					Minecraft mc = Minecraft.getInstance();
					var selfId = (mc != null && mc.player != null) ? mc.player.getUUID() : null;
					var selfName = (mc != null && mc.player != null) ? mc.player.getName().getString() : "";
					for (var r : presenceManager.getActiveRemotePlayers(selfId, selfName)) {
						if (!r.payload().name().isBlank()) {
							builder.suggest(r.payload().name());
						}
					}
					return builder.buildFuture();
				})
				.executes(ctx -> {
					String target = StringArgumentType.getString(ctx, "player");
					presenceManager.listenAlongWithPlayer(target);
					return 1;
				}));
	}

	private void registerLifecycleHooks() {
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			lyricsManager.clear();
			presenceManager.onJoinWorld(client);
			if (!controller.api().hasToken() && !loginMessageSentThisSession) {
				// Start device flow + local portal right away so the chat link is live immediately!
				authService.startDeviceFlow();
				pendingLoginPromptTicks = 35; // Wait ~1.75s after join so chat message appears cleanly
			}
		});

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			presenceManager.onDisconnectWorld(client);
			lyricsManager.clear();
			if (config.pauseOnDisconnect && controller.audio().isPlaying()) {
				controller.audio().pause();
			}
			autoPausedByGameMenu = false;
		});

		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			if (mc == null) return;

			// Handle delayed first-join Yandex login link in chat
			if (pendingLoginPromptTicks > 0) {
				pendingLoginPromptTicks--;
				if (pendingLoginPromptTicks == 0) {
					sendFirstJoinLoginLink(mc);
				}
			}

			// Keybind actions
			while (keyOpenHub.consumeClick()) {
				openMainUi();
			}
			while (keyPlayPause.consumeClick()) {
				controller.togglePlayPause();
			}
			while (keyNext.consumeClick()) {
				controller.nextTrack();
			}
			while (keyPrev.consumeClick()) {
				controller.previousTrack();
			}
			while (keyLike.consumeClick()) {
				controller.toggleLikeCurrentTrack();
				if (controller.getCurrentTrack() != null) {
					boolean liked = controller.isTrackLiked(controller.getCurrentTrack());
					hudRenderer.showToast(liked ? "Добавлено в «Мне нравится»" : "Удалено из «Мне нравится»", 2000L);
				}
			}
			while (keyToggle3d.consumeClick()) {
				config.lyrics3dEnabled = !config.lyrics3dEnabled;
				config.save();
				hudRenderer.showToast("Объёмный 3D-текст: " + (config.lyrics3dEnabled ? "ВКЛ" : "ВЫКЛ"), 2200L);
			}
			while (keyHudEditor.consumeClick()) {
				openHudEditor();
			}
			while (keyVolUp.consumeClick()) {
				adjustVolumeStep(0.05f);
			}
			while (keyVolDown.consumeClick()) {
				adjustVolumeStep(-0.05f);
			}

			// Optional auto-pause when game is paused with ESC
			if (config.pauseOnGamePause) {
				boolean pausedMenu = mc.isPaused();
				if (pausedMenu && controller.audio().isPlaying()) {
					controller.audio().pause();
					autoPausedByGameMenu = true;
				} else if (!pausedMenu && autoPausedByGameMenu && controller.audio().isPaused()) {
					controller.audio().resume();
					autoPausedByGameMenu = false;
				}
			} else {
				autoPausedByGameMenu = false;
			}

			// Silence vanilla Minecraft background music while Yandex Music is playing
			if (config.duckMinecraftMusic && controller.audio().isPlaying()) {
				if (vanillaMusicDuckCooldown <= 0) {
					McCompat.stopVanillaMusic();
					vanillaMusicDuckCooldown = 40;
				} else {
					vanillaMusicDuckCooldown--;
				}
			}

			// Auto-reconnect gracefully if Minecraft launched offline or Wi-Fi briefly dropped
			controller.tickAutoReconnect();
			controller.tickSleepTimer();
			controller.tickListeningStats();

			// Update smoothed movement, client-only track atmosphere visuals & multiplayer overhead presence
			lyricsManager.tickMotionAndAtmosphere(mc);
			presenceManager.tick(mc);
		});

		ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
			config.save();
			presenceManager.shutdown();
			authService.shutdown();
			controller.shutdown();
			covers.close();
			RetinaUiAssets.closeAll();
		});
	}

	private void sendFirstJoinLoginLink(Minecraft mc) {
		if (mc.player == null || controller.isLoggedIn()) return;
		loginMessageSentThisSession = true;

		String portalUrl = authService.getLocalPortalUrl();
		URI portalUri;
		try {
			portalUri = URI.create(portalUrl);
		} catch (Exception e) {
			portalUri = URI.create("https://ya.ru/device");
		}

		MutableComponent header = Component.literal("NeonMusic — Яндекс Музыка")
			.setStyle(Style.EMPTY.withColor(UiRenderHelper.YM_YELLOW & 0xFFFFFF).withBold(true));
		MutableComponent desc = Component.literal("\nВойдите в Яндекс, чтобы включить «Мою волну», плейлисты и объёмные 3D-тексты песен:\n")
			.setStyle(Style.EMPTY.withColor(0xE0E0EA));

		MutableComponent webLink = Component.literal("[Войти через ссылку Яндекса]")
			.setStyle(Style.EMPTY
				.withColor(UiRenderHelper.YM_YELLOW & 0xFFFFFF)
				.withBold(true)
				.withUnderlined(true)
				.withClickEvent(new ClickEvent.OpenUrl(portalUri))
				.withHoverEvent(new HoverEvent.ShowText(Component.literal("Открыть страницу входа: " + portalUrl))));

		MutableComponent inGameBtn = Component.literal("  [Окно входа]")
			.setStyle(Style.EMPTY
				.withColor(0x5EE7FF)
				.withClickEvent(new ClickEvent.RunCommand("/neonmusic login"))
				.withHoverEvent(new HoverEvent.ShowText(Component.literal("Открыть экран авторизации прямо в Minecraft"))));

		MutableComponent hudBtn = Component.literal("  [Настроить HUD]")
			.setStyle(Style.EMPTY
				.withColor(0xB9B9D4)
				.withClickEvent(new ClickEvent.RunCommand("/neonmusic hud"))
				.withHoverEvent(new HoverEvent.ShowText(Component.literal("Настроить размер и положение плеера"))));

		McCompat.sendClientChat(header.append(desc).append(webLink).append(inGameBtn).append(hudBtn));
		hudRenderer.showToast("Войдите в Яндекс Музыку — ссылка в чате или нажмите [M]", 6500L);
	}

	public void triggerWorldDjWave() {
		if (!controller.isLoggedIn()) {
			openLoginScreen();
			return;
		}
		var vibe = WorldVibeDetector.resolveVibe(McCompat.captureWorldContext());
		controller.startMyWave(vibe.station(), vibe.displayName());
		hudRenderer.showToast("Мировой DJ: " + vibe.displayName(), 2600L);
	}

	public void sendCurrentLyricQuote() {
		var cur = controller.getCurrentTrack();
		if (cur == null) {
			hudRenderer.showToast("Сейчас ничего не играет", 1800L);
			return;
		}
		String line = "";
		var lyr = controller.getCurrentLyrics();
		if (lyr != null && !lyr.isEmpty() && YandexMusicApi.stripAlbumId(cur.id()).equals(lyr.trackId())) {
			long syncPos = controller.audio().getPositionMs() + config.getEffectiveLyricOffsetMs(cur.id());
			int idx = lyr.findActiveLineIndex(syncPos);
			if (idx >= 0 && idx < lyr.lines().size()) {
				line = lyr.lines().get(idx).text();
			} else if (!lyr.lines().isEmpty()) {
				line = lyr.lines().get(0).text();
			}
		}
		String formatted = WorldVibeDetector.formatLyricQuote(line, cur);
		McCompat.setClipboard(formatted);
		hudRenderer.showToast(line.isBlank() ? "Трек скопирован в буфер!" : "Цитата скопирована в буфер!", 2200L);

		URI shareUri;
		try {
			shareUri = URI.create(cur.shareUrl());
		} catch (Exception e) {
			shareUri = URI.create("https://music.yandex.ru");
		}
		MutableComponent msg = Component.literal("♪ Цитата из трека:\n")
			.setStyle(Style.EMPTY.withColor(UiRenderHelper.YM_YELLOW & 0xFFFFFF).withBold(true))
			.append(Component.literal(formatted + "\n")
				.setStyle(Style.EMPTY.withColor(0xF5F5F7).withBold(false)))
			.append(Component.literal("Скопировано в буфер!  ")
				.setStyle(Style.EMPTY.withColor(0x39D98A)))
			.append(Component.literal("[Открыть в Яндексе]")
				.setStyle(Style.EMPTY.withColor(UiRenderHelper.YM_YELLOW & 0xFFFFFF).withUnderlined(true)
					.withClickEvent(new ClickEvent.OpenUrl(shareUri))
					.withHoverEvent(new HoverEvent.ShowText(Component.literal(cur.shareUrl())))));
		McCompat.sendClientChat(msg);
	}

	private void sendListeningStatsToChat() {
		long plays = controller.getTotalPlays();
		String dur = ListeningHistoryStore.formatListeningDuration(controller.getTotalListeningSeconds());
		var topArtist = controller.getTopArtist();
		var topTracks = controller.getTopTracks(5);

		MutableComponent msg = Component.literal("♪ Ваша статистика NeonMusic\n")
			.setStyle(Style.EMPTY.withColor(UiRenderHelper.YM_YELLOW & 0xFFFFFF).withBold(true))
			.append(Component.literal("Прослушано треков: " + plays + "  •  Время с музыкой: " + dur + "\n")
				.setStyle(Style.EMPTY.withColor(0xE6E6F2).withBold(false)));

		if (topArtist != null) {
			msg.append(Component.literal("Любимый артист #1: ")
					.setStyle(Style.EMPTY.withColor(0xA6A6B8)))
				.append(Component.literal(topArtist.name() + " (" + topArtist.plays() + "×)\n")
					.setStyle(Style.EMPTY.withColor(0x39D98A).withBold(true)));
		}

		if (topTracks.isEmpty()) {
			msg.append(Component.literal("Послушайте пару треков, и здесь соберётся ваш персональный Топ!\n")
				.setStyle(Style.EMPTY.withColor(0x8C8C96)));
		} else {
			msg.append(Component.literal("Ваши Топ-хиты:\n")
				.setStyle(Style.EMPTY.withColor(UiRenderHelper.YM_YELLOW & 0xFFFFFF)));
			for (int i = 0; i < topTracks.size(); i++) {
				var t = topTracks.get(i);
				int cnt = controller.getTrackPlayCount(t);
				msg.append(Component.literal(" " + (i + 1) + ". " + t.title())
						.setStyle(Style.EMPTY.withColor(0xF5F5F7).withBold(i == 0)))
					.append(Component.literal(" — " + t.artistsDisplay() + " (" + cnt + "×)\n")
						.setStyle(Style.EMPTY.withColor(0xB4B4C4).withBold(false)));
			}
			msg.append(Component.literal("[Включить мои Топ-хиты]")
				.setStyle(Style.EMPTY.withColor(UiRenderHelper.YM_YELLOW & 0xFFFFFF).withBold(true).withUnderlined(true)
					.withClickEvent(new ClickEvent.RunCommand("/nm stats play"))
					.withHoverEvent(new HoverEvent.ShowText(Component.literal("Запустить плейлист из ваших самых прослушиваемых треков")))))
				.append(Component.literal("  [Открыть хаб]")
					.setStyle(Style.EMPTY.withColor(0x5EE7FF)
						.withClickEvent(new ClickEvent.RunCommand("/nm"))
						.withHoverEvent(new HoverEvent.ShowText(Component.literal("Открыть вкладку «Недавние / Топ-хиты»")))));
		}
		McCompat.sendClientChat(msg);
	}

	private void sendNowPlayingCardToChat() {
		var cur = controller.getCurrentTrack();
		if (cur == null) {
			hudRenderer.showToast("Сейчас ничего не играет", 1800L);
			return;
		}
		long pos = controller.audio().getPositionMs();
		long dur = Math.max(1L, cur.durationMs());
		int liveBpm = controller.audio().getEstimatedBpm();
		String timeStr = UiRenderHelper.formatTime(pos) + " / " + UiRenderHelper.formatTime(dur)
			+ (liveBpm > 0 ? (" • " + liveBpm + " BPM") : "");

		String themeBadge = "";
		var custom = lyricsManager.getActiveCustomTheme();
		if (custom != null) {
			themeBadge = "  [" + custom.displayBadge() + "]";
		} else {
			SpecialTrackTheme st = SpecialTrackTheme.detect(cur);
			if (st != SpecialTrackTheme.NONE) {
				themeBadge = "  [" + st.displayBadge() + "]";
			}
		}

		URI shareUri;
		try {
			shareUri = URI.create(cur.shareUrl());
		} catch (Exception e) {
			shareUri = URI.create("https://music.yandex.ru");
		}

		MutableComponent card = Component.literal("♪ Сейчас играет: ")
			.setStyle(Style.EMPTY.withColor(UiRenderHelper.YM_YELLOW & 0xFFFFFF).withBold(true))
			.append(Component.literal(cur.title() + " — " + cur.artistsDisplay())
				.setStyle(Style.EMPTY.withColor(0xF5F5F7).withBold(false)))
			.append(Component.literal("  (" + timeStr + ")" + themeBadge + "\n")
				.setStyle(Style.EMPTY.withColor(0xA6A6B8)))
			.append(Component.literal("[Открыть в Яндексе]")
				.setStyle(Style.EMPTY.withColor(UiRenderHelper.YM_YELLOW & 0xFFFFFF).withUnderlined(true)
					.withClickEvent(new ClickEvent.OpenUrl(shareUri))
					.withHoverEvent(new HoverEvent.ShowText(Component.literal(cur.shareUrl())))))
			.append(Component.literal("  [Скопировать]")
				.setStyle(Style.EMPTY.withColor(0x5EE7FF)
					.withClickEvent(new ClickEvent.RunCommand("/nm share"))
					.withHoverEvent(new HoverEvent.ShowText(Component.literal("Скопировать ссылку в буфер")))))
			.append(Component.literal("  [Волна по треку]")
				.setStyle(Style.EMPTY.withColor(0x39D98A)
					.withClickEvent(new ClickEvent.RunCommand("/nm radio"))
					.withHoverEvent(new HoverEvent.ShowText(Component.literal("Запустить похожие треки")))))
			.append(Component.literal("  [HUD]")
				.setStyle(Style.EMPTY.withColor(0xB9B9D4)
					.withClickEvent(new ClickEvent.RunCommand("/nm hud"))
					.withHoverEvent(new HoverEvent.ShowText(Component.literal("Открыть редактор HUD и 3D-тем")))));
		McCompat.sendClientChat(card);
	}

	public CustomTrackThemeStore getCustomThemes() {
		return customThemes;
	}

	public MusicPresenceManager getPresenceManager() {
		return presenceManager;
	}

	public void sendOverheadStatusToChat() {
		Minecraft mc = Minecraft.getInstance();
		var selfId = (mc != null && mc.player != null) ? mc.player.getUUID() : null;
		var selfName = (mc != null && mc.player != null) ? mc.player.getName().getString() : "";
		var remotes = presenceManager.getActiveRemotePlayers(selfId, selfName);

		String relay = presenceManager.isRelayConnected()
			? ("Онлайн (" + presenceManager.getConnectedBrokerLabel() + ")")
			: "подключение к MQTT...";
		String lan = presenceManager.isLanActive() ? "LAN ВКЛ" : "LAN выкл";
		MutableComponent msg = Component.literal("♪ NeonMusic Мультиплеер (плеер над головой)\n")
			.setStyle(Style.EMPTY.withColor(UiRenderHelper.YM_YELLOW & 0xFFFFFF).withBold(true))
			.append(Component.literal("Сеть: " + relay + " • " + lan + " • Игроков в мире: " + presenceManager.getWatchedPlayerCount() + "\n")
				.setStyle(Style.EMPTY.withColor(0xC8C8D6).withBold(false)));

		if (remotes.isEmpty()) {
			msg.append(Component.literal("Рядом пока нет других игроков с включённой музыкой NeonMusic.\n")
				.setStyle(Style.EMPTY.withColor(0x8C8C96)))
				.append(Component.literal("Подсказка: нажмите F5 — вы увидите свой собственный 3D-плеер над головой!")
					.setStyle(Style.EMPTY.withColor(0x5EE7FF)));
		} else {
			msg.append(Component.literal("Слушают музыку рядом (" + remotes.size() + "):\n")
				.setStyle(Style.EMPTY.withColor(0x39D98A)));
			for (var r : remotes) {
				var p = r.payload();
				String tm = UiRenderHelper.formatTime(p.estimatedPositionMs(System.currentTimeMillis()))
					+ "/" + UiRenderHelper.formatTime(p.durationMs());
				msg.append(Component.literal(" • " + p.name() + ": ")
						.setStyle(Style.EMPTY.withColor(0xF5F5F7).withBold(true)))
					.append(Component.literal(p.title() + " — " + p.artist() + " (" + tm + ") ")
						.setStyle(Style.EMPTY.withColor(0xC8C8D6).withBold(false)))
					.append(Component.literal("[Слушать вместе]\n")
						.setStyle(Style.EMPTY.withColor(UiRenderHelper.YM_YELLOW & 0xFFFFFF).withUnderlined(true)
							.withClickEvent(new ClickEvent.RunCommand("/nm listen " + p.name()))
							.withHoverEvent(new HoverEvent.ShowText(Component.literal("Включить этот же трек с текущего таймкода")))));
			}
		}
		McCompat.sendClientChat(msg);
	}

	public void openMainUi() {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null) return;
		mc.execute(() -> {
			if (!controller.isLoggedIn() && !controller.api().hasToken()) {
				McCompat.setScreen(new YandexLoginScreen(controller, authService, covers, hudRenderer, lyricsManager::spawnTestPhrase));
			} else {
				McCompat.setScreen(new MusicBrowserScreen(controller, authService, covers, hudRenderer, lyricsManager::spawnTestPhrase));
			}
		});
	}

	public void openLoginScreen() {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null) return;
		mc.execute(() -> McCompat.setScreen(new YandexLoginScreen(controller, authService, covers, hudRenderer, lyricsManager::spawnTestPhrase)));
	}

	private void adjustVolumeStep(float delta) {
		float next = Math.max(0.0f, Math.min(1.0f, Math.round((controller.audio().getVolume() + delta) * 20.0f) / 20.0f));
		controller.setVolume(next);
		config.save();
		hudRenderer.showVolumeOsd(next);
	}

	public void previewSpecialTheme(SpecialTrackTheme theme) {
		if (lyricsManager != null && theme != null) {
			lyricsManager.spawnThemePreview(theme);
		}
	}

	public void openHudEditor() {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null) return;
		mc.execute(() -> McCompat.setScreen(new HudEditorScreen(controller, hudRenderer, McCompat.currentScreen(),
			lyricsManager::spawnTestPhrase, lyricsManager::spawnThemePreview, customThemes)));
	}
}
