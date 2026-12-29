//! Software DSP chain (P1.5). Anything in here changes samples, so while
//! it is active the fidelity label must be `Processing`, never `BitPerfect`.
pub mod autoeq;
pub mod biquad;
pub mod chain;
pub mod convolver;
pub mod crossfeed;
pub mod dither;
pub mod gain;
pub mod limiter;
pub mod loudness;
pub mod measurement;
pub mod peq;
pub mod texture;
pub mod tuning;
