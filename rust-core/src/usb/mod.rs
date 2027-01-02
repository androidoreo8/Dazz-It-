//! USB audio (Tier B) building blocks. Pure functions first, so they can be
//! tested on a laptop with data captured from real DACs.
#[cfg(any(target_os = "linux", target_os = "android"))]
mod clock;
pub mod control;
pub mod descriptors;
pub mod dual_dac;
pub(crate) mod feed;
pub mod format;
#[cfg(any(target_os = "linux", target_os = "android"))]
pub mod level;
pub mod pacing;
pub mod pcm;
pub mod stream;
pub mod tone;
#[cfg(any(target_os = "linux", target_os = "android"))]
pub mod usbfs;
