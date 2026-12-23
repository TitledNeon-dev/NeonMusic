# NeonMusic — Yandex Music inside Minecraft (Fabric 26.4)

A modern, fully customizable **Yandex Music** client mod for **Minecraft 26.4 (Fabric)** featuring a sleek Retina-antialiased HUD player, in-game Yandex Music Hub, real-time 16-band Goertzel DFT audio spectrum, and true **volumetric 3D world-space lyrics** anchored in real coordinates along your movement path.

## Highlights

- **Direct Yandex Music Integration**:
  - One-click **Yandex ID OAuth Device Flow** with a built-in localhost login portal (automatically linked in chat on first join).
  - Full access to **«Моя волна»** (modern Rotor Session API + mood/genre vibes), **Мне нравится**, **Плейлисты**, **Чарт**, **Поиск**, **Очередь**, **Недавние**, and interactive **Караоке-текст** (click any lyric line to seek!).
- **Fully Customizable HUD Player**:
  - 4 visual styles: **Yandex Card**, **Compact Bar**, **Dynamic Glass Pill**, and **Spinning Vinyl Disc**.
  - Drag-and-drop position, corner-handle scale, edge-handle width, opacity, rounded corners, blurred album-art glass backdrops, marquee scrolling, and live DFT equalizer.
- **Volumetric 3D World-Space Lyrics**:
  - Extruded 3D typography spawning ahead along your gaze and movement direction (including Sprint & Elytra speed prediction) so you can run past words and inspect them from behind.
  - **23 bespoke hand-crafted 3D track animations** featuring custom physics, 20 true 3D volumetric props (3D C4 with blinking LED, 3D crystals, spinning rings, extruded 256×256 emblems), 3D stage beams/lasers, shockwave rings, and client-only world atmospheres (personal snowfall, cherry blossom petals, midnight drizzle, sparks).
- **Pure-Java Audio Engine**:
  - Progressive low-latency MP3 streaming (`jlayer` bundled via jar-in-jar — zero external native binaries).
  - Hardware-synced `SourceDataLine` clock for tight LRC vocal sync, 16-band Hann-windowed Goertzel DFT spectrum analyzer, Bass Boost (`0–100%`), and next-track CDN URL prefetching.

## Controls & Commands

| Key / Command | Action |
|---|---|
| `M` | Open Yandex Music Hub |
| `H` | Open HUD & 3D Lyrics Visual Studio |
| `K` | Play / Pause |
| `[` / `]` | Previous / Next Track |
| `L` | Like / Unlike Current Track |
| `O` | Toggle 3D World Lyrics |
| `=` / `-` | Volume Up / Down (+5% / -5% with live OSD) |
| `/nm play <query>` | Search and play a track straight from chat |
| `/nm wave` | Start «Моя волна» |
| `/nm preview <key>` | Preview any of the 23 custom 3D track themes |
| `/nm vol <0-100>` / `/nm bass <0-100>` | Adjust volume or Bass Boost |
| `/nm seek <sec>` / `/nm offset <ms>` | Seek track or calibrate LRC sync offset |

## Building from Source

Requires **Java 25** (Fabric 26.4 / Gradle 9):

```bash
./gradlew test build
```

The built JAR is located at `build/libs/neonmusic-<version>.jar`.
