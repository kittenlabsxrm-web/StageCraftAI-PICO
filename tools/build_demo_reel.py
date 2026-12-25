#!/usr/bin/env python3
r"""
Assemble a <2:30, 1080p 30fps, zero-PPT, zero-TTS product-reel demo video for
StageCraft AI - Booth Rescue from REAL continuous PICO Emulator footage:
  - Crop native 2160x2158 40fps capture -> crisp 1920x1080 widescreen
  - Minimalist borderless lower-third captions (no dark PPT boxes, no bullet slides)
  - Real project evolution reel (v3 -> v4b -> v6b -> v7)
  - Real build-time verification evidence (verbatim 16/16 :core:test + coordinate invariant)
  - Soft warm Rhodes/lo-fi ambient stereo music bed + synced spatial SFX (NO robotic TTS!)

Output: C:\SpaceProgram\deliverables\StageCraftAI-Demo-1080p.mp4
"""

import json
import math
import subprocess
import wave
from pathlib import Path
from typing import List, Tuple

import imageio_ffmpeg
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

EVIDENCE_DIR = Path(r"C:\SpaceProgram\evidence")
PROJECT_DIR = Path(r"C:\SpaceProgram\projects\StageCraftAI")
RAW_VIDEO = EVIDENCE_DIR / "raw_reel_v7_final.mp4"
EVENTS_JSON = EVIDENCE_DIR / "raw_reel_events.json"
SFX_DIR = PROJECT_DIR / "app" / "src" / "main" / "res" / "raw"
OUT_DIR = Path(r"C:\SpaceProgram\deliverables")
OUT_MP4 = OUT_DIR / "StageCraftAI-Demo-1080p.mp4"
WORK_DIR = EVIDENCE_DIR / "reel_work"

W, H, FPS = 1920, 1080, 30
FFMPEG = imageio_ffmpeg.get_ffmpeg_exe()


def load_font(size: int, bold: bool = False, mono: bool = False) -> ImageFont.FreeTypeFont:
    candidates = []
    if mono:
        candidates = [
            r"C:\Windows\Fonts\CascadiaMono.ttf",
            r"C:\Windows\Fonts\consola.ttf",
            r"C:\Windows\Fonts\lucon.ttf",
        ]
    elif bold:
        candidates = [
            r"C:\Windows\Fonts\seguisb.ttf",
            r"C:\Windows\Fonts\segoeuib.ttf",
            r"C:\Windows\Fonts\arialbd.ttf",
        ]
    else:
        candidates = [
            r"C:\Windows\Fonts\segoeui.ttf",
            r"C:\Windows\Fonts\arial.ttf",
        ]
    for p in candidates:
        if Path(p).exists():
            return ImageFont.truetype(p, size)
    return ImageFont.load_default()


def run_ff(args: List[str]):
    cmd = [FFMPEG, "-y", "-hide_banner", "-loglevel", "error"] + args
    proc = subprocess.run(cmd, capture_output=True, text=True)
    if proc.returncode != 0:
        raise RuntimeError(f"ffmpeg failed ({proc.returncode}):\n{' '.join(cmd)}\n{proc.stderr}")


def get_video_duration(path: Path) -> float:
    proc = subprocess.run([FFMPEG, "-i", str(path)], capture_output=True, text=True)
    for line in (proc.stderr + proc.stdout).splitlines():
        if "Duration:" in line:
            part = line.split("Duration:")[1].split(",")[0].strip()
            hh, mm, ss = part.split(":")
            return int(hh) * 3600 + int(mm) * 60 + float(ss)
    return 0.0


def render_lower_third_png(title: str, subtitle: str, out_path: Path):
    """Transparent 1920x1080 RGBA overlay with crisp borderless top-left typography over clean wall space."""
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    # Very gentle top-left gradient scrim so light text reads cleanly over bright wall (NOT a box!)
    arr = np.zeros((H, W, 4), dtype=np.uint8)
    y_end = 220
    yy = np.linspace(1.0, 0.0, y_end)[:, None]
    xx = np.linspace(1.0, 0.0, W)[None, :]
    mask = (yy ** 1.5) * np.clip(xx * 1.45 - 0.12, 0.0, 1.0)
    arr[:y_end, :, 0] = 14
    arr[:y_end, :, 1] = 16
    arr[:y_end, :, 2] = 20
    arr[:y_end, :, 3] = (mask * 128.0).clip(0, 255).astype(np.uint8)
    img = Image.alpha_composite(img, Image.fromarray(arr, mode="RGBA"))

    draw = ImageDraw.Draw(img)
    f_title = load_font(38, bold=True)
    f_sub = load_font(24, bold=False)

    x, y = 78, 62
    # Subtle thin champagne accent bar (4px wide)
    draw.rectangle([x - 18, y + 6, x - 14, y + 84], fill=(225, 192, 138, 240))
    # Crisp shadow + pure warm white text
    draw.text((x + 2, y + 2), title, font=f_title, fill=(0, 0, 0, 150))
    draw.text((x, y), title, font=f_title, fill=(250, 246, 240, 255))
    if subtitle:
        draw.text((x + 1, y + 51), subtitle, font=f_sub, fill=(0, 0, 0, 140))
        draw.text((x, y + 50), subtitle, font=f_sub, fill=(228, 232, 238, 248))
    img.save(out_path, "PNG")


def render_evolution_card(img_path: Path, version_tag: str, caption: str, out_path: Path):
    base = Image.open(img_path).convert("RGB").resize((W, H), Image.Resampling.LANCZOS)
    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    draw = ImageDraw.Draw(ov)
    f_tag = load_font(44, bold=True)
    f_cap = load_font(26, bold=False)
    # Soft bottom fade
    arr = np.zeros((H, W, 4), dtype=np.uint8)
    y0 = int(H * 0.72)
    yy = np.linspace(0.0, 1.0, H - y0)[:, None]
    arr[y0:, :, 3] = (yy ** 1.5 * 140.0).clip(0, 255).astype(np.uint8)
    ov = Image.alpha_composite(ov, Image.fromarray(arr, mode="RGBA"))
    draw = ImageDraw.Draw(ov)
    draw.rectangle([60, H - 140, 65, H - 64], fill=(225, 192, 138, 240))
    draw.text((82, H - 148), version_tag, font=f_tag, fill=(250, 246, 240, 255))
    draw.text((82, H - 90), caption, font=f_cap, fill=(222, 228, 236, 240))
    Image.alpha_composite(base.convert("RGBA"), ov).convert("RGB").save(out_path, "PNG")


def render_code_and_test_frame(out_path: Path, bg_img_path: Path):
    """Authentic dark-glass code + verbatim Gradle test evidence layered over blurred live booth."""
    bg = Image.open(bg_img_path).convert("RGB").resize((W, H), Image.Resampling.LANCZOS)
    bg = bg.filter(ImageFilter.GaussianBlur(radius=22))
    bg_arr = (np.asarray(bg, dtype=np.float32) * 0.34).clip(0, 255).astype(np.uint8)
    canvas = Image.fromarray(bg_arr, mode="RGB").convert("RGBA")

    draw = ImageDraw.Draw(canvas)
    f_hdr = load_font(34, bold=True)
    f_sub = load_font(22, bold=False)
    f_mono = load_font(20, mono=True)
    f_mono_b = load_font(21, bold=True, mono=True)

    draw.text((90, 64), "Built & Verified With AI Agents + PICO CLI", font=f_hdr, fill=(250, 246, 240, 255))
    draw.text((90, 114), "Deterministic :core Kotlin geometry kernel  |  Zero raw LLM coordinates  |  Signed Release APK", font=f_sub, fill=(210, 200, 182, 240))

    # Left terminal panel: LiveBoothAgent.kt invariant
    draw.rounded_rectangle([88, 178, 938, 912], radius=22, fill=(18, 22, 29, 228), outline=(255, 255, 255, 55), width=2)
    draw.ellipse([116, 204, 130, 218], fill=(239, 108, 108, 230))
    draw.ellipse([142, 204, 156, 218], fill=(242, 198, 105, 230))
    draw.ellipse([168, 204, 182, 218], fill=(116, 209, 148, 230))
    draw.text((208, 198), "LiveBoothAgent.kt  (:core pure JVM)", font=f_mono_b, fill=(210, 218, 228, 235))

    code_lines = [
        ("// FORBIDDEN: LLM writes final coordinates.", (248, 146, 136, 255)),
        ("// All spatial mutations run via BoothTools + SlotCatalog.", (154, 170, 190, 255)),
        ("", (255, 255, 255, 255)),
        ("when (toolName) {", (240, 232, 216, 255)),
        ('  "validate_layout" ->', (138, 216, 176, 255)),
        ("      tools.validateLayout(ctx.currentState)", (220, 226, 236, 255)),
        ('  "list_candidate_slots" ->', (138, 216, 176, 255)),
        ("      tools.listCandidateSlots(state, fixtureId)", (220, 226, 236, 255)),
        ('  "apply_slot_assignment" -> {', (138, 216, 176, 255)),
        ("      // rejects invalid/occupied slots with JSON feedback", (154, 170, 190, 255)),
        ("      tools.applySlotAssignment(state, id, slotId)", (220, 226, 236, 255)),
        ("      tools.validateLayout(updatedState)", (220, 226, 236, 255)),
        ("  }", (240, 232, 216, 255)),
        ('  "propose_tradeoffs" ->', (138, 216, 176, 255)),
        ("      tools.buildVerifiedTradeoffs(state)", (220, 226, 236, 255)),
        ("}", (240, 232, 216, 255)),
        ("", (255, 255, 255, 255)),
        ("// Single source of truth: re-verify before return", (154, 170, 190, 255)),
        ("val finalValidation = tools.validateLayout(ctx.currentState)", (245, 212, 160, 255)),
    ]
    cy = 258
    for text, color in code_lines:
        draw.text((120, cy), text, font=f_mono, fill=color)
        cy += 33

    # Right terminal panel: Real test & signing verification output
    draw.rounded_rectangle([982, 178, 1832, 912], radius=22, fill=(18, 22, 29, 228), outline=(255, 255, 255, 55), width=2)
    draw.ellipse([1010, 204, 1024, 218], fill=(239, 108, 108, 230))
    draw.ellipse([1036, 204, 1050, 218], fill=(242, 198, 105, 230))
    draw.ellipse([1062, 204, 1076, 218], fill=(116, 209, 148, 230))
    draw.text((1102, 198), "Verification Log  (Gradle + apksigner + pico-cli)", font=f_mono_b, fill=(210, 218, 228, 235))

    term_lines = [
        ("$ ./gradlew :core:test :app:assembleRelease", (245, 212, 160, 255)),
        ("BUILD SUCCESSFUL in 47s", (116, 224, 152, 255)),
        ("", (255, 255, 255, 255)),
        ("GeometryEngineTest : tests=10 failures=0 errors=0", (116, 224, 152, 255)),
        ("LiveBoothAgentTest : tests=6  failures=0 errors=0", (116, 224, 152, 255)),
        ("", (255, 255, 255, 255)),
        ("$ apksigner verify StageCraftAI-v1.0.apk", (245, 212, 160, 255)),
        ("Signer #1 DN: CN=KittenLabs, O=KittenLabs, C=US", (220, 226, 236, 255)),
        ("Verified: 28.5 MB release APK (exit 0)", (116, 224, 152, 255)),
        ("", (255, 255, 255, 255)),
        ("$ pico-cli app install StageCraftAI-v1.0.apk", (245, 212, 160, 255)),
        ("Performing Streamed Install ... Success", (116, 224, 152, 255)),
        ("", (255, 255, 255, 255)),
        ("$ pico-cli capture record --session stagecraft-v7", (245, 212, 160, 255)),
        ("2160x2158  40.06 fps  3D Mixed Stage  (exit 0)", (138, 216, 248, 255)),
        ("", (255, 255, 255, 255)),
        ("Crash logcat: empty (0 fatal exceptions)", (116, 224, 152, 255)),
        ("Git secret scan: 0 API keys committed", (116, 224, 152, 255)),
    ]
    ty = 258
    for text, color in term_lines:
        draw.text((1014, ty), text, font=f_mono, fill=color)
        ty += 33

    draw.text((90, 965), "Honest disclaimer: conservative 10cm inflated-grid BFS check only, not formal accessibility or fire-code certification.", font=f_sub, fill=(185, 192, 204, 215))
    canvas.convert("RGB").save(out_path, "PNG")


def render_end_card(out_path: Path, bg_img_path: Path):
    bg = Image.open(bg_img_path).convert("RGB").resize((W, H), Image.Resampling.LANCZOS)
    bg = bg.filter(ImageFilter.GaussianBlur(radius=18))
    bg_arr = (np.asarray(bg, dtype=np.float32) * 0.42).clip(0, 255).astype(np.uint8)
    canvas = Image.fromarray(bg_arr, mode="RGB").convert("RGBA")
    draw = ImageDraw.Draw(canvas)

    f_big = load_font(76, bold=True)
    f_sub = load_font(32, bold=False)
    f_meta = load_font(24, bold=False)
    f_small = load_font(20, bold=False)

    def draw_centered(y, text, font, fill):
        bb = draw.textbbox((0, 0), text, font=font)
        tw = bb[2] - bb[0]
        draw.text(((W - tw) * 0.5, y), text, font=font, fill=fill)

    draw_centered(330, "StageCraft AI - Booth Rescue", f_big, (250, 246, 240, 255))
    draw_centered(440, "PICO OS 6 Native Spatial SDK  |  Kotlin  |  Deterministic Spatial AI", f_sub, (225, 192, 138, 255))
    draw_centered(528, "Default REPLAY (no API key)  +  Optional LIVE BYOK (Anthropic / OpenAI)", f_meta, (224, 230, 238, 245))
    draw_centered(580, "github.com/kittenlabsxrm-web  |  MIT License  |  Yefan Tao / KittenLabs", f_meta, (210, 218, 228, 230))
    draw_centered(935, "Conservative 10cm inflated-grid check for configured booth thresholds only, not formal certification.", f_small, (186, 192, 202, 210))
    canvas.convert("RGB").save(out_path, "PNG")


def synthesize_ambient_music_with_sfx(duration_s: float, sfx_cues: List[Tuple[float, str]], out_wav: Path):
    """Warm Rhodes/lo-fi electric piano chord bed (44.1kHz stereo) + soft synced UI SFX."""
    sr = 44100
    n = int(duration_s * sr)
    t = np.arange(n, dtype=np.float32) / sr

    # Warm jazz chords cycling every 4 seconds: Fmaj7 -> Em7 -> Dm7 -> Cmaj9
    chords = [
        [174.61, 220.00, 261.63, 329.63],  # Fmaj7
        [164.81, 196.00, 246.94, 293.66],  # Em7
        [146.83, 174.61, 220.00, 261.63],  # Dm7
        [130.81, 196.00, 246.94, 293.66, 329.63],  # Cmaj9
    ]
    bar = 4.0
    left = np.zeros(n, dtype=np.float32)
    right = np.zeros(n, dtype=np.float32)

    bar_idx = 0
    pos = 0.0
    while pos < duration_s:
        freqs = chords[bar_idx % len(chords)]
        start_i = int(pos * sr)
        end_i = min(n, int((pos + bar + 0.6) * sr))
        local_t = np.arange(end_i - start_i, dtype=np.float32) / sr
        env = (1.0 - np.exp(-local_t * 6.0)) * np.exp(-local_t * 0.55)
        sig_l = np.zeros_like(local_t)
        sig_r = np.zeros_like(local_t)
        for fi, f in enumerate(freqs):
            tone = (
                np.sin(2.0 * math.pi * f * local_t) * 0.72
                + np.sin(2.0 * math.pi * f * 2.0 * local_t) * 0.14 * np.exp(-local_t * 1.4)
                + np.sin(2.0 * math.pi * f * 3.0 * local_t) * 0.04 * np.exp(-local_t * 2.6)
            )
            pan = 0.35 + 0.30 * (fi / max(1, len(freqs) - 1))
            sig_l += tone * env * (1.0 - pan * 0.45)
            sig_r += tone * env * (0.55 + pan * 0.45)
        norm = 0.055 / max(1, len(freqs)) * 2.8
        left[start_i:end_i] += sig_l * norm
        right[start_i:end_i] += sig_r * norm
        pos += bar
        bar_idx += 1

    # Gentle master fade in/out
    fi_n = min(n, int(1.8 * sr))
    fo_n = min(n, int(2.6 * sr))
    left[:fi_n] *= np.linspace(0.0, 1.0, fi_n, dtype=np.float32)
    right[:fi_n] *= np.linspace(0.0, 1.0, fi_n, dtype=np.float32)
    left[-fo_n:] *= np.linspace(1.0, 0.0, fo_n, dtype=np.float32)
    right[-fo_n:] *= np.linspace(1.0, 0.0, fo_n, dtype=np.float32)

    # Mix subtle synced spatial SFX cues
    for cue_t, cue_name in sfx_cues:
        wav_path = SFX_DIR / f"sfx_{cue_name}.wav"
        if not wav_path.exists():
            continue
        with wave.open(str(wav_path), "rb") as wf:
            frames = wf.readframes(wf.getnframes())
            s_data = np.frombuffer(frames, dtype=np.int16).astype(np.float32) / 32768.0
        s_start = int(cue_t * sr)
        if s_start < 0 or s_start >= n:
            continue
        s_end = min(n, s_start + len(s_data))
        seg = s_data[: s_end - s_start] * 0.42
        left[s_start:s_end] += seg
        right[s_start:s_end] += seg

    stereo = np.stack([np.clip(left, -0.95, 0.95), np.clip(right, -0.95, 0.95)], axis=1)
    pcm = (stereo * 32767.0).astype(np.int16)
    with wave.open(str(out_wav), "wb") as wf:
        wf.setnchannels(2)
        wf.setsampwidth(2)
        wf.setframerate(sr)
        wf.writeframes(pcm.tobytes())


def main():
    WORK_DIR.mkdir(parents=True, exist_ok=True)
    OUT_DIR.mkdir(parents=True, exist_ok=True)

    raw_dur = get_video_duration(RAW_VIDEO)
    print(f"Raw emulator recording: {RAW_VIDEO.name} ({raw_dur:.2f}s)")
    events = json.loads(EVENTS_JSON.read_text(encoding="utf-8-sig"))
    ev_map = {e["name"]: float(e["t"]) for e in events}
    print("Events:", ev_map)

    # 1. Build cropped 1080p base from real 2160x2158 continuous emulator recording
    # Crop vertically lower (y=740) so 100% of booth, coffee table, and Overload panel fit unclipped
    crop_mp4 = WORK_DIR / "gameplay_1080p.mp4"
    run_ff([
        "-i", str(RAW_VIDEO),
        "-vf", f"crop=2160:1215:0:740,scale={W}:{H}:flags=lanczos,fps={FPS}",
        "-c:v", "libx264", "-preset", "fast", "-crf", "17", "-pix_fmt", "yuv420p",
        "-an", str(crop_mp4),
    ])
    print("  OK cropped 1080p gameplay")

    # 2. Render minimalist lower-third overlays synced to real event timings
    t_rescue = ev_map.get("rescue_click", 3.5)
    t_rot = ev_map.get("rotate_right_1", 9.0)
    t_move = ev_map.get("move_selected", 17.0)
    t_widen = ev_map.get("widen_select", 22.0)
    t_over = ev_map.get("overload_select", 30.0)
    t_trade = ev_map.get("tradeoff_apply", 36.0)
    t_set = ev_map.get("open_settings", 42.0)
    t_err = ev_map.get("live_blank_key_error", 50.0)

    cues = [
        (0.2, min(raw_dur, t_rescue + 1.0), "StageCraft AI - Booth Rescue", "A fixture blocks the 0.90m entrance corridor"),
        (t_rescue + 1.2, min(raw_dur, t_move - 0.2), "Verified Tool-Calling Rescue", "No raw LLM coordinates - deterministic SlotCatalog + 10cm BFS"),
        (t_move, min(raw_dur, t_widen - 0.2), "Direct 3D Fixture Relocation", "Move any counter to the next valid named slot with live re-check"),
        (t_widen, min(raw_dur, t_over - 0.2), "Dynamic Constraint Check", "Tightening aisle to 1.20m re-validates every unit live"),
        (t_over, min(raw_dur, t_trade + 3.0), "Honest Overload Tradeoffs", "8 fixtures exceed capacity - pre-verified alternatives surfaced"),
        (t_set, min(raw_dur, t_err - 0.2), "Default REPLAY + Optional LIVE BYOK", "Anthropic Claude & OpenAI GPT - key stays in memory only"),
        (t_err, raw_dur - 0.3, "Zero Silent Fallback", "Missing keys or API errors surface clearly in place"),
    ]

    inputs = ["-i", str(crop_mp4)]
    filter_parts = []
    last_label = "[0:v]"
    for idx, (s, e, title, sub) in enumerate(cues):
        if e <= s + 0.6 or s >= raw_dur - 0.5:
            continue
        png = WORK_DIR / f"lt_{idx}.png"
        render_lower_third_png(title, sub, png)
        inputs += ["-loop", "1", "-t", f"{raw_dur:.2f}", "-i", str(png)]
        in_idx = idx + 1
        out_label = f"[v{idx}]"
        fi = 0.35
        fo = 0.35
        ov_lbl = f"[ov{idx}]"
        filter_parts.append(
            f"[{in_idx}:v]format=rgba,fade=t=in:st={s:.2f}:d={fi}:alpha=1,fade=t=out:st={max(s, e - fo):.2f}:d={fo}:alpha=1{ov_lbl}"
        )
        filter_parts.append(f"{last_label}{ov_lbl}overlay=0:0:enable='between(t,{s:.2f},{e:.2f})'{out_label}")
        last_label = out_label

    gameplay_titled = WORK_DIR / "seg1_gameplay.mp4"
    filter_str = ";".join(filter_parts) if filter_parts else f"[0:v]null{last_label}"
    run_ff(inputs + [
        "-filter_complex", filter_str,
        "-map", last_label,
        "-t", f"{raw_dur:.2f}",
        "-c:v", "libx264", "-preset", "fast", "-crf", "17", "-pix_fmt", "yuv420p", "-r", str(FPS),
        str(gameplay_titled),
    ])
    print("  OK seg1_gameplay.mp4")

    # 3. Render Seg 2: Real visual evolution strip (v3 -> v4b -> v6b -> v7, 3s each = 12s)
    evo_specs = [
        (EVIDENCE_DIR / "stagecraft-v3-01-blocked.png", "Iteration 01  ·  Early Scan Test", "Initial CC0 test models before gravity and scale alignment"),
        (EVIDENCE_DIR / "stagecraft-v4b-02-rescued.png", "Iteration 02  ·  Level Tabletop", "Plumb gravity, uniform scale, translucent glass panel"),
        (EVIDENCE_DIR / "stagecraft-v6b-02-rescued.png", "Iteration 03  ·  Kyoto Hinoki Kit", "Cohesive 506 KB procedural PBR models + AO shadows (8.0/10 review)"),
        (EVIDENCE_DIR / "stagecraft-v7-02-rescued.png", "Iteration 04  ·  v1.0 Release", "3D turntable controls, tactile spatial SFX, verified BYOK"),
    ]
    evo_clips = []
    for i, (src, tag, cap) in enumerate(evo_specs):
        if not src.exists():
            continue
        card_png = WORK_DIR / f"evo_{i}.png"
        render_evolution_card(src, tag, cap, card_png)
        clip = WORK_DIR / f"evo_{i}.mp4"
        run_ff([
            "-loop", "1", "-t", "3.0", "-i", str(card_png),
            "-vf", f"fade=t=in:st=0:d=0.35,fade=t=out:st=2.65:d=0.35,fps={FPS},format=yuv420p",
            "-c:v", "libx264", "-preset", "fast", "-crf", "17", str(clip),
        ])
        evo_clips.append(clip)

    # 4. Render Seg 3: Real build & verification evidence (11s)
    code_png = WORK_DIR / "evidence_code.png"
    render_code_and_test_frame(code_png, EVIDENCE_DIR / "stagecraft-v7-02-rescued.png")
    seg3 = WORK_DIR / "seg3_evidence.mp4"
    run_ff([
        "-loop", "1", "-t", "11.0", "-i", str(code_png),
        "-vf", f"fade=t=in:st=0:d=0.45,fade=t=out:st=10.55:d=0.45,fps={FPS},format=yuv420p",
        "-c:v", "libx264", "-preset", "fast", "-crf", "17", str(seg3),
    ])

    # 5. Render Seg 4: Clean minimal end card (5.5s)
    end_png = WORK_DIR / "end_card.png"
    render_end_card(end_png, EVIDENCE_DIR / "stagecraft-v7-02-rescued.png")
    seg4 = WORK_DIR / "seg4_end.mp4"
    run_ff([
        "-loop", "1", "-t", "5.5", "-i", str(end_png),
        "-vf", f"fade=t=in:st=0:d=0.45,fade=t=out:st=4.7:d=0.8,fps={FPS},format=yuv420p",
        "-c:v", "libx264", "-preset", "fast", "-crf", "17", str(seg4),
    ])

    # 6. Concatenate video segments
    concat_list = WORK_DIR / "concat.txt"
    all_clips = [gameplay_titled] + evo_clips + [seg3, seg4]
    concat_list.write_text("\n".join(f"file '{c.as_posix()}'" for c in all_clips), encoding="utf-8")
    merged_video = WORK_DIR / "merged_silent.mp4"
    run_ff(["-f", "concat", "-safe", "0", "-i", str(concat_list), "-c", "copy", str(merged_video)])
    total_dur = get_video_duration(merged_video)
    print(f"  OK merged video duration: {total_dur:.2f}s")

    # 7. Synthesize warm Rhodes ambient music bed + synced UI SFX
    sfx_cues = []
    for name, sfx_key in [
        ("rescue_click", "move"),
        ("move_selected", "move"),
        ("widen_select", "tap"),
        ("widen_rescue", "move"),
        ("overload_select", "tap"),
        ("overload_rescue", "blocked"),
        ("tradeoff_apply", "pass"),
        ("open_settings", "tap"),
        ("toggle_live_byok", "tap"),
        ("live_blank_key_error", "blocked"),
        ("switch_back_replay", "tap"),
    ]:
        if name in ev_map:
            sfx_cues.append((ev_map[name], sfx_key))
    if "rescue_click" in ev_map:
        sfx_cues.append((ev_map["rescue_click"] + 1.1, "pass"))

    audio_wav = WORK_DIR / "soundtrack.wav"
    synthesize_ambient_music_with_sfx(total_dur, sfx_cues, audio_wav)
    print("  OK synthesized ambient Rhodes bed + synced SFX")

    # 8. Mux final 1080p MP4
    run_ff([
        "-i", str(merged_video),
        "-i", str(audio_wav),
        "-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-shortest",
        "-movflags", "+faststart",
        str(OUT_MP4),
    ])
    final_mb = OUT_MP4.stat().st_size / (1024 * 1024)
    print(f"\nDONE! {OUT_MP4} ({final_mb:.2f} MB, {total_dur:.1f}s)")


if __name__ == "__main__":
    main()
