"""Offline Basic check: python tools/check_mixxit.py <directory with four *.fp16.onnx>.

Uses NumPy 2.x and onnxruntime 1.20.0 (one CPU thread). No audio or models
are saved. Reference: Best-Practice/spleeter-4stems-onnx, README at the
revision pinned by StemLibrary.kt. SDR here is 10 log10(signal/error power)
without fitting a scale, filter or delay. Synthetic probes are not MUSDB.
"""
import hashlib
import os
from pathlib import Path
import re
import sys

os.environ["OPENBLAS_NUM_THREADS"] = "1"
import numpy as np
import onnxruntime as ort

N, H, F, T = 4096, 1024, 1024, 512
PAD = N - H
SAMPLES = T * H - PAD
NAMES = ("vocals", "drums", "bass", "other")


def fixture():
    t = np.arange(SAMPLES) / 44100
    noise = np.random.default_rng(71).normal(size=len(t))
    phase = 2 * np.pi * 205 * t + 0.95 * np.sin(2 * np.pi * 5 * t)
    voice = sum(np.sin(k * phase) / k for k in range(1, 15))
    voice *= 0.09 * np.sin(np.pi * (t % 0.8) / 0.8) ** 2
    beat = t % 0.5
    kick = np.sin(2 * np.pi * (55 * beat - 3 * np.exp(-beat * 40)))
    drums = 0.29 * kick * np.exp(-beat * 18)
    drums += 0.08 * noise * np.exp(-(t % 0.25) * 75)
    bass = 0.13 * np.sin(2 * np.pi * 82 * t) * np.exp(-beat * 2)
    other = 0.045 * (np.cos(2 * np.pi * 659 * t) + np.cos(2 * np.pi * 392 * t))
    parts = np.array([voice, drums, bass, other])[:, None, :]
    stereo = parts * np.array([[1, 1], [1, 0.9], [1, 1], [0.4, 1]])[:, :, None]
    return np.rint(stereo * 32768) / 32768


# Only the pinned Basic graphs are accepted. Re-encode the relevant ONNX
# protobuf fields, verifying byte-for-byte parity with the Rust promotion.
CHILD = {
    "model": {7: "graph"},
    "graph": {1: "node", 5: "tensor", 11: "value", 12: "value", 13: "value"},
    "node": {5: "attr"}, "attr": {5: "tensor", 10: "tensor"},
    "value": {2: "type"}, "type": {1: "elem"},
}


def varint(x):
    return bytes([x]) if x < 128 else bytes([128 | (x & 127)]) + varint(x >> 7)


def fields(data):
    pos = 0

    def number():
        nonlocal pos
        x = 0
        for shift in range(0, 70, 7):
            b = data[pos]
            pos += 1
            x |= (b & 127) << shift
            if b < 128:
                return x
        raise ValueError("invalid varint")

    while pos < len(data):
        tag = number()
        wire = tag & 7
        if wire == 0:
            value = number()
        else:
            size = number() if wire == 2 else {1: 8, 5: 4}[wire]
            value = data[pos:pos + size]
            pos += size
        yield tag >> 3, wire, value


def promote(data, kind="model"):
    items = list(fields(data))
    half = kind == "tensor" and (2, 0, 10) in items
    cast = kind == "attr" and any(
        f == 1 and v in (b"to", b"dtype", b"output_dtype") for f, _, v in items
    )
    result = bytearray()
    for f, wire, v in items:
        result.extend(varint(8 * f + wire))
        child = CHILD.get(kind, {}).get(f)
        if child:
            v = promote(v, child)
        elif half and f == 9:
            v = np.frombuffer(v, "<f2").astype("<f4").tobytes()
        elif wire == 0:
            if v == 10 and ((half and f == 2) or (cast and f == 3) or (kind == "elem" and f == 1)):
                v = 1
            v = varint(v)
        if wire == 2:
            result.extend(varint(len(v)))
        result.extend(v)
    return bytes(result)


def analyze(x, rust):
    if rust:
        x = x.astype("f")
        w = np.sin(np.float32(np.pi) * np.arange(N, dtype="f") / N) ** 2
    else:
        w = np.hanning(N + 1)[:-1]
    frames = np.lib.stride_tricks.sliding_window_view(np.pad(x, ((0, 0), (PAD, PAD))), N, axis=1)
    spec = np.fft.rfft(frames[:, ::H] * w)
    mag = np.abs(spec[:, None, :, :F]).astype("<f4")
    return spec, w, np.ascontiguousarray(mag)


def infer(folder, inputs):
    library = Path(__file__).resolve().parents[1] / "app/src/main/java/app/dazzit/player/core/stems/StemLibrary.kt"
    pins = re.findall(r'StemGraph\("(\w+)", \d+, "([0-9a-f]{64})"', library.read_text())
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = opts.inter_op_num_threads = 1
    opts.enable_cpu_mem_arena = False
    opts.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    outputs = []
    for name in NAMES:
        raw = (folder / (name + ".fp16.onnx")).read_bytes()
        assert (name, hashlib.sha256(raw).hexdigest()) in pins
        promoted = promote(raw)
        assert (name, hashlib.sha256(promoted).hexdigest()) in pins
        del raw
        session = ort.InferenceSession(promoted, opts, providers=["CPUExecutionProvider"])
        del promoted
        assert session.get_modelmeta().custom_metadata_map["comment"] == name
        pair = [session.run(["y"], {"x": mag})[0] for mag in inputs]
        del session
        y = pair[1]
        assert np.isfinite(y).all()
        rel = np.divide(y, inputs[1], out=np.zeros_like(y), where=inputs[1] > 0)
        print(name, "peak", y.max(), "negative count", (y < 0).sum(),
              "min", y.min(), "min y/x", rel.min(), "max y/x", rel.max())
        outputs.append(pair)
    return np.array(outputs).transpose(1, 0, 2, 3, 4, 5)[:, :, :, 0]


def synthesize(spec, window, estimates, rust):
    power = estimates ** 2
    total = sum(power, 1e-10) if rust else sum(power) + 1e-10
    masks = (power + 2.5e-11) / total
    result = []
    for mask in masks[:3] if rust else masks:
        full = np.empty(spec.shape, dtype="f")
        full[..., :F] = mask
        full[..., F:] = mask.mean(axis=-1, keepdims=True)
        frames = np.fft.irfft(spec * full)
        out = np.zeros((2, SAMPLES + PAD * 2), dtype=frames.dtype)
        weights = np.zeros(out.shape[-1])
        for i in range(T):
            at = slice(i * H, i * H + N)
            out[:, at] += frames[:, i] * window
            weights[at] += window ** 2
        audio = out[:, PAD:-PAD] / (1.5 if rust else weights[PAD:-PAD])
        if rust:
            assert np.abs(audio).max() < 1
            audio = np.copysign(np.floor(np.abs(audio) * 32768 + 0.5), audio) / 32768
        result.append(audio)
    return masks, result


def db(ref, test):
    return round(float(10 * np.log10(np.mean(ref ** 2) / np.mean((ref - test) ** 2))), 3)


def main(folder):
    truth = fixture()
    mix = truth.sum(axis=0)
    assert np.abs(mix).max() < 1
    ref, port = [analyze(mix, rust) for rust in (False, True)]
    print("max input magnitude diff", np.max(np.abs(ref[2] - port[2])))
    estimates = infer(folder, [ref[2], port[2]])
    masks, waves = synthesize(*ref[:2], estimates[0], False)
    app_masks, app = synthesize(*port[:2], estimates[1], True)
    app.append(mix.astype("f") - sum(app))
    print("stem: peak graph diff, mask RMS diff, output SDR vs reference, SDR vs truth (reference/app)")
    for i, name in enumerate(NAMES):
        print(name, np.max(np.abs(estimates[0, i] - estimates[1, i])),
              np.sqrt(np.mean((masks[i] - app_masks[i]) ** 2)), db(waves[i], app[i]),
              db(truth[i], waves[i]), db(truth[i], app[i]))
    print("unity peak error", np.max(np.abs(sum(app) - mix)))
    assert np.max(np.abs(sum(app) - mix)) <= 1 / 32768


if __name__ == "__main__":
    main(Path(sys.argv[1]))
