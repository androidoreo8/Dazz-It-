"""Offline Basic check & RSS profiler:
  python tools/check_mixxit.py <directory with four *.fp16.onnx>
  python tools/check_mixxit.py <directory with four *.fp16.onnx> --profile

Uses NumPy and onnxruntime 1.20.0. No audio or models are saved in git.
Reference: Best-Practice/spleeter-4stems-onnx, README at the revision pinned by
StemLibrary.kt. SDR here is 10 log10(signal/error power) without fitting a
scale, filter or delay. Synthetic probes are not MUSDB.
"""
import gc
import hashlib
import json
import os
from pathlib import Path
import re
import resource
import struct
import subprocess
import sys
import tempfile
import time

os.environ.setdefault("OPENBLAS_NUM_THREADS", "1")
import numpy as np
import onnxruntime as ort

N, H, F, T = 4096, 1024, 1024, 512
PAD = N - H
SAMPLES = T * H - PAD
NAMES = ("vocals", "drums", "bass", "other")
BASIC_REVISION = "486643021f18a4d057d282fff1d11b89a30e9887"
BASIC_URL = f"https://huggingface.co/Best-Practice/spleeter-4stems-onnx/resolve/{BASIC_REVISION}"


def fixture(gain=1.0, seed=71):
    t = np.arange(SAMPLES) / 44100
    noise = np.random.default_rng(seed).normal(size=len(t))
    phase = 2 * np.pi * 205 * t + 0.95 * np.sin(2 * np.pi * 5 * t)
    voice = sum(np.sin(k * phase) / k for k in range(1, 15))
    voice *= 0.09 * np.sin(np.pi * (t % 0.8) / 0.8) ** 2
    beat = t % 0.5
    kick = np.sin(2 * np.pi * (55 * beat - 3 * np.exp(-beat * 40)))
    drums = 0.29 * kick * np.exp(-beat * 18)
    drums += 0.08 * noise * np.exp(-(t % 0.25) * 75)
    bass = 0.13 * np.sin(2 * np.pi * 82 * t) * np.exp(-beat * 2)
    other = 0.045 * (np.cos(2 * np.pi * 659 * t) + np.cos(2 * np.pi * 392 * t))
    parts = np.array([voice, drums, bass, other])[:, None, :] * gain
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


def inspect_graph(data):
    """Return op summary, initializer bytes, and tail nodes of an ONNX ModelProto."""
    graph = next(v for f, _, v in fields(data) if f == 7)
    nodes = []
    op_counts = {}
    init_bytes = 0
    for f, _, v in fields(graph):
        if f == 1:
            ins, outs, op, attrs = [], [], "", {}
            for nf, nw, nv in fields(v):
                if nf == 1:
                    ins.append(nv.decode("utf-8", "replace"))
                elif nf == 2:
                    outs.append(nv.decode("utf-8", "replace"))
                elif nf == 4:
                    op = nv.decode("utf-8", "replace")
                elif nf == 5:
                    aname, aval = "", None
                    for af, aw, av in fields(nv):
                        if af == 1:
                            aname = av.decode("utf-8", "replace")
                        elif af == 2:
                            aval = round(struct.unpack("<f", av)[0], 6)
                        elif af == 3:
                            aval = av
                    if aname and aval is not None:
                        attrs[aname] = aval
            op_counts[op] = op_counts.get(op, 0) + 1
            nodes.append({"op": op, "in": ins, "out": outs, "attrs": attrs})
        elif f == 5:
            for tf, _, tv in fields(v):
                if tf == 9:
                    init_bytes += len(tv)
    return {"node_count": len(nodes), "init_bytes": init_bytes, "ops": op_counts, "tail": nodes[-10:]}


def pinned_hashes():
    library = Path(__file__).resolve().parents[1] / "app/src/main/java/app/dazzit/player/core/stems/StemLibrary.kt"
    return re.findall(r'StemGraph\("(\w+)", \d+, "([0-9a-f]{64})"', library.read_text())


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


def neg_stats(label, y, x):
    y = np.asarray(y)
    fin = np.isfinite(y)
    neg = fin & (y < 0)
    total_e = float(np.sum(np.square(y[fin], dtype=np.float64)))
    neg_e = float(np.sum(np.square(y[neg], dtype=np.float64)))
    e_pct = 100.0 * neg_e / total_e if total_e > 0 else 0.0
    rel = np.divide(y, x, out=np.zeros_like(y, dtype=np.float32), where=fin & (x > 0))
    print(
        f"  [{label}] finite={fin.all()} (nonfin={(~fin).sum()}) "
        f"peak={float(np.nanmax(y)):.4f} neg_count={int(neg.sum())} ({100*neg.mean():.2f}%) "
        f"neg_energy={e_pct:.4f}% min={float(np.nanmin(y)):.6f} "
        f"min_y/x={float(np.nanmin(rel)):.4f} max_y/x={float(np.nanmax(rel)):.4f}"
    )


def infer(folder, inputs, check_fp16=True):
    pins = pinned_hashes()
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = opts.inter_op_num_threads = 1
    opts.enable_cpu_mem_arena = False
    opts.enable_mem_pattern = False
    opts.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    outputs = []
    for name in NAMES:
        raw = (folder / (name + ".fp16.onnx")).read_bytes()
        assert (name, hashlib.sha256(raw).hexdigest()) in pins, f"fp16 pin mismatch: {name}"
        promoted = promote(raw)
        assert (name, hashlib.sha256(promoted).hexdigest()) in pins, f"fp32 pin mismatch: {name}"
        info = inspect_graph(promoted)
        print(f"graph({name}): nodes={info['node_count']} init_mb={info['init_bytes']/1e6:.2f} tail={[n['op'] for n in info['tail'][-5:]]}")
        if name == "vocals":
            print(f"  ops={info['ops']}")
            for n in info["tail"]:
                print(f"    {n['op']:18s} attrs={n['attrs']} out={n['out']}")
        del raw
        session = ort.InferenceSession(promoted, opts, providers=["CPUExecutionProvider"])
        if name == "vocals":
            print("  inputs:", [(i.name, i.shape, i.type) for i in session.get_inputs()])
            print("  outputs:", [(o.name, o.shape, o.type) for o in session.get_outputs()])
        del promoted
        assert session.get_modelmeta().custom_metadata_map["comment"] == name
        pair = [session.run(["y"], {"x": mag})[0] for mag in inputs]
        # Probe silence, tiny values and loud spikes on every graph to verify sign.
        for label, probe in [
            ("zero", np.zeros_like(inputs[1])),
            ("tiny", np.full_like(inputs[1], 1e-6)),
            ("spike", np.full_like(inputs[1], 100.0)),
        ]:
            yp = session.run(["y"], {"x": probe})[0]
            neg = int((yp < 0).sum())
            if neg or not np.isfinite(yp).all():
                print(f"  [{name}/{label}] neg={neg} min={float(np.nanmin(yp)):.6e} finite={bool(np.isfinite(yp).all())}")
        del session
        gc.collect()
        neg_stats(f"{name}/fp32-ref", pair[0], inputs[0])
        neg_stats(f"{name}/fp32-rust", pair[1], inputs[1])
        assert np.isfinite(pair[1]).all(), f"non-finite output for {name}"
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
    err = float(np.mean((ref - test) ** 2))
    if err == 0.0:
        return float("inf")
    return round(float(10 * np.log10(np.mean(ref ** 2) / err)), 3)


def check_sound(folder):
    print(f"onnxruntime {ort.__version__}, numpy {np.__version__}")
    truth = fixture()
    mix = truth.sum(axis=0)
    assert np.abs(mix).max() < 1
    ref, port = [analyze(mix, rust) for rust in (False, True)]
    print("max input magnitude diff:", float(np.max(np.abs(ref[2] - port[2]))))
    estimates = infer(folder, [ref[2], port[2]], check_fp16=True)
    masks, waves = synthesize(*ref[:2], estimates[0], False)
    app_masks, app = synthesize(*port[:2], estimates[1], True)
    app.append(mix.astype("f") - sum(app))
    print("stem: peak_graph_diff, mask_rms_diff, sdr_vs_ref_db, sdr_vs_truth_ref_db, sdr_vs_truth_app_db")
    for i, name in enumerate(NAMES):
        gdiff = float(np.max(np.abs(estimates[0, i] - estimates[1, i])))
        mrms = float(np.sqrt(np.mean((masks[i] - app_masks[i]) ** 2)))
        sdr_ref = db(waves[i], app[i])
        print(f"  {name:7s} {gdiff:.3e}  {mrms:.3e}  {sdr_ref:7.3f}  {db(truth[i], waves[i]):7.3f}  {db(truth[i], app[i]):7.3f}")
        assert sdr_ref > 60.0, f"{name} SDR vs reference too low: {sdr_ref}"
    unity_err = float(np.max(np.abs(sum(app) - mix)))
    print("unity peak error:", unity_err, f"(<= 1/32768 = {1/32768:.6e})")
    assert unity_err <= 1 / 32768

    # Also test shape flexibility & near-full-scale probe on vocals only.
    raw = (folder / "vocals.fp16.onnx").read_bytes()
    promoted = promote(raw)
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = opts.inter_op_num_threads = 1
    opts.enable_cpu_mem_arena = False
    opts.enable_mem_pattern = False
    s = ort.InferenceSession(promoted, opts, providers=["CPUExecutionProvider"])
    loud_mix = fixture(gain=1.5).sum(axis=0)
    loud_mag = analyze(loud_mix, True)[2]
    y_loud = s.run(["y"], {"x": loud_mag})[0]
    neg_stats("vocals/loud-1.5x", y_loud, loud_mag)
    print("dynamic-shape probes:")
    for label, shape in [
        ("batch=1 (1,1,512,1024)", (1, 1, 512, 1024)),
        ("T=256 (2,1,256,1024)", (2, 1, 256, 1024)),
        ("split=2 (2,2,512,1024)", (2, 2, 512, 1024)),
    ]:
        try:
            out = s.run(["y"], {"x": np.zeros(shape, dtype=np.float32)})[0]
            print(f"  {label}: OK -> {out.shape}")
        except Exception as exc:
            print(f"  {label}: REJECTED ({type(exc).__name__}: {str(exc).splitlines()[0][:120]})")


def vm_hwm_mb():
    try:
        for line in Path("/proc/self/status").read_text().splitlines():
            if line.startswith("VmHWM:"):
                return int(line.split()[1]) / 1024.0
    except OSError:
        pass
    return resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024.0


def vm_rss_mb():
    try:
        for line in Path("/proc/self/status").read_text().splitlines():
            if line.startswith("VmRSS:"):
                return int(line.split()[1]) / 1024.0
    except OSError:
        pass
    return 0.0


def run_bench(folder, mode):
    """Run one isolated memory/speed configuration in its own process."""
    cfg = {
        "baseline": dict(threads=2, arena=False, pattern=True, opt="BASIC", src="bytes", stems=NAMES, hold_all=True, mmap_direct=False, batch=2),
        "no_pattern": dict(threads=2, arena=False, pattern=False, opt="BASIC", src="bytes", stems=NAMES, hold_all=True, mmap_direct=False, batch=2),
        "t1_no_pattern": dict(threads=1, arena=False, pattern=False, opt="BASIC", src="bytes", stems=NAMES, hold_all=False, mmap_direct=False, batch=2),
        "t1_opt_none": dict(threads=1, arena=False, pattern=False, opt="DISABLE", src="bytes", stems=NAMES, hold_all=False, mmap_direct=False, batch=2),
        "t1_opt_ext": dict(threads=1, arena=False, pattern=False, opt="EXTENDED", src="bytes", stems=NAMES, hold_all=False, mmap_direct=False, batch=2),
        "t1_opt_all": dict(threads=1, arena=False, pattern=False, opt="ALL", src="bytes", stems=NAMES, hold_all=False, mmap_direct=False, batch=2),
        "t1_path": dict(threads=1, arena=False, pattern=False, opt="BASIC", src="path", stems=NAMES, hold_all=False, mmap_direct=False, batch=2),
        "t1_path_all": dict(threads=1, arena=False, pattern=False, opt="ALL", src="path", stems=NAMES, hold_all=False, mmap_direct=False, batch=2),
        "t1_path_none": dict(threads=1, arena=False, pattern=False, opt="DISABLE", src="path", stems=NAMES, hold_all=False, mmap_direct=False, batch=2),
        "t2_path_all": dict(threads=2, arena=False, pattern=False, opt="ALL", src="path", stems=NAMES, hold_all=False, mmap_direct=False, batch=2),
        "t1_path_direct": dict(threads=1, arena=False, pattern=False, opt="BASIC", src="path", stems=NAMES, hold_all=False, mmap_direct=True, batch=2),
        "t1_path_direct_none": dict(threads=1, arena=False, pattern=False, opt="DISABLE", src="path", stems=NAMES, hold_all=False, mmap_direct=True, batch=2),
        "t1_path_direct_all": dict(threads=1, arena=False, pattern=False, opt="ALL", src="path", stems=NAMES, hold_all=False, mmap_direct=True, batch=2),
        "vocals_only": dict(threads=1, arena=False, pattern=False, opt="BASIC", src="path", stems=("vocals",), hold_all=False, mmap_direct=False, batch=2),
        "vocals_only_opt": dict(threads=1, arena=False, pattern=False, opt="ALL", src="path", stems=("vocals",), hold_all=False, mmap_direct=True, batch=2),
        "t1_batch1_direct": dict(threads=1, arena=False, pattern=False, opt="ALL", src="path", stems=NAMES, hold_all=False, mmap_direct=True, batch=1),
        "t1_bytes_arena_off_all": dict(threads=1, arena=False, pattern=False, opt="ALL", src="bytes", stems=NAMES, hold_all=False, mmap_direct=True, batch=2),
        "t2_arena_on_basic": dict(threads=2, arena=True, pattern=True, opt="BASIC", src="bytes", stems=NAMES, hold_all=True, mmap_direct=False, batch=2),
    }[mode]

    opt_map = {
        "DISABLE": ort.GraphOptimizationLevel.ORT_DISABLE_ALL,
        "BASIC": ort.GraphOptimizationLevel.ORT_ENABLE_BASIC,
        "EXTENDED": ort.GraphOptimizationLevel.ORT_ENABLE_EXTENDED,
        "ALL": ort.GraphOptimizationLevel.ORT_ENABLE_ALL,
    }
    base_rss = vm_rss_mb()
    mag = np.random.default_rng(7).random((2, 1, 512, 1024), dtype=np.float32)
    t0 = time.perf_counter()
    saved = []
    running_total = np.full((2, 1, 512, 1024), 1e-10, dtype=np.float32)
    for name in cfg["stems"]:
        model_path = folder / f"{name}.fp32.onnx"
        opts = ort.SessionOptions()
        opts.intra_op_num_threads = cfg["threads"]
        opts.inter_op_num_threads = 1
        opts.enable_cpu_mem_arena = cfg["arena"]
        opts.enable_mem_pattern = cfg["pattern"]
        opts.graph_optimization_level = opt_map[cfg["opt"]]
        opts.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
        if cfg["mmap_direct"]:
            opts.add_session_config_entry("session.use_ort_model_bytes_directly", "1")
            opts.add_session_config_entry("session.use_env_allocators", "0")
        if cfg["src"] == "bytes":
            raw = model_path.read_bytes()
            session = ort.InferenceSession(raw, opts, providers=["CPUExecutionProvider"])
            del raw
        else:
            session = ort.InferenceSession(str(model_path), opts, providers=["CPUExecutionProvider"])
        if cfg["batch"] == 1:
            parts = [session.run(["y"], {"x": mag[c:c + 1]})[0] for c in range(2)]
            y = np.concatenate(parts, axis=0)
        else:
            y = session.run(["y"], {"x": mag})[0]
        del session
        gc.collect()
        if cfg["hold_all"]:
            saved.append(y)
        else:
            running_total += y * y
            del y
    elapsed = time.perf_counter() - t0
    peak = vm_hwm_mb()
    end_rss = vm_rss_mb()
    del saved, running_total
    print(json.dumps({
        "mode": mode,
        "base_rss_mb": round(base_rss, 1),
        "peak_rss_mb": round(peak, 1),
        "delta_peak_mb": round(peak - base_rss, 1),
        "end_rss_mb": round(end_rss, 1),
        "time_s": round(elapsed, 2),
    }))


def profile_all(folder):
    modes = [
        "baseline",
        "t2_arena_on_basic",
        "no_pattern",
        "t1_no_pattern",
        "t1_opt_none",
        "t1_opt_ext",
        "t1_opt_all",
        "t1_path",
        "t1_path_none",
        "t1_path_all",
        "t2_path_all",
        "t1_path_direct",
        "t1_path_direct_none",
        "t1_path_direct_all",
        "t1_bytes_arena_off_all",
        "t1_batch1_direct",
        "vocals_only",
        "vocals_only_opt",
    ]
    with tempfile.TemporaryDirectory(prefix="mixxit-fp32-") as tmp:
        out = Path(tmp)
        for name in NAMES:
            raw = (folder / f"{name}.fp16.onnx").read_bytes()
            (out / f"{name}.fp32.onnx").write_bytes(promote(raw))
        print(f"{'mode':24s} {'base':>7s} {'peak':>7s} {'delta':>7s} {'end':>7s} {'time_s':>7s}")
        for mode in modes:
            proc = subprocess.run(
                [sys.executable, __file__, str(out), "--bench", mode],
                capture_output=True, text=True,
            )
            if proc.returncode != 0:
                err = (proc.stderr or proc.stdout).strip().splitlines()[-1][:100]
                print(f"{mode:24s} FAILED: {err}")
                continue
            r = json.loads(proc.stdout.strip().splitlines()[-1])
            print(
                f"{r['mode']:24s} {r['base_rss_mb']:7.1f} {r['peak_rss_mb']:7.1f} "
                f"{r['delta_peak_mb']:7.1f} {r['end_rss_mb']:7.1f} {r['time_s']:7.2f}"
            )


def main():
    args = sys.argv[1:]
    folder = Path(args[0])
    if len(args) >= 3 and args[1] == "--bench":
        run_bench(folder, args[2])
    elif len(args) >= 2 and args[1] == "--profile":
        profile_all(folder)
    else:
        check_sound(folder)


if __name__ == "__main__":
    main()
