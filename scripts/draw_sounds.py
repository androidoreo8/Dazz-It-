"""Render the original Dazz Draw one-shots. Run with Python 3 from any directory."""
from math import exp, log10, pi, sin, tau
from pathlib import Path
from random import Random
from struct import pack
import wave

RATE = 22050
RAW = Path(__file__).resolve().parents[1] / "app/src/main/res/raw"
rng = Random(3189)


def sweep(t, hz, slope):
    return sin(tau * t * (hz + slope * t * .5))


def render(name, duration, voice, gain=.36):
    path = RAW / ("draw_" + name + ".wav")
    samples = []
    air = 0.
    for i in range(round(RATE * duration)):
        t = i / RATE
        air += .14 * (rng.uniform(-1, 1) - air)
        edge = min(1, t / .004, (duration - t) / .024)
        samples.append(voice(t, t / duration, air) * edge)
    scale = gain * 32767 / max(map(abs, samples))
    pcm = [round(x * scale) for x in samples]
    with wave.open(str(path), "wb") as wav:
        wav.setparams((1, 2, RATE, 0, "NONE", "NONE"))
        wav.writeframes(pack("<%dh" % len(pcm), *pcm))
    peak = 20 * log10(max(map(abs, pcm)) / 32767)
    assert peak <= -6
    print(name, round(peak, 2), "dBFS")
    return path.stat().st_size


def ring(t, layers):
    # Inharmonic modes of a gently struck metal label.
    return sum(sin(tau * hz * t) * exp(-t * decay) * weight
               for hz, decay, weight in [(428, 7, 1), (676, 6, .56), (913, 5, .36),
                                         (1072, 4, .27), (1491, 5, .16)][:layers])


total = render("entry", .74, lambda t, x, n:
               sin(pi * x) ** 2 * (.42 * sweep(t, 122, 370) + n) + ring(t, 2) * .34)
total += render("rise", .84, lambda t, x, n:
                x ** 1.6 * (n + .43 * sweep(t, 108, 570) + .23 * sweep(t, 109, 578)), .28)
total += render("tick", .065, lambda t, x, n: exp(-74 * t) * (n + sweep(t, 728, -3700)), .26)
total += render("hit", .32, lambda t, x, n:
                exp(-15 * t) * sweep(t, 163, -388) + exp(-34 * t) * (n + .42 * ring(t, 2)), .42)
total += render("flip", .16, lambda t, x, n:
                sin(pi * x) ** 2 * (n + .12 * sweep(t, 480, -1790)), .23)
for i, tier in enumerate(("ink", "blue", "violet", "gold")):
    total += render(tier, .36 + .18 * i, lambda t, x, n: ring(t, 2 + i), .29 + .035 * i)
assert total < 250000
print(total, "bytes")
