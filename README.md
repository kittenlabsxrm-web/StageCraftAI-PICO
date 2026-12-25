# StageCraft AI - Booth Rescue

**A native PICO OS 6 Spatial SDK application where frontier AI agents repair blocked 3D pop-up booth layouts through deterministic spatial tools, never raw coordinates.**

Built for the **Build with AI - PICO Space Program** hackathon (pure Kotlin, Jetpack Compose for PICO Spatial UI, ECS 3D diorama, zero headset required).

## Target Tracks

- **Best Native Spatial SDK Track** (Primary)
- **Best Use of Frontier Models**
- **Best Use of Agentic Workflow**

## Screenshots

Captured directly from the official PICO OS 6 Emulator (`StageStyle.Mixed`, Kyoto Hinoki tabletop diorama paired with a glass Spatial UI control panel).

| Blocked Corridor | Rescued & Verified Path |
| :---: | :---: |
| ![Blocked entrance corridor with coral floor tint](docs/screenshots/blocked.png) | ![Rescued layout with emerald verified corridor ribbon](docs/screenshots/rescued.png) |

| Overload & Verified Tradeoffs | Live BYOK Settings |
| :---: | :---: |
| ![Overload scenario surfacing verified tradeoff options](docs/screenshots/overload.png) | ![In-memory Anthropic and OpenAI BYOK settings panel](docs/screenshots/byok-settings.png) |

## How It Works

Pop-up coffee booths and retail activations frequently look fine on paper until a counter pinches the entrance walkway or blocks sightlines to the main bar. Asking a language model to output raw `(x, z)` coordinates produces subtle overlaps, rotated overhangs, and hallucinated clearance claims.

**StageCraft AI - Booth Rescue** enforces a strict separation between **agent reasoning** and **spatial verification**:

1. **Observe**: The agent receives the current booth constraint, fixture IDs, and named slot assignments, then calls `validate_layout` to inspect exact violations and blocking fixture IDs.
2. **Query**: For each blocking fixture, the agent calls `list_candidate_slots` to receive only valid, unoccupied, collision-free named slot IDs matching that fixture's footprint class.
3. **Mutate & Verify**: The agent calls `apply_slot_assignment(fixture_id, slot_id)`. The engine resolves exact coordinates from `SlotCatalog` (`v1`), increments `layoutVersion`, animates the 3D fixture smoothly across the hinoki floor deck, and immediately re-runs deterministic validation.
4. **Honest Fallback**: When a scenario exceeds perimeter capacity (such as `Overload 8x (1.1m)`), the agent calls `propose_tradeoffs` instead of pretending the layout passes, surfacing only pre-verified fallback options checked by the same geometry engine.

## Architecture Invariants

- **Pure Kotlin `:core` module**: Built with the `kotlin.jvm` plugin (JVM 11), zero Android dependencies, and zero third-party geometry or JSON libraries (uses an internal `MiniJson` parser and JDK `HttpURLConnection`; `junit` is test-only).
- **LLM never writes raw `(x, z)` coordinates**: Tool schemas accept only `fixture_id` and named `slot_id` strings. All `(centerX, centerZ, yawDeg)` poses are resolved strictly from the versioned `SlotCatalog` (`v1`, 14 deterministically ordered slots).
- **Single-source-of-truth `layoutVersion`**: Every accepted mutation increments `version = state.version + 1` and re-runs `GeometryEngine.validate(state)`. The 3D stage, status banner, KPIs, and trace log always reflect the same verified `LayoutState`.
- **Unified tool surface for both modes**: Offline `REPLAY` and online `LIVE · BYOK` execute the exact same 4 deterministic tools in `BoothTools`:
  - `validate_layout`: Checks AABB bounds, back-bar clearance, strict interior pairwise overlap (flush touching edges allowed), entrance apron clearance, and the conservative 10cm inflated-grid BFS corridor path.
  - `list_candidate_slots`: Lists open, valid named slot IDs compatible with a given `fixture_id` (never exposes raw coordinates).
  - `apply_slot_assignment`: Moves `fixture_id` to a valid named `slot_id`, bumps `layoutVersion`, and returns fresh validation results.
  - `propose_tradeoffs`: Generates candidate tradeoff layouts when conservative search finds no full pass, keeping only options that strictly pass validation.
- **No silent fallback in `LIVE · BYOK`**: Missing API keys, HTTP errors (401/429/5xx), malformed payloads, or exceeded turn limits surface an explicit error banner with `Settings` and `Switch to REPLAY` actions. Keys stay in memory only and `LiveAgentConfig.toString()` redacts `apiKey` as `***`.

```text
StageCraftAI/
  core/                          # Pure Kotlin JVM module (zero Android deps)
    src/main/kotlin/.../core/
      Models.kt                  # BoothConfig, Aabb2D, FixturePlacement, LayoutState, RunMode
      SlotCatalog.kt             # Versioned v1 catalog (14 named slots, yaw & kind rules)
      GeometryEngine.kt          # Exact AABB + conservative 10cm inflated-grid 4-neighbor BFS
      BoothTools.kt              # 4 deterministic tools + bounded repair + verified tradeoffs
      ReplayFixtures.kt          # 4 preset scenario chips executed live through BoothTools
      LiveAgentModels.kt         # In-memory LiveAgentConfig, LlmProvider, JdkHttpTransport
      LiveBoothAgent.kt          # Multi-turn Anthropic & OpenAI tool-calling loop
      MiniJson.kt                # Zero-dependency JSON serializer/parser
    src/test/kotlin/.../core/    # JVM unit tests (16 tests across geometry & live agent loops)
  app/                           # PICO OS 6 Native Spatial SDK app (com.kittenlabs.stagecraft)
    src/main/java/.../
      content/HomeStage.kt       # Mixed Stage container, spatial tap gesture, attachment panel
      scene/BoothScene3D.kt      # Kyoto Hinoki ECS diorama, GLB loading, AR path & overlays
      state/StageCraftController.kt
      state/StageCraftUiState.kt
      ui/BoothControlPanel.kt    # Frosted glass Spatial UI panel + inline BYOK Settings
    src/main/assets/models/      # 5 procedural PBR .glb assets + manifest.json
    src/main/assets/textures/    # Floor oak, lime plaster, soft AO shadow, KISSA CRAFT signage
  tools/
    build_kyoto_booth_assets.py  # Procedural PBR GLB & texture generator (stdlib + numpy + Pillow)
```

## Kyoto Hinoki Architectural Scene & Spatial UX

- **Scale-model booth (`4.0m x 3.2m`)**: Framed in a chamfered pale-hinoki plinth with champagne-brass trim, cream lime-plaster pavilion wall, fluted vertical louver wings, recessed warm LED cove lighting, and a `KISSA CRAFT` signage plaque.
- **5 procedural PBR GLB assets (~506 KB total, `517,692` bytes)**:
  - `hero_coffee_cart.glb` (151,188 bytes, `1.50 x 1.21 x 0.72 m`, 9 primitives)
  - `fixture_display_counter.glb` (145,756 bytes, `1.16 x 0.91 x 0.54 m`, 9 primitives)
  - `fixture_tall_plinth.glb` (74,908 bytes, `0.54 x 1.54 x 0.42 m`, 6 primitives)
  - `fixture_bench.glb` (38,568 bytes, `0.48 x 0.44 x 0.40 m`, 3 primitives)
  - `fixture_plant.glb` (107,272 bytes, `0.49 x 0.92 x 0.40 m`, 6 primitives)
- **Grounded AR visual cues**:
  - Soft Gaussian ambient-occlusion contact shadows under the booth plinth and hero espresso bar.
  - Translucent emerald corridor ribbon tracing the shortest BFS path from the entrance apron to the tasting-bar apron on `PASS`.
  - Subtle coral blocked-zone floor tint and wireframe highlight frames on blocking fixtures when validation fails.
- **Interactive spatial controls**:
  - **Turntable rotation (`< / >`)**: Rotate the booth diorama horizontally for close inspection from any angle.
  - **3D tap-to-select & relocate**: Tap a fixture directly inside the 3D diorama via `detectSpatialTapGesture` to highlight it in gold, then relocate it through `Move <id>` to inspect how constraints react in real time.
  - **Synthesized `SoundPool` spatial SFX**: Subtle audio cues for selection, moves, and validation pass/fail states, with an `SFX` toggle on the panel.

## Judge Testing Instructions

No physical PICO headset is required. The app runs cleanly in the official PICO OS 6 Emulator with `StageStyle.Mixed`.

### Option 1: Default `REPLAY` Mode (No API Key Required)

`REPLAY` is enabled by default on launch. It runs recorded deterministic decisions **live through `BoothTools` and `GeometryEngine`** so the 3D scene, layout version, corridor ribbon, and tool trace are 100% genuine.

1. Launch **StageCraft AI** in the PICO Emulator. The top-right badge displays `REPLAY`.
2. Switch between the **4 preset scenario chips**:
   - **`Rescue Entry (4)`** (`0.90m` corridor): One display counter blocks the entrance path. Tap **`Run Agent Rescue`** to watch the agent inspect slots, relocate the blocker, and light up the emerald corridor ribbon.
   - **`Add 2 Counters (6)`** (`0.90m` corridor): Packs 2 additional counters along the central spine and triggers multi-step perimeter rescue.
   - **`Widen 1.2m (5)`** (`1.20m` corridor): Demonstrates a layout that clears `0.90m` yet fails the tighter `1.20m` check until inner wings relocate.
   - **`Overload 8x (1.1m)`** (`1.10m` corridor): Exceeds perimeter capacity under conservative search. After `Run Agent Rescue`, the panel switches to `OVERLOAD · TRADEOFF` and displays **`Verified Tradeoffs`** buttons; tap one to apply a strictly verified fallback layout.
3. Try direct spatial controls:
   - Tap a 3D fixture in the diorama (or cycle selection) and use **`Move <id>`** to manually test relocation.
   - Use **`< / >`** turntable buttons to inspect sightlines around the booth.
   - Toggle **`SFX`** to enable or mute synthesized `SoundPool` feedback.
   - Tap **`Reset`** at any time to restore the active scenario's initial blocked state.

### Option 2: Optional `LIVE · BYOK` Mode (Anthropic Claude or OpenAI)

Bring your own API key to run the live multi-turn tool-calling loop directly from the headset/emulator:

1. Tap the top-right **`REPLAY`** badge to open **AI Engine Settings**.
2. Select **`LIVE · BYOK`**.
3. Choose a provider and model (defaults shown below):
   - **Anthropic**: `claude-sonnet-4-6` (`https://api.anthropic.com/v1/messages`)
   - **OpenAI**: `gpt-5.2` (`https://api.openai.com/v1/chat/completions`)
4. Paste your API key into **`API Key (in-memory only)`** and optionally enter a **`Custom Goal`**.
5. Tap **`Done`**, select any preset chip, and tap **`Run Agent Rescue`**.
   - Tool calls stream into the trace card as the model invokes `validate_layout`, `list_candidate_slots`, `apply_slot_assignment`, and `propose_tradeoffs`.
   - If the key is blank or the API returns an error (such as HTTP 401 or network failure), the panel displays an explicit error banner with **no silent fallback** to `REPLAY`.
   - Tap **`Clear`** or switch back to **`REPLAY`** when finished. Keys are never written to disk, SharedPreferences, or logs.

## Local Build, Test & Emulator Reproducibility

Prerequisites: Windows x86_64 (or macOS/Linux) with JDK 11+, Android SDK (API 35), `pico-cli`, and the official PICO OS 6 Emulator.

```powershell
# 1. Run pure-Kotlin geometry & live agent unit tests (16 tests)
./gradlew :core:test

# 2. Assemble debug APK (arm64-v8a, no-compress GLB/USDZ)
./gradlew :app:assembleDebug

# 3. Install APK onto the running PICO OS 6 Emulator
pico-cli app install app/build/outputs/apk/debug/app-debug.apk

# 4. Capture a spatial screenshot from the running app
pico-cli capture screenshot --spatial --out docs/screenshots/check.png
```

To regenerate the procedural Kyoto Hinoki PBR `.glb` models and textures (requires Python 3 with `numpy` and `Pillow`):

```powershell
python tools/build_kyoto_booth_assets.py
```

## Asset & License Attribution

- **Source Code**: Licensed under the **MIT License**. See [LICENSE](LICENSE) (`Copyright (c) 2026 Yefan Tao / KittenLabs`).
- **3D Models (`app/src/main/assets/models/*.glb`)**: Original procedural PBR glTF 2.0 binary assets generated by `tools/build_kyoto_booth_assets.py`.
- **Textures (`app/src/main/assets/textures/`)**: Procedural plaster, soft AO shadow, and `KISSA CRAFT` signage textures generated for this project; `floor_oak.jpg` is derived and re-graded from a CC0-1.0 wood floor texture base from Poly Haven.
- **No third-party paid assets or embedded API keys** are included in this repository.

## Limitations & Safety Disclaimer

- The spatial validator performs a **conservative 10cm inflated-grid 4-neighbor BFS check** (no diagonal corner cutting) solely against this project's configured corridor threshold (`minCorridorWidthM`, inflated on each side by `minCorridorWidthM * 0.5`).
- This tool is a hackathon spatial design prototype and is **NOT** formal accessibility certification, ADA compliance verification, or fire-code / life-safety certification.
- Live agent runs require network connectivity and a user-supplied API key in `LIVE · BYOK` mode; the 14-slot catalog (`v1`) intentionally constrains placements to discrete architectural slots rather than continuous freeform floor packing.
- Physical PICO headset testing and room-anchored persistence are planned follow-ups beyond this emulator-first submission.
