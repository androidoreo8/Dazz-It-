//! Bounded matching pursuit on measured log-frequency points. Advanced mode
//! adds shelf candidates and cyclic residual refitting, retaining improvements only.
use super::{biquad::Biquad, peq::MAX_BANDS};
use crate::api::{FilterKind, FitOptions, FitResult, PeqBand, PeqPreset, PlayerError};
type Grid = Vec<(f64, f64)>;
fn error(g: &Grid) -> f64 {
    g.iter().map(|(_, v)| v * v).sum()
}
fn apply(g: &mut Grid, b: &PeqBand, sign: f64) {
    let f = Biquad::design(
        b.kind,
        48000.,
        b.freq_hz as f64,
        b.gain_db as f64,
        b.q as f64,
    )
    .unwrap();
    for (x, y) in g {
        *y -= sign * f.response_db(48000., *x);
    }
}
fn best(g: &Grid, o: &FitOptions, old: Option<&PeqBand>) -> Option<PeqBand> {
    let mut result = old.cloned();
    let mut score = error(g);
    if let Some(b) = old {
        let mut t = g.clone();
        apply(&mut t, b, 1.);
        score = error(&t);
    }
    let peak = g
        .iter()
        .max_by(|a, b| a.1.abs().total_cmp(&b.1.abs()))
        .unwrap()
        .0;
    let mut centers = vec![peak];
    if o.advanced {
        centers.extend([
            peak * 0.94,
            peak * 1.06,
            old.map_or(peak, |b| b.freq_hz as f64),
        ]);
    }
    for kind in [
        FilterKind::Peaking,
        FilterKind::LowShelf,
        FilterKind::HighShelf,
    ] {
        let shelf = kind != FilterKind::Peaking;
        if shelf && !(o.advanced && o.shelves) {
            continue;
        }
        let freqs = if shelf {
            g.iter().step_by(12).map(|p| p.0).collect()
        } else {
            centers.clone()
        };
        for hz in freqs {
            if hz < o.low_hz as f64 || hz > o.high_hz as f64 {
                continue;
            }
            let steps = if o.advanced { 9 } else { 4 };
            for n in 0..=steps {
                let q = (o.min_q * (o.max_q / o.min_q).powf(n as f32 / steps as f32))
                    .clamp(o.min_q, o.max_q);
                if shelf && q > 1. {
                    continue;
                }
                let unit = Biquad::design(kind, 48000., hz, 1., q as f64).unwrap();
                let (mut dot, mut norm) = (0., 0.);
                for &(x, y) in g {
                    let v = unit.response_db(48000., x);
                    dot += v * y;
                    norm += v * v;
                }
                let gain = ((dot / norm.max(1e-10)) as f32).clamp(-o.cut_db, o.boost_db);
                if gain.abs() < 0.02 {
                    continue;
                }
                let band = PeqBand {
                    kind,
                    enabled: true,
                    freq_hz: hz as f32,
                    gain_db: gain,
                    q,
                };
                let mut t = g.clone();
                apply(&mut t, &band, 1.);
                let e = error(&t);
                if e + 1e-6 < score {
                    score = e;
                    result = Some(band);
                }
            }
        }
    }
    result
}
pub fn fit(m: &[f32], target: &[f32], o: &FitOptions) -> Result<FitResult, PlayerError> {
    let invalid = |msg: &str| PlayerError::InvalidPreset { msg: msg.into() };
    if m.len() != 121
        || target.len() != 121
        || !(1..=MAX_BANDS as u32).contains(&o.bands)
        || !(20.0..20000.).contains(&o.low_hz)
        || !(o.low_hz..=20000.).contains(&o.high_hz)
        || !(0.05..=100.).contains(&o.min_q)
        || !(o.min_q..=100.).contains(&o.max_q)
        || !(0.0..=40.).contains(&o.cut_db)
        || !(0.0..=40.).contains(&o.boost_db)
        || !(0.01..=1.).contains(&o.strength)
    {
        return Err(invalid(
            "Check frequency, Q, gain, strength and band limits",
        ));
    }
    let mut g: Grid = m
        .iter()
        .zip(target)
        .enumerate()
        .filter_map(|(i, (a, b))| {
            let x = 20. * 10f64.powf(i as f64 / 40.);
            let y = (b - a) * o.strength;
            (x >= o.low_hz as f64 && x <= o.high_hz as f64 && y.is_finite())
                .then_some((x, y as f64))
        })
        .collect();
    if g.len() < 4 {
        return Err(invalid("Insufficient overlapping measurement points"));
    }
    let rms = |g: &Grid| (error(g) / g.len() as f64).sqrt() as f32;
    let before_db = rms(&g);
    let mut bands = Vec::new();
    for _ in 0..o.bands {
        let Some(b) = best(&g, o, None) else { break };
        apply(&mut g, &b, 1.);
        bands.push(b);
    }
    if o.advanced {
        for _ in 0..2 {
            for b in &mut bands {
                apply(&mut g, b, -1.);
                *b = best(&g, o, Some(b)).unwrap();
                apply(&mut g, b, 1.);
            }
        }
    }
    if bands.is_empty() {
        return Err(invalid("No useful correction within these limits"));
    }
    Ok(FitResult {
        before_db,
        after_db: rms(&g),
        preset: PeqPreset {
            name: "AutoEQ".into(),
            preamp_db: 0.,
            bands,
        },
    })
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn bounds_and_improvement() {
        let mut o = FitOptions {
            advanced: false,
            shelves: true,
            bands: 5,
            low_hz: 40.,
            high_hz: 8000.,
            min_q: 0.3,
            max_q: 4.,
            cut_db: 5.,
            boost_db: 2.,
            strength: 1.,
        };
        let m: Vec<_> = (0..121).map(|i| if i < 50 { 4. } else { 0. }).collect();
        for advanced in [false, true] {
            o.advanced = advanced;
            let f = fit(&m, &[0.; 121], &o).unwrap();
            assert!(f.after_db < f.before_db);
            assert!(f.preset.bands.len() <= 5);
            for b in f.preset.bands {
                assert!(advanced || b.kind == FilterKind::Peaking);
                assert!((40.0..=8000.).contains(&b.freq_hz));
                assert!((0.3..=4.).contains(&b.q));
                assert!((-5.0..=2.).contains(&b.gain_db));
            }
        }
        o.min_q = f32::NAN;
        assert!(fit(&m, &[0.; 121], &o).is_err());
    }
}
