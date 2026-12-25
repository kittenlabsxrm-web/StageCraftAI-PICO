#!/usr/bin/env python3
"""Generate warm, tactile spatial UI sound effects for StageCraft AI.

Produces 44.1 kHz, 16-bit mono PCM WAV files normalized to ~-12 dBFS:
  - sfx_tap.wav     (~0.06s): soft tactile warm wooden/glass click
  - sfx_move.wav    (~0.32s): gentle warm oak glide whoosh
  - sfx_pass.wav    (~0.55s): airy warm major-9th marimba/glass chime
  - sfx_blocked.wav (~0.24s): gentle muted low double-thud (D3 -> C3)
"""

from __future__ import annotations

import struct
import wave
from pathlib import Path

import numpy as np

SAMPLE_RATE = 44100
TARGET_PEAK_DBFS = -12.0
OUT_DIR = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "res" / "raw"


def normalize_and_fade(samples: np.ndarray, fade_in_s: float = 0.002, fade_out_s: float = 0.012) -> np.ndarray:
    """Remove DC offset, apply smooth cosine edge fades, and normalize to -12 dBFS peak."""
    out = np.asarray(samples, dtype=np.float64)
    out = out - np.mean(out)

    n = out.size
    fade_in = min(int(round(fade_in_s * SAMPLE_RATE)), n // 4)
    fade_out = min(int(round(fade_out_s * SAMPLE_RATE)), n // 2)
    if fade_in > 0:
        out[:fade_in] *= 0.5 * (1.0 - np.cos(np.linspace(0.0, np.pi, fade_in)))
    if fade_out > 0:
        out[-fade_out:] *= 0.5 * (1.0 + np.cos(np.linspace(0.0, np.pi, fade_out)))

    peak = float(np.max(np.abs(out)))
    if peak > 0.0:
        target_peak = 10.0 ** (TARGET_PEAK_DBFS / 20.0)
        out = out * (target_peak / peak)

    return np.clip(out, -1.0, 1.0)


def write_wav(path: Path, samples: np.ndarray) -> None:
    """Write mono 16-bit PCM WAV using only Python stdlib."""
    pcm = np.round(samples * 32767.0).astype("<i2")
    with wave.open(str(path), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(SAMPLE_RATE)
        wf.writeframes(struct.pack(f"<{pcm.size}h", *pcm.tolist()))


def fft_band_limit(signal: np.ndarray, low_hz: float | None = None, high_hz: float | None = None) -> np.ndarray:
    """Smooth cosine-tapered FFT band filter using NumPy only."""
    n = signal.size
    freqs = np.fft.rfftfreq(n, d=1.0 / SAMPLE_RATE)
    spec = np.fft.rfft(signal)
    mask = np.ones_like(freqs)

    if low_hz is not None:
        bw = max(low_hz * 0.35, 20.0)
        lo = low_hz - bw
        hi = low_hz + bw
        taper = np.clip((freqs - lo) / (hi - lo), 0.0, 1.0)
        mask *= 0.5 * (1.0 - np.cos(np.pi * taper))

    if high_hz is not None:
        bw = max(high_hz * 0.30, 80.0)
        lo = high_hz - bw
        hi = high_hz + bw
        taper = np.clip((hi - freqs) / (hi - lo), 0.0, 1.0)
        mask *= 0.5 * (1.0 - np.cos(np.pi * taper))

    return np.fft.irfft(spec * mask, n=n)


def build_tap(rng: np.random.Generator) -> np.ndarray:
    """Soft tactile warm wooden/glass click (~0.06s)."""
    dur = 0.062
    n = int(round(dur * SAMPLE_RATE))
    t = np.arange(n, dtype=np.float64) / SAMPLE_RATE

    # Warm damped body resonance with subtle upward woody pitch settle
    phase_body = 2.0 * np.pi * (460.0 * t + (110.0 / 60.0) * (1.0 - np.exp(-t * 60.0)))
    body = np.sin(phase_body) * np.exp(-t / 0.014)

    # Delicate glass overtone
    glass = 0.32 * np.sin(2.0 * np.pi * 1180.0 * t) * np.exp(-t / 0.0085)

    # Tiny band-limited wooden transient knock
    raw_noise = rng.standard_normal(n)
    knock = fft_band_limit(raw_noise, low_hz=300.0, high_hz=2100.0)
    knock *= 0.38 * np.exp(-t / 0.0032)

    mix = body + glass + knock
    return normalize_and_fade(mix, fade_in_s=0.0012, fade_out_s=0.016)


def build_move(rng: np.random.Generator) -> np.ndarray:
    """Gentle warm oak glide whoosh (~0.32s)."""
    dur = 0.32
    n = int(round(dur * SAMPLE_RATE))
    t = np.arange(n, dtype=np.float64) / SAMPLE_RATE
    u = t / dur

    # Generate warm pink/brown noise via 1/f^1.5 spectral shaping
    white = rng.standard_normal(n)
    freqs = np.fft.rfftfreq(n, d=1.0 / SAMPLE_RATE)
    pink_brown_slope = 1.0 / np.maximum(freqs, 35.0) ** 0.85
    colored = np.fft.irfft(np.fft.rfft(white) * pink_brown_slope, n=n)

    # Smooth spectral glide by crossfading low, mid, and airy bands
    low_band = fft_band_limit(colored, low_hz=70.0, high_hz=320.0)
    mid_band = fft_band_limit(colored, low_hz=180.0, high_hz=760.0)
    air_band = fft_band_limit(colored, low_hz=320.0, high_hz=1250.0)

    sweep = np.sin(np.pi * u)
    w_low = (1.0 - sweep) ** 1.3
    w_mid = np.sin(np.pi * u) ** 1.15
    w_air = (sweep ** 2.6) * 0.45

    whoosh = w_low * low_band + w_mid * mid_band + w_air * air_band
    whoosh /= max(float(np.max(np.abs(whoosh))), 1e-9)

    # Soft swell envelope (gentle lift, cushion settle)
    env = (np.sin(np.pi * u) ** 1.55) * (0.85 + 0.15 * np.sin(np.pi * (u ** 0.8)))

    # Very subtle warm oak friction resonance underneath
    oak_body = 0.12 * np.sin(2.0 * np.pi * (128.0 * t + 18.0 * np.sin(np.pi * u) * dur / np.pi))

    mix = (whoosh + oak_body) * env
    return normalize_and_fade(mix, fade_in_s=0.020, fade_out_s=0.045)


def build_pass() -> np.ndarray:
    """Airy warm major-9th marimba/glass harmonic chime (C5 + E5 + G5 + D6, 35ms stagger, ~0.55s)."""
    dur = 0.55
    n = int(round(dur * SAMPLE_RATE))
    t = np.arange(n, dtype=np.float64) / SAMPLE_RATE

    notes = [
        (0.000, 523.25, 1.00, 0.23),  # C5
        (0.035, 659.25, 0.86, 0.21),  # E5
        (0.070, 783.99, 0.80, 0.19),  # G5
        (0.105, 1174.66, 0.62, 0.22), # D6
    ]

    mix = np.zeros(n, dtype=np.float64)
    for onset_s, freq, gain, decay_s in notes:
        mask = t >= onset_s
        dt = t[mask] - onset_s

        # Soft rounded mallet attack
        attack_s = 0.0045
        attack = np.where(dt < attack_s, 0.5 * (1.0 - np.cos(np.pi * dt / attack_s)), 1.0)

        # Warm marimba fundamental + gentle glassy overtones
        fundamental = np.sin(2.0 * np.pi * freq * dt) * np.exp(-dt / decay_s)
        harmonic2 = 0.18 * np.sin(2.0 * np.pi * (freq * 2.0) * dt) * np.exp(-dt / (decay_s * 0.42))
        harmonic3 = 0.06 * np.sin(2.0 * np.pi * (freq * 3.0) * dt) * np.exp(-dt / (decay_s * 0.22))
        shimmer = 0.03 * np.sin(2.0 * np.pi * (freq * 4.0) * dt) * np.exp(-dt / (decay_s * 0.12))

        mix[mask] += gain * attack * (fundamental + harmonic2 + harmonic3 + shimmer)

    return normalize_and_fade(mix, fade_in_s=0.002, fade_out_s=0.045)


def build_blocked(rng: np.random.Generator) -> np.ndarray:
    """Gentle muted low double-thud (D3 -> C3 soft woody taps, 80ms apart, ~0.24s)."""
    dur = 0.24
    n = int(round(dur * SAMPLE_RATE))
    t = np.arange(n, dtype=np.float64) / SAMPLE_RATE

    hits = [
        (0.000, 146.83, 0.92),  # D3
        (0.080, 130.81, 1.00),  # C3
    ]

    mix = np.zeros(n, dtype=np.float64)
    for onset_s, freq, gain in hits:
        mask = t >= onset_s
        dt = t[mask] - onset_s

        attack_s = 0.0028
        attack = np.where(dt < attack_s, 0.5 * (1.0 - np.cos(np.pi * dt / attack_s)), 1.0)

        # Gentle downward pitch settle gives a soft muted wooden knock
        pitch_drop = 0.36 * freq
        phase = 2.0 * np.pi * (freq * dt + (pitch_drop / 52.0) * (1.0 - np.exp(-dt * 52.0)))
        thud = np.sin(phase) * np.exp(-dt / 0.038)
        wood_body = 0.22 * np.sin(2.0 * np.pi * (freq * 2.02) * dt) * np.exp(-dt / 0.018)

        noise = rng.standard_normal(dt.size)
        soft_knock = fft_band_limit(noise, low_hz=110.0, high_hz=680.0)
        soft_knock /= max(float(np.max(np.abs(soft_knock))), 1e-9)
        soft_knock *= 0.20 * np.exp(-dt / 0.0065)

        mix[mask] += gain * attack * (thud + wood_body + soft_knock)

    return normalize_and_fade(mix, fade_in_s=0.0015, fade_out_s=0.030)


def main() -> None:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    rng = np.random.default_rng(4207)

    assets = {
        "sfx_tap.wav": build_tap(rng),
        "sfx_move.wav": build_move(rng),
        "sfx_pass.wav": build_pass(),
        "sfx_blocked.wav": build_blocked(rng),
    }

    for name, samples in assets.items():
        path = OUT_DIR / name
        write_wav(path, samples)
        peak_db = 20.0 * np.log10(max(float(np.max(np.abs(samples))), 1e-12))
        dur_ms = (samples.size / SAMPLE_RATE) * 1000.0
        print(f"Wrote {path} ({path.stat().st_size} bytes, {dur_ms:.1f} ms, peak {peak_db:.2f} dBFS)")


if __name__ == "__main__":
    main()
