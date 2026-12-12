//! A440 -> A432 varispeed. Advance exactly 54 source frames per 55 output
//! frames, retaining the fractional phase and FIR history across decoder blocks.
pub trait Sample: Copy {
    fn to_float(self) -> f64;
    fn from_float(v: f64) -> Self;
}
impl Sample for f32 {
    fn to_float(self) -> f64 {
        self as f64
    }
    fn from_float(v: f64) -> Self {
        v as f32
    }
}
impl Sample for i32 {
    fn to_float(self) -> f64 {
        self as f64
    }
    fn from_float(v: f64) -> Self {
        v.round() as i32
    }
}

const N: usize = 48;
pub struct Tuner {
    bank: Vec<[f64; N]>,
    buffer: Vec<[f64; 2]>,
    cursor: usize,
}
impl Default for Tuner {
    fn default() -> Self {
        use std::f64::consts::PI;
        let bank = (0..55)
            .map(|phase| {
                let mut weights: [f64; N] = std::array::from_fn(|i| {
                    let x = (i as f64 - 23. - phase as f64 / 55.) * PI;
                    let w = x / 24.;
                    let window = 0.42 + 0.5 * w.cos() + 0.08 * (2. * w).cos();
                    if x == 0. {
                        1.
                    } else {
                        window * x.sin() / x
                    }
                });
                let norm: f64 = weights.iter().sum();
                weights.iter_mut().for_each(|v| *v /= norm);
                weights
            })
            .collect();
        Self {
            bank,
            buffer: vec![[0.; 2]; 23],
            cursor: 0,
        }
    }
}
impl Tuner {
    pub fn push<S: Sample>(&mut self, input: &[S], end: bool) -> Vec<S> {
        self.buffer.extend(
            input
                .as_chunks::<2>()
                .0
                .iter()
                .map(|p| [p[0].to_float(), p[1].to_float()]),
        );
        if end {
            self.buffer.extend([[0.; 2]; 24]);
        }
        let mut output = Vec::with_capacity(input.len() * 55 / 54 + 52);
        while self.cursor / 55 + N <= self.buffer.len() {
            let mut acc = [0.; 2];
            for (p, w) in self.buffer[self.cursor / 55..]
                .iter()
                .zip(&self.bank[self.cursor % 55])
            {
                acc[0] += p[0] * w;
                acc[1] += p[1] * w;
            }
            output.extend(acc.map(S::from_float));
            self.cursor += 54;
        }
        self.buffer.drain(..self.cursor / 55);
        self.cursor %= 55;
        output
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn a440_becomes_432_in_both_channels_across_odd_blocks() {
        let frames: Vec<f32> = (0..48000)
            .flat_map(|i| {
                let v = (std::f64::consts::TAU * 440. * i as f64 / 48000.).sin() as f32;
                [v, -v]
            })
            .collect();
        let mut t = Tuner::default();
        let mut out: Vec<_> = frames.chunks(254).flat_map(|x| t.push(x, false)).collect();
        out.extend(t.push::<f32>(&[], true));
        assert_eq!(out.len(), 2 * (48000usize * 55).div_ceil(54));
        for i in 100..48000 {
            let want = (std::f64::consts::TAU * 432. * i as f64 / 48000.).sin() as f32;
            assert!((out[2 * i] - want).abs() < 0.0001);
            assert_eq!(out[2 * i], -out[2 * i + 1]);
        }
    }
    #[test]
    fn integer_stream_has_no_cumulative_drift() {
        let out = Tuner::default().push(&[100i32; 1080], true);
        assert_eq!(out.len(), 1100);
        assert!(out[100..1000].iter().all(|&v| v == 100));
    }
}
