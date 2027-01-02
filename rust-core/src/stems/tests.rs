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
    // Four equal estimates stand in for the ONNX graphs, in actual wire format.
    job.commit(input.repeat(4)).unwrap();
    assert_eq!(job.progress(), 100);
    drop(job);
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
