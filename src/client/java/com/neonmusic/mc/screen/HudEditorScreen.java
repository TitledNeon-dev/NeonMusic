package com.neonmusic.mc.screen;

import com.neonmusic.audio.MusicPlayerController;
import com.neonmusic.config.NeonMusicConfig;
import com.neonmusic.lyrics.CustomTrackThemeStore;
import com.neonmusic.lyrics.SpecialTrackTheme;
import com.neonmusic.mc.compat.McCompat;
import com.neonmusic.mc.render.MusicHudRenderer;
import com.neonmusic.mc.render.RetinaUiAssets;
import com.neonmusic.mc.render.UiRenderHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Full-featured, scrollable 3-tab Retina Studio (v2.0) for customizing:
 * 1) HUD Player (drag position, corner snap presets, style presets, scale, width, marquee, frost, Vinyl style)
 * 2) 3D Volumetric World Lyrics (1-click Rust/Snow/Nirvana preview buttons, font, timing, geometry, effects)
 * 3) Audio & General (volume, real Bass Boost 0-100%, duck vanilla music, ESC pause, reset)
 * Includes smooth scrolling, draggable scrollbar, and live hover tooltips!
 */
public class HudEditorScreen extends Screen {
	private enum DockTab { HUD, LYRICS, AUDIO, MULTIPLAYER }
	private enum DragMode { NONE, MOVE_HUD, SCALE_HUD, WIDTH_HUD, SLIDER, SCROLLBAR }

	private sealed interface ControlItem permits SliderSpec, ToggleSpec, SectionHeader, ActionRowSpec {}

	private record SectionHeader(String title) implements ControlItem {}

	private record ActionBtn(String label, String tooltip, Runnable onClick) {}

	private record ActionRowSpec(List<ActionBtn> buttons) implements ControlItem {}

	private record SliderSpec(
		String label,
		String tooltip,
		float min,
		float max,
		Supplier<Float> getter,
		Consumer<Float> setter,
		java.util.function.Function<Float, String> formatter
	) implements ControlItem {}

	private record ToggleSpec(
		String label,
		String tooltip,
		Supplier<String> valueLabel,
		Supplier<Boolean> active,
		Runnable onClick
	) implements ControlItem {}

	private final MusicPlayerController controller;
	private final MusicHudRenderer hudRenderer;
	private final Screen parent;
	private final Runnable onSpawnTestLyric;
	private final Consumer<SpecialTrackTheme> onPreviewTheme;
	private final CustomTrackThemeStore customThemes;
	private int studioPresetIdx = 0;

	private DockTab activeTab = DockTab.HUD;
	private double dockScroll = 0.0;
	private double targetDockScroll = 0.0;

	private DragMode dragMode = DragMode.NONE;
	private SliderSpec activeSlider = null;
	private int activeSliderX, activeSliderW;

	private double dragGrabOffsetX, dragGrabOffsetY;
	private double resizeStartMouseX, resizeStartMouseY;
	private float resizeStartScale, resizeStartWidth;
	private boolean snappedCenterX = false;
	private boolean snappedCenterY = false;

	private int dockX, dockY, dockW, dockH;
	private int listTop, listBottom;
	private String hoveredTooltip = "";
	private int selectedPreviewIdx = 0;

	private final List<ControlItem> hudItems = new ArrayList<>();
	private final List<ControlItem> lyricItems = new ArrayList<>();
	private final List<ControlItem> audioItems = new ArrayList<>();
	private final List<ControlItem> multiItems = new ArrayList<>();

	public HudEditorScreen(
		MusicPlayerController controller,
		MusicHudRenderer hudRenderer,
		Screen parent,
		Runnable onSpawnTestLyric
	) {
		this(controller, hudRenderer, parent, onSpawnTestLyric, null);
	}

	public HudEditorScreen(
		MusicPlayerController controller,
		MusicHudRenderer hudRenderer,
		Screen parent,
		Runnable onSpawnTestLyric,
		Consumer<SpecialTrackTheme> onPreviewTheme
	) {
		this(controller, hudRenderer, parent, onSpawnTestLyric, onPreviewTheme, null);
	}

	public HudEditorScreen(
		MusicPlayerController controller,
		MusicHudRenderer hudRenderer,
		Screen parent,
		Runnable onSpawnTestLyric,
		Consumer<SpecialTrackTheme> onPreviewTheme,
		CustomTrackThemeStore customThemes
	) {
		super(Component.literal("NeonMusic — Настройки"));
		this.controller = controller;
		this.hudRenderer = hudRenderer;
		this.parent = parent;
		this.onSpawnTestLyric = onSpawnTestLyric;
		this.onPreviewTheme = onPreviewTheme;
		this.customThemes = customThemes;
		buildControls();
	}

	private void buildControls() {
		NeonMusicConfig c = controller.config();

		// === TAB 1: HUD ===
		hudItems.add(new SectionHeader("Быстрая позиция по углам"));
		hudItems.add(new ActionRowSpec(List.of(
			new ActionBtn("Сверху-Л", "Закрепить плеер в левом верхнем углу", () -> snapCorner(0.015f, 0.025f)),
			new ActionBtn("Сверху-П", "Закрепить плеер в правом верхнем углу", () -> snapCorner(0.985f, 0.025f)),
			new ActionBtn("Снизу-Л", "Закрепить плеер в левом нижнем углу", () -> snapCorner(0.015f, 0.965f)),
			new ActionBtn("Снизу-П", "Закрепить плеер в правом нижнем углу", () -> snapCorner(0.985f, 0.965f))
		)));

		hudItems.add(new SectionHeader("Готовые пресеты вида"));
		hudItems.add(new ActionRowSpec(List.of(
			new ActionBtn("Классика", "Фирменная карточка Яндекс Музыки", () -> { c.applyQuickPreset("classic"); c.save(); }),
			new ActionBtn("Винил", "Вращающаяся виниловая пластинка обложки", () -> { c.applyQuickPreset("vinyl"); c.save(); }),
			new ActionBtn("Минимал", "Компактная прозрачная капсула", () -> { c.applyQuickPreset("minimal"); c.save(); })
		)));

		hudItems.add(new SectionHeader("Расположение и размер"));
		hudItems.add(new SliderSpec("Масштаб плеера", "Общее увеличение или уменьшение HUD-плеера", 0.55f, 2.0f,
			() -> c.hudScale, v -> c.hudScale = v, v -> Math.round(v * 100) + "%"));
		hudItems.add(new SliderSpec("Ширина карточки", "Горизонтальная ширина плеера в пикселях", 165f, 340f,
			() -> c.hudWidth, v -> c.hudWidth = v, v -> Math.round(v) + " px"));
		hudItems.add(new SliderSpec("Прозрачность фона", "Непрозрачность подложки плеера", 0.25f, 1.0f,
			() -> c.hudOpacity, v -> c.hudOpacity = v, v -> Math.round(v * 100) + "%"));
		hudItems.add(new SliderSpec("Скругление углов", "Радиус скругления краёв карточки", 4f, 20f,
			() -> (float) c.hudCornerRadius, v -> c.hudCornerRadius = Math.round(v), v -> Math.round(v) + " px"));

		hudItems.add(new SectionHeader("Оформление"));
		hudItems.add(new ToggleSpec("HUD плеер", "Включить или скрыть плеер на экране", () -> c.hudEnabled ? "ВКЛ" : "ВЫКЛ",
			() -> c.hudEnabled, () -> c.hudEnabled = !c.hudEnabled));
		hudItems.add(new ToggleSpec("Стиль плеера", "Переключение между Карточкой, Баром, Капсулой и Винилом", () -> c.hudStyle.label(),
			() -> true, () -> c.hudStyle = c.hudStyle.next()));
		hudItems.add(new ToggleSpec("Размытый фон обложки", "Стеклянный фон из размытой обложки текущего трека", () -> c.hudUseBlurredBackdrop ? "ВКЛ" : "ВЫКЛ",
			() -> c.hudUseBlurredBackdrop, () -> c.hudUseBlurredBackdrop = !c.hudUseBlurredBackdrop));
		hudItems.add(new ToggleSpec("Бегущий текст", "Плавная прокрутка длинных названий песен и артистов", () -> c.hudMarqueeScroll ? "ВКЛ" : "ВЫКЛ",
			() -> c.hudMarqueeScroll, () -> c.hudMarqueeScroll = !c.hudMarqueeScroll));
		hudItems.add(new ToggleSpec("Свечение под обложку", "Мягкое цветное свечение в такт биту", () -> c.hudAlbumGlow ? "ВКЛ" : "ВЫКЛ",
			() -> c.hudAlbumGlow, () -> c.hudAlbumGlow = !c.hudAlbumGlow));
		hudItems.add(new ToggleSpec("Эквалайзер", "Живой частотный анализатор (DFT) в плеере", () -> c.hudAudioVisualizer ? "ВКЛ" : "ВЫКЛ",
			() -> c.hudAudioVisualizer, () -> c.hudAudioVisualizer = !c.hudAudioVisualizer));
		hudItems.add(new ToggleSpec("Строка текста в HUD", "Показывать текущую строчку песни снизу карточки", () -> c.hudShowLyricsPreview ? "ВКЛ" : "ВЫКЛ",
			() -> c.hudShowLyricsPreview, () -> c.hudShowLyricsPreview = !c.hudShowLyricsPreview));
		hudItems.add(new ToggleSpec("Зимний иней (Let It Snow)", "Лёгкий морозный ореол по углам экрана во время снегопада", () -> c.hudWinterFrostOverlay ? "ВКЛ" : "ВЫКЛ",
			() -> c.hudWinterFrostOverlay, () -> c.hudWinterFrostOverlay = !c.hudWinterFrostOverlay));
		hudItems.add(new ToggleSpec("Показывать в простое", "Скрывать плеер автоматически, когда музыка выключена", () -> c.hudShowWhenIdle ? "ВКЛ" : "ВЫКЛ",
			() -> c.hudShowWhenIdle, () -> c.hudShowWhenIdle = !c.hudShowWhenIdle));
		hudItems.add(new ToggleSpec("Скрывать при F3", "Автоматически прятать HUD, когда открыто меню отладки F3", () -> c.hudHideOnDebugF3 ? "ВКЛ" : "ВЫКЛ",
			() -> c.hudHideOnDebugF3, () -> c.hudHideOnDebugF3 = !c.hudHideOnDebugF3));
		hudItems.add(new ToggleSpec("Высокий контраст (WCAG)", "Плотный фон и повышенная читаемость текста на ярком небе/снегу", () -> c.hudHighContrast ? "ВКЛ" : "ВЫКЛ",
			() -> c.hudHighContrast, () -> c.hudHighContrast = !c.hudHighContrast));
		hudItems.add(new ToggleSpec("Пульс краёв экрана в бит", "Мягкое сияние по краям экрана в цвет обложки на сильном басе", () -> c.hudBeatVignette ? "ВКЛ" : "ВЫКЛ",
			() -> c.hudBeatVignette, () -> c.hudBeatVignette = !c.hudBeatVignette));
		hudItems.add(new ToggleSpec("Живой BPM в HUD", "Автоматически определять темп трека (например 128 BPM) в строке статуса", () -> c.hudShowBpm ? "ВКЛ" : "ВЫКЛ",
			() -> c.hudShowBpm, () -> c.hudShowBpm = !c.hudShowBpm));

		// === TAB 2: 3D LYRICS ===
		if (customThemes != null) {
			CustomTrackThemeStore.StudioPreset[] presets = CustomTrackThemeStore.StudioPreset.values();
			lyricItems.add(new SectionHeader("Студия 3D-тем для текущего трека"));
			lyricItems.add(new ActionRowSpec(List.of(
				new ActionBtn("< Шаблон", "Назначить предыдущий готовый 3D-шаблон текущему треку", () -> {
					studioPresetIdx = (studioPresetIdx - 1 + presets.length) % presets.length;
					applyStudioPresetToCurrent(presets[studioPresetIdx]);
				}),
				new ActionBtn("Сбросить", "Убрать пользовательскую 3D-тему с текущего трека", () -> {
					var cur = controller.getCurrentTrack();
					if (cur == null) { hudRenderer.showToast("Включите любой трек", 1800L); return; }
					customThemes.removeForTrack(cur.id());
					hudRenderer.showToast("3D-тема трека сброшена", 2200L);
				}),
				new ActionBtn("Шаблон >", "Назначить следующий готовый 3D-шаблон текущему треку", () -> {
					studioPresetIdx = (studioPresetIdx + 1) % presets.length;
					applyStudioPresetToCurrent(presets[studioPresetIdx]);
				})
			)));
			lyricItems.add(new ToggleSpec("3D-объект трека", "Выбрать 3D-фигуру (C4, алмаз, снежинка, сакура...) для текущего трека",
				() -> {
					var e = currentCustomTheme();
					return e != null ? e.resolvedProp().name() : "Авто";
				},
				() -> currentCustomTheme() != null && currentCustomTheme().resolvedProp() != SpecialTrackTheme.PropKind.NONE,
				() -> mutateCurrentCustomTheme(e -> {
					var all = SpecialTrackTheme.PropKind.values();
					var next = all[(e.resolvedProp().ordinal() + 1) % all.length];
					return new CustomTrackThemeStore.CustomThemeEntry(e.label(), e.animStyle(), next.name(), e.stageEffect(),
						e.atmosphere(), e.primaryColor(), e.secondaryColor(), e.shockwaveRing(), e.chromaticGlitch());
				})));
			lyricItems.add(new ToggleSpec("Атмосфера трека", "Личная погода/частицы вокруг вас для текущего трека",
				() -> {
					var e = currentCustomTheme();
					return e != null ? e.resolvedAtmosphere().label() : "Авто";
				},
				() -> currentCustomTheme() != null && currentCustomTheme().resolvedAtmosphere() != CustomTrackThemeStore.Atmosphere.NONE,
				() -> mutateCurrentCustomTheme(e -> {
					var next = e.resolvedAtmosphere().next();
					return new CustomTrackThemeStore.CustomThemeEntry(e.label(), e.animStyle(), e.propKind(), e.stageEffect(),
						next.name(), e.primaryColor(), e.secondaryColor(), e.shockwaveRing(), e.chromaticGlitch());
				})));
			lyricItems.add(new ToggleSpec("Свет сцены трека", "3D-лазеры, луч маяка, столб эквалайзера или кольца для трека",
				() -> {
					var e = currentCustomTheme();
					return e != null ? e.resolvedStage().name() : "Авто";
				},
				() -> currentCustomTheme() != null && currentCustomTheme().resolvedStage() != SpecialTrackTheme.StageEffect.NONE,
				() -> mutateCurrentCustomTheme(e -> {
					var all = SpecialTrackTheme.StageEffect.values();
					var next = all[(e.resolvedStage().ordinal() + 1) % all.length];
					return new CustomTrackThemeStore.CustomThemeEntry(e.label(), e.animStyle(), e.propKind(), next.name(),
						e.atmosphere(), e.primaryColor(), e.secondaryColor(), e.shockwaveRing(), e.chromaticGlitch());
				})));
		}

		if (onPreviewTheme != null) {
			List<SpecialTrackTheme> specials = SpecialTrackTheme.allSpecial();
			lyricItems.add(new SectionHeader("Превью всех 23 спец-анимаций"));
			lyricItems.add(new ActionRowSpec(List.of(
				new ActionBtn("< Пред", "Предыдущая из 23 кастомных 3D-анимаций", () -> {
					selectedPreviewIdx = (selectedPreviewIdx - 1 + specials.size()) % specials.size();
					SpecialTrackTheme st = specials.get(selectedPreviewIdx);
					previewThemeAndToast(st, (selectedPreviewIdx + 1) + "/23 " + st.displayBadge());
				}),
				new ActionBtn("Превью", "Запустить текущую выбранную спец-тему", () -> {
					SpecialTrackTheme st = specials.get(selectedPreviewIdx % specials.size());
					previewThemeAndToast(st, (selectedPreviewIdx + 1) + "/23 " + st.displayBadge());
				}),
				new ActionBtn("След >", "Следующая из 23 кастомных 3D-анимаций", () -> {
					selectedPreviewIdx = (selectedPreviewIdx + 1) % specials.size();
					SpecialTrackTheme st = specials.get(selectedPreviewIdx);
					previewThemeAndToast(st, (selectedPreviewIdx + 1) + "/23 " + st.displayBadge());
				})
			)));
			lyricItems.add(new ActionRowSpec(List.of(
				new ActionBtn("Rust", "forestdump — Клановая жизнь (3D C4, шестерёнка, сера)", () -> previewThemeAndToast(SpecialTrackTheme.RUST_CLAN, "Превью: Клановая жизнь (Rust)")),
				new ActionBtn("Snow", "Let It Snow! (3D-снежинки и личный снегопад)", () -> previewThemeAndToast(SpecialTrackTheme.LET_IT_SNOW, "Превью: Let It Snow! (Снегопад)")),
				new ActionBtn("Nirvana", "Smells Like Teen Spirit (3D-смайл, молнии, 3D-эквалайзер)", () -> previewThemeAndToast(SpecialTrackTheme.NIRVANA_GRUNGE, "Превью: Smells Like Teen Spirit"))
			)));
		}

		lyricItems.add(new SectionHeader("Основные"));
		lyricItems.add(new ToggleSpec("Объёмный 3D-текст", "Показывать слова песен в 3D-мире по ходу движения", () -> c.lyrics3dEnabled ? "ВКЛ" : "ВЫКЛ",
			() -> c.lyrics3dEnabled, () -> c.lyrics3dEnabled = !c.lyrics3dEnabled));
		lyricItems.add(new ToggleSpec("Шрифт 3D", "Стиль шрифта для обычных треков", () -> c.lyrics3dFont.label(),
			() -> true, () -> c.lyrics3dFont = c.lyrics3dFont.next()));
		lyricItems.add(new ToggleSpec("Режим спавна", "Поток слов по бокам, целые фразы или караоке-арка", () -> c.lyrics3dMode.label(),
			() -> true, () -> c.lyrics3dMode = c.lyrics3dMode.next()));
		lyricItems.add(new ToggleSpec("Палитра 3D", "Цвет объёма: под обложку, жёлтый, белый или неон", () -> c.lyrics3dColorTheme.label(),
			() -> true, () -> c.lyrics3dColorTheme = c.lyrics3dColorTheme.next()));
		lyricItems.add(new ToggleSpec("Физика обычных треков", "Стиль 3D-движения букв для всех остальных песен", () -> c.lyrics3dDefaultPhysics.label(),
			() -> c.lyrics3dDefaultPhysics != NeonMusicConfig.DefaultPhysics.KINETIC_POP,
			() -> c.lyrics3dDefaultPhysics = c.lyrics3dDefaultPhysics.next()));

		lyricItems.add(new SectionHeader("Время и синхронизация"));
		lyricItems.add(new SliderSpec("Время жизни текста", "Сколько секунд слова висят в мире до исчезновения", 1.2f, 10.0f,
			() -> c.lyrics3dLifetimeSeconds, v -> c.lyrics3dLifetimeSeconds = v, v -> String.format("%.1f сек", v)));
		lyricItems.add(new SliderSpec("Плавность исчезновения", "Длительность плавного растворения слов", 0.15f, 1.8f,
			() -> c.lyrics3dFadeOutSeconds, v -> c.lyrics3dFadeOutSeconds = v, v -> String.format("%.2f сек", v)));
		lyricItems.add(new SliderSpec("Синхронизация (сдвиг)", "+мс — слова раньше, -мс — слова позже под наушники/Bluetooth", -500f, 600f,
			() -> (float) c.lyrics3dOffsetMs, v -> c.lyrics3dOffsetMs = Math.round(v), v -> (v >= 0 ? "+" : "") + Math.round(v) + " мс"));

		lyricItems.add(new SectionHeader("Геометрия и объём"));
		lyricItems.add(new SliderSpec("Размер 3D-слов", "Крупность объёмных букв в мире", 0.55f, 2.5f,
			() -> c.lyrics3dScale, v -> c.lyrics3dScale = v, v -> String.format("%.2fx", v)));
		lyricItems.add(new SliderSpec("Дистанция появления", "Насколько далеко вперёд спавнятся слова", 2.2f, 9.0f,
			() -> c.lyrics3dDistance, v -> c.lyrics3dDistance = v, v -> String.format("%.1f бл.", v)));
		lyricItems.add(new SliderSpec("Высота над глазами", "Смещение текста выше или ниже линии взгляда", -0.5f, 2.5f,
			() -> c.lyrics3dHeightOffset, v -> c.lyrics3dHeightOffset = v, v -> String.format("%+.1f бл.", v)));
		lyricItems.add(new SliderSpec("Разброс по сторонам", "Ширина коридора слов слева и справа при беге", 0.5f, 3.2f,
			() -> c.lyrics3dLateralSpread, v -> c.lyrics3dLateralSpread = v, v -> String.format("%.1f бл.", v)));
		lyricItems.add(new SliderSpec("Толщина 3D-объёма", "Физическая глубина 3D-экструзии букв", 0.06f, 0.42f,
			() -> c.lyrics3dExtrusionDepth, v -> c.lyrics3dExtrusionDepth = v, v -> String.format("%.2f бл.", v)));
		lyricItems.add(new SliderSpec("Слои экструзии", "Больше слоёв = монолитнее 3D, меньше = выше FPS", 6f, 24f,
			() -> (float) c.lyrics3dExtrusionLayers, v -> c.lyrics3dExtrusionLayers = Math.round(v), v -> Math.round(v) + " сл."));
		lyricItems.add(new SliderSpec("Лимит 3D-слов", "Максимум одновременно висящих 3D-скульптур в мире", 8f, 48f,
			() -> (float) c.lyrics3dMaxActive, v -> c.lyrics3dMaxActive = Math.round(v), v -> Math.round(v) + " шт."));
		lyricItems.add(new ToggleSpec("Адаптивный LOD (FPS)", "Автоматически облегчает 3D-слои у далёких слов ради высокого FPS", () -> c.lyrics3dAdaptiveLod ? "ВКЛ" : "ВЫКЛ",
			() -> c.lyrics3dAdaptiveLod, () -> c.lyrics3dAdaptiveLod = !c.lyrics3dAdaptiveLod));
		lyricItems.add(new SliderSpec("Всплытие вверх", "Скорость плавного дрейфа слов вверх", 0.0f, 0.12f,
			() -> c.lyrics3dDriftSpeed, v -> c.lyrics3dDriftSpeed = v, v -> String.format("%.3f", v)));

		lyricItems.add(new SectionHeader("Эффекты и спецтемы"));
		lyricItems.add(new ToggleSpec("Анимации спец-треков", "Уникальные 3D-сцены для Rust, Let It Snow и Nirvana", () -> c.lyrics3dSpecialAnimations ? "ВКЛ" : "ВЫКЛ",
			() -> c.lyrics3dSpecialAnimations, () -> c.lyrics3dSpecialAnimations = !c.lyrics3dSpecialAnimations));
		lyricItems.add(new ToggleSpec("Атмосфера (снег/искры)", "Личный снегопад на Let It Snow, искры на Rust и Nirvana", () -> c.lyrics3dAtmosphericEffects ? "ВКЛ" : "ВЫКЛ",
			() -> c.lyrics3dAtmosphericEffects, () -> c.lyrics3dAtmosphericEffects = !c.lyrics3dAtmosphericEffects));
		lyricItems.add(new ToggleSpec("3D-визуализатор мира", "Объёмный Goertzel DFT спектр вокруг игрока (Кольцо, Корона, Сияние)", () -> c.world3dSpectrumRing ? "ВКЛ" : "ВЫКЛ",
			() -> c.world3dSpectrumRing, () -> c.world3dSpectrumRing = !c.world3dSpectrumRing));
		lyricItems.add(new ToggleSpec("Стиль 3D-визуализатора", "Кольцо с басовой волной, Неоновая корона или Северное сияние (/nm ring)", () -> c.world3dSpectrumStyle.label(),
			() -> c.world3dSpectrumRing, () -> c.world3dSpectrumStyle = c.world3dSpectrumStyle.next()));
		lyricItems.add(new SliderSpec("Размер 3D-визуализатора", "Радиус и высота 3D-визуализатора вокруг игрока", 0.60f, 1.80f,
			() -> c.world3dSpectrumScale, v -> c.world3dSpectrumScale = v, v -> Math.round(v * 100) + "%"));
		lyricItems.add(new ToggleSpec("Искры частиц", "Микровспышки частиц при появлении слов", () -> c.lyrics3dSparkles ? "ВКЛ" : "ВЫКЛ",
			() -> c.lyrics3dSparkles, () -> c.lyrics3dSparkles = !c.lyrics3dSparkles));
		lyricItems.add(new ToggleSpec("Пульсация в бит", "Лёгкий кач размера 3D-слов под реальный бас трека", () -> c.lyrics3dBeatPulse ? "ВКЛ" : "ВЫКЛ",
			() -> c.lyrics3dBeatPulse, () -> c.lyrics3dBeatPulse = !c.lyrics3dBeatPulse));
		lyricItems.add(new ToggleSpec("Вид с обратной стороны", "Читаемый текст или тёмный 3D-задник, когда обгоняешь слова", () -> c.lyrics3dDoubleSidedReadable ? "Читаемый" : "Тёмный 3D",
			() -> c.lyrics3dDoubleSidedReadable, () -> c.lyrics3dDoubleSidedReadable = !c.lyrics3dDoubleSidedReadable));
		lyricItems.add(new ToggleSpec("Обычные (не LRC) тексты", "Внимание: без LRC таймкодов текст может не попадать в вокал", () -> c.lyrics3dIncludeUnsynced ? "ВКЛ" : "ВЫКЛ",
			() -> c.lyrics3dIncludeUnsynced, () -> c.lyrics3dIncludeUnsynced = !c.lyrics3dIncludeUnsynced));

		// === TAB 3: AUDIO & GENERAL ===
		audioItems.add(new SectionHeader("Звук и эквалайзер"));
		audioItems.add(new SliderSpec("Громкость Яндекс Музыки", "Громкость воспроизведения (также клавиши + и - в игре)", 0.0f, 1.0f,
			() -> controller.audio().getVolume(),
			v -> controller.setVolume(v),
			v -> Math.round(v * 100) + "%"));
		audioItems.add(new SliderSpec("Усиление баса (Bass Boost)", "Мягкий тёплый low-shelf бас с защитой от перегруза", 0.0f, 1.0f,
			() -> controller.audio().getBassBoost(),
			v -> controller.setBassBoost(v),
			v -> Math.round(v * 100) + "%"));
		audioItems.add(new ToggleSpec("Эквалайзер (EQ пресет)", "6 настоящих 3-полосных DSP-профилей звука", () -> c.eqPreset.label(),
			() -> c.eqPreset != NeonMusicConfig.EqPreset.FLAT,
			() -> controller.applyEqPreset(c.eqPreset.next())));
		audioItems.add(new ToggleSpec("Скорость / Nightcore", "Реальный DSP-ресемплинг: Slowed (0.82x), Chill, Sped Up, Nightcore (1.25x)", () -> c.speedMode.label(),
			() -> c.speedMode != NeonMusicConfig.SpeedMode.NORMAL,
			() -> controller.applySpeedMode(c.speedMode.next())));
		audioItems.add(new ToggleSpec("Реверберация (Reverb)", "Студийный объёмный стерео-реверб: Комната, Концертный зал, Космос", () -> c.reverbPreset.label(),
			() -> c.reverbPreset != NeonMusicConfig.ReverbPreset.OFF,
			() -> controller.applyReverbPreset(c.reverbPreset.next())));
		audioItems.add(new ToggleSpec("8D-звук (вокруг головы)", "Плавное 360° вращение музыки вокруг наушников (8D Audio)", () -> c.audio8dMode ? "ВКЛ" : "ВЫКЛ",
			() -> c.audio8dMode,
			() -> controller.setSpatial8d(!c.audio8dMode)));
		audioItems.add(new ToggleSpec("Комбо Slowed + Reverb", "В 1 клик включает атмосферу Slowed (0.82x) + Reverb «Космос» (/nm sr)",
			() -> (c.speedMode == NeonMusicConfig.SpeedMode.SLOWED && c.reverbPreset == NeonMusicConfig.ReverbPreset.SPACE) ? "ВКЛ" : "Включить",
			() -> c.speedMode == NeonMusicConfig.SpeedMode.SLOWED && c.reverbPreset == NeonMusicConfig.ReverbPreset.SPACE,
			() -> {
				boolean on = controller.toggleSlowedReverbCombo();
				hudRenderer.showToast(on ? "Включён вайб: Slowed + Reverb!" : "Slowed + Reverb выключен", 2200L);
			}));
		audioItems.add(new ToggleSpec("Авто-выравнивание (AGC)", "Подтягивает тихие треки и мягко сглаживает слишком громкие в реальном времени",
			() -> c.audioAutoNormalize ? "ВКЛ" : "ВЫКЛ",
			() -> c.audioAutoNormalize,
			() -> controller.setAutoNormalize(!c.audioAutoNormalize)));
		audioItems.add(new SectionHeader("Петля припева (A–B Loop)"));
		audioItems.add(new ActionRowSpec(List.of(
			new ActionBtn("Точка A", "Отметить начало петли на текущем моменте трека (/nm loop a)", () -> {
				if (controller.markAbLoopStart()) {
					hudRenderer.showToast("Петля A: " + UiRenderHelper.formatTime(controller.audio().getLoopStartMs()), 2000L);
				} else {
					hudRenderer.showToast("Сначала включите трек", 1800L);
				}
			}),
			new ActionBtn("Точка B", "Замкнуть петлю припева на текущем моменте (/nm loop b)", () -> {
				if (controller.markAbLoopEnd()) {
					hudRenderer.showToast("Петля A–B активна: "
						+ UiRenderHelper.formatTime(controller.audio().getLoopStartMs()) + " – "
						+ UiRenderHelper.formatTime(controller.audio().getLoopEndMs()), 2600L);
				} else {
					hudRenderer.showToast("Сначала поставьте точку A (минимум за 1 сек до B)", 2400L);
				}
			}),
			new ActionBtn("Сброс A–B", "Выключить зацикливание фрагмента (/nm loop clear)", () -> {
				controller.clearAbLoop();
				hudRenderer.showToast("Петля A–B отключена", 1800L);
			})
		)));
		audioItems.add(new ToggleSpec("Глушить музыку Minecraft", "Отключать ванильную фоновую музыку, пока играет Яндекс", () -> c.duckMinecraftMusic ? "ВКЛ" : "ВЫКЛ",
			() -> c.duckMinecraftMusic, () -> c.duckMinecraftMusic = !c.duckMinecraftMusic));
		audioItems.add(new ToggleSpec("Пауза при паузе мира (ESC)", "Ставить трек на паузу при открытии меню паузы", () -> c.pauseOnGamePause ? "ВКЛ" : "ВЫКЛ",
			() -> c.pauseOnGamePause, () -> c.pauseOnGamePause = !c.pauseOnGamePause));
		audioItems.add(new ToggleSpec("Пауза при выходе из мира", "Автоматически ставить музыку на паузу при выходе с сервера или из мира", () -> c.pauseOnDisconnect ? "ВКЛ" : "ВЫКЛ",
			() -> c.pauseOnDisconnect, () -> c.pauseOnDisconnect = !c.pauseOnDisconnect));
		audioItems.add(new ToggleSpec("Таймер сна", "Плавное затухание громкости и автопауза через 15/30/60 мин (или /nm sleep)",
			() -> {
				long rem = controller.getSleepTimerRemainingSec();
				return rem <= 0L ? "ВЫКЛ" : (Math.max(1, (rem + 59) / 60) + " мин");
			},
			() -> controller.getSleepTimerRemainingSec() > 0L,
			() -> {
				long remMin = (controller.getSleepTimerRemainingSec() + 59) / 60;
				if (remMin <= 0) controller.setSleepTimerMinutes(15);
				else if (remMin <= 15) controller.setSleepTimerMinutes(30);
				else if (remMin <= 30) controller.setSleepTimerMinutes(60);
				else controller.setSleepTimerMinutes(0);
			}));

		audioItems.add(new SectionHeader("Профиль настроек (без токена)"));
		audioItems.add(new ActionRowSpec(List.of(
			new ActionBtn("Экспорт JSON", "Скопировать настройки HUD и 3D в буфер (токен не включается!)", () -> {
				McCompat.setClipboard(c.exportStyleProfileJson());
				hudRenderer.showToast("Профиль настроек скопирован в буфер!", 2600L);
			}),
			new ActionBtn("Импорт JSON", "Применить скопированный профиль из буфера (аккаунт сохранится)", () -> {
				String clip = McCompat.getClipboard();
				boolean ok = c.importStyleProfileJson(clip);
				if (ok) {
					controller.setBassBoost(c.bassBoost);
					hudRenderer.showToast("Профиль успешно импортирован!", 2600L);
				} else {
					hudRenderer.showToast("В буфере нет корректного профиля NeonMusic", 2600L);
				}
			})
		)));

		audioItems.add(new SectionHeader("Интерфейс и сброс"));
		audioItems.add(new ToggleSpec("Тост при смене трека", "Всплывающее уведомление сверху при переключении песни", () -> c.notifyOnTrackChange ? "ВКЛ" : "ВЫКЛ",
			() -> c.notifyOnTrackChange, () -> c.notifyOnTrackChange = !c.notifyOnTrackChange));
		audioItems.add(new ToggleSpec("Сброс только 3D-текста", "Вернуть заводские параметры 3D-текста (HUD не трогается)", () -> "Сбросить",
			() -> false, () -> {
				c.resetLyricsDefaults();
				c.save();
				hudRenderer.showToast("Настройки 3D-текста сброшены", 2200L);
			}));

		// === TAB 4: MULTIPLAYER OVERHEAD PLAYER (v1.3.0) ===
		multiItems.add(new SectionHeader("Плеер над головой (мультиплеер)"));
		multiItems.add(new ToggleSpec("Плееры над игроками", "Показывать живой плеер над головами игроков с NeonMusic",
			() -> c.overheadEnabled ? "ВКЛ" : "ВЫКЛ",
			() -> c.overheadEnabled, () -> c.overheadEnabled = !c.overheadEnabled));
		multiItems.add(new ToggleSpec("Делиться моим треком", "Отправлять другим игрокам на сервере ваш текущий трек и текст (без токена!)",
			() -> c.overheadShareMyMusic ? "ВКЛ" : "ВЫКЛ",
			() -> c.overheadShareMyMusic, () -> c.overheadShareMyMusic = !c.overheadShareMyMusic));
		multiItems.add(new ToggleSpec("Показывать над собой (F5)", "Видеть собственный 3D-плеер над головой в виде от 3-го лица",
			() -> c.overheadShowSelf ? "ВКЛ" : "ВЫКЛ",
			() -> c.overheadShowSelf, () -> c.overheadShowSelf = !c.overheadShowSelf));
		multiItems.add(new ToggleSpec("Текст песни над головой", "Показывать живую строчку текста песни снизу плеера над головой",
			() -> c.overheadShowLyrics ? "ВКЛ" : "ВЫКЛ",
			() -> c.overheadShowLyrics, () -> c.overheadShowLyrics = !c.overheadShowLyrics));
		multiItems.add(new ToggleSpec("Тост о музыке друзей", "Уведомление, когда рядом появляется игрок с NeonMusic",
			() -> c.overheadJoinToasts ? "ВКЛ" : "ВЫКЛ",
			() -> c.overheadJoinToasts, () -> c.overheadJoinToasts = !c.overheadJoinToasts));

		multiItems.add(new SectionHeader("Быстрые действия с друзьями"));
		multiItems.add(new ActionRowSpec(List.of(
			new ActionBtn("Слушать друга", "В 1 клик синхронизироваться с треком ближайшего друга с NeonMusic", () -> {
				var cl = com.neonmusic.NeonMusicClient.getInstance();
				Minecraft mc = Minecraft.getInstance();
				if (cl != null && cl.getPresenceManager() != null && mc != null && mc.player != null) {
					cl.getPresenceManager().listenAlongWithFirstNearbyPlayer(mc.player.getUUID(), mc.player.getName().getString());
				}
			}),
			new ActionBtn("Список в чат", "Показать всех игроков с NeonMusic рядом и статус сети", () -> {
				var cl = com.neonmusic.NeonMusicClient.getInstance();
				if (cl != null) cl.sendOverheadStatusToChat();
			})
		)));

		multiItems.add(new SectionHeader("Внешний вид над головой"));
		multiItems.add(new SliderSpec("Размер плеера", "Масштаб 3D-карточки плеера над головой игроков", 0.60f, 1.80f,
			() -> c.overheadScale, v -> c.overheadScale = v, v -> Math.round(v * 100) + "%"));
		multiItems.add(new SliderSpec("Высота над ником", "Отступ карточки вверх от макушки игрока (над ванильным ником)", 0.35f, 1.60f,
			() -> c.overheadHeightOffset, v -> c.overheadHeightOffset = v, v -> String.format("+%.2f бл.", v)));
		multiItems.add(new SliderSpec("Дальность видимости", "Максимальная дистанция отображения плееров других игроков", 8.0f, 48.0f,
			() -> c.overheadMaxDistance, v -> c.overheadMaxDistance = v, v -> Math.round(v) + " бл."));

		multiItems.add(new SectionHeader("Синхронизация на сервере"));
		multiItems.add(new ToggleSpec("Статус сети NeonMusic", "Работает на любых серверах (MQTT TLS + LAN) без модов на сервере",
			() -> {
				var cl = com.neonmusic.NeonMusicClient.getInstance();
				if (cl == null || cl.getPresenceManager() == null) return "Готов";
				var pm = cl.getPresenceManager();
				return pm.isRelayConnected() ? "Онлайн" : "LAN / Поиск...";
			},
			() -> {
				var cl = com.neonmusic.NeonMusicClient.getInstance();
				return cl != null && cl.getPresenceManager() != null && cl.getPresenceManager().isRelayConnected();
			},
			() -> {
				var cl = com.neonmusic.NeonMusicClient.getInstance();
				if (cl != null) cl.sendOverheadStatusToChat();
			}));
	}

	private CustomTrackThemeStore.CustomThemeEntry currentCustomTheme() {
		if (customThemes == null) return null;
		return customThemes.getForTrack(controller.getCurrentTrack());
	}

	private void applyStudioPresetToCurrent(CustomTrackThemeStore.StudioPreset preset) {
		var cur = controller.getCurrentTrack();
		if (cur == null) {
			hudRenderer.showToast("Включите любой трек, чтобы применить 3D-шаблон", 2400L);
			return;
		}
		customThemes.putForTrack(cur.id(), preset.toEntry());
		hudRenderer.showToast("«" + cur.title() + "» → " + preset.label(), 2800L);
		if (onSpawnTestLyric != null) onSpawnTestLyric.run();
	}

	private void mutateCurrentCustomTheme(java.util.function.UnaryOperator<CustomTrackThemeStore.CustomThemeEntry> mutator) {
		var cur = controller.getCurrentTrack();
		if (cur == null || customThemes == null) {
			hudRenderer.showToast("Включите любой трек для настройки студии", 2200L);
			return;
		}
		CustomTrackThemeStore.CustomThemeEntry base = customThemes.getForTrack(cur);
		if (base == null) {
			base = new CustomTrackThemeStore.CustomThemeEntry("Кастом",
				SpecialTrackTheme.AnimStyle.STANDARD.name(),
				SpecialTrackTheme.PropKind.NONE.name(),
				SpecialTrackTheme.StageEffect.NONE.name(),
				CustomTrackThemeStore.Atmosphere.NONE.name(),
				0, 0, true, false);
		}
		customThemes.putForTrack(cur.id(), mutator.apply(base));
		if (onSpawnTestLyric != null) onSpawnTestLyric.run();
	}

	private void snapCorner(float xp, float yp) {
		controller.config().hudXPercent = xp;
		controller.config().hudYPercent = yp;
		controller.config().save();
	}

	private void previewThemeAndToast(SpecialTrackTheme theme, String msg) {
		if (onPreviewTheme != null) {
			onPreviewTheme.accept(theme);
			hudRenderer.showToast(msg, 3000L);
		}
	}

	private List<ControlItem> currentItems() {
		return switch (activeTab) {
			case HUD -> hudItems;
			case LYRICS -> lyricItems;
			case AUDIO -> audioItems;
			case MULTIPLAYER -> multiItems;
		};
	}

	private int itemHeight(ControlItem item) {
		if (item instanceof SectionHeader) return 15;
		if (item instanceof SliderSpec) return 24;
		if (item instanceof ActionRowSpec) return 22;
		return 21;
	}

	private int totalListHeight(List<ControlItem> items) {
		int sum = 2;
		for (ControlItem it : items) sum += itemHeight(it);
		return sum;
	}

	private void updateDockBounds() {
		dockW = 268;
		dockH = Math.min(330, Math.max(216, this.height - 44));
		MusicHudRenderer.HudBounds hb = hudRenderer.computeBounds(this.width, this.height);
		boolean hudOnRight = (hb.x() + hb.width() / 2) > (this.width / 2);
		dockX = hudOnRight ? 14 : Math.max(14, this.width - dockW - 14);
		dockY = Math.max(28, (this.height - dockH) / 2);
		listTop = dockY + 38;
		listBottom = dockY + dockH - 46;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		RetinaUiAssets.ensureInitialized();
		updateDockBounds();
		dockScroll += (targetDockScroll - dockScroll) * 0.30;
		if (Math.abs(targetDockScroll - dockScroll) < 0.25) dockScroll = targetDockScroll;

		int mx = g.mouseX();
		int my = g.mouseY();
		hoveredTooltip = "";

		g.fill(0, 0, this.width, this.height, 0x2B060609);

		String tip = "Тяните плеер мышкой • Жёлтая точка — масштаб • Правый край — ширина • Колёсико — прокрутка настроек";
		MutableComponent tipC = UiRenderHelper.fitUiText(this.font, tip, this.width - 36, UiRenderHelper.YM_TEXT);
		int tipW = this.font.width(tipC) + 22;
		RetinaUiAssets.drawSmoothRoundedRect(g, (this.width - tipW) / 2, 7, tipW, 18, 9, 0xCC121216);
		g.text(this.font, tipC, (this.width - tipW) / 2 + 11, 12, UiRenderHelper.YM_TEXT, false);

		if (dragMode == DragMode.MOVE_HUD) {
			if (snappedCenterX) g.fill(this.width / 2, 0, this.width / 2 + 1, this.height, 0x88FFDB4D);
			if (snappedCenterY) g.fill(0, this.height / 2, this.width, this.height / 2 + 1, 0x88FFDB4D);
		}

		hudRenderer.renderPlayerAtConfiguredPos(g, true);

		MusicHudRenderer.HudBounds hb = hudRenderer.computeBounds(this.width, this.height);
		RetinaUiAssets.drawSmoothRoundedBorder(g, hb.x() - 2, hb.y() - 2, hb.width() + 4, hb.height() + 4, 12,
			(dragMode != DragMode.NONE && dragMode != DragMode.SLIDER && dragMode != DragMode.SCROLLBAR) ? UiRenderHelper.YM_YELLOW : 0x99FFDB4D);

		int cornerX = hb.x() + hb.width() - 5;
		int cornerY = hb.y() + hb.height() - 5;
		boolean cornerH = mx >= cornerX - 3 && mx <= cornerX + 13 && my >= cornerY - 3 && my <= cornerY + 13;
		RetinaUiAssets.drawCircle(g, cornerX, cornerY, 10, cornerH || dragMode == DragMode.SCALE_HUD ? 0xFFFFFFFF : UiRenderHelper.YM_YELLOW);

		int edgeX = hb.x() + hb.width() - 2;
		int edgeY = hb.y() + hb.height() / 2 - 9;
		boolean edgeH = mx >= edgeX - 3 && mx <= edgeX + 8 && my >= edgeY - 2 && my <= edgeY + 20;
		RetinaUiAssets.drawSmoothRoundedRect(g, edgeX, edgeY, 4, 18, 2, edgeH || dragMode == DragMode.WIDTH_HUD ? 0xFFFFFFFF : 0xAAFFFFFF);

		renderStudioDock(g, mx, my);
	}

	private void renderStudioDock(GuiGraphicsExtractor g, int mx, int my) {
		RetinaUiAssets.drawSmoothRoundedRect(g, dockX, dockY, dockW, dockH, 16, 0xF2121216);
		RetinaUiAssets.drawSmoothRoundedBorder(g, dockX, dockY, dockW, dockH, 16, 0x1EFFFFFF);

		int tabGap = 4;
		int tabW = (dockW - 18 - tabGap * 3) / 4;
		drawDockTab(g, dockX + 9, dockY + 9, tabW, 21, "HUD", activeTab == DockTab.HUD, mx, my);
		drawDockTab(g, dockX + 9 + tabW + tabGap, dockY + 9, tabW, 21, "3D-текст", activeTab == DockTab.LYRICS, mx, my);
		drawDockTab(g, dockX + 9 + (tabW + tabGap) * 2, dockY + 9, tabW, 21, "Аудио", activeTab == DockTab.AUDIO, mx, my);
		drawDockTab(g, dockX + 9 + (tabW + tabGap) * 3, dockY + 9, dockW - 18 - (tabW + tabGap) * 3, 21, "Игроки", activeTab == DockTab.MULTIPLAYER, mx, my);

		List<ControlItem> items = currentItems();
		int viewportH = Math.max(40, listBottom - listTop);
		int totalH = totalListHeight(items);
		double maxScroll = Math.max(0.0, totalH - viewportH);
		if (targetDockScroll > maxScroll) targetDockScroll = maxScroll;
		if (targetDockScroll < 0.0) targetDockScroll = 0.0;
		if (dockScroll > maxScroll) dockScroll = maxScroll;
		if (dockScroll < 0.0) dockScroll = 0.0;

		int sx = dockX + 12;
		int sw = dockW - (maxScroll > 1.0 ? 30 : 24);

		g.enableScissor(dockX + 4, listTop, dockX + dockW - 4, listBottom);
		int curY = (int) Math.round(listTop - dockScroll);
		for (ControlItem item : items) {
			int ih = itemHeight(item);
			boolean inView = curY + ih >= listTop && curY <= listBottom;
			boolean rowHover = inView && mx >= sx && mx <= sx + sw && my >= curY && my <= curY + ih && my >= listTop && my <= listBottom;

			if (inView) {
				if (item instanceof SectionHeader sh) {
					g.text(this.font, UiRenderHelper.uiText(sh.title(), UiRenderHelper.YM_TEXT_DIM),
						sx, curY + 3, UiRenderHelper.YM_TEXT_DIM, false);
				} else if (item instanceof ActionRowSpec row) {
					int n = row.buttons().size();
					int gap = 4;
					int bw = (sw - gap * (n - 1)) / Math.max(1, n);
					for (int i = 0; i < n; i++) {
						ActionBtn b = row.buttons().get(i);
						int bx = sx + i * (bw + gap);
						boolean bh = mx >= bx && mx <= bx + bw && my >= curY && my <= curY + 18 && my >= listTop && my <= listBottom;
						if (bh) hoveredTooltip = b.tooltip();
						UiRenderHelper.drawModernButton(g, this.font, bx, curY, bw, 18, 7,
							b.label(), 0xFF1A1A22, 0xFF282834, bh ? UiRenderHelper.YM_YELLOW : UiRenderHelper.YM_TEXT, bh);
					}
				} else if (item instanceof SliderSpec sl) {
					if (rowHover) hoveredTooltip = sl.tooltip();
					float val = sl.getter().get();
					float pct = Math.max(0.0f, Math.min(1.0f, (val - sl.min()) / (sl.max() - sl.min())));
					g.text(this.font, UiRenderHelper.fitUiText(this.font, sl.label(), sw - 54, UiRenderHelper.YM_TEXT),
						sx, curY + 1, UiRenderHelper.YM_TEXT, false);
					MutableComponent valC = UiRenderHelper.uiText(sl.formatter().apply(val), UiRenderHelper.YM_YELLOW);
					g.text(this.font, valC, sx + sw - this.font.width(valC), curY + 1, UiRenderHelper.YM_YELLOW, false);
					UiRenderHelper.drawProgressBar(g, sx, curY + 13, sw, 3, pct, 0x2EFFFFFF, UiRenderHelper.YM_YELLOW, true);
				} else if (item instanceof ToggleSpec tg) {
					boolean hover = rowHover && my <= curY + 18;
					if (hover) hoveredTooltip = tg.tooltip();
					RetinaUiAssets.drawSmoothRoundedRect(g, sx, curY, sw, 18, 7, hover ? 0xFF22222A : 0xFF18181E);
					boolean on = tg.active().get();
					String vText = tg.valueLabel().get();
					int vc = on ? UiRenderHelper.YM_YELLOW : UiRenderHelper.YM_TEXT_MUTED;
					MutableComponent valC = UiRenderHelper.uiText(vText, vc);
					int valW = this.font.width(valC);
					g.text(this.font, UiRenderHelper.fitUiText(this.font, tg.label(), sw - valW - 20, UiRenderHelper.YM_TEXT),
						sx + 8, curY + 5, UiRenderHelper.YM_TEXT, false);
					g.text(this.font, valC, sx + sw - 8 - valW, curY + 5, vc, false);
				}
			}
			curY += ih;
		}
		g.disableScissor();

		// Draggable scrollbar if tab content scrolls
		if (maxScroll > 1.0) {
			int trackX = dockX + dockW - 9;
			int trackH = viewportH;
			RetinaUiAssets.drawSmoothRoundedRect(g, trackX, listTop, 4, trackH, 2, 0x22FFFFFF);
			int thumbH = Math.max(20, Math.round(trackH * ((float) viewportH / totalH)));
			int thumbY = listTop + Math.round((trackH - thumbH) * (float) (dockScroll / maxScroll));
			boolean sbHover = mx >= trackX - 3 && mx <= trackX + 7 && my >= listTop && my <= listBottom;
			RetinaUiAssets.drawSmoothRoundedRect(g, trackX, thumbY, 4, thumbH, 2,
				(dragMode == DragMode.SCROLLBAR || sbHover) ? UiRenderHelper.YM_YELLOW : 0x99FFDB4D);
		}

		// Live contextual tooltip line right above the bottom buttons!
		String hintLine = !hoveredTooltip.isBlank() ? hoveredTooltip : "Наведите на любой пункт для подсказки";
		g.text(this.font, UiRenderHelper.fitUiText(this.font, hintLine, dockW - 24, UiRenderHelper.YM_TEXT_DIM),
			sx, dockY + dockH - 41, UiRenderHelper.YM_TEXT_DIM, false);

		int btnY = dockY + dockH - 27;
		int btnAreaW = dockW - 24;
		int halfW = (btnAreaW - 6) / 2;
		String leftLabel = switch (activeTab) {
			case HUD -> "Сброс HUD";
			case LYRICS -> "Тест 3D-слов";
			case AUDIO -> "Сброс всех";
			case MULTIPLAYER -> "Сброс сети";
		};
		boolean leftH = mx >= sx && mx <= sx + halfW && my >= btnY && my <= btnY + 20;
		UiRenderHelper.drawModernButton(g, this.font, sx, btnY, halfW, 20, 9,
			leftLabel, 0xFF1E1E25, 0xFF292932, UiRenderHelper.YM_TEXT, leftH);

		int doneX = sx + halfW + 6;
		boolean doneH = mx >= doneX && mx <= doneX + halfW && my >= btnY && my <= btnY + 20;
		UiRenderHelper.drawModernButton(g, this.font, doneX, btnY, halfW, 20, 9,
			"Готово", UiRenderHelper.YM_YELLOW, UiRenderHelper.YM_YELLOW_HOVER, 0xFF111114, doneH);
	}

	private void drawDockTab(GuiGraphicsExtractor g, int x, int y, int w, int h, String label, boolean selected, int mx, int my) {
		boolean hover = mx >= x && mx <= x + w && my >= y && my <= y + h;
		int bg = selected ? UiRenderHelper.YM_YELLOW : (hover ? 0xFF22222A : 0xFF18181E);
		int fg = selected ? 0xFF111114 : (hover ? UiRenderHelper.YM_TEXT : UiRenderHelper.YM_TEXT_MUTED);
		RetinaUiAssets.drawSmoothRoundedRect(g, x, y, w, h, 9, bg);
		MutableComponent c = UiRenderHelper.uiText(label, fg);
		g.text(this.font, c, x + (w - this.font.width(c)) / 2, y + 7, fg, false);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (!event.isLeftMouse()) return super.mouseClicked(event, doubleClick);
		double mx = event.x();
		double my = event.y();

		if (mx >= dockX && mx <= dockX + dockW && my >= dockY && my <= dockY + dockH) {
			int tabGap = 4;
			int tabW = (dockW - 18 - tabGap * 3) / 4;
			if (my >= dockY + 9 && my <= dockY + 30) {
				if (mx >= dockX + 9 && mx <= dockX + 9 + tabW) { activeTab = DockTab.HUD; dockScroll = targetDockScroll = 0.0; return true; }
				if (mx >= dockX + 9 + tabW + tabGap && mx <= dockX + 9 + tabW * 2 + tabGap) { activeTab = DockTab.LYRICS; dockScroll = targetDockScroll = 0.0; return true; }
				if (mx >= dockX + 9 + (tabW + tabGap) * 2 && mx <= dockX + 9 + tabW * 3 + tabGap * 2) { activeTab = DockTab.AUDIO; dockScroll = targetDockScroll = 0.0; return true; }
				if (mx >= dockX + 9 + (tabW + tabGap) * 3 && mx <= dockX + dockW - 9) { activeTab = DockTab.MULTIPLAYER; dockScroll = targetDockScroll = 0.0; return true; }
			}

			List<ControlItem> items = currentItems();
			int viewportH = Math.max(40, listBottom - listTop);
			double maxScroll = Math.max(0.0, totalListHeight(items) - viewportH);
			int sx = dockX + 12;
			int sw = dockW - (maxScroll > 1.0 ? 30 : 24);

			// Draggable scrollbar hit test
			if (maxScroll > 1.0 && mx >= dockX + dockW - 14 && mx <= dockX + dockW - 2 && my >= listTop && my <= listBottom) {
				dragMode = DragMode.SCROLLBAR;
				applyScrollbarDrag(my, maxScroll, viewportH);
				return true;
			}

			if (my >= listTop && my <= listBottom) {
				int curY = (int) Math.round(listTop - dockScroll);
				for (ControlItem item : items) {
					int ih = itemHeight(item);
					if (my >= curY && my <= curY + ih) {
						if (item instanceof ActionRowSpec row) {
							int n = row.buttons().size();
							int gap = 4;
							int bw = (sw - gap * (n - 1)) / Math.max(1, n);
							for (int i = 0; i < n; i++) {
								int bx = sx + i * (bw + gap);
								if (mx >= bx && mx <= bx + bw && my <= curY + 19) {
									row.buttons().get(i).onClick().run();
									return true;
								}
							}
						}
						if (item instanceof SliderSpec sl && mx >= sx - 4 && mx <= sx + sw + 4) {
							dragMode = DragMode.SLIDER;
							activeSlider = sl;
							activeSliderX = sx;
							activeSliderW = sw;
							updateActiveSlider(mx);
							return true;
						}
						if (item instanceof ToggleSpec tg && mx >= sx && mx <= sx + sw && my <= curY + 19) {
							tg.onClick().run();
							controller.config().save();
							return true;
						}
					}
					curY += ih;
				}
			}

			int btnY = dockY + dockH - 27;
			int halfW = (dockW - 24 - 6) / 2;
			if (my >= btnY && my <= btnY + 20) {
				if (mx >= sx && mx <= sx + halfW) {
					switch (activeTab) {
						case HUD -> {
							controller.config().resetHudDefaults();
							controller.config().save();
							hudRenderer.showToast("Настройки HUD сброшены", 2200L);
						}
						case LYRICS -> {
							if (onSpawnTestLyric != null) {
								onSpawnTestLyric.run();
								hudRenderer.showToast("Тестовые 3D-слова перед вами — обойдите их!", 2600L);
							}
						}
						case AUDIO -> {
							controller.config().resetAllKeepToken();
							controller.setVolume(controller.config().volume);
							controller.setBassBoost(controller.config().bassBoost);
							controller.applyEqPreset(controller.config().eqPreset);
							controller.applySpeedMode(controller.config().speedMode);
							controller.applyReverbPreset(controller.config().reverbPreset);
							controller.setSpatial8d(controller.config().audio8dMode);
							controller.setAutoNormalize(controller.config().audioAutoNormalize);
							controller.config().save();
							hudRenderer.showToast("Все настройки сброшены (аккаунт сохранён)", 2600L);
						}
						case MULTIPLAYER -> {
							controller.config().resetOverheadDefaults();
							controller.config().save();
							hudRenderer.showToast("Настройки плеера над головой сброшены", 2200L);
						}
					}
					return true;
				}
				if (mx >= sx + halfW + 6 && mx <= dockX + dockW - 12) {
					this.onClose();
					return true;
				}
			}
			return true;
		}

		MusicHudRenderer.HudBounds hb = hudRenderer.computeBounds(this.width, this.height);
		int cornerX = hb.x() + hb.width() - 5;
		int cornerY = hb.y() + hb.height() - 5;
		if (mx >= cornerX - 5 && mx <= cornerX + 15 && my >= cornerY - 5 && my <= cornerY + 15) {
			dragMode = DragMode.SCALE_HUD;
			resizeStartMouseX = mx;
			resizeStartMouseY = my;
			resizeStartScale = controller.config().hudScale;
			return true;
		}
		int edgeX = hb.x() + hb.width() - 2;
		int edgeY = hb.y() + hb.height() / 2 - 9;
		if (mx >= edgeX - 5 && mx <= edgeX + 10 && my >= edgeY - 4 && my <= edgeY + 22) {
			dragMode = DragMode.WIDTH_HUD;
			resizeStartMouseX = mx;
			resizeStartWidth = controller.config().hudWidth;
			return true;
		}
		if (hb.contains(mx, my)) {
			dragMode = DragMode.MOVE_HUD;
			dragGrabOffsetX = mx - hb.x();
			dragGrabOffsetY = my - hb.y();
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		NeonMusicConfig cfg = controller.config();
		double mx = event.x();
		double my = event.y();

		if (dragMode == DragMode.SCROLLBAR) {
			int viewportH = Math.max(40, listBottom - listTop);
			double maxScroll = Math.max(0.0, totalListHeight(currentItems()) - viewportH);
			applyScrollbarDrag(my, maxScroll, viewportH);
			return true;
		}
		if (dragMode == DragMode.SLIDER && activeSlider != null) {
			updateActiveSlider(mx);
			return true;
		}
		if (dragMode == DragMode.MOVE_HUD) {
			MusicHudRenderer.HudBounds hb = hudRenderer.computeBounds(this.width, this.height);
			int maxX = Math.max(1, this.width - hb.width());
			int maxY = Math.max(1, this.height - hb.height());
			double newX = Math.max(0.0, Math.min(maxX, mx - dragGrabOffsetX));
			double newY = Math.max(0.0, Math.min(maxY, my - dragGrabOffsetY));

			double centerX = (this.width - hb.width()) / 2.0;
			double centerY = (this.height - hb.height()) / 2.0;
			snappedCenterX = Math.abs(newX - centerX) < 8.0;
			snappedCenterY = Math.abs(newY - centerY) < 8.0;
			if (snappedCenterX) newX = centerX;
			if (snappedCenterY) newY = centerY;
			if (newX < 8.0) newX = 8.0;
			if (Math.abs(newX - (maxX - 8.0)) < 8.0) newX = Math.max(0.0, maxX - 8.0);
			if (newY < 8.0) newY = 8.0;
			if (Math.abs(newY - (maxY - 8.0)) < 8.0) newY = Math.max(0.0, maxY - 8.0);

			cfg.hudXPercent = (float) Math.max(0.0, Math.min(1.0, newX / maxX));
			cfg.hudYPercent = (float) Math.max(0.0, Math.min(1.0, newY / maxY));
			return true;
		}
		if (dragMode == DragMode.SCALE_HUD) {
			double delta = ((mx - resizeStartMouseX) + (my - resizeStartMouseY)) * 0.0045;
			cfg.hudScale = Math.max(0.55f, Math.min(2.0f, resizeStartScale + (float) delta));
			return true;
		}
		if (dragMode == DragMode.WIDTH_HUD) {
			double delta = (mx - resizeStartMouseX) / Math.max(0.5, cfg.hudScale);
			cfg.hudWidth = Math.max(165f, Math.min(340f, resizeStartWidth + (float) delta));
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	private void applyScrollbarDrag(double my, double maxScroll, int viewportH) {
		double frac = Math.max(0.0, Math.min(1.0, (my - listTop) / Math.max(1.0, viewportH)));
		targetDockScroll = frac * maxScroll;
		dockScroll = targetDockScroll;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (dragMode != DragMode.NONE) {
			dragMode = DragMode.NONE;
			activeSlider = null;
			snappedCenterX = false;
			snappedCenterY = false;
			controller.config().save();
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
		if (mx >= dockX && mx <= dockX + dockW && my >= dockY && my <= dockY + dockH) {
			targetDockScroll = Math.max(0.0, targetDockScroll - scrollY * 26.0);
			return true;
		}
		return super.mouseScrolled(mx, my, scrollX, scrollY);
	}

	private void updateActiveSlider(double mx) {
		if (activeSlider == null) return;
		float pct = (float) Math.max(0.0, Math.min(1.0, (mx - activeSliderX) / Math.max(1.0, activeSliderW)));
		float val = activeSlider.min() + pct * (activeSlider.max() - activeSlider.min());
		activeSlider.setter().accept(val);
		controller.config().clampAll();
	}

	@Override
	public void onClose() {
		controller.config().save();
		McCompat.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
