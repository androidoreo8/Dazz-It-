//! USB audio (Tier B) building blocks. Pure functions first, so they can be
//! tested on a laptop with data captured from real DACs.
pub mod control;
pub mod descriptors;
pub mod format;
pub mod pacing;
pub mod pcm;
