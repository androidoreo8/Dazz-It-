use super::*;
use std::fs;
use std::io::Cursor;
use std::path::PathBuf;

struct Temp(PathBuf);

impl Temp {
    fn new(name: &str) -> Self {
        let id = std::process::id();
        Self(std::env::temp_dir().join(format!("mixxit-{name}-{id}")))
    }

    fn request(&self) -> StemRequest {
        StemRequest {
            root: self.0.to_string_lossy().into_owned(),
            key: "a".repeat(64),
            model_rate: 44100,
            window: 13230,
            overlap: 2205,
            fft: 0,
            delay: 480,
            padding: 480,
            start_ms: 0,
            end_ms: 0,
            duration_ms: 1000,
        }
    }
}

impl Drop for Temp {
    fn drop(&mut self) {
        let _ = fs::remove_dir_all(&self.0);
    }
}

fn source() -> DecodeSession {
    let bytes = 48960u32 * 4;
    let mut wav = b"RIFF".to_vec();
    wav.extend((bytes + 36).to_le_bytes());
    wav.extend(b"WAVEfmt ");
    wav.extend(16u32.to_le_bytes());
    wav.extend(1u16.to_le_bytes());
    wav.extend(2u16.to_le_bytes());
    wav.extend(48000u32.to_le_bytes());
    wav.extend(192000u32.to_le_bytes());
    wav.extend(4u16.to_le_bytes());
    wav.extend(16u16.to_le_bytes());
    wav.extend(b"data");
    wav.extend(bytes.to_le_bytes());
    for i in 0..48960 {
        let value: i16 = if (480..48480).contains(&i) { 8192 } else { 0 };
        wav.extend(value.to_le_bytes().repeat(2));
    }
    DecodeSession::from_source(Box::new(Cursor::new(wav)), Some("wav")).unwrap()
}

fn fake_model(job: &mut Preparation) {
    while !job.aligned().unwrap() {}
    let mut output = job.input().unwrap();
    assert_eq!(output.len(), 26460);
    assert!((output[0] - 0.25).abs() < 1e-5);
    output.resize(output.len() * 3, 0.0);
    job.commit(output).unwrap();
}

#[cfg(unix)]
#[test]
fn flac_fd_to_spleeter_bytes_and_committed_cache() {
    use crate::api::{StemPlayback, StemPreparation};
    use std::os::fd::IntoRawFd;

    let dir = Temp::new("flac");
    fs::create_dir_all(&dir.0).unwrap();
    // Write the generated 1,024-frame, 16-bit stereo 44.1 kHz FLAC to a real
    // descriptor. Android passes ownership without a path or extension hint.
    let hex = include_str!("../flac.hex").trim();
    let bytes: Vec<_> = (0..hex.len())
        .step_by(2)
        .map(|i| u8::from_str_radix(&hex[i..i + 2], 16).unwrap())
        .collect();
    let path = dir.0.join("source");
    fs::write(&path, bytes).unwrap();
    let fd = fs::File::open(path).unwrap().into_raw_fd();
    let request = StemRequest {
        window: 509 * 1024,
        overlap: 29 * 1024,
        fft: 4096,
        delay: 0,
        padding: 0,
        duration_ms: 23,
        ..dir.request()
    };
    let job = StemPreparation::new(fd, request.clone()).unwrap();
    job.reserve(1_000_000_000, 100_000_000, String::new())
        .unwrap();
    assert_eq!(job.progress(), 0);
    assert!(job.aligned().unwrap());
    let input = job.input().unwrap();
    assert_eq!(input.len(), 2 * 512 * 1024 * 4);
    assert!(f32::from_le_bytes(input[..4].try_into().unwrap()) > 0.0);
    // Failed inference must not publish a split. Reopen like a retry on Android.
    let mut bad = input.repeat(4);
    bad[input.len()..input.len() + 4].copy_from_slice(&f32::NAN.to_le_bytes());
    let error = job.commit(bad).unwrap_err();
    assert_eq!(
        error.to_string(),
        "decode error: nonfinite stem=drums count=1"
    );
    assert_eq!(job.progress(), 0);
    drop(job);
    let fd = fs::File::open(dir.0.join("source")).unwrap().into_raw_fd();
    let job = StemPreparation::new(fd, request.clone()).unwrap();
    assert_eq!(job.progress(), 0);
    assert!(job.aligned().unwrap());
    let input = job.input().unwrap();
    // Four equal estimates streamed one stem at a time stand in for the ONNX graphs.
    assert!(!job.commit_stem(0, input.clone()).unwrap());
    assert!(!job.commit_stem(1, input.clone()).unwrap());
    assert!(!job.commit_stem(2, input.clone()).unwrap());
    assert!(job.commit_stem(3, input).unwrap());
    assert_eq!(job.progress(), 100);
    drop(job);
    // Verify no leftover streaming temp files remain after commit.
    assert!(
        fs::read_dir(PathBuf::from(&request.root).join(&request.key))
            .unwrap()
            .flatten()
            .all(|e| e.path().extension().is_none_or(|ext| ext != "partial"))
    );
    let reader = StemPlayback::new(request.root, request.key).unwrap();
    assert_eq!(reader.progress(), 100);
}

#[test]
fn cancel_resume_seek_and_gapless_reset() {
    let dir = Temp::new("resume");
    let r = dir.request();
    let mut job = Preparation::open(source(), r.clone()).unwrap();
    fake_model(&mut job);
    assert_eq!(job.progress(), 25);
    job.input().unwrap();
    drop(job); // Cancel while inference is outstanding.
    let player = Playback::open(&r.root, &r.key).unwrap();
    player.prefetch();
    let mut pcm = [0.25; 1200];
    let mute = [0.0, 1.0, 1.0, 1.0];
    assert!(player.mix(&mut pcm, 237500, 48000, 2, mute));
    assert!(pcm[0].abs() < 1e-4);
    assert_eq!(pcm[1199], 0.25);
    assert!(!player.mix(&mut pcm, 250000, 48000, 2, mute));
    let mut resumed = Preparation::open(source(), r.clone()).unwrap();
    assert_eq!(resumed.progress(), 25);
    while resumed.progress() < 100 {
        fake_model(&mut resumed);
    }
    assert_eq!(player.progress(), 100);
    pcm.fill(0.25);
    assert!(!player.mix(&mut pcm, 810000, 48000, 2, mute));
    player.prefetch();
    assert!(player.mix(&mut pcm, 810000, 48000, 2, mute));
    assert!(pcm.last().unwrap().abs() < 1e-4);
    let next = "b".repeat(64);
    Cache::create(&r.root, &next, resumed.cache.layout).unwrap();
    let gapless = Playback::open(&r.root, &next).unwrap();
    gapless.prefetch();
    let mut original = [-0.0, 0.1234567];
    let bits = original.map(f32::to_bits);
    assert!(!gapless.mix(&mut original, 0, 48000, 2, mute));
    assert!(!player.mix(&mut original, 810000, 48000, 2, [1.0; 4]));
    assert_eq!(original.map(f32::to_bits), bits);
}

#[test]
fn reject_wrong_song_and_tensor_lengths() {
    let dir = Temp::new("reject");
    let mut r = dir.request();
    r.duration_ms = 1200;
    assert!(Preparation::open(source(), r).is_err());
    let mut job = Preparation::open(source(), dir.request()).unwrap();
    assert!(job.aligned().unwrap());
    let state = job.commit(vec![]).unwrap_err();
    assert_eq!(state.to_string(), "decode error: state stem=all count=0");
    job.input().unwrap();
    let length = job.commit(vec![0.0; 16]).unwrap_err();
    assert_eq!(length.to_string(), "decode error: length stem=all count=64");
    assert_eq!(job.progress(), 0);
}

#[test]
fn cleanup_protects_playing_and_preparing_songs() {
    let dir = Temp::new("trim");
    let r = dir.request();
    let job = Preparation::open(source(), r).unwrap();
    let playing = "b".repeat(64);
    let old = dir.0.join("c".repeat(64));
    let live = dir.0.join(&playing);
    for path in [&old, &live] {
        fs::create_dir(path).unwrap();
        fs::write(path.join("0"), [0; 4096]).unwrap();
    }
    let limit = 48000 * 12 + 5000;
    job.reserve(limit, u64::MAX, &playing).unwrap();
    assert!(live.exists());
    assert!(!old.exists());
    assert!(job.reserve(1024, u64::MAX, &playing).is_err());
}

#[test]
fn chunk_join_is_continuous_and_complementary() {
    let tail = vec![0.25; 600];
    let mut next = vec![0.25; 1200];
    crossfade(&mut next, &tail);
    assert!(next.iter().all(|&x| x == 0.25));
    next.fill(0.75);
    crossfade(&mut next, &tail);
    assert_eq!(next[0], 0.25);
    assert_eq!(next[599], 0.75);
    assert!(next.windows(2).all(|x| x[0] <= x[1]));
}

fn wav_source(rate: u32, frames: u32, sample: impl Fn(u32) -> (i16, i16)) -> DecodeSession {
    let bytes = frames * 4;
    let mut wav = b"RIFF".to_vec();
    wav.extend((bytes + 36).to_le_bytes());
    wav.extend(b"WAVEfmt ");
    wav.extend(16u32.to_le_bytes());
    wav.extend(1u16.to_le_bytes());
    wav.extend(2u16.to_le_bytes());
    wav.extend(rate.to_le_bytes());
    wav.extend((rate * 4).to_le_bytes());
    wav.extend(4u16.to_le_bytes());
    wav.extend(16u16.to_le_bytes());
    wav.extend(b"data");
    wav.extend(bytes.to_le_bytes());
    for i in 0..frames {
        let (l, r) = sample(i);
        wav.extend(l.to_le_bytes());
        wav.extend(r.to_le_bytes());
    }
    DecodeSession::from_source(Box::new(Cursor::new(wav)), Some("wav")).unwrap()
}

#[test]
fn unity_sum_alignment_and_seek_across_all_rates() {
    for rate in [44100u32, 48000, 96000, 192000] {
        let dir = Temp::new(&format!("rate-{rate}"));
        let frames = rate; // 1000 ms across 4 windows (hop ~250 ms, overlap ~50 ms)
        let r = StemRequest {
            delay: 0,
            padding: 0,
            window: 13230,
            overlap: 2205,
            fft: 0,
            duration_ms: 1000,
            ..dir.request()
        };
        let hop = (u64::from(r.window - r.overlap) * u64::from(rate) + u64::from(r.model_rate) / 2)
            / u64::from(r.model_rate);
        // Place distinct impulses before, at and after window edges plus start/end.
        let marks = [
            0u64,
            hop - 1,
            hop,
            hop + 1,
            hop * 2,
            hop * 3 - 1,
            hop * 3,
            frames as u64 - 1,
        ];
        let src = || {
            wav_source(rate, frames, |i| {
                let phase = 2.0 * std::f64::consts::PI * 440.0 * i as f64 / rate as f64;
                (
                    (phase.sin() * 16384.0) as i16,
                    (phase.cos() * 16384.0) as i16,
                )
            })
        };
        let mut job = Preparation::open(src(), r.clone()).unwrap();
        while !job.aligned().unwrap() {}
        while job.progress() < 100 {
            let input = job.input().unwrap();
            let mut out = Vec::with_capacity(input.len() * 3);
            out.extend(input.iter().map(|x| x * 0.4)); // vocals
            out.extend(input.iter().map(|x| x * 0.25)); // drums
            out.extend(input.iter().map(|x| x * 0.15)); // bass
            job.commit(out).unwrap();
        }
        // A leftover partial file must be cleaned up on reopen without harming ready progress.
        let partial = PathBuf::from(&r.root).join(&r.key).join("0.partial");
        fs::write(&partial, [1, 2, 3, 4]).unwrap();
        let reopened = Preparation::open(src(), r.clone()).unwrap();
        assert_eq!(reopened.progress(), 100);
        assert!(!partial.exists());

        let player = Playback::open(&r.root, &r.key).unwrap();
        for &pos in marks.iter().rev() {
            // Seek with truncated integer pts_us just like Android MediaCodec.
            let pts_us = (pos.saturating_mul(1_000_000) / u64::from(rate)) as i64;
            let phase = 2.0 * std::f64::consts::PI * 440.0 * pos as f64 / rate as f64;
            let orig = [(phase.sin() * 0.5) as f32, (phase.cos() * 0.5) as f32];
            let mut unity = [-0.0f32, 0.12345678f32];
            let bits = unity.map(f32::to_bits);
            assert!(!player.mix(&mut unity, pts_us, rate, 2, [1.0; 4]));
            assert_eq!(unity.map(f32::to_bits), bits);

            // Warm the target window from either direction.
            let mut prime = orig;
            let _ = player.mix(&mut prime, pts_us, rate, 2, [0.0; 4]);
            player.prefetch();

            let mut muted = orig;
            assert!(player.mix(&mut muted, pts_us, rate, 2, [0.0; 4]));
            assert_eq!(muted, [0.0, 0.0], "rate={rate} pos={pos}");

            let mut sum = [0.0f32; 2];
            let mut solo_v = orig;
            for i in 0..4 {
                let mut solo = [0.0f32; 4];
                solo[i] = 1.0;
                let mut buf = orig;
                assert!(player.mix(&mut buf, pts_us, rate, 2, solo));
                if i == 0 {
                    solo_v = buf;
                }
                sum[0] += buf[0];
                sum[1] += buf[1];
            }
            assert!(
                (sum[0] - orig[0]).abs() < 1e-6 && (sum[1] - orig[1]).abs() < 1e-6,
                "sum mismatch rate={rate} pos={pos}: {sum:?}"
            );
            // Vocals was synthesized as 0.4 * input across window joins and resampling.
            let expected = [orig[0] * 0.4, orig[1] * 0.4];
            // At the very last frame the input is zero-padded past EOF, so a non-zero
            // wave rolls off through the resampling filter; interior and window-edge
            // samples must stay within 0.005.
            let edge_tol = if pos == frames as u64 - 1 {
                0.08
            } else if pos == 0 {
                0.02
            } else {
                0.005
            };
            assert!(
                (solo_v[0] - expected[0]).abs() < edge_tol
                    && (solo_v[1] - expected[1]).abs() < edge_tol,
                "alignment mismatch rate={rate} pos={pos}: got={solo_v:?} expected={expected:?}"
            );
        }
    }
}
