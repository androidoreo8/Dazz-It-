//! Single-channel REW text or frequency/SPL CSV. Normalize at 1 kHz
//! and interpolate on the editor's logarithmic axis. Never extrapolate.
use crate::api::PlayerError;
pub fn curve(text: &str) -> Result<Vec<f32>, PlayerError> {
    let invalid = || PlayerError::InvalidPreset {
        msg: "Expected ascending frequency and dB columns spanning 1 kHz".into(),
    };
    let mut rows = Vec::new();
    for line in text.lines() {
        let line = line.trim().trim_start_matches('\u{feff}');
        if line.starts_with(['#', '*', ';']) {
            continue;
        }
        let mut cells = line
            .split(|c: char| c.is_whitespace() || c == ',' || c == ';')
            .filter(|x| !x.is_empty());
        let Some(hz) = cells.next().and_then(|v| v.parse::<f32>().ok()) else {
            continue;
        };
        if hz == 0. {
            continue;
        }
        let db = cells
            .next()
            .and_then(|v| v.parse::<f32>().ok())
            .ok_or_else(invalid)?;
        if !hz.is_finite()
            || hz < 0.
            || !db.is_finite()
            || db.abs() > 300.
            || rows.last().is_some_and(|&(x, _)| x >= hz)
        {
            return Err(invalid());
        }
        rows.push((hz, db));
    }
    if rows.len() < 3 || rows[0].0 >= 1000. || rows[rows.len() - 1].0 <= 1000. {
        return Err(invalid());
    }
    let at = |hz: f32| {
        if hz < rows[0].0 || hz > rows[rows.len() - 1].0 {
            return f32::NAN;
        }
        let i = rows.partition_point(|p| p.0 < hz).max(1);
        let (x, a) = rows[i - 1];
        let (y, b) = rows[i];
        a + (b - a) * (hz / x).ln() / (y / x).ln()
    };
    let base = at(1000.);
    Ok((0..=120)
        .map(|i| at((20. * 10f32.powf(i as f32 / 40.)).min(20000.)) - base)
        .collect())
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn rew_and_csv_match() {
        let a = curve("* Hz SPL phase\n20 86 1\n1000 80 0\n20000 74 0").unwrap();
        let b = curve("Hz,dB\n20,6\n1000,0\n20000,-6").unwrap();
        assert!(a.iter().zip(b).all(|(x, y)| (x - y).abs() < 0.0001));
        assert_eq!((a.len(), a[0], a[120]), (121, 6., -6.));
        assert!(curve("20 1\n5 0\n20000 1").is_err());
    }
}
