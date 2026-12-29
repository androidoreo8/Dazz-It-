//! Clean-room PCM dithering (TPDF, RPDF, High-Pass TPDF, 2nd-order noise-shaped)
//! converting interleaved `f32` samples to signed little-endian `i16`, packed `i24`, or `i32` bytes.
//! Math matches `DitherEngine.kt` with `f64` scaling/error-feedback precision so 24-bit and 32-bit
//! quantization never loses sub-LSB dither to `f32` rounding.

const SCALE_16: f64 = 32_768.0;
const MIN_16: i64 = -32_768;
const MAX_16: i64 = 32_767;

const SCALE_24: f64 = 8_388_608.0;
const MIN_24: i64 = -8_388_608;
const MAX_24: i64 = 8_388_607;

const SCALE_32: f64 = 2_147_483_648.0;
const MIN_32: i64 = -2_147_483_648;
const MAX_32: i64 = 2_147_483_647;

const DEFAULT_SEED: u64 = 0x5EED_DA22_1701;
const SEED_MULT: u64 = 0x9E37_79B9_7F4A_7C15;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum DitherShape {
    #[default]
    Tpdf,
    Rpdf,
    HighPassTpdf,
    NoiseShaped,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum DitherBitDepth {
    #[default]
    Auto,
    Bit16,
    Bit24,
    Bit32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct DitherSettings {
    pub enabled: bool,
    pub shape: DitherShape,
    pub bit_depth: DitherBitDepth,
}

/// Resolves the target PCM bit depth when dithering is enabled, or `None` if bypassed.
pub fn resolve_target_bit_depth(settings: DitherSettings, source_bit_depth: u16) -> Option<u16> {
    if !settings.enabled {
        return None;
    }
    Some(match settings.bit_depth {
        DitherBitDepth::Bit16 => 16,
        DitherBitDepth::Bit24 => 24,
        DitherBitDepth::Bit32 => 32,
        DitherBitDepth::Auto => {
            if source_bit_depth <= 16 {
                16
            } else if source_bit_depth <= 24 {
                24
            } else {
                32
            }
        }
    })
}

/// Per-channel deterministic Xorshift64 PRNG and error-feedback state.
#[derive(Debug, Clone, Copy)]
pub struct DitherState {
    initial_seed: u64,
    state: u64,
    prev_uniform: f64,
    err1: f64,
    err2: f64,
}

impl DitherState {
    pub fn new(seed: u64) -> Self {
        let initial_seed = if seed != 0 { seed } else { SEED_MULT };
        Self {
            initial_seed,
            state: initial_seed,
            prev_uniform: 0.0,
            err1: 0.0,
            err2: 0.0,
        }
    }

    pub fn reset(&mut self) {
        self.state = self.initial_seed;
        self.prev_uniform = 0.0;
        self.err1 = 0.0;
        self.err2 = 0.0;
    }

    /// Uniform value in `[0.0, 1.0)`.
    #[inline]
    fn next_uniform_01(&mut self) -> f64 {
        let mut x = self.state;
        x ^= x << 13;
        x ^= x >> 7;
        x ^= x << 17;
        self.state = x;
        let bits24 = (x >> 40) & 0xFF_FFFF;
        bits24 as f64 / 16_777_216.0
    }

    /// Triangular PDF dither in `(-1.0, +1.0)` LSB units (zero mean, variance 1/6).
    #[inline]
    pub fn next_triangular_lsb(&mut self) -> f64 {
        self.next_uniform_01() - self.next_uniform_01()
    }

    /// Rectangular PDF dither in `[-0.5, +0.5)` LSB units.
    #[inline]
    pub fn next_rectangular_lsb(&mut self) -> f64 {
        self.next_uniform_01() - 0.5
    }

    /// First-order high-pass TPDF dither in `(-1.0, +1.0)` LSB units.
    #[inline]
    pub fn next_high_pass_triangular_lsb(&mut self) -> f64 {
        let cur = self.next_uniform_01();
        let hp = cur - self.prev_uniform;
        self.prev_uniform = cur;
        hp
    }

    /// Quantizes a sample already scaled into LSB units using the selected dither shape.
    #[inline]
    pub fn quantize_lsb(
        &mut self,
        scaled: f64,
        shape: DitherShape,
        min_int: i64,
        max_int: i64,
    ) -> i64 {
        let q = match shape {
            DitherShape::Tpdf => (scaled + self.next_triangular_lsb()).round(),
            DitherShape::Rpdf => (scaled + self.next_rectangular_lsb()).round(),
            DitherShape::HighPassTpdf => (scaled + self.next_high_pass_triangular_lsb()).round(),
            DitherShape::NoiseShaped => {
                // 2nd-order psychoacoustic error feedback shifting noise away from 2–5 kHz.
                let shaped = scaled + (1.62 * self.err1) - (0.68 * self.err2);
                let dithered = shaped + self.next_triangular_lsb() * 0.5;
                let rounded = dithered.round().clamp(min_int as f64, max_int as f64);
                let err = (shaped - rounded).clamp(-1.5, 1.5);
                self.err2 = self.err1;
                self.err1 = err;
                rounded
            }
        };
        q.clamp(min_int as f64, max_int as f64) as i64
    }
}

/// Zero-allocation multi-channel PCM dither and integer byte-packing converter.
pub struct PcmDither {
    channels: usize,
    states: Vec<DitherState>,
}

impl PcmDither {
    pub fn new(channels: usize) -> Self {
        let count = channels.max(1);
        let states = (0..count)
            .map(|idx| DitherState::new(DEFAULT_SEED ^ ((idx as u64 + 1).wrapping_mul(SEED_MULT))))
            .collect();
        Self {
            channels: count,
            states,
        }
    }

    pub fn reset(&mut self) {
        for state in &mut self.states {
            state.reset();
        }
    }

    #[inline]
    fn sanitize(sample: f32) -> f64 {
        if sample.is_finite() {
            f64::from(sample.clamp(-1.0, 1.0))
        } else {
            0.0
        }
    }

    /// Converts interleaved `f32` samples to signed little-endian `i16` bytes.
    /// Returns the number of bytes written.
    pub fn f32_to_i16_le(&mut self, samples: &[f32], shape: DitherShape, out: &mut [u8]) -> usize {
        self.convert_i16_le(samples, true, shape, out)
    }

    /// Converts interleaved `f32` samples to signed little-endian `i16` bytes,
    /// optionally bypassing dither (straight rounding).
    pub fn convert_i16_le(
        &mut self,
        samples: &[f32],
        enabled: bool,
        shape: DitherShape,
        out: &mut [u8],
    ) -> usize {
        let max_samples = samples.len().min(out.len() / 2);
        let mut ch = 0usize;
        for (idx, &sample) in samples.iter().take(max_samples).enumerate() {
            let scaled = Self::sanitize(sample) * SCALE_16;
            let q = if enabled {
                self.states[ch].quantize_lsb(scaled, shape, MIN_16, MAX_16) as i16
            } else {
                scaled.round().clamp(MIN_16 as f64, MAX_16 as f64) as i16
            };
            let dst = idx * 2;
            out[dst..dst + 2].copy_from_slice(&q.to_le_bytes());
            ch += 1;
            if ch == self.channels {
                ch = 0;
            }
        }
        max_samples * 2
    }

    /// Converts interleaved `f32` samples to packed signed little-endian 24-bit bytes (3 bytes/sample).
    /// Returns the number of bytes written.
    pub fn f32_to_i24_le(&mut self, samples: &[f32], shape: DitherShape, out: &mut [u8]) -> usize {
        self.convert_i24_le(samples, true, shape, out)
    }

    /// Converts interleaved `f32` samples to packed signed little-endian 24-bit bytes,
    /// optionally bypassing dither (straight rounding).
    pub fn convert_i24_le(
        &mut self,
        samples: &[f32],
        enabled: bool,
        shape: DitherShape,
        out: &mut [u8],
    ) -> usize {
        let max_samples = samples.len().min(out.len() / 3);
        let mut ch = 0usize;
        for (idx, &sample) in samples.iter().take(max_samples).enumerate() {
            let scaled = Self::sanitize(sample) * SCALE_24;
            let q = if enabled {
                self.states[ch].quantize_lsb(scaled, shape, MIN_24, MAX_24) as i32
            } else {
                scaled.round().clamp(MIN_24 as f64, MAX_24 as f64) as i32
            };
            let bytes = q.to_le_bytes();
            let dst = idx * 3;
            out[dst..dst + 3].copy_from_slice(&bytes[..3]);
            ch += 1;
            if ch == self.channels {
                ch = 0;
            }
        }
        max_samples * 3
    }

    /// Converts interleaved `f32` samples to signed little-endian `i32` bytes (4 bytes/sample).
    /// Returns the number of bytes written.
    pub fn f32_to_i32_le(&mut self, samples: &[f32], shape: DitherShape, out: &mut [u8]) -> usize {
        self.convert_i32_le(samples, true, shape, out)
    }

    /// Converts interleaved `f32` samples to signed little-endian `i32` bytes,
    /// optionally bypassing dither (straight rounding).
    pub fn convert_i32_le(
        &mut self,
        samples: &[f32],
        enabled: bool,
        shape: DitherShape,
        out: &mut [u8],
    ) -> usize {
        let max_samples = samples.len().min(out.len() / 4);
        let mut ch = 0usize;
        for (idx, &sample) in samples.iter().take(max_samples).enumerate() {
            let scaled = Self::sanitize(sample) * SCALE_32;
            let q = if enabled {
                self.states[ch].quantize_lsb(scaled, shape, MIN_32, MAX_32) as i32
            } else {
                scaled.round().clamp(MIN_32 as f64, MAX_32 as f64) as i32
            };
            let dst = idx * 4;
            out[dst..dst + 4].copy_from_slice(&q.to_le_bytes());
            ch += 1;
            if ch == self.channels {
                ch = 0;
            }
        }
        max_samples * 4
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn decode_i16_le(bytes: &[u8]) -> Vec<i16> {
        bytes
            .as_chunks::<2>()
            .0
            .iter()
            .map(|&b| i16::from_le_bytes(b))
            .collect()
    }

    fn decode_i24_le(bytes: &[u8]) -> Vec<i32> {
        bytes
            .as_chunks::<3>()
            .0
            .iter()
            .map(|&b| {
                let raw = (b[0] as u32) | ((b[1] as u32) << 8) | ((b[2] as u32) << 16);
                if raw & 0x0080_0000 != 0 {
                    (raw | 0xFF00_0000) as i32
                } else {
                    raw as i32
                }
            })
            .collect()
    }

    fn decode_i32_le(bytes: &[u8]) -> Vec<i32> {
        bytes
            .as_chunks::<4>()
            .0
            .iter()
            .map(|&b| i32::from_le_bytes(b))
            .collect()
    }

    #[test]
    fn tpdf_rpdf_hp_and_noise_shaped_stay_within_quantization_bounds() {
        let input = vec![0.0f32; 8_000];
        let mut out16 = vec![0u8; input.len() * 2];
        let mut out24 = vec![0u8; input.len() * 3];
        let mut out32 = vec![0u8; input.len() * 4];

        for shape in [
            DitherShape::Tpdf,
            DitherShape::Rpdf,
            DitherShape::HighPassTpdf,
            DitherShape::NoiseShaped,
        ] {
            let mut d = PcmDither::new(2);
            let n16 = d.f32_to_i16_le(&input, shape, &mut out16);
            assert_eq!(n16, out16.len());
            let max_lsb = if shape == DitherShape::NoiseShaped {
                3
            } else {
                1
            };
            let vals16 = decode_i16_le(&out16);
            assert!(
                vals16.iter().all(|&v| v.unsigned_abs() <= max_lsb),
                "shape {shape:?} exceeded ±{max_lsb} LSB"
            );
            let mean: f64 = vals16.iter().map(|&v| f64::from(v)).sum::<f64>() / vals16.len() as f64;
            assert!(mean.abs() < 0.08, "shape {shape:?} mean {mean}");

            let n24 = d.f32_to_i24_le(&input, shape, &mut out24);
            assert_eq!(n24, out24.len());
            assert!(decode_i24_le(&out24)
                .iter()
                .all(|&v| v.abs() <= max_lsb as i32));

            let n32 = d.f32_to_i32_le(&input, shape, &mut out32);
            assert_eq!(n32, out32.len());
            assert!(decode_i32_le(&out32)
                .iter()
                .all(|&v| v.abs() <= max_lsb as i32));
        }
    }

    #[test]
    fn full_scale_and_non_finite_samples_clamp_cleanly() {
        let samples = [
            -2.0f32,
            -1.0,
            0.0,
            1.0,
            2.0,
            f32::NAN,
            f32::INFINITY,
            f32::NEG_INFINITY,
        ];
        let mut d = PcmDither::new(2);

        let mut b16 = vec![0u8; samples.len() * 2];
        d.convert_i16_le(&samples, false, DitherShape::Tpdf, &mut b16);
        assert_eq!(
            decode_i16_le(&b16),
            vec![-32768, -32768, 0, 32767, 32767, 0, 0, 0]
        );

        let mut b24 = vec![0u8; samples.len() * 3];
        d.convert_i24_le(&samples, false, DitherShape::Tpdf, &mut b24);
        assert_eq!(
            decode_i24_le(&b24),
            vec![-8_388_608, -8_388_608, 0, 8_388_607, 8_388_607, 0, 0, 0]
        );

        let mut b32 = vec![0u8; samples.len() * 4];
        d.convert_i32_le(&samples, false, DitherShape::Tpdf, &mut b32);
        assert_eq!(
            decode_i32_le(&b32),
            vec![i32::MIN, i32::MIN, 0, i32::MAX, i32::MAX, 0, 0, 0]
        );
    }

    #[test]
    fn high_pass_and_noise_shaped_shift_energy_above_dc() {
        // Use a half-LSB fractional offset so quantization and error feedback are actively engaged.
        let target_lsb = 0.5f64;
        let input = vec![(target_lsb / SCALE_16) as f32; 4_000];
        let mut out = vec![0u8; input.len() * 2];
        let mut diff_energy = |shape: DitherShape| {
            let mut d = PcmDither::new(1);
            d.f32_to_i16_le(&input, shape, &mut out);
            let vals = decode_i16_le(&out);
            let var: f64 = vals
                .iter()
                .map(|&v| (f64::from(v) - target_lsb).powi(2))
                .sum();
            let hf: f64 = vals
                .windows(2)
                .map(|w| (f64::from(w[1]) - f64::from(w[0])).powi(2))
                .sum();
            assert!(var > 0.0, "shape {shape:?} produced zero error variance");
            hf / var
        };
        let tpdf = diff_energy(DitherShape::Tpdf);
        let hp = diff_energy(DitherShape::HighPassTpdf);
        let shaped = diff_energy(DitherShape::NoiseShaped);
        assert!(hp > tpdf, "hp={hp} tpdf={tpdf}");
        assert!(shaped > tpdf, "shaped={shaped} tpdf={tpdf}");
    }

    #[test]
    fn short_output_buffer_never_panics_and_reset_is_deterministic() {
        let input = [0.1f32, -0.2, 0.3, -0.4];
        let mut short = [0u8; 5];
        let mut d = PcmDither::new(2);
        assert_eq!(d.f32_to_i16_le(&input, DitherShape::Tpdf, &mut short), 4);
        assert_eq!(d.f32_to_i24_le(&input, DitherShape::Tpdf, &mut short), 3);
        assert_eq!(d.f32_to_i32_le(&input, DitherShape::Tpdf, &mut short), 4);

        let mut a = vec![0u8; 16];
        let mut b = vec![0u8; 16];
        d.reset();
        d.f32_to_i16_le(&input, DitherShape::NoiseShaped, &mut a);
        d.reset();
        d.f32_to_i16_le(&input, DitherShape::NoiseShaped, &mut b);
        assert_eq!(a, b);
    }

    #[test]
    fn resolve_target_bit_depth_matches_policy() {
        assert_eq!(
            resolve_target_bit_depth(DitherSettings::default(), 16),
            None
        );
        let auto = DitherSettings {
            enabled: true,
            shape: DitherShape::Tpdf,
            bit_depth: DitherBitDepth::Auto,
        };
        assert_eq!(resolve_target_bit_depth(auto, 16), Some(16));
        assert_eq!(resolve_target_bit_depth(auto, 24), Some(24));
        assert_eq!(resolve_target_bit_depth(auto, 32), Some(32));
        let fixed = DitherSettings {
            enabled: true,
            shape: DitherShape::NoiseShaped,
            bit_depth: DitherBitDepth::Bit24,
        };
        assert_eq!(resolve_target_bit_depth(fixed, 16), Some(24));
    }
}
