"""Render the original Dazz Draw sounds. Needs Python 3, numpy and ffmpeg. Everything is synthesised here."""
import subprocess
import tempfile
import wave
from pathlib import Path

import numpy as np

RATE = 44100
RAW = Path(__file__).resolve().parents[1] / "app/src/main/res/raw"
rng = np.random.default_rng(3189)
# D major pentatonic, so any two notes sit well together.
NOTE = {"D3": 146.83, "A3": 220.0, "D4": 293.66, "E4": 329.63, "F#4": 369.99, "A4": 440.0, "B4": 493.88,
        "D5": 587.33, "E5": 659.26, "F#5": 739.99, "A5": 880.0, "B5": 987.77, "D6": 1174.66, "F#6": 1479.98, "A6": 1760.0}


def clock(seconds):
    return np.arange(round(RATE * seconds)) / RATE


def tone(hz):
    """Sine whose pitch may change over time."""
    return np.sin(2 * np.pi * np.cumsum(hz) / RATE)


def band(x, low, high):
    """Zero phase band limit for a whole clip."""
    f = np.fft.rfftfreq(len(x), 1 / RATE)
    gate = 1 / (1 + (low / np.maximum(f, 1)) ** 4) / (1 + (f / high) ** 4)
    return np.fft.irfft(np.fft.rfft(x) * gate, len(x))


def swept_noise(t, centre, width=.5):
    """Noise carried on a moving centre, for air and vinyl movement."""
    slow = band(rng.standard_normal(len(t)), 20, 900) * 6
    other = band(rng.standard_normal(len(t)), 20, 900) * 6
    phase = 2 * np.pi * np.cumsum(centre) / RATE
    return (slow * np.cos(phase) + other * np.sin(phase)) * width


def bell(t, hz, decay=3.2, bright=1.):
    """A glass bell: inharmonic partials, the high ones fading first."""
    out = np.zeros(len(t))
    for ratio, weight, speed in ((1, 1, 1), (2.01, .5, 1.5), (2.76, .3, 2.2), (4.07, .2 * bright, 3.1), (5.43, .12 * bright, 4.2)):
        if hz * ratio < 15000:
            out += weight * np.sin(2 * np.pi * hz * ratio * t) * np.exp(-t * decay * speed)
    return out * np.minimum(1, t / .002)


def place(out, clip, at):
    start = round(at * RATE)
    n = min(len(clip), len(out) - start)
    if n > 0:
        out[start:start + n] += clip[:n]


def room(x, size=.9, wet=.28):
    """Small diffuse hall, different on each side."""
    n = round(RATE * size)
    sides = []
    for _ in range(2):
        tail = rng.standard_normal(n) * np.exp(-np.arange(n) / RATE * 6.2 / size)
        tail = band(tail, 240, 6200)
        tail /= np.sqrt(np.sum(tail ** 2))
        m = len(x) + n
        wetted = np.fft.irfft(np.fft.rfft(x, m) * np.fft.rfft(tail, m), m)[:len(x)]
        sides.append(x + wet * wetted)
    return np.stack(sides, 1)


def save(name, x, peak):
    """Peak is in dBFS. Every clip ends at silence."""
    stereo = x if x.ndim == 2 else np.stack((x, x), 1)
    fade = round(RATE * .02)
    stereo[-fade:] *= np.linspace(1, 0, fade)[:, None]
    stereo = np.tanh(stereo / np.max(np.abs(stereo)) * 1.25)
    stereo *= 10 ** (peak / 20) / np.max(np.abs(stereo))
    with tempfile.TemporaryDirectory() as folder:
        source = Path(folder) / "clip.wav"
        with wave.open(str(source), "wb") as out:
            out.setparams((2, 2, RATE, 0, "NONE", "NONE"))
            out.writeframes((stereo * 32767).astype("<i2").tobytes())
        path = RAW / f"draw_{name}.ogg"
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", str(source), "-map_metadata", "-1", "-fflags", "+bitexact",
                        "-flags:a", "+bitexact", "-c:a", "libvorbis", "-q:a", "3", str(path)], check=True)
    print(f"{name:8} {len(stereo) / RATE:5.2f} s  {path.stat().st_size:6} bytes")
    return path.stat().st_size


def entry():
    t = clock(1.5)
    x = t / 1.5
    air = swept_noise(t, 320 + 2600 * x ** 2) * np.sin(np.pi * np.minimum(1, x * 1.15)) ** 2 * .5
    pad = sum(tone(np.full(len(t), NOTE[n])) for n in ("D3", "A3", "D4")) * np.sin(np.pi * x) ** 2 * .2
    out = air + pad
    for i, n in enumerate(("D5", "A5", "D6")):
        place(out, bell(clock(.8), NOTE[n], 4) * .16, .62 + i * .09)
    return room(out, 1.1, .4)


def tick():
    t = clock(.12)
    return bell(t, 1900, 60, .4) * .5 + tone(210 + 700 * np.exp(-t * 90)) * np.exp(-t * 48) + band(rng.standard_normal(len(t)), 1800, 9000) * np.exp(-t * 190)


def rise(seconds, level):
    """Runs from the release to just before the cover lands, so picture and sound cannot drift apart."""
    t = clock(seconds)
    x = t / seconds
    swell = x ** 1.7
    air = swept_noise(t, 260 + (2200 + 900 * level) * x ** 2.4) * swell * .55
    low = NOTE["D3"] / 2
    climb = 2 ** (x ** 2 * (1 + .25 * level))
    pulse = .62 + .38 * np.sin(2 * np.pi * np.cumsum(3.2 + (7 + 3 * level) * x ** 2) / RATE)
    body = (tone(low * 2 * climb) + .6 * tone(low * 3 * climb * 1.003) + .35 * tone(low * 4 * climb * .997)) * swell * pulse * .5
    sub = tone(np.full(len(t), low)) * np.minimum(1, t * 3) * .28
    out = air + body + sub
    for i in range(level * 2 + 1):  # Heartbeats, closer together towards the end.
        at = seconds * (1 - .74 * (1 - (i + 1) / (level * 2 + 2)) ** 1.25) - .2
        h = clock(.3)
        place(out, tone(48 + 62 * np.exp(-h * 32)) * np.exp(-h * 13) * .85, at)
        place(out, tone(46 + 50 * np.exp(-h * 32)) * np.exp(-h * 15) * .5, at + .14)
    if level > 1:
        for i in range(7 * level):
            place(out, bell(clock(.5), NOTE[("A5", "D6", "B5", "F#6", "E5", "A6")[i % 6]], 7) * .05 * (i + 2) / 7,
                  seconds * (.45 + .5 * i / (7 * level)))
    gap = round(RATE * .09)  # One breath of silence before the cover lands.
    out[-gap:] *= np.linspace(1, 0, gap) ** 2
    return room(out, .7, .2)


def chime(names, step, seconds, decay, sparkle=0):
    out = np.zeros(round(RATE * seconds))
    for i, n in enumerate(names):
        place(out, bell(clock(seconds), NOTE[n], decay) * (.9 if i == len(names) - 1 else .62), i * step)
    for i in range(sparkle):
        place(out, bell(clock(.6), NOTE[("D6", "F#6", "A6", "B5")[i % 4]], 8) * .13 * (1 - i / sparkle / 1.4),
              len(names) * step + i * .055)
    return room(out, 1.3, .34)


def hit(level):
    seconds = .9 + .45 * level
    t = clock(seconds)
    boom = tone(44 + 120 * np.exp(-t * 26)) * np.exp(-t * (6.5 - level)) * 1.1
    slap = band(rng.standard_normal(len(t)), 300, 8500) * np.exp(-t * 42) * 1.3
    wash = band(rng.standard_normal(len(t)), 3200, 12000) * np.exp(-t * (7 - 1.5 * level)) * (.1 + .12 * level)
    out = boom + slap + wash
    if level:
        glow = np.minimum(1, t * 9) * np.exp(-t * 1.9)
        out += sum(tone(NOTE[n] * (1 + .0016 * np.sin(2 * np.pi * 5 * t + i))) for i, n in
                   enumerate(("D4", "F#4", "A4", "D5", "F#5"))) * glow * .09 * level
    return room(out, 1.2, .3)


def card():
    t = clock(.5)
    snap = swept_noise(t, 900 + 2400 * np.minimum(1, t * 9)) * np.sin(np.pi * np.minimum(1, t / .13)) ** 2 * .5
    return room(snap + bell(t, NOTE["D5"], 7, .5) * .55, .5, .22)


def flip():
    t = clock(.3)
    return room(swept_noise(t, 700 + 3600 * t / .3) * np.sin(np.pi * t / .3) ** 2, .4, .25)


def deal():
    out = np.zeros(round(RATE * 1.35))
    for i, n in enumerate(("D4", "E4", "F#4", "A4", "B4", "D5", "E5", "F#5", "A5", "D6")):
        place(out, bell(clock(.5), NOTE[n], 9, .5) * .4, i * .055)
        f = clock(.07)
        place(out, band(rng.standard_normal(len(f)), 1500, 8000) * np.exp(-f * 70) * .5, i * .055)
    return room(out, .8, .25)


def leave():
    t = clock(.5)
    x = t / .5
    return room(swept_noise(t, 2400 - 2100 * x) * np.sin(np.pi * x ** .6) ** 2 * .6 + tone(300 - 170 * x) * (1 - x) ** 2 * .16, .4, .25)


jobs = [("entry", entry(), -8), ("tick", tick(), -10), ("flip", flip(), -13), ("card", card(), -9), ("deal", deal(), -9),
        ("close", leave(), -13), ("ink", chime(("A4", "D5"), .06, .9, 5), -11), ("blue", chime(("D5", "A5"), .075, 1.2, 4), -9),
        ("violet", chime(("D5", "F#5", "B5"), .075, 1.6, 3.4, 4), -8),
        ("gold", chime(("D5", "F#5", "A5", "D6"), .08, 2.3, 2.5, 12), -6.5), ("hit", hit(0), -7), ("slam", hit(2), -5)]
# Lengths follow the hit times in DrawReveal.kt, less the 105 ms the riser waits for the last detent.
jobs += [(f"rise_{i}", rise(ms / 1000, i), -9) for i, ms in enumerate((2235, 2635, 3335, 4335))]
total = sum(save(*job) for job in jobs)
assert total < 420_000
print(total, "bytes")
