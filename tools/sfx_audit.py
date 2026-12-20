#!/usr/bin/env python3
"""Relative PCM audibility screen, not a calibrated hearing or SPL measurement."""
from pathlib import Path
import wave

import numpy as np

raw = Path(__file__).resolve().parents[1] / "app/src/main/res/raw"
names = "pickup_0 pickup_1 pickup_2 flip land blocked match shuffle undo hint tray_full win"
failed = []
print("cue           peak  weighted RMS  presence  >4kHz")
for name in names.split():
    with wave.open(str(raw / f"sfx_{name}.wav")) as w:
        if w.getparams()[:3] != (1, 2, 48000):
            raise ValueError(f"{name}: expected mono 16-bit 48 kHz PCM")
        x = np.frombuffer(w.readframes(w.getnframes()), "<i2") / 32768
    f = np.fft.rfftfreq(len(x), 1 / 48000)
    power = np.abs(np.fft.rfft(x) / len(x))**2 * 2
    # Approximate phone bass roll-off and reduced high-frequency sensitivity.
    weight_db = np.interp(f, [0, 250, 500, 800, 1600, 2200, 4000, 8000],
                          [-60, -24, -10, 0, 0, -3, -18, -40])
    rms = 10 * np.log10(np.sum(power * 10**(weight_db / 10)))
    presence = power[(f >= 800) & (f <= 2200)].sum() / power.sum()
    hiss = power[f > 4000].sum() / power.sum()
    peak = 20 * np.log10(np.max(np.abs(x)))
    ok = x[0] != 0 and -3 <= peak <= -0.5 and rms >= -21 and presence >= 0.50 and hiss < 0.025
    print(f"{name:12} {peak:5.1f} {rms:9.1f} dBFS {presence:8.1%} {hiss:7.2%}  {'PASS' if ok else 'FAIL'}")
    if not ok:
        failed.append(name)
if failed:
    raise SystemExit("Failed: " + ", ".join(failed))
