package com.neonmusic.api;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.neonmusic.api.model.AccountInfo;
import com.neonmusic.api.model.LyricsData;
import com.neonmusic.api.model.PlaylistInfo;
import com.neonmusic.api.model.TrackInfo;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Pure-Java Yandex Music API client (zero Minecraft dependencies for easy future updates).
 */
public class YandexMusicApi {
	public static final String BASE_URL = "https://api.music.yandex.net";
	private static final String USER_AGENT = "Yandex-Music-API";
	private static final String CLIENT_HEADER = "YandexMusicAndroid/24023621";
	private static final String LYRICS_SIGN_KEY = "p93jhgh689SBReK6ghtw62";
	private static final String DOWNLOAD_SIGN_SALT = "XGRlBW9FXlekgbPrRHuSiA";

	private static final Gson GSON = new GsonBuilder().create();

	private final HttpClient http;
	private volatile String token;
	private volatile AccountInfo cachedAccount;

	public record RotorBatch(String sessionId, String batchId, List<TrackInfo> tracks) {}

	public YandexMusicApi(String token) {
		this.token = normalizeToken(token);
		this.http = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(10))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();
	}

	public static String normalizeToken(String raw) {
		if (raw == null) return "";
		String s = raw.trim();
		if (s.startsWith("OAuth ")) {
			s = s.substring(6).trim();
		}
		if (s.startsWith("Bearer ")) {
			s = s.substring(7).trim();
		}
		int idx = s.indexOf("access_token=");
		if (idx >= 0) {
			s = s.substring(idx + "access_token=".length());
			int amp = s.indexOf('&');
			if (amp >= 0) {
				s = s.substring(0, amp);
			}
		}
		return s.trim();
	}

	public void setToken(String token) {
		this.token = normalizeToken(token);
		this.cachedAccount = null;
	}

	public String getToken() {
		return token;
	}

	public boolean hasToken() {
		return token != null && !token.isBlank();
	}

	public AccountInfo getCachedAccount() {
		return cachedAccount;
	}

	// ==================== Account ====================

	public AccountInfo getAccountStatus() throws IOException, InterruptedException {
		JsonElement result = getResult("/account/status");
		if (result == null || !result.isJsonObject()) {
			throw new IOException("Пустой ответ от /account/status");
		}
		JsonObject obj = result.getAsJsonObject();
		JsonObject account = obj.has("account") && obj.get("account").isJsonObject()
			? obj.getAsJsonObject("account") : new JsonObject();
		long uid = getLong(account, "uid", 0L);
		if (uid <= 0) {
			throw new IOException("Токен недействителен или аккаунт не авторизован");
		}
		String login = getString(account, "login", "");
		String displayName = getString(account, "displayName",
			getString(account, "fullName", login));
		boolean hasPlus = false;
		if (obj.has("plus") && obj.get("plus").isJsonObject()) {
			hasPlus = getBool(obj.getAsJsonObject("plus"), "hasPlus", false);
		}
		AccountInfo info = new AccountInfo(uid, login, displayName, hasPlus);
		this.cachedAccount = info;
		return info;
	}

	private long requireUid() throws IOException, InterruptedException {
		if (cachedAccount == null) {
			getAccountStatus();
		}
		return cachedAccount.uid();
	}

	// ==================== Likes ====================

	public Set<String> getLikedTrackIds() throws IOException, InterruptedException {
		long uid = requireUid();
		JsonElement result = getResult("/users/" + uid + "/likes/tracks");
		Set<String> ids = new LinkedHashSet<>();
		if (result != null && result.isJsonObject()) {
			JsonObject lib = result.getAsJsonObject().has("library") && result.getAsJsonObject().get("library").isJsonObject()
				? result.getAsJsonObject().getAsJsonObject("library")
				: result.getAsJsonObject();
			JsonArray tracks = lib.has("tracks") && lib.get("tracks").isJsonArray()
				? lib.getAsJsonArray("tracks") : null;
			if (tracks != null) {
				for (JsonElement el : tracks) {
					if (el.isJsonObject()) {
						String id = getString(el.getAsJsonObject(), "id", "");
						if (!id.isBlank()) {
							ids.add(id);
						}
					}
				}
			}
		}
		return ids;
	}

	public List<TrackInfo> getLikedTracks(int maxTracks) throws IOException, InterruptedException {
		Set<String> ids = getLikedTrackIds();
		if (ids.isEmpty()) {
			return List.of();
		}
		List<String> idList = ids.stream().limit(maxTracks).collect(Collectors.toList());
		return getTracksByIds(idList);
	}

	public List<TrackInfo> getTracksByIds(List<String> trackIds) throws IOException, InterruptedException {
		if (trackIds == null || trackIds.isEmpty()) {
			return List.of();
		}
		List<TrackInfo> all = new ArrayList<>();
		int chunkSize = 80;
		for (int i = 0; i < trackIds.size(); i += chunkSize) {
			List<String> batch = trackIds.subList(i, Math.min(i + chunkSize, trackIds.size()));
			Map<String, String> form = new HashMap<>();
			form.put("track-ids", String.join(",", batch));
			form.put("with-positions", "false");
			JsonElement result = postFormResult("/tracks", form);
			if (result != null && result.isJsonArray()) {
				for (JsonElement el : result.getAsJsonArray()) {
					TrackInfo t = parseTrack(el);
					if (t != null && t.available()) {
						all.add(t);
					}
				}
			}
		}
		return all;
	}

	public boolean likeTrack(String trackId) throws IOException, InterruptedException {
		long uid = requireUid();
		String cleanId = stripAlbumId(trackId);
		Map<String, String> form = Map.of("track-ids", cleanId);
		JsonElement result = postFormResult("/users/" + uid + "/likes/tracks/add-multiple", form);
		return result != null;
	}

	public boolean unlikeTrack(String trackId) throws IOException, InterruptedException {
		long uid = requireUid();
		String cleanId = stripAlbumId(trackId);
		Map<String, String> form = Map.of("track-ids", cleanId);
		JsonElement result = postFormResult("/users/" + uid + "/likes/tracks/remove", form);
		return result != null;
	}

	public boolean dislikeTrack(String trackId) throws IOException, InterruptedException {
		long uid = requireUid();
		String cleanId = stripAlbumId(trackId);
		Map<String, String> form = Map.of("track-ids", cleanId);
		JsonElement result = postFormResult("/users/" + uid + "/dislikes/tracks/add-multiple", form);
		return result != null;
	}

	// ==================== Playlists ====================

	public List<PlaylistInfo> getUserPlaylists() throws IOException, InterruptedException {
		long uid = requireUid();
		JsonElement result = getResult("/users/" + uid + "/playlists/list");
		List<PlaylistInfo> list = new ArrayList<>();
		if (result != null && result.isJsonArray()) {
			for (JsonElement el : result.getAsJsonArray()) {
				PlaylistInfo pl = parsePlaylist(el, false);
				if (pl != null) {
					list.add(pl);
				}
			}
		}
		return list;
	}

	public PlaylistInfo getPlaylistWithTracks(long ownerUid, long kind) throws IOException, InterruptedException {
		JsonElement result = getResult("/users/" + ownerUid + "/playlists/" + kind);
		return parsePlaylist(result, true);
	}

	// ==================== Chart ====================

	public List<TrackInfo> getChartTracks() throws IOException, InterruptedException {
		JsonElement result;
		try {
			result = getResult("/landing3/chart/russia");
		} catch (IOException e) {
			result = getResult("/landing3/chart");
		}
		List<TrackInfo> tracks = new ArrayList<>();
		if (result != null && result.isJsonObject()) {
			JsonObject obj = result.getAsJsonObject();
			JsonObject chart = obj.has("chart") && obj.get("chart").isJsonObject()
				? obj.getAsJsonObject("chart") : obj;
			if (chart.has("tracks") && chart.get("tracks").isJsonArray()) {
				for (JsonElement el : chart.getAsJsonArray("tracks")) {
					if (el.isJsonObject()) {
						JsonObject wrapper = el.getAsJsonObject();
						JsonElement trackEl = wrapper.has("track") ? wrapper.get("track") : wrapper;
						TrackInfo t = parseTrack(trackEl);
						if (t != null && t.available()) {
							tracks.add(t);
						}
					}
				}
			}
		}
		return tracks;
	}

	// ==================== My Wave (Rotor Session API + Station Fallback) ====================

	public RotorBatch startWaveSession(String seed) throws IOException, InterruptedException {
		String st = (seed == null || seed.isBlank()) ? "user:onyourwave" : seed;
		try {
			JsonObject body = new JsonObject();
			JsonArray seeds = new JsonArray();
			seeds.add(st);
			body.add("seeds", seeds);
			body.addProperty("includeTracksInResponse", true);
			body.addProperty("interactive", true);

			JsonElement result = postJsonResult("/rotor/session/new", body);
			RotorBatch batch = parseRotorResponse(result);
			if (!batch.tracks().isEmpty()) {
				return batch;
			}
		} catch (IOException e) {
			// Fallback to legacy station tracks endpoint below
		}
		return getWaveTracks(st, null);
	}

	public RotorBatch nextWaveSessionTracks(String sessionId, List<String> recentQueueIds) throws IOException, InterruptedException {
		if (sessionId == null || sessionId.isBlank()) {
			return getWaveTracks("user:onyourwave", recentQueueIds.isEmpty() ? null : recentQueueIds.get(recentQueueIds.size() - 1));
		}
		JsonObject body = new JsonObject();
		JsonArray q = new JsonArray();
		if (recentQueueIds != null) {
			for (String id : recentQueueIds) {
				if (id != null && !id.isBlank()) q.add(id);
			}
		}
		body.add("queue", q);
		JsonElement result = postJsonResult("/rotor/session/" + urlEncode(sessionId) + "/tracks", body);
		return parseRotorResponse(result);
	}

	public RotorBatch getWaveTracks(String station, String lastTrackId) throws IOException, InterruptedException {
		String st = (station == null || station.isBlank()) ? "user:onyourwave" : station;
		StringBuilder path = new StringBuilder("/rotor/station/")
			.append(urlEncodePathSegment(st))
			.append("/tracks?settings2=true");
		if (lastTrackId != null && !lastTrackId.isBlank()) {
			path.append("&queue=").append(urlEncode(lastTrackId));
		}
		JsonElement result = getResult(path.toString());
		return parseRotorResponse(result);
	}

	private RotorBatch parseRotorResponse(JsonElement result) {
		if (result == null || !result.isJsonObject()) {
			return new RotorBatch("", "", List.of());
		}
		JsonObject obj = result.getAsJsonObject();
		String sessionId = getString(obj, "radioSessionId", "");
		String batchId = getString(obj, "batchId", "");
		List<TrackInfo> tracks = new ArrayList<>();
		if (obj.has("sequence") && obj.get("sequence").isJsonArray()) {
			for (JsonElement el : obj.getAsJsonArray("sequence")) {
				if (el.isJsonObject() && el.getAsJsonObject().has("track")) {
					TrackInfo t = parseTrack(el.getAsJsonObject().get("track"));
					if (t != null && t.available()) {
						tracks.add(t);
					}
				}
			}
		}
		return new RotorBatch(sessionId, batchId, tracks);
	}

	public void sendRotorFeedback(String station, String sessionId, String type, String batchId, String trackId, Double playedSeconds) {
		try {
			String ts = DateTimeFormatter.ISO_INSTANT.format(Instant.now());
			if (sessionId != null && !sessionId.isBlank()) {
				JsonObject event = new JsonObject();
				event.addProperty("type", type);
				event.addProperty("timestamp", ts);
				if (trackId != null && !trackId.isBlank()) {
					event.addProperty("trackId", trackId);
				}
				if (playedSeconds != null) {
					event.addProperty("totalPlayedSeconds", Math.max(0.0, playedSeconds));
				}
				JsonObject payload = new JsonObject();
				payload.add("event", event);
				if (batchId != null && !batchId.isBlank()) {
					payload.addProperty("batchId", batchId);
				}
				payload.addProperty("from", "YandexMusicDesktopAppWindows");
				postJsonResult("/rotor/session/" + urlEncode(sessionId) + "/feedback", payload);
				return;
			}
			String st = (station == null || station.isBlank()) ? "user:onyourwave" : station;
			StringBuilder path = new StringBuilder("/rotor/station/")
				.append(urlEncodePathSegment(st))
				.append("/feedback");
			if (batchId != null && !batchId.isBlank()) {
				path.append("?batch-id=").append(urlEncode(batchId));
			}
			JsonObject body = new JsonObject();
			body.addProperty("type", type);
			body.addProperty("timestamp", ts);
			body.addProperty("from", "YandexMusicDesktopAppWindows");
			if (trackId != null && !trackId.isBlank()) {
				body.addProperty("trackId", trackId);
			}
			if (playedSeconds != null) {
				body.addProperty("totalPlayedSeconds", Math.max(0.0, playedSeconds));
			}
			postJsonResult(path.toString(), body);
		} catch (Exception ignored) {
			// Telemetry feedback should never interrupt playback
		}
	}

	// ==================== Search ====================

	public List<TrackInfo> searchTracks(String query, int page) throws IOException, InterruptedException {
		if (query == null || query.isBlank()) {
			return List.of();
		}
		String path = "/search?text=" + urlEncode(query.trim())
			+ "&type=track&page=" + Math.max(0, page) + "&nocorrect=false";
		JsonElement result = getResult(path);
		List<TrackInfo> list = new ArrayList<>();
		if (result != null && result.isJsonObject()) {
			JsonObject obj = result.getAsJsonObject();
			if (obj.has("tracks") && obj.get("tracks").isJsonObject()) {
				JsonObject tracksObj = obj.getAsJsonObject("tracks");
				if (tracksObj.has("results") && tracksObj.get("results").isJsonArray()) {
					for (JsonElement el : tracksObj.getAsJsonArray("results")) {
						TrackInfo t = parseTrack(el);
						if (t != null && t.available()) {
							list.add(t);
						}
					}
				}
			}
		}
		return list;
	}

	// ==================== Direct Audio URL (MP3) ====================

	public String getDirectAudioUrl(String trackId) throws IOException, InterruptedException {
		String cleanId = stripAlbumId(trackId);
		JsonElement result = getResult("/tracks/" + cleanId + "/download-info");
		if (result == null || !result.isJsonArray()) {
			throw new IOException("Нет данных о загрузке трека " + cleanId);
		}

		record DownloadOption(String codec, int bitrate, boolean preview, String infoUrl) {}
		List<DownloadOption> options = new ArrayList<>();
		for (JsonElement el : result.getAsJsonArray()) {
			if (el.isJsonObject()) {
				JsonObject o = el.getAsJsonObject();
				String codec = getString(o, "codec", "");
				int bitrate = (int) getLong(o, "bitrateInKbps", 0);
				boolean preview = getBool(o, "preview", false);
				String infoUrl = getString(o, "downloadInfoUrl", "");
				if (!infoUrl.isBlank()) {
					options.add(new DownloadOption(codec, bitrate, preview, infoUrl));
				}
			}
		}

		DownloadOption chosen = options.stream()
			.filter(o -> "mp3".equalsIgnoreCase(o.codec()))
			.sorted(Comparator
				.comparing(DownloadOption::preview) // non-preview first
				.thenComparing(Comparator.comparingInt(DownloadOption::bitrate).reversed()))
			.findFirst()
			.orElseThrow(() -> new IOException("Не найден MP3-поток для трека " + cleanId));

		byte[] xmlBytes = retrieveBytes(chosen.infoUrl());
		return buildDirectLinkFromXml(xmlBytes);
	}

	private String buildDirectLinkFromXml(byte[] xmlBytes) throws IOException {
		try {
			DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
			dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
			dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
			Document doc = dbf.newDocumentBuilder().parse(new ByteArrayInputStream(xmlBytes));

			String host = xmlTag(doc, "host");
			String path = xmlTag(doc, "path");
			String ts = xmlTag(doc, "ts");
			String s = xmlTag(doc, "s");
			if (host == null || path == null || ts == null || s == null || path.length() < 2) {
				throw new IOException("Неполный XML download-info от Yandex CDN");
			}
			String sign = md5Hex(DOWNLOAD_SIGN_SALT + path.substring(1) + s);
			return "https://" + host + "/get-mp3/" + sign + "/" + ts + path;
		} catch (IOException e) {
			throw e;
		} catch (Exception e) {
			throw new IOException("Ошибка разбора XML download-info", e);
		}
	}

	private static String xmlTag(Document doc, String tag) {
		NodeList nodes = doc.getElementsByTagName(tag);
		if (nodes.getLength() == 0) return null;
		return nodes.item(0).getTextContent();
	}

	// ==================== Lyrics (Synced LRC + Plain Fallback) ====================

	public LyricsData getTrackLyrics(String trackId, long trackDurationMs) {
		String cleanId = stripAlbumId(trackId);
		// 1. Try signed LRC synced lyrics
		try {
			LyricsData lrc = fetchSignedLyrics(cleanId, "LRC", trackDurationMs);
			if (lrc != null && !lrc.isEmpty()) {
				return lrc;
			}
		} catch (Exception ignored) {
		}
		// 2. Try signed plain TEXT lyrics
		try {
			LyricsData txt = fetchSignedLyrics(cleanId, "TEXT", trackDurationMs);
			if (txt != null && !txt.isEmpty()) {
				return txt;
			}
		} catch (Exception ignored) {
		}
		// 3. Fallback to /tracks/{id}/supplement
		try {
			JsonElement result = getResult("/tracks/" + cleanId + "/supplement");
			if (result != null && result.isJsonObject()) {
				JsonObject obj = result.getAsJsonObject();
				if (obj.has("lyrics") && obj.get("lyrics").isJsonObject()) {
					JsonObject lyr = obj.getAsJsonObject("lyrics");
					String fullLyrics = getString(lyr, "fullLyrics", "");
					if (!fullLyrics.isBlank()) {
						return LyricsData.parsePlainText(cleanId, fullLyrics, trackDurationMs, "");
					}
				}
			}
		} catch (Exception ignored) {
		}
		return LyricsData.empty(cleanId);
	}

	private LyricsData fetchSignedLyrics(String cleanId, String format, long durationMs) throws Exception {
		long timestamp = Instant.now().getEpochSecond();
		String message = cleanId + timestamp;
		String sign = hmacSha256Base64(LYRICS_SIGN_KEY, message);

		String path = "/tracks/" + cleanId + "/lyrics?format=" + urlEncode(format)
			+ "&timeStamp=" + timestamp
			+ "&sign=" + urlEncode(sign);
		JsonElement result = getResult(path);
		if (result == null || !result.isJsonObject()) {
			return LyricsData.empty(cleanId);
		}
		JsonObject obj = result.getAsJsonObject();
		String downloadUrl = getString(obj, "downloadUrl", "");
		if (downloadUrl.isBlank()) {
			return LyricsData.empty(cleanId);
		}
		List<String> writers = new ArrayList<>();
		if (obj.has("writers") && obj.get("writers").isJsonArray()) {
			for (JsonElement w : obj.getAsJsonArray("writers")) {
				if (w.isJsonPrimitive()) {
					writers.add(w.getAsString());
				}
			}
		}
		String writerStr = String.join(", ", writers);
		byte[] bytes = retrieveBytes(downloadUrl);
		String raw = new String(bytes, StandardCharsets.UTF_8);
		if ("LRC".equalsIgnoreCase(format)) {
			return LyricsData.parseLrc(cleanId, raw, durationMs, writerStr);
		}
		return LyricsData.parsePlainText(cleanId, raw, durationMs, writerStr);
	}

	// ==================== Binary Download Helper ====================

	public byte[] retrieveBytes(String url) throws IOException, InterruptedException {
		HttpRequest req = HttpRequest.newBuilder()
			.uri(URI.create(url))
			.timeout(Duration.ofSeconds(20))
			.header("User-Agent", USER_AGENT)
			.GET()
			.build();
		HttpResponse<byte[]> resp = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
		if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
			throw new IOException("HTTP " + resp.statusCode() + " при загрузке " + url);
		}
		return resp.body();
	}

	public HttpResponse<java.io.InputStream> openStream(String url) throws IOException, InterruptedException {
		HttpRequest req = HttpRequest.newBuilder()
			.uri(URI.create(url))
			.timeout(Duration.ofSeconds(20))
			.header("User-Agent", USER_AGENT)
			.GET()
			.build();
		HttpResponse<java.io.InputStream> resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
		if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
			resp.body().close();
			throw new IOException("HTTP " + resp.statusCode() + " при открытии аудиопотока");
		}
		return resp;
	}

	// ==================== HTTP Core ====================

	private HttpRequest.Builder baseRequest(String path) {
		HttpRequest.Builder b = HttpRequest.newBuilder()
			.uri(URI.create(BASE_URL + path))
			.timeout(Duration.ofSeconds(15))
			.header("User-Agent", USER_AGENT)
			.header("X-Yandex-Music-Client", CLIENT_HEADER)
			.header("Accept-Language", "ru");
		if (hasToken()) {
			b.header("Authorization", "OAuth " + token);
		}
		return b;
	}

	private JsonElement getResult(String path) throws IOException, InterruptedException {
		HttpRequest req = baseRequest(path).GET().build();
		return executeAndUnwrap(req);
	}

	private JsonElement postFormResult(String path, Map<String, String> form) throws IOException, InterruptedException {
		String body = form.entrySet().stream()
			.map(e -> urlEncode(e.getKey()) + "=" + urlEncode(e.getValue()))
			.collect(Collectors.joining("&"));
		HttpRequest req = baseRequest(path)
			.header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
			.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
			.build();
		return executeAndUnwrap(req);
	}

	private JsonElement postJsonResult(String path, JsonObject json) throws IOException, InterruptedException {
		HttpRequest req = baseRequest(path)
			.header("Content-Type", "application/json; charset=UTF-8")
			.POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(json), StandardCharsets.UTF_8))
			.build();
		return executeAndUnwrap(req);
	}

	private JsonElement executeAndUnwrap(HttpRequest req) throws IOException, InterruptedException {
		HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		int code = resp.statusCode();
		if (code == 401 || code == 403) {
			throw new IOException("Ошибка авторизации Яндекс Музыки (HTTP " + code + "). Перезайдите в аккаунт.");
		}
		if (code == 404) {
			return null;
		}
		if (code < 200 || code >= 300) {
			throw new IOException("Ошибка API Яндекс Музыки: HTTP " + code);
		}
		JsonElement root = JsonParser.parseString(resp.body());
		if (root.isJsonObject()) {
			JsonObject obj = root.getAsJsonObject();
			if (obj.has("result")) {
				return obj.get("result");
			}
			if (obj.has("error")) {
				throw new IOException("API error: " + obj.get("error"));
			}
		}
		return root;
	}

	// ==================== JSON Parsers ====================

	private static TrackInfo parseTrack(JsonElement el) {
		if (el == null || !el.isJsonObject()) return null;
		JsonObject o = el.getAsJsonObject();
		String id = getString(o, "id", "");
		if (id.isBlank()) return null;

		String title = getString(o, "title", "Без названия");
		String version = getString(o, "version", "");
		if (!version.isBlank()) {
			title = title + " (" + version + ")";
		}

		List<String> artists = new ArrayList<>();
		if (o.has("artists") && o.get("artists").isJsonArray()) {
			for (JsonElement a : o.getAsJsonArray("artists")) {
				if (a.isJsonObject()) {
					String name = getString(a.getAsJsonObject(), "name", "");
					if (!name.isBlank()) artists.add(name);
				}
			}
		}

		String albumId = "";
		String albumTitle = "";
		String coverUri = getString(o, "coverUri", "");
		if (o.has("albums") && o.get("albums").isJsonArray() && !o.getAsJsonArray("albums").isEmpty()) {
			JsonElement firstAlbum = o.getAsJsonArray("albums").get(0);
			if (firstAlbum.isJsonObject()) {
				JsonObject alb = firstAlbum.getAsJsonObject();
				albumId = getString(alb, "id", "");
				albumTitle = getString(alb, "title", "");
				if (coverUri.isBlank()) {
					coverUri = getString(alb, "coverUri", "");
				}
			}
		}

		long durationMs = getLong(o, "durationMs", 0L);
		boolean available = getBool(o, "available", true);
		boolean hasSyncedLyrics = false;
		boolean hasLyrics = false;
		if (o.has("lyricsInfo") && o.get("lyricsInfo").isJsonObject()) {
			JsonObject li = o.getAsJsonObject("lyricsInfo");
			hasSyncedLyrics = getBool(li, "hasAvailableSyncLyrics", false);
			hasLyrics = getBool(li, "hasAvailableTextLyrics", false);
		}

		return new TrackInfo(
			id, albumId, title, List.copyOf(artists), albumTitle,
			durationMs, coverUri, hasSyncedLyrics, hasLyrics, available
		);
	}

	private static PlaylistInfo parsePlaylist(JsonElement el, boolean parseTracks) {
		if (el == null || !el.isJsonObject()) return null;
		JsonObject o = el.getAsJsonObject();
		long uid = getLong(o, "uid", 0L);
		long kind = getLong(o, "kind", 0L);
		String title = getString(o, "title", "Плейлист");
		String desc = getString(o, "description", "");
		int trackCount = (int) getLong(o, "trackCount", 0L);
		String coverUri = "";
		if (o.has("ogImage")) {
			coverUri = getString(o, "ogImage", "");
		}
		if (coverUri.isBlank() && o.has("cover") && o.get("cover").isJsonObject()) {
			JsonObject cov = o.getAsJsonObject("cover");
			coverUri = getString(cov, "uri", "");
			if (coverUri.isBlank() && cov.has("itemsUri") && cov.get("itemsUri").isJsonArray()
				&& !cov.getAsJsonArray("itemsUri").isEmpty()) {
				coverUri = cov.getAsJsonArray("itemsUri").get(0).getAsString();
			}
		}

		List<TrackInfo> tracks = new ArrayList<>();
		if (parseTracks && o.has("tracks") && o.get("tracks").isJsonArray()) {
			for (JsonElement item : o.getAsJsonArray("tracks")) {
				if (item.isJsonObject()) {
					JsonObject itemObj = item.getAsJsonObject();
					JsonElement trackEl = itemObj.has("track") ? itemObj.get("track") : itemObj;
					TrackInfo t = parseTrack(trackEl);
					if (t != null && t.available()) {
						tracks.add(t);
					}
				}
			}
		}

		return new PlaylistInfo(uid, kind, title, desc, trackCount, coverUri, List.copyOf(tracks));
	}

	// ==================== Crypto & Utils ====================

	public static String stripAlbumId(String trackId) {
		if (trackId == null) return "";
		int colon = trackId.indexOf(':');
		return colon > 0 ? trackId.substring(0, colon) : trackId;
	}

	private static String hmacSha256Base64(String key, String message) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		byte[] digest = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
		return Base64.getEncoder().encodeToString(digest);
	}

	private static String md5Hex(String input) throws Exception {
		MessageDigest md = MessageDigest.getInstance("MD5");
		byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
		StringBuilder sb = new StringBuilder(32);
		for (byte b : digest) {
			sb.append(String.format("%02x", b));
		}
		return sb.toString();
	}

	private static String urlEncode(String s) {
		return URLEncoder.encode(s, StandardCharsets.UTF_8);
	}

	private static String urlEncodePathSegment(String s) {
		return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("%3A", ":");
	}

	private static String getString(JsonObject o, String key, String def) {
		if (!o.has(key) || o.get(key).isJsonNull()) return def;
		try {
			return o.get(key).getAsString();
		} catch (Exception e) {
			return def;
		}
	}

	private static long getLong(JsonObject o, String key, long def) {
		if (!o.has(key) || o.get(key).isJsonNull()) return def;
		try {
			return o.get(key).getAsLong();
		} catch (Exception e) {
			return def;
		}
	}

	private static boolean getBool(JsonObject o, String key, boolean def) {
		if (!o.has(key) || o.get(key).isJsonNull()) return def;
		try {
			return o.get(key).getAsBoolean();
		} catch (Exception e) {
			return def;
		}
	}
}
