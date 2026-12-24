package com.neonmusic.mc.screen;

import com.mojang.blaze3d.platform.InputConstants;
import com.neonmusic.api.YandexAuthService;
import com.neonmusic.api.YandexMusicApi;
import com.neonmusic.api.model.AccountInfo;
import com.neonmusic.api.model.LyricsData;
import com.neonmusic.api.model.PlaylistInfo;
import com.neonmusic.api.model.TrackInfo;
import com.neonmusic.audio.Mp3AudioEngine;
import com.neonmusic.audio.MusicPlayerController;
import com.neonmusic.audio.WorldVibeDetector;
import com.neonmusic.config.ListeningHistoryStore;
import com.neonmusic.config.NeonMusicConfig;
import com.neonmusic.lyrics.SpecialTrackTheme;
import com.neonmusic.mc.CoverTextureManager;
import com.neonmusic.mc.compat.McCompat;
import com.neonmusic.mc.render.MusicHudRenderer;
import com.neonmusic.mc.render.RetinaUiAssets;
import com.neonmusic.mc.render.UiRenderHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.List;

/**
 * Authentic 2026 Yandex Music Desktop Hub inside Minecraft (v2.0):
 * - Interactive live Karaoke Lyrics tab with blurred album backdrop & click-to-seek
 * - Persistent Recently Played history tab + Search history & instant quick-chips
 * - Queue management (shuffle upcoming, clear, remove track, right-click "Play Next")
 * - Smooth momentum scrolling, click-current-to-pause fix, Spacebar play/pause shortcut
 */
public class MusicBrowserScreen extends Screen {
	private enum Tab {
		MY_WAVE("Моя волна", RetinaUiAssets.Icon.WAVE),
		LIKED("Мне нравится", RetinaUiAssets.Icon.HEART_FILLED),
		PLAYLISTS("Плейлисты", RetinaUiAssets.Icon.PLAYLIST),
		CHART("Чарт", RetinaUiAssets.Icon.CHART),
		SEARCH("Поиск", RetinaUiAssets.Icon.SEARCH),
		QUEUE("Очередь", RetinaUiAssets.Icon.QUEUE),
		RECENT("Недавние", RetinaUiAssets.Icon.NOTE),
		LYRICS("Текст", RetinaUiAssets.Icon.CUBE_3D);

		final String label;
		final RetinaUiAssets.Icon icon;
		Tab(String label, RetinaUiAssets.Icon icon) {
			this.label = label;
			this.icon = icon;
		}
	}

	private enum LikedSort {
		NEWEST("Новые"),
		SPECIAL_FIRST("3D-темы"),
		TITLE_AZ("А–Я"),
		SHORT_FIRST("Короткие");

		final String label;
		LikedSort(String label) { this.label = label; }
		LikedSort next() {
			LikedSort[] v = values();
			return v[(ordinal() + 1) % v.length];
		}
	}

	private record WaveVibe(String station, String label, int color) {}

	private static final List<WaveVibe> WAVE_VIBES = List.of(
		new WaveVibe("user:onyourwave", "Для вас", 0xFFFFDB4D),
		new WaveVibe("mood:energetic", "Бодрое", 0xFFFF5E78),
		new WaveVibe("mood:calm", "Спокойное", 0xFF54D2FF),
		new WaveVibe("activity:driving", "В дорогу", 0xFFFF9A3C),
		new WaveVibe("genre:rock", "Рок", 0xFFE64B3B),
		new WaveVibe("genre:electronics", "Электроника", 0xFFA26BFF),
		new WaveVibe("genre:hiphop", "Хип-хоп", 0xFF39D98A)
	);

	private static final List<String> DEFAULT_SEARCH_CHIPS = List.of(
		"forestdump Клановая жизнь", "Let It Snow", "Nirvana Smells Like Teen Spirit"
	);

	private final MusicPlayerController controller;
	private final YandexAuthService authService;
	private final CoverTextureManager covers;
	private final MusicHudRenderer hudRenderer;
	private final Runnable onSpawnTestLyric;

	private Tab activeTab = Tab.MY_WAVE;
	private LikedSort likedSort = LikedSort.NEWEST;
	private boolean recentShowTopHits = false;
	private PlaylistInfo openedPlaylist = null;
	private boolean loadingPlaylist = false;
	private List<TrackInfo> searchResults = List.of();
	private boolean searching = false;
	private boolean searchPerformed = false;
	private String lastSearchQuery = "";

	private EditBox searchBox;
	private double scrollOffset = 0.0;
	private double targetScrollOffset = 0.0;
	private long manualLyricsScrollUntilMs = 0L;

	private boolean draggingSeek = false;
	private boolean draggingVolume = false;
	private boolean showHelpOverlay = false;
	private boolean karaokeCinemaMode = false;

	private int winX, winY, winW, winH;
	private int sideW = 138;
	private int bottomH = 54;
	private int contentX, contentY, contentW, contentH;
	private int barY;
	private int volX, volY, volW;

	public MusicBrowserScreen(
		MusicPlayerController controller,
		YandexAuthService authService,
		CoverTextureManager covers,
		MusicHudRenderer hudRenderer,
		Runnable onSpawnTestLyric
	) {
		super(Component.literal("NeonMusic — Яндекс Музыка"));
		this.controller = controller;
		this.authService = authService;
		this.covers = covers;
		this.hudRenderer = hudRenderer;
		this.onSpawnTestLyric = onSpawnTestLyric;
	}

	@Override
	protected void init() {
		super.init();
		updateLayout();

		this.searchBox = new EditBox(this.font, contentX + 36, contentY + 42, Math.max(120, contentW - 118), 16, Component.literal("Поиск"));
		this.searchBox.setBordered(false);
		this.searchBox.setMaxLength(120);
		this.searchBox.setTextColor(UiRenderHelper.YM_TEXT);
		this.searchBox.setValue(lastSearchQuery);
		this.searchBox.setHint(UiRenderHelper.uiText("Трек, исполнитель или альбом...", UiRenderHelper.YM_TEXT_DIM));
		this.searchBox.setVisible(activeTab == Tab.SEARCH);
		this.addRenderableWidget(this.searchBox);

		if (controller.isLoggedIn() && controller.getLikedTracks().isEmpty() && !controller.isLibraryLoading()) {
			controller.refreshLibraryAsync();
		}
	}

	private void updateLayout() {
		winW = Math.min(656, Math.max(450, this.width - 28));
		winH = Math.min(420, Math.max(306, this.height - 20));
		winX = (this.width - winW) / 2;
		winY = (this.height - winH) / 2;
		sideW = Math.min(144, Math.max(118, winW / 4));
		contentX = winX + sideW;
		contentY = winY;
		contentW = winW - sideW;
		contentH = winH - bottomH;
		barY = winY + winH - bottomH;

		volW = 58;
		volX = winX + winW - volW - 16;
		volY = barY + 26;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		RetinaUiAssets.ensureInitialized();
		updateLayout();
		// Smooth momentum scroll interpolation
		scrollOffset += (targetScrollOffset - scrollOffset) * 0.28;
		if (Math.abs(targetScrollOffset - scrollOffset) < 0.25) scrollOffset = targetScrollOffset;

		if (searchBox != null) {
			boolean showBox = (activeTab == Tab.SEARCH || activeTab == Tab.LIKED);
			searchBox.setVisible(showBox);
			searchBox.setX(contentX + 34);
			searchBox.setY(contentY + 41);
			searchBox.setWidth(activeTab == Tab.LIKED ? Math.max(110, contentW - 56) : Math.max(110, contentW - 114));
			searchBox.setHint(UiRenderHelper.uiText(
				activeTab == Tab.LIKED ? "Быстрый фильтр по «Мне нравится»..." : "Трек, исполнитель или альбом...",
				UiRenderHelper.YM_TEXT_DIM));
		}

		g.fill(0, 0, this.width, this.height, 0x99060609);

		TrackInfo active = controller.getCurrentTrack();
		String coverUrl = active != null ? active.coverUrl(200) : null;
		CoverTextureManager.CoverEntry coverEntry = coverUrl != null ? covers.getOrLoad(coverUrl) : null;
		int accent = coverEntry != null ? coverEntry.primaryColor() : UiRenderHelper.YM_YELLOW;
		int accent2 = coverEntry != null ? coverEntry.secondaryColor() : UiRenderHelper.YM_LIKE_RED;
		float beat = controller.audio().getBeatEnergy();

		RetinaUiAssets.drawRadialGlow(g, winX + winW / 2, winY + winH / 2, winW / 2 + 40, winH / 2 + 30, 0x44000000);
		RetinaUiAssets.drawSmoothRoundedRect(g, winX, winY, winW, winH, 16, 0xFA0B0B0D);
		RetinaUiAssets.drawSmoothRoundedBorder(g, winX, winY, winW, winH, 16, 0x1DFFFFFF);

		renderSidebar(g);
		renderMainContent(g, active, coverEntry, accent, accent2, beat);
		renderBottomPlayerBar(g, active, coverEntry, accent, accent2);
		if (showHelpOverlay) {
			renderHotkeysModal(g);
		}

		super.extractRenderState(g);
	}

	private void renderSidebar(GuiGraphicsExtractor g) {
		int mx = g.mouseX();
		int my = g.mouseY();

		RetinaUiAssets.drawSmoothRoundedRect(g, winX + 1, winY + 1, sideW - 1, contentH - 1, 15, 0xFF121215);
		g.fill(winX + sideW - 1, winY + 10, winX + sideW, barY, 0x14FFFFFF);

		RetinaUiAssets.drawCircle(g, winX + 14, winY + 11, 18, UiRenderHelper.YM_YELLOW);
		RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.YANDEX_MARK, winX + 17, winY + 14, 12, 0xFF111114);
		g.text(this.font, UiRenderHelper.uiText("Музыка", UiRenderHelper.YM_TEXT), winX + 37, winY + 15, UiRenderHelper.YM_TEXT, false);

		AccountInfo acc = controller.getAccount();
		String accName = acc != null ? acc.bestName() : (controller.isAuthLoading() ? "Подключение..." : "Гость");
		int dotCol = controller.isLoggedIn() ? 0xFF39D98A : (controller.isAuthLoading() ? UiRenderHelper.YM_YELLOW : 0xFFFF5E78);
		RetinaUiAssets.drawCircle(g, winX + 15, winY + 34, 5, dotCol);
		g.text(this.font, UiRenderHelper.fitUiText(this.font, accName, sideW - 36, UiRenderHelper.YM_TEXT_MUTED),
			winX + 23, winY + 32, UiRenderHelper.YM_TEXT_MUTED, false);

		// Clean `?` Hotkey Cheatsheet button in top-right of sidebar
		int helpX = winX + sideW - 22;
		int helpY = winY + 12;
		boolean helpH = mx >= helpX && mx <= helpX + 15 && my >= helpY && my <= helpY + 15;
		RetinaUiAssets.drawCircle(g, helpX, helpY, 15, (showHelpOverlay || helpH) ? UiRenderHelper.YM_YELLOW : 0xFF1F1F26);
		g.text(this.font, UiRenderHelper.uiText("?", (showHelpOverlay || helpH) ? 0xFF111114 : UiRenderHelper.YM_TEXT_MUTED),
			helpX + 5, helpY + 4, (showHelpOverlay || helpH) ? 0xFF111114 : UiRenderHelper.YM_TEXT_MUTED, false);

		// 8 crisp navigation tabs
		int tabY = winY + 46;
		for (Tab tab : Tab.values()) {
			boolean selected = (tab == activeTab);
			boolean hovered = mx >= winX + 8 && mx <= winX + sideW - 8 && my >= tabY && my <= tabY + 19;
			if (selected) {
				RetinaUiAssets.drawSmoothRoundedRect(g, winX + 8, tabY, sideW - 16, 19, 7, 0xFF1F1F26);
			} else if (hovered) {
				RetinaUiAssets.drawSmoothRoundedRect(g, winX + 8, tabY, sideW - 16, 19, 7, 0xFF19191F);
			}
			int iconCol = selected ? UiRenderHelper.YM_YELLOW : (hovered ? UiRenderHelper.YM_TEXT : UiRenderHelper.YM_TEXT_MUTED);
			int txtCol = selected ? UiRenderHelper.YM_TEXT : (hovered ? UiRenderHelper.YM_TEXT : UiRenderHelper.YM_TEXT_MUTED);
			RetinaUiAssets.drawIcon(g, tab.icon, winX + 14, tabY + 4, 10, iconCol);
			g.text(this.font, UiRenderHelper.fitUiText(this.font, tab.label, sideW - 36, txtCol),
				winX + 29, tabY + 6, txtCol, false);
			tabY += 21;
		}

		// Bottom utility actions
		int utilY = barY - 46;
		drawSideUtilButton(g, winX + 8, utilY, sideW - 16, 19, RetinaUiAssets.Icon.SLIDERS, "HUD и 3D-текст", UiRenderHelper.YM_TEXT, mx, my);
		String authLabel = controller.isLoggedIn() ? "Выйти" : "Войти";
		drawSideUtilButton(g, winX + 8, utilY + 22, sideW - 16, 19, RetinaUiAssets.Icon.LOGOUT, authLabel, UiRenderHelper.YM_TEXT_MUTED, mx, my);
	}

	private void drawSideUtilButton(GuiGraphicsExtractor g, int x, int y, int w, int h, RetinaUiAssets.Icon icon, String label, int col, int mx, int my) {
		boolean hover = mx >= x && mx <= x + w && my >= y && my <= y + h;
		if (hover) {
			RetinaUiAssets.drawSmoothRoundedRect(g, x, y, w, h, 7, 0xFF1E1E24);
		}
		RetinaUiAssets.drawIcon(g, icon, x + 7, y + 4, 10, hover ? UiRenderHelper.YM_YELLOW : col);
		g.text(this.font, UiRenderHelper.fitUiText(this.font, label, w - 26, hover ? UiRenderHelper.YM_TEXT : col), x + 22, y + 5, hover ? UiRenderHelper.YM_TEXT : col, false);
	}

	private void renderMainContent(GuiGraphicsExtractor g, TrackInfo active, CoverTextureManager.CoverEntry coverEntry, int accent, int accent2, float beat) {
		int mx = g.mouseX();
		int my = g.mouseY();

		int headX = contentX + 16;
		if (activeTab == Tab.PLAYLISTS && openedPlaylist != null) {
			boolean backHover = mx >= headX - 2 && mx <= headX + 14 && my >= contentY + 11 && my <= contentY + 27;
			RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.BACK, headX, contentY + 13, 11, backHover ? UiRenderHelper.YM_YELLOW : UiRenderHelper.YM_TEXT);
			headX += 16;
		}

		String heading = switch (activeTab) {
			case MY_WAVE -> "Моя волна";
			case LIKED -> "Мне нравится";
			case PLAYLISTS -> openedPlaylist != null ? openedPlaylist.title() : "Плейлисты";
			case CHART -> "Чарт";
			case SEARCH -> "Поиск";
			case QUEUE -> "Очередь (" + controller.getQueueSnapshot().size() + ")";
			case RECENT -> recentShowTopHits ? "Мои Топ-хиты" : "Недавно слушали";
			case LYRICS -> "Текст песни";
		};
		g.text(this.font, UiRenderHelper.fitUiText(this.font, heading, contentW - 140, UiRenderHelper.YM_TEXT),
			headX, contentY + 14, UiRenderHelper.YM_TEXT, false);

		// Header contextual buttons (Queue shuffle/clear, Recent clear, or Library refresh)
		if (activeTab == Tab.QUEUE) {
			int clrX = contentX + contentW - 68;
			boolean clrH = mx >= clrX && mx <= clrX + 56 && my >= contentY + 10 && my <= contentY + 27;
			UiRenderHelper.drawModernButton(g, this.font, clrX, contentY + 10, 56, 17, 8,
				"Очистить", 0xFF1A1A21, 0xFF282832, UiRenderHelper.YM_TEXT_MUTED, clrH);

			int shfX = clrX - 74;
			boolean shfH = mx >= shfX && mx <= shfX + 68 && my >= contentY + 10 && my <= contentY + 27;
			UiRenderHelper.drawModernButton(g, this.font, shfX, contentY + 10, 68, 17, 8,
				"Перемешать", 0xFF1A1A21, 0xFF282832, UiRenderHelper.YM_YELLOW, shfH);
		} else if (activeTab == Tab.RECENT) {
			int rightBtnX = contentX + contentW - 12;
			if (recentShowTopHits) {
				if (!controller.getTopTracks(24).isEmpty()) {
					int playW = 68;
					rightBtnX = contentX + contentW - 12 - playW;
					boolean playH = mx >= rightBtnX && mx <= rightBtnX + playW && my >= contentY + 10 && my <= contentY + 27;
					UiRenderHelper.drawModernButton(g, this.font, rightBtnX, contentY + 10, playW, 17, 8,
						"Играть топ", UiRenderHelper.YM_YELLOW, UiRenderHelper.YM_YELLOW_HOVER, 0xFF111114, playH);
					rightBtnX -= 6;
				}
			} else if (!controller.getRecentTracks().isEmpty()) {
				int clrW = 56;
				rightBtnX = contentX + contentW - 12 - clrW;
				boolean clrH = mx >= rightBtnX && mx <= rightBtnX + clrW && my >= contentY + 10 && my <= contentY + 27;
				UiRenderHelper.drawModernButton(g, this.font, rightBtnX, contentY + 10, clrW, 17, 8,
					"Очистить", 0xFF1A1A21, 0xFF282832, UiRenderHelper.YM_TEXT_MUTED, clrH);
				rightBtnX -= 6;
			}
			int modeW = 66;
			int modeX = rightBtnX - modeW;
			boolean modeH = mx >= modeX && mx <= modeX + modeW && my >= contentY + 10 && my <= contentY + 27;
			UiRenderHelper.drawModernButton(g, this.font, modeX, contentY + 10, modeW, 17, 8,
				recentShowTopHits ? "Недавние" : "Топ-хиты",
				recentShowTopHits ? 0xFF1A1A21 : 0xFF23232D,
				0xFF2E2E3B, UiRenderHelper.YM_YELLOW, modeH);
		} else if (activeTab == Tab.LIKED) {
			int shfX = contentX + contentW - 180;
			boolean shfH = mx >= shfX && mx <= shfX + 74 && my >= contentY + 10 && my <= contentY + 27;
			UiRenderHelper.drawModernButton(g, this.font, shfX, contentY + 10, 74, 17, 8,
				"Вперемешку", 0xFF1A1A21, 0xFF282832, UiRenderHelper.YM_TEXT, shfH);

			int srtX = contentX + contentW - 102;
			boolean srtH = mx >= srtX && mx <= srtX + 66 && my >= contentY + 10 && my <= contentY + 27;
			UiRenderHelper.drawModernButton(g, this.font, srtX, contentY + 10, 66, 17, 8,
				likedSort.label, 0xFF1A1A21, 0xFF282832, UiRenderHelper.YM_YELLOW, srtH);

			int refX = contentX + contentW - 32;
			int refY = contentY + 10;
			boolean refHover = mx >= refX && mx <= refX + 20 && my >= refY && my <= refY + 20;
			if (refHover) RetinaUiAssets.drawCircle(g, refX, refY, 20, 0xFF1F1F26);
			RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.REFRESH, refX + 5, refY + 5, 10,
				controller.isLibraryLoading() ? UiRenderHelper.YM_YELLOW : (refHover ? UiRenderHelper.YM_TEXT : UiRenderHelper.YM_TEXT_MUTED));
		} else if (activeTab == Tab.PLAYLISTS && openedPlaylist != null && !openedPlaylist.tracks().isEmpty()) {
			int shfX = contentX + contentW - 110;
			boolean shfH = mx >= shfX && mx <= shfX + 74 && my >= contentY + 10 && my <= contentY + 27;
			UiRenderHelper.drawModernButton(g, this.font, shfX, contentY + 10, 74, 17, 8,
				"Вперемешку", UiRenderHelper.YM_YELLOW, UiRenderHelper.YM_YELLOW_HOVER, 0xFF111114, shfH);

			int refX = contentX + contentW - 32;
			int refY = contentY + 10;
			boolean refHover = mx >= refX && mx <= refX + 20 && my >= refY && my <= refY + 20;
			if (refHover) RetinaUiAssets.drawCircle(g, refX, refY, 20, 0xFF1F1F26);
			RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.REFRESH, refX + 5, refY + 5, 10,
				controller.isLibraryLoading() ? UiRenderHelper.YM_YELLOW : (refHover ? UiRenderHelper.YM_TEXT : UiRenderHelper.YM_TEXT_MUTED));
		} else if (activeTab == Tab.LYRICS) {
			int cmW = 58;
			int cmX = contentX + contentW - 12 - cmW;
			boolean cmH = mx >= cmX && mx <= cmX + cmW && my >= contentY + 10 && my <= contentY + 27;
			UiRenderHelper.drawModernButton(g, this.font, cmX, contentY + 10, cmW, 17, 8,
				karaokeCinemaMode ? "Список" : "Кино",
				karaokeCinemaMode ? UiRenderHelper.YM_YELLOW : 0xFF1A1A21,
				karaokeCinemaMode ? UiRenderHelper.YM_YELLOW_HOVER : 0xFF282832,
				karaokeCinemaMode ? 0xFF111114 : UiRenderHelper.YM_YELLOW, cmH);

			if (active != null) {
				int qW = 46;
				int qX = cmX - 5 - qW;
				boolean qH = mx >= qX && mx <= qX + qW && my >= contentY + 10 && my <= contentY + 27;
				UiRenderHelper.drawModernButton(g, this.font, qX, contentY + 10, qW, 17, 8,
					"Цитата", 0xFF1A1A21, 0xFF282832, 0xFF5EE7FF, qH);

				// Live per-track LRC sync calibration (-50ms / value / +50ms)
				int curTrackOff = controller.config().perTrackOffsets != null
					? controller.config().perTrackOffsets.getOrDefault(YandexMusicApi.stripAlbumId(active.id()), 0) : 0;
				int pW = 30;
				int pX = qX - 6 - pW;
				boolean pH = mx >= pX && mx <= pX + pW && my >= contentY + 10 && my <= contentY + 27;
				UiRenderHelper.drawModernButton(g, this.font, pX, contentY + 10, pW, 17, 8,
					"+50", 0xFF1A1A21, 0xFF282832, UiRenderHelper.YM_TEXT, pH);

				int vW = 40;
				int vX = pX - 3 - vW;
				boolean vH = mx >= vX && mx <= vX + vW && my >= contentY + 10 && my <= contentY + 27;
				String offLbl = (curTrackOff > 0 ? "+" : "") + curTrackOff + "мс";
				UiRenderHelper.drawModernButton(g, this.font, vX, contentY + 10, vW, 17, 8,
					offLbl, 0xFF16161D, 0xFF24242F,
					curTrackOff != 0 ? UiRenderHelper.YM_YELLOW : UiRenderHelper.YM_TEXT_MUTED, vH);

				int mW = 30;
				int mX = vX - 3 - mW;
				boolean mH = mx >= mX && mx <= mX + mW && my >= contentY + 10 && my <= contentY + 27;
				UiRenderHelper.drawModernButton(g, this.font, mX, contentY + 10, mW, 17, 8,
					"-50", 0xFF1A1A21, 0xFF282832, UiRenderHelper.YM_TEXT, mH);
			}
		} else {
			int refX = contentX + contentW - 32;
			int refY = contentY + 10;
			boolean refHover = mx >= refX && mx <= refX + 20 && my >= refY && my <= refY + 20;
			if (refHover) {
				RetinaUiAssets.drawCircle(g, refX, refY, 20, 0xFF1F1F26);
			}
			RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.REFRESH, refX + 5, refY + 5, 10,
				controller.isLibraryLoading() ? UiRenderHelper.YM_YELLOW : (refHover ? UiRenderHelper.YM_TEXT : UiRenderHelper.YM_TEXT_MUTED));
		}

		// Not logged in banner (allow Chart, Recent, Lyrics even before login)
		if (!controller.isLoggedIn() && activeTab != Tab.CHART && activeTab != Tab.RECENT && activeTab != Tab.LYRICS) {
			int bx = contentX + 16;
			int by = contentY + 46;
			int bw = contentW - 32;
			RetinaUiAssets.drawSmoothRoundedRect(g, bx, by, bw, 94, 14, 0xFF141419);
			RetinaUiAssets.drawSmoothRoundedBorder(g, bx, by, bw, 94, 14, 0x1EFFFFFF);
			g.text(this.font, UiRenderHelper.uiText("Подключите Яндекс Музыку", UiRenderHelper.YM_TEXT), bx + 16, by + 16, UiRenderHelper.YM_TEXT, false);
			g.text(this.font, UiRenderHelper.fitUiText(this.font, "Откроются Моя волна, лайки, плейлисты и 3D-тексты песен в мире", bw - 32, UiRenderHelper.YM_TEXT_MUTED),
				bx + 16, by + 32, UiRenderHelper.YM_TEXT_MUTED, false);

			boolean btnH = mx >= bx + 16 && mx <= bx + 178 && my >= by + 56 && my <= by + 80;
			UiRenderHelper.drawModernButton(g, this.font, bx + 16, by + 56, 162, 24, 12,
				"Войти через Яндекс ID", UiRenderHelper.YM_YELLOW, UiRenderHelper.YM_YELLOW_HOVER, 0xFF111114, btnH);
			return;
		}

		// Interactive Karaoke Lyrics full view!
		if (activeTab == Tab.LYRICS) {
			renderKaraokeLyricsTab(g, active, coverEntry, accent, accent2, mx, my);
			return;
		}

		int listTop = contentY + 36;
		if (activeTab == Tab.MY_WAVE) {
			renderMyWaveHeroStage(g, accent, accent2, beat, mx, my);
			listTop = contentY + 150;
		} else if (activeTab == Tab.SEARCH) {
			int sBoxX = contentX + 14;
			int sBoxY = contentY + 34;
			int sBoxW = contentW - 94;
			RetinaUiAssets.drawSmoothRoundedRect(g, sBoxX, sBoxY, sBoxW, 22, 11, 0xFF18181E);
			RetinaUiAssets.drawSmoothRoundedBorder(g, sBoxX, sBoxY, sBoxW, 22, 11, 0x1CFFFFFF);
			RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.SEARCH, sBoxX + 7, sBoxY + 6, 10, UiRenderHelper.YM_TEXT_MUTED);

			int btnX = sBoxX + sBoxW + 8;
			boolean sHover = mx >= btnX && mx <= btnX + 58 && my >= sBoxY && my <= sBoxY + 22;
			UiRenderHelper.drawModernButton(g, this.font, btnX, sBoxY, 58, 22, 11,
				searching ? "..." : "Найти", UiRenderHelper.YM_YELLOW, UiRenderHelper.YM_YELLOW_HOVER, 0xFF111114, sHover);

			// Search history & quick-starter chips row
			renderSearchChips(g, sBoxX, sBoxY + 27, contentW - 28, mx, my);
			listTop = contentY + 86;
		} else if (activeTab == Tab.LIKED) {
			int sBoxX = contentX + 14;
			int sBoxY = contentY + 34;
			int sBoxW = contentW - 28;
			RetinaUiAssets.drawSmoothRoundedRect(g, sBoxX, sBoxY, sBoxW, 22, 11, 0xFF18181E);
			RetinaUiAssets.drawSmoothRoundedBorder(g, sBoxX, sBoxY, sBoxW, 22, 11, 0x1CFFFFFF);
			RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.SEARCH, sBoxX + 7, sBoxY + 6, 10, UiRenderHelper.YM_TEXT_MUTED);
			listTop = contentY + 62;
		} else if (activeTab == Tab.RECENT) {
			renderListeningStatsBanner(g, contentX + 14, contentY + 34, contentW - 28);
			listTop = contentY + 66;
		}

		int listBottom = barY - 6;
		int listH = Math.max(20, listBottom - listTop);

		g.enableScissor(contentX + 4, listTop, contentX + contentW - 4, listBottom);
		int totalH;
		if (activeTab == Tab.PLAYLISTS && openedPlaylist == null) {
			totalH = renderPlaylistsList(g, listTop, listH, mx, my);
		} else {
			totalH = renderTrackList(g, getVisibleTrackList(), listTop, listH, mx, my);
		}
		g.disableScissor();

		// Sleek thin right scrollbar
		drawListScrollbar(g, contentX + contentW - 7, listTop, listH, totalH);
	}

	/**
	 * Apple/Yandex Music-style interactive synced Karaoke Lyrics stage with click-to-seek!
	 */
	private void renderKaraokeLyricsTab(
		GuiGraphicsExtractor g, TrackInfo active, CoverTextureManager.CoverEntry cover,
		int accent, int accent2, int mx, int my
	) {
		int bx = contentX + 12;
		int by = contentY + 34;
		int bw = contentW - 24;
		int bh = barY - by - 8;

		// Soft blurred album backdrop behind karaoke stage
		if (cover != null && cover.blurredBackdrop() != null) {
			RetinaUiAssets.blitFull(g, cover.blurredBackdrop(), bx, by, bw, bh, 0xD8FFFFFF);
		} else {
			RetinaUiAssets.drawSmoothRoundedRect(g, bx, by, bw, bh, 14, 0xFF121217);
		}
		RetinaUiAssets.drawSmoothRoundedBorder(g, bx, by, bw, bh, 14, 0x1EFFFFFF);

		if (active == null) {
			g.text(this.font, UiRenderHelper.uiText("Включите любой трек, чтобы увидеть живой текст", UiRenderHelper.YM_TEXT_MUTED),
				bx + 18, by + bh / 2 - 4, UiRenderHelper.YM_TEXT_MUTED, false);
			return;
		}

		// Mini track header inside karaoke card
		MusicHudRenderer.drawCoverArt(g, bx + 12, by + 10, 30, cover, accent, accent2);
		g.text(this.font, UiRenderHelper.fitUiText(this.font, active.title(), bw - 140, UiRenderHelper.YM_TEXT),
			bx + 50, by + 13, UiRenderHelper.YM_TEXT, false);
		int bpm = controller.audio().getEstimatedBpm();
		String artistLine = bpm > 0 ? (active.artistsDisplay() + "  •  " + bpm + " BPM") : active.artistsDisplay();
		g.text(this.font, UiRenderHelper.fitUiText(this.font, artistLine, bw - 140, UiRenderHelper.YM_TEXT_MUTED),
			bx + 50, by + 25, UiRenderHelper.YM_TEXT_MUTED, false);

		// Special 3D theme pill for all 23 curated tracks!
		SpecialTrackTheme theme = SpecialTrackTheme.detect(active);
		if (theme != SpecialTrackTheme.NONE) {
			String badge = theme.displayBadge();
			MutableComponent bc = UiRenderHelper.uiText(badge, 0xFF111114);
			int pillW = this.font.width(bc) + 14;
			RetinaUiAssets.drawSmoothRoundedRect(g, bx + bw - pillW - 12, by + 16, pillW, 17, 8, UiRenderHelper.YM_YELLOW);
			g.text(this.font, bc, bx + bw - pillW - 5, by + 20, 0xFF111114, false);
		}

		g.fill(bx + 12, by + 46, bx + bw - 12, by + 47, 0x1CFFFFFF);

		LyricsData lyrics = controller.getCurrentLyrics();
		int lyrTop = by + 52;
		int lyrBottom = by + bh - 10;
		int lyrH = Math.max(40, lyrBottom - lyrTop);

		if (lyrics == null || lyrics.isEmpty()) {
			g.text(this.font, UiRenderHelper.uiText("Для этого трека текст пока не загружен или отсутствует", UiRenderHelper.YM_TEXT_MUTED),
				bx + 18, lyrTop + 16, UiRenderHelper.YM_TEXT_MUTED, false);
			return;
		}

		boolean idMatches = YandexMusicApi.stripAlbumId(active.id()).equals(lyrics.trackId());
		int activeIdx = -1;
		if (idMatches && active.id().equals(controller.audio().getPlayingTrackId())) {
			long syncPos = controller.audio().getPositionMs() + controller.config().getEffectiveLyricOffsetMs(active.id());
			activeIdx = lyrics.findActiveLineIndex(syncPos);
		}

		int rowH = 22;
		int totalH = lyrics.lines().size() * rowH;

		if (karaokeCinemaMode) {
			renderKaraokeCinemaStage(g, lyrics, activeIdx, bx, lyrTop, bw, lyrH, accent, accent2);
			return;
		}
		// Smoothly auto-center active karaoke line unless user scrolled manually recently
		if (activeIdx >= 0 && System.currentTimeMillis() > manualLyricsScrollUntilMs) {
			double desired = activeIdx * rowH - lyrH * 0.38;
			targetScrollOffset = Math.max(0.0, Math.min(Math.max(0.0, totalH - lyrH + 16), desired));
		}
		clampScroll(totalH, lyrH);

		g.enableScissor(bx + 6, lyrTop, bx + bw - 6, lyrBottom);
		for (int i = 0; i < lyrics.lines().size(); i++) {
			int ry = (int) Math.round(lyrTop + i * rowH - scrollOffset);
			if (ry + rowH < lyrTop || ry > lyrBottom) continue;

			LyricsData.LyricLine line = lyrics.lines().get(i);
			boolean isAct = (i == activeIdx);
			boolean isPast = (activeIdx >= 0 && i < activeIdx);
			boolean hover = lyrics.synced() && mx >= bx + 10 && mx <= bx + bw - 14 && my >= ry && my <= ry + rowH - 2
				&& my >= lyrTop && my <= lyrBottom;

			if (isAct) {
				RetinaUiAssets.drawSmoothRoundedRect(g, bx + 10, ry - 1, bw - 22, rowH - 2, 7, 0x26FFDB4D);
			} else if (hover) {
				RetinaUiAssets.drawSmoothRoundedRect(g, bx + 10, ry - 1, bw - 22, rowH - 2, 7, 0x18FFFFFF);
			}

			int col = isAct ? UiRenderHelper.YM_YELLOW
				: (hover ? UiRenderHelper.YM_TEXT : (isPast ? 0x99B4B4C4 : 0xCCEEEEF6));
			String prefix = (hover && lyrics.synced()) ? UiRenderHelper.formatTime(line.startMs()) + "  " : "";
			g.text(this.font, UiRenderHelper.fitUiText(this.font, prefix + line.text(), bw - 34, col),
				bx + 18, ry + 5, col, false);
		}
		g.disableScissor();

		drawListScrollbar(g, bx + bw - 7, lyrTop, lyrH, totalH);
	}

	private void renderKaraokeCinemaStage(
		GuiGraphicsExtractor g, LyricsData lyrics, int activeIdx,
		int bx, int top, int bw, int h, int accent, int accent2
	) {
		float beat = controller.audio().getBeatEnergy();
		int cx = bx + bw / 2;
		int cy = top + h / 2;

		g.enableScissor(bx + 4, top, bx + bw - 4, top + h);
		double t = System.currentTimeMillis() * 0.0011;
		int glowR = 85 + Math.round(beat * 32);
		RetinaUiAssets.drawRadialGlow(g, cx + (int) (Math.cos(t) * 34), cy - 8, glowR, glowR / 2, UiRenderHelper.withAlpha(accent, 0.28f));
		RetinaUiAssets.drawRadialGlow(g, cx - (int) (Math.cos(t) * 34), cy + 10, glowR, glowR / 2, UiRenderHelper.withAlpha(accent2, 0.22f));

		int idx = Math.max(0, Math.min(lyrics.lines().size() - 1, activeIdx < 0 ? 0 : activeIdx));
		String prevText = idx > 0 ? lyrics.lines().get(idx - 1).text() : "";
		String curText = lyrics.lines().get(idx).text();
		String nextText = idx + 1 < lyrics.lines().size() ? lyrics.lines().get(idx + 1).text() : "";

		if (!prevText.isBlank()) {
			MutableComponent pc = UiRenderHelper.fitUiText(this.font, prevText, bw - 36, 0x88CCCCCC);
			g.text(this.font, pc, cx - this.font.width(pc) / 2, cy - 34, 0x88CCCCCC, false);
		}

		// Large glowing centered active karaoke line (1.35x scale!)
		float sc = 1.32f + beat * 0.07f;
		MutableComponent cc = UiRenderHelper.fitUiText(this.font, curText, Math.round((bw - 34) / sc), UiRenderHelper.YM_YELLOW);
		int cw = this.font.width(cc);
		g.pose().pushMatrix();
		g.pose().translate(cx, cy - 4);
		g.pose().scale(sc, sc);
		g.text(this.font, cc, -cw / 2, -4, UiRenderHelper.YM_YELLOW, true);
		g.pose().popMatrix();

		if (!nextText.isBlank()) {
			MutableComponent nc = UiRenderHelper.fitUiText(this.font, nextText, bw - 36, 0xAAEEEEF6);
			g.text(this.font, nc, cx - this.font.width(nc) / 2, cy + 26, 0xAAEEEEF6, false);
		}
		g.disableScissor();
	}

	private void renderListeningStatsBanner(GuiGraphicsExtractor g, int bx, int by, int bw) {
		RetinaUiAssets.drawSmoothRoundedRect(g, bx, by, bw, 24, 9, 0xFF15151C);
		RetinaUiAssets.drawSmoothRoundedBorder(g, bx, by, bw, 24, 9, 0x22FFDB4D);
		long plays = controller.getTotalPlays();
		String durStr = ListeningHistoryStore.formatListeningDuration(controller.getTotalListeningSeconds());
		ListeningHistoryStore.TopArtist topArtist = controller.getTopArtist();
		String summary = plays <= 0L
			? "Ваша статистика прослушиваний появится после первого трека"
			: ("Прослушано: " + plays + "  •  Время: " + durStr
				+ (topArtist != null ? ("  •  Топ: " + topArtist.name()) : ""));
		RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.CHART, bx + 8, by + 7, 10, UiRenderHelper.YM_YELLOW);
		g.text(this.font, UiRenderHelper.fitUiText(this.font, summary, bw - 30, UiRenderHelper.YM_TEXT),
			bx + 23, by + 8, UiRenderHelper.YM_TEXT, false);
	}

	private int getTrackListTop() {
		return switch (activeTab) {
			case MY_WAVE -> contentY + 150;
			case SEARCH -> contentY + 86;
			case LIKED -> contentY + 62;
			case RECENT -> contentY + 66;
			default -> contentY + 36;
		};
	}

	private List<String> getSearchChips() {
		List<String> recent = controller.config().recentSearches;
		return (recent != null && !recent.isEmpty()) ? recent : DEFAULT_SEARCH_CHIPS;
	}

	private void renderSearchChips(GuiGraphicsExtractor g, int startX, int y, int maxW, int mx, int my) {
		int cx = startX;
		for (String chip : getSearchChips()) {
			String shortLabel = chip.length() > 24 ? chip.substring(0, 22) + "…" : chip;
			MutableComponent c = UiRenderHelper.uiText(shortLabel, UiRenderHelper.YM_TEXT_MUTED);
			int cw = this.font.width(c) + 14;
			if (cx + cw > startX + maxW) break;
			boolean hover = mx >= cx && mx <= cx + cw && my >= y && my <= y + 17;
			RetinaUiAssets.drawSmoothRoundedRect(g, cx, y, cw, 17, 8, hover ? 0xFF262630 : 0xFF16161C);
			g.text(this.font, UiRenderHelper.uiText(shortLabel, hover ? UiRenderHelper.YM_YELLOW : UiRenderHelper.YM_TEXT_MUTED),
				cx + 7, y + 5, hover ? UiRenderHelper.YM_YELLOW : UiRenderHelper.YM_TEXT_MUTED, false);
			cx += cw + 5;
		}
	}

	private void renderMyWaveHeroStage(GuiGraphicsExtractor g, int accent, int accent2, float beat, int mx, int my) {
		int bx = contentX + 14;
		int by = contentY + 34;
		int bw = contentW - 28;
		int bh = 84;

		RetinaUiAssets.drawSmoothRoundedRect(g, bx, by, bw, bh, 14, 0xFF111115);

		g.enableScissor(bx + 2, by + 2, bx + bw - 2, by + bh - 2);
		double t = System.currentTimeMillis() * 0.0012;
		int cx = bx + bw / 2;
		int cy = by + bh / 2;
		int beatGrow = Math.round(beat * 26);

		int orb1X = cx + (int) (Math.cos(t) * 44);
		int orb1Y = cy + (int) (Math.sin(t * 1.3) * 16);
		int orb2X = cx + (int) (Math.cos(t * 0.8 + 2.2) * 52);
		int orb2Y = cy + (int) (Math.sin(t * 1.1 + 1.4) * 18);
		int orb3X = cx + (int) (Math.cos(t * 1.15 + 4.3) * 38);
		int orb3Y = cy + (int) (Math.sin(t * 0.9 + 3.0) * 14);

		int c1 = controller.isWaveMode() ? accent : UiRenderHelper.YM_YELLOW;
		int c2 = controller.isWaveMode() ? accent2 : 0xFFFF4E79;
		int c3 = 0xFF7B5CFF;

		RetinaUiAssets.drawRadialGlow(g, orb1X, orb1Y, 90 + beatGrow, 54 + beatGrow / 2, UiRenderHelper.withAlpha(c1, 0.34f));
		RetinaUiAssets.drawRadialGlow(g, orb2X, orb2Y, 85 + beatGrow, 52 + beatGrow / 2, UiRenderHelper.withAlpha(c2, 0.28f));
		RetinaUiAssets.drawRadialGlow(g, orb3X, orb3Y, 75 + beatGrow, 48 + beatGrow / 2, UiRenderHelper.withAlpha(c3, 0.24f));
		g.disableScissor();

		RetinaUiAssets.drawSmoothRoundedBorder(g, bx, by, bw, bh, 14, 0x1AFFFFFF);

		int playS = 36;
		int playX = bx + 20;
		int playY = by + (bh - playS) / 2;
		boolean heroHover = mx >= bx && mx <= bx + bw && my >= by && my <= by + bh;

		RetinaUiAssets.drawRadialGlow(g, playX + playS / 2, playY + playS / 2, 30 + beatGrow / 3, 30 + beatGrow / 3, 0x44FFDB4D);
		RetinaUiAssets.drawCircle(g, playX, playY, playS, heroHover ? UiRenderHelper.YM_YELLOW_HOVER : UiRenderHelper.YM_YELLOW);
		boolean wavePlaying = controller.isWaveMode() && controller.audio().isPlaying();
		RetinaUiAssets.drawIcon(g, wavePlaying ? RetinaUiAssets.Icon.PAUSE : RetinaUiAssets.Icon.PLAY,
			playX + (wavePlaying ? 10 : 12), playY + 10, 16, 0xFF111114);

		boolean waveActiveTrack = controller.isWaveMode() && controller.getCurrentTrack() != null;
		int disW = 66, disH = 22;
		int disX = bx + bw - disW - 14;
		int disY = by + (bh - disH) / 2;
		boolean disHover = waveActiveTrack && mx >= disX && mx <= disX + disW && my >= disY && my <= disY + disH;

		g.text(this.font, UiRenderHelper.uiText("Моя волна", UiRenderHelper.YM_TEXT), playX + 48, by + 26, UiRenderHelper.YM_TEXT, false);
		String sub = controller.isWaveMode()
			? "Играет поток: " + controller.getCurrentContextName()
			: "Бесконечный поток музыки под ваш вкус";
		g.text(this.font, UiRenderHelper.fitUiText(this.font, sub, bw - (waveActiveTrack ? 162 : 82), UiRenderHelper.YM_TEXT_MUTED),
			playX + 48, by + 42, UiRenderHelper.YM_TEXT_MUTED, false);

		if (waveActiveTrack) {
			UiRenderHelper.drawModernButton(g, this.font, disX, disY, disW, disH, 11,
				"× Не моё", 0x991C1C24, 0xCCFF4663, disHover ? 0xFFFFFFFF : UiRenderHelper.YM_TEXT_MUTED, disHover);
		}

		int chipX = bx;
		int chipY = by + bh + 9;
		// Dynamic Minecraft World DJ chip ("Под мир: Ночь/Дождь/Незер/Энд/В пути")
		WorldVibeDetector.SuggestedVibe worldVibe = WorldVibeDetector.resolveVibe(McCompat.captureWorldContext());
		{
			MutableComponent wv = UiRenderHelper.uiText(worldVibe.chipLabel(), UiRenderHelper.YM_TEXT);
			int cw = this.font.width(wv) + 20;
			if (chipX + cw <= bx + bw) {
				boolean active = controller.isWaveMode() && worldVibe.displayName().equals(controller.getCurrentContextName());
				boolean hover = mx >= chipX && mx <= chipX + cw && my >= chipY && my <= chipY + 19;
				int bg = active ? worldVibe.accentColor() : (hover ? 0xFF262634 : 0xFF181822);
				int fg = active ? 0xFF111114 : (hover ? UiRenderHelper.YM_TEXT : worldVibe.accentColor());
				RetinaUiAssets.drawSmoothRoundedRect(g, chipX, chipY, cw, 19, 9, bg);
				RetinaUiAssets.drawSmoothRoundedBorder(g, chipX, chipY, cw, 19, 9, UiRenderHelper.withAlpha(worldVibe.accentColor(), 0.55f));
				RetinaUiAssets.drawCircle(g, chipX + 6, chipY + 7, 5, active ? 0xFF111114 : worldVibe.accentColor());
				g.text(this.font, UiRenderHelper.uiText(worldVibe.chipLabel(), fg), chipX + 14, chipY + 6, fg, false);
				chipX += cw + 5;
			}
		}
		for (WaveVibe vibe : WAVE_VIBES) {
			MutableComponent vc = UiRenderHelper.uiText(vibe.label(), UiRenderHelper.YM_TEXT);
			int cw = this.font.width(vc) + 16;
			if (chipX + cw > bx + bw) break;
			boolean active = controller.isWaveMode() && vibe.station().equals(controller.getWaveStation());
			boolean hover = mx >= chipX && mx <= chipX + cw && my >= chipY && my <= chipY + 19;
			int bg = active ? UiRenderHelper.YM_YELLOW : (hover ? 0xFF23232B : 0xFF16161B);
			int fg = active ? 0xFF111114 : (hover ? UiRenderHelper.YM_TEXT : UiRenderHelper.YM_TEXT_MUTED);
			RetinaUiAssets.drawSmoothRoundedRect(g, chipX, chipY, cw, 19, 9, bg);
			g.text(this.font, UiRenderHelper.uiText(vibe.label(), fg), chipX + 8, chipY + 6, fg, false);
			chipX += cw + 5;
		}
	}

	private int renderPlaylistsList(GuiGraphicsExtractor g, int listTop, int listH, int mx, int my) {
		List<PlaylistInfo> pls = controller.getPlaylists();
		if (pls.isEmpty()) {
			String msg = controller.isLibraryLoading() ? "Загрузка плейлистов..." : "Плейлисты не найдены";
			g.text(this.font, UiRenderHelper.uiText(msg, UiRenderHelper.YM_TEXT_MUTED), contentX + 16, listTop + 14, UiRenderHelper.YM_TEXT_MUTED, false);
			return 0;
		}
		int rowH = 40;
		int totalH = pls.size() * rowH;
		clampScroll(totalH, listH);

		for (int i = 0; i < pls.size(); i++) {
			int ry = (int) Math.round(listTop + i * rowH - scrollOffset);
			if (ry + rowH < listTop || ry > listTop + listH) continue;
			PlaylistInfo pl = pls.get(i);
			int rx = contentX + 12;
			int rw = contentW - 26;
			boolean hover = mx >= rx && mx <= rx + rw && my >= ry && my <= ry + rowH - 3 && my >= listTop && my <= listTop + listH;
			if (hover) {
				RetinaUiAssets.drawSmoothRoundedRect(g, rx, ry, rw, rowH - 4, 9, 0xFF1B1B21);
			}

			String covUrl = pl.coverUrl(100);
			CoverTextureManager.CoverEntry cov = covUrl != null ? covers.getOrLoad(covUrl) : null;
			MusicHudRenderer.drawCoverArt(g, rx + 5, ry + 4, 28, cov, UiRenderHelper.YM_YELLOW, UiRenderHelper.YM_LIKE_RED);

			g.text(this.font, UiRenderHelper.fitUiText(this.font, pl.title(), rw - 54, UiRenderHelper.YM_TEXT),
				rx + 42, ry + 8, UiRenderHelper.YM_TEXT, false);
			g.text(this.font, UiRenderHelper.uiText(pl.trackCount() + " треков", UiRenderHelper.YM_TEXT_MUTED),
				rx + 42, ry + 20, UiRenderHelper.YM_TEXT_MUTED, false);
		}
		return totalH;
	}

	private int renderTrackList(GuiGraphicsExtractor g, List<TrackInfo> tracks, int listTop, int listH, int mx, int my) {
		if (loadingPlaylist || searching) {
			g.text(this.font, UiRenderHelper.uiText("Загрузка...", UiRenderHelper.YM_TEXT_MUTED), contentX + 16, listTop + 14, UiRenderHelper.YM_TEXT_MUTED, false);
			return 0;
		}
		if (tracks.isEmpty()) {
			String emptyMsg = switch (activeTab) {
				case MY_WAVE -> "Нажмите Play выше, чтобы запустить «Мою волну»";
				case SEARCH -> searchPerformed
					? "По запросу «" + lastSearchQuery + "» ничего не найдено"
					: "Введите название трека или нажмите быстрый чип выше";
				case QUEUE -> "Очередь пока пуста • ПКМ по любому треку — «Играть следующим»";
				case RECENT -> recentShowTopHits
					? "Топ-хиты появятся, когда вы послушаете несколько треков"
					: "История пуста — включите любой трек, и он сохранится здесь";
				default -> controller.isLibraryLoading() ? "Загружаем медиатеку..." : "Нет треков";
			};
			g.text(this.font, UiRenderHelper.fitUiText(this.font, emptyMsg, contentW - 32, UiRenderHelper.YM_TEXT_MUTED),
				contentX + 16, listTop + 14, UiRenderHelper.YM_TEXT_MUTED, false);
			return 0;
		}

		int rowH = 36;
		int totalH = tracks.size() * rowH;
		clampScroll(totalH, listH);
		TrackInfo playingTrack = controller.getCurrentTrack();

		for (int i = 0; i < tracks.size(); i++) {
			int ry = (int) Math.round(listTop + i * rowH - scrollOffset);
			if (ry + rowH < listTop || ry > listTop + listH) continue;

			TrackInfo t = tracks.get(i);
			int rx = contentX + 12;
			int rw = contentW - 26;
			boolean isCurrent = playingTrack != null && playingTrack.id().equals(t.id());
			boolean hover = mx >= rx && mx <= rx + rw && my >= ry && my <= ry + rowH - 3 && my >= listTop && my <= listTop + listH;

			if (isCurrent) {
				RetinaUiAssets.drawSmoothRoundedRect(g, rx, ry, rw, rowH - 3, 8, 0xFF1D1D24);
			} else if (hover) {
				RetinaUiAssets.drawSmoothRoundedRect(g, rx, ry, rw, rowH - 3, 8, 0xFF17171D);
			}

			int covX = rx + 5;
			int covY = ry + 4;
			int covS = 25;
			String covUrl = t.coverUrl(100);
			CoverTextureManager.CoverEntry cov = covUrl != null ? covers.getOrLoad(covUrl) : null;
			MusicHudRenderer.drawCoverArt(g, covX, covY, covS, cov, UiRenderHelper.YM_YELLOW, UiRenderHelper.YM_LIKE_RED);
			if (hover || isCurrent) {
				RetinaUiAssets.drawSmoothRoundedRect(g, covX, covY, covS, covS, 5, 0x99000000);
				boolean activePlaying = isCurrent && controller.audio().isPlaying();
				RetinaUiAssets.drawIcon(g, activePlaying ? RetinaUiAssets.Icon.PAUSE : RetinaUiAssets.Icon.PLAY,
					covX + 7, covY + 7, 11, isCurrent ? UiRenderHelper.YM_YELLOW : 0xFFFFFFFF);
			}

			// Duration (or remove X button when hovering a Queue row!)
			String dur = UiRenderHelper.formatTime(t.durationMs());
			MutableComponent durC = UiRenderHelper.uiText(dur, UiRenderHelper.YM_TEXT_MUTED);
			int durW = this.font.width(durC);
			if (activeTab == Tab.QUEUE && hover) {
				MutableComponent rm = UiRenderHelper.uiText("×", 0xFFFF6B7A);
				g.text(this.font, rm, rx + rw - 14, ry + 12, 0xFFFF6B7A, false);
			} else {
				g.text(this.font, durC, rx + rw - 10 - durW, ry + 12, UiRenderHelper.YM_TEXT_MUTED, false);
			}

			boolean liked = controller.isTrackLiked(t);
			int heartX = rx + rw - 28 - durW;
			if (liked || hover) {
				RetinaUiAssets.drawIcon(g, liked ? RetinaUiAssets.Icon.HEART_FILLED : RetinaUiAssets.Icon.HEART_OUTLINE,
					heartX, ry + 11, 11, liked ? UiRenderHelper.YM_LIKE_RED : UiRenderHelper.YM_TEXT_MUTED);
			}

			int rightReserve = durW + 38;
			int badgeAnchorX = heartX - 6;
			if (activeTab == Tab.RECENT && recentShowTopHits) {
				int plays = controller.getTrackPlayCount(t);
				if (plays > 0) {
					String cntStr = plays + "×";
					MutableComponent cntC = UiRenderHelper.uiText(cntStr, UiRenderHelper.YM_YELLOW);
					int pillW = this.font.width(cntC) + 10;
					int pillX = badgeAnchorX - pillW;
					RetinaUiAssets.drawSmoothRoundedRect(g, pillX, ry + 9, pillW, 14, 7, 0x28FFDB4D);
					g.text(this.font, cntC, pillX + 5, ry + 12, UiRenderHelper.YM_YELLOW, false);
					badgeAnchorX = pillX - 4;
					rightReserve += pillW + 8;
				}
			}
			boolean isSpecial = SpecialTrackTheme.detect(t) != SpecialTrackTheme.NONE;
			if (t.hasSyncedLyrics() || isSpecial) {
				RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.CUBE_3D, badgeAnchorX - 12, ry + 11, 10,
					isSpecial ? 0xFFFF5E78 : 0x99FFDB4D);
				rightReserve += 22;
			}

			int titleCol = isCurrent ? UiRenderHelper.YM_YELLOW : UiRenderHelper.YM_TEXT;
			int textMaxW = Math.max(40, rw - 40 - rightReserve);
			g.text(this.font, UiRenderHelper.fitUiText(this.font, t.title(), textMaxW, titleCol),
				rx + 38, ry + 6, titleCol, false);
			g.text(this.font, UiRenderHelper.fitUiText(this.font, t.artistsDisplay(), textMaxW, UiRenderHelper.YM_TEXT_MUTED),
				rx + 38, ry + 18, UiRenderHelper.YM_TEXT_MUTED, false);
		}
		return totalH;
	}

	private void drawListScrollbar(GuiGraphicsExtractor g, int trackX, int top, int viewH, int totalH) {
		double maxScroll = Math.max(0.0, totalH - viewH + 12);
		if (maxScroll <= 2.0) return;
		RetinaUiAssets.drawSmoothRoundedRect(g, trackX, top, 3, viewH, 1, 0x1CFFFFFF);
		int thumbH = Math.max(18, Math.round(viewH * ((float) viewH / Math.max(1, totalH))));
		int thumbY = top + Math.round((viewH - thumbH) * (float) (scrollOffset / maxScroll));
		RetinaUiAssets.drawSmoothRoundedRect(g, trackX, thumbY, 3, thumbH, 1, 0x88FFDB4D);
	}

	private void renderBottomPlayerBar(
		GuiGraphicsExtractor g, TrackInfo active, CoverTextureManager.CoverEntry cover,
		int accent, int accent2
	) {
		int mx = g.mouseX();
		int my = g.mouseY();

		RetinaUiAssets.drawSmoothRoundedRect(g, winX + 1, barY, winW - 2, bottomH - 1, 14, 0xFF131317);

		Mp3AudioEngine audio = controller.audio();
		long posMs = active != null ? audio.getPositionMs() : 0L;
		long durMs = active != null ? Math.max(1L, active.durationMs()) : 1L;
		float progress = active != null ? Math.min(1.0f, (float) posMs / durMs) : 0.0f;
		boolean seekHover = active != null && mx >= winX + 4 && mx <= winX + winW - 4 && my >= barY - 4 && my <= barY + 8;
		int seekH = (seekHover || draggingSeek) ? 4 : 2;
		int seekY = barY - (seekH - 2) / 2;
		UiRenderHelper.drawProgressBar(g, winX + 6, seekY, winW - 12, seekH,
			progress, 0x22FFFFFF, UiRenderHelper.YM_YELLOW, seekHover || draggingSeek);

		// A-B Chorus Loop visual markers on seekbar (v1.3.4)
		if (active != null && audio.getLoopStartMs() >= 0L) {
			float aFrac = Math.max(0.0f, Math.min(1.0f, (float) audio.getLoopStartMs() / durMs));
			int aX = winX + 6 + Math.round((winW - 12) * aFrac);
			if (audio.isLoopActive()) {
				float bFrac = Math.max(aFrac, Math.min(1.0f, (float) audio.getLoopEndMs() / durMs));
				int bX = winX + 6 + Math.round((winW - 12) * bFrac);
				g.fill(aX, seekY, Math.max(aX + 2, bX), seekY + seekH, 0xCC5EE7FF);
				g.fill(bX - 1, seekY - 2, bX + 1, seekY + seekH + 2, 0xFF5EE7FF);
			}
			g.fill(aX - 1, seekY - 2, aX + 1, seekY + seekH + 2, 0xFF5EE7FF);
		}

		int covX = winX + 12;
		int covY = barY + 10;
		MusicHudRenderer.drawCoverArt(g, covX, covY, 34, cover, accent, accent2);

		int cx = winX + winW / 2;
		int iconY = barY + 20;
		int radioX = cx - 80;
		int likeX = cx - 98;
		int metaX = covX + 42;
		int metaW = Math.max(44, (likeX - 10) - metaX);

		String title = active != null ? active.title() : "Ничего не играет";
		String artist = active != null ? active.artistsDisplay() : "Выберите трек или Мою волну";
		g.text(this.font, UiRenderHelper.fitUiText(this.font, title, metaW, UiRenderHelper.YM_TEXT), metaX, barY + 14, UiRenderHelper.YM_TEXT, false);
		g.text(this.font, UiRenderHelper.fitUiText(this.font, artist, metaW, UiRenderHelper.YM_TEXT_MUTED), metaX, barY + 26, UiRenderHelper.YM_TEXT_MUTED, false);

		boolean liked = controller.isTrackLiked(active);
		boolean likeH = mx >= likeX - 3 && mx <= likeX + 14 && my >= iconY - 4 && my <= iconY + 15;
		RetinaUiAssets.drawIcon(g, liked ? RetinaUiAssets.Icon.HEART_FILLED : RetinaUiAssets.Icon.HEART_OUTLINE,
			likeX, iconY, 12, liked ? UiRenderHelper.YM_LIKE_RED : (likeH ? 0xFFFFFFFF : UiRenderHelper.YM_TEXT_MUTED));

		// Similar-Track Wave ("Волна по треку") quick button cleanly separated from Like & Shuffle!
		boolean radioH = active != null && mx >= radioX - 3 && mx <= radioX + 14 && my >= iconY - 4 && my <= iconY + 15;
		if (active != null) {
			RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.WAVE, radioX, iconY, 11,
				radioH ? UiRenderHelper.YM_YELLOW : UiRenderHelper.YM_TEXT_MUTED);
		}

		drawControlIcon(g, cx - 56, iconY, 11, RetinaUiAssets.Icon.SHUFFLE,
			controller.isShuffle() ? UiRenderHelper.YM_YELLOW : UiRenderHelper.YM_TEXT_MUTED, mx, my);
		drawControlIcon(g, cx - 32, iconY, 12, RetinaUiAssets.Icon.PREV, UiRenderHelper.YM_TEXT, mx, my);

		int ppS = 28;
		int ppX = cx - ppS / 2;
		int ppY = barY + 12;
		boolean ppH = mx >= ppX && mx <= ppX + ppS && my >= ppY && my <= ppY + ppS;
		RetinaUiAssets.drawCircle(g, ppX, ppY, ppS, ppH ? UiRenderHelper.YM_YELLOW_HOVER : UiRenderHelper.YM_YELLOW);
		boolean playing = audio.isPlaying();
		RetinaUiAssets.drawIcon(g, playing ? RetinaUiAssets.Icon.PAUSE : RetinaUiAssets.Icon.PLAY,
			ppX + (playing ? 8 : 9), ppY + 8, 12, 0xFF111114);

		drawControlIcon(g, cx + 20, iconY, 12, RetinaUiAssets.Icon.NEXT, UiRenderHelper.YM_TEXT, mx, my);
		RetinaUiAssets.Icon repIcon = controller.getRepeatMode() == MusicPlayerController.RepeatMode.ONE
			? RetinaUiAssets.Icon.REPEAT_ONE : RetinaUiAssets.Icon.REPEAT;
		int repCol = controller.getRepeatMode() == MusicPlayerController.RepeatMode.OFF ? UiRenderHelper.YM_TEXT_MUTED : UiRenderHelper.YM_YELLOW;
		drawControlIcon(g, cx + 42, iconY, 11, repIcon, repCol, mx, my);

		if (active != null) {
			String loopTag = audio.isLoopActive() ? " • A–B" : (audio.getLoopStartMs() >= 0L ? " • A..." : "");
			String timeStr = UiRenderHelper.formatTime(posMs) + " / " + UiRenderHelper.formatTime(durMs) + loopTag;
			MutableComponent tc = UiRenderHelper.uiText(timeStr, audio.isLoopActive() ? 0xFF5EE7FF : UiRenderHelper.YM_TEXT_DIM);
			g.text(this.font, tc, cx - this.font.width(tc) / 2, barY + 42, audio.isLoopActive() ? 0xFF5EE7FF : UiRenderHelper.YM_TEXT_DIM, false);
		}

		NeonMusicConfig cfg = controller.config();
		int cubeX = volX - 38;
		int cubeY = barY + 20;
		boolean cubeH = mx >= cubeX - 4 && mx <= cubeX + 16 && my >= cubeY - 4 && my <= cubeY + 16;
		if (cfg.lyrics3dEnabled) {
			RetinaUiAssets.drawSmoothRoundedRect(g, cubeX - 4, cubeY - 4, 20, 20, 6, 0x26FFDB4D);
		}
		RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.CUBE_3D, cubeX, cubeY, 12,
			cfg.lyrics3dEnabled ? UiRenderHelper.YM_YELLOW : (cubeH ? 0xFFFFFFFF : UiRenderHelper.YM_TEXT_MUTED));

		boolean muted = controller.isMuted();
		boolean muteH = mx >= volX - 18 && mx <= volX - 4 && my >= volY - 7 && my <= volY + 10;
		RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.VOLUME, volX - 15, volY - 4, 11,
			muted ? UiRenderHelper.YM_LIKE_RED : (muteH ? UiRenderHelper.YM_YELLOW : UiRenderHelper.YM_TEXT_MUTED));
		boolean volH = mx >= volX - 4 && mx <= volX + volW + 4 && my >= volY - 6 && my <= volY + 10;
		UiRenderHelper.drawProgressBar(g, volX, volY, volW, 3, audio.getVolume(), 0x33FFFFFF,
			muted ? UiRenderHelper.YM_LIKE_RED : UiRenderHelper.YM_TEXT, volH || draggingVolume);
	}

	private static void drawControlIcon(GuiGraphicsExtractor g, int x, int y, int size, RetinaUiAssets.Icon icon, int col, int mx, int my) {
		boolean hover = mx >= x - 4 && mx <= x + size + 4 && my >= y - 4 && my <= y + size + 4;
		RetinaUiAssets.drawIcon(g, icon, x, y, size, hover ? 0xFFFFFFFF : col);
	}

	private void renderHotkeysModal(GuiGraphicsExtractor g) {
		g.fill(winX, winY, winX + winW, winY + winH, 0xBB050508);
		String[][] rows = {
			{"[M] / [H]", "Открыть хаб / Редактор HUD и 3D-текста"},
			{"[K] / [Space]", "Пауза / Воспроизведение"},
			{"[ [ ] / [ ] ]", "Предыдущий / Следующий трек"},
			{"[L] / [O]", "Лайк треку / Вкл-Выкл 3D-текст"},
			{"[=] / [-]", "Громкость +5% / -5% (OSD)"},
			{"ПКМ по треку", "Добавить трек «Играть следующим»"},
			{"Чат [T] + HUD", "Кнопки, перемотка + колёсико громкости"},
			{"/nm play <текст>", "Найти и сразу включить трек из чата"},
			{"/nm now / mute / stats", "Карточка трека / Mute / Статистика и Топ-хиты"},
			{"/nm speed / reverb / 8d", "Slowed+Reverb (/nm sr), Nightcore, 8D-орбита"},
			{"/nm loop / agc / eq", "Петля A-B / Авто-громкость / Эквалайзер"},
			{"/nm quote / worldvibe", "Цитата строки в чат / Волна под биом и погоду"},
			{"/nm radio / dislike", "Волна по треку / обучить Волну (дизлайк)"},
			{"/nm theme <шаблон>", "Своя 3D-тема (cyber/winter/sakura...)"},
			{"/nm listen <ник>", "Слушать трек другого игрока синхронно!"},
			{"/nm overhead status", "Игроки с NeonMusic рядом и статус сети"}
		};

		int maxKeyW = 80;
		for (String[] r : rows) {
			int w = this.font.width(UiRenderHelper.uiText(r[0], UiRenderHelper.YM_YELLOW));
			if (w > maxKeyW) maxKeyW = w;
		}
		int mw = Math.min(416, winW - 24);
		int mh = 54 + rows.length * 14;
		int mx0 = winX + (winW - mw) / 2;
		int my0 = winY + (winH - mh) / 2;

		RetinaUiAssets.drawSmoothRoundedRect(g, mx0, my0, mw, mh, 14, 0xFA14141A);
		RetinaUiAssets.drawSmoothRoundedBorder(g, mx0, my0, mw, mh, 14, 0x55FFDB4D);
		g.text(this.font, UiRenderHelper.uiText("Горячие клавиши и команды NeonMusic", UiRenderHelper.YM_YELLOW),
			mx0 + 16, my0 + 14, UiRenderHelper.YM_YELLOW, false);

		int descX = mx0 + 16 + maxKeyW + 14;
		int descMaxW = Math.max(80, (mx0 + mw - 14) - descX);
		int ry = my0 + 34;
		for (String[] r : rows) {
			g.text(this.font, UiRenderHelper.uiText(r[0], UiRenderHelper.YM_YELLOW), mx0 + 16, ry, UiRenderHelper.YM_YELLOW, false);
			g.text(this.font, UiRenderHelper.fitUiText(this.font, r[1], descMaxW, UiRenderHelper.YM_TEXT), descX, ry, UiRenderHelper.YM_TEXT, false);
			ry += 14;
		}
		g.text(this.font, UiRenderHelper.uiText("Кликните в любом месте, чтобы закрыть", UiRenderHelper.YM_TEXT_DIM),
			mx0 + 16, my0 + mh - 16, UiRenderHelper.YM_TEXT_DIM, false);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (showHelpOverlay) {
			showHelpOverlay = false;
			return true;
		}
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		double mx = event.x();
		double my = event.y();

		// Right-click on any track row -> Play Next in queue; right-click on Karaoke lyric -> Copy quote!
		if (event.isRightMouse()) {
			if (activeTab == Tab.LYRICS && !karaokeCinemaMode) {
				int bx = contentX + 12, by = contentY + 34, bw = contentW - 24;
				int lyrTop = by + 52, lyrBottom = barY - 18;
				LyricsData lyrics = controller.getCurrentLyrics();
				TrackInfo active = controller.getCurrentTrack();
				if (lyrics != null && active != null && mx >= bx + 10 && mx <= bx + bw - 14 && my >= lyrTop && my <= lyrBottom) {
					int lineIdx = (int) Math.floor((my - lyrTop + scrollOffset) / 22.0);
					if (lineIdx >= 0 && lineIdx < lyrics.lines().size()) {
						String line = lyrics.lines().get(lineIdx).text();
						String quote = WorldVibeDetector.formatLyricQuote(line, active);
						McCompat.setClipboard(quote);
						hudRenderer.showToast("Цитата скопирована: «" + (line.length() > 32 ? line.substring(0, 30) + "…" : line) + "»", 2400L);
						return true;
					}
				}
				return false;
			}
			int listTop = getTrackListTop();
			int listBottom = barY - 6;
			if (activeTab != Tab.LYRICS && !(activeTab == Tab.PLAYLISTS && openedPlaylist == null)
				&& mx >= contentX + 12 && mx <= contentX + contentW - 14 && my >= listTop && my <= listBottom) {
				List<TrackInfo> tracks = getVisibleTrackList();
				int idx = (int) Math.floor((my - listTop + scrollOffset) / 36.0);
				if (idx >= 0 && idx < tracks.size()) {
					controller.playNextInQueue(tracks.get(idx));
					return true;
				}
			}
			return false;
		}

		if (!event.isLeftMouse()) return false;

		// 0. Hotkey Cheatsheet `?` toggle
		int helpX = winX + sideW - 22, helpY = winY + 12;
		if (mx >= helpX - 2 && mx <= helpX + 17 && my >= helpY - 2 && my <= helpY + 17) {
			showHelpOverlay = !showHelpOverlay;
			return true;
		}

		// 1. Sidebar 8 tabs
		int tabY = winY + 46;
		for (Tab tab : Tab.values()) {
			if (mx >= winX + 8 && mx <= winX + sideW - 8 && my >= tabY && my <= tabY + 19) {
				switchTab(tab);
				return true;
			}
			tabY += 21;
		}

		// 2. Sidebar utility buttons
		int utilY = barY - 46;
		if (mx >= winX + 8 && mx <= winX + sideW - 8 && my >= utilY && my <= utilY + 19) {
			var client = com.neonmusic.NeonMusicClient.getInstance();
			McCompat.setScreen(new HudEditorScreen(controller, hudRenderer, this, onSpawnTestLyric,
				client != null ? client::previewSpecialTheme : null,
				client != null ? client.getCustomThemes() : null));
			return true;
		}
		if (mx >= winX + 8 && mx <= winX + sideW - 8 && my >= utilY + 22 && my <= utilY + 41) {
			if (controller.isLoggedIn()) controller.logout();
			McCompat.setScreen(new YandexLoginScreen(controller, authService, covers, hudRenderer, onSpawnTestLyric));
			return true;
		}

		// 3. Header actions
		if (activeTab == Tab.QUEUE) {
			int clrX = contentX + contentW - 68;
			if (mx >= clrX && mx <= clrX + 56 && my >= contentY + 10 && my <= contentY + 27) {
				controller.clearQueueKeepCurrent();
				return true;
			}
			int shfX = clrX - 74;
			if (mx >= shfX && mx <= shfX + 68 && my >= contentY + 10 && my <= contentY + 27) {
				controller.shuffleUpcomingQueue();
				return true;
			}
		} else if (activeTab == Tab.RECENT) {
			int rightBtnX = contentX + contentW - 12;
			if (recentShowTopHits) {
				List<TrackInfo> tops = controller.getTopTracks(24);
				if (!tops.isEmpty()) {
					int playW = 68;
					rightBtnX = contentX + contentW - 12 - playW;
					if (mx >= rightBtnX && mx <= rightBtnX + playW && my >= contentY + 10 && my <= contentY + 27) {
						controller.playTrackList(tops, 0, "Мои Топ-хиты");
						hudRenderer.showToast("Включены ваши Топ-хиты (" + tops.size() + " треков)", 2200L);
						return true;
					}
					rightBtnX -= 6;
				}
			} else if (!controller.getRecentTracks().isEmpty()) {
				int clrW = 56;
				rightBtnX = contentX + contentW - 12 - clrW;
				if (mx >= rightBtnX && mx <= rightBtnX + clrW && my >= contentY + 10 && my <= contentY + 27) {
					controller.clearRecentHistory();
					hudRenderer.showToast("Список недавних очищен", 1800L);
					return true;
				}
				rightBtnX -= 6;
			}
			int modeW = 66;
			int modeX = rightBtnX - modeW;
			if (mx >= modeX && mx <= modeX + modeW && my >= contentY + 10 && my <= contentY + 27) {
				recentShowTopHits = !recentShowTopHits;
				scrollOffset = targetScrollOffset = 0.0;
				return true;
			}
		} else if (activeTab == Tab.LIKED) {
			int shfX = contentX + contentW - 180;
			if (mx >= shfX && mx <= shfX + 74 && my >= contentY + 10 && my <= contentY + 27) {
				controller.playTrackListShuffled(getFilteredAndSortedLiked(), "Мне нравится");
				return true;
			}
			int srtX = contentX + contentW - 102;
			if (mx >= srtX && mx <= srtX + 66 && my >= contentY + 10 && my <= contentY + 27) {
				likedSort = likedSort.next();
				scrollOffset = targetScrollOffset = 0.0;
				return true;
			}
			int refX = contentX + contentW - 32;
			int refY = contentY + 10;
			if (mx >= refX && mx <= refX + 20 && my >= refY && my <= refY + 20) {
				controller.refreshLibraryAsync();
				return true;
			}
		} else if (activeTab == Tab.PLAYLISTS && openedPlaylist != null && !openedPlaylist.tracks().isEmpty()) {
			int shfX = contentX + contentW - 110;
			if (mx >= shfX && mx <= shfX + 74 && my >= contentY + 10 && my <= contentY + 27) {
				controller.playTrackListShuffled(openedPlaylist.tracks(), openedPlaylist.title());
				return true;
			}
			int refX = contentX + contentW - 32;
			int refY = contentY + 10;
			if (mx >= refX && mx <= refX + 20 && my >= refY && my <= refY + 20) {
				controller.refreshLibraryAsync();
				return true;
			}
		} else if (activeTab == Tab.LYRICS) {
			int cmW = 58;
			int cmX = contentX + contentW - 12 - cmW;
			if (mx >= cmX && mx <= cmX + cmW && my >= contentY + 10 && my <= contentY + 27) {
				karaokeCinemaMode = !karaokeCinemaMode;
				return true;
			}
			TrackInfo active = controller.getCurrentTrack();
			if (active != null && my >= contentY + 10 && my <= contentY + 27) {
				int qW = 46;
				int qX = cmX - 5 - qW;
				if (mx >= qX && mx <= qX + qW) {
					var cl = com.neonmusic.NeonMusicClient.getInstance();
					if (cl != null) cl.sendCurrentLyricQuote();
					return true;
				}
				int pW = 30;
				int pX = qX - 6 - pW;
				int vW = 40;
				int vX = pX - 3 - vW;
				int mW = 30;
				int mX = vX - 3 - mW;
				int curOff = controller.config().perTrackOffsets != null
					? controller.config().perTrackOffsets.getOrDefault(YandexMusicApi.stripAlbumId(active.id()), 0) : 0;
				if (mx >= pX && mx <= pX + pW) {
					controller.config().setTrackOffsetMs(active.id(), curOff + 50);
					int nextOff = controller.config().perTrackOffsets.getOrDefault(YandexMusicApi.stripAlbumId(active.id()), 0);
					hudRenderer.showToast("Синхронизация трека: " + (nextOff >= 0 ? "+" : "") + nextOff + " мс", 1600L);
					return true;
				}
				if (mx >= vX && mx <= vX + vW) {
					controller.config().setTrackOffsetMs(active.id(), 0);
					hudRenderer.showToast("Сдвиг трека сброшен (0 мс)", 1600L);
					return true;
				}
				if (mx >= mX && mx <= mX + mW) {
					controller.config().setTrackOffsetMs(active.id(), curOff - 50);
					int nextOff = controller.config().perTrackOffsets.getOrDefault(YandexMusicApi.stripAlbumId(active.id()), 0);
					hudRenderer.showToast("Синхронизация трека: " + (nextOff >= 0 ? "+" : "") + nextOff + " мс", 1600L);
					return true;
				}
			}
		} else {
			int refX = contentX + contentW - 32;
			int refY = contentY + 10;
			if (mx >= refX && mx <= refX + 20 && my >= refY && my <= refY + 20) {
				controller.refreshLibraryAsync();
				return true;
			}
		}

		// 4. Back from playlist
		if (activeTab == Tab.PLAYLISTS && openedPlaylist != null
			&& mx >= contentX + 10 && mx <= contentX + 220 && my >= contentY + 8 && my <= contentY + 28) {
			openedPlaylist = null;
			scrollOffset = targetScrollOffset = 0.0;
			return true;
		}

		// 5. Not logged in CTA
		if (!controller.isLoggedIn() && activeTab != Tab.CHART && activeTab != Tab.RECENT && activeTab != Tab.LYRICS) {
			if (mx >= contentX + 32 && mx <= contentX + 194 && my >= contentY + 102 && my <= contentY + 126) {
				McCompat.setScreen(new YandexLoginScreen(controller, authService, covers, hudRenderer, onSpawnTestLyric));
				return true;
			}
		}

		// 5b. Karaoke Lyrics click-to-seek!
		if (activeTab == Tab.LYRICS) {
			int bx = contentX + 12;
			int by = contentY + 34;
			int bw = contentW - 24;
			int lyrTop = by + 52;
			int lyrBottom = barY - 18;
			LyricsData lyrics = controller.getCurrentLyrics();
			if (lyrics != null && lyrics.synced() && mx >= bx + 10 && mx <= bx + bw - 14 && my >= lyrTop && my <= lyrBottom) {
				int lineIdx = (int) Math.floor((my - lyrTop + scrollOffset) / 22.0);
				if (lineIdx >= 0 && lineIdx < lyrics.lines().size()) {
					controller.seekToMs(lyrics.lines().get(lineIdx).startMs());
					manualLyricsScrollUntilMs = 0L;
					return true;
				}
			}
		}

		// 6. My Wave Hero & Vibes
		if (activeTab == Tab.MY_WAVE && controller.isLoggedIn()) {
			int bx = contentX + 14, by = contentY + 34, bw = contentW - 28, bh = 84;
			if (controller.isWaveMode() && controller.getCurrentTrack() != null) {
				int disW = 66, disH = 22;
				int disX = bx + bw - disW - 14;
				int disY = by + (bh - disH) / 2;
				if (mx >= disX && mx <= disX + disW && my >= disY && my <= disY + disH) {
					controller.dislikeCurrentWaveTrack();
					return true;
				}
			}
			if (mx >= bx && mx <= bx + bw && my >= by && my <= by + bh) {
				if (controller.isWaveMode() && controller.getCurrentTrack() != null) {
					controller.togglePlayPause();
				} else {
					controller.startMyWave("user:onyourwave", "Моя волна");
				}
				return true;
			}
			int chipX = bx;
			int chipY = by + bh + 9;
			WorldVibeDetector.SuggestedVibe worldVibe = WorldVibeDetector.resolveVibe(McCompat.captureWorldContext());
			{
				int cw = this.font.width(UiRenderHelper.uiText(worldVibe.chipLabel(), UiRenderHelper.YM_TEXT)) + 20;
				if (chipX + cw <= bx + bw) {
					if (mx >= chipX && mx <= chipX + cw && my >= chipY && my <= chipY + 19) {
						controller.startMyWave(worldVibe.station(), worldVibe.displayName());
						hudRenderer.showToast("Мировой DJ: " + worldVibe.displayName(), 2400L);
						return true;
					}
					chipX += cw + 5;
				}
			}
			for (WaveVibe vibe : WAVE_VIBES) {
				int cw = this.font.width(UiRenderHelper.uiText(vibe.label(), UiRenderHelper.YM_TEXT)) + 16;
				if (chipX + cw > bx + bw) break;
				if (mx >= chipX && mx <= chipX + cw && my >= chipY && my <= chipY + 19) {
					controller.startMyWave(vibe.station(), vibe.label());
					return true;
				}
				chipX += cw + 5;
			}
		}

		// 7. Search pill focus, button & history chips
		if (activeTab == Tab.SEARCH) {
			int sBoxX = contentX + 14;
			int sBoxY = contentY + 34;
			int sBoxW = contentW - 94;
			if (mx >= sBoxX && mx <= sBoxX + sBoxW && my >= sBoxY && my <= sBoxY + 22 && searchBox != null) {
				this.setFocused(searchBox);
				searchBox.setFocused(true);
				return true;
			}
			int btnX = sBoxX + sBoxW + 8;
			if (mx >= btnX && mx <= btnX + 58 && my >= sBoxY && my <= sBoxY + 22) {
				triggerSearch();
				return true;
			}
			// Quick/recent search chips
			int chipY = sBoxY + 27;
			int cx = sBoxX;
			int maxW = contentW - 28;
			if (my >= chipY && my <= chipY + 18) {
				for (String chip : getSearchChips()) {
					String shortLabel = chip.length() > 24 ? chip.substring(0, 22) + "…" : chip;
					int cw = this.font.width(UiRenderHelper.uiText(shortLabel, UiRenderHelper.YM_TEXT_MUTED)) + 14;
					if (cx + cw > sBoxX + maxW) break;
					if (mx >= cx && mx <= cx + cw) {
						if (searchBox != null) searchBox.setValue(chip);
						triggerSearch();
						return true;
					}
					cx += cw + 5;
				}
			}
		} else if (activeTab == Tab.LIKED) {
			int sBoxX = contentX + 14, sBoxY = contentY + 34, sBoxW = contentW - 28;
			if (mx >= sBoxX && mx <= sBoxX + sBoxW && my >= sBoxY && my <= sBoxY + 22 && searchBox != null) {
				this.setFocused(searchBox);
				searchBox.setFocused(true);
				return true;
			}
		}

		// 8. Bottom player deck interactions
		if (my >= barY - 4 && my <= winY + winH && mx >= winX && mx <= winX + winW) {
			if (my <= barY + 8 && mx >= winX + 4 && mx <= winX + winW - 4 && controller.getCurrentTrack() != null) {
				draggingSeek = true;
				applySeekFromMouse(mx);
				return true;
			}

			// Clicking the bottom cover opens the Karaoke Lyrics tab!
			if (mx >= winX + 12 && mx <= winX + 46 && my >= barY + 10 && my <= barY + 44) {
				switchTab(activeTab == Tab.LYRICS ? Tab.MY_WAVE : Tab.LYRICS);
				return true;
			}

			int cx = winX + winW / 2;
			int iconY = barY + 20;
			int radioX = cx - 80;
			int likeX = cx - 98;
			int metaX = winX + 54;
			int metaW = Math.max(44, (likeX - 10) - metaX);

			// Clicking the bottom track title/artist copies the Yandex Music share link!
			if (controller.getCurrentTrack() != null
				&& mx >= metaX && mx <= metaX + metaW && my >= barY + 11 && my <= barY + 40) {
				String url = controller.getCurrentTrack().shareUrl();
				McCompat.setClipboard(url);
				hudRenderer.showToast("Ссылка на трек скопирована!", 2200L);
				return true;
			}

			if (mx >= likeX - 4 && mx <= likeX + 14 && my >= iconY - 5 && my <= iconY + 16) {
				controller.toggleLikeCurrentTrack();
				return true;
			}
			if (controller.getCurrentTrack() != null && mx >= radioX - 3 && mx <= radioX + 14 && my >= iconY - 5 && my <= iconY + 16) {
				controller.startTrackWave(controller.getCurrentTrack());
				return true;
			}

			if (mx >= cx - 60 && mx <= cx - 42 && my >= iconY - 6 && my <= iconY + 18) { controller.toggleShuffle(); return true; }
			if (mx >= cx - 38 && mx <= cx - 18 && my >= iconY - 6 && my <= iconY + 18) { controller.previousTrack(); return true; }
			if (mx >= cx - 15 && mx <= cx + 15 && my >= barY + 10 && my <= barY + 42) { controller.togglePlayPause(); return true; }
			if (mx >= cx + 16 && mx <= cx + 36 && my >= iconY - 6 && my <= iconY + 18) { controller.nextTrack(); return true; }
			if (mx >= cx + 38 && mx <= cx + 58 && my >= iconY - 6 && my <= iconY + 18) { controller.cycleRepeatMode(); return true; }

			int cubeX = volX - 38, cubeY = barY + 20;
			if (mx >= cubeX - 5 && mx <= cubeX + 17 && my >= cubeY - 5 && my <= cubeY + 17) {
				controller.config().lyrics3dEnabled = !controller.config().lyrics3dEnabled;
				controller.config().save();
				hudRenderer.showToast("3D-тексты в мире: " + (controller.config().lyrics3dEnabled ? "ВКЛ" : "ВЫКЛ"), 2200L);
				return true;
			}

			if (mx >= volX - 18 && mx <= volX - 4 && my >= volY - 7 && my <= volY + 11) {
				boolean nowMuted = controller.toggleMute();
				hudRenderer.showVolumeOsd(controller.audio().getVolume());
				if (nowMuted) hudRenderer.showToast("Звук приглушён (Mute)", 1500L);
				return true;
			}

			if (mx >= volX - 4 && mx <= volX + volW + 4 && my >= volY - 7 && my <= volY + 11) {
				draggingVolume = true;
				applyVolumeFromMouse(mx);
				return true;
			}
		}

		// 9. List items
		int listTop = getTrackListTop();
		int listBottom = barY - 6;
		if (activeTab != Tab.LYRICS && mx >= contentX + 12 && mx <= contentX + contentW - 14 && my >= listTop && my <= listBottom) {
			if (activeTab == Tab.PLAYLISTS && openedPlaylist == null) {
				int idx = (int) Math.floor((my - listTop + scrollOffset) / 40.0);
				List<PlaylistInfo> pls = controller.getPlaylists();
				if (idx >= 0 && idx < pls.size()) {
					PlaylistInfo target = pls.get(idx);
					loadingPlaylist = true;
					openedPlaylist = target;
					scrollOffset = targetScrollOffset = 0.0;
					controller.loadPlaylistTracksAsync(target, loaded -> {
						this.openedPlaylist = loaded;
						this.loadingPlaylist = false;
					});
					return true;
				}
			} else {
				List<TrackInfo> tracks = getVisibleTrackList();
				int idx = (int) Math.floor((my - listTop + scrollOffset) / 36.0);
				if (idx >= 0 && idx < tracks.size()) {
					TrackInfo clicked = tracks.get(idx);
					int rw = contentW - 26;
					String dur = UiRenderHelper.formatTime(clicked.durationMs());
					int durW = this.font.width(UiRenderHelper.uiText(dur, UiRenderHelper.YM_TEXT_MUTED));
					// Queue remove X button
					if (activeTab == Tab.QUEUE && mx >= contentX + 12 + rw - 20) {
						controller.removeFromQueue(idx);
						return true;
					}
					int heartX = contentX + 12 + rw - 28 - durW;
					if (mx >= heartX - 4 && mx <= heartX + 15) {
						controller.toggleLikeTrack(clicked);
						return true;
					}
					// Clicking the currently playing track toggles Pause/Resume instead of restarting!
					TrackInfo playing = controller.getCurrentTrack();
					if (playing != null && playing.id().equals(clicked.id()) && controller.audio().isActive()) {
						controller.togglePlayPause();
						return true;
					}
					if (activeTab == Tab.QUEUE || activeTab == Tab.MY_WAVE) {
						controller.playQueueIndex(idx);
					} else {
						String ctx = switch (activeTab) {
							case LIKED -> "Мне нравится";
							case PLAYLISTS -> openedPlaylist != null ? openedPlaylist.title() : "Плейлист";
							case CHART -> "Чарт";
							case SEARCH -> "Поиск";
							case RECENT -> recentShowTopHits ? "Мои Топ-хиты" : "Недавние";
							default -> "";
						};
						controller.playTrackList(tracks, idx, ctx);
					}
					return true;
				}
			}
		}

		return false;
	}

	private void switchTab(Tab tab) {
		Tab prev = activeTab;
		activeTab = tab;
		openedPlaylist = null;
		scrollOffset = targetScrollOffset = 0.0;
		manualLyricsScrollUntilMs = 0L;
		if (searchBox != null) {
			if (prev != tab && (tab == Tab.LIKED || tab == Tab.SEARCH)) {
				searchBox.setValue(tab == Tab.SEARCH ? lastSearchQuery : "");
			}
			boolean showBox = (tab == Tab.SEARCH || tab == Tab.LIKED);
			searchBox.setVisible(showBox);
			searchBox.setFocused(tab == Tab.SEARCH);
			if (tab == Tab.SEARCH) this.setFocused(searchBox);
		}
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (draggingSeek) { applySeekFromMouse(event.x()); return true; }
		if (draggingVolume) { applyVolumeFromMouse(event.x()); return true; }
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (draggingVolume) { draggingVolume = false; controller.config().save(); }
		draggingSeek = false;
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
		if (mx >= contentX && mx <= contentX + contentW && my >= contentY && my <= barY) {
			targetScrollOffset = Math.max(0.0, targetScrollOffset - scrollY * 32.0);
			if (activeTab == Tab.LYRICS) {
				manualLyricsScrollUntilMs = System.currentTimeMillis() + 3800L;
			}
			return true;
		}
		return super.mouseScrolled(mx, my, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		boolean boxFocused = ((activeTab == Tab.SEARCH || activeTab == Tab.LIKED) && searchBox != null && searchBox.isFocused());
		if (boxFocused) {
			if (activeTab == Tab.SEARCH && (event.isConfirmation() || event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
				triggerSearch();
				return true;
			}
			return super.keyPressed(event);
		} else {
			if (event.key() == InputConstants.KEY_SPACE) {
				controller.togglePlayPause();
				return true;
			}
			if (event.key() == InputConstants.KEY_SLASH) {
				switchTab(Tab.SEARCH);
				return true;
			}
		}
		return super.keyPressed(event);
	}

	private void triggerSearch() {
		if (searchBox == null) return;
		String q = searchBox.getValue().trim();
		if (q.isEmpty()) return;
		lastSearchQuery = q;
		searching = true;
		searchPerformed = true;
		scrollOffset = targetScrollOffset = 0.0;
		controller.config().recordSearchQuery(q);
		controller.searchTracksAsync(q, list -> {
			this.searchResults = list != null ? list : List.of();
			this.searching = false;
		});
	}

	private void applySeekFromMouse(double mx) {
		TrackInfo t = controller.getCurrentTrack();
		if (t == null || t.durationMs() <= 0) return;
		double ratio = Math.max(0.0, Math.min(1.0, (mx - (winX + 6)) / Math.max(1.0, winW - 12)));
		controller.seekToMs(Math.round(ratio * t.durationMs()));
	}

	private void applyVolumeFromMouse(double mx) {
		float ratio = (float) Math.max(0.0, Math.min(1.0, (mx - volX) / Math.max(1.0, volW)));
		controller.setVolume(ratio);
	}

	private List<TrackInfo> getVisibleTrackList() {
		return switch (activeTab) {
			case MY_WAVE, QUEUE -> controller.getQueueSnapshot();
			case LIKED -> getFilteredAndSortedLiked();
			case PLAYLISTS -> openedPlaylist != null ? openedPlaylist.tracks() : List.of();
			case CHART -> controller.getChartTracks();
			case SEARCH -> searchResults;
			case RECENT -> recentShowTopHits ? controller.getTopTracks(24) : controller.getRecentTracks();
			case LYRICS -> List.of();
		};
	}

	private List<TrackInfo> getFilteredAndSortedLiked() {
		List<TrackInfo> raw = controller.getLikedTracks();
		String filter = (searchBox != null && activeTab == Tab.LIKED) ? searchBox.getValue().trim().toLowerCase(java.util.Locale.ROOT) : "";
		java.util.stream.Stream<TrackInfo> stream = raw.stream();
		if (!filter.isEmpty()) {
			stream = stream.filter(t ->
				t.title().toLowerCase(java.util.Locale.ROOT).contains(filter)
					|| t.artistsDisplay().toLowerCase(java.util.Locale.ROOT).contains(filter));
		}
		return switch (likedSort) {
			case NEWEST -> stream.toList();
			case SPECIAL_FIRST -> stream.sorted((a, b) -> {
				boolean sa = SpecialTrackTheme.detect(a) != SpecialTrackTheme.NONE;
				boolean sb = SpecialTrackTheme.detect(b) != SpecialTrackTheme.NONE;
				return Boolean.compare(sb, sa);
			}).toList();
			case TITLE_AZ -> stream.sorted(java.util.Comparator.comparing(t -> t.title().toLowerCase(java.util.Locale.ROOT))).toList();
			case SHORT_FIRST -> stream.sorted(java.util.Comparator.comparingLong(TrackInfo::durationMs)).toList();
		};
	}

	private void clampScroll(int totalContentH, int viewportH) {
		double maxScroll = Math.max(0.0, totalContentH - viewportH + 12);
		if (targetScrollOffset > maxScroll) targetScrollOffset = maxScroll;
		if (targetScrollOffset < 0.0) targetScrollOffset = 0.0;
		if (scrollOffset > maxScroll) scrollOffset = maxScroll;
		if (scrollOffset < 0.0) scrollOffset = 0.0;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
