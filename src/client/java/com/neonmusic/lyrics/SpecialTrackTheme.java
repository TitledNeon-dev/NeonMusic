package com.neonmusic.lyrics;

import com.neonmusic.api.model.TrackInfo;
import com.neonmusic.config.NeonMusicConfig;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/**
 * Curated bespoke 3D lyric choreography, 9 custom physics engines, 20 true 3D floating props,
 * 3D stage lighting effects, and client-only world atmosphere for 23 signature tracks:
 * - 3 Original favorites: forestdump (Клановая жизнь), Let It Snow!, Nirvana (Smells Like Teen Spirit)
 * - 20 Latest Liked tracks carefully studied line-by-line from lyrics!
 */
public enum SpecialTrackTheme {
	NONE("none", "", List.of()),

	// === Original 3 Signature Tracks ===
	RUST_CLAN("rust", "3D-тема: Rust", List.of("КЛАНОВАЯ ЖИЗНЬ", "ТАСКАЮ С РЕЙДОВ", "РУДУ ФАРМИТЬ")),
	LET_IT_SNOW("snow", "3D-тема: Снегопад", List.of("Let it snow", "Let it snow", "The fire is delightful")),
	NIRVANA_GRUNGE("nirvana", "3D-тема: Гранж", List.of("WITH THE LIGHTS OUT", "HERE WE ARE NOW", "ENTERTAIN US!")),

	// === User's 20 Latest Liked Tracks ===
	DONT_TOUCH("donttouch", "3D-тема: Валюта", List.of("DON'T TOUCH ВАЛЮТУ", "СУМКА КАК КОБАЛЬТ", "ЭТИ БАБКИ МОИ")),
	DYRKI_V_SHTANAH("dyrki", "3D-тема: Ночной глитч", List.of("ЗОМБИ НЕ ВЫКЛЮЧАЕТ СВЕТ", "ДЫРКИ В ШТАНАХ", "МЕЖДУ НАМИ")),
	INMYDREAMS_2("dreams", "3D-тема: В мечтах 993", List.of("ЭТО ВСЁ В МОИХ МЕЧТАХ", "9-9-3", "МЫ ВЗЛЕТАЕМ ВЫСОКО")),
	WHITEK3D_BOOM("boom", "3D-тема: BOOM!", List.of("BOOM! ДАВАЙ ДАВАЙ", "ВРУМ-ВРУМ", "ЛЕЧУ ЩА В РАЙ")),
	WANNASLEEP("wannasleep", "3D-тема: Бессонница", List.of("ПО ЖИЗНИ WANNASLEEP", "ЗВОНИТ ТЕЛЕФОН", "МОЙ ТРЕК GOLD")),
	TUPAYA_SUKA_RETRO("retro", "3D-тема: Ночное ретро", List.of("НОЧНЫМ СМОГОМ", "СТАВЛЮ СВЕЧКУ", "ТИПА РЕТРО")),
	SPB_RAIN_812("spb812", "3D-тема: Питер 812", List.of("САНКТ-ПЕТЕРБУРГ 8-1-2", "ДОЖДЁМ ПО КОЖЕ", "ТВЕРДЫЙ КЕРОСИН")),
	SONIC_JEANS("sonic", "3D-тема: Соник & Кольца", List.of("СВИСАЮТ ДЖИНСЫ", "СОБИРАЮ ВСЕ МОНЕТЫ", "НАЗЫВАЙТЕ МЕНЯ СОНИК")),
	ARMORCLUB_2("armorclub", "3D-тема: Armor Club", List.of("МЫ PROJECT X", "НАША БРОНЯ ARMOR CLUB", "8-1-2")),
	STALO_POHUI_2("coldchrome", "3D-тема: Холодный хром", List.of("СТАЛО ПОХУЙ 2", "ХОЛОДНЫЙ ХРОМ", "KUROKOV")),
	CHAD_VLONE("vlone", "3D-тема: Vlone Phonk", List.of("CHAD VLONE", "OVERDRIVE BASS", "STREETWAVE")),
	FRUKTOVY("fruit", "3D-тема: Фруктовый", List.of("СЛАЩЕ СОКА ФРУКТОВЫЙ", "ЛАЗЕРНЫЙ ПРИЦЕЛ", "ЕСТЬ СВЭГ")),
	CHTO_TEBYA_GLOZHE("void", "3D-тема: Тихая бездна", List.of("ЧТО ТЕБЯ ГЛОЖЕТ", "НОЧНОЙ ТУМАН", "ТИШИНА")),
	REZINKA("rezinka", "3D-тема: Резинка", List.of("ТВОЯ РЕЗИНКА НА ЗАПЯСТЬЕ", "МЫ В ВАННЕ", "КАК СИМВОЛ СЧАСТЬЯ")),
	SNOVA_PYU("sunset", "3D-тема: Закат и тень", List.of("СНОВА ВИЖУ ЗАКАТ", "СНОВА ПЬЮ ОДИН", "БЛЕКЛАЯ ТЕНЬ")),
	SLEEP_MODE("sleepmode", "3D-тема: Source 6:00", List.of("ВРЕМЯ ШЕСТЬ УТРА", "МОДЕЛЬКА НА SOURCE", "РИСУЮ МАЯК")),
	PRIZNATSYA("heartrain", "3D-тема: Признаться", List.of("ПРИЗНАТЬСЯ", "НОЧНОЙ ДОЖДЬ", "4EVRCRY")),
	ODINOCHESTVO("spring", "3D-тема: Вечная весна", List.of("ЗАБЕРИ МЕНЯ С СОБОЙ", "БЕСКОНЕЧНАЯ ВЕСНА", "ПАХНЕШЬ ТЕПЛОМ")),
	POHOZHI_BLIZZARD("vyuga", "3D-тема: Мистер Вьюга", List.of("МИСТЕР ВЬЮГА НА СВЯЗИ", "СНЕГ ОБЖИГАЕТ КОЖУ", "ПОХОЖИ НА ЛЮДЕЙ")),
	LOREAL_PARIS("paris", "3D-тема: White Star", List.of("L'ORÉAL PARIS", "МОЛОДЫЕ ЗВЁЗДЫ", "WHITE STAR CLASSIC"));

	public enum AnimStyle {
		STANDARD,
		RUST_SLAM,
		SNOW_WALTZ,
		GRUNGE_DISTORT,
		BOOM_EXPLODE,
		DREAM_ASCEND,
		SPEED_DASH,
		JUICY_BOUNCE,
		GLITCH_PULSE
	}

	public enum PropKind {
		NONE,
		RUST_C4,
		RUST_GEAR,
		RUST_SULFUR,
		RUST_CODELOCK,
		SNOW_CRYSTAL,
		SNOW_STAR,
		NIRVANA_SMILEY,
		NIRVANA_BOLT,
		CASH_STACK,
		DIAMOND_GEM,
		SONIC_RING,
		HAIR_TIE_RING,
		ICE_SHARD,
		BOOM_STAR,
		CHROME_SHIELD,
		NEON_MOON,
		CITRUS_SLICE,
		SUNSET_DISC,
		CHERRY_BLOSSOM,
		NEON_SKULL,
		WHITE_STAR,
		CASSETTE_TAPE,
		WINE_EMBLEM
	}

	public enum StageEffect {
		NONE,
		RAID_BEAM,
		CLUB_LASERS,
		LIGHTHOUSE_BEAM,
		SPECTRUM_PILLARS,
		TRIPLE_RING
	}

	public record WordStyling(
		int primaryColor,
		int secondaryColor,
		int faceColor,
		float extraScale,
		AnimStyle animStyle,
		NeonMusicConfig.LyricFontStyle fontOverride,
		PropKind propKind,
		StageEffect stageEffect,
		boolean shockwaveRing,
		int ringColor,
		boolean chromaticGlitch,
		boolean bigExplosion,
		boolean sonicRing
	) {}

	private final String previewKey;
	private final String displayBadge;
	private final List<String> previewLines;

	SpecialTrackTheme(String previewKey, String displayBadge, List<String> previewLines) {
		this.previewKey = previewKey;
		this.displayBadge = displayBadge;
		this.previewLines = previewLines;
	}

	public String previewKey() { return previewKey; }
	public String displayBadge() { return displayBadge; }
	public List<String> previewLines() { return previewLines; }

	public boolean hasFrostVignette() {
		return this == LET_IT_SNOW || this == POHOZHI_BLIZZARD;
	}

	public static SpecialTrackTheme byPreviewKey(String key) {
		if (key == null || key.isBlank()) return NONE;
		String k = key.trim().toLowerCase(Locale.ROOT);
		for (SpecialTrackTheme t : values()) {
			if (t != NONE && t.previewKey.equals(k)) return t;
		}
		return NONE;
	}

	public static List<SpecialTrackTheme> allSpecial() {
		return java.util.Arrays.stream(values()).filter(t -> t != NONE).toList();
	}

	public static SpecialTrackTheme detect(TrackInfo track) {
		if (track == null) return NONE;
		String title = safeLower(track.title());
		String artists = safeLower(track.artistsDisplay());
		String id = track.id() == null ? "" : com.neonmusic.api.YandexMusicApi.stripAlbumId(track.id());

		// Direct Yandex Track ID exact matches (fastest & 100% immune to remaster title tweaks!)
		SpecialTrackTheme byId = switch (id) {
			case "115640238" -> RUST_CLAN;
			case "53404" -> NIRVANA_GRUNGE;
			case "157480645" -> DONT_TOUCH;
			case "142763202" -> DYRKI_V_SHTANAH;
			case "134190918" -> INMYDREAMS_2;
			case "136904436" -> WHITEK3D_BOOM;
			case "153155648" -> WANNASLEEP;
			case "151173649" -> TUPAYA_SUKA_RETRO;
			case "152140598" -> SPB_RAIN_812;
			case "147644849" -> SONIC_JEANS;
			case "131079213" -> ARMORCLUB_2;
			case "145315459" -> STALO_POHUI_2;
			case "154866906" -> CHAD_VLONE;
			case "153345658" -> FRUKTOVY;
			case "148955465" -> CHTO_TEBYA_GLOZHE;
			case "105211674" -> REZINKA;
			case "105956042" -> SNOVA_PYU;
			case "148082061" -> SLEEP_MODE;
			case "139060760" -> PRIZNATSYA;
			case "127466730" -> ODINOCHESTVO;
			case "146343472" -> POHOZHI_BLIZZARD;
			case "145120986" -> LOREAL_PARIS;
			default -> NONE;
		};
		if (byId != NONE) return byId;

		// Fuzzy title/artist fallbacks (handles alternate editions, remasters, singles)
		if (title.contains("клановая жизнь") || (artists.contains("forestdump") && title.contains("клан"))) return RUST_CLAN;
		if (title.contains("let it snow")) return LET_IT_SNOW;
		if (title.contains("smells like teen spirit") || (artists.contains("nirvana") && title.contains("teen spirit"))) return NIRVANA_GRUNGE;
		if (title.contains("dont touch") && artists.contains("whitek3d")) return DONT_TOUCH;
		if (title.contains("дырки в штанах") && artists.contains("madk1d")) return DYRKI_V_SHTANAH;
		if (title.contains("inmydreams")) return INMYDREAMS_2;
		if (title.equals("boom!") && artists.contains("whitek3d")) return WHITEK3D_BOOM;
		if (title.contains("wannasleep") && artists.contains("shadex")) return WANNASLEEP;
		if (title.contains("тупая сука") && artists.contains("hikar1se")) return TUPAYA_SUKA_RETRO;
		if (title.contains("порезы на руках") && artists.contains("fortuna")) return SPB_RAIN_812;
		if (title.contains("свисают джинсы") && artists.contains("dofin")) return SONIC_JEANS;
		if (title.contains("armorclub")) return ARMORCLUB_2;
		if (title.contains("стало похуй 2") && artists.contains("kurokov")) return STALO_POHUI_2;
		if (title.contains("chad vlone")) return CHAD_VLONE;
		if (title.contains("фруктовый") && artists.contains("элевен")) return FRUKTOVY;
		if (title.contains("что тебя гложет")) return CHTO_TEBYA_GLOZHE;
		if (title.contains("резинка") && artists.contains("курящих нет")) return REZINKA;
		if (title.contains("снова пью") && artists.contains("ink street")) return SNOVA_PYU;
		if (title.contains("sleep mode") && artists.contains("onda andar")) return SLEEP_MODE;
		if (title.contains("признаться") && artists.contains("4evrcry")) return PRIZNATSYA;
		if (title.contains("одиночество") && artists.contains("owar1")) return ODINOCHESTVO;
		if (title.contains("похожи") && artists.contains("whylovly")) return POHOZHI_BLIZZARD;
		if ((title.contains("l'oreal paris") || title.contains("l’oréal paris")) && artists.contains("dexey")) return LOREAL_PARIS;

		return NONE;
	}

	public WordStyling styleForWord(String text, String fullLine, int seq, float beatEnergy, boolean isAccent) {
		String w = safeLower(text);
		String ln = safeLower(fullLine);

		return switch (this) {
			case RUST_CLAN -> styleRust(w, ln, seq, beatEnergy, isAccent);
			case LET_IT_SNOW -> styleSnow(w, ln, seq, isAccent);
			case NIRVANA_GRUNGE -> styleNirvana(w, ln, seq, beatEnergy, isAccent);
			case DONT_TOUCH -> styleDontTouch(w, ln, seq, beatEnergy, isAccent);
			case DYRKI_V_SHTANAH -> styleDyrki(w, ln, seq, beatEnergy, isAccent);
			case INMYDREAMS_2 -> styleInMyDreams(w, ln, seq, isAccent);
			case WHITEK3D_BOOM -> styleBoom(w, ln, seq, beatEnergy, isAccent);
			case WANNASLEEP -> styleWannaSleep(w, ln, seq, beatEnergy, isAccent);
			case TUPAYA_SUKA_RETRO -> styleRetroHaze(w, ln, seq, beatEnergy, isAccent);
			case SPB_RAIN_812 -> styleSpbRain812(w, ln, seq, beatEnergy, isAccent);
			case SONIC_JEANS -> styleSonicJeans(w, ln, seq, beatEnergy, isAccent);
			case ARMORCLUB_2 -> styleArmorClub(w, ln, seq, beatEnergy, isAccent);
			case STALO_POHUI_2 -> new WordStyling(0xFFB8C7D9, 0xFF3E4A5C, 0xFFF2F6FA, 1.08f, AnimStyle.STANDARD,
				NeonMusicConfig.LyricFontStyle.UNBOUNDED, PropKind.NONE, StageEffect.NONE, beatEnergy > 0.55f, 0xFF9CB4CC, false, false, false);
			case CHAD_VLONE -> new WordStyling(0xFFFF4020, 0xFF1A1014, 0xFFFFF0E0, 1.18f, AnimStyle.RUST_SLAM,
				NeonMusicConfig.LyricFontStyle.POSTER, PropKind.BOOM_STAR, StageEffect.SPECTRUM_PILLARS, beatEnergy > 0.45f, 0xFFFF4020, true, false, false);
			case FRUKTOVY -> styleFruktovy(w, ln, seq, beatEnergy, isAccent);
			case CHTO_TEBYA_GLOZHE -> new WordStyling(0xFF9D7BFF, 0xFF28204A, 0xFFEDE8FF, 1.05f, AnimStyle.DREAM_ASCEND,
				NeonMusicConfig.LyricFontStyle.HANDWRITTEN, PropKind.NEON_MOON, StageEffect.NONE, false, 0xFF9D7BFF, false, false, false);
			case REZINKA -> styleRezinka(w, ln, seq, beatEnergy, isAccent);
			case SNOVA_PYU -> styleSnovaPyu(w, ln, seq, isAccent);
			case SLEEP_MODE -> styleSleepMode(w, ln, seq, beatEnergy, isAccent);
			case PRIZNATSYA -> new WordStyling(0xFFFF82B8, 0xFF3A245C, 0xFFFFF2F8, 1.08f, AnimStyle.SNOW_WALTZ,
				NeonMusicConfig.LyricFontStyle.NEON_SCRIPT, PropKind.WHITE_STAR, StageEffect.NONE, false, 0xFFFF82B8, false, false, false);
			case ODINOCHESTVO -> styleOdinoch(w, ln, seq, beatEnergy, isAccent);
			case POHOZHI_BLIZZARD -> stylePohozhi(w, ln, seq, beatEnergy, isAccent);
			case LOREAL_PARIS -> styleLoreal(w, ln, seq, isAccent);
			case NONE -> new WordStyling(0, 0, 0, 1.0f, AnimStyle.STANDARD, null,
				PropKind.NONE, StageEffect.NONE, false, 0, false, false, false);
		};
	}

	// ==================== Original 3 Themes ====================

	private WordStyling styleRust(String w, String ln, int seq, float beat, boolean isAccent) {
		int rustRed = 0xFFCE422B, moltenOrange = 0xFFF27430, scrapSteel = 0xFFEDE4DA, furnaceGold = 0xFFFFB838;
		boolean isChorus = ln.contains("клановая жизнь") || w.contains("вайп");
		boolean isRaidBoom = w.contains("рейд") || w.contains("разъёб") || w.contains("разьеб") || w.contains("пиздан") || w.contains("ракет") || w.contains("взрыв");
		boolean isFarm = w.contains("фарм") || w.contains("руд") || w.contains("ресурс") || w.contains("металл") || w.contains("бочк") || w.contains("скрап");
		boolean isCodeBase = w.contains("парол") || w.contains("двер") || w.contains("хат") || w.contains("шкаф") || w.contains("дом") || w.contains("баз");
		boolean isLootGear = w.contains("лут") || w.contains("loot") || w.contains("калаш") || w.contains("брон") || w.contains("топор") || w.contains("кирк") || w.contains("клан") || w.contains("нурзул") || w.contains("схем");

		PropKind prop = PropKind.NONE;
		StageEffect stage = StageEffect.NONE;
		boolean ring = false;
		int ringCol = moltenOrange, p = rustRed, s = 0xFF4A1811, face = scrapSteel;
		float scale = 1.04f;

		if (isRaidBoom) {
			prop = PropKind.RUST_C4; stage = StageEffect.RAID_BEAM; ring = true; ringCol = 0xFFFF4D26;
			scale = 1.32f; p = 0xFFFF3B1F; s = 0xFF5C1108; face = 0xFFFFECD0;
		} else if (isFarm) {
			prop = PropKind.RUST_SULFUR; ring = (seq % 2 == 0); ringCol = furnaceGold;
			scale = 1.15f; p = furnaceGold; s = rustRed; face = 0xFFFFF8DC;
		} else if (isCodeBase) {
			prop = PropKind.RUST_CODELOCK; scale = 1.16f; p = rustRed; s = 0xFF2D2522; face = 0xFFF5EFE9;
		} else if (isChorus) {
			prop = (seq % 2 == 0) ? PropKind.RUST_GEAR : PropKind.RUST_C4;
			stage = (prop == PropKind.RUST_C4) ? StageEffect.RAID_BEAM : StageEffect.NONE;
			ring = true; ringCol = rustRed; scale = 1.22f; p = rustRed; s = moltenOrange; face = 0xFFFFF2DF;
		} else if (isLootGear) {
			prop = PropKind.RUST_GEAR; scale = 1.16f; p = moltenOrange; s = 0xFF3A241A; face = 0xFFF5EFEA;
		} else if (isAccent || beat > 0.48f) {
			p = moltenOrange; s = rustRed; scale = 1.10f; ring = beat > 0.62f;
		}
		var font = (isChorus || isRaidBoom) ? NeonMusicConfig.LyricFontStyle.POSTER : NeonMusicConfig.LyricFontStyle.UNBOUNDED;
		return new WordStyling(p, s, face, scale, AnimStyle.RUST_SLAM, font, prop, stage, ring, ringCol, false, isRaidBoom, false);
	}

	private WordStyling styleSnow(String w, String ln, int seq, boolean isAccent) {
		boolean isSnowChorus = ln.contains("let it snow") || w.contains("snow");
		boolean isWarm = ln.contains("fire") || ln.contains("delightful") || ln.contains("popping")
			|| ln.contains("warm") || ln.contains("love") || ln.contains("kiss") || ln.contains("glow")
			|| w.contains("fire") || w.contains("lights") || w.contains("warm");
		int iceCyan = 0xFF9BE8FF, frostBlue = 0xFF3E8EE0, hearthGold = 0xFFFFD466, berryRed = 0xFFFF4D6A;
		if (isSnowChorus) {
			return new WordStyling(iceCyan, frostBlue, 0xFFFFFFFF, 1.22f, AnimStyle.SNOW_WALTZ,
				NeonMusicConfig.LyricFontStyle.NEON_SCRIPT, PropKind.SNOW_CRYSTAL, StageEffect.NONE, true, iceCyan, false, false, false);
		}
		if (isWarm) {
			return new WordStyling(hearthGold, berryRed, 0xFFFFF6DC, 1.12f, AnimStyle.SNOW_WALTZ,
				NeonMusicConfig.LyricFontStyle.NEON_SCRIPT, PropKind.SNOW_STAR, StageEffect.NONE, w.contains("fire") || w.contains("delightful"), hearthGold, false, false, false);
		}
		return new WordStyling((seq % 2 == 0) ? iceCyan : 0xFFC7EEFF, frostBlue, 0xFFFFFFFF, isAccent ? 1.12f : 1.02f,
			AnimStyle.SNOW_WALTZ, NeonMusicConfig.LyricFontStyle.NEON_SCRIPT, (seq % 3 == 0) ? PropKind.SNOW_CRYSTAL : PropKind.NONE,
			StageEffect.NONE, false, iceCyan, false, false, false);
	}

	private WordStyling styleNirvana(String w, String ln, int seq, float beat, boolean isAccent) {
		int acidYellow = 0xFFFFE81F, poolCyan = 0xFF2EE8FF, overdriveRed = 0xFFFF2B56, grungeDark = 0xFF1D1D24;
		boolean isHelloBuild = ln.contains("hello") || w.contains("hello") || w.contains("how low");
		boolean isChorusDrop = ln.contains("lights out") || ln.contains("dangerous") || ln.contains("here we are")
			|| ln.contains("entertain") || ln.contains("stupid") || ln.contains("contagious")
			|| ln.contains("mulatto") || ln.contains("albino") || ln.contains("mosquito")
			|| ln.contains("libido") || ln.contains("denial") || w.contains("yeah") || w.contains("hey");
		if (isChorusDrop) {
			boolean boom = w.contains("lights") || w.contains("entertain") || w.contains("yeah") || w.contains("denial") || w.contains("dangerous");
			PropKind prop = (w.contains("entertain") || w.contains("yeah") || w.contains("hey") || w.contains("lights") || seq % 3 == 0)
				? PropKind.NIRVANA_SMILEY : PropKind.NIRVANA_BOLT;
			return new WordStyling((seq % 2 == 0) ? acidYellow : overdriveRed, (seq % 2 == 0) ? overdriveRed : poolCyan, 0xFFFFFBE0,
				boom ? 1.34f : 1.24f, AnimStyle.GRUNGE_DISTORT, NeonMusicConfig.LyricFontStyle.POSTER, prop, StageEffect.SPECTRUM_PILLARS,
				true, (seq % 2 == 0) ? acidYellow : poolCyan, true, false, boom);
		}
		if (isHelloBuild) {
			return new WordStyling(acidYellow, poolCyan, 0xFFFFFFFF, 1.02f + (seq % 4) * 0.10f, AnimStyle.GRUNGE_DISTORT,
				NeonMusicConfig.LyricFontStyle.UNBOUNDED, w.contains("low") ? PropKind.NIRVANA_BOLT : PropKind.NONE, StageEffect.NONE,
				w.contains("low"), poolCyan, (seq % 4) >= 2, false, false);
		}
		return new WordStyling((seq % 2 == 0) ? poolCyan : acidYellow, grungeDark, 0xFFF0F4F8, isAccent ? 1.12f : 1.0f,
			AnimStyle.STANDARD, NeonMusicConfig.LyricFontStyle.UNBOUNDED, (seq % 5 == 0) ? PropKind.NIRVANA_SMILEY : PropKind.NONE,
			StageEffect.NONE, false, acidYellow, beat > 0.58f, false, false);
	}

	// ==================== 20 Liked Track Bespoke Choreographies ====================

	private WordStyling styleDontTouch(String w, String ln, int seq, float beat, boolean isAccent) {
		int emerald = 0xFF1EE87A, gold = 0xFFFFD84D, cobalt = 0xFF3378FF;
		boolean isHook = ln.contains("don't touch") || w.contains("touch") || w.contains("валют") || w.contains("бабк") || w.contains("деньг");
		boolean isCobalt = w.contains("кобальт") || w.contains("сумк") || w.contains("лужник") || w.contains("концерт");
		if (isCobalt) {
			return new WordStyling(cobalt, emerald, 0xFFEAF6FF, 1.26f, AnimStyle.RUST_SLAM, NeonMusicConfig.LyricFontStyle.POSTER,
				PropKind.DIAMOND_GEM, StageEffect.NONE, true, cobalt, false, false, false);
		}
		if (isHook) {
			return new WordStyling(emerald, gold, 0xFFF2FFF7, 1.24f, AnimStyle.RUST_SLAM, NeonMusicConfig.LyricFontStyle.POSTER,
				(seq % 2 == 0) ? PropKind.CASH_STACK : PropKind.DIAMOND_GEM, StageEffect.NONE, true, gold, false, false, false);
		}
		return new WordStyling((seq % 2 == 0) ? emerald : cobalt, 0xFF103824, 0xFFF2FFF8, isAccent || beat > 0.5f ? 1.12f : 1.02f,
			AnimStyle.SPEED_DASH, NeonMusicConfig.LyricFontStyle.UNBOUNDED, (seq % 4 == 0) ? PropKind.CASH_STACK : PropKind.NONE,
			StageEffect.NONE, false, emerald, false, false, false);
	}

	private WordStyling styleDyrki(String w, String ln, int seq, float beat, boolean isAccent) {
		int acidGreen = 0xFF7BFF52, lampYellow = 0xFFFFEE88, violet = 0xFF6B2FFF;
		boolean isHook = ln.contains("дырки в штанах") || w.contains("зомби") || w.contains("свет");
		boolean isLove = ln.contains("люблю") || ln.contains("боюсь") || w.contains("роман");
		if (isHook) {
			return new WordStyling(acidGreen, violet, 0xFFF2FFE8, 1.24f, AnimStyle.GLITCH_PULSE, NeonMusicConfig.LyricFontStyle.POSTER,
				PropKind.NEON_SKULL, StageEffect.NONE, true, acidGreen, true, false, false);
		}
		if (isLove) {
			return new WordStyling(lampYellow, violet, 0xFFFFFBE6, 1.12f, AnimStyle.SNOW_WALTZ, NeonMusicConfig.LyricFontStyle.HANDWRITTEN,
				PropKind.NONE, StageEffect.NONE, false, lampYellow, false, false, false);
		}
		return new WordStyling((seq % 2 == 0) ? acidGreen : violet, 0xFF1A102B, 0xFFECFFE6, isAccent ? 1.14f : 1.02f,
			AnimStyle.GLITCH_PULSE, NeonMusicConfig.LyricFontStyle.UNBOUNDED, (seq % 4 == 0) ? PropKind.NEON_SKULL : PropKind.NONE,
			StageEffect.NONE, beat > 0.6f, violet, beat > 0.55f, false, false);
	}

	private WordStyling styleInMyDreams(String w, String ln, int seq, boolean isAccent) {
		int lilac = 0xFFC58CFF, magenta = 0xFFFF5EC4, deepIndigo = 0xFF3E228A;
		boolean is993 = ln.contains("9-9-3") || w.contains("9-9-3") || w.contains("зал") || w.contains("мечт");
		return new WordStyling(is993 ? magenta : lilac, deepIndigo, 0xFFFBF2FF, is993 ? 1.24f : (isAccent ? 1.12f : 1.04f),
			AnimStyle.DREAM_ASCEND, is993 ? NeonMusicConfig.LyricFontStyle.POSTER : NeonMusicConfig.LyricFontStyle.NEON_SCRIPT,
			(is993 || seq % 3 == 0) ? PropKind.NEON_MOON : PropKind.NONE, StageEffect.NONE, is993, lilac, false, false, false);
	}

	private WordStyling styleBoom(String w, String ln, int seq, float beat, boolean isAccent) {
		int nitroOrange = 0xFFFF5E1A, electricCyan = 0xFF19F0FF, hotYellow = 0xFFFFE53B;
		boolean isBoom = w.contains("boom") || ln.contains("boom") || w.contains("врум") || w.contains("рай") || w.contains("рубл");
		if (isBoom) {
			return new WordStyling(nitroOrange, hotYellow, 0xFFFFF7E0, 1.38f, AnimStyle.BOOM_EXPLODE, NeonMusicConfig.LyricFontStyle.POSTER,
				w.contains("рубл") ? PropKind.CASH_STACK : PropKind.BOOM_STAR, StageEffect.TRIPLE_RING, true, nitroOrange, false, true, true);
		}
		return new WordStyling((seq % 2 == 0) ? electricCyan : nitroOrange, 0xFF281838, 0xFFFFFFFF, isAccent || beat > 0.5f ? 1.16f : 1.04f,
			AnimStyle.SPEED_DASH, NeonMusicConfig.LyricFontStyle.UNBOUNDED, (seq % 4 == 0) ? PropKind.BOOM_STAR : PropKind.NONE,
			StageEffect.NONE, beat > 0.6f, electricCyan, false, false, false);
	}

	private WordStyling styleWannaSleep(String w, String ln, int seq, float beat, boolean isAccent) {
		int nightIndigo = 0xFF6B7CFF, dreamGold = 0xFFFFD166, voidPurple = 0xFF201C3A;
		boolean isSleep = ln.contains("wannasleep") || w.contains("wannasleep");
		boolean isGold = w.contains("gold") || w.contains("бабл") || w.contains("style") || w.contains("телефон");
		if (isGold) {
			return new WordStyling(dreamGold, nightIndigo, 0xFFFFF8DE, 1.22f, AnimStyle.DREAM_ASCEND, NeonMusicConfig.LyricFontStyle.UNBOUNDED,
				w.contains("телефон") ? PropKind.NIRVANA_BOLT : PropKind.DIAMOND_GEM, StageEffect.NONE, true, dreamGold, false, false, false);
		}
		return new WordStyling(nightIndigo, voidPurple, 0xFFECEFFF, isSleep ? 1.22f : (isAccent ? 1.10f : 1.02f),
			AnimStyle.DREAM_ASCEND, NeonMusicConfig.LyricFontStyle.UNBOUNDED, (isSleep || seq % 4 == 0) ? PropKind.NEON_MOON : PropKind.NONE,
			StageEffect.NONE, isSleep || beat > 0.62f, nightIndigo, false, false, false);
	}

	private WordStyling styleRetroHaze(String w, String ln, int seq, float beat, boolean isAccent) {
		int hotPink = 0xFFFF4D9E, retroAmber = 0xFFFFAA44, nightPlum = 0xFF3A1636;
		boolean isRetro = w.contains("ретро") || w.contains("свечк") || w.contains("слёз") || w.contains("слез") || w.contains("смог") || w.contains("краснодар");
		return new WordStyling(isRetro ? retroAmber : hotPink, nightPlum, 0xFFFFF2F8, isRetro ? 1.22f : (isAccent ? 1.12f : 1.04f),
			AnimStyle.GLITCH_PULSE, isRetro ? NeonMusicConfig.LyricFontStyle.NEON_SCRIPT : NeonMusicConfig.LyricFontStyle.UNBOUNDED,
			(isRetro || seq % 4 == 0) ? PropKind.CASSETTE_TAPE : PropKind.NONE, StageEffect.NONE, isRetro || beat > 0.6f, hotPink,
			w.contains("ретро") || beat > 0.58f, false, false);
	}

	private WordStyling styleSpbRain812(String w, String ln, int seq, float beat, boolean isAccent) {
		int burgundy = 0xFFD91E48, coldRainCyan = 0xFF4AD8FF, darkWine = 0xFF2B0A16;
		boolean is812 = ln.contains("8-1-2") || ln.contains("812") || w.contains("керосин") || w.contains("петербург");
		boolean isRain = w.contains("дожд") || w.contains("вино") || w.contains("бокал");
		if (is812) {
			return new WordStyling(burgundy, coldRainCyan, 0xFFFFEBF0, 1.28f, AnimStyle.RUST_SLAM, NeonMusicConfig.LyricFontStyle.POSTER,
				PropKind.WINE_EMBLEM, w.contains("керосин") ? StageEffect.RAID_BEAM : StageEffect.NONE, true, burgundy, false, false, false);
		}
		return new WordStyling(isRain ? coldRainCyan : burgundy, darkWine, 0xFFF4F8FF, isRain ? 1.16f : (isAccent ? 1.12f : 1.02f),
			AnimStyle.SNOW_WALTZ, NeonMusicConfig.LyricFontStyle.UNBOUNDED, (isRain || seq % 4 == 0) ? PropKind.WINE_EMBLEM : PropKind.NONE,
			StageEffect.NONE, beat > 0.62f, coldRainCyan, false, false, false);
	}

	private WordStyling styleSonicJeans(String w, String ln, int seq, float beat, boolean isAccent) {
		int sonicBlue = 0xFF1F7BFF, ringGold = 0xFFFFD726, deepNavy = 0xFF0E2566;
		boolean isRings = w.contains("монет") || w.contains("соник") || w.contains("миллион") || w.contains("цум") || w.contains("бали") || ln.contains("свисают");
		return new WordStyling(isRings ? ringGold : sonicBlue, isRings ? sonicBlue : deepNavy, 0xFFFFFFFF,
			isRings ? 1.24f : (isAccent ? 1.12f : 1.04f), AnimStyle.SPEED_DASH,
			isRings ? NeonMusicConfig.LyricFontStyle.POSTER : NeonMusicConfig.LyricFontStyle.UNBOUNDED,
			(isRings || seq % 3 == 0) ? PropKind.SONIC_RING : PropKind.NONE, StageEffect.NONE,
			isRings || beat > 0.58f, ringGold, false, false, false);
	}

	private WordStyling styleArmorClub(String w, String ln, int seq, float beat, boolean isAccent) {
		int chrome = 0xFFE2EEFF, laserCyan = 0xFF2EE8FF, clubMagenta = 0xFFFF2EE6;
		boolean isClubDrop = ln.contains("project x") || ln.contains("armor") || ln.contains("брон") || ln.contains("8-1-2") || ln.contains("клуб") || w.contains("порше");
		if (isClubDrop) {
			return new WordStyling((seq % 2 == 0) ? laserCyan : clubMagenta, chrome, 0xFFFFFFFF, 1.28f, AnimStyle.BOOM_EXPLODE,
				NeonMusicConfig.LyricFontStyle.POSTER, PropKind.CHROME_SHIELD, StageEffect.CLUB_LASERS, true, laserCyan, true, false, false);
		}
		return new WordStyling(chrome, 0xFF283448, 0xFFF5FAFF, isAccent || beat > 0.52f ? 1.14f : 1.02f, AnimStyle.SPEED_DASH,
			NeonMusicConfig.LyricFontStyle.UNBOUNDED, (seq % 4 == 0) ? PropKind.CHROME_SHIELD : PropKind.NONE, StageEffect.NONE,
			beat > 0.62f, clubMagenta, false, false, false);
	}

	private WordStyling styleFruktovy(String w, String ln, int seq, float beat, boolean isAccent) {
		int lime = 0xFF8CFF33, mango = 0xFFFF8822, berry = 0xFFFF2E88;
		boolean isFruit = w.contains("фруктов") || w.contains("сок") || w.contains("свэг") || w.contains("класс");
		boolean isLaser = w.contains("лазер") || w.contains("прицел") || w.contains("аршавин");
		if (isLaser) {
			return new WordStyling(0xFFFF2844, lime, 0xFFFFF5F5, 1.26f, AnimStyle.SPEED_DASH, NeonMusicConfig.LyricFontStyle.POSTER,
				PropKind.CITRUS_SLICE, StageEffect.CLUB_LASERS, true, 0xFFFF2844, false, false, false);
		}
		int p = (seq % 3 == 0) ? lime : ((seq % 3 == 1) ? mango : berry);
		int s = (seq % 3 == 0) ? mango : ((seq % 3 == 1) ? berry : lime);
		return new WordStyling(p, s, 0xFFFFFEF0, isFruit ? 1.24f : (isAccent ? 1.12f : 1.04f), AnimStyle.JUICY_BOUNCE,
			isFruit ? NeonMusicConfig.LyricFontStyle.POSTER : NeonMusicConfig.LyricFontStyle.UNBOUNDED,
			(isFruit || seq % 3 == 0) ? PropKind.CITRUS_SLICE : PropKind.NONE, StageEffect.NONE, isFruit || beat > 0.6f, p, false, false, false);
	}

	private WordStyling styleRezinka(String w, String ln, int seq, float beat, boolean isAccent) {
		int coralPink = 0xFFFF6699, indieCyan = 0xFF5CE1FF, cream = 0xFFFFF4EE;
		boolean isRezinka = w.contains("резинк") || w.contains("запяст") || w.contains("счасть") || w.contains("ванн") || w.contains("мыло");
		boolean isPunkChorus = ln.contains("ненавижу") || ln.contains("поебать");
		if (isPunkChorus) {
			return new WordStyling((seq % 2 == 0) ? coralPink : indieCyan, 0xFF24162A, cream, 1.24f, AnimStyle.GRUNGE_DISTORT,
				NeonMusicConfig.LyricFontStyle.POSTER, (seq % 3 == 0) ? PropKind.CASSETTE_TAPE : PropKind.NONE, StageEffect.NONE,
				true, coralPink, true, false, false);
		}
		return new WordStyling(coralPink, indieCyan, cream, isRezinka ? 1.22f : (isAccent ? 1.10f : 1.02f), AnimStyle.SNOW_WALTZ,
			NeonMusicConfig.LyricFontStyle.HANDWRITTEN, isRezinka ? PropKind.HAIR_TIE_RING : PropKind.NONE, StageEffect.NONE,
			isRezinka, coralPink, false, false, false);
	}

	private WordStyling styleSnovaPyu(String w, String ln, int seq, boolean isAccent) {
		int sunsetGold = 0xFFFFA040, duskMagenta = 0xFFE63E7A, shadowBlue = 0xFF28244A;
		boolean isSunset = w.contains("закат") || w.contains("утро") || w.contains("красив") || w.contains("счастлив");
		boolean isChorus = ln.contains("снова пью") || ln.contains("опять один");
		if (isSunset) {
			return new WordStyling(sunsetGold, duskMagenta, 0xFFFFF2DD, 1.22f, AnimStyle.DREAM_ASCEND,
				NeonMusicConfig.LyricFontStyle.NEON_SCRIPT, PropKind.SUNSET_DISC, StageEffect.NONE, true, sunsetGold, false, false, false);
		}
		return new WordStyling(isChorus ? duskMagenta : sunsetGold, shadowBlue, 0xFFF5ECF8, isChorus ? 1.18f : (isAccent ? 1.08f : 1.0f),
			AnimStyle.DREAM_ASCEND, NeonMusicConfig.LyricFontStyle.HANDWRITTEN, (isChorus && seq % 3 == 0) ? PropKind.SUNSET_DISC : PropKind.NONE,
			StageEffect.NONE, false, duskMagenta, false, false, false);
	}

	private WordStyling styleSleepMode(String w, String ln, int seq, float beat, boolean isAccent) {
		int dawnBlue = 0xFF70D8FF, sourcePink = 0xFFFF00DC, warmOrange = 0xFFFF7A33;
		boolean isSource = w.contains("source") || w.contains("размыт") || w.contains("интернет");
		boolean isLighthouse = w.contains("маяк") || w.contains("художник");
		boolean isStar = w.contains("звезд") || ln.contains("шесть утра") || ln.contains("wake up");
		if (isSource) {
			return new WordStyling(sourcePink, 0xFF141418, 0xFFFFE8FC, 1.28f, AnimStyle.GLITCH_PULSE,
				NeonMusicConfig.LyricFontStyle.POSTER, PropKind.NIRVANA_BOLT, StageEffect.NONE, true, sourcePink, true, false, false);
		}
		if (isLighthouse) {
			return new WordStyling(0xFFFFE57A, dawnBlue, 0xFFFFFFFF, 1.26f, AnimStyle.DREAM_ASCEND,
				NeonMusicConfig.LyricFontStyle.UNBOUNDED, PropKind.WHITE_STAR, StageEffect.LIGHTHOUSE_BEAM, true, 0xFFFFE57A, false, false, false);
		}
		if (w.contains("горяч")) {
			return new WordStyling(warmOrange, dawnBlue, 0xFFFFF2E0, 1.18f, AnimStyle.BOOM_EXPLODE,
				NeonMusicConfig.LyricFontStyle.UNBOUNDED, PropKind.NONE, StageEffect.NONE, true, warmOrange, false, false, false);
		}
		return new WordStyling(dawnBlue, 0xFF283A68, 0xFFF0FAFF, isStar ? 1.20f : (isAccent ? 1.10f : 1.02f),
			AnimStyle.DREAM_ASCEND, NeonMusicConfig.LyricFontStyle.UNBOUNDED, isStar ? PropKind.WHITE_STAR : PropKind.NONE,
			StageEffect.NONE, isStar || beat > 0.62f, dawnBlue, false, false, false);
	}

	private WordStyling styleOdinoch(String w, String ln, int seq, float beat, boolean isAccent) {
		int sakuraPink = 0xFFFF8AC4, springGold = 0xFFFFDC66, winterBlue = 0xFF56A8FF, intenseRed = 0xFFFF365E;
		boolean isSpringClimax = ln.contains("забери") || ln.contains("лето") || ln.contains("весна") || w.contains("теплом") || w.contains("улыбаюсь");
		boolean isConflict = ln.contains("ненавидь") || ln.contains("люби меня") || ln.contains("терпи");
		if (isSpringClimax) {
			return new WordStyling(sakuraPink, springGold, 0xFFFFF5FA, 1.26f, AnimStyle.SNOW_WALTZ,
				NeonMusicConfig.LyricFontStyle.NEON_SCRIPT, PropKind.CHERRY_BLOSSOM, StageEffect.NONE, true, sakuraPink, false, false, false);
		}
		if (isConflict) {
			return new WordStyling((seq % 2 == 0) ? intenseRed : sakuraPink, 0xFF261224, 0xFFFFFFFF, 1.22f, AnimStyle.GRUNGE_DISTORT,
				NeonMusicConfig.LyricFontStyle.POSTER, PropKind.NONE, StageEffect.NONE, true, intenseRed, true, false, false);
		}
		return new WordStyling(winterBlue, 0xFF1F2B4D, 0xFFEDF6FF, isAccent || beat > 0.55f ? 1.12f : 1.02f, AnimStyle.DREAM_ASCEND,
			NeonMusicConfig.LyricFontStyle.HANDWRITTEN, PropKind.NONE, StageEffect.NONE, false, winterBlue, false, false, false);
	}

	private WordStyling stylePohozhi(String w, String ln, int seq, float beat, boolean isAccent) {
		int arcticCyan = 0xFF5EEBFF, zeroBlue = 0xFF246CFF, frostWhite = 0xFFEAFBFF;
		boolean isChorus = ln.contains("похожи на людей") || ln.contains("глаза давно") || ln.contains("холод") || w.contains("вьюг") || w.contains("снег") || w.contains("осколк") || w.contains("частот");
		return new WordStyling(isChorus ? arcticCyan : 0xFFA6E8FF, zeroBlue, frostWhite,
			isChorus ? 1.24f : (isAccent ? 1.12f : 1.02f), isChorus ? AnimStyle.GLITCH_PULSE : AnimStyle.SNOW_WALTZ,
			isChorus ? NeonMusicConfig.LyricFontStyle.POSTER : NeonMusicConfig.LyricFontStyle.UNBOUNDED,
			(isChorus || seq % 3 == 0) ? PropKind.ICE_SHARD : PropKind.SNOW_CRYSTAL, StageEffect.NONE,
			isChorus || beat > 0.55f, arcticCyan, ln.contains("частот") || ln.contains("голосам"), false, false);
	}

	private WordStyling styleLoreal(String w, String ln, int seq, boolean isAccent) {
		int champagne = 0xFFFFF4DC, roseGold = 0xFFFF9EC8, coutureMagenta = 0xFFFF4DA6;
		boolean isStar = ln.contains("l'oreal") || ln.contains("l’oréal") || w.contains("звёзд") || w.contains("star") || w.contains("икона") || w.contains("dolce");
		return new WordStyling(isStar ? roseGold : champagne, coutureMagenta, 0xFFFFFFFF, isStar ? 1.24f : (isAccent ? 1.12f : 1.04f),
			AnimStyle.SNOW_WALTZ, NeonMusicConfig.LyricFontStyle.NEON_SCRIPT,
			isStar ? ((seq % 2 == 0) ? PropKind.WHITE_STAR : PropKind.DIAMOND_GEM) : PropKind.NONE, StageEffect.NONE,
			isStar, roseGold, false, false, false);
	}

	// ==================== Client-Only Personal World Atmosphere (20Hz) ====================

	public void tickWorldAtmosphere(ClientLevel level, Vec3 playerPos, float beatEnergy, boolean chorusIntense) {
		if (level == null || playerPos == null || this == NONE) return;

		switch (this) {
			case LET_IT_SNOW -> {
				int flakes = chorusIntense ? 28 : 16;
				for (int i = 0; i < flakes; i++) {
					boolean near = (i % 2 == 0);
					double a = Math.random() * Math.PI * 2.0;
					double r = near ? (1.4 + Math.random() * 7.5) : (4.5 + Math.random() * 12.5);
					double py = near ? (playerPos.y + 0.5 + Math.random() * 5.2) : (playerPos.y + 3.0 + Math.random() * 7.5);
					level.addParticle(i % 4 == 0 ? ParticleTypes.WHITE_ASH : ParticleTypes.SNOWFLAKE,
						playerPos.x + Math.cos(a) * r, py, playerPos.z + Math.sin(a) * r,
						0.020 + (Math.random() - 0.5) * 0.024, -(0.042 + Math.random() * 0.038), 0.014 + (Math.random() - 0.5) * 0.024);
				}
				if (Math.random() < (chorusIntense ? 0.72 : 0.40)) {
					double a = Math.random() * Math.PI * 2.0, r = 2.5 + Math.random() * 8.5;
					level.addParticle(Math.random() < 0.55 ? ParticleTypes.FIREFLY : ParticleTypes.END_ROD,
						playerPos.x + Math.cos(a) * r, playerPos.y + 0.6 + Math.random() * 4.2, playerPos.z + Math.sin(a) * r,
						(Math.random() - 0.5) * 0.015, 0.008 + Math.random() * 0.015, (Math.random() - 0.5) * 0.015);
				}
			}
			case POHOZHI_BLIZZARD -> {
				// Sharp Cyber-Arctic wind-swept blizzard + radio static sparks ("Мистер Вьюга")!
				int flakes = chorusIntense ? 26 : 15;
				for (int i = 0; i < flakes; i++) {
					double a = Math.random() * Math.PI * 2.0, r = 1.6 + Math.random() * 11.0;
					double py = playerPos.y + 0.6 + Math.random() * 6.8;
					var p = (i % 7 == 0) ? ParticleTypes.SOUL_FIRE_FLAME : (i % 5 == 0 ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.SNOWFLAKE);
					level.addParticle(p, playerPos.x + Math.cos(a) * r, py, playerPos.z + Math.sin(a) * r,
						0.085 + Math.random() * 0.04, -(0.035 + Math.random() * 0.03), 0.04);
				}
			}
			case ODINOCHESTVO -> {
				// Drifting Sakura cherry blossom petals for Endless Spring climax (cold blue wisps before climax)!
				int n = chorusIntense ? 14 : 4;
				for (int i = 0; i < n; i++) {
					double a = Math.random() * Math.PI * 2.0, r = 1.6 + Math.random() * 10.5;
					var p = chorusIntense ? ParticleTypes.CHERRY_LEAVES : (i % 2 == 0 ? ParticleTypes.SNOWFLAKE : ParticleTypes.END_ROD);
					level.addParticle(p, playerPos.x + Math.cos(a) * r, playerPos.y + 1.0 + Math.random() * 6.0, playerPos.z + Math.sin(a) * r,
						0.025 + (Math.random() - 0.5) * 0.02, -0.025, 0.015);
				}
			}
			case SPB_RAIN_812, PRIZNATSYA -> {
				// Personal atmospheric midnight drizzle!
				int drops = chorusIntense ? 22 : 13;
				for (int i = 0; i < drops; i++) {
					double a = Math.random() * Math.PI * 2.0, r = 1.5 + Math.random() * 10.5;
					level.addParticle(ParticleTypes.FALLING_WATER,
						playerPos.x + Math.cos(a) * r, playerPos.y + 1.5 + Math.random() * 6.5, playerPos.z + Math.sin(a) * r,
						0.0, -0.22, 0.0);
				}
				if (this == PRIZNATSYA && Math.random() < (0.28 + beatEnergy * 0.45)) {
					double a = Math.random() * Math.PI * 2.0, r = 2.4 + Math.random() * 6.0;
					level.addParticle(Math.random() < 0.45 ? ParticleTypes.HEART : ParticleTypes.END_ROD,
						playerPos.x + Math.cos(a) * r, playerPos.y + 0.8 + Math.random() * 3.0, playerPos.z + Math.sin(a) * r,
						0.0, 0.03, 0.0);
				} else if (this == SPB_RAIN_812 && Math.random() < 0.35) {
					double a = Math.random() * Math.PI * 2.0, r = 2.8 + Math.random() * 8.0;
					level.addParticle(ParticleTypes.CRIMSON_SPORE,
						playerPos.x + Math.cos(a) * r, playerPos.y + 0.5 + Math.random() * 4.0, playerPos.z + Math.sin(a) * r,
						0.0, 0.01, 0.0);
				}
			}
			case RUST_CLAN, SNOVA_PYU, CHAD_VLONE -> {
				int embers = (beatEnergy > 0.42f || chorusIntense) ? 5 : 2;
				for (int i = 0; i < embers; i++) {
					double a = Math.random() * Math.PI * 2.0, r = 3.2 + Math.random() * 10.0;
					level.addParticle(i % 3 == 0 ? ParticleTypes.FLAME : ParticleTypes.SMALL_FLAME,
						playerPos.x + Math.cos(a) * r, playerPos.y - 0.2 + Math.random() * 2.2, playerPos.z + Math.sin(a) * r,
						(Math.random() - 0.5) * 0.025, 0.035 + Math.random() * 0.045, (Math.random() - 0.5) * 0.025);
				}
			}
			case NIRVANA_GRUNGE, ARMORCLUB_2, WHITEK3D_BOOM -> {
				int sparks = chorusIntense ? 7 : (beatEnergy > 0.38f ? 4 : 1);
				for (int i = 0; i < sparks; i++) {
					double a = Math.random() * Math.PI * 2.0, r = 2.8 + Math.random() * 9.5;
					var p = (this == WHITEK3D_BOOM && i % 2 == 0) ? ParticleTypes.FIREWORK : ParticleTypes.ELECTRIC_SPARK;
					level.addParticle(p, playerPos.x + Math.cos(a) * r, playerPos.y + 0.5 + Math.random() * 4.2, playerPos.z + Math.sin(a) * r,
						(Math.random() - 0.5) * 0.07, (Math.random() - 0.2) * 0.05, (Math.random() - 0.5) * 0.07);
				}
			}
			case DONT_TOUCH, SONIC_JEANS, LOREAL_PARIS -> {
				// Shimmering luxury coin / runway starlight glints!
				int count = (beatEnergy > 0.40f || chorusIntense) ? 5 : 2;
				for (int i = 0; i < count; i++) {
					double a = Math.random() * Math.PI * 2.0, r = 2.5 + Math.random() * 9.0;
					var p = (this == LOREAL_PARIS) ? ParticleTypes.END_ROD
						: (i % 2 == 0 ? ParticleTypes.GLOW : ParticleTypes.END_ROD);
					level.addParticle(p, playerPos.x + Math.cos(a) * r, playerPos.y + 0.5 + Math.random() * 4.5, playerPos.z + Math.sin(a) * r,
						(Math.random() - 0.5) * 0.02, 0.025 + Math.random() * 0.03, (Math.random() - 0.5) * 0.02);
				}
			}
			case INMYDREAMS_2, WANNASLEEP, CHTO_TEBYA_GLOZHE, SLEEP_MODE -> {
				// Ethereal midnight starlight & floating twilight void dust
				int count = chorusIntense ? 6 : 3;
				for (int i = 0; i < count; i++) {
					double a = Math.random() * Math.PI * 2.0, r = 2.4 + Math.random() * 9.5;
					var p = (this == SLEEP_MODE && i % 2 == 0) ? ParticleTypes.SOUL_FIRE_FLAME
						: (i % 2 == 0 ? ParticleTypes.REVERSE_PORTAL : ParticleTypes.END_ROD);
					level.addParticle(p, playerPos.x + Math.cos(a) * r, playerPos.y + 0.6 + Math.random() * 4.5, playerPos.z + Math.sin(a) * r,
						(Math.random() - 0.5) * 0.02, 0.015 + Math.random() * 0.02, (Math.random() - 0.5) * 0.02);
				}
			}
			case DYRKI_V_SHTANAH, FRUKTOVY -> {
				int count = (beatEnergy > 0.4f || chorusIntense) ? 5 : 2;
				for (int i = 0; i < count; i++) {
					double a = Math.random() * Math.PI * 2.0, r = 2.5 + Math.random() * 8.5;
					var p = (this == FRUKTOVY) ? (i % 2 == 0 ? ParticleTypes.HAPPY_VILLAGER : ParticleTypes.GLOW)
						: (i % 2 == 0 ? ParticleTypes.WARPED_SPORE : ParticleTypes.HAPPY_VILLAGER);
					level.addParticle(p, playerPos.x + Math.cos(a) * r, playerPos.y + 0.5 + Math.random() * 4.0, playerPos.z + Math.sin(a) * r,
						(Math.random() - 0.5) * 0.03, 0.02, (Math.random() - 0.5) * 0.03);
				}
			}
			case REZINKA, TUPAYA_SUKA_RETRO -> {
				int count = chorusIntense ? 5 : 2;
				for (int i = 0; i < count; i++) {
					double a = Math.random() * Math.PI * 2.0, r = 2.2 + Math.random() * 8.5;
					var p = (this == REZINKA) ? (i % 2 == 0 ? ParticleTypes.BUBBLE_POP : ParticleTypes.CHERRY_LEAVES)
						: (i % 2 == 0 ? ParticleTypes.WITCH : ParticleTypes.SMALL_FLAME);
					level.addParticle(p, playerPos.x + Math.cos(a) * r, playerPos.y + 0.6 + Math.random() * 4.0, playerPos.z + Math.sin(a) * r,
						(Math.random() - 0.5) * 0.02, 0.025, (Math.random() - 0.5) * 0.02);
				}
			}
			case STALO_POHUI_2 -> {
				int count = beatEnergy > 0.42f ? 5 : 2;
				for (int i = 0; i < count; i++) {
					double a = Math.random() * Math.PI * 2.0, r = 2.5 + Math.random() * 9.0;
					level.addParticle(i % 2 == 0 ? ParticleTypes.WHITE_ASH : ParticleTypes.END_ROD,
						playerPos.x + Math.cos(a) * r, playerPos.y + 0.8 + Math.random() * 4.0, playerPos.z + Math.sin(a) * r,
						(Math.random() - 0.5) * 0.03, 0.015, (Math.random() - 0.5) * 0.03);
				}
			}
			case NONE -> {}
		}
	}

	public void spawnWordImpactParticles(ClientLevel level, Vec3 pos, Vec3 right, WordStyling style) {
		if (level == null) return;
		if (style.bigExplosion()) {
			for (int i = 0; i < 12; i++) {
				double a = (i * Math.PI * 2.0) / 12.0;
				var p = (this == WHITEK3D_BOOM) ? ParticleTypes.FIREWORK : ParticleTypes.FLAME;
				level.addParticle(p,
					pos.x + right.x * Math.cos(a) * 0.5, pos.y + Math.sin(a) * 0.35, pos.z + right.z * Math.cos(a) * 0.5,
					right.x * Math.cos(a) * 0.14, Math.sin(a) * 0.10 + 0.02, right.z * Math.cos(a) * 0.14);
			}
		}

		var primaryParticle = switch (this) {
			case LET_IT_SNOW, POHOZHI_BLIZZARD -> ParticleTypes.SNOWFLAKE;
			case ODINOCHESTVO -> ParticleTypes.CHERRY_LEAVES;
			case RUST_CLAN, SNOVA_PYU, CHAD_VLONE -> ParticleTypes.SMALL_FLAME;
			case NIRVANA_GRUNGE, ARMORCLUB_2 -> ParticleTypes.ELECTRIC_SPARK;
			case FRUKTOVY, DYRKI_V_SHTANAH -> ParticleTypes.HAPPY_VILLAGER;
			case REZINKA -> ParticleTypes.BUBBLE_POP;
			case SPB_RAIN_812 -> ParticleTypes.SPLASH;
			case INMYDREAMS_2, WANNASLEEP, SLEEP_MODE -> ParticleTypes.REVERSE_PORTAL;
			case WHITEK3D_BOOM -> ParticleTypes.FIREWORK;
			default -> ParticleTypes.END_ROD;
		};

		int count = style.shockwaveRing() ? 9 : 5;
		for (int i = 0; i < count; i++) {
			double spread = (Math.random() - 0.5) * 1.9;
			level.addParticle(i % 3 == 0 ? ParticleTypes.END_ROD : primaryParticle,
				pos.x + right.x * spread, pos.y + (Math.random() - 0.4) * 0.6, pos.z + right.z * spread,
				(Math.random() - 0.5) * 0.08, 0.02 + Math.random() * 0.04, (Math.random() - 0.5) * 0.08);
		}
	}

	private static String safeLower(String s) {
		return s == null ? "" : s.toLowerCase(Locale.ROOT);
	}
}
