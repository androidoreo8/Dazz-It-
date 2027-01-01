//! Software DSP chain (P1.5). Anything in here changes samples, so while
//! it is active the fidelity label must be `Processing`, never `BitPerfect`.
pub mod autoeq;
pub mod biquad;
pub mod chain;
pub mod convolver;
pub mod crossfeed;
pub mod dazzhhh;
pub mod dazzmosphere;
pub mod dither;
pub mod gain;
pub mod limiter;
pub mod loudness;
pub mod measurement;
pub mod peq;
pub mod r2r_dac;
pub mod texture;
pub mod tube_amp;
pub mod tuning;

use biquad::{Biquad, BiquadState};

fn unit_control(value: f32) -> f32 {
    if value.is_nan() {
        0.0
    } else {
        value.clamp(0.0, 1.0)
    }
}

/// Both analog models use a 12 Hz DC blocker, two voicing shelves and
/// the same dry/wet peak guard. Stereo channels never share filter memory.
struct AnalogVoicing {
    dc_coeff: f32,
    filters: [Option<Biquad>; 2],
    channels: [VoicingState; 2],
}

#[derive(Default)]
struct VoicingState {
    prev_in: f32,
    prev_out: f32,
    shelves: [BiquadState; 2],
}

impl AnalogVoicing {
    fn new(rate: f64, filters: [Option<Biquad>; 2]) -> Self {
        Self {
            dc_coeff: (-std::f64::consts::TAU * 12.0 / rate).exp() as f32,
            filters,
            channels: Default::default(),
        }
    }

    #[inline]
    fn process(&mut self, ch: usize, input: f32, shaped: f32, trim: f32, wet: f32) -> f32 {
        let state = &mut self.channels[ch];
        let dc = shaped - state.prev_in + self.dc_coeff * state.prev_out;
        state.prev_in = shaped;
        state.prev_out = dc;
        let mut voiced = dc * trim;
        for (filter, memory) in self.filters.iter().zip(&mut state.shelves) {
            if let Some(filter) = filter {
                voiced = memory.process(filter, voiced);
            }
        }
        peak_guard(input * (1.0 - wet) + voiced * wet)
    }
}

/// PeqProcessor.softLimitSample, also used after each analog stage.
#[inline]
fn peak_guard(x: f32) -> f32 {
    if !x.is_finite() {
        return 0.0;
    }
    if x.abs() <= 0.98 {
        return x;
    }
    let over = (x.abs() - 0.98) / 0.02;
    (0.98 + 0.02 * (over / (1.0 + over))).copysign(x)
}
