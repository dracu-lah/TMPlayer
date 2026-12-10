"""Beat grid and energy map of a music file, numpy only (no aubio/librosa on this machine).

Usage: python3 tools/styles/beats.py <audio> [--json out.json] [--summary]
Onsets: spectral flux of a 2048/512 STFT at 22.05 kHz. Tempo: autocorrelation of the onset
envelope between 70 and 180 bpm. Beats: the comb phase with the most onset energy, then each
beat snapped to the strongest onset within 60 ms. Downbeat: the beat-in-4 phase with the most
low-band (< 150 Hz) energy. Energy: RMS and low-band RMS per 0.5 s in dBFS.
"""
import json
import subprocess
import sys

import numpy as np

SR = 22050
HOP = 512
N = 2048


def load(path: str) -> np.ndarray:
    raw = subprocess.run(
        ["ffmpeg", "-v", "error", "-i", path, "-ac", "1", "-ar", str(SR), "-f", "f32le", "-"],
        check=True, capture_output=True,
    ).stdout
    return np.frombuffer(raw, dtype=np.float32)


def analyse(path: str) -> dict:
    x = load(path)
    frames = 1 + (len(x) - N) // HOP
    idx = np.arange(N)[None, :] + HOP * np.arange(frames)[:, None]
    spec = np.abs(np.fft.rfft(x[idx] * np.hanning(N), axis=1))
    logs = np.log1p(10 * spec)
    flux = np.maximum(0, np.diff(logs, axis=0)).sum(axis=1)
    flux = np.concatenate([[0], flux])
    flux -= np.convolve(flux, np.ones(16) / 16, mode="same")
    flux = np.maximum(flux, 0)
    fps = SR / HOP

    ac = np.correlate(flux, flux, mode="full")[len(flux) - 1:]
    lags = np.arange(len(ac))
    bpm_of = 60 * fps / np.maximum(lags, 1)
    ok = (bpm_of >= 70) & (bpm_of <= 180)
    lag = int(lags[ok][np.argmax(ac[ok])])
    # refine to a fractional lag with a parabola
    a, b, c = ac[lag - 1], ac[lag], ac[lag + 1]
    frac = lag + 0.5 * (a - c) / (a - 2 * b + c) if (a - 2 * b + c) != 0 else lag
    period = frac
    bpm = 60 * fps / period

    best, phase = -1.0, 0
    for p in range(int(period)):
        pos = np.round(np.arange(p, len(flux), period)).astype(int)
        pos = pos[pos < len(flux)]
        s = flux[pos].sum()
        if s > best:
            best, phase = s, p
    grid = np.arange(phase, len(flux), period)
    win = int(0.06 * fps)
    beats = []
    for g in grid:
        g = int(round(g))
        lo, hi = max(0, g - win), min(len(flux), g + win + 1)
        beats.append((lo + int(np.argmax(flux[lo:hi]))) / fps if flux[lo:hi].max() > 0 else g / fps)

    low_bin = int(150 / (SR / N))
    low = spec[:, :low_bin].sum(axis=1)
    beat_low = [low[min(len(low) - 1, int(b * fps))] for b in beats]
    down = int(np.argmax([np.sum(beat_low[k::4]) for k in range(4)]))

    half = int(0.5 * SR)
    seg = len(x) // half
    rms = [20 * np.log10(np.sqrt(np.mean(x[i * half:(i + 1) * half] ** 2)) + 1e-9) for i in range(seg)]
    lowspec = (spec[:, :low_bin] ** 2).sum(axis=1)
    per = int(0.5 * fps)
    low_db = [10 * np.log10(lowspec[i * per:(i + 1) * per].mean() + 1e-9) for i in range(len(lowspec) // per)]
    onset_peaks = [i / fps for i in range(1, len(flux) - 1)
                   if flux[i] > flux[i - 1] and flux[i] >= flux[i + 1] and flux[i] > 3 * np.median(flux[flux > 0])]
    return {
        "file": path, "duration": len(x) / SR, "bpm": round(float(bpm), 2),
        "beats": [round(float(b), 3) for b in beats], "downbeat_phase": down,
        "bars": [round(float(b), 3) for b in beats[down::4]],
        "rms_db_per_half_s": [round(float(v), 1) for v in rms],
        "low_db_per_half_s": [round(float(v), 1) for v in low_db],
        "strong_onsets": [round(float(t), 3) for t in onset_peaks],
    }


def main() -> None:
    args = sys.argv[1:]
    res = analyse(args[0])
    if "--json" in args:
        with open(args[args.index("--json") + 1], "w") as fh:
            json.dump(res, fh)
    if "--summary" in args or "--json" not in args:
        rms = res["rms_db_per_half_s"]
        print(f'{res["file"]}: {res["duration"]:.1f} s, {res["bpm"]} bpm, first bars {res["bars"][:6]}')
        print("  rms/2s:", " ".join(f"{np.mean(rms[i:i + 4]):.0f}" for i in range(0, min(len(rms), 120), 4)))


if __name__ == "__main__":
    main()
