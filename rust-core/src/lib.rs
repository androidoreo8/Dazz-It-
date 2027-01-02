//! Dazzit core. Start reading at `api.rs`: it is the only door between
//! Rust and Kotlin. Everything else is internal.

pub mod ab_compare;
pub mod analysis;
pub mod api;
pub mod automix;
pub mod beatmap;
mod bt;
mod byos;
pub mod dazz_draw;
pub mod decode;
pub mod dsd;
pub mod dsd_modulator;
pub mod dsp;
pub mod engine;
pub mod eq_solver;
pub mod fidelity;
mod library;
pub mod library_views;
mod like_sync;
mod link;
mod local;
pub mod lyric_sync;
pub mod metadata_engine;
mod mix_cues;
pub mod mix_planner;
pub mod module_sandbox;
pub mod net_transport;
pub mod online_parsers;
pub mod output;
pub mod playlists;
pub mod quality_upgrade;
pub mod queue;
pub mod recap;
mod remote;
pub mod rhythm_engine;
pub mod servers;
pub mod social_recap;
mod stems;
pub mod stream;
mod sync;
pub mod telemetry;
pub mod usb;
mod visual_scan;
pub mod yt_resolver;

// Generates the glue code UniFFI needs. Must be in the crate root.
uniffi::setup_scaffolding!();
