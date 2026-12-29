# ReplayX — Minecraft Java Edition 26.2 Replay & Cinematic Rendering Mod

ReplayX is a free, open-source Fabric mod for **Minecraft Java Edition 26.2**. It records your world while you play at a low render distance (e.g. 2 chunks) and lets you replay it, design smooth cinematic camera paths, and export **real H.264 MP4 videos with your active Iris Shaders** — captured from Minecraft's actual Blaze3D rendering pipeline, not a post-video filter.

Designed for both desktop and low-end hardware (including PojavLauncher on Android).

---

## Requirements

| Component | Version |
|---|---|
| Minecraft Java Edition | **26.2** |
| Java runtime | **25** (`>=25`, required by Minecraft 26.2) |
| Fabric Loader | **0.20.1+** |
| Fabric API | **0.161.2+26.2** |
| Sodium (required by Iris) | **0.9.x**, e.g. `sodium-fabric-0.9.2+mc26.2.jar` |
| Iris Shaders (optional, for shaders in exports) | **1.11.4+mc26.2** (needs Sodium `0.9.x`) |
| FFmpeg (optional) | any build with `libx264`; otherwise the bundled pure-Java encoder is used |

All dependencies are free/open-source. No paid services, API keys, or proprietary libraries are used.

---

## Installation

### Desktop (Fabric)

1. Install Fabric Loader `0.20.1+` for Minecraft `26.2` using the official Fabric Installer (Java 25).
2. Put `fabric-api-0.161.2+26.2.jar` in `.minecraft/mods/`.
3. Copy **`build/libs/replayx-1.0.0.jar`** into `.minecraft/mods/`.
4. *(Optional, for shaders in exports)* Install **Sodium `0.9.x`** (`sodium-fabric-0.9.2+mc26.2.jar`) **and** Iris Shaders `1.11.4+mc26.2` in `.minecraft/mods/`, then put shader packs into `.minecraft/shaderpacks/`. Iris 1.11.4+mc26.2 will refuse to start without Sodium `0.9.x`.
5. Launch Minecraft 26.2. A small purple ReplayX button appears **directly beside the Multiplayer button on the main menu** — click it to open the full mod UI without entering a world.

### PojavLauncher (Android)

1. Select a **Java 25** runtime in PojavLauncher.
2. Install Fabric Loader `0.20.1+` for `26.2`.
3. Copy Fabric API and `replayx-1.0.0.jar` into the game's `mods/` folder.
4. *(Optional, for shaders in exports)* Install Sodium `0.9.x` and Iris for shader-enabled renders.
5. No external FFmpeg binary is needed: ReplayX bundles the pure-Java JCodec H.264 encoder inside its JAR.

### Build from Source

```bash
export JAVA_HOME=/path/to/jdk-25
cd ReplayX
./gradlew build --offline --console=plain
```

Outputs:
- `build/libs/replayx-1.0.0.jar` — installable Fabric mod (includes JCodec as a nested jar)
- `build/libs/replayx-1.0.0-sources.jar` — sources

Run the offline test suite:

```bash
./gradlew test --offline --console=plain
```

21 JUnit tests verify storage compression/round-trip, camera spline evaluation & presets, render settings clamping, encoder selection/scaling, quality wiring, and real H.264 MP4 output.

---

## Quick Start

1. Join any singleplayer or multiplayer world.
2. Press **`F`** (default, remappable in *Options → Controls → ReplayX*) or click the **main-menu ReplayX button** to open the hub.
3. In **Recordings**, set *Record Radius* (up to 32 chunks) and *Gameplay View* (e.g. 2 chunks), then click **Start Recording**.
4. Play normally. ReplayX streams chunk columns, player pose, block changes, and nearby entities to compressed disk files in the background.
5. Click **Stop & Save**.
6. Select your replay and use **Play**, **Replay Viewer**, **Camera Editor**, or **Rendering Studio**.
7. While watching a replay: **Space** pauses/resumes; **F** opens/closes the hub; **Free Fly** lets you move the camera with WASD + Space/Shift.

---

## The Five UI Sections

All five sections use a lightweight dark purple interface drawn through Minecraft 26.2's `GuiGraphicsExtractor` in a virtual 600×360 space, scaled to any window size, with eased tab transitions. Every control is functional.

### 1. Recordings
- **Start Recording / Stop & Save** with live blinking REC indicator, timer, captured radius, and disk usage.
- **Record Radius** (2–32 chunks) and **Gameplay View** (2–32 chunks, applied live) plus **Auto-Record** on world join.
- Scrollable replay browser with **Play**, **Render** (jumps to Rendering Studio with the replay selected), **Rename**, and two-click-confirm **Delete**.
- **Open Folder** opens `<gameDir>/replayx`.

### 2. Replay Viewer
- **Timeline Editor** with scrubbing (click/drag), 10-second jumps, jump to start/end, play/pause, keyframe markers, and time/tick readout.
- **Playback Speed** cycles 0.25× / 0.5× / 1× / 1.5× / 2× / 4×.
- **Cinematic Camera** toggle, **Free Fly** toggle, replay **Chunks** stepper (2–32), **Save Camera Path**, and quick links to the other sections.

### 3. Camera Editor
- **Angle presets**: Orbit 360°, Flyby, Chase Player (follows the recorded player trajectory), and Top-Down; adjustable orbit radius.
- **Keyframe list** with Go/Delete, **Enable Path** and **Smooth Spline** toggles, **Free Fly**, **Preview Path / Play Path**.
- Fine-tune the selected keyframe's **Tick, Yaw, Pitch, FOV** with steppers.
- **+ Add Keyframe** (captures current camera pose), **Update Pose**, **Delete KF**, **Save Path**, **Render Studio**, **Viewer**.
- Paths are saved to `camera_path.json` inside the replay folder and used by both live preview and MP4 rendering.

### 4. Rendering Studio
- **Render MP4**, **Pause / Resume**, **Cancel**, **Open Output**, **Clear Status**.
- **Progress %**, encoded/total frames, **ETA**, live state text, and progress bar.
- **Resolution**: 720p (1280×720), 1080p (1920×1080), 1440p (2560×1440), or **Custom** width/height (320–3840, forced even for H.264).
- **Frame Rate**: 30 / 60 / 120 FPS.
- **Quality**: Low / Medium / High / Ultra (drives FFmpeg CRF/preset or the built-in JCodec adaptive QP rate controller).
- **Video Speed**: 0.5× / 1× / 2× / 4×.
- **Encoder**: Auto (FFmpeg if available, otherwise built-in), FFmpeg (`libx264`), or Built-in H.264. A custom FFmpeg executable path is supported in `replayx.json`.
- **Render Chunks** (2–32), **Cinematic Camera**, **Low-Memory Mode**, **Require Shaders**.
- **Output Folder** text field with **Apply / Reset / Open Renders**, free disk space readout, and **Shader Pack** switcher.

### 5. Settings
- Recording performance controls: Mod Enabled, Auto-Record, Record Radius, Gameplay View, Queued Chunks, Tracked Entities, Apply View.
- Playback & render defaults: Playback Speed, Resolution, Render FPS, Low-Memory Mode, Require Shaders, Save Settings.
- Shader integration: **Iris Shader Screen**, **Reload Shaders**, **shaderpacks/**, **Open Renders**.
- Storage paths and effective chunk budget summary.

---

## How Recording and Storage Work

Each replay is stored in `<gameDir>/replayx/<timestamp>_<world>/`:

| File | Contents |
|---|---|
| `meta.json` | name, dimension, timestamps, player start pose, recorded/gameplay distances, server view-distance limit |
| `chunks.bin` | Deflate-compressed palette-indexed chunk columns (block states, biomes, block/sky light) |
| `chunks.idx` | fixed-size index for O(1) chunk streaming |
| `frames.bin` | batched Deflate-compressed tick stream: player pose/flags/items, block deltas, nearby entities |
| `camera_path.json` | saved cinematic camera keyframes |

Low-end optimizations:
- Recording distance is decoupled from gameplay render distance: playing at 2 chunks while capturing up to 32 chunks.
- Multiplayer strictly respects the server's view-distance limit and never claims uncaptured chunks.
- Singleplayer progressively scans the integrated server's chunk cache on a bounded per-tick budget (gentle spiral), avoiding frame stalls and RAM spikes.
- Bounded background queues and `Deflate.BEST_SPEED` compression off the render thread.
- Safe flush on disconnect and JVM shutdown.

---

## How Shader-Enabled MP4 Rendering Works

ReplayX reconstructs the recorded world in a temporary local host world (`.replayx_replay_host`, deleted on exit) and drives Minecraft's **real rendering pipeline** at a deterministic fixed timestep:

1. `GameRenderer.resize(width, height)` resizes the real `mainRenderTarget` and `LevelRenderer` to the requested output resolution. Iris detects this resize and allocates its shadow/reflection/composite targets at the **same native resolution** — no upscaling.
2. `GameRendererMixin` (mixin priority **900**, lower than Iris's **1000**) injects at `renderLevel` **TAIL**, so its capture runs **after** `iris$runColorSpace` finishes Iris shadows, reflections, water, ambient occlusion, PBR lighting, and post-processing, and **before** HUD/GUI is drawn.
3. `Screenshot.takeScreenshot(mainRenderTarget, callback)` reads back the composited frame on the main thread via Blaze3D's fenced GPU task API.
4. RGB24 frames stream through a bounded queue to a background encoder thread → FFmpeg `libx264` or bundled JCodec H.264 → standard `.mp4`.
5. Progress, ETA, pause/resume, and cancel are driven by the encoder/capture counters; render resolution, FOV, and `mainRenderTarget` size are restored on completion/cancel.

**This is genuine in-engine shader rendering** — not a color filter applied after the video is made. Any shader effect visible on screen (shadow maps, reflections, volumetric light, water refraction, AO, bloom, PBR resource pack materials) is present in the exported video.

### Honest Limitations

- **Requires Iris for shader effects.** Without Iris installed/enabled, exports use vanilla Minecraft rendering. OptiFine-only shader packs are not supported (Iris is the shader loader).
- **Pack compatibility is Iris's compatibility.** Packs that fail to load in Iris (unsupported G-buffer formats, incompatible shader versions, missing uniforms) will also fail to render with ReplayX; check the Iris shader pack screen and logs. Enable **Require Shaders** in Rendering Studio to fail fast instead of silently exporting vanilla frames.
- **Shadow-casting chunks outside the recorded radius are not stored.** ReplayX can only reconstruct chunks that were actually recorded (up to 32 chunks, or the server's limit in multiplayer). Distant shadows and reflections beyond that boundary may be incomplete compared to a live world.
- **Main-menu shader status vs. live pipeline.** Iris only creates its shader pipeline when a world is loaded. On the main menu ReplayX reports the configured pack as "Ready"; once the replay world loads it verifies the real active pipeline.
- **Performance scales with resolution, FPS, quality, and shader cost.** 1440p @ 120 FPS with Ultra shaders is demanding; use 720p/30 FPS, Low/Medium quality, and **Low-Memory Mode** (caps queue depth and render chunks to 8) on low-end hardware.
- **No audio track.** Minecraft 26.2's frame-capture pipeline has no synchronized audio readback, so MP4 exports are video-only.
- **PBR resource packs** work when enabled as normal Minecraft resource packs alongside a compatible Iris pack; they are loaded by Minecraft/Iris, not synthesized by ReplayX.
- **First frame after shader pack switching** can take a few seconds while Iris compiles shaders and rebuilds targets; this is included in the chunk/shader warmup phase.

---

## Project Layout

```
ReplayX/
├── build.gradle, gradle.properties, settings.gradle
├── src/main/java/com/replayx/
│   ├── ReplayXClient.java            # entrypoint, keybind, tick & lifecycle hooks
│   ├── compat/IrisBridge.java        # safe reflection bridge to Iris 1.11.4 API
│   ├── config/ModConfig.java         # GSON config at config/replayx.json
│   ├── gui/                          # ReplayXScreen, ReplayXUi, UiDrawHelper, HUD, 5 tabs
│   ├── mixin/                        # TitleScreen, GameRenderer, Camera, LocalPlayer, packet/server hooks
│   ├── recording/                    # RecordingManager, RecordingWriter, FrameSnapshot, ReplayStorage
│   ├── render/                       # VideoRenderManager, VideoRenderSettings, VideoEncoder, Ffmpeg/JCodec
│   └── replay/                       # ReplayManager (world reconstruction), CameraPath (splines/presets)
├── src/main/resources/               # fabric.mod.json, mixin config, lang, GUI icons
└── src/test/java/com/replayx/        # 21 offline JUnit tests
```

---

## Troubleshooting

- **"Mod 'Iris' requires any 0.9.x version of sodium, which is missing!"** — install `sodium-fabric-0.9.2+mc26.2.jar` (any Sodium `0.9.x` for 26.2) alongside Iris in `mods/`. ReplayX itself does not need Sodium; this is Iris's own dependency.
- **"Require Shaders is enabled but no Iris shader pack is active"** — install Sodium `0.9.x` + Iris for 26.2, select a pack via *Settings → Iris Shader Screen* or *Rendering Studio → Shader Pack*, and retry.
- **"FFmpeg executable not found"** — switch *Encoder* to **Auto** or **Built-in H.264**, or set a valid `ffmpeg` path in `config/replayx.json`.
- **Low FPS while recording** — lower *Gameplay View* to 2 chunks and/or *Record Radius*; adjust *Queued Chunks* and *Tracked Entities* in Settings.
- **Slow exports / high memory use** — enable *Low-Memory Mode*, lower resolution/FPS/quality, and disable heavy shader packs.
- **`F` key does nothing / conflicts** — the keybind is remappable under *Options → Controls → ReplayX* (vanilla also uses `F` for offhand swap). The main-menu ReplayX button always works.
- **Replay host world left behind after a crash** — ReplayX deletes `.replayx_replay_host` on clean exit; you can safely delete that folder manually if a crash interrupted cleanup.

---

## License

ReplayX is MIT-licensed, built entirely with free/open-source components (Fabric, Fabric API, Fabric Loom, JUnit, JCodec; optional Iris and FFmpeg).
