//! USB audio (Tier B) building blocks. Pure functions first, so they can be
//! tested on a laptop with data captured from real DACs.
pub mod control;
pub mod descriptors;
pub mod format;
pub mod pacing;
pub mod pcm;
pub mod stream;
pub mod tone;
#[cfg(any(target_os = "linux", target_os = "android"))]
pub mod usbfs;

#[cfg(any(target_os = "linux", target_os = "android"))]
mod volume;

#[cfg(any(target_os = "android", all(test, target_os = "linux")))]
pub(crate) mod music;
