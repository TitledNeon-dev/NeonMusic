# NeonMusic — Yandex Music inside Minecraft (Fabric 26.4)

A modern, Retina-antialiased **Yandex Music** client mod for **Minecraft 26.4 (Fabric)** featuring a deeply customizable HUD player, full in-game Yandex Music Hub, real-time 16-band Goertzel DFT audio spectrum + 3D holographic spectrum ring, 6 real DSP EQ presets, and **volumetric 3D world-space lyrics** with 23 hand-crafted track shows + an in-game **Custom 3D Track Theme Studio**.

## Highlights (v1.3.7)

- **Multiplayer 3D Overhead Music Player & 1-Click «Listen Together» (`v1.3.0` – `v1.3.4`)**:
  - Players with NeonMusic on the same Minecraft server (vanilla, Paper, Fabric, proxy, or LAN — **no server mod needed!**) see a sleek frosted-glass **3D Yandex Music player hovering above each other's heads** with real album cover art, track title & artist, 60 FPS progress bar + duration, animated equalizer, and live synced lyric line!
  - Per-player dynamic MQTT 3.1.1 topics + multi-interface LAN UDP multicast (`IP_MULTICAST_LOOP`), strict privacy (zero tokens shared), F5 Third-Person self-view, friend-music join toasts, dedicated `H` → `Игроки` tab with 1-click **`Слушать друга`**, and **`/nm listen [player]`**!
- **Studio Audio DSP Suite & Live BPM (`v1.3.2` – `v1.3.7`)**:
  - **Slowed / Chill / Sped Up / Nightcore** real-time PCM tape-speed resampling (`0.82x` – `1.25x`) with rate-locked LRC & 3D lyrics sync (`/nm speed`).
  - **Studio Stereo Reverb (`Комната / Концерт / Космос`), 8D Orbit Audio & 1-Click Slowed+Reverb** (`/nm reverb`, `/nm 8d`, `/nm sr`).
  - **RMS Auto-Gain Normalizer (AGC)** (`/nm normalize`), **A–B Chorus Loop** with cyan seekbar markers (`/nm loop`), and **Real-Time Live BPM Estimator** (`128 BPM`).
  - **Personal Listening Analytics & «Топ-хиты»** (`/nm stats`), **Live Karaoke Calibration Toolbar (`-50 / 0 / +50мс`)**, **Lyric Quotes (`/nm quote`)**, and **Dynamic Minecraft World DJ (`/nm worldvibe`)**.
  - **3D World Visualizer 2.0** (`/nm ring [ring|halo|aurora]`): expanding bass shockwave ring ripples, floating Neon Halo ribbon, and Northern-Lights Aurora curtains!

- **Direct Yandex Music Integration**:
  - One-click **Yandex ID OAuth Device Flow** with a built-in localhost login portal (automatically linked in chat on first join) and automatic exponential-backoff reconnect.
  - Full access to **«Моя волна»** (modern Rotor Session API, mood/genre vibes, **Like & Dislike wave training**, and **Similar-Track Radio** `Волна по треку`), **Мне нравится** (instant search filter, 4 sort modes, 1-click Shuffle), **Плейлисты**, **Чарт**, **Поиск**, **Очередь**, **Недавние**, and **Караоке-текст** (including **Cinema Focus Mode** & click-to-seek!).
- **5 Customizable HUD Styles & WCAG Contrast Safety**:
  - **Yandex Card**, **Compact Bar**, **Dynamic Glass Pill**, **Spinning Vinyl Disc**, and **16-Band Spectrum Bar**.
  - Drag-and-drop position with snap guides, corner-handle scale, edge-handle width, blurred album backdrops, marquee scrolling, **interactive mini-controls & scroll-wheel volume when Chat (`T`) is open**, animated track-change cover banners, smart auto-hide on F3 debug overlay, **WCAG 2.1 album palette contrast safety**, and **High-Contrast Mode**.
  - Token-free **JSON style profile export/import** to share HUD & 3D presets safely with friends.
- **Volumetric 3D World-Space Lyrics & Custom Theme Studio**:
  - Extruded 3D typography anchored in world space along your gaze and movement path (walking, sprinting, boats, Elytra) with adaptive distance LOD, daylight sky-contrast back-rim, smooth pass-through fade, and 8 selectable motion physics engines for all tracks.
  - **23 bespoke hand-crafted 3D track shows** with 20 true 3D volumetric props (3D C4 with blinking LED, crystals, spinning rings, 256×256 extruded emblems), 5 stage light effects, zero-lyrics beat sculptures, and personal world atmospheres (snowfall, sakura, rain, sparks, embers).
  - **Custom 3D Track Theme Studio (`v1.2.0`)**: assign custom 3D physics, 3D props, stage lighting, and personal weather/particles to **ANY song in Yandex Music** via `H` → `3D-текст` or `/nm theme` (saved in `config/neonmusic_custom_themes.json`).
  - **3D Holographic World Spectrum Ring**: toggleable 32-bar real-time Goertzel DFT neon spectrum orbiting your feet (`/nm ring`).
- **Pure-Java DSP Audio Engine**:
  - Progressive low-latency MP3 streaming (`jlayer` bundled via jar-in-jar), clickless anti-pop pause ramping, hardware-synced `SourceDataLine` clock, **per-track LRC sync offset memory**, **Sleep Timer** with 10-second fade-out, Bass Boost (`0–100%`), and **6 real 3-band DSP EQ presets** (`Flat`, `Bass Heavy`, `Phonk/Trap`, `Rock/Grunge`, `Vocal Clear`, `Night Lo-Fi`).
- **Future-Proof Porting Architecture (`McCompat`)**:
  - Pure-Java API/audio/lyrics core + version-isolated `com.neonmusic.mc.compat.McCompat` adapter so updating to future Minecraft versions touches minimal code.

## Controls & Commands

| Key / Command | Action |
|---|---|
| `M` / `H` | Open Yandex Music Hub / HUD & 3D Theme Studio |
| `K` / `[` / `]` | Play-Pause / Previous / Next Track |
| `L` / `O` | Like Track / Toggle 3D World Lyrics |
| `=` / `-` | Volume Up / Down (+5% / -5% with live OSD) |
| Chat (`T`) + HUD hover | Clickable HUD mini-controls + mouse-wheel volume |
| `/nm play <query>` | Search and play a track straight from chat (no args: play/pause) |
| `/nm wave` / `/nm radio` | Start «Моя волна» or «Волна по текущему треку» |
| `/nm dislike` | Dislike current track & train «Моя волна» immediately |
| `/nm theme <cyber\|winter\|rust\|sakura\|luxury\|glitch\|clear>` | Assign or reset a custom 3D Studio theme on the current track |
| `/nm preview <key>` | Preview any of the 23 built-in custom 3D track themes |
| `/nm eq` / `/nm speed` / `/nm reverb` / `/nm 8d` / `/nm sr` | EQ presets / Slowed-Nightcore / Stereo Reverb / 8D Orbit / 1-click Slowed+Reverb |
| `/nm normalize` / `/nm loop [a\|b\|clear]` | Real-time RMS Auto-Gain (AGC) / Seamless A–B chorus loop |
| `/nm quote` / `/nm worldvibe` (`/nm dj`) | Copy & share live lyric quote / Launch My Wave matched to MC biome & weather |
| `/nm stats [play\|reset]` | Personal listening analytics card, Top-Hits 1-click play |
| `/nm ring [ring\|halo\|aurora]` | Toggle or pick 3D World Visualizer style (Ring Ripples, Neon Halo, Aurora) |
| `/nm sleep <min>` | Set Sleep Timer with smooth 10-second fade-out (`0` cancels) |
| `/nm vol <0-100>` / `/nm bass <0-100>` | Adjust volume or Bass Boost |
| `/nm seek <sec>` / `/nm offset <ms>` / `/nm trackoffset <ms>` | Seek, global LRC offset, or per-track LRC sync offset |
| `/nm share` / `/nm now` / `/nm mute` | Copy Yandex track URL / Print clickable Now-Playing card (+ BPM) / Toggle Mute |
| `/nm listen [player]` (`/nm sync`) | Listen together with a nearby NeonMusic player (or auto-pick nearest) |
| `/nm overhead [share\|self\|status\|demo]` | Toggle overhead 3D player, privacy, F5 self-view, nearby list, or 3D demo |

## Changelog

See [CHANGELOG.md](CHANGELOG.md) for the complete release history from `v1.0.0` to `v1.3.7`.

## Building from Source

Requires **Java 25** (Fabric 26.4 / Gradle 9):

```bash
./gradlew test build
```

The built JAR is located at `build/libs/neonmusic-<version>.jar`.
