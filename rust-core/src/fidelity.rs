//! The single source of truth for the fidelity label.
//!
//! Nothing else in the project may decide "Bit-Perfect". Every rule
//! here errs on the side of a LOWER label: when unsure, degrade.

use crate::api::{
    AudioFormat, MixerBehavior, OutputDeviceType, OutputFacts, OutputStatus, TrackSource,
    Verification, VolumeMode,
};

/// Compute the label.
///
/// * `source`          what is playing (None = nothing loaded)
/// * `source_format`   the format of the decoded source audio
/// * `facts`           what Kotlin observed about the Android output path
/// * `software_dsp`    true if WE changed samples (resample, EQ, gain, mix)
pub fn compute(
    source: Option<&TrackSource>,
    source_format: Option<&AudioFormat>,
    facts: Option<&OutputFacts>,
    software_dsp: bool,
) -> OutputStatus {
    let source = match source {
        None => return OutputStatus::Idle,
        Some(s) => s,
    };

    // 1. Lossy sources can never be bit-perfect. This is structural.
    match source {
        TrackSource::YouTubeMusic { .. } => return OutputStatus::Lossy,
        TrackSource::LocalFile { codec, .. } if !codec.is_lossless() => return OutputStatus::Lossy,
        _ => {}
    }

    // 2. We altered the samples ourselves.
    if software_dsp {
        return OutputStatus::Processing;
    }

    // 3. No facts, or facts that are guesses: degrade.
    let facts = match facts {
        Some(f) if f.verification == Verification::Verified => f,
        _ => return OutputStatus::Processing,
    };

    // 4. Android path must not touch the audio.
    if facts.effects_active || facts.volume_mode != VolumeMode::Hardware {
        return OutputStatus::Processing;
    }
    if facts.device_type == OutputDeviceType::Bluetooth {
        return OutputStatus::Processing;
    }
    match facts.mixer_behavior_granted {
        MixerBehavior::BitPerfect | MixerBehavior::ExclusiveDirect => {}
        MixerBehavior::Default | MixerBehavior::Unspecified => return OutputStatus::Processing,
    }

    // 5. The format the DAC runs at must equal the source format.
    match (source_format, facts.actual_format.as_ref()) {
        (Some(src), Some(actual)) if src == actual => OutputStatus::BitPerfect,
        _ => OutputStatus::Processing,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::api::LocalCodec;

    fn fmt() -> AudioFormat {
        AudioFormat {
            sample_rate: 96_000,
            bit_depth: 24,
            channels: 2,
        }
    }

    fn flac() -> TrackSource {
        TrackSource::LocalFile {
            path: "/music/a.flac".into(),
            codec: LocalCodec::Flac,
        }
    }

    /// Facts that, together with a FLAC source, SHOULD give BitPerfect.
    fn good_facts() -> OutputFacts {
        OutputFacts {
            device_id: 7,
            device_type: OutputDeviceType::UsbDac,
            mixer_behavior_granted: MixerBehavior::BitPerfect,
            actual_format: Some(fmt()),
            effects_active: false,
            volume_mode: VolumeMode::Hardware,
            verification: Verification::Verified,
        }
    }

    #[test]
    fn nothing_loaded_is_idle() {
        assert_eq!(
            compute(None, None, Some(&good_facts()), false),
            OutputStatus::Idle
        );
    }

    #[test]
    fn happy_path_is_bit_perfect() {
        let f = good_facts();
        assert_eq!(
            compute(Some(&flac()), Some(&fmt()), Some(&f), false),
            OutputStatus::BitPerfect
        );
    }

    #[test]
    fn direct_usb_is_bit_perfect() {
        let mut f = good_facts();
        f.mixer_behavior_granted = MixerBehavior::ExclusiveDirect;
        assert_eq!(
            compute(Some(&flac()), Some(&fmt()), Some(&f), false),
            OutputStatus::BitPerfect
        );
    }

    #[test]
    fn youtube_can_never_be_bit_perfect() {
        let yt = TrackSource::YouTubeMusic {
            video_id: "x".into(),
        };
        let f = good_facts();
        assert_eq!(
            compute(Some(&yt), Some(&fmt()), Some(&f), false),
            OutputStatus::Lossy
        );
    }

    #[test]
    fn lossy_local_files_are_lossy() {
        for codec in [
            LocalCodec::Mp3,
            LocalCodec::Aac,
            LocalCodec::Ogg,
            LocalCodec::Opus,
        ] {
            let s = TrackSource::LocalFile {
                path: "x".into(),
                codec,
            };
            let f = good_facts();
            assert_eq!(
                compute(Some(&s), Some(&fmt()), Some(&f), false),
                OutputStatus::Lossy
            );
        }
    }

    #[test]
    fn wav_and_alac_can_be_bit_perfect() {
        for codec in [LocalCodec::Wav, LocalCodec::Alac] {
            let s = TrackSource::LocalFile {
                path: "x".into(),
                codec,
            };
            let f = good_facts();
            assert_eq!(
                compute(Some(&s), Some(&fmt()), Some(&f), false),
                OutputStatus::BitPerfect
            );
        }
    }

    #[test]
    fn peer_pcm_can_be_bit_perfect() {
        let p = TrackSource::PeerStream {
            peer_id: "p".into(),
        };
        let f = good_facts();
        assert_eq!(
            compute(Some(&p), Some(&fmt()), Some(&f), false),
            OutputStatus::BitPerfect
        );
    }

    #[test]
    fn missing_or_assumed_facts_degrade() {
        assert_eq!(
            compute(Some(&flac()), Some(&fmt()), None, false),
            OutputStatus::Processing
        );
        let mut f = good_facts();
        f.verification = Verification::Assumed;
        assert_eq!(
            compute(Some(&flac()), Some(&fmt()), Some(&f), false),
            OutputStatus::Processing
        );
    }

    #[test]
    fn our_own_dsp_degrades() {
        let f = good_facts();
        assert_eq!(
            compute(Some(&flac()), Some(&fmt()), Some(&f), true),
            OutputStatus::Processing
        );
    }

    #[test]
    fn effects_software_volume_bluetooth_all_degrade() {
        let mut f = good_facts();
        f.effects_active = true;
        assert_eq!(
            compute(Some(&flac()), Some(&fmt()), Some(&f), false),
            OutputStatus::Processing
        );

        let mut f = good_facts();
        f.volume_mode = VolumeMode::Software;
        assert_eq!(
            compute(Some(&flac()), Some(&fmt()), Some(&f), false),
            OutputStatus::Processing
        );

        let mut f = good_facts();
        f.volume_mode = VolumeMode::Unknown;
        assert_eq!(
            compute(Some(&flac()), Some(&fmt()), Some(&f), false),
            OutputStatus::Processing
        );

        let mut f = good_facts();
        f.device_type = OutputDeviceType::Bluetooth;
        assert_eq!(
            compute(Some(&flac()), Some(&fmt()), Some(&f), false),
            OutputStatus::Processing
        );
    }

    #[test]
    fn default_mixer_degrades() {
        let mut f = good_facts();
        f.mixer_behavior_granted = MixerBehavior::Default;
        assert_eq!(
            compute(Some(&flac()), Some(&fmt()), Some(&f), false),
            OutputStatus::Processing
        );
    }

    #[test]
    fn format_mismatch_degrades() {
        let mut f = good_facts();
        f.actual_format = Some(AudioFormat {
            sample_rate: 48_000,
            bit_depth: 24,
            channels: 2,
        });
        assert_eq!(
            compute(Some(&flac()), Some(&fmt()), Some(&f), false),
            OutputStatus::Processing
        );
        f.actual_format = None;
        assert_eq!(
            compute(Some(&flac()), Some(&fmt()), Some(&f), false),
            OutputStatus::Processing
        );
    }
}
