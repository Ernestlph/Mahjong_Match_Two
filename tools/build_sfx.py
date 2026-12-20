#!/usr/bin/env python3
"""Synthesises the game's sound effects as 48 kHz mono 16-bit PCM WAVs (the phone's native mixer
rate, so SoundPool never resamples) with zero leading silence.

Output: app/src/main/res/raw/sfx_*.wav       Run: python3 tools/build_sfx.py
"""
import os
import wave

import numpy as np

SR = 48_000
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "app", "src", "main", "res", "raw")


def t(dur):
    return np.arange(int(SR * dur)) / SR


def damped(freq, dur, decay, phase=0.0):
    x = t(dur)
    return np.sin(2 * np.pi * freq * x + phase) * np.exp(-x / decay)


def lowpass(x, cutoff):
    a = np.exp(-2 * np.pi * cutoff / SR)
    y = np.zeros_like(x)
    acc = 0.0
    for i, v in enumerate(x):
        acc = (1 - a) * v + a * acc
        y[i] = acc
    return y


def place(buf, x, at):
    i = int(at * SR)
    end = min(len(buf), i + len(x))
    buf[i:end] += x[: end - i]


def finish(x, peak_db=-3.0, fade_in=0.0004, fade_out=0.006, drive=0.0):
    """Trims leading silence, fades the ends and normalises the peak to [peak_db]. [drive] > 0
    adds gentle tanh saturation first, which lifts the body of a sound relative to its click so
    it reads louder on a small phone speaker without raising the peak."""
    x = np.asarray(x, dtype=np.float64)
    if drive > 0:
        x = np.tanh(drive * x / np.max(np.abs(x))) / np.tanh(drive)
    x = lowpass(lowpass(x, 4200), 4200)
    # zero leading silence: trim anything below -60 dB at the start
    nz = np.flatnonzero(np.abs(x) > 1e-3 * np.max(np.abs(x)))
    x = x[nz[0]:] if len(nz) else x
    fi = max(1, int(SR * fade_in))
    x[:fi] *= np.linspace(1 / fi, 1.0, fi) ** 0.5
    fo = max(1, int(SR * fade_out))
    x[-fo:] *= np.linspace(1.0, 0.0, fo)
    x = x / np.max(np.abs(x)) * 10 ** (peak_db / 20)
    return x


def save(name, x):
    os.makedirs(OUT, exist_ok=True)
    pcm = np.clip(np.round(x * 32767), -32768, 32767).astype("<i2")
    with wave.open(os.path.join(OUT, name + ".wav"), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())
    print(f"{name:16s} {len(x) / SR * 1000:6.0f} ms")


def clack(rng, pitch=1.0, dur=0.05, body=1.0):
    """Ivory/ceramic tile clack: a bright click, a couple of short ringing modes and a soft body."""
    n = int(SR * dur)
    x = t(dur)
    noise = rng.standard_normal(n) * np.exp(-x / 0.0022)
    click = lowpass(noise, 2900) * 0.42
    modes = sum(a * damped(f * pitch * rng.uniform(0.985, 1.015), dur, d)
                for f, a, d in ((1480, 0.48, 0.013), (2160, 0.28, 0.008), (3050, 0.16, 0.004)))
    return click + modes + damped(1070 * pitch, dur, 0.019) * body


def marimba(freq, dur, amp=1.0, decay=0.16):
    x = t(dur)
    env = (1 - np.exp(-x / 0.0015)) * np.exp(-x / decay)
    tone = np.sin(2 * np.pi * freq * x) + 0.24 * np.sin(2 * np.pi * freq * 2.01 * x) * np.exp(-x / (decay * 0.25)) \
        + 0.08 * np.sin(2 * np.pi * freq * 3.93 * x) * np.exp(-x / (decay * 0.08))
    return amp * env * tone


def bell(freq, dur, amp=1.0, decay=0.35):
    x = t(dur)
    env = (1 - np.exp(-x / 0.001)) * np.exp(-x / decay)
    return amp * env * (np.sin(2 * np.pi * freq * x) + 0.29 * np.sin(2 * np.pi * freq * 1.52 * x) * np.exp(-x / (decay * 0.5))
                        + 0.12 * np.sin(2 * np.pi * freq * 2.76 * x) * np.exp(-x / (decay * 0.25)))


def wood(rng, freq, dur):
    x = t(dur)
    tick = lowpass(rng.standard_normal(len(x)), 2400) * np.exp(-x / 0.0025)
    return tick + damped(freq, dur, 0.022) + 0.5 * damped(freq * 1.86, dur, 0.012)


def main():
    rng = np.random.default_rng(1931)
    for i, p in enumerate((1.0, 0.93, 1.08)):
        save(f"sfx_pickup_{i}", finish(clack(rng, p, 0.06), -1.0, drive=1.8))

    buf = np.zeros(int(SR * 0.075))
    place(buf, clack(rng, 1.26, 0.05) * 0.65, 0)
    place(buf, clack(rng, 1.12, 0.045), 0.030)
    save("sfx_flip", finish(buf, -1.5, fade_out=0.008, drive=1.8))

    land = wood(rng, 995, 0.075) + clack(rng, 1.06, 0.075) * 0.35
    save("sfx_land", finish(land, -1.5, fade_out=0.01, drive=1.6))

    buf = np.zeros(int(SR * 0.17))
    place(buf, wood(rng, 900, 0.09), 0)
    place(buf, wood(rng, 780, 0.09) * 0.9, 0.08)
    save("sfx_blocked", finish(buf, -1.5, drive=1.7))

    # Double strike followed by a major chord. Leave headroom for the streak pitch rise.
    buf = np.zeros(int(SR * 0.40))
    place(buf, clack(rng, 0.92), 0)
    place(buf, clack(rng, 1.04), 0.006)
    for fr, a in ((880, 1.0), (1108.73, 0.72), (1318.5, 0.6)):
        place(buf, marimba(fr, 0.37, a, 0.15), 0.012)
    place(buf, bell(1760, 0.34, 0.42, 0.12), 0.018)
    save("sfx_match", finish(buf, -0.8, fade_out=0.04, drive=2.2))

    # shuffle: a rich ~480 ms cascade of tiles clattering over each other
    buf = np.zeros(int(SR * 0.48))
    times = np.sort(np.concatenate([[0.0, 0.012], rng.uniform(0.01, 0.40, 26)]))
    for k, at in enumerate(times):
        amp = 1.0 * (1 - 0.45 * k / len(times)) * rng.uniform(0.55, 1.0)
        place(buf, clack(rng, rng.uniform(0.8, 1.25), 0.05, 1.1) * amp, at)
    save("sfx_shuffle", finish(buf, -1.5, fade_out=0.04, drive=2.2))

    undo = marimba(1318.51, 0.30, 1, 0.062)
    place(undo, marimba(880, 0.185, 1, 0.085), 0.115)
    save("sfx_undo", finish(undo, -1.2, fade_out=0.026, drive=1.7))

    hint = bell(1174.66, 0.24, 0.9, 0.10)
    place(hint, bell(1760, 0.18, 0.8, 0.08), 0.06)
    save("sfx_hint", finish(hint, -1.5, fade_out=0.02, drive=1.5))

    buf = np.zeros(int(SR * 0.44))
    for k, freq in enumerate((880, 1174.66, 880)):
        place(buf, marimba(freq, 0.44, 1, 0.072), k * 0.13)
    save("sfx_tray_full", finish(buf, -1.2, fade_out=0.03, drive=1.6))

    # win: a bright, joyful ~2 s pentatonic fanfare with a sustained chord and bells
    buf = np.zeros(int(SR * 2.0))
    notes = (880, 1046.5, 1174.66, 1318.5, 1568, 1318.5, 1568, 1760)
    for k, fr in enumerate(notes):
        place(buf, marimba(fr, 0.5, 0.8, 0.18), 0.07 * k)
        place(buf, clack(rng, 1.0 + 0.04 * k, 0.03, 0.4) * 0.12, 0.07 * k)
    end = 0.07 * len(notes) + 0.05
    for fr, a in ((1046.5, 0.8), (1318.5, 0.7), (1568, 0.7), (784, 0.5)):
        place(buf, marimba(fr, 2.0 - end, a, 0.5), end)
        place(buf, marimba(fr, 2.0 - end - 0.12, a * 0.45, 0.4), end + 0.12)
    place(buf, bell(2093.0, 1.2, 0.45, 0.45), end + 0.02)
    place(buf, bell(1760, 1.0, 0.35, 0.35), end + 0.12)
    place(buf, bell(1568, 0.8, 0.25, 0.3), end + 0.22)
    save("sfx_win", finish(buf, -0.8, fade_out=0.3, drive=1.8))


if __name__ == "__main__":
    main()
