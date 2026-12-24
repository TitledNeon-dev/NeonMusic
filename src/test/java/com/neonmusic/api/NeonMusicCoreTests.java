package com.neonmusic.api;

import com.neonmusic.api.model.LyricsData;
import com.neonmusic.api.model.TrackInfo;
import com.neonmusic.audio.Mp3AudioEngine;
import com.neonmusic.config.ListeningHistoryStore;
import com.neonmusic.config.NeonMusicConfig;
import com.neonmusic.lyrics.SpecialTrackTheme;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NeonMusicCoreTests {
	@Test
	void parsesStandardAndMultiTimestampLrc() {
		String lrc = """
			[ti:Test Song]
			[00:05.20] Первая строка песни
			[00:09.50][00:30.00] Припев в небесах
			[00:14.125] <00:14.20>Бежим <00:14.80>вперёд
			""";

		LyricsData data = LyricsData.parseLrc("12345", lrc, 180_000L, "Author");
		assertTrue(data.synced());
		assertEquals(4, data.lines().size());
		assertEquals(5200L, data.lines().get(0).startMs());
		assertEquals("Первая строка песни", data.lines().get(0).text());
		assertEquals(9500L, data.lines().get(1).startMs());
		assertEquals("Припев в небесах", data.lines().get(1).text());
		assertEquals(14125L, data.lines().get(2).startMs());
		assertEquals("Бежим вперёд", data.lines().get(2).text());
		assertEquals(30_000L, data.lines().get(3).startMs());

		assertEquals(-1, data.findActiveLineIndex(1000L));
		assertEquals(0, data.findActiveLineIndex(6000L));
		assertEquals(1, data.findActiveLineIndex(11_000L));
		assertEquals(2, data.findActiveLineIndex(15_000L));
		assertEquals(3, data.findActiveLineIndex(35_000L));
	}

	@Test
	void fallsBackToDistributedPlainTextLyrics() {
		String plain = "Строка один\n\nСтрока два\nСтрока три\n";
		LyricsData data = LyricsData.parsePlainText("99", plain, 120_000L, "");
		assertFalse(data.synced());
		assertEquals(3, data.lines().size());
		assertTrue(data.lines().get(0).startMs() < data.lines().get(1).startMs());
		assertTrue(data.lines().get(1).startMs() < data.lines().get(2).startMs());
	}

	@Test
	void normalizesOAuthTokensAndRedirectUrls() {
		assertEquals("y0_AgAAAAB123", YandexMusicApi.normalizeToken("OAuth y0_AgAAAAB123"));
		assertEquals("y0_XYZ789", YandexMusicApi.normalizeToken("https://music.yandex.ru/#access_token=y0_XYZ789&token_type=bearer&expires_in=31536000"));
		assertEquals("123456", YandexMusicApi.stripAlbumId("123456:7890"));
	}

	@Test
	void buildsConcreteYandexCoverUrl() {
		TrackInfo t = new TrackInfo("1", "2", "Title", List.of("Artist A", "Artist B"),
			"Album", 200_000L, "avatars.yandex.net/get-music-content/123/abc/%%", true, true, true);
		assertEquals("https://avatars.yandex.net/get-music-content/123/abc/200x200", t.coverUrl(200));
		assertEquals("Artist A, Artist B", t.artistsDisplay());
	}

	@Test
	void chunksLyricsRhythmicallyWithoutOrphanPrepositions() {
		List<String> chunks = com.neonmusic.lyrics.WorldLyricsManager.buildRhythmicChunks("Мы бежим в ночном городе и поём");
		assertEquals(List.of("Мы бежим", "в ночном", "городе", "и поём"), chunks);
	}

	@Test
	void detectsAllThreeSpecialTrackThemesAndAssigns3dProps() {
		TrackInfo rust = new TrackInfo("115640238", "1", "Клановая жизнь", List.of("forestdump"), "", 168220L, "", true, true, true);
		TrackInfo snow1 = new TrackInfo("1195759", "1", "Let It Snow (Remastered)", List.of("Frank Sinatra"), "", 154850L, "", true, true, true);
		TrackInfo snow2 = new TrackInfo("104400", "1", "Let It Snow, Let It Snow, Let It Snow", List.of("Dean Martin"), "", 117480L, "", true, true, true);
		TrackInfo nirvana = new TrackInfo("53404", "1", "Smells Like Teen Spirit", List.of("Nirvana"), "", 301450L, "", true, true, true);
		TrackInfo other = new TrackInfo("999", "1", "Random Track", List.of("Artist"), "", 180000L, "", true, true, true);

		assertEquals(SpecialTrackTheme.RUST_CLAN, SpecialTrackTheme.detect(rust));
		assertEquals(SpecialTrackTheme.LET_IT_SNOW, SpecialTrackTheme.detect(snow1));
		assertEquals(SpecialTrackTheme.LET_IT_SNOW, SpecialTrackTheme.detect(snow2));
		assertEquals(SpecialTrackTheme.NIRVANA_GRUNGE, SpecialTrackTheme.detect(nirvana));
		assertEquals(SpecialTrackTheme.NONE, SpecialTrackTheme.detect(other));

		// Verify real 3D props (not text tags!) are assigned to key lines
		assertEquals(SpecialTrackTheme.PropKind.RUST_C4,
			SpecialTrackTheme.RUST_CLAN.styleForWord("с рейдов", "я таскаю с рейдов loot", 0, 0.5f, true).propKind());
		assertEquals(SpecialTrackTheme.PropKind.RUST_SULFUR,
			SpecialTrackTheme.RUST_CLAN.styleForWord("руду фармить", "придётся руду фармить", 1, 0.3f, false).propKind());
		assertEquals(SpecialTrackTheme.PropKind.RUST_CODELOCK,
			SpecialTrackTheme.RUST_CLAN.styleForWord("пароль", "открыл дверь пароль", 2, 0.3f, false).propKind());
		assertEquals(SpecialTrackTheme.PropKind.SNOW_CRYSTAL,
			SpecialTrackTheme.LET_IT_SNOW.styleForWord("let it snow", "let it snow, let it snow", 0, 0.2f, true).propKind());
		assertEquals(SpecialTrackTheme.PropKind.SNOW_STAR,
			SpecialTrackTheme.LET_IT_SNOW.styleForWord("fire", "but the fire is so delightful", 1, 0.2f, false).propKind());
		assertEquals(SpecialTrackTheme.PropKind.NIRVANA_SMILEY,
			SpecialTrackTheme.NIRVANA_GRUNGE.styleForWord("entertain us", "here we are now, entertain us", 0, 0.8f, true).propKind());

		// Verify ALL 23 special tracks (3 original + 20 latest Liked) have valid ID detection, badges, preview keys, and styles
		List<SpecialTrackTheme> all = SpecialTrackTheme.allSpecial();
		assertEquals(23, all.size());
		java.util.Set<String> keys = new java.util.HashSet<>();
		for (SpecialTrackTheme st : all) {
			assertTrue(keys.add(st.previewKey()), "Duplicate preview key: " + st.previewKey());
			assertFalse(st.displayBadge().isBlank(), "Missing badge for " + st);
			assertEquals(3, st.previewLines().size(), "Expected 3 preview lines for " + st);
			assertEquals(st, SpecialTrackTheme.byPreviewKey(st.previewKey()));
			var styled = st.styleForWord(st.previewLines().get(0), st.previewLines().get(0), 0, 0.7f, true);
			assertNotNull(styled.animStyle());
			assertNotNull(styled.propKind());
			assertNotNull(styled.stageEffect());
		}

		// Verify key liked track ID mappings & bespoke 3D props
		assertEquals(SpecialTrackTheme.DONT_TOUCH, SpecialTrackTheme.detect(new TrackInfo("157480645", "1", "DONT TOUCH", List.of("whitek3d"), "", 147000L, "", true, true, true)));
		assertEquals(SpecialTrackTheme.SONIC_JEANS, SpecialTrackTheme.detect(new TrackInfo("147644849", "1", "свисают джинсы", List.of("DOFIN"), "", 94000L, "", true, true, true)));
		assertEquals(SpecialTrackTheme.ARMORCLUB_2, SpecialTrackTheme.detect(new TrackInfo("131079213", "1", "armorclub 2", List.of("FORTUNA 812"), "", 129000L, "", true, true, true)));
		assertEquals(SpecialTrackTheme.SLEEP_MODE, SpecialTrackTheme.detect(new TrackInfo("148082061", "1", "sleep mode", List.of("onda andar"), "", 172000L, "", true, true, true)));
		assertEquals(SpecialTrackTheme.ODINOCHESTVO, SpecialTrackTheme.detect(new TrackInfo("127466730", "1", "Одиночество", List.of("Owar1"), "", 92000L, "", true, true, true)));
		assertEquals(SpecialTrackTheme.POHOZHI_BLIZZARD, SpecialTrackTheme.detect(new TrackInfo("146343472", "1", "похожи", List.of("whylovly"), "", 160000L, "", true, true, true)));
		assertEquals(SpecialTrackTheme.LOREAL_PARIS, SpecialTrackTheme.detect(new TrackInfo("145120986", "1", "L'OREAL PARIS", List.of("dexey!"), "", 112000L, "", true, true, true)));
		assertTrue(SpecialTrackTheme.POHOZHI_BLIZZARD.hasFrostVignette());
		assertEquals(SpecialTrackTheme.StageEffect.LIGHTHOUSE_BEAM,
			SpecialTrackTheme.SLEEP_MODE.styleForWord("маяк", "рисую маяк", 0, 0.4f, true).stageEffect());
		assertEquals(SpecialTrackTheme.PropKind.CHERRY_BLOSSOM,
			SpecialTrackTheme.ODINOCHESTVO.styleForWord("весна", "бесконечное лето или весна", 0, 0.4f, true).propKind());
	}

	@Test
	void goertzelSpectrumAnalyzerSeparatesBassAndTrebleCleanly() {
		float[] bassRing = new float[512];
		float[] trebleRing = new float[512];
		int sr = 44100;
		for (int i = 0; i < 512; i++) {
			// Pure 82 Hz sub-bass sine wave (matches band 1)
			bassRing[i] = (float) Math.sin(2.0 * Math.PI * 82.0 * i / sr);
			// Pure 6200 Hz treble sine wave (matches band 13)
			trebleRing[i] = (float) Math.sin(2.0 * Math.PI * 6200.0 * i / sr);
		}
		float[] bassBands = Mp3AudioEngine.computeGoertzelBands(bassRing, 511, sr);
		float[] trebleBands = Mp3AudioEngine.computeGoertzelBands(trebleRing, 511, sr);

		assertEquals(16, bassBands.length);
		for (int i = 0; i < 16; i++) {
			assertFalse(Float.isNaN(bassBands[i]));
			assertTrue(bassBands[i] >= 0.0f && bassBands[i] <= 1.0f);
			assertFalse(Float.isNaN(trebleBands[i]));
			assertTrue(trebleBands[i] >= 0.0f && trebleBands[i] <= 1.0f);
		}
		assertTrue(bassBands[1] > bassBands[13] + 0.35f, "Bass tone must dominate low band over treble band");
		assertTrue(trebleBands[13] > trebleBands[1] + 0.35f, "Treble tone must dominate high band over bass band");
	}

	@Test
	void persistsListeningHistoryAndDeduplicates(@TempDir Path tempDir) {
		ListeningHistoryStore store = new ListeningHistoryStore(tempDir);
		TrackInfo t1 = new TrackInfo("115640238", "1", "Клановая жизнь", List.of("forestdump"), "", 168220L, "", true, true, true);
		TrackInfo t2 = new TrackInfo("53404", "2", "Smells Like Teen Spirit", List.of("Nirvana"), "", 301450L, "", true, true, true);

		store.recordPlayed(t1);
		store.recordPlayed(t2);
		store.recordPlayed(t1); // Re-playing t1 moves it back to index 0 without duplicate
		store.saveNow();

		ListeningHistoryStore reloaded = new ListeningHistoryStore(tempDir);
		List<TrackInfo> list = reloaded.getRecentTracks();
		assertEquals(2, list.size());
		assertEquals("115640238", list.get(0).id());
		assertEquals("53404", list.get(1).id());
	}

	@Test
	void migratesConfigToV5WhilePreservingUserTokenAndHudPos(@TempDir Path tempDir) throws Exception {
		String oldV3Json = """
			{
			  "configVersion": 3,
			  "yandexToken": "y0_keep_me_safe",
			  "hudXPercent": 0.77,
			  "hudYPercent": 0.42
			}
			""";
		Files.writeString(tempDir.resolve("neonmusic.json"), oldV3Json, StandardCharsets.UTF_8);

		NeonMusicConfig migrated = NeonMusicConfig.load(tempDir);
		assertEquals(7, migrated.configVersion);
		assertEquals(NeonMusicConfig.EqPreset.FLAT, migrated.eqPreset);
		assertEquals("y0_keep_me_safe", migrated.yandexToken);
		assertEquals(0.77f, migrated.hudXPercent, 0.001f);
		assertEquals(0.42f, migrated.hudYPercent, 0.001f);
		assertTrue(migrated.hudMarqueeScroll);
		assertTrue(migrated.hudWinterFrostOverlay);
		assertTrue(migrated.lyrics3dSpecialAnimations);
		assertTrue(migrated.overheadEnabled);
		assertTrue(migrated.overheadShareMyMusic);
		assertTrue(migrated.overheadShowSelf);
		assertTrue(migrated.overheadShowLyrics);
		assertEquals(1.0f, migrated.overheadScale, 0.001f);

		migrated.recordSearchQuery("Nirvana");
		migrated.recordSearchQuery("Let It Snow");
		migrated.recordSearchQuery("nirvana"); // case-insensitive dedupe -> moves to top
		assertEquals(2, migrated.recentSearches.size());
		assertEquals("nirvana", migrated.recentSearches.get(0));
	}

	@Test
	void exportsAndImportsStyleProfileWithoutLeakingToken(@TempDir Path tempDir) {
		NeonMusicConfig src = NeonMusicConfig.load(tempDir);
		src.yandexToken = "y0_SUPER_SECRET_TOKEN";
		src.hudStyle = NeonMusicConfig.HudStyle.VINYL_DISC;
		src.lyrics3dMaxActive = 40;
		src.bassBoost = 0.65f;

		String exported = src.exportStyleProfileJson();
		assertFalse(exported.contains("SUPER_SECRET_TOKEN"), "Exported style JSON must NEVER leak yandexToken!");

		NeonMusicConfig dst = new NeonMusicConfig();
		dst.yandexToken = "y0_OTHER_USER_TOKEN";
		assertTrue(dst.importStyleProfileJson(exported));
		assertEquals("y0_OTHER_USER_TOKEN", dst.yandexToken, "Import must preserve local token!");
		assertEquals(NeonMusicConfig.HudStyle.VINYL_DISC, dst.hudStyle);
		assertEquals(40, dst.lyrics3dMaxActive);
		assertEquals(0.65f, dst.bassBoost, 0.001f);
	}

	@Test
	void validatesAllSixDspEqPresets() {
		assertEquals(6, NeonMusicConfig.EqPreset.values().length);
		for (NeonMusicConfig.EqPreset p : NeonMusicConfig.EqPreset.values()) {
			assertFalse(p.label().isBlank());
			assertTrue(p.lowGain() > 0.2f && p.lowGain() < 2.2f);
			assertTrue(p.midGain() > 0.2f && p.midGain() < 2.2f);
			assertTrue(p.highGain() > 0.2f && p.highGain() < 2.2f);
		}
	}

	@Test
	void persistsPerTrackSyncOffsetsAndClearsOnZero(@TempDir Path tempDir) {
		NeonMusicConfig cfg = NeonMusicConfig.load(tempDir);
		cfg.lyrics3dOffsetMs = 120;
		cfg.setTrackOffsetMs("115640238:999", -350);
		assertEquals(-230, cfg.getEffectiveLyricOffsetMs("115640238"));
		assertEquals(-230, cfg.getEffectiveLyricOffsetMs("115640238:999"));
		assertEquals(120, cfg.getEffectiveLyricOffsetMs("53404"));

		NeonMusicConfig reloaded = NeonMusicConfig.load(tempDir);
		assertEquals(-230, reloaded.getEffectiveLyricOffsetMs("115640238"));

		// Clamping & zero reset
		reloaded.setTrackOffsetMs("115640238", 9999);
		assertEquals(120 + 1500, reloaded.getEffectiveLyricOffsetMs("115640238"));
		reloaded.setTrackOffsetMs("115640238", 0);
		assertEquals(120, reloaded.getEffectiveLyricOffsetMs("115640238"));
	}

	@Test
	void buildsValidYandexShareUrlsWithAndWithoutAlbumId() {
		TrackInfo withAlbum = new TrackInfo("115640238", "26641802", "Клановая жизнь", List.of("forestdump"), "", 168000L, "", true, true, true);
		TrackInfo trackOnly = new TrackInfo("53404:77", "", "Smells Like Teen Spirit", List.of("Nirvana"), "", 301000L, "", true, true, true);

		assertEquals("https://music.yandex.ru/album/26641802/track/115640238", withAlbum.shareUrl());
		assertEquals("https://music.yandex.ru/track/53404", trackOnly.shareUrl());
	}

	@Test
	void guaranteesWcagContrastSafetyForDarkAndSaturatedCovers() {
		int darkHudBg = 0xFF121216;
		int pitchBlack = 0xFF000000;
		int deepNavy = 0xFF060B2A;
		int pureBlue = 0xFF0000FF;
		int yandexYellow = 0xFFFFDB4D;

		int safeBlack = com.neonmusic.mc.render.UiRenderHelper.ensureReadableContrast(pitchBlack);
		int safeNavy = com.neonmusic.mc.render.UiRenderHelper.ensureReadableContrast(deepNavy);
		int safeBlue = com.neonmusic.mc.render.UiRenderHelper.ensureReadableContrast(pureBlue);
		int safeYellow = com.neonmusic.mc.render.UiRenderHelper.ensureReadableContrast(yandexYellow);
		int aaaNavy = com.neonmusic.mc.render.UiRenderHelper.ensureHighContrast(deepNavy);

		assertTrue(com.neonmusic.mc.render.UiRenderHelper.contrastRatio(safeBlack, darkHudBg) >= 4.8, "Pitch-black must lift to >= 4.8:1");
		assertTrue(com.neonmusic.mc.render.UiRenderHelper.contrastRatio(safeNavy, darkHudBg) >= 4.8, "Deep navy must lift to >= 4.8:1");
		assertTrue(com.neonmusic.mc.render.UiRenderHelper.contrastRatio(safeBlue, darkHudBg) >= 4.8, "Pure blue must lift to >= 4.8:1");
		assertTrue(com.neonmusic.mc.render.UiRenderHelper.contrastRatio(aaaNavy, darkHudBg) >= 8.5, "High-contrast AAA lift must exceed 8.5:1");
		assertEquals(yandexYellow, safeYellow, "Already-bright Yandex Yellow must remain untouched");
	}

	@Test
	void validatesAllConfigEnumsHaveLabelsAndCycleFullCircle() {
		NeonMusicConfig.DefaultPhysics p = NeonMusicConfig.DefaultPhysics.values()[0];
		for (int i = 0; i < NeonMusicConfig.DefaultPhysics.values().length; i++) {
			assertFalse(p.label().isBlank());
			p = p.next();
		}
		assertEquals(NeonMusicConfig.DefaultPhysics.values()[0], p);

		NeonMusicConfig.HudStyle hs = NeonMusicConfig.HudStyle.values()[0];
		for (int i = 0; i < NeonMusicConfig.HudStyle.values().length; i++) {
			assertFalse(hs.label().isBlank());
			hs = hs.next();
		}
		assertEquals(NeonMusicConfig.HudStyle.values()[0], hs);
		assertEquals(5, NeonMusicConfig.HudStyle.values().length);
		assertEquals(8, NeonMusicConfig.DefaultPhysics.values().length);
	}

	@Test
	void handlesSleepTimerScheduleAndCancellation(@TempDir Path tempDir) {
		NeonMusicConfig cfg = NeonMusicConfig.load(tempDir);
		var ctrl = new com.neonmusic.audio.MusicPlayerController(cfg);
		try {
			assertEquals(0L, ctrl.getSleepTimerRemainingSec());
			ctrl.setSleepTimerMinutes(15);
			long rem = ctrl.getSleepTimerRemainingSec();
			assertTrue(rem >= 890L && rem <= 901L, "Expected ~900s remaining, got " + rem);
			ctrl.setSleepTimerMinutes(0);
			assertEquals(0L, ctrl.getSleepTimerRemainingSec());
		} finally {
			ctrl.shutdown();
		}
	}

	@Test
	void wrapsLongLyricsIntoBalancedTwoLineChunks() {
		assertTrue(com.neonmusic.lyrics.WorldLyricsManager.wrapIntoBalancedLines("   ", 20).isEmpty());
		assertEquals(List.of("Короткая строка"),
			com.neonmusic.lyrics.WorldLyricsManager.wrapIntoBalancedLines("Короткая строка", 22));
		List<String> wrapped = com.neonmusic.lyrics.WorldLyricsManager.wrapIntoBalancedLines(
			"Бесконечное лето или весна но я снова один в ночи", 22);
		assertEquals(2, wrapped.size());
		assertFalse(wrapped.get(0).isBlank());
		assertFalse(wrapped.get(1).isBlank());
	}

	@Test
	void persistsCustomTrackThemesAndAppliesStudioPresets(@TempDir Path tempDir) {
		var store = new com.neonmusic.lyrics.CustomTrackThemeStore(tempDir);
		TrackInfo t = new TrackInfo("987654:123", "123", "Test Track", List.of("Artist"), "", 180000L, "", true, true, true);
		assertNull(store.getForTrack(t));

		var preset = com.neonmusic.lyrics.CustomTrackThemeStore.StudioPreset.byKey("cyber");
		assertNotNull(preset);
		store.putForTrack(t.id(), preset.toEntry());
		assertEquals(1, store.size());

		var reloaded = new com.neonmusic.lyrics.CustomTrackThemeStore(tempDir);
		var found = reloaded.getForTrack(t);
		assertNotNull(found);
		assertEquals(SpecialTrackTheme.AnimStyle.GLITCH_PULSE, found.resolvedAnim());
		assertEquals(SpecialTrackTheme.PropKind.CHROME_SHIELD, found.resolvedProp());
		assertEquals(SpecialTrackTheme.StageEffect.CLUB_LASERS, found.resolvedStage());
		assertEquals(com.neonmusic.lyrics.CustomTrackThemeStore.Atmosphere.SPARKS, found.resolvedAtmosphere());

		reloaded.removeForTrack(t.id());
		assertNull(reloaded.getForTrack(t));
		assertEquals(0, reloaded.size());
	}

	@Test
	void buildsWordStylingAndParsesCustomThemeEnumsSafely() {
		var malformed = new com.neonmusic.lyrics.CustomTrackThemeStore.CustomThemeEntry(
			"", "UNKNOWN_ANIM", "UNKNOWN_PROP", "UNKNOWN_STAGE", "UNKNOWN_ATMO",
			0, 0, true, false
		);
		assertEquals(SpecialTrackTheme.AnimStyle.STANDARD, malformed.resolvedAnim());
		assertEquals(SpecialTrackTheme.PropKind.NONE, malformed.resolvedProp());
		assertEquals(SpecialTrackTheme.StageEffect.NONE, malformed.resolvedStage());
		assertEquals(com.neonmusic.lyrics.CustomTrackThemeStore.Atmosphere.NONE, malformed.resolvedAtmosphere());
		assertEquals("Своя 3D-тема", malformed.displayBadge());

		var styled = malformed.toWordStyling(0xFFFFDB4D, 0xFFFF4663, 0.7f, true);
		assertEquals(0xFFFFDB4D, styled.primaryColor());
		assertTrue(styled.shockwaveRing());
		assertEquals(6, com.neonmusic.lyrics.CustomTrackThemeStore.StudioPreset.values().length);
		assertEquals(7, com.neonmusic.lyrics.CustomTrackThemeStore.Atmosphere.values().length);
	}

	@Test
	void togglesMutePreservingPreviousVolume(@TempDir Path tempDir) {
		NeonMusicConfig cfg = NeonMusicConfig.load(tempDir);
		var ctrl = new com.neonmusic.audio.MusicPlayerController(cfg);
		try {
			ctrl.setVolume(0.72f);
			assertFalse(ctrl.isMuted());
			assertTrue(ctrl.toggleMute(), "First toggle must mute");
			assertTrue(ctrl.isMuted());
			assertEquals(0.0f, ctrl.audio().getVolume(), 0.001f);

			assertFalse(ctrl.toggleMute(), "Second toggle must restore previous volume");
			assertFalse(ctrl.isMuted());
			assertEquals(0.72f, ctrl.audio().getVolume(), 0.001f);
		} finally {
			ctrl.shutdown();
		}
	}

	@Test
	void encodesAndDecodesMqtt311FramesAndRemainingLength() throws Exception {
		// Variable-length MQTT integer encoding round-trip across boundary values
		for (int n : new int[]{0, 1, 127, 128, 255, 16383, 16384, 65535}) {
			byte[] enc = com.neonmusic.net.MqttPresenceClient.encodeRemainingLength(n);
			int dec = com.neonmusic.net.MqttPresenceClient.readRemainingLength(
				new java.io.DataInputStream(new java.io.ByteArrayInputStream(enc)));
			assertEquals(n, dec, "Remaining length mismatch for " + n);
		}

		byte[] conn = com.neonmusic.net.MqttPresenceClient.encodeConnect("nm-test123", 30);
		assertEquals((byte) 0x10, conn[0]);

		byte[] sub = com.neonmusic.net.MqttPresenceClient.encodeSubscribe(7, "neonmusic/v1/r/abcdef0123456789");
		assertEquals((byte) 0x82, sub[0]);

		byte[] payload = "{\"v\":1,\"title\":\"Клановая жизнь\"}".getBytes(StandardCharsets.UTF_8);
		byte[] pub = com.neonmusic.net.MqttPresenceClient.encodePublish("neonmusic/v1/r/test", payload);
		assertEquals((byte) 0x30, pub[0]);

		// Decode publish frame body after header + remaining length
		var din = new java.io.DataInputStream(new java.io.ByteArrayInputStream(pub));
		assertEquals(0x30, din.readUnsignedByte());
		int remLen = com.neonmusic.net.MqttPresenceClient.readRemainingLength(din);
		byte[] body = new byte[remLen];
		din.readFully(body);
		var decoded = com.neonmusic.net.MqttPresenceClient.decodePublishBody(body, 0);
		assertNotNull(decoded);
		assertEquals("neonmusic/v1/r/test", decoded.topic());
		assertArrayEquals(payload, decoded.payload());
	}

	@Test
	void serializesPresencePayloadAndInterpolatesPlaybackPosition() {
		long t0 = 1_700_000_000_000L;
		var playing = new com.neonmusic.net.PresencePayload(
			1, "11111111-2222-3333-4444-555555555555", "Steve",
			"115640238", "26641802", "Клановая жизнь", "forestdump",
			"avatars.yandex.net/get-music-content/1/a/%%",
			168_000L, 42_000L, true, t0, "Таскаю с рейдов", "3D-тема: Rust", 0.75f
		);
		String json = playing.toJson();
		assertFalse(json.contains("yandexToken"), "Presence payload must never include any auth fields");

		var parsed = com.neonmusic.net.PresencePayload.fromJson(json);
		assertNotNull(parsed);
		assertTrue(parsed.hasTrack());
		assertEquals("Клановая жизнь", parsed.title());
		assertEquals("https://avatars.yandex.net/get-music-content/1/a/200x200", parsed.coverUrl(200));
		assertEquals(45_500L, parsed.estimatedPositionMs(t0 + 3_500L), "Playing track must interpolate smoothly");
		assertEquals(57_000L, parsed.estimatedPositionMs(t0 + 500_000L), "Must cap extrapolation at +15s between heartbeats");

		var nearEnd = new com.neonmusic.net.PresencePayload(
			1, "11111111-2222-3333-4444-555555555555", "Steve",
			"115640238", "26641802", "Клановая жизнь", "forestdump", "",
			168_000L, 165_000L, true, t0, "", "", 0.5f
		);
		assertEquals(168_000L, nearEnd.estimatedPositionMs(t0 + 6_000L), "Must clamp cleanly to track duration");

		var paused = new com.neonmusic.net.PresencePayload(
			1, "11111111-2222-3333-4444-555555555555", "Steve",
			"115640238", "26641802", "Клановая жизнь", "forestdump", "",
			168_000L, 42_000L, false, t0, "", "", 0.0f
		);
		assertEquals(42_000L, paused.estimatedPositionMs(t0 + 8_000L), "Paused track must NOT advance clock");
	}

	@Test
	void buildsPerPlayerTopicsAndMatchesPlayersByUuidOrUsername(@TempDir Path tempDir) {
		assertEquals("neonmusic/v1/p/titledneon", com.neonmusic.net.MusicPresenceManager.playerTopic("TitledNeon"));
		assertEquals("neonmusic/v1/p/excellentbooost", com.neonmusic.net.MusicPresenceManager.playerTopic(" ExcellentBooost "));
		assertEquals("alex_99", com.neonmusic.net.MusicPresenceManager.sanitizePlayerKey("Alex_99!"));

		NeonMusicConfig cfg = NeonMusicConfig.load(tempDir);
		var ctrl = new com.neonmusic.audio.MusicPlayerController(cfg);
		var pm = new com.neonmusic.net.MusicPresenceManager(ctrl, null);
		try {
			long now = System.currentTimeMillis();
			java.util.UUID realUuid = java.util.UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
			var payload = new com.neonmusic.net.PresencePayload(
				1, realUuid.toString(), "AlexPro", "53404", "1", "Smells Like Teen Spirit", "Nirvana",
				"", 301_000L, 12_000L, true, now, "Hello, hello, hello", "3D-тема: Гранж", 0.6f
			);
			pm.ingestPayload(payload, now);

			// Exact UUID lookup
			assertNotNull(pm.getPlayerMusic(realUuid, "OtherName"));
			// Username fallback (crucial for offline/TLauncher & LAN worlds!)
			assertNotNull(pm.getPlayerMusic(java.util.UUID.randomUUID(), "alexpro"));
			assertEquals(1, pm.getActiveRemotePlayers(java.util.UUID.randomUUID(), "TitledNeon").size());
			assertEquals(0, pm.getActiveRemotePlayers(realUuid, "AlexPro").size());

			// Prune after TTL expiry (> 14s)
			pm.pruneExpired(now + 20_000L);
			assertNull(pm.getPlayerMusic(realUuid, "AlexPro"));
		} finally {
			pm.shutdown();
			ctrl.shutdown();
		}
	}

	@Test
	void resamplesPcmCleanlyForSlowedAndNightcoreSpeeds() {
		int frames = 1152;
		int channels = 2;
		byte[] src = new byte[frames * channels * 2];
		for (int i = 0; i < frames; i++) {
			short v = (short) (Math.sin(2.0 * Math.PI * 440.0 * i / 44100.0) * 18000.0);
			for (int ch = 0; ch < channels; ch++) {
				int idx = (i * channels + ch) * 2;
				src[idx] = (byte) (v & 0xFF);
				src[idx + 1] = (byte) ((v >>> 8) & 0xFF);
			}
		}

		// Slowed (0.82x) produces MORE output frames (~1405)
		double[] slowPhase = {0.0};
		short[] slowTail = new short[2];
		byte[] slowDst = new byte[2000 * channels * 2];
		int slowOut = Mp3AudioEngine.resamplePcm16(src, frames, channels, 0.82, slowPhase, slowTail, slowDst);
		assertTrue(slowOut >= 1400 && slowOut <= 1410, "Expected ~1405 slowed frames, got " + slowOut);

		// Nightcore (1.25x) produces FEWER output frames (~922)
		double[] fastPhase = {0.0};
		short[] fastTail = new short[2];
		byte[] fastDst = new byte[2000 * channels * 2];
		int fastOut = Mp3AudioEngine.resamplePcm16(src, frames, channels, 1.25, fastPhase, fastTail, fastDst);
		assertTrue(fastOut >= 918 && fastOut <= 926, "Expected ~922 nightcore frames, got " + fastOut);

		// Verify all 5 SpeedMode enum presets & lookup keys
		assertEquals(5, NeonMusicConfig.SpeedMode.values().length);
		assertEquals(NeonMusicConfig.SpeedMode.NIGHTCORE, NeonMusicConfig.SpeedMode.byKey("nightcore"));
		assertEquals(NeonMusicConfig.SpeedMode.SLOWED, NeonMusicConfig.SpeedMode.byKey("slowed"));
	}

	@Test
	void tracksListeningAnalyticsTopHitsAndMigratesLegacyHistory(@TempDir Path tempDir) throws Exception {
		// 1. Legacy v1 array JSON must load cleanly and seed analytics
		String legacyJson = """
			[
			  {"id":"53404","albumId":"1","title":"Smells Like Teen Spirit","artists":["Nirvana"],"albumTitle":"Nevermind","durationMs":301000,"coverUri":"","available":true,"hasLyrics":true,"hasSyncedLyrics":true}
			]
			""";
		Files.writeString(tempDir.resolve("neonmusic_history.json"), legacyJson, StandardCharsets.UTF_8);

		ListeningHistoryStore store = new ListeningHistoryStore(tempDir);
		assertEquals(1, store.getRecentTracks().size());
		assertEquals(1, store.getPlayCount("53404"));
		assertEquals(1L, store.getTotalPlays());

		// 2. Repeated plays build Top Hits & Top Artist ranking accurately
		TrackInfo rust = new TrackInfo("115640238:99", "99", "Клановая жизнь", List.of("forestdump"), "", 168220L, "", true, true, true);
		TrackInfo snow = new TrackInfo("1195759", "2", "Let It Snow!", List.of("Frank Sinatra"), "", 154850L, "", true, true, true);
		store.recordPlayed(rust);
		store.recordPlayed(snow);
		store.recordPlayed(rust);
		store.recordPlayed(rust);
		store.addListeningSeconds(3785L);
		store.saveNow();

		ListeningHistoryStore reloaded = new ListeningHistoryStore(tempDir);
		assertEquals(5L, reloaded.getTotalPlays());
		assertEquals(3785L, reloaded.getTotalListeningSeconds());
		assertEquals("1 ч 3 мин", ListeningHistoryStore.formatListeningDuration(reloaded.getTotalListeningSeconds()));
		assertEquals(3, reloaded.getPlayCount("115640238"));
		assertNotNull(reloaded.getTopArtist());
		assertEquals("forestdump", reloaded.getTopArtist().name());
		assertEquals(3, reloaded.getTopArtist().plays());

		List<TrackInfo> top = reloaded.getTopTracks(3);
		assertEquals(3, top.size());
		assertEquals("115640238:99", top.get(0).id());

		reloaded.clearAllStats();
		assertEquals(0L, reloaded.getTotalPlays());
		assertEquals(0L, reloaded.getTotalListeningSeconds());
		assertTrue(reloaded.getTopTracks(5).isEmpty());
	}

	@Test
	void computesStableAutoGainNormalizationWithinSafeBounds() {
		// Quiet track RMS (0.04) should ramp gain up without exceeding 1.65x ceiling
		float gQuiet = 1.0f;
		for (int i = 0; i < 80; i++) {
			gQuiet = Mp3AudioEngine.computeNextAgcGain(gQuiet, 0.04f);
		}
		assertTrue(gQuiet > 1.35f && gQuiet <= 1.65f, "Quiet RMS must lift gain safely, got " + gQuiet);

		// Loud mastered track RMS (0.55) should attenuate quickly without dropping below 0.55x floor
		float gLoud = 1.0f;
		for (int i = 0; i < 30; i++) {
			gLoud = Mp3AudioEngine.computeNextAgcGain(gLoud, 0.55f);
		}
		assertTrue(gLoud >= 0.55f && gLoud < 0.72f, "Loud RMS must attenuate safely, got " + gLoud);

		// Silence must relax gently back toward 1.0 instead of pumping noise floor
		float gSilent = Mp3AudioEngine.computeNextAgcGain(1.50f, 0.002f);
		assertTrue(gSilent < 1.50f && gSilent > 1.0f, "Silence must relax smoothly toward unity gain");
	}

	@Test
	void validatesAndClearsAbChorusLoopMarkers() {
		Mp3AudioEngine engine = new Mp3AudioEngine();
		assertFalse(engine.isLoopActive());

		// Setting B without A fails cleanly
		assertFalse(engine.setLoopEndMs(25_000L));

		engine.setLoopStartMs(42_000L);
		assertEquals(42_000L, engine.getLoopStartMs());
		assertFalse(engine.isLoopActive());

		// Too-short segment (< 1000ms) is rejected
		assertFalse(engine.setLoopEndMs(42_500L));
		assertFalse(engine.isLoopActive());

		// Valid chorus range activates loop cleanly
		assertTrue(engine.setLoopEndMs(68_000L));
		assertTrue(engine.isLoopActive());
		assertEquals(68_000L, engine.getLoopEndMs());

		// Moving A past B invalidates old B cleanly
		engine.setLoopStartMs(70_000L);
		assertFalse(engine.isLoopActive());
		assertEquals(-1L, engine.getLoopEndMs());

		engine.clearLoop();
		assertEquals(-1L, engine.getLoopStartMs());
		assertEquals(-1L, engine.getLoopEndMs());
	}

	@Test
	void producesStableStereoReverbImpulseDecay() {
		var dsp = new Mp3AudioEngine.StereoReverbDsp(44100);
		float[] out = new float[2];
		// Feed a clean unit impulse, then measure reverberation tail over 6000 samples (~136ms)
		dsp.processStereo(0.9f, 0.9f, 0.42f, 0.83f, 0.22f, out);
		double earlyEnergy = 0.0;
		double lateEnergy = 0.0;
		for (int i = 0; i < 16_000; i++) {
			dsp.processStereo(0.0f, 0.0f, 0.42f, 0.83f, 0.22f, out);
			assertFalse(Float.isNaN(out[0]) || Float.isNaN(out[1]), "Reverb must never produce NaN");
			assertTrue(Math.abs(out[0]) < 1.5f && Math.abs(out[1]) < 1.5f, "Reverb must remain strictly bounded");
			double e = out[0] * out[0] + out[1] * out[1];
			if (i >= 1200 && i < 4000) earlyEnergy += e;
			if (i >= 12_000) lateEnergy += e;
		}
		assertTrue(earlyEnergy > 0.01, "Reverb must produce audible reflections after delay tap, got " + earlyEnergy);
		assertTrue(lateEnergy < earlyEnergy, "Reverb tail must decay smoothly over time");
		assertEquals(4, NeonMusicConfig.ReverbPreset.values().length);
		assertEquals(NeonMusicConfig.ReverbPreset.SPACE, NeonMusicConfig.ReverbPreset.byKey("space"));
	}

	@Test
	void orbits8dStereoGainsWithConstantPower() {
		float[] lr = new float[2];
		Mp3AudioEngine.compute8dChannelGains(Math.PI * 0.5, lr); // Rightmost peak
		assertTrue(lr[1] > lr[0] + 0.5f, "At +PI/2 right ear must lead left ear");

		Mp3AudioEngine.compute8dChannelGains(-Math.PI * 0.5, lr); // Leftmost peak
		assertTrue(lr[0] > lr[1] + 0.5f, "At -PI/2 left ear must lead right ear");

		for (int i = 0; i < 16; i++) {
			double ph = (i * 2.0 * Math.PI) / 16.0;
			Mp3AudioEngine.compute8dChannelGains(ph, lr);
			float power = lr[0] * lr[0] + lr[1] * lr[1];
			assertTrue(power >= 0.62f && power <= 1.05f, "8D panner must preserve balanced power, got " + power);
		}
	}

	@Test
	void detectsMinecraftWorldVibesForDimensionsWeatherAndTime() {
		var nether = com.neonmusic.audio.WorldVibeDetector.resolveVibe(
			new com.neonmusic.audio.WorldVibeDetector.WorldContext("minecraft:the_nether", 6000L, false, false, false, false));
		assertEquals("genre:rock", nether.station());

		var end = com.neonmusic.audio.WorldVibeDetector.resolveVibe(
			new com.neonmusic.audio.WorldVibeDetector.WorldContext("minecraft:the_end", 6000L, false, false, false, false));
		assertEquals("genre:electronics", end.station());

		var flight = com.neonmusic.audio.WorldVibeDetector.resolveVibe(
			new com.neonmusic.audio.WorldVibeDetector.WorldContext("minecraft:overworld", 6000L, false, false, true, false));
		assertEquals("activity:driving", flight.station());

		var rain = com.neonmusic.audio.WorldVibeDetector.resolveVibe(
			new com.neonmusic.audio.WorldVibeDetector.WorldContext("minecraft:overworld", 6000L, true, false, false, false));
		assertEquals("mood:calm", rain.station());

		var night = com.neonmusic.audio.WorldVibeDetector.resolveVibe(
			new com.neonmusic.audio.WorldVibeDetector.WorldContext("minecraft:overworld", 18_000L, false, false, false, false));
		assertEquals("mood:calm", night.station());

		var day = com.neonmusic.audio.WorldVibeDetector.resolveVibe(
			new com.neonmusic.audio.WorldVibeDetector.WorldContext("minecraft:overworld", 6000L, false, false, false, false));
		assertEquals("mood:energetic", day.station());
	}

	@Test
	void formatsLyricQuotesCleanlyWithFallback() {
		TrackInfo t = new TrackInfo("115640238", "1", "Клановая жизнь", List.of("forestdump"), "", 168000L, "", true, true, true);
		assertEquals("«Я таскаю с рейдов» — forestdump — Клановая жизнь",
			com.neonmusic.audio.WorldVibeDetector.formatLyricQuote("  Я таскаю с рейдов  ", t));
		assertEquals("♪ Клановая жизнь — forestdump",
			com.neonmusic.audio.WorldVibeDetector.formatLyricQuote("   ", t));
	}

	@Test
	void tracksLiveBpmAccuratelyAcrossTemposAndResets() {
		var tracker = new Mp3AudioEngine.BpmTracker();
		assertEquals(0, tracker.getBpm());

		// Feed a clean 120 BPM kick train (500ms intervals)
		for (int i = 0; i < 8; i++) {
			tracker.recordOnset(1000L + i * 500L);
		}
		int bpm120 = tracker.getBpm();
		assertTrue(bpm120 >= 118 && bpm120 <= 122, "Expected ~120 BPM, got " + bpm120);

		// Reset and feed a 140 BPM kick train (~428.5ms intervals)
		tracker.reset();
		assertEquals(0, tracker.getBpm());
		for (int i = 0; i < 8; i++) {
			tracker.recordOnset(Math.round(500L + i * (60_000.0 / 140.0)));
		}
		int bpm140 = tracker.getBpm();
		assertTrue(bpm140 >= 138 && bpm140 <= 142, "Expected ~140 BPM, got " + bpm140);
	}

	@Test
	void validatesWorldSpectrumStylesAndScaleClamping() {
		assertEquals(3, NeonMusicConfig.WorldSpectrumStyle.values().length);
		assertEquals(NeonMusicConfig.WorldSpectrumStyle.HALO, NeonMusicConfig.WorldSpectrumStyle.byKey("halo"));
		assertEquals(NeonMusicConfig.WorldSpectrumStyle.AURORA, NeonMusicConfig.WorldSpectrumStyle.byKey("aurora"));

		NeonMusicConfig cfg = new NeonMusicConfig();
		cfg.world3dSpectrumScale = 9.9f;
		cfg.clampAll();
		assertEquals(1.80f, cfg.world3dSpectrumScale, 0.001f);
		cfg.world3dSpectrumScale = 0.05f;
		cfg.clampAll();
		assertEquals(0.60f, cfg.world3dSpectrumScale, 0.001f);
	}

	@Test
	void generatesUniqueIdentifierSafeWorldCoverKeys() {
		String url = "https://avatars.yandex.net/get-music-content/12345/abc/200x200";
		String k1 = com.neonmusic.mc.CoverTextureManager.buildUniqueTextureKey(1L, url);
		String k2 = com.neonmusic.mc.CoverTextureManager.buildUniqueTextureKey(2L, url);
		assertNotEquals(k1, k2, "Repeated uploads of the same URL must NEVER collide in TextureManager!");
		assertTrue(k1.matches("[a-z0-9_]+"), "Key must be strictly valid Minecraft Identifier path: " + k1);
		assertTrue(k2.matches("[a-z0-9_]+"), "Key must be strictly valid Minecraft Identifier path: " + k2);
	}

	@Test
	void defaultsPauseOnDisconnectToTrueForExistingConfigs(@TempDir Path tempDir) throws Exception {
		String existingV7Json = """
			{
			  "configVersion": 7,
			  "volume": 0.55
			}
			""";
		Files.writeString(tempDir.resolve("neonmusic.json"), existingV7Json, StandardCharsets.UTF_8);

		NeonMusicConfig loaded = NeonMusicConfig.load(tempDir);
		assertTrue(loaded.pauseOnDisconnect, "pauseOnDisconnect must default to true even for existing v7 configs");
		loaded.pauseOnDisconnect = false;
		loaded.save();

		NeonMusicConfig reloaded = NeonMusicConfig.load(tempDir);
		assertFalse(reloaded.pauseOnDisconnect, "User override pauseOnDisconnect=false must persist cleanly");
	}
}
