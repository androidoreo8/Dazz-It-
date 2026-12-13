//! Software DSP chain (P1.5). Anything in here changes samples, so while
//! it is active the fidelity label must be `Processing`, never `BitPerfect`.
pub mod biquad;
pub mod peq;

pub mod guard;

pub mod measurement;
#[cfg(any(target_os = "android", test))]
pub mod tuning;

pub mod autoeq;

mod texture;
