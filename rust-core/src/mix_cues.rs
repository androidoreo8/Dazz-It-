//! Bounded edge scans on the analysis worker, never on the output thread.
use crate::decode::DecodeSession;

#[derive(uniffi::Record, Debug, Clone)]
pub struct MixEdges {
    pub trim_start_ms: u64,
    pub trim_end_ms: u64,
}

fn audible(samples: &[f32]) -> bool {
    // A peak guard protects quiet, short transients inside a 10 ms window.
    let energy: f32 = samples.iter().map(|v| v * v).sum();
    energy > 1e-7 * samples.len() as f32 || samples.iter().any(|v| v.abs() > 0.003)
}

fn scan(session: &mut DecodeSession) -> Option<MixEdges> {
    let format = session.format();
    let duration = format.duration_ms?;
    let hop = (format.sample_rate as usize / 100).max(1);
    let mut start = None;
    while session.position_ms() < duration.min(25_000) {
        let t = session.position_ms();
        let block = session.read_f32(hop).ok()?;
        if block.is_empty() {
            break;
        }
        if audible(&block) {
            start = Some(t.saturating_sub(40));
            break;
        }
    }
    let start = start?;
    let target = duration.saturating_sub(30_000);
    if target > session.position_ms() {
        let actual = session.seek_ms(target).ok()?;
        if actual.abs_diff(target) > 2_000 {
            return None;
        }
    }
    let mut end = None;
    while session.position_ms() < duration {
        let block = session.read_f32(hop).ok()?;
        if block.is_empty() {
            break;
        }
        if audible(&block) {
            end = Some(session.position_ms());
        }
    }
    let end = end?.saturating_add(80).min(duration);
    (end > start + 1000).then_some(MixEdges {
        trim_start_ms: start,
        trim_end_ms: end,
    })
}

/// Takes ownership of an independently opened file descriptor.
pub fn analyze_mix_edges(fd: i32) -> Option<MixEdges> {
    scan(&mut DecodeSession::open_fd(fd, None).ok()?)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn preserves_transients_but_rejects_the_noise_floor() {
        let mut block = [0.00001; 960];
        assert!(!audible(&block));
        block[300] = 0.005;
        assert!(audible(&block));
    }
}
