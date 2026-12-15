# Dazzit

An audiophile Android music player with a bit-perfect promise: **the app only says "Bit-Perfect" when Rust (`rust-core/src/fidelity.rs`) can prove it.**

- Bit-perfect local playback of lossless files (FLAC, WAV, ALAC, and DSD) to UAC2 USB DACs
- Parametric EQ (AutoEq / Equalizer APO import/export), 10-band graphic EQ, tone shelves, and TPDF dither
- YouTube Music catalog & playback as a clearly labeled lossy source (`Lossy`, never bit-perfect)
- Multiple selectable library UIs (Arcs, Card Deck, Cluster, Door Flip, 3D Wall, Cover Flow) over one shared data layer
- Planned (P5–P6): player-to-player bit-perfect BPA1 PCM streaming between two Dazzit devices

Fidelity truth, UAC2 USB direct isochronous output, DSD filtering, and DSP core live in **Rust** (`rust-core`); Android framework integration and Jetpack Compose UI live in **Kotlin** (`app`), joined by **UniFFI**.

> **Status: Phase P4.1 (YouTube Music & Opus verification).** Core playback, DSP, Library UIs, Tier B USB PCM, Native/DoP DSD, and YouTube Music streaming are implemented. Physical device verification is pending for P3 live USB PCM, P3.5 DSD64, and P4.1 streaming before P5 begins. See [STATUS.md](STATUS.md).

## Where to read
| File | Purpose |
|---|---|
| [BRIEF.md](BRIEF.md) | The full design and roadmap |
| [STATUS.md](STATUS.md) | What works, what is unverified, what is next |
| [docs/p4-playback.md](docs/p4-playback.md) | P4.1 YouTube Music, OAuth, and Opus device check guide |
| [docs/SETUP.md](docs/SETUP.md) | Step-by-step setup for beginners |
| [AGENTS.md](AGENTS.md) | Rules for AI assistants working on this repo |

## Quick check (no phone needed)
```
bash scripts/check.sh
```

## License
MIT (placeholder, see BRIEF.md section 12).
