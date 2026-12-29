//! Clean-room, real-time PCM-to-DSD sigma-delta modulator.
//!
//! Converts stereo `f32` PCM (44.1 / 48 / 88.2 / 96 / 176.4 / 192 / 352.8 / 384 kHz,
//! or arbitrary cross-family rates via exact rational phase accumulation) into 1-bit DSD
//! (`DSD64` / `DSD128` / `DSD256` / `DSD512`) using a Cascade-of-Resonators-with-Feedback
//! (CRFB) unity-STF sigma-delta modulator with `f64` integrator state.
//!
//! Output formats match `rust-core/src/dsd.rs`:
//! - Planar MSB-first raw 1-bit DSD bytes (`[u8]` per channel)
//! - Interleaved stereo 32-bit raw UAC2 `DSD_U32_BE` slots (`i32::from_le_bytes([b0, b1, b2, b3])`)
//! - Interleaved stereo 32-bit MSB-justified DoP v1.1 words (`[31..24]=0x05/0xFA`, `[23..8]=DSD`, `[7..0]=0`)
//!
//! NOTE: PCM-to-DSD modulation mathematically transforms audio samples, so any playback path
//! enabling it must remain labeled `Processing` by `rust-core/src/fidelity.rs` (never `BitPerfect`).
//!
//! Zero heap allocations occur inside any `process_*_into` call.

use std::error::Error;
use std::fmt;

/// DoP v1.1 marker byte for even stereo frames (matches `rust-core/src/dsd.rs`).
pub const DOP_MARKER_EVEN: u8 = 0x05;

/// DoP v1.1 marker byte for odd stereo frames (matches `rust-core/src/dsd.rs`).
pub const DOP_MARKER_ODD: u8 = 0xFA;

/// SACD 0 dB DSD standard headroom scaling (`-6.02 dBFS`), preventing `0 dBFS` PCM from
/// overloading the single-bit sigma-delta quantizer.
pub const DSD_HEADROOM_GAIN: f64 = 0.5;

/// Maximum allowed post-gain modulated input amplitude before hard limiting.
/// Verified stable for both 3rd-order and 5th-order CRFB loops (DC, sine, square, Nyquist).
const MAX_MOD_INPUT: f64 = 0.58;

/// Small in-loop TPDF dither amplitude injected immediately before the quantizer.
/// Shaped by the NTF (negligible in-band penalty) while breaking idle-tone limit cycles.
const QUANTIZER_DITHER_AMP: f64 = 1.0e-5;

/// Default deterministic xorshift64 PRNG seed for left/right channels.
const PRNG_SEED_L: u64 = 0x9E37_79B9_7F4A_7C15;
const PRNG_SEED_R: u64 = 0xD1B5_4A32_D192_ED03;

// -----------------------------------------------------------------------------
// Clean-room CRFB NTF coefficients (unity-STF, bilinear Butterworth poles)
// Optimized with unit-circle resonator zeros spread across [0, pi/64] (audio band
// at DSD64; remains optimal or better at DSD128 / DSD256 / DSD512).
//
// 3rd-order: H_inf = 1.50, 1 resonator zero pair at sqrt(3/5) * pi/64
//   In-band (0..20 kHz) SNR @ -6 dBFS DSD64: ~90 dB
//
// 5th-order: H_inf = 1.45, 2 resonator zero pairs at 0.511 & 0.878 * pi/64
//   In-band (0..20 kHz) SNR @ -6 dBFS DSD64: ~115 dB
// -----------------------------------------------------------------------------

const G3: f64 = 1.445_568_659_556_473_2e-3;
const A3: [f64; 3] = [
    4.544_778_751_267_847e-2,
    1.983_095_664_605_045_7e-1,
    5.559_090_084_483_188e-1,
];
const SOFT_LIMIT_3: [f64; 3] = [0.5, 1.5, 3.5];
const RECOVER_THRESH_3: f64 = 3.0;

const G5: [f64; 2] = [6.291_567_008_605_004e-4, 1.857_212_521_356_510_5e-3];
const A5: [f64; 5] = [
    4.475_781_019_111_502e-4,
    5.506_416_373_435_297e-3,
    3.808_347_646_829_291e-2,
    1.703_918_657_267_826_7e-1,
    5.249_667_789_186_676e-1,
];
const SOFT_LIMIT_5: [f64; 5] = [0.05, 0.25, 1.0, 2.5, 4.0];
const RECOVER_THRESH_5: f64 = 3.5;

/// Consecutive stability-guard activations before gently clearing integrator state.
const RECOVER_RESET_STREAK: u8 = 8;

/// Target DSD bit-rate multiplier.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default)]
pub enum DsdTargetRate {
    #[default]
    Dsd64,
    Dsd128,
    Dsd256,
    Dsd512,
}

impl DsdTargetRate {
    /// Multiplier relative to 44.1 kHz or 48 kHz base clock.
    pub const fn multiplier(self) -> u32 {
        match self {
            Self::Dsd64 => 64,
            Self::Dsd128 => 128,
            Self::Dsd256 => 256,
            Self::Dsd512 => 512,
        }
    }

    /// Standard 44.1 kHz-family DSD rate in Hz.
    pub const fn base_44k1_rate_hz(self) -> u32 {
        44_100 * self.multiplier()
    }

    /// 48 kHz-family DSD rate in Hz (`3.072 / 6.144 / 12.288 / 24.576 MHz`).
    pub const fn base_48k_rate_hz(self) -> u32 {
        48_000 * self.multiplier()
    }

    /// Returns `true` when `input_rate_hz` belongs to the 48 kHz clock family.
    pub const fn is_48k_family(input_rate_hz: u32) -> bool {
        if input_rate_hz == 0 {
            return false;
        }
        if input_rate_hz % 44_100 == 0 || input_rate_hz % 11_025 == 0 {
            false
        } else {
            input_rate_hz % 48_000 == 0 || input_rate_hz % 8_000 == 0
        }
    }

    /// Selects the clock-matched DSD rate in Hz for the given PCM input rate.
    pub const fn rate_hz_for_input(self, input_rate_hz: u32) -> u32 {
        if Self::is_48k_family(input_rate_hz) {
            self.base_48k_rate_hz()
        } else {
            self.base_44k1_rate_hz()
        }
    }

    /// DoP v1.1 carrier PCM sample rate (`DSD rate / 16`).
    pub const fn dop_pcm_rate_hz(self, input_rate_hz: u32) -> u32 {
        self.rate_hz_for_input(input_rate_hz) / 16
    }

    /// Raw UAC2 32-bit slot frame rate (`DSD rate / 32`).
    pub const fn raw_uac2_rate_hz(self, input_rate_hz: u32) -> u32 {
        self.rate_hz_for_input(input_rate_hz) / 32
    }

    /// Short human-readable label.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Dsd64 => "DSD64",
            Self::Dsd128 => "DSD128",
            Self::Dsd256 => "DSD256",
            Self::Dsd512 => "DSD512",
        }
    }
}

/// Noise-shaping loop order.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default)]
pub enum ModulatorOrder {
    /// Lighter 3rd-order CRFB loop (~90 dB in-band SNR at DSD64).
    Order3,
    /// High-quality 5th-order CRFB loop (~115 dB in-band SNR at DSD64).
    #[default]
    Order5,
}

/// Packed DSD output representation.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default)]
pub enum DsdOutputFormat {
    /// Separate left and right MSB-first 1-bit DSD byte planes.
    PlanarMsbBytes,
    /// Interleaved stereo 32-bit raw UAC2 `DSD_U32_BE` slots matching `rust-core/src/dsd.rs`.
    #[default]
    RawUac2I32,
    /// Interleaved stereo 32-bit MSB-justified DoP v1.1 words (`0x05` / `0xFA` markers).
    Dop24In32,
}

/// Configuration for [`PcmToDsdModulator`].
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct DsdModulatorConfig {
    pub input_rate_hz: u32,
    pub target: DsdTargetRate,
    pub order: ModulatorOrder,
    pub output_format: DsdOutputFormat,
    /// Input scaling factor (defaults to [`DSD_HEADROOM_GAIN`] = `0.5`, i.e., `-6 dB`).
    /// Safely clamped to `[0.0, 0.58]` at construction time.
    pub input_gain: f64,
    /// Inject tiny in-loop TPDF dither before the quantizer to suppress idle tones.
    pub dither_enabled: bool,
    /// Optional explicit output bit rate in Hz (e.g., to force 44.1 kHz-family DSD64
    /// from 48 kHz PCM using exact rational phase accumulation).
    pub exact_target_rate_hz: Option<u32>,
}

impl DsdModulatorConfig {
    pub const fn new(input_rate_hz: u32, target: DsdTargetRate) -> Self {
        Self {
            input_rate_hz,
            target,
            order: ModulatorOrder::Order5,
            output_format: DsdOutputFormat::RawUac2I32,
            input_gain: DSD_HEADROOM_GAIN,
            dither_enabled: true,
            exact_target_rate_hz: None,
        }
    }

    pub const fn with_order(mut self, order: ModulatorOrder) -> Self {
        self.order = order;
        self
    }

    pub const fn with_output_format(mut self, output_format: DsdOutputFormat) -> Self {
        self.output_format = output_format;
        self
    }

    pub const fn with_input_gain(mut self, input_gain: f64) -> Self {
        self.input_gain = input_gain;
        self
    }

    pub const fn with_dither(mut self, dither_enabled: bool) -> Self {
        self.dither_enabled = dither_enabled;
        self
    }

    pub const fn with_exact_target_rate_hz(mut self, rate_hz: u32) -> Self {
        self.exact_target_rate_hz = Some(rate_hz);
        self
    }
}

/// Telemetry snapshot for [`PcmToDsdModulator`].
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct DsdModulatorStats {
    pub input_frames: u64,
    pub output_bits_per_channel: u64,
    pub stability_recoveries: u64,
    pub output_rate_hz: u32,
    pub oversampling_ratio: f64,
}

/// Errors returned by [`PcmToDsdModulator`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum DsdModulatorError {
    InvalidInputRate(u32),
    InvalidTargetRate(u32),
    UnsupportedRatio {
        input_rate_hz: u32,
        target_rate_hz: u32,
    },
    BufferTooSmall {
        required: usize,
        provided: usize,
    },
    ChannelLengthMismatch {
        left: usize,
        right: usize,
    },
    InvalidInterleavedLength(usize),
    FormatMismatch {
        expected: DsdOutputFormat,
        actual: DsdOutputFormat,
    },
}

impl fmt::Display for DsdModulatorError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::InvalidInputRate(r) => write!(f, "invalid PCM input rate: {r} Hz"),
            Self::InvalidTargetRate(r) => write!(f, "invalid DSD target rate: {r} Hz"),
            Self::UnsupportedRatio {
                input_rate_hz,
                target_rate_hz,
            } => write!(
                f,
                "unsupported oversampling ratio: {input_rate_hz} Hz -> {target_rate_hz} Hz"
            ),
            Self::BufferTooSmall { required, provided } => {
                write!(
                    f,
                    "output buffer too small: need {required}, got {provided}"
                )
            }
            Self::ChannelLengthMismatch { left, right } => {
                write!(f, "stereo channel length mismatch: L={left}, R={right}")
            }
            Self::InvalidInterleavedLength(len) => {
                write!(f, "interleaved stereo PCM length must be even, got {len}")
            }
            Self::FormatMismatch { expected, actual } => {
                write!(
                    f,
                    "output format mismatch: expected {expected:?}, got {actual:?}"
                )
            }
        }
    }
}

impl Error for DsdModulatorError {}

/// Packs two chronological MSB-first DSD bytes (`b0` earlier, `b1` later) into a 32-bit
/// MSB-justified DoP v1.1 word matching `rust-core/src/dsd.rs::pack_dop_word_i32`.
#[inline]
pub const fn pack_dop_word_i32(b0_msb: u8, b1_msb: u8, marker: u8) -> i32 {
    ((marker as i32) << 24) | ((b0_msb as i32) << 16) | ((b1_msb as i32) << 8)
}

/// Packs four chronological MSB-first DSD bytes into a raw UAC2 `DSD_U32_BE` word matching
/// `rust-core/src/dsd.rs::raw_stereo` (little-endian transport emits `b0, b1, b2, b3` in order).
#[inline]
pub const fn pack_raw_uac2_word(b0_msb: u8, b1_msb: u8, b2_msb: u8, b3_msb: u8) -> i32 {
    i32::from_le_bytes([b0_msb, b1_msb, b2_msb, b3_msb])
}

#[inline]
const fn dop_marker(is_odd: bool) -> u8 {
    if is_odd {
        DOP_MARKER_ODD
    } else {
        DOP_MARKER_EVEN
    }
}

#[inline]
const fn gcd_u64(mut a: u64, mut b: u64) -> u64 {
    while b != 0 {
        let t = a % b;
        a = b;
        b = t;
    }
    if a == 0 {
        1
    } else {
        a
    }
}

#[inline]
fn sanitize_input(x: f32, gain: f64) -> f64 {
    let v = (x as f64) * gain;
    if v.is_finite() {
        v.clamp(-MAX_MOD_INPUT, MAX_MOD_INPUT)
    } else {
        0.0
    }
}

#[inline]
fn soft_clamp(v: f64, limit: f64) -> f64 {
    if !v.is_finite() {
        return 0.0;
    }
    let knee = limit * 0.75;
    let av = v.abs();
    if av <= knee {
        v
    } else {
        let excess = av - knee;
        let room = limit - knee;
        let compressed = knee + room * (excess / (excess + room));
        compressed.copysign(v)
    }
}

/// 4-point Catmull-Rom cubic Hermite interpolation between `y1` (`t=0`) and `y2` (`t=1`).
#[inline]
fn cubic_hermite(y0: f64, y1: f64, y2: f64, y3: f64, t: f64) -> f64 {
    let c0 = y1;
    let c1 = 0.5 * (y2 - y0);
    let c2 = y0 - 2.5 * y1 + 2.0 * y2 - 0.5 * y3;
    let c3 = 0.5 * (y3 - y0) + 1.5 * (y1 - y2);
    ((c3 * t + c2) * t + c1) * t + c0
}

/// Per-channel sigma-delta state + cubic Hermite history + deterministic TPDF dither PRNG.
#[derive(Debug, Clone)]
struct ChannelState {
    /// Integrator states (`x[0..3]` used for `Order3`, `x[0..5]` used for `Order5`).
    x: [f64; 5],
    /// 4-sample input history (`h[0]=n-3`, `h[1]=n-2`, `h[2]=n-1`, `h[3]=n`).
    h: [f64; 4],
    /// Xorshift64 PRNG state for zero-allocation TPDF dither.
    rng: u64,
    rng_seed: u64,
    /// Consecutive stability-recovery triggers.
    recover_streak: u8,
    /// Total stability-recovery events on this channel.
    recoveries: u64,
}

impl ChannelState {
    const fn new(rng_seed: u64) -> Self {
        Self {
            x: [0.0; 5],
            h: [0.0; 4],
            rng: rng_seed,
            rng_seed,
            recover_streak: 0,
            recoveries: 0,
        }
    }

    fn reset(&mut self) {
        self.x = [0.0; 5];
        self.h = [0.0; 4];
        self.rng = self.rng_seed;
        self.recover_streak = 0;
        self.recoveries = 0;
    }

    #[inline]
    fn push_sample(&mut self, s: f64) {
        self.h[0] = self.h[1];
        self.h[1] = self.h[2];
        self.h[2] = self.h[3];
        self.h[3] = s;
    }

    #[inline]
    fn next_u01(&mut self) -> f64 {
        let mut s = self.rng;
        s ^= s << 13;
        s ^= s >> 7;
        s ^= s << 17;
        self.rng = s;
        ((s >> 11) as f64) * (1.0 / ((1u64 << 53) as f64))
    }

    #[inline]
    fn next_tpdf(&mut self) -> f64 {
        // Difference of two uniform [0, 1) draws -> triangular PDF on (-1, 1)
        (self.next_u01() - self.next_u01()) * QUANTIZER_DITHER_AMP
    }

    #[inline]
    fn modulate_bit(&mut self, u_raw: f64, order: ModulatorOrder, dither: bool) -> bool {
        let u = if u_raw.is_finite() {
            u_raw.clamp(-MAX_MOD_INPUT, MAX_MOD_INPUT)
        } else {
            0.0
        };
        let d = if dither { self.next_tpdf() } else { 0.0 };

        match order {
            ModulatorOrder::Order3 => {
                let y = if (u + self.x[2] + d) >= 0.0 {
                    1.0
                } else {
                    -1.0
                };
                let e = u - y;
                self.x[0] += A3[0] * e;
                self.x[1] += self.x[0] - G3 * self.x[2] + A3[1] * e;
                self.x[2] += self.x[1] + A3[2] * e;

                let mut triggered = false;
                for i in 0..3 {
                    let v = self.x[i];
                    if !v.is_finite() || v.abs() > RECOVER_THRESH_3 {
                        triggered = true;
                    }
                    self.x[i] = soft_clamp(v, SOFT_LIMIT_3[i]);
                }
                if triggered {
                    self.apply_recovery(3);
                } else {
                    self.recover_streak = 0;
                }
                y > 0.0
            }
            ModulatorOrder::Order5 => {
                let y = if (u + self.x[4] + d) >= 0.0 {
                    1.0
                } else {
                    -1.0
                };
                let e = u - y;
                self.x[0] += A5[0] * e;
                self.x[1] += self.x[0] - G5[0] * self.x[2] + A5[1] * e;
                self.x[2] += self.x[1] + A5[2] * e;
                self.x[3] += self.x[2] - G5[1] * self.x[4] + A5[3] * e;
                self.x[4] += self.x[3] + A5[4] * e;

                let mut triggered = false;
                for i in 0..5 {
                    let v = self.x[i];
                    if !v.is_finite() || v.abs() > RECOVER_THRESH_5 {
                        triggered = true;
                    }
                    self.x[i] = soft_clamp(v, SOFT_LIMIT_5[i]);
                }
                if triggered {
                    self.apply_recovery(5);
                } else {
                    self.recover_streak = 0;
                }
                y > 0.0
            }
        }
    }

    #[cold]
    fn apply_recovery(&mut self, len: usize) {
        self.recoveries = self.recoveries.saturating_add(1);
        self.recover_streak = self.recover_streak.saturating_add(1);
        if self.recover_streak >= RECOVER_RESET_STREAK {
            self.x = [0.0; 5];
            self.recover_streak = 0;
        } else {
            for slot in self.x.iter_mut().take(len) {
                *slot = if slot.is_finite() { *slot * 0.5 } else { 0.0 };
            }
        }
    }
}

/// Real-time stereo PCM-to-DSD sigma-delta modulator with zero-allocation processing.
#[derive(Debug, Clone)]
pub struct PcmToDsdModulator {
    config: DsdModulatorConfig,
    output_rate_hz: u32,
    input_gain: f64,
    /// Exact reduced rational step: `input_rate_hz / output_rate_hz = phase_step / phase_den`.
    phase_step: u64,
    phase_den: u64,
    /// Current fractional position within the active input frame (`0 <= phase_num < phase_den`).
    phase_num: u64,
    /// Set when `phase_step == 1` (exact integer oversampling ratio = `phase_den`).
    integer_osr: Option<u32>,
    inv_osr: f64,

    left: ChannelState,
    right: ChannelState,

    // Partial-byte bit accumulator (used for fractional ratios or non-multiple-of-8 OSR).
    cur_byte_l: u8,
    cur_byte_r: u8,
    cur_bit_pos: u8,

    // Fixed staging buffer for RawUac2I32 (4 bytes/frame) and Dop24In32 (2 bytes/frame).
    stage_l: [u8; 4],
    stage_r: [u8; 4],
    stage_len: usize,
    dop_odd: bool,

    input_frames: u64,
    output_bits_per_channel: u64,
}

impl PcmToDsdModulator {
    /// Constructs a new stereo PCM-to-DSD modulator from `config`.
    pub fn new(config: DsdModulatorConfig) -> Result<Self, DsdModulatorError> {
        if config.input_rate_hz == 0 {
            return Err(DsdModulatorError::InvalidInputRate(0));
        }
        let output_rate_hz = config
            .exact_target_rate_hz
            .unwrap_or_else(|| config.target.rate_hz_for_input(config.input_rate_hz));
        if output_rate_hz == 0 {
            return Err(DsdModulatorError::InvalidTargetRate(0));
        }
        if output_rate_hz < config.input_rate_hz {
            return Err(DsdModulatorError::UnsupportedRatio {
                input_rate_hz: config.input_rate_hz,
                target_rate_hz: output_rate_hz,
            });
        }

        let input_gain = if config.input_gain.is_finite() {
            config.input_gain.clamp(0.0, MAX_MOD_INPUT)
        } else {
            DSD_HEADROOM_GAIN
        };

        let g = gcd_u64(config.input_rate_hz as u64, output_rate_hz as u64);
        let phase_step = config.input_rate_hz as u64 / g;
        let phase_den = output_rate_hz as u64 / g;
        let integer_osr = if phase_step == 1 && phase_den <= u32::MAX as u64 {
            Some(phase_den as u32)
        } else {
            None
        };
        let inv_osr = integer_osr.map_or(0.0, |o| 1.0 / o as f64);

        Ok(Self {
            config: DsdModulatorConfig {
                input_gain,
                ..config
            },
            output_rate_hz,
            input_gain,
            phase_step,
            phase_den,
            phase_num: 0,
            integer_osr,
            inv_osr,
            left: ChannelState::new(PRNG_SEED_L),
            right: ChannelState::new(PRNG_SEED_R),
            cur_byte_l: 0,
            cur_byte_r: 0,
            cur_bit_pos: 0,
            stage_l: [0; 4],
            stage_r: [0; 4],
            stage_len: 0,
            dop_odd: false,
            input_frames: 0,
            output_bits_per_channel: 0,
        })
    }

    /// Convenience constructor for standard clock-matched stereo modulation.
    pub fn from_rates(
        input_rate_hz: u32,
        target: DsdTargetRate,
        order: ModulatorOrder,
    ) -> Result<Self, DsdModulatorError> {
        Self::new(DsdModulatorConfig::new(input_rate_hz, target).with_order(order))
    }

    pub const fn config(&self) -> DsdModulatorConfig {
        self.config
    }

    pub const fn output_rate_hz(&self) -> u32 {
        self.output_rate_hz
    }

    pub const fn integer_osr(&self) -> Option<u32> {
        self.integer_osr
    }

    pub fn oversampling_ratio(&self) -> f64 {
        self.output_rate_hz as f64 / self.config.input_rate_hz as f64
    }

    pub const fn dop_pcm_rate_hz(&self) -> u32 {
        self.output_rate_hz / 16
    }

    pub const fn raw_uac2_rate_hz(&self) -> u32 {
        self.output_rate_hz / 32
    }

    pub const fn is_dop_odd(&self) -> bool {
        self.dop_odd
    }

    pub fn stats(&self) -> DsdModulatorStats {
        DsdModulatorStats {
            input_frames: self.input_frames,
            output_bits_per_channel: self.output_bits_per_channel,
            stability_recoveries: self.left.recoveries.saturating_add(self.right.recoveries),
            output_rate_hz: self.output_rate_hz,
            oversampling_ratio: self.oversampling_ratio(),
        }
    }

    /// Clears all oversampler, integrator, staging, parity, and telemetry states cleanly.
    pub fn reset(&mut self) {
        self.phase_num = 0;
        self.left.reset();
        self.right.reset();
        self.cur_byte_l = 0;
        self.cur_byte_r = 0;
        self.cur_bit_pos = 0;
        self.stage_l = [0; 4];
        self.stage_r = [0; 4];
        self.stage_len = 0;
        self.dop_odd = false;
        self.input_frames = 0;
        self.output_bits_per_channel = 0;
    }

    /// Upper bound on DSD bits emitted per channel when feeding `pcm_frames` stereo frames.
    pub fn max_output_bits_for_frames(&self, pcm_frames: usize) -> usize {
        if pcm_frames == 0 {
            return 0;
        }
        if let Some(osr) = self.integer_osr {
            return pcm_frames.saturating_mul(osr as usize);
        }
        let num = (pcm_frames as u128)
            .saturating_mul(self.phase_den as u128)
            .saturating_sub(self.phase_num as u128);
        let step = self.phase_step as u128;
        let bits = num.saturating_add(step - 1) / step;
        bits.min(usize::MAX as u128) as usize
    }

    /// Upper bound on complete MSB-first DSD bytes per channel for `pcm_frames` stereo frames.
    pub fn max_output_bytes_per_channel(&self, pcm_frames: usize) -> usize {
        let total_bits = self
            .max_output_bits_for_frames(pcm_frames)
            .saturating_add(self.cur_bit_pos as usize);
        total_bits / 8
    }

    /// Upper bound on interleaved stereo `i32` words for [`DsdOutputFormat::RawUac2I32`].
    pub fn max_raw_uac2_words(&self, pcm_frames: usize) -> usize {
        let total_bytes = self
            .stage_len
            .saturating_add(self.max_output_bytes_per_channel(pcm_frames));
        (total_bytes / 4).saturating_mul(2)
    }

    /// Upper bound on interleaved stereo `i32` words for [`DsdOutputFormat::Dop24In32`].
    pub fn max_dop_words(&self, pcm_frames: usize) -> usize {
        let total_bytes = self
            .stage_len
            .saturating_add(self.max_output_bytes_per_channel(pcm_frames));
        (total_bytes / 2).saturating_mul(2)
    }

    /// Modulates planar stereo PCM into planar MSB-first DSD bytes with zero heap allocations.
    ///
    /// Returns the exact number of DSD bytes written to each output plane.
    pub fn process_planar_into(
        &mut self,
        left_pcm: &[f32],
        right_pcm: &[f32],
        out_left_msb: &mut [u8],
        out_right_msb: &mut [u8],
    ) -> Result<usize, DsdModulatorError> {
        if left_pcm.len() != right_pcm.len() {
            return Err(DsdModulatorError::ChannelLengthMismatch {
                left: left_pcm.len(),
                right: right_pcm.len(),
            });
        }
        let required = self.max_output_bytes_per_channel(left_pcm.len());
        let provided = out_left_msb.len().min(out_right_msb.len());
        if provided < required {
            return Err(DsdModulatorError::BufferTooSmall { required, provided });
        }

        let mut written = 0usize;
        self.run_frames_planar(left_pcm, right_pcm, |bl, br| {
            out_left_msb[written] = bl;
            out_right_msb[written] = br;
            written += 1;
        });
        Ok(written)
    }

    /// Modulates interleaved stereo `[L, R, ...]` PCM into planar MSB-first DSD bytes.
    ///
    /// Zero heap allocations. Returns exact DSD bytes written per channel.
    pub fn process_interleaved_planar_into(
        &mut self,
        interleaved_pcm: &[f32],
        out_left_msb: &mut [u8],
        out_right_msb: &mut [u8],
    ) -> Result<usize, DsdModulatorError> {
        if interleaved_pcm.len() % 2 != 0 {
            return Err(DsdModulatorError::InvalidInterleavedLength(
                interleaved_pcm.len(),
            ));
        }
        let frames = interleaved_pcm.len() / 2;
        let required = self.max_output_bytes_per_channel(frames);
        let provided = out_left_msb.len().min(out_right_msb.len());
        if provided < required {
            return Err(DsdModulatorError::BufferTooSmall { required, provided });
        }

        let mut written = 0usize;
        self.run_frames_interleaved(interleaved_pcm, |bl, br| {
            out_left_msb[written] = bl;
            out_right_msb[written] = br;
            written += 1;
        });
        Ok(written)
    }

    /// Modulates interleaved stereo `[L, R, ...]` PCM into interleaved stereo 32-bit raw UAC2
    /// `DSD_U32_BE` slots matching `rust-core/src/dsd.rs::raw_stereo`.
    ///
    /// Zero heap allocations. Returns exact number of `i32` words written (`2 * frames`).
    pub fn process_raw_uac2_into(
        &mut self,
        interleaved_pcm: &[f32],
        out_words: &mut [i32],
    ) -> Result<usize, DsdModulatorError> {
        if interleaved_pcm.len() % 2 != 0 {
            return Err(DsdModulatorError::InvalidInterleavedLength(
                interleaved_pcm.len(),
            ));
        }
        let frames = interleaved_pcm.len() / 2;
        let required = self.max_raw_uac2_words(frames);
        if out_words.len() < required {
            return Err(DsdModulatorError::BufferTooSmall {
                required,
                provided: out_words.len(),
            });
        }

        let mut written = 0usize;
        let mut stage_l = self.stage_l;
        let mut stage_r = self.stage_r;
        let mut stage_len = self.stage_len;

        self.run_frames_interleaved(interleaved_pcm, |bl, br| {
            stage_l[stage_len] = bl;
            stage_r[stage_len] = br;
            stage_len += 1;
            if stage_len == 4 {
                out_words[written] =
                    pack_raw_uac2_word(stage_l[0], stage_l[1], stage_l[2], stage_l[3]);
                out_words[written + 1] =
                    pack_raw_uac2_word(stage_r[0], stage_r[1], stage_r[2], stage_r[3]);
                written += 2;
                stage_len = 0;
            }
        });

        self.stage_l = stage_l;
        self.stage_r = stage_r;
        self.stage_len = stage_len;
        Ok(written)
    }

    /// Modulates interleaved stereo `[L, R, ...]` PCM into interleaved stereo 32-bit MSB-justified
    /// DoP v1.1 words with alternating `0x05` / `0xFA` markers matching `rust-core/src/dsd.rs`.
    ///
    /// Zero heap allocations. Returns exact number of `i32` words written (`2 * dop_frames`).
    pub fn process_dop_into(
        &mut self,
        interleaved_pcm: &[f32],
        out_words: &mut [i32],
    ) -> Result<usize, DsdModulatorError> {
        if interleaved_pcm.len() % 2 != 0 {
            return Err(DsdModulatorError::InvalidInterleavedLength(
                interleaved_pcm.len(),
            ));
        }
        let frames = interleaved_pcm.len() / 2;
        let required = self.max_dop_words(frames);
        if out_words.len() < required {
            return Err(DsdModulatorError::BufferTooSmall {
                required,
                provided: out_words.len(),
            });
        }

        let mut written = 0usize;
        let mut stage_l = self.stage_l;
        let mut stage_r = self.stage_r;
        let mut stage_len = self.stage_len;
        let mut odd = self.dop_odd;

        self.run_frames_interleaved(interleaved_pcm, |bl, br| {
            stage_l[stage_len] = bl;
            stage_r[stage_len] = br;
            stage_len += 1;
            if stage_len == 2 {
                let marker = dop_marker(odd);
                out_words[written] = pack_dop_word_i32(stage_l[0], stage_l[1], marker);
                out_words[written + 1] = pack_dop_word_i32(stage_r[0], stage_r[1], marker);
                written += 2;
                odd = !odd;
                stage_len = 0;
            }
        });

        self.stage_l = stage_l;
        self.stage_r = stage_r;
        self.stage_len = stage_len;
        self.dop_odd = odd;
        Ok(written)
    }

    /// Dispatches interleaved stereo PCM modulation according to `self.config().output_format`.
    ///
    /// Supports [`DsdOutputFormat::RawUac2I32`] and [`DsdOutputFormat::Dop24In32`].
    /// Use [`Self::process_planar_into`] or [`Self::process_interleaved_planar_into`] for
    /// [`DsdOutputFormat::PlanarMsbBytes`]. Zero heap allocations.
    pub fn process_into(
        &mut self,
        interleaved_pcm: &[f32],
        out_words: &mut [i32],
    ) -> Result<usize, DsdModulatorError> {
        match self.config.output_format {
            DsdOutputFormat::RawUac2I32 => self.process_raw_uac2_into(interleaved_pcm, out_words),
            DsdOutputFormat::Dop24In32 => self.process_dop_into(interleaved_pcm, out_words),
            DsdOutputFormat::PlanarMsbBytes => Err(DsdModulatorError::FormatMismatch {
                expected: DsdOutputFormat::RawUac2I32,
                actual: DsdOutputFormat::PlanarMsbBytes,
            }),
        }
    }

    #[inline]
    fn run_frames_planar<F: FnMut(u8, u8)>(
        &mut self,
        left_pcm: &[f32],
        right_pcm: &[f32],
        mut emit_byte: F,
    ) {
        let gain = self.input_gain;
        for (&l_raw, &r_raw) in left_pcm.iter().zip(right_pcm.iter()) {
            let l = sanitize_input(l_raw, gain);
            let r = sanitize_input(r_raw, gain);
            self.process_one_frame(l, r, &mut emit_byte);
        }
    }

    #[inline]
    fn run_frames_interleaved<F: FnMut(u8, u8)>(
        &mut self,
        interleaved_pcm: &[f32],
        mut emit_byte: F,
    ) {
        let gain = self.input_gain;
        for pair in interleaved_pcm.as_chunks::<2>().0 {
            let l = sanitize_input(pair[0], gain);
            let r = sanitize_input(pair[1], gain);
            self.process_one_frame(l, r, &mut emit_byte);
        }
    }

    #[inline]
    fn process_one_frame<F: FnMut(u8, u8)>(&mut self, l: f64, r: f64, emit_byte: &mut F) {
        self.left.push_sample(l);
        self.right.push_sample(r);
        self.input_frames = self.input_frames.saturating_add(1);

        let order = self.config.order;
        let dither = self.config.dither_enabled;
        let lh = self.left.h;
        let rh = self.right.h;

        if let Some(osr) = self.integer_osr {
            if self.cur_bit_pos == 0 && osr % 8 == 0 {
                let bytes_per_frame = osr / 8;
                let inv_osr = self.inv_osr;
                let mut k = 0u32;
                for _ in 0..bytes_per_frame {
                    let mut byte_l = 0u8;
                    let mut byte_r = 0u8;
                    for bit in (0..8).rev() {
                        let t = k as f64 * inv_osr;
                        let ul = cubic_hermite(lh[0], lh[1], lh[2], lh[3], t);
                        let ur = cubic_hermite(rh[0], rh[1], rh[2], rh[3], t);
                        if self.left.modulate_bit(ul, order, dither) {
                            byte_l |= 1 << bit;
                        }
                        if self.right.modulate_bit(ur, order, dither) {
                            byte_r |= 1 << bit;
                        }
                        k += 1;
                    }
                    emit_byte(byte_l, byte_r);
                }
                self.output_bits_per_channel =
                    self.output_bits_per_channel.saturating_add(osr as u64);
                return;
            }

            let inv_osr = self.inv_osr;
            for k in 0..osr {
                let t = k as f64 * inv_osr;
                let ul = cubic_hermite(lh[0], lh[1], lh[2], lh[3], t);
                let ur = cubic_hermite(rh[0], rh[1], rh[2], rh[3], t);
                let bl = self.left.modulate_bit(ul, order, dither);
                let br = self.right.modulate_bit(ur, order, dither);
                self.push_bit(bl, br, emit_byte);
            }
            return;
        }

        // Exact rational phase accumulator (zero drift over arbitrary playback durations).
        let inv_den = 1.0 / self.phase_den as f64;
        while self.phase_num < self.phase_den {
            let t = self.phase_num as f64 * inv_den;
            let ul = cubic_hermite(lh[0], lh[1], lh[2], lh[3], t);
            let ur = cubic_hermite(rh[0], rh[1], rh[2], rh[3], t);
            let bl = self.left.modulate_bit(ul, order, dither);
            let br = self.right.modulate_bit(ur, order, dither);
            self.push_bit(bl, br, emit_byte);
            self.phase_num += self.phase_step;
        }
        self.phase_num -= self.phase_den;
    }

    #[inline]
    fn push_bit<F: FnMut(u8, u8)>(&mut self, bit_l: bool, bit_r: bool, emit_byte: &mut F) {
        let shift = 7 - self.cur_bit_pos;
        if bit_l {
            self.cur_byte_l |= 1 << shift;
        }
        if bit_r {
            self.cur_byte_r |= 1 << shift;
        }
        self.cur_bit_pos += 1;
        self.output_bits_per_channel = self.output_bits_per_channel.saturating_add(1);
        if self.cur_bit_pos == 8 {
            let bl = self.cur_byte_l;
            let br = self.cur_byte_r;
            self.cur_byte_l = 0;
            self.cur_byte_r = 0;
            self.cur_bit_pos = 0;
            emit_byte(bl, br);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::f64::consts::PI;

    /// Minimal self-contained radix-2 FFT for in-band SNR verification without external crates.
    fn fft_inplace(re: &mut [f64], im: &mut [f64]) {
        let n = re.len();
        let mut j = 0usize;
        for i in 1..n {
            let mut bit = n >> 1;
            while (j & bit) != 0 {
                j ^= bit;
                bit >>= 1;
            }
            j ^= bit;
            if i < j {
                re.swap(i, j);
                im.swap(i, j);
            }
        }
        let mut len = 2usize;
        while len <= n {
            let half = len >> 1;
            let ang = -2.0 * PI / len as f64;
            let wlen_r = ang.cos();
            let wlen_i = ang.sin();
            for i in (0..n).step_by(len) {
                let mut wr = 1.0;
                let mut wi = 0.0;
                for k in 0..half {
                    let u_r = re[i + k];
                    let u_i = im[i + k];
                    let v_r = re[i + k + half] * wr - im[i + k + half] * wi;
                    let v_i = re[i + k + half] * wi + im[i + k + half] * wr;
                    re[i + k] = u_r + v_r;
                    im[i + k] = u_i + v_i;
                    re[i + k + half] = u_r - v_r;
                    im[i + k + half] = u_i - v_i;
                    let next_wr = wr * wlen_r - wi * wlen_i;
                    wi = wr * wlen_i + wi * wlen_r;
                    wr = next_wr;
                }
            }
            len <<= 1;
        }
    }

    fn unpack_bipolar_bits(msb_bytes: &[u8]) -> Vec<f64> {
        let mut out = Vec::with_capacity(msb_bytes.len() * 8);
        for &b in msb_bytes {
            for bit in (0..8).rev() {
                out.push(if ((b >> bit) & 1) != 0 { 1.0 } else { -1.0 });
            }
        }
        out
    }

    fn ones_ratio(msb_bytes: &[u8]) -> f64 {
        let total = msb_bytes.len() as u64 * 8;
        let ones: u64 = msb_bytes.iter().map(|b| b.count_ones() as u64).sum();
        ones as f64 / total as f64
    }

    fn measure_inband_snr_db(dsd_bytes: &[u8], dsd_rate_hz: f64, f_sig_hz: f64, bw_hz: f64) -> f64 {
        let m = 1usize << 16; // 65536 bits -> ~43 Hz bin resolution at DSD64
        let bits = unpack_bipolar_bits(dsd_bytes);
        assert!(bits.len() >= m + 4096);
        let start = bits.len() - m;

        // 4-term Blackman-Harris window (sidelobes < -92 dB)
        let mut re = vec![0.0; m];
        let mut im = vec![0.0; m];
        for n in 0..m {
            let p = 2.0 * PI * n as f64 / m as f64;
            let w =
                0.35875 - 0.48829 * p.cos() + 0.14128 * (2.0 * p).cos() - 0.01168 * (3.0 * p).cos();
            re[n] = bits[start + n] * w;
        }
        fft_inplace(&mut re, &mut im);

        let k_sig = (f_sig_hz * m as f64 / dsd_rate_hz).round() as usize;
        let max_bin = (bw_hz * m as f64 / dsd_rate_hz).floor() as usize;
        let sig_lo = k_sig.saturating_sub(4).max(1);
        let sig_hi = (k_sig + 4).min(max_bin);

        let mut sig_pow = 0.0;
        let mut total_pow = 0.0;
        for k in 5..=max_bin {
            let p = re[k] * re[k] + im[k] * im[k];
            total_pow += p;
            if k >= sig_lo && k <= sig_hi {
                sig_pow += p;
            }
        }
        let noise_pow = (total_pow - sig_pow).max(1.0e-30);
        10.0 * (sig_pow / noise_pow).log10()
    }

    #[test]
    fn target_rates_and_family_selection() {
        assert_eq!(DsdTargetRate::Dsd64.rate_hz_for_input(44_100), 2_822_400);
        assert_eq!(DsdTargetRate::Dsd128.rate_hz_for_input(44_100), 5_644_800);
        assert_eq!(DsdTargetRate::Dsd256.rate_hz_for_input(44_100), 11_289_600);
        assert_eq!(DsdTargetRate::Dsd512.rate_hz_for_input(44_100), 22_579_200);

        assert_eq!(DsdTargetRate::Dsd64.rate_hz_for_input(48_000), 3_072_000);
        assert_eq!(DsdTargetRate::Dsd128.rate_hz_for_input(48_000), 6_144_000);
        assert_eq!(DsdTargetRate::Dsd256.rate_hz_for_input(96_000), 12_288_000);
        assert_eq!(DsdTargetRate::Dsd512.rate_hz_for_input(192_000), 24_576_000);

        assert_eq!(DsdTargetRate::Dsd64.dop_pcm_rate_hz(44_100), 176_400);
        assert_eq!(DsdTargetRate::Dsd128.dop_pcm_rate_hz(44_100), 352_800);
        assert_eq!(DsdTargetRate::Dsd64.dop_pcm_rate_hz(48_000), 192_000);
        assert_eq!(DsdTargetRate::Dsd64.raw_uac2_rate_hz(44_100), 88_200);
        assert_eq!(DsdTargetRate::Dsd128.raw_uac2_rate_hz(48_000), 192_000);
    }

    #[test]
    fn silence_produces_balanced_idle_pattern_no_dc_runaway() {
        for order in [ModulatorOrder::Order3, ModulatorOrder::Order5] {
            let mut m = PcmToDsdModulator::from_rates(44_100, DsdTargetRate::Dsd64, order).unwrap();
            let frames = 8192usize;
            let pcm = vec![0.0f32; frames];
            let mut out_l = vec![0u8; m.max_output_bytes_per_channel(frames)];
            let mut out_r = vec![0u8; m.max_output_bytes_per_channel(frames)];
            let written = m
                .process_planar_into(&pcm, &pcm, &mut out_l, &mut out_r)
                .unwrap();
            assert_eq!(written, frames * 8);

            let rl = ones_ratio(&out_l[..written]);
            let rr = ones_ratio(&out_r[..written]);
            assert!(
                (rl - 0.5).abs() < 0.002,
                "{order:?} left idle ratio off: {rl}"
            );
            assert!(
                (rr - 0.5).abs() < 0.002,
                "{order:?} right idle ratio off: {rr}"
            );
            assert_eq!(m.stats().stability_recoveries, 0);
        }
    }

    #[test]
    fn sine_1khz_minus_6dbfs_reconstructs_with_strong_inband_snr() {
        let frames = 2048usize; // 2048 * 64 = 131072 DSD bits (> 65536 + startup transient)
        let input_rate = 44_100.0;
        let m_fft = 1usize << 16;
        // Coherent bin nearest 1 kHz for the 65,536-bit DSD64 FFT (avoids window leakage floor).
        let k_dsd64 = (1000.0 * m_fft as f64 / 2_822_400.0).round();
        let f_sig = k_dsd64 * 2_822_400.0 / m_fft as f64;
        // Full-scale 1.0 sine scaled by DSD_HEADROOM_GAIN (0.5) => -6 dBFS modulator input.
        let left: Vec<f32> = (0..frames)
            .map(|n| (2.0 * PI * f_sig * n as f64 / input_rate).sin() as f32)
            .collect();
        let right: Vec<f32> = (0..frames)
            .map(|n| (2.0 * PI * f_sig * n as f64 / input_rate).cos() as f32)
            .collect();

        // Order 3: strong SNR at DSD64
        {
            let mut m =
                PcmToDsdModulator::from_rates(44_100, DsdTargetRate::Dsd64, ModulatorOrder::Order3)
                    .unwrap();
            let mut out_l = vec![0u8; m.max_output_bytes_per_channel(frames)];
            let mut out_r = vec![0u8; m.max_output_bytes_per_channel(frames)];
            let written = m
                .process_planar_into(&left, &right, &mut out_l, &mut out_r)
                .unwrap();
            let snr_l = measure_inband_snr_db(&out_l[..written], 2_822_400.0, f_sig, 20_000.0);
            let snr_r = measure_inband_snr_db(&out_r[..written], 2_822_400.0, f_sig, 20_000.0);
            assert!(snr_l > 80.0, "Order3 DSD64 L SNR too low: {snr_l:.1} dB");
            assert!(snr_r > 80.0, "Order3 DSD64 R SNR too low: {snr_r:.1} dB");
            assert_eq!(m.stats().stability_recoveries, 0);
        }

        // Order 5: high-resolution SNR at DSD64 and even higher at DSD128
        {
            let mut m =
                PcmToDsdModulator::from_rates(44_100, DsdTargetRate::Dsd64, ModulatorOrder::Order5)
                    .unwrap();
            let mut out_l = vec![0u8; m.max_output_bytes_per_channel(frames)];
            let mut out_r = vec![0u8; m.max_output_bytes_per_channel(frames)];
            let written = m
                .process_planar_into(&left, &right, &mut out_l, &mut out_r)
                .unwrap();
            let snr_l = measure_inband_snr_db(&out_l[..written], 2_822_400.0, f_sig, 20_000.0);
            let snr_r = measure_inband_snr_db(&out_r[..written], 2_822_400.0, f_sig, 20_000.0);
            assert!(snr_l > 110.0, "Order5 DSD64 L SNR too low: {snr_l:.1} dB");
            assert!(snr_r > 110.0, "Order5 DSD64 R SNR too low: {snr_r:.1} dB");
            assert_eq!(m.stats().stability_recoveries, 0);

            // Simple moving-average low-pass reconstruction tracks sine amplitude (~0.5 after headroom)
            let bits = unpack_bipolar_bits(&out_l[..written]);
            let peak_lpf = bits
                .as_chunks::<64>()
                .0
                .iter()
                .skip(20)
                .map(|c| c.iter().sum::<f64>() / 64.0)
                .fold(0.0f64, |acc, v| acc.max(v.abs()));
            assert!(
                peak_lpf > 0.45 && peak_lpf < 0.65,
                "unexpected reconstructed peak: {peak_lpf}"
            );
        }

        // Order 5 at DSD128 (coherent bin for 5.6448 MHz FFT)
        {
            let m_fft = 1usize << 16;
            let k_dsd128 = (1000.0 * m_fft as f64 / 5_644_800.0).round();
            let f_sig_128 = k_dsd128 * 5_644_800.0 / m_fft as f64;
            let left_128: Vec<f32> = (0..frames)
                .map(|n| (2.0 * PI * f_sig_128 * n as f64 / input_rate).sin() as f32)
                .collect();
            let right_128: Vec<f32> = (0..frames)
                .map(|n| (2.0 * PI * f_sig_128 * n as f64 / input_rate).cos() as f32)
                .collect();
            let mut m = PcmToDsdModulator::from_rates(
                44_100,
                DsdTargetRate::Dsd128,
                ModulatorOrder::Order5,
            )
            .unwrap();
            let mut out_l = vec![0u8; m.max_output_bytes_per_channel(frames)];
            let mut out_r = vec![0u8; m.max_output_bytes_per_channel(frames)];
            let written = m
                .process_planar_into(&left_128, &right_128, &mut out_l, &mut out_r)
                .unwrap();
            let snr_l = measure_inband_snr_db(&out_l[..written], 5_644_800.0, f_sig_128, 20_000.0);
            assert!(snr_l > 115.0, "Order5 DSD128 L SNR too low: {snr_l:.1} dB");
            assert_eq!(m.stats().stability_recoveries, 0);
        }
    }

    #[test]
    fn full_scale_0dbfs_step_square_sine_and_non_finite_stay_stable() {
        for order in [ModulatorOrder::Order3, ModulatorOrder::Order5] {
            let mut m = PcmToDsdModulator::from_rates(44_100, DsdTargetRate::Dsd64, order).unwrap();
            let frames = 4096usize;
            let mut left = vec![0.0f32; frames];
            let mut right = vec![0.0f32; frames];

            for n in 0..frames {
                left[n] = match n {
                    0..=511 => 1.0,
                    512..=1023 => -1.0,
                    1024..=2047 => {
                        if (n / 22) % 2 == 0 {
                            1.0
                        } else {
                            -1.0
                        }
                    }
                    2048..=3071 => (2.0 * PI * 18_000.0 * n as f64 / 44_100.0).sin() as f32,
                    3072..=3100 => f32::NAN,
                    3101..=3110 => f32::INFINITY,
                    3111..=3120 => f32::NEG_INFINITY,
                    _ => 5.0 * if n % 2 == 0 { 1.0 } else { -1.0 },
                };
                right[n] = -left[n];
            }

            let mut out_l = vec![0u8; m.max_output_bytes_per_channel(frames)];
            let mut out_r = vec![0u8; m.max_output_bytes_per_channel(frames)];
            let written = m
                .process_planar_into(&left, &right, &mut out_l, &mut out_r)
                .unwrap();
            assert_eq!(written, frames * 8);

            // Balanced overall output with no stuck all-0 or all-1 rail latch.
            let tail_l = ones_ratio(&out_l[written - 2048..written]);
            let tail_r = ones_ratio(&out_r[written - 2048..written]);
            assert!((0.4..=0.6).contains(&tail_l), "stuck L rail: {tail_l}");
            assert!((0.4..=0.6).contains(&tail_r), "stuck R rail: {tail_r}");

            // Force recovery guard with poisoned active integrator states and verify clean recovery.
            let last_idx = match order {
                ModulatorOrder::Order3 => 2,
                ModulatorOrder::Order5 => 4,
            };
            m.left.x[last_idx] = f64::NAN;
            m.right.x[last_idx] = 999.0;
            let recovery_pcm = vec![0.0f32; 512];
            let mut rec_l = vec![0u8; m.max_output_bytes_per_channel(512)];
            let mut rec_r = vec![0u8; m.max_output_bytes_per_channel(512)];
            let rw = m
                .process_planar_into(&recovery_pcm, &recovery_pcm, &mut rec_l, &mut rec_r)
                .unwrap();
            assert_eq!(rw, 512 * 8);
            assert!(m.left.x.iter().all(|v| v.is_finite()));
            assert!(m.right.x.iter().all(|v| v.is_finite()));
            assert!(m.stats().stability_recoveries >= 1);
        }
    }

    #[test]
    fn exact_output_counts_dsd64_and_dsd128_from_44k1_and_48k() {
        let frames = 441usize;
        let interleaved = vec![0.1f32; frames * 2];

        // 44.1 kHz -> DSD64: 8 bytes/ch per PCM frame, 2 raw UAC2 frames (4 words), 4 DoP frames (8 words)
        let mut m64 =
            PcmToDsdModulator::from_rates(44_100, DsdTargetRate::Dsd64, ModulatorOrder::Order5)
                .unwrap();
        assert_eq!(m64.integer_osr(), Some(64));
        assert_eq!(m64.max_output_bytes_per_channel(frames), frames * 8);
        assert_eq!(m64.max_raw_uac2_words(frames), frames * 4);
        assert_eq!(m64.max_dop_words(frames), frames * 8);

        let mut raw_out = vec![0i32; m64.max_raw_uac2_words(frames)];
        assert_eq!(
            m64.process_raw_uac2_into(&interleaved, &mut raw_out)
                .unwrap(),
            frames * 4
        );
        m64.reset();
        let mut dop_out = vec![0i32; m64.max_dop_words(frames)];
        assert_eq!(
            m64.process_dop_into(&interleaved, &mut dop_out).unwrap(),
            frames * 8
        );

        // 44.1 kHz -> DSD128: 16 bytes/ch per PCM frame, 8 raw words, 16 DoP words
        let mut m128 =
            PcmToDsdModulator::from_rates(44_100, DsdTargetRate::Dsd128, ModulatorOrder::Order5)
                .unwrap();
        assert_eq!(m128.integer_osr(), Some(128));
        assert_eq!(m128.max_output_bytes_per_channel(frames), frames * 16);
        let mut raw128 = vec![0i32; m128.max_raw_uac2_words(frames)];
        assert_eq!(
            m128.process_raw_uac2_into(&interleaved, &mut raw128)
                .unwrap(),
            frames * 8
        );
        m128.reset();
        let mut dop128 = vec![0i32; m128.max_dop_words(frames)];
        assert_eq!(
            m128.process_dop_into(&interleaved, &mut dop128).unwrap(),
            frames * 16
        );

        // Higher PCM input rates still lock cleanly
        for &(in_rate, target, expected_osr) in &[
            (48_000, DsdTargetRate::Dsd64, 64),
            (88_200, DsdTargetRate::Dsd64, 32),
            (96_000, DsdTargetRate::Dsd128, 64),
            (176_400, DsdTargetRate::Dsd256, 64),
            (192_000, DsdTargetRate::Dsd256, 64),
            (352_800, DsdTargetRate::Dsd64, 8),
            (384_000, DsdTargetRate::Dsd512, 64),
        ] {
            let m = PcmToDsdModulator::from_rates(in_rate, target, ModulatorOrder::Order5).unwrap();
            assert_eq!(m.integer_osr(), Some(expected_osr));
        }
    }

    #[test]
    fn dop_and_raw_uac2_packing_matches_dsd_rs_layout_and_chunks() {
        let frames = 128usize;
        let interleaved: Vec<f32> = (0..frames * 2)
            .map(|i| ((i as f64 * 0.13).sin() * 0.6) as f32)
            .collect();

        // Reference planar bytes
        let mut mp =
            PcmToDsdModulator::from_rates(44_100, DsdTargetRate::Dsd64, ModulatorOrder::Order5)
                .unwrap();
        let mut pl = vec![0u8; mp.max_output_bytes_per_channel(frames)];
        let mut pr = vec![0u8; mp.max_output_bytes_per_channel(frames)];
        let nb = mp
            .process_interleaved_planar_into(&interleaved, &mut pl, &mut pr)
            .unwrap();

        // Raw UAC2 single-shot matches exact `i32::from_le_bytes` packing of planar bytes
        let mut mr = PcmToDsdModulator::new(
            DsdModulatorConfig::new(44_100, DsdTargetRate::Dsd64)
                .with_output_format(DsdOutputFormat::RawUac2I32),
        )
        .unwrap();
        let mut raw = vec![0i32; mr.max_raw_uac2_words(frames)];
        let nr = mr.process_into(&interleaved, &mut raw).unwrap();
        assert_eq!(nr, nb / 2);
        for f in 0..(nb / 4) {
            let idx = f * 4;
            assert_eq!(
                raw[f * 2],
                i32::from_le_bytes([pl[idx], pl[idx + 1], pl[idx + 2], pl[idx + 3]])
            );
            assert_eq!(
                raw[f * 2 + 1],
                i32::from_le_bytes([pr[idx], pr[idx + 1], pr[idx + 2], pr[idx + 3]])
            );
        }

        // DoP matches alternating 0x05 / 0xFA markers and chunked processing matches single-shot
        let mut md = PcmToDsdModulator::new(
            DsdModulatorConfig::new(44_100, DsdTargetRate::Dsd64)
                .with_output_format(DsdOutputFormat::Dop24In32),
        )
        .unwrap();
        let mut dop = vec![0i32; md.max_dop_words(frames)];
        let nd = md.process_into(&interleaved, &mut dop).unwrap();
        assert_eq!(nd, nb);
        for f in 0..(nb / 2) {
            let marker = if f % 2 == 0 {
                DOP_MARKER_EVEN
            } else {
                DOP_MARKER_ODD
            };
            let idx = f * 2;
            assert_eq!(dop[f * 2], pack_dop_word_i32(pl[idx], pl[idx + 1], marker));
            assert_eq!(
                dop[f * 2 + 1],
                pack_dop_word_i32(pr[idx], pr[idx + 1], marker)
            );
            assert_eq!(((dop[f * 2] as u32) >> 24) as u8, marker);
            assert_eq!(dop[f * 2] & 0xFF, 0);
        }

        // Chunked DoP processing matches single-shot bit-for-bit
        md.reset();
        let mut dop_chunked = Vec::with_capacity(nd);
        let mut scratch = vec![0i32; 64];
        for chunk in interleaved.chunks(14) {
            let w = md.process_into(chunk, &mut scratch).unwrap();
            dop_chunked.extend_from_slice(&scratch[..w]);
        }
        assert_eq!(dop_chunked, dop);
    }

    #[test]
    fn fractional_cross_family_48k_to_44k1_dsd64_is_exact_over_one_second() {
        let mut m = PcmToDsdModulator::new(
            DsdModulatorConfig::new(48_000, DsdTargetRate::Dsd64)
                .with_exact_target_rate_hz(2_822_400),
        )
        .unwrap();
        assert!(m.integer_osr().is_none());
        let mut out_l = vec![0u8; 4096];
        let mut out_r = vec![0u8; 4096];
        let mut total_bytes = 0usize;
        let chunk = vec![0.0f32; 256]; // 128 stereo frames
        for _ in 0..(48_000 / 128) {
            total_bytes += m
                .process_interleaved_planar_into(&chunk, &mut out_l, &mut out_r)
                .unwrap();
        }
        // Exactly 1 second of 2.8224 MHz DSD = 352,800 bytes per channel (zero drift).
        assert_eq!(total_bytes, 2_822_400 / 8);
        assert_eq!(m.stats().output_bits_per_channel, 2_822_400);
        assert_eq!(m.stats().stability_recoveries, 0);
    }

    #[test]
    fn reset_and_error_guards() {
        assert!(matches!(
            PcmToDsdModulator::from_rates(0, DsdTargetRate::Dsd64, ModulatorOrder::Order5),
            Err(DsdModulatorError::InvalidInputRate(0))
        ));
        assert!(matches!(
            PcmToDsdModulator::new(
                DsdModulatorConfig::new(44_100, DsdTargetRate::Dsd64)
                    .with_exact_target_rate_hz(10_000)
            ),
            Err(DsdModulatorError::UnsupportedRatio { .. })
        ));

        let mut m =
            PcmToDsdModulator::from_rates(44_100, DsdTargetRate::Dsd64, ModulatorOrder::Order5)
                .unwrap();
        let pcm = [0.25f32, -0.25, 0.5, -0.5];
        let mut tiny = [0i32; 2];
        assert!(matches!(
            m.process_raw_uac2_into(&pcm, &mut tiny),
            Err(DsdModulatorError::BufferTooSmall {
                required: 8,
                provided: 2
            })
        ));
        // Failed call did not mutate frame counters.
        assert_eq!(m.stats().input_frames, 0);

        let mut out_a = vec![0i32; m.max_raw_uac2_words(2)];
        let mut out_b = vec![0i32; m.max_raw_uac2_words(2)];
        assert_eq!(m.process_raw_uac2_into(&pcm, &mut out_a).unwrap(), 8);
        m.reset();
        assert_eq!(m.stats().input_frames, 0);
        assert_eq!(m.process_raw_uac2_into(&pcm, &mut out_b).unwrap(), 8);
        assert_eq!(out_a, out_b);
    }
}
