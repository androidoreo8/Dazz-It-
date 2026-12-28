//! Dazzit core. Start reading at `api.rs`: it is the only door between
//! Rust and Kotlin. Everything else is internal.

pub mod api;
pub mod automix;
pub mod beatmap;
mod bt;
mod byos;
pub mod decode;
pub mod dsd;
pub mod dsp;
pub mod engine;
pub mod fidelity;
mod library;
mod link;
mod local;
pub mod lyric_sync;
mod mix_cues;
pub mod module_sandbox;
pub mod quality_upgrade;
mod remote;
pub mod stream;
pub mod usb;
mod visual_scan;

// Generates the glue code UniFFI needs. Must be in the crate root.
uniffi::setup_scaffolding!();
