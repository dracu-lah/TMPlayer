"""Original synthesised SFX for the Tamil reel (no licence needed): a two-note whistle, a riser and a sub boom.
Usage: python3 tools/styles/tamil_sfx.py   -> public/assets/sfx-styles/{whistle-synth,riser-synth,boom-synth}.wav (48 kHz mono)"""
import wave
import numpy as np

SR = 48000
OUT = "public/assets/sfx-styles/"
rng = np.random.default_rng(16)


def wr(name, x):
    x = np.clip(x / max(1e-9, np.abs(x).max()) * 0.9, -1, 1)
    with wave.open(OUT + name, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
        w.writeframes((x * 32767).astype(np.int16).tobytes())


def whistle():
    # finger whistle: two rising notes, vibrato on the tail, a little breath noise
    def note(f0, f1, dur, vib):
        n = int(SR * dur); t = np.arange(n) / SR
        f = f0 + (f1 - f0) * (t / dur) ** 0.7 + vib * np.sin(2 * np.pi * 6.2 * t) * np.clip(t / dur - 0.4, 0, 1)
        ph = 2 * np.pi * np.cumsum(f) / SR
        a = np.minimum(1, t / 0.03) * np.minimum(1, (dur - t) / 0.08)
        s = np.sin(ph) + 0.12 * np.sin(2 * ph)
        br = rng.standard_normal(n) * 0.05
        return (s + br) * a
    return np.concatenate([note(2300, 2900, 0.28, 0), np.zeros(int(SR * 0.04)), note(2800, 3500, 0.75, 45)])


def riser(dur=6.0):
    n = int(SR * dur); t = np.arange(n) / SR
    p = t / dur
    f = 180 + 2600 * p ** 2.2
    s = np.sin(2 * np.pi * np.cumsum(f) / SR) * 0.4
    nz = rng.standard_normal(n); k = np.exp(-np.arange(64) / 20); nz = np.convolve(nz, k, "same") * (0.15 + 0.85 * p)
    x = (s + nz) * p ** 1.6
    x[-int(SR * 0.04):] *= np.linspace(1, 0, int(SR * 0.04))
    return x


def boom():
    n = int(SR * 1.6); t = np.arange(n) / SR
    f = 42 + 90 * np.exp(-t * 9)
    x = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t * 2.6)
    x += rng.standard_normal(n) * np.exp(-t * 30) * 0.35
    x[:int(SR * 0.002)] *= np.linspace(0, 1, int(SR * 0.002))
    return x


wr("whistle-synth.wav", whistle()); wr("riser-synth.wav", riser()); wr("boom-synth.wav", boom())
print("ok")
