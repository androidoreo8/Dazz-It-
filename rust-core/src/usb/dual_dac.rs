//! Dual-DAC master-clock handoff planner (pure building block).
//! Keeps `rust-core/src/fidelity.rs` untouched; provides phase-aligned
//! equal-power crossfade gains when switching master clock between two DACs.

/// Operating mode when two USB DACs are attached.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DualDacMode {
    Off,
    AbSwitch,
    Mirror,
}

/// Deterministic handoff schedule between DAC 0 and DAC 1.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct DualDacHandoffPlan {
    pub from_dac: u8,
    pub to_dac: u8,
    pub crossfade_samples: usize,
    pub clock_locked: bool,
}

/// Tracks the active master DAC and schedules glitch-free swaps.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct DualDacState {
    pub mode: DualDacMode,
    pub master_index: u8,
    pub sample_rate_hz: u32,
}

impl DualDacState {
    pub fn new(mode: DualDacMode, sample_rate_hz: u32) -> Self {
        Self {
            mode,
            master_index: 0,
            sample_rate_hz: sample_rate_hz.max(8_000),
        }
    }

    /// Computes a bounded, sample-rate-scaled handoff plan to the alternate DAC.
    pub fn plan_handoff(&self) -> DualDacHandoffPlan {
        let from_dac = self.master_index.min(1);
        let to_dac = if from_dac == 0 { 1 } else { 0 };
        let millis = match self.mode {
            DualDacMode::Mirror => 0.008_f32,
            DualDacMode::AbSwitch | DualDacMode::Off => 0.015_f32,
        };
        let min_samples = if self.mode == DualDacMode::Mirror {
            128
        } else {
            256
        };
        let max_samples = if self.mode == DualDacMode::Mirror {
            4_096
        } else {
            8_192
        };
        let raw = (self.sample_rate_hz as f32 * millis) as usize;
        DualDacHandoffPlan {
            from_dac,
            to_dac,
            crossfade_samples: raw.clamp(min_samples, max_samples),
            clock_locked: self.mode == DualDacMode::Mirror,
        }
    }

    /// Commits a planned handoff, updating the active master DAC index.
    pub fn commit_handoff(&mut self, plan: DualDacHandoffPlan) {
        self.master_index = plan.to_dac.min(1);
    }

    /// Equal-power crossfade gains `(from_gain, to_gain)` for `step` in `0..=total_steps`.
    pub fn mix_gains(step: usize, total_steps: usize) -> (f32, f32) {
        if total_steps == 0 {
            return (0.0, 1.0);
        }
        let t = (step as f32 / total_steps as f32).clamp(0.0, 1.0);
        let angle = t * core::f32::consts::FRAC_PI_2;
        (angle.cos(), angle.sin())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn handoff_flips_master_and_locks_clock_in_mirror_mode() {
        let mut st = DualDacState::new(DualDacMode::Mirror, 96_000);
        let plan = st.plan_handoff();
        assert_eq!(plan.from_dac, 0);
        assert_eq!(plan.to_dac, 1);
        assert!(plan.clock_locked);
        assert_eq!(plan.crossfade_samples, 768);
        st.commit_handoff(plan);
        assert_eq!(st.master_index, 1);
    }

    #[test]
    fn equal_power_crossfade_preserves_energy() {
        for step in 0..=16 {
            let (a, b) = DualDacState::mix_gains(step, 16);
            let energy = a * a + b * b;
            assert!((energy - 1.0).abs() < 1e-4, "energy was {energy}");
        }
    }

    #[test]
    fn sample_rate_bounds_crossfade_window() {
        let low = DualDacState::new(DualDacMode::AbSwitch, 8_000).plan_handoff();
        assert!(low.crossfade_samples >= 256);
        let high = DualDacState::new(DualDacMode::AbSwitch, 768_000).plan_handoff();
        assert_eq!(high.crossfade_samples, 8_192);
    }
}
