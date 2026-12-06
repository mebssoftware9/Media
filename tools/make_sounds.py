#!/usr/bin/env python3
"""
Via's sound effects, synthesised from nothing: no samples, no libraries but
numpy, and ffmpeg (libvorbis) to write the small OGG files the app plays.

    python3 tools/make_sounds.py            -> app/src/main/res/raw/sfx_*.ogg

Every tonal sound is built on A and E with no third (A, E, B): Level 01's
track sits in A minor with a dark edge, and open fifths and the ninth sit
well over it, minor or major. Hit sounds are short and bright so they read
over the music without masking it; the finale is a sub-heavy impact with a
pad and a long tail.

The app sets each sound's volume (Sfx.kt); here every file is peak-normalised.
"""
import os
import subprocess
import sys
import wave

import numpy as np

SR = 48000  # most phones mix at 48 kHz: no resampling on the way out
rng = np.random.default_rng(7)
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "raw")

# Notes (Hz), A minor / A Phrygian safe: roots, fifths and ninths.
A2, E3, A3, E4, A4, B4, E5, A5, B5, E6, A6, B6, E7, A7 = (
    110.0, 164.81, 220.0, 329.63, 440.0, 493.88, 659.26, 880.0, 987.77, 1318.51, 1760.0, 1975.53, 2637.02, 3520.0)


# ------------------------------------------------------------------ basics --

def n_of(dur):
    return int(round(dur * SR))


def silence(dur):
    return np.zeros(n_of(dur))


def env(n, attack=0.001, tau=0.1, hold=0.0):
    """Linear attack, optional hold, exponential decay with time constant tau."""
    t = np.arange(n) / SR
    a = np.clip(t / max(attack, 1e-5), 0, 1)
    d = np.exp(-np.maximum(t - attack - hold, 0) / tau)
    return a * d


def osc(freq, n, phase=0.0):
    """A sine at a fixed or moving frequency (array of n)."""
    f = np.full(n, float(freq)) if np.ndim(freq) == 0 else np.asarray(freq, float)
    return np.sin(2 * np.pi * np.cumsum(f) / SR + phase)


def sweep(f0, f1, n):
    u = np.linspace(0, 1, n)
    return f0 * (f1 / f0) ** u


def noise(n):
    return rng.standard_normal(n)


def band(x, lo=None, hi=None, order=2):
    """A gentle static band-pass in the frequency domain (padded: no wrap-around)."""
    n = len(x)
    X = np.fft.rfft(x, n + 8192)
    f = np.fft.rfftfreq(n + 8192, 1 / SR)
    m = np.ones_like(f)
    if lo:
        m *= 1 / (1 + (lo / np.maximum(f, 1e-3)) ** (2 * order))
    if hi:
        m *= 1 / (1 + (f / hi) ** (2 * order))
    return np.fft.irfft(X * m, n + 8192)[:n]


def svf(x, fc, q=1.4):
    """A state-variable band-pass whose centre moves (fc per sample)."""
    low = bp = 0.0
    qi = 1.0 / q
    out = np.empty(len(x))
    xs = x.tolist()
    fs = np.minimum(np.asarray(fc, float), SR / 7).tolist()
    for i in range(len(xs)):
        f = 2 * np.sin(np.pi * fs[i] / SR)
        hp = xs[i] - low - qi * bp
        bp += f * hp
        low += f * bp
        out[i] = bp
    return out


def bell(freq, n, tau=0.6, attack=0.002, bright=1.0):
    """Inharmonic partials, as a struck bar: the higher ones die first."""
    parts = [(1.0, 1.0, 1.0), (2.0, 0.32, 0.55), (2.76, 0.40 * bright, 0.38), (5.40, 0.16 * bright, 0.16), (8.93, 0.06 * bright, 0.08)]
    y = np.zeros(n)
    for ratio, amp, tk in parts:
        if freq * ratio > SR / 2.2:
            continue
        y += amp * osc(freq * ratio, n, rng.uniform(0, 6.28)) * env(n, attack, tau * tk)
    return y


def pad_voice(freq, n, attack=0.12, tau=1.3, detune_cents=4.0):
    """Two slightly detuned soft saws (three harmonics each): warm, wide."""
    y = np.zeros(n)
    for c in (-detune_cents, detune_cents):
        f = freq * 2 ** (c / 1200)
        y += osc(f, n, rng.uniform(0, 6.28)) + 0.32 * osc(2 * f, n) + 0.12 * osc(3 * f, n)
    return y * env(n, attack, tau) / 2.9


def thump(f0, f1, n, tau, drop=0.06):
    """A kick-like body: the pitch falls from f0 to f1 over `drop` seconds."""
    k = n_of(drop)
    f = np.concatenate([sweep(f0, f1, k), np.full(max(n - k, 0), f1)])[:n]
    return osc(f, n) * env(n, 0.0008, tau)


def click(n, lo=2500, hi=12000, tau=0.0012):
    return band(noise(n), lo, hi) * env(n, 0.0002, tau)


def place(dst, src, at):
    i = n_of(at)
    j = min(len(dst), i + len(src))
    dst[i:j] += src[: j - i]
    return dst


def reverb(x, rt=1.0, wet=0.25, predelay=0.014, tone=6000):
    """A synthetic room: decaying filtered noise as the impulse response."""
    n = n_of(rt)
    t = np.arange(n) / SR
    early = band(noise(n), 200, tone) * np.exp(-6.9 * t / (rt * 0.55))
    late = band(noise(n), 150, tone * 0.45) * np.exp(-6.9 * t / rt)
    ir = np.concatenate([np.zeros(n_of(predelay)), 0.6 * early + 0.8 * late])
    ir /= np.sqrt(np.sum(ir ** 2))
    N = len(x) + len(ir)
    y = np.fft.irfft(np.fft.rfft(x, N) * np.fft.rfft(ir, N), N)
    out = np.zeros(N)
    out[: len(x)] += x
    return out + wet * y


def finish(x, peak_db=-1.0, tail_db=-62.0):
    """Trim silence at the end, fade the last few ms, normalise the peak."""
    # Nothing below 30 Hz: no speaker plays it, and it would eat headroom.
    x = band(np.asarray(x, float), 30, None, order=3)
    p = np.max(np.abs(x)) or 1.0
    thr = p * 10 ** (tail_db / 20)
    idx = np.nonzero(np.abs(x) > thr)[0]
    end = (idx[-1] + n_of(0.01)) if len(idx) else len(x)
    x = x[: min(end, len(x))]
    f = min(len(x), n_of(0.008))
    x[-f:] *= np.linspace(1, 0, f)
    return x / np.max(np.abs(x)) * 10 ** (peak_db / 20)


# ------------------------------------------------------------------ sounds --
# Each returns a mono float array.

def hit(tone_a, tone_b, click_lo, click_hi, bright, body):
    n = n_of(0.22)
    y = 0.75 * bright * click(n, click_lo, click_hi)
    y += 0.42 * osc(tone_a, n) * env(n, 0.0005, 0.030)
    y += 0.20 * osc(tone_b, n) * env(n, 0.0005, 0.018)
    # The body a phone speaker can play: a short knock around 300-900 Hz.
    y += body * thump(330, 165, n, 0.016, 0.03)
    y += 0.35 * body * band(noise(n), 300, 900) * env(n, 0.0004, 0.010)
    return reverb(y, rt=0.32, wet=0.10, tone=7000)


def hit_perfect():
    return hit(E7, A7, 2600, 11000, 1.0, 0.55)


def hit_great():
    return hit(A6, E7, 1800, 9000, 0.8, 0.5)


def hit_good():
    return hit(E6, A6, 900, 5000, 0.6, 0.5)


def miss():
    n = n_of(0.30)
    y = 0.55 * thump(150, 58, n, 0.05, 0.12)
    y += 0.35 * band(noise(n), 60, 520) * env(n, 0.001, 0.028)
    # What a phone speaker plays of it: a muffled knock around 250-1100 Hz.
    y += 1.10 * band(noise(n), 250, 1100) * env(n, 0.001, 0.035)
    y += 0.30 * osc(sweep(440, 300, n), n) * env(n, 0.001, 0.030)
    # A little grit: the dull "nope" of a missed beat, never harsh. The drive
    # also gives the low thump harmonics a small speaker can reproduce.
    y = np.tanh(3.2 * y) / np.tanh(3.2)
    return reverb(y, rt=0.25, wet=0.08, tone=2500)


def hold_done():
    n = n_of(0.9)
    y = np.zeros(n)
    place(y, 0.55 * bell(E6, n_of(0.6), tau=0.22), 0.0)
    place(y, 0.60 * bell(A6, n_of(0.6), tau=0.26), 0.045)
    y += 0.4 * click(n, 4000, None, 0.001)
    return reverb(y, rt=0.7, wet=0.28)


def count():
    n = n_of(0.35)
    y = (osc(A5, n) + 0.25 * osc(3 * A5, n) + 0.08 * osc(5 * A5, n)) * env(n, 0.001, 0.05)
    y += 0.5 * click(n, 3000, None, 0.001)
    y += 0.35 * thump(220, 110, n, 0.02, 0.02)
    return reverb(y, rt=0.6, wet=0.2)


def go():
    n = n_of(1.2)
    y = 0.70 * (osc(A6, n) + 0.55 * osc(E7, n) + 0.2 * osc(2 * A6, n)) * env(n, 0.002, 0.10)
    y += 0.85 * thump(120, 52, n, 0.09, 0.07)
    y += 0.5 * click(n, 2500, None, 0.0015)
    # The air rushing out after the hit.
    k = n_of(0.45)
    w = svf(noise(k), sweep(1800, 9000, k), q=1.6) * env(k, 0.01, 0.12)
    place(y, 0.45 * w / (np.max(np.abs(w)) or 1), 0.0)
    return reverb(y, rt=1.0, wet=0.26)


def milestone():
    n = n_of(1.3)
    y = np.zeros(n)
    for i, f in enumerate((A6, B6, E7, A7)):
        place(y, (0.40 - 0.05 * i) * bell(f, n_of(0.7), tau=0.10, bright=0.6), 0.034 * i)
    y += 0.18 * band(noise(n), 5000, 12000) * env(n, 0.002, 0.10)
    return reverb(y, rt=1.0, wet=0.38)


def milestone_big():
    n = n_of(2.2)
    y = np.zeros(n)
    y += 0.9 * thump(110, 46, n, 0.16, 0.08)
    for f, a in ((A4, 0.30), (E5, 0.26), (A5, 0.24), (B5, 0.16), (E6, 0.14)):
        y += a * pad_voice(f, n, attack=0.004, tau=0.55)
    for i, f in enumerate((E6, A6, B6, E7, A7)):
        place(y, 0.22 * bell(f, n_of(0.8), tau=0.16, bright=0.7), 0.05 + 0.045 * i)
    k = n_of(0.7)
    w = svf(noise(k), sweep(600, 8000, k), q=1.8) * env(k, 0.02, 0.22)
    place(y, 0.40 * w / (np.max(np.abs(w)) or 1), 0.0)
    return reverb(y, rt=1.6, wet=0.32)


def finale():
    """Track complete: the impact, a wide open-fifth pad, sparks, a long room."""
    n = n_of(3.8)
    y = np.zeros(n)
    boom = thump(84, 36, n, 0.42, 0.85)
    # Driven, so its harmonics carry the impact on a phone's small speaker.
    y += 0.75 * np.tanh(2.6 * boom) / np.tanh(2.6)
    y += 0.70 * band(noise(n), 120, 900) * env(n, 0.001, 0.12)
    y += 0.70 * band(noise(n), 300, 6000) * env(n, 0.0005, 0.035)
    y += 0.16 * band(noise(n), 3500, 12000) * env(n, 0.002, 0.5)
    pad = np.zeros(n)
    for f, a in ((A2, 0.55), (E3, 0.45), (A3, 0.42), (E4, 0.34), (A4, 0.30), (B4, 0.20), (E5, 0.20), (A5, 0.12)):
        pad += a * pad_voice(f, n, attack=0.10, tau=1.35)
    y += 0.80 * band(pad, 60, 5200)
    for i in range(12):
        f = rng.choice([A6, B6, E7, A7])
        place(y, (0.20 - 0.012 * i) * bell(f, n_of(0.6), tau=0.09, bright=0.5), 0.08 + i * 0.09 + rng.uniform(0, 0.04))
    return reverb(y, rt=2.8, wet=0.34, tone=7000)


def full_combo():
    n = n_of(2.6)
    y = np.zeros(n)
    for i, f in enumerate((A5, E6, A6, B6, E7, A7)):
        place(y, (0.42 - 0.03 * i) * bell(f, n_of(1.4), tau=0.40, bright=0.9), 0.07 * i)
    y += 0.20 * (pad_voice(A4, n, 0.25, 1.0) + pad_voice(E5, n, 0.25, 1.0))
    return reverb(y, rt=1.9, wet=0.34)


def tick():
    n = n_of(0.06)
    y = 0.6 * click(n, 3200, 12000, 0.0008)
    y += 0.45 * osc(A7, n) * env(n, 0.0004, 0.006)
    return y


def star():
    n = n_of(2.2)
    y = 0.85 * bell(A6, n, tau=0.85, bright=1.0)
    y += 0.45 * thump(140, 70, n, 0.06, 0.05)
    y += 0.14 * band(noise(n), 6500, 13000) * env(n, 0.002, 0.14)
    return reverb(y, rt=1.6, wet=0.30)


def brass(freq, n, tau, attack=0.018):
    """Bright then mellow: higher harmonics die faster, like a brass stab."""
    y = np.zeros(n)
    for k in range(1, 9):
        if freq * k > SR / 2.3:
            break
        y += (1.0 / k) * osc(freq * k, n, rng.uniform(0, 6.28)) * env(n, attack, tau / k ** 0.6)
    return y


def record():
    n = n_of(3.0)
    y = np.zeros(n)
    chord = (A4, E5, A5, B5)
    for f in chord:
        place(y, 0.24 * brass(f, n_of(0.5), 0.10), 0.0)
        place(y, 0.26 * brass(f, n_of(2.4), 0.85), 0.17)
    place(y, 0.5 * thump(110, 55, n_of(0.5), 0.12, 0.06), 0.17)
    for i, f in enumerate((E6, A6, B6, E7, A7)):
        place(y, 0.16 * bell(f, n_of(0.9), tau=0.18, bright=0.6), 0.20 + 0.06 * i)
    return reverb(band(y, 70, 9000), rt=1.9, wet=0.30)


def level_up():
    n = n_of(2.2)
    y = np.zeros(n)
    k = n_of(0.32)
    s = osc(sweep(A4, A6, k), k) * np.linspace(0.15, 1, k) ** 1.5
    place(y, 0.5 * s, 0.0)
    place(y, 0.6 * bell(A6, n_of(1.6), tau=0.6), 0.32)
    place(y, 0.35 * bell(E7, n_of(1.6), tau=0.5), 0.36)
    return reverb(y, rt=1.5, wet=0.3)


def tap():
    n = n_of(0.07)
    y = 0.7 * click(n, 1600, 7000, 0.0015)
    y += 0.30 * osc(1250, n) * env(n, 0.0004, 0.009)
    return y


def play():
    """Into the level: air rising, then the floor drops."""
    n = n_of(2.0)
    y = np.zeros(n)
    k = n_of(0.55)
    w = svf(noise(k), sweep(260, 5200, k), q=1.7) * np.linspace(0, 1, k) ** 1.6
    w = w / (np.max(np.abs(w)) or 1)
    w[-n_of(0.04):] *= np.linspace(1, 0, n_of(0.04))
    place(y, 0.75 * w, 0.0)
    # The press itself, heard at once; the rush builds behind it.
    place(y, 0.5 * click(n_of(0.05), 1600, 9000, 0.0015) + 0.25 * osc(1250, n_of(0.05)) * env(n_of(0.05), 0.0004, 0.009), 0.0)
    place(y, 0.70 * np.tanh(2.0 * thump(105, 44, n_of(1.2), 0.26, 0.14)), 0.52)
    place(y, 0.60 * band(noise(n_of(0.4)), 150, 900) * env(n_of(0.4), 0.001, 0.08), 0.52)
    for f, a in ((A3, 0.3), (E4, 0.26), (A4, 0.2)):
        place(y, 1.5 * a * pad_voice(f, n_of(1.4), attack=0.01, tau=0.45), 0.52)
    return reverb(y, rt=1.5, wet=0.3)


# The landings' sounds (hit_perfect, hit_great, hit_good, hold_done) are gone
# from the game: they fought the song. sfx_miss is the orb's fall.
SOUNDS = {
    "sfx_miss": miss,
    "sfx_count": count, "sfx_go": go,
    "sfx_milestone": milestone, "sfx_milestone_big": milestone_big,
    "sfx_finale": finale, "sfx_full_combo": full_combo,
    "sfx_tick": tick, "sfx_star": star, "sfx_record": record, "sfx_level_up": level_up,
    "sfx_tap": tap, "sfx_play": play,
}


def write(name, x, out_dir, keep_wav=None):
    pcm = (np.clip(x, -1, 1) * 32767).astype("<i2")
    wav = os.path.join(keep_wav or out_dir, name + ".wav")
    with wave.open(wav, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())
    ogg = os.path.join(out_dir, name + ".ogg")
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", wav, "-c:a", "libvorbis", "-q:a", "6", ogg], check=True)
    if not keep_wav:
        os.remove(wav)
    return ogg


def main():
    out = os.path.abspath(OUT)
    os.makedirs(out, exist_ok=True)
    keep = sys.argv[1] if len(sys.argv) > 1 else None  # a folder to keep the WAVs in, to listen
    if keep:
        os.makedirs(keep, exist_ok=True)
    total = 0
    for name, make in SOUNDS.items():
        x = finish(make())
        path = write(name, x, out, keep)
        size = os.path.getsize(path)
        total += size
        print(f"{name:20s} {len(x) / SR:5.2f} s  {size / 1024:6.1f} KB")
    print(f"{len(SOUNDS)} sounds, {total / 1024:.0f} KB")


if __name__ == "__main__":
    main()
