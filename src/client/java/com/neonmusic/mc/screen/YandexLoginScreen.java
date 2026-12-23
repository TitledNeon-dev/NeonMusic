package com.neonmusic.mc.screen;

import com.neonmusic.api.YandexAuthService;
import com.neonmusic.api.model.DeviceAuthState;
import com.neonmusic.audio.MusicPlayerController;
import com.neonmusic.mc.CoverTextureManager;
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

/**
 * Clean, authentic Yandex ID login screen — zero vanilla Minecraft stone buttons,
 * silky antialiased rounded panels, and 1-click browser portal / code copy.
 */
public class YandexLoginScreen extends Screen {
	private final MusicPlayerController controller;
	private final YandexAuthService authService;
	private final CoverTextureManager covers;
	private final MusicHudRenderer hudRenderer;
	private final Runnable onSpawnTestLyric;

	private EditBox tokenInput;
	private boolean transitioned = false;

	private int cardX, cardY, cardW, cardH, pad, innerW;

	public YandexLoginScreen(
		MusicPlayerController controller,
		YandexAuthService authService,
		CoverTextureManager covers,
		MusicHudRenderer hudRenderer,
		Runnable onSpawnTestLyric
	) {
		super(Component.literal("NeonMusic — Вход в Яндекс Музыку"));
		this.controller = controller;
		this.authService = authService;
		this.covers = covers;
		this.hudRenderer = hudRenderer;
		this.onSpawnTestLyric = onSpawnTestLyric;
	}

	@Override
	protected void init() {
		super.init();
		DeviceAuthState s = authService.getState();
		if (s.status() == DeviceAuthState.Status.IDLE
			|| s.status() == DeviceAuthState.Status.EXPIRED
			|| s.status() == DeviceAuthState.Status.ERROR) {
			authService.startDeviceFlow();
		}
		updateLayout();

		this.tokenInput = new EditBox(this.font, cardX + pad + 4, cardY + 194, innerW - 76, 16, Component.literal("OAuth токен"));
		this.tokenInput.setBordered(false);
		this.tokenInput.setMaxLength(512);
		this.tokenInput.setTextColor(UiRenderHelper.YM_TEXT);
		this.tokenInput.setHint(UiRenderHelper.uiText("Или вставьте токен y0_...", UiRenderHelper.YM_TEXT_DIM));
		this.addRenderableWidget(this.tokenInput);
	}

	private void updateLayout() {
		cardW = Math.min(350, this.width - 28);
		cardH = 258;
		cardX = (this.width - cardW) / 2;
		cardY = (this.height - cardH) / 2;
		pad = 20;
		innerW = cardW - pad * 2;
	}

	@Override
	public void tick() {
		super.tick();
		if (!transitioned && controller.isLoggedIn()) {
			transitioned = true;
			Minecraft.getInstance().gui.setScreen(new MusicBrowserScreen(controller, authService, covers, hudRenderer, onSpawnTestLyric));
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		RetinaUiAssets.ensureInitialized();
		updateLayout();
		if (tokenInput != null) {
			tokenInput.setX(cardX + pad + 8);
			tokenInput.setY(cardY + 197);
			tokenInput.setWidth(innerW - 84);
		}

		int mx = g.mouseX();
		int my = g.mouseY();

		g.fill(0, 0, this.width, this.height, 0xB807070A);

		// Soft warm ambient halo behind card
		RetinaUiAssets.drawRadialGlow(g, cardX + cardW / 2, cardY + 50, cardW / 2 + 50, 90, 0x26FFDB4D);

		// Clean matte Yandex Music card
		RetinaUiAssets.drawSmoothRoundedRect(g, cardX, cardY, cardW, cardH, 18, 0xF5121216);
		RetinaUiAssets.drawSmoothRoundedBorder(g, cardX, cardY, cardW, cardH, 18, 0x22FFFFFF);

		// Brand mark
		RetinaUiAssets.drawCircle(g, cardX + pad, cardY + 18, 22, UiRenderHelper.YM_YELLOW);
		RetinaUiAssets.drawIcon(g, RetinaUiAssets.Icon.YANDEX_MARK, cardX + pad + 4, cardY + 22, 14, 0xFF111114);

		g.text(this.font, UiRenderHelper.uiText("Яндекс Музыка", UiRenderHelper.YM_TEXT), cardX + pad + 30, cardY + 20, UiRenderHelper.YM_TEXT, false);
		g.text(this.font, UiRenderHelper.uiText("Вход в аккаунт для NeonMusic", UiRenderHelper.YM_TEXT_MUTED), cardX + pad + 30, cardY + 31, UiRenderHelper.YM_TEXT_MUTED, false);

		// Device code panel
		DeviceAuthState s = authService.getState();
		int boxX = cardX + pad;
		int boxY = cardY + 54;
		int boxW = innerW;
		int boxH = 54;
		RetinaUiAssets.drawSmoothRoundedRect(g, boxX, boxY, boxW, boxH, 12, 0xFF0B0B0E);
		RetinaUiAssets.drawSmoothRoundedBorder(g, boxX, boxY, boxW, boxH, 12, 0x1EFFFFFF);

		MutableComponent codeLbl = UiRenderHelper.uiText("Код для ya.ru/device", UiRenderHelper.YM_TEXT_MUTED);
		g.text(this.font, codeLbl, boxX + (boxW - this.font.width(codeLbl)) / 2, boxY + 8, UiRenderHelper.YM_TEXT_MUTED, false);

		String displayCode = switch (s.status()) {
			case STARTING -> "Загрузка...";
			case WAITING_FOR_USER -> s.formattedCode().isBlank() ? "----" : s.formattedCode();
			case AUTHORIZED -> "Выполнено";
			case EXPIRED -> "Код истёк";
			case ERROR -> "Ошибка";
			default -> "----";
		};
		int codeColor = s.status() == DeviceAuthState.Status.AUTHORIZED ? UiRenderHelper.YM_GREEN : UiRenderHelper.YM_YELLOW;
		MutableComponent codeComp = UiRenderHelper.uiText(displayCode, codeColor);

		g.pose().pushMatrix();
		float sc = 1.65f;
		float cw = this.font.width(codeComp) * sc;
		g.pose().translate(boxX + (boxW - cw) / 2.0f, boxY + 24.0f);
		g.pose().scale(sc, sc);
		g.text(this.font, codeComp, 0, 0, codeColor, false);
		g.pose().popMatrix();

		// Status text
		String statusLine = controller.isAuthLoading() ? "Подключаемся к аккаунту..." : s.message();
		if (s.status() == DeviceAuthState.Status.WAITING_FOR_USER && s.expiresAtMs() > 0) {
			long remSec = Math.max(0L, (s.expiresAtMs() - System.currentTimeMillis()) / 1000L);
			statusLine = "Ждём подтверждения в браузере (" + remSec + " сек)";
		}
		MutableComponent stComp = UiRenderHelper.fitUiText(this.font, statusLine, boxW, UiRenderHelper.YM_TEXT_MUTED);
		g.text(this.font, stComp, cardX + (cardW - this.font.width(stComp)) / 2, cardY + 114, UiRenderHelper.YM_TEXT_MUTED, false);

		// Primary Yandex Yellow button
		int btn1Y = cardY + 130;
		boolean h1 = mx >= boxX && mx <= boxX + boxW && my >= btn1Y && my <= btn1Y + 24;
		UiRenderHelper.drawModernButton(g, this.font, boxX, btn1Y, boxW, 24, 12,
			"Войти через Яндекс ID", UiRenderHelper.YM_YELLOW, UiRenderHelper.YM_YELLOW_HOVER, 0xFF111114, h1);

		// Secondary row: copy & open ya.ru/device + refresh code
		int btn2Y = cardY + 160;
		int leftW = boxW - 88;
		boolean h2 = mx >= boxX && mx <= boxX + leftW && my >= btn2Y && my <= btn2Y + 22;
		UiRenderHelper.drawModernButton(g, this.font, boxX, btn2Y, leftW, 22, 10,
			"Скопировать код и ya.ru/device", 0xFF1E1E24, 0xFF282830, UiRenderHelper.YM_TEXT, h2);

		int refX = boxX + leftW + 6;
		boolean hRef = mx >= refX && mx <= refX + 82 && my >= btn2Y && my <= btn2Y + 22;
		UiRenderHelper.drawModernButton(g, this.font, refX, btn2Y, 82, 22, 10,
			"Новый код", 0xFF1E1E24, 0xFF282830, UiRenderHelper.YM_TEXT_MUTED, hRef);

		// Manual token container (styled flat pill behind EditBox)
		int tokY = cardY + 190;
		RetinaUiAssets.drawSmoothRoundedRect(g, boxX, tokY, boxW - 68, 22, 10, 0xFF0C0C10);
		RetinaUiAssets.drawSmoothRoundedBorder(g, boxX, tokY, boxW - 68, 22, 10, 0x1EFFFFFF);

		int tokBtnX = boxX + boxW - 62;
		boolean hTok = mx >= tokBtnX && mx <= tokBtnX + 62 && my >= tokY && my <= tokY + 22;
		UiRenderHelper.drawModernButton(g, this.font, tokBtnX, tokY, 62, 22, 10,
			"Войти", 0xFF22222A, 0xFF2E2E38, UiRenderHelper.YM_TEXT, hTok);

		// Bottom row
		int botY = cardY + cardH - 30;
		boolean hHud = mx >= boxX && mx <= boxX + 112 && my >= botY && my <= botY + 20;
		UiRenderHelper.drawModernButton(g, this.font, boxX, botY, 112, 20, 9,
			"Настроить HUD", 0xFF18181E, 0xFF23232B, UiRenderHelper.YM_TEXT_MUTED, hHud);

		boolean hClose = mx >= boxX + boxW - 76 && mx <= boxX + boxW && my >= botY && my <= botY + 20;
		UiRenderHelper.drawModernButton(g, this.font, boxX + boxW - 76, botY, 76, 20, 9,
			"Закрыть", 0xFF18181E, 0xFF23232B, UiRenderHelper.YM_TEXT_MUTED, hClose);

		super.extractRenderState(g);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		if (!event.isLeftMouse()) return false;
		double mx = event.x();
		double my = event.y();

		int boxX = cardX + pad;
		int boxW = innerW;

		int btn1Y = cardY + 130;
		if (mx >= boxX && mx <= boxX + boxW && my >= btn1Y && my <= btn1Y + 24) {
			DeviceAuthState st = authService.getState();
			if (st.userCode() != null && !st.userCode().isBlank() && this.minecraft != null) {
				this.minecraft.keyboardHandler.setClipboard(st.userCode());
			}
			UiRenderHelper.openUrlInBrowser(authService.getLocalPortalUrl());
			hudRenderer.showToast("Открыта страница входа — код скопирован", 4000L);
			return true;
		}

		int btn2Y = cardY + 160;
		int leftW = boxW - 88;
		if (mx >= boxX && mx <= boxX + leftW && my >= btn2Y && my <= btn2Y + 22) {
			DeviceAuthState st = authService.getState();
			if (st.userCode() != null && !st.userCode().isBlank() && this.minecraft != null) {
				this.minecraft.keyboardHandler.setClipboard(st.userCode());
			}
			String url = st.verificationUrl().isBlank() ? "https://ya.ru/device" : st.verificationUrl();
			UiRenderHelper.openUrlInBrowser(url);
			hudRenderer.showToast("Код скопирован! Вставьте на ya.ru/device", 4000L);
			return true;
		}
		if (mx >= boxX + leftW + 6 && mx <= boxX + boxW && my >= btn2Y && my <= btn2Y + 22) {
			authService.startDeviceFlow();
			return true;
		}

		int tokY = cardY + 190;
		if (mx >= boxX && mx <= boxX + boxW - 68 && my >= tokY && my <= tokY + 22 && tokenInput != null) {
			this.setFocused(tokenInput);
			tokenInput.setFocused(true);
			return true;
		}
		int tokBtnX = boxX + boxW - 62;
		if (mx >= tokBtnX && mx <= tokBtnX + 62 && my >= tokY && my <= tokY + 22) {
			if (tokenInput != null && !tokenInput.getValue().isBlank()) {
				authService.submitManualToken(tokenInput.getValue());
			}
			return true;
		}

		int botY = cardY + cardH - 30;
		if (mx >= boxX && mx <= boxX + 112 && my >= botY && my <= botY + 20) {
			var client = com.neonmusic.NeonMusicClient.getInstance();
			Minecraft.getInstance().gui.setScreen(new HudEditorScreen(controller, hudRenderer, this, onSpawnTestLyric,
				client != null ? client::previewSpecialTheme : null));
			return true;
		}
		if (mx >= boxX + boxW - 76 && mx <= boxX + boxW && my >= botY && my <= botY + 20) {
			this.onClose();
			return true;
		}
		return false;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (tokenInput != null && tokenInput.isFocused() && event.isConfirmation()) {
			if (!tokenInput.getValue().isBlank()) {
				authService.submitManualToken(tokenInput.getValue());
				return true;
			}
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
