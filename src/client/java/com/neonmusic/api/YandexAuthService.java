package com.neonmusic.api;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.neonmusic.api.model.DeviceAuthState;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Handles Yandex OAuth Device Flow + an embedded sleek localhost auth portal so the player
 * can click ONE link on first join to sign into Yandex ID and automatically connect NeonMusic.
 */
public class YandexAuthService {
	private static final String OAUTH_BASE = "https://oauth.yandex.ru";
	// Official Yandex Music Android public OAuth client credentials (same as MarshalX yandex-music-api)
	private static final String CLIENT_ID = "23cabbbdc6cd418abb4b39c32c41195d";
	private static final String CLIENT_SECRET = "53bc75238f0c4d08a118e51fe9203300";
	private static final String ALPHANUM = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

	private final HttpClient http;
	private final ScheduledExecutorService scheduler;
	private final Consumer<String> onTokenReceived;
	private final Consumer<DeviceAuthState> onStateChanged;

	private volatile DeviceAuthState state = DeviceAuthState.idle();
	private volatile ScheduledFuture<?> pollFuture;
	private volatile HttpServer localServer;
	private volatile int localPort = 0;

	public YandexAuthService(Consumer<String> onTokenReceived, Consumer<DeviceAuthState> onStateChanged) {
		this.onTokenReceived = onTokenReceived;
		this.onStateChanged = onStateChanged;
		this.http = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(10))
			.build();
		this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "NeonMusic-Auth");
			t.setDaemon(true);
			return t;
		});
	}

	public DeviceAuthState getState() {
		return state;
	}

	public String getLocalPortalUrl() {
		ensureLocalServer();
		return localPort > 0 ? "http://127.0.0.1:" + localPort + "/auth" : "https://ya.ru/device";
	}

	public synchronized void startDeviceFlow() {
		cancelPolling();
		String portalUrl = getLocalPortalUrl();
		updateState(new DeviceAuthState(
			DeviceAuthState.Status.STARTING,
			"https://ya.ru/device",
			portalUrl,
			"",
			"",
			5,
			0L,
			"Запрашиваем код входа у Яндекса..."
		));

		scheduler.execute(() -> {
			try {
				String deviceId = randomDeviceId();
				String form = "client_id=" + enc(CLIENT_ID)
					+ "&device_id=" + enc(deviceId)
					+ "&device_name=" + enc("NeonMusic Minecraft");

				HttpRequest req = HttpRequest.newBuilder()
					.uri(URI.create(OAUTH_BASE + "/device/code"))
					.timeout(Duration.ofSeconds(12))
					.header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
					.POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
					.build();

				HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
					throw new IOException("HTTP " + resp.statusCode() + ": " + resp.body());
				}

				JsonObject json = JsonParser.parseString(resp.body()).getAsJsonObject();
				String deviceCode = json.get("device_code").getAsString();
				String userCode = json.get("user_code").getAsString();
				String verificationUrl = json.has("verification_url")
					? json.get("verification_url").getAsString()
					: "https://ya.ru/device";
				int interval = json.has("interval") ? Math.max(3, json.get("interval").getAsInt()) : 5;
				int expiresIn = json.has("expires_in") ? json.get("expires_in").getAsInt() : 300;
				long expiresAt = System.currentTimeMillis() + expiresIn * 1000L;

				updateState(new DeviceAuthState(
					DeviceAuthState.Status.WAITING_FOR_USER,
					verificationUrl,
					getLocalPortalUrl(),
					userCode,
					deviceCode,
					interval,
					expiresAt,
					"Перейдите по ссылке и введите код подтверждения"
				));

				schedulePolling(deviceCode, interval, expiresAt);
			} catch (Exception e) {
				updateState(new DeviceAuthState(
					DeviceAuthState.Status.ERROR,
					"https://ya.ru/device",
					getLocalPortalUrl(),
					"",
					"",
					5,
					0L,
					"Не удалось запросить код: " + e.getMessage()
				));
			}
		});
	}

	public synchronized void submitManualToken(String rawToken) {
		String clean = YandexMusicApi.normalizeToken(rawToken);
		if (clean.isBlank()) {
			return;
		}
		cancelPolling();
		updateState(new DeviceAuthState(
			DeviceAuthState.Status.AUTHORIZED,
			state.verificationUrl(),
			state.localPortalUrl(),
			state.userCode(),
			"",
			5,
			0L,
			"Авторизация выполнена! Подключаемся к Яндекс Музыке..."
		));
		onTokenReceived.accept(clean);
		scheduleServerAutoStop();
	}

	private void schedulePolling(String deviceCode, int intervalSeconds, long expiresAtMs) {
		cancelPolling();
		pollFuture = scheduler.scheduleAtFixedRate(() -> {
			if (System.currentTimeMillis() >= expiresAtMs) {
				cancelPolling();
				updateState(new DeviceAuthState(
					DeviceAuthState.Status.EXPIRED,
					state.verificationUrl(),
					state.localPortalUrl(),
					state.userCode(),
					"",
					intervalSeconds,
					expiresAtMs,
					"Время действия кода истекло — нажмите «Получить новый код»"
				));
				return;
			}
			try {
				String form = "grant_type=device_code"
					+ "&code=" + enc(deviceCode)
					+ "&client_id=" + enc(CLIENT_ID)
					+ "&client_secret=" + enc(CLIENT_SECRET);
				HttpRequest req = HttpRequest.newBuilder()
					.uri(URI.create(OAUTH_BASE + "/token"))
					.timeout(Duration.ofSeconds(12))
					.header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
					.POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
					.build();
				HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				JsonObject json = JsonParser.parseString(resp.body()).getAsJsonObject();

				if (resp.statusCode() >= 200 && resp.statusCode() < 300 && json.has("access_token")) {
					String accessToken = json.get("access_token").getAsString();
					cancelPolling();
					updateState(new DeviceAuthState(
						DeviceAuthState.Status.AUTHORIZED,
						state.verificationUrl(),
						state.localPortalUrl(),
						state.userCode(),
						"",
						intervalSeconds,
						0L,
						"Вход выполнен! Добро пожаловать в NeonMusic!"
					));
					onTokenReceived.accept(accessToken);
					scheduleServerAutoStop();
					return;
				}

				String err = json.has("error") ? json.get("error").getAsString() : "";
				if ("authorization_pending".equals(err) || "slow_down".equals(err)) {
					return;
				}
				if ("expired_token".equals(err)) {
					cancelPolling();
					updateState(new DeviceAuthState(
						DeviceAuthState.Status.EXPIRED,
						state.verificationUrl(),
						state.localPortalUrl(),
						state.userCode(),
						"",
						intervalSeconds,
						expiresAtMs,
						"Срок кода истёк — обновите код"
					));
				} else if (!err.isBlank()) {
					cancelPolling();
					updateState(new DeviceAuthState(
						DeviceAuthState.Status.ERROR,
						state.verificationUrl(),
						state.localPortalUrl(),
						state.userCode(),
						"",
						intervalSeconds,
						0L,
						"Яндекс вернул ошибку: " + err
					));
				}
			} catch (Exception ignored) {
				// Transient network hiccup — keep polling until expiry
			}
		}, intervalSeconds, intervalSeconds, TimeUnit.SECONDS);
	}

	private synchronized void ensureLocalServer() {
		if (localServer != null) {
			return;
		}
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/auth", this::handlePortalPage);
			server.createContext("/", this::handlePortalPage);
			server.createContext("/api/status", this::handleApiStatus);
			server.createContext("/api/refresh", this::handleApiRefresh);
			server.createContext("/api/token", this::handleApiManualToken);
			server.setExecutor(Executors.newCachedThreadPool(r -> {
				Thread t = new Thread(r, "NeonMusic-AuthWeb");
				t.setDaemon(true);
				return t;
			}));
			server.start();
			this.localServer = server;
			this.localPort = server.getAddress().getPort();
		} catch (IOException e) {
			this.localPort = 0;
		}
	}

	private void handlePortalPage(HttpExchange ex) throws IOException {
		if (state.status() == DeviceAuthState.Status.IDLE || state.status() == DeviceAuthState.Status.EXPIRED) {
			startDeviceFlow();
		}
		byte[] bytes = buildPortalHtml().getBytes(StandardCharsets.UTF_8);
		ex.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
		ex.getResponseHeaders().set("Cache-Control", "no-store");
		ex.sendResponseHeaders(200, bytes.length);
		try (OutputStream os = ex.getResponseBody()) {
			os.write(bytes);
		}
	}

	private void handleApiStatus(HttpExchange ex) throws IOException {
		DeviceAuthState s = this.state;
		long remainingSec = s.expiresAtMs() > 0
			? Math.max(0L, (s.expiresAtMs() - System.currentTimeMillis()) / 1000L) : 0L;
		JsonObject o = new JsonObject();
		o.addProperty("status", s.status().name());
		o.addProperty("userCode", s.userCode());
		o.addProperty("formattedCode", s.formattedCode());
		o.addProperty("verificationUrl", s.verificationUrl());
		o.addProperty("remainingSec", remainingSec);
		o.addProperty("message", s.message());
		sendJson(ex, 200, o.toString());
	}

	private void handleApiRefresh(HttpExchange ex) throws IOException {
		startDeviceFlow();
		sendJson(ex, 200, "{\"ok\":true}");
	}

	private void handleApiManualToken(HttpExchange ex) throws IOException {
		if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
			sendJson(ex, 405, "{\"ok\":false}");
			return;
		}
		String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		try {
			JsonObject obj = JsonParser.parseString(body).getAsJsonObject();
			String raw = obj.has("token") ? obj.get("token").getAsString() : "";
			String clean = YandexMusicApi.normalizeToken(raw);
			if (clean.isBlank()) {
				sendJson(ex, 400, "{\"ok\":false,\"error\":\"Пустой токен\"}");
				return;
			}
			submitManualToken(clean);
			sendJson(ex, 200, "{\"ok\":true}");
		} catch (Exception e) {
			sendJson(ex, 400, "{\"ok\":false,\"error\":\"Некорректный формат\"}");
		}
	}

	private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
		ex.getResponseHeaders().set("Cache-Control", "no-store");
		ex.sendResponseHeaders(status, bytes.length);
		try (OutputStream os = ex.getResponseBody()) {
			os.write(bytes);
		}
	}

	private void scheduleServerAutoStop() {
		scheduler.schedule(this::stopLocalServer, 12, TimeUnit.SECONDS);
	}

	public synchronized void stopLocalServer() {
		if (localServer != null) {
			localServer.stop(0);
			localServer = null;
			localPort = 0;
		}
	}

	public synchronized void cancelPolling() {
		if (pollFuture != null) {
			pollFuture.cancel(false);
			pollFuture = null;
		}
	}

	public void shutdown() {
		cancelPolling();
		stopLocalServer();
		scheduler.shutdownNow();
	}

	private void updateState(DeviceAuthState newState) {
		this.state = newState;
		if (onStateChanged != null) {
			onStateChanged.accept(newState);
		}
	}

	private static String randomDeviceId() {
		SecureRandom r = new SecureRandom();
		StringBuilder sb = new StringBuilder(12);
		for (int i = 0; i < 12; i++) {
			sb.append(ALPHANUM.charAt(r.nextInt(ALPHANUM.length())));
		}
		return sb.toString();
	}

	private static String enc(String s) {
		return URLEncoder.encode(s, StandardCharsets.UTF_8);
	}

	private static String buildPortalHtml() {
		return """
			<!doctype html>
			<html lang="ru">
			<head>
			<meta charset="utf-8"/>
			<meta name="viewport" content="width=device-width,initial-scale=1"/>
			<title>NeonMusic — Вход в Яндекс Музыку</title>
			<style>
			  :root{--bg:#0e0e12;--card:#17171f;--border:#292938;--ym:#ffdb4d;--ym2:#ffb800;--text:#f5f5f8;--muted:#9a9ab0;--ok:#3ee589;}
			  *{box-sizing:border-box;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;}
			  body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;
			    background:radial-gradient(circle at 20% 20%,rgba(255,219,77,.14),transparent 45%),
			               radial-gradient(circle at 80% 80%,rgba(162,74,255,.16),transparent 45%),var(--bg);color:var(--text);padding:20px;}
			  .card{width:100%;max-width:460px;background:var(--card);border:1px solid var(--border);border-radius:24px;
			    padding:32px;box-shadow:0 24px 60px rgba(0,0,0,.55);text-align:center;}
			  .logo{display:inline-flex;align-items:center;gap:10px;font-weight:800;font-size:22px;letter-spacing:.3px;margin-bottom:6px;}
			  .dot{width:14px;height:14px;border-radius:50%;background:linear-gradient(135deg,var(--ym),#ff4d6d);box-shadow:0 0 18px var(--ym);}
			  .sub{color:var(--muted);font-size:14px;margin:0 0 24px;}
			  .code-box{background:#101017;border:1px dashed #3b3b52;border-radius:16px;padding:18px;margin:16px 0;}
			  .code-label{font-size:12px;color:var(--muted);text-transform:uppercase;letter-spacing:1.2px;margin-bottom:8px;}
			  .code{font-size:34px;font-weight:900;letter-spacing:5px;color:var(--ym);font-family:ui-monospace,Consolas,monospace;}
			  .btn{width:100%;border:0;border-radius:14px;padding:15px 18px;font-size:15px;font-weight:700;cursor:pointer;
			    background:linear-gradient(135deg,var(--ym),var(--ym2));color:#111;transition:.18s;margin-top:10px;}
			  .btn:hover{transform:translateY(-1px);filter:brightness(1.06);}
			  .btn-sec{background:#232331;color:var(--text);margin-top:8px;font-weight:600;font-size:13px;padding:11px;}
			  .status{margin-top:18px;font-size:14px;color:var(--muted);min-height:22px;}
			  .status.ok{color:var(--ok);font-weight:700;font-size:16px;}
			  details{margin-top:22px;text-align:left;border-top:1px solid var(--border);padding-top:14px;}
			  summary{cursor:pointer;font-size:12px;color:var(--muted);}
			  input{width:100%;margin-top:10px;padding:11px 12px;border-radius:10px;border:1px solid var(--border);
			    background:#0e0e14;color:var(--text);font-size:13px;}
			  .hint{font-size:12px;color:var(--muted);margin-top:6px;line-height:1.45;}
			</style>
			</head>
			<body>
			  <div class="card">
			    <div class="logo"><span class="dot"></span>NeonMusic × Яндекс Музыка</div>
			    <p class="sub">Войдите в Яндекс ID, чтобы открыть «Мою волну», «Мне нравится», плейлисты и 3D-тексты песен в Minecraft</p>
			    <div class="code-box">
			      <div class="code-label">Код подтверждения устройства</div>
			      <div class="code" id="code">...</div>
			    </div>
			    <button class="btn" id="openBtn" onclick="copyAndOpen()">Скопировать код и открыть Яндекс ID</button>
			    <button class="btn btn-sec" onclick="refreshCode()">Обновить код</button>
			    <div class="status" id="status">Загрузка...</div>
			    <details>
			      <summary>Или вставить OAuth-токен вручную</summary>
			      <input id="tokenInput" placeholder="Вставьте токен (y0_...) или ссылку после редиректа"/>
			      <button class="btn btn-sec" onclick="sendManual()">Подключить по токену</button>
			      <div class="hint">Получить вручную можно на <a style="color:#ffdb4d" target="_blank" href="https://oauth.yandex.ru/authorize?response_type=token&client_id=23cabbbdc6cd418abb4b39c32c41195d">oauth.yandex.ru</a></div>
			    </details>
			  </div>
			<script>
			let rawCode='', verifyUrl='https://ya.ru/device';
			async function poll(){
			  try{
			    const r=await fetch('/api/status'); const d=await r.json();
			    rawCode=d.userCode||''; verifyUrl=d.verificationUrl||'https://ya.ru/device';
			    document.getElementById('code').textContent=d.formattedCode||'••••-••••';
			    const st=document.getElementById('status');
			    if(d.status==='AUTHORIZED'){
			      st.className='status ok';
			      st.textContent='✓ Вы успешно вошли! Можно вернуться в Minecraft.';
			      document.getElementById('openBtn').disabled=true;
			      return;
			    }
			    st.className='status';
			    const rem=d.remainingSec>0?` (осталось ${d.remainingSec}с)`:'';
			    st.textContent=(d.message||'Ожидание подтверждения...')+rem;
			  }catch(e){}
			  setTimeout(poll,1500);
			}
			function copyAndOpen(){
			  if(rawCode && navigator.clipboard){ navigator.clipboard.writeText(rawCode).catch(()=>{}); }
			  window.open(verifyUrl,'_blank','noopener');
			  document.getElementById('status').textContent='Код скопирован! Вставьте его на открывшейся странице Яндекса.';
			}
			async function refreshCode(){
			  await fetch('/api/refresh',{method:'POST'});
			}
			async function sendManual(){
			  const t=document.getElementById('tokenInput').value.trim();
			  if(!t) return;
			  const r=await fetch('/api/token',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({token:t})});
			  const d=await r.json();
			  if(d.ok){
			    const st=document.getElementById('status');
			    st.className='status ok';
			    st.textContent='✓ Токен принят! Возвращайтесь в Minecraft.';
			  }
			}
			poll();
			</script>
			</body>
			</html>
			""";
	}
}
