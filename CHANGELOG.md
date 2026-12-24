# Changelog — NeonMusic

All notable changes to **NeonMusic** (Minecraft 26.4 Fabric) are documented in this file.

## [v1.3.9] — Auto-Pause on World/Server Disconnect
- **Auto-Pause on Leaving a World or Server (`pauseOnDisconnect = true` by default)**: music now smoothly pauses on the current timestamp whenever you disconnect from a server or exit a singleplayer world so it stops playing in the main menu, ready to resume when you return!
- Configurable in `H` → `Аудио` → **`Пауза при выходе из мира`**.
- Expanded automated test suite to **35 JUnit tests**.

## [v1.3.8] — Hotfix: Pink/Black Missing Texture on 3D Overhead Player Card
- **Fixed missing pink-and-black checkerboard texture on 3D overhead player cover & blurred glass backdrop (`CoverTextureManager`)**:
  - Previously, background cover loader threads removed `url` from `inFlight` inside `finally` *before* `mc.execute(...)` finished uploading and caching the cover on the Render Thread. Fast disk-cache hits triggered a second concurrent upload for the same `url` with the exact same `Identifier`, and `closeEntry(replaced)` called `TextureManager.release(id)`, deleting the newly registered live texture!
  - Fixed by keeping `inFlight` locked until the Render Thread finishes `cache.put(...)` AND assigning every uploaded world cover/blur texture a strictly unique monotonic `Identifier` (`dynamic/cover_<seq>_<hash>`) so eviction or replacement can never release an active texture.
- Added regression test (**34 JUnit tests** total).

## [v1.3.7] — Real-Time BPM Detector & 3D World Visualizer 2.0 (Ring Ripples, Halo & Aurora)
- **Real-Time Live BPM Estimator (`Mp3AudioEngine.BpmTracker`)**: median inter-onset bass beat detector (`74–176 BPM`, zero GC per frame) that automatically scales with Slowed/Nightcore speed! Displays live BPM in the HUD (`hudShowBpm`), Karaoke header, and `/nm now` chat card.
- **3D Holographic World Visualizer 2.0 (`WorldSpectrumVisualizer`)**: upgraded from 1 fixed ring to **3 selectable 3D visual styles** (`H` → `3D-текст` or `/nm ring [ring|halo|aurora]`) + configurable scale (`60%–180%`):
  - **Кольцо спектра (`RING`)**: 32-bar Goertzel DFT ring + **expanding ground bass shockwave ripples** on strong beats!
  - **Неоновая корона (`HALO`)**: luminous double-ribbon floating audio wave orbiting around chest height!
  - **Северное сияние (`AURORA`)**: towering translucent northern-lights curtains dancing softly in album colors!
- Expanded automated test suite to **33 JUnit tests** and updated `README.md`.

## [v1.3.6] — Live Karaoke Sync Toolbar, Lyric Quotes (`/nm quote`) & Minecraft World DJ
- **Live Per-Track LRC Calibration Toolbar (`MusicBrowserScreen` → `Текст`)**: fine-tune lyrics timing on the fly with **`-50`**, live **`0мс`** reset badge, and **`+50`** buttons directly in the Karaoke tab header!
- **Lyric Quotes to Clipboard & Chat (`/nm quote` + Right-Click)**: click **`Цитата`** in the Karaoke tab, right-click any lyric line, or type `/nm quote` to copy `«Строчка» — Исполнитель — Трек` and print a clickable quote card in chat.
- **Dynamic Minecraft World DJ (`WorldVibeDetector` + `/nm worldvibe` / `/nm dj`)**: automatically detects your dimension (Nether → Rock, End → Electronics), weather (Rain/Thunder), travel (Elytra/Boat → Driving), underwater, and night/sunset/daytime — adding a glowing 1-click World-DJ chip directly on the **«Моя волна»** tab!
- Expanded automated test suite to **31 JUnit tests**.

## [v1.3.5] — Studio Stereo Reverb, 8D Orbit Audio & 1-Click Slowed+Reverb
- **Stereo Schroeder-Damped Reverb DSP (`Mp3AudioEngine.StereoReverbDsp`)**: zero-GC 4-comb stereo-decorrelated reverb + allpass diffuser with 4 studio presets (**Выкл**, **Комната**, **Концерт**, **Космос (S+R)**) via `H` → `Аудио` or `/nm reverb [off|room|hall|space]`.
- **8D Surround Orbit Audio (`audio8dMode`)**: smooth constant-power 360° headphone rotation with depth modulation (`H` → `Аудио` or `/nm 8d`).
- **1-Click «Slowed + Reverb» Vibe Combo**: toggle Slowed (`0.82x`) + Space Reverb together instantly via `H` → `Аудио` → `Комбо Slowed + Reverb` or `/nm slowedreverb` (`/nm sr`), with live `8D • ` and `Rev • ` HUD badges.
- Expanded automated test suite to **29 JUnit tests**.

## [v1.3.4] — Real-Time RMS Auto-Gain (AGC), A–B Chorus Loop & 1-Click Friend Sync
- **Real-Time RMS Auto-Volume Normalizer (`Mp3AudioEngine.computeNextAgcGain`)**: smooth automatic loudness leveling (`0.55x–1.65x`, fast attack / gentle release, silence noise-floor protection + `tanh` headroom limiter) so quiet acoustic songs and loud phonk tracks stay at a comfortable consistent volume (`H` → `Аудио` or `/nm normalize` / `/nm agc`).
- **A–B Chorus / Segment Loop**: loop any favorite chorus or guitar solo seamlessly with `/nm loop` (smart 1-command A → B → Off cycle), `/nm loop a|b|clear`, or the new **Петля припева (A–B)** buttons in `H` → `Аудио`. Displays luminous cyan A–B markers directly on the Hub seekbar and an `A–B • ` badge in the HUD! Automatically clears on track change.
- **1-Click Friend Sync & Nearby Music Toasts**:
  - Added toggleable **Тост о музыке друзей** (`overheadJoinToasts`) showing a non-intrusive toast when a nearby player first appears with active NeonMusic playback.
  - Added **1-click `Слушать друга` button** in `H` → `Игроки` and parameter-free **`/nm listen`** to tune directly into the closest active friend without typing their username!
- Expanded automated test suite to **27 JUnit tests** and updated `README.md`.

## [v1.3.3] — Personal Listening Stats, Top-Hits Analytics & `/nm stats`
- **Personal Listening Analytics (`ListeningHistoryStore` v2)**: tracks lifetime play counts per track and per artist, total listening time (accumulated live every second while music plays), and personal **#1 Favorite Artist** in `config/neonmusic_history.json` with 100% backward-compatible migration of legacy history files.
- **In-Hub «Топ-хиты» & Stats Banner (`MusicBrowserScreen`)**: switch the «Недавние» tab seamlessly between **Недавние** and **Топ-хиты** (sorted by play count with golden `7×` play badges), see your live Stats Summary Banner, and launch all your top tracks in 1 click with **«Играть топ»**!
- **Chat Analytics Card (`/nm stats`, `/nm stats play`, `/nm stats reset`)**: prints your listening summary, #1 artist, and top 5 tracks with a clickable `[Включить мои Топ-хиты]` button.
- Expanded automated test suite to **25 JUnit tests**.

## [v1.3.2] — Slowed / Nightcore Tape-Speed DSP & Beat-Reactive Screen Vignette
- **Real-Time Speed & Pitch DSP (`Mp3AudioEngine.resamplePcm16`)**: switch any Yandex Music track instantaneously between **Обычная (1.0x)**, **Slowed (0.82x)**, **Chill (0.90x)**, **Sped Up (1.15x)**, and **Nightcore (1.25x)** via `H` → `Аудио` or `/nm speed [normal|slowed|chill|spedup|nightcore]`.
- **Rate-Locked LRC & 3D Lyrics Sync**: hardware audio clock re-anchors smoothly whenever speed changes mid-track so 3D world lyrics and karaoke stay locked to vocals even in Slowed or Nightcore mode!
- **Beat-Reactive Screen Edge Vignette (`hudBeatVignette`)**: optional album-colored subtle pulse along screen edges on heavy bass drops (`H` → `HUD`).
- Expanded automated test suite to **24 JUnit tests**.

## [v1.3.1] — LAN & Multiplayer Sync Overhaul (Per-Player Topics + Multi-Interface Multicast)
- **Fixed LAN Host vs Guest sync mismatch (`MusicPresenceManager` + `MqttPresenceClient`)**: previously, the host of an Open-to-LAN world hashed `lan:<worldName>` while joining players hashed `srv:<ip:port>`, isolating them in different MQTT rooms and dropping LAN UDP packets! Replaced room-hash matching with **dynamic per-player MQTT subscriptions (`neonmusic/v1/p/<player>`)** for players actually present in your Minecraft world + **topic-free multi-interface LAN UDP Multicast** (`IP_MULTICAST_LOOP` across every UP adapter — works even between two Minecraft clients on the same PC, across Wi-Fi/LAN/Radmin, and on any online server regardless of proxy/domain alias!).
- **Instant Arrival Sync & Fastest Broker First**: prioritized `broker.hivemq.com:1883` (~550ms) ahead of `test.mosquitto.org` and `broker.emqx.io` TLS, and added immediate burst publishing when MQTT connects or when a new player enters your world.
- **Visual Overhead Polish & `/nm overhead demo`**: verified live in Minecraft 26.4 — added `/nm overhead demo` preview command, smooth rounded frosted-glass card presentation without hard rectangular clipping around blurred album art, and golden musical-note fallback tile while album art downloads.

## [v1.3.0] — Global Update #3: Multiplayer 3D Overhead Music Player & «Listen Together»
- **Floating 3D Overhead Music Player (`OverheadPlayerRenderer`)**: when two or more players have NeonMusic installed on the same Minecraft server (vanilla, Paper, Fabric, proxy, or LAN — **zero server-side mod required!**), a frosted-glass Yandex Music mini-player hovers cleanly above each player's head showing:
  - Real 256×256 **Album Cover Art** & blurred atmospheric glass backdrop (registered natively in 3D world space via `ExternalTextureProvider` with zero extra GPU memory!).
  - **Track Title**, **Artist**, **Active 3D Theme / My Wave badge**, **Play/Pause** vector icon, **60 FPS interpolated progress bar & duration (`1:14/3:02`)**, **animated 5-band equalizer**, and **live synced lyric line**!
  - Smooth camera billboarding, distance fade, sneaking transparency, plus **F5 Third-Person Self-View** (`overheadShowSelf = true`) so you can immediately see your own floating 3D player!
- **Zero-Server-Mod Dual-Transport Presence Sync (`MusicPresenceManager` + `MqttPresenceClient`)**:
  - Pure-Java MQTT 3.1.1 client (TLS/TCP with automatic broker failover) isolated per server via hashed room topics (`neonmusic/v1/r/<sha256>`), PLUS zero-config **LAN / Virtual-LAN UDP Multicast + Broadcast** (`239.255.77.88:44789`).
  - Matches players by both UUID and username (100% compatible with both licensed Mojang servers and offline/TLauncher servers) and strictly strips all OAuth tokens/private data.
- **«Listen Together» (`/nm listen <player>` / `/nm sync <player>`)**: tune in to any nearby NeonMusic player's exact Yandex track synced directly to their live timestamp, with tab-completion and clickable `[Слушать вместе]` buttons in `/nm overhead status`!
- **New 4th Studio Tab «Игроки» (`H` → `Игроки`)**: configure overhead visibility, sharing privacy toggle, F5 self-view, overhead lyrics toggle, scale, height above nametag, visibility distance, and live network status.
- Upgraded config to **v7** and expanded automated test suite to **23 JUnit tests**.

## [v1.2.3] — Marquee Scissor Fix, Bottom Lyrics Reliability & Hotkeys Modal Layout
- **Fixed broken marquee scrolling & vanishing bottom lyrics in HUD (`MusicHudRenderer.drawMarqueeText`)**: in Minecraft 26.4, `GuiGraphicsExtractor.enableScissor()` automatically transforms coordinates by the active `g.pose()` matrix. Pre-transforming scissor bounds by `bounds.x()/bounds.y()/bounds.scale()` double-shifted the clip box off the HUD card, hiding long bottom lyric lines and clipping scrolling titles erratically! Switched to exact local coordinates + silky sub-pixel continuous circular scrolling that resets cleanly to the start on every new lyric line or track.
- **Improved HUD bottom lyrics intro handling**: displays `"Вступление..."` (and upcoming first line 3.5s prior) during song intros with synced LRC lyrics, and restores fallback hints in Vinyl Disc style.
- **Fixed text overlap in `?` Hotkeys modal (`MusicBrowserScreen.renderHotkeysModal`)**: widened modal dynamically and computed left-column width from actual rendered font metrics so commands like `/nm theme <шаблон>` never collide with their descriptions.

## [v1.2.2] — Bottom Player Bar Icon Spacing Fix
- **Fixed overlapping Wave («Волна по треку») & Shuffle buttons in bottom player bar**: anchored Like (`cx - 98`) and Wave (`cx - 80`) relative to the center transport controls with a clean gap before Shuffle (`cx - 56`), dynamically sizing track title/artist width (`metaW`) and aligning all bottom bar icons and click hitboxes to the same centerline at all window sizes (`450–656 px`).

## [v1.2.1] — F3 Overlay Fix, Click-to-Mute, Chat HUD Seekbar & `/nm now` Card
- **Fixed F3 Auto-Hide Bug (`McCompat.isDebugOverlayVisible`)**: Minecraft 26.4's `DebugScreenOverlay.showDebugScreen()` returns `true` permanently whenever any `ALWAYS_ON` F3+F6 entry (such as FPS) is enabled, causing the HUD player to hide at all times. Switched cleanly to `mc.debugEntries.isOverlayVisible()`, which tracks ONLY whether the F3 screen itself is toggled open!
- **Interactive Chat-HUD Seekbar & Live Volume Badge**: hovering the HUD while Chat (`T`) is open now displays a clickable progress bar along the bottom edge for instant seeking plus a live volume / `MUTE` indicator in the corner.
- **1-Click Mute / Unmute**: click the speaker icon in the bottom player bar or run `/nm mute` to toggle mute while remembering and restoring your exact previous volume.
- **Rich Local Now-Playing Card (`/nm now` / `/nm np`)**: prints a local clickable track summary card in chat with timestamp, active 3D theme badge, Yandex Music link, copy button, track radio, and HUD studio shortcut.
- **Live Sleep Timer HUD Badge**: displays remaining sleep timer countdown (`Сон 14:22 • ...`) directly in the HUD context line while active.
- Expanded automated test suite to **20 JUnit tests**.

## [v1.2.0] — Global Update #2: Custom Theme Studio & Future-Proof MC Compat Layer
- **Custom 3D Track Theme Studio (`CustomTrackThemeStore`)**: assign custom 3D motion physics, any of 24 3D volumetric props, stage lighting effects, and personal client-only world atmospheres (`SNOW`, `CHERRY`, `RAIN`, `EMBERS`, `SPARKS`, `STARLIGHT`) to **any track in Yandex Music**, persisted in `config/neonmusic_custom_themes.json`.
- **In-Game Studio UI & Commands**: added 6 1-click templates (`cyber`, `winter`, `rust`, `sakura`, `luxury`, `glitch`) + per-property toggles in `H` → `3D-текст` and `/nm theme <preset|clear|custom ...>`.
- **Future-Proof Minecraft Compatibility Adapter (`com.neonmusic.mc.compat.McCompat`)**: isolated MC 26.4 screen, debug overlay, clipboard, chat, HUD, and world-render hooks into a single class for effortless updates to MC 26.5+.
- **Full Documentation & 19 Automated JUnit Tests**: updated `README.md`, added `CHANGELOG.md`, and expanded automated test coverage to 19 tests.

### Cycle 2 Incremental Updates (v1.1.1 – v1.1.10)
- **v1.1.10**: Pre-1.2 stability audit, GPU `TextureResources` / `NativeImage` leak prevention on shutdown, clean preview reset on track switch/disconnect, and expanded test suite to 17 JUnit tests.
- **v1.1.9**: WCAG 2.1 album palette contrast safety (`relativeLuminance`, `contrastRatio`, `ensureReadableContrast`) and toggleable **High-Contrast Mode (WCAG AAA)** in `H` → `HUD`.
- **v1.1.8**: Yandex Rotor **Like/Unlike/Dislike Wave Training** — added `× Не моё` button on the My Wave hero card and `/nm dislike` command.
- **v1.1.7**: Selectable 3D motion physics engine (`DefaultPhysics` — 8 styles) for all regular tracks in `H` → `3D-текст`.
- **v1.1.6**: 1-click Yandex Music share link copy (click track title in bottom bar or `/nm share`).
- **v1.1.5**: Smart HUD auto-hide when the Minecraft F3 debug overlay is open (`hudHideOnDebugF3`).
- **v1.1.4**: Per-track LRC sync offset memory (`perTrackOffsets`, `/nm trackoffset <ms>`).
- **v1.1.3**: Sleep Timer with smooth 10-second fade-out (`/nm sleep <min>` + `H` → `Аудио` toggle).
- **v1.1.2**: Karaoke **Cinema Focus Mode** («Кино-режим») inside `Текст` tab with beat-pulsing centered typography and dual ambient aurora.
- **v1.1.1**: 1-click **«Вперемешку»** shuffle-play button on «Мне нравится» and opened Playlists.

## [v1.1.0] — Global Update #1: Spectrum Bar, 3D Spectrum Ring, 6-Preset DSP EQ & Track Banners
- **5th HUD Style `SPECTRUM_BAR`** («Спектр-бар 16x»): full-width 16-band real-time Goertzel DFT spectrum analyzer with smooth peak-hold caps.
- **3D Holographic World Spectrum Ring (`WorldSpectrumVisualizer`)**: toggleable 32-bar luminous 3D spectrum orbiting player feet (`/nm ring` or `H` → `3D-текст`).
- **6 Real 3-Band DSP EQ Presets (`EqPreset`)**: `Стандарт`, `Глубокий бас`, `Phonk / Trap`, `Рок / Гранж`, `Чистый вокал`, `Ночной Lo-Fi` (`/nm eq` or `H` → `Аудио`).
- **Animated Track-Change Cover Banner**: sleek top cover notification banner with album accent & special-theme badge (`notifyOnTrackChange`).

### Cycle 1 Incremental Updates (v1.0.1 – v1.0.10)
- **v1.0.10**: Token-free JSON style profile export/import (strictly strips `yandexToken` and search history) + in-hub `?` hotkeys cheatsheet modal.
- **v1.0.9**: Instant offline filter search box & 4 sort modes (`Новые`, `3D-темы`, `А–Я`, `Короткие`) inside «Мне нравится».
- **v1.0.8**: Distance-based adaptive 3D extrusion LOD (`lyrics3dAdaptiveLod`) + configurable max active 3D sculptures (`8–48`).
- **v1.0.7**: Exponential-backoff auto-reconnect (`tickAutoReconnect`) + live green/yellow/red connection status dot in sidebar.
- **v1.0.6**: Similar-Track Radio («Волна по треку», Rotor `track:<id>`) button in bottom bar + `/nm radio`.
- **v1.0.5**: Clickable frosted HUD mini-controls + mouse-wheel volume when Minecraft Chat (`T`) is open.
- **v1.0.4**: Clickless anti-pop pause ramp-down & external gain scaling in `Mp3AudioEngine`.
- **v1.0.3**: Crisp daylight sky-contrast 3D back-rim & smooth cubic pass-through proximity fade (`0.42–1.15` blocks).
- **v1.0.2**: Zero-lyrics & instrumental beat-reactive 3D prop/shockwave sculptures for special tracks.
- **v1.0.1**: Interactive 23-theme `< Пред / Превью / След >` showcase picker in `HudEditorScreen` + live special-theme badge in HUD.

## [v1.0.0] — Initial Public Release
- Full Yandex Music OAuth Device Flow + localhost portal, My Wave (Rotor Session API), Liked, Playlists, Chart, Search, Queue, Recently Played history, and interactive Karaoke Lyrics.
- Retina-antialiased HUD player (4 styles: Yandex Card, Compact Bar, Dynamic Pill, Spinning Vinyl Disc), Goertzel 16-band DFT spectrum, Bass Boost, disk cover cache.
- Volumetric 3D world-space lyrics with **23 bespoke hand-crafted track animations** (forestdump — Клановая жизнь, Let It Snow!, Nirvana — Smells Like Teen Spirit, plus 20 custom Liked tracks), 9 physics engines, 20 true 3D volumetric props (15× 256×256 supersampled emblems + geometric 3D meshes), and 5 stage lighting effects.
