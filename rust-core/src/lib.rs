//! Dazzit core. Start reading at `api.rs`: it is the only door between
//! Rust and Kotlin. Everything else is internal.

pub mod api;
mod byos;
pub mod dsp;
pub mod engine;
pub mod fidelity;
pub mod usb;

// Generates the glue code UniFFI needs. Must be in the crate root.
uniffi::setup_scaffolding!();

#[cfg(any(target_os = "android", test))]
mod local;
#[cfg(target_os = "android")]
mod output;

#[cfg(any(unix, test))]
mod library;
