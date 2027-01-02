//! Clean-room audio metadata & tag engine backed by `lofty`.

use crate::api::MqaSource;
use lofty::config::{ParseOptions, WriteOptions};
use lofty::file::{FileType, TaggedFile};
use lofty::ogg::tag::VorbisComments;
use lofty::picture::PictureType;
use lofty::prelude::*;
use lofty::probe::Probe;
use lofty::tag::{ItemKey, Tag, TagType};
use serde::{Deserialize, Serialize};
use std::io::Cursor;
use std::path::Path;

/// Extracted audio stream properties and standard tags from a media file.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct AudioFileMetadata {
    pub sample_rate: Option<u32>,
    pub bit_depth: Option<u8>,
    pub channels: Option<u8>,
    pub duration_ms: u64,
    pub bitrate_kbps: Option<u32>,
    pub codec_name: String,
    pub title: Option<String>,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub album_artist: Option<String>,
    pub genre: Option<String>,
    pub year: Option<u32>,
    pub track_number: Option<u32>,
    pub disc_number: Option<u32>,
    pub comment: Option<String>,
    pub replaygain_track_gain_db: Option<f32>,
    pub replaygain_track_peak: Option<f32>,
    pub replaygain_album_gain_db: Option<f32>,
    pub replaygain_album_peak: Option<f32>,
    pub has_embedded_art: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub mqa: Option<MqaSource>,
}

/// Partial tag update patch; `None` fields are left untouched on disk.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct AudioTagPatch {
    pub title: Option<String>,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub album_artist: Option<String>,
    pub genre: Option<String>,
    pub year: Option<u32>,
    pub track_number: Option<u32>,
    pub disc_number: Option<u32>,
    pub comment: Option<String>,
}

/// Read audio properties and tags from a file path.
pub fn read_audio_metadata(path: &Path) -> Result<AudioFileMetadata, String> {
    let tagged = Probe::open(path)
        .map_err(|e| e.to_string())?
        .guess_file_type()
        .map_err(|e| e.to_string())?
        .read()
        .map_err(|e| e.to_string())?;
    Ok(extract_metadata(tagged))
}

/// Read audio properties and tags from an in-memory byte slice.
pub fn read_audio_metadata_bytes(bytes: &[u8]) -> Result<AudioFileMetadata, String> {
    let tagged = Probe::new(Cursor::new(bytes))
        .options(ParseOptions::new())
        .guess_file_type()
        .map_err(|e| e.to_string())?
        .read()
        .map_err(|e| e.to_string())?;
    Ok(extract_metadata(tagged))
}

/// Update non-`None` tag fields in `path`, preserving untouched tags and artwork.
pub fn write_audio_tags(path: &Path, patch: &AudioTagPatch) -> Result<(), String> {
    let mut tagged = Probe::open(path)
        .map_err(|e| e.to_string())?
        .guess_file_type()
        .map_err(|e| e.to_string())?
        .read()
        .map_err(|e| e.to_string())?;

    let tag_type = tagged.primary_tag_type();
    if tagged.tag(tag_type).is_none() {
        tagged.insert_tag(Tag::new(tag_type));
    }
    let tag = tagged
        .tag_mut(tag_type)
        .ok_or_else(|| "No writable tag found for file".to_string())?;

    if let Some(title) = &patch.title {
        tag.set_title(title.clone());
    }
    if let Some(artist) = &patch.artist {
        tag.set_artist(artist.clone());
    }
    if let Some(album) = &patch.album {
        tag.set_album(album.clone());
    }
    if let Some(album_artist) = &patch.album_artist {
        tag.insert_text(ItemKey::AlbumArtist, album_artist.clone());
    }
    if let Some(genre) = &patch.genre {
        tag.set_genre(genre.clone());
    }
    if let Some(year) = patch.year {
        tag.remove_key(ItemKey::Year);
        tag.insert_text(ItemKey::RecordingDate, year.to_string());
    }
    if let Some(track) = patch.track_number {
        tag.set_track(track);
    }
    if let Some(disc) = patch.disc_number {
        tag.set_disk(disc);
    }
    if let Some(comment) = &patch.comment {
        tag.set_comment(comment.clone());
    }

    tagged
        .save_to_path(path, WriteOptions::default())
        .map_err(|e| e.to_string())
}

/// Extract embedded front cover art (or the first available picture) from `path`.
pub fn extract_embedded_art(path: &Path) -> Result<Option<Vec<u8>>, String> {
    let tagged = Probe::open(path)
        .map_err(|e| e.to_string())?
        .guess_file_type()
        .map_err(|e| e.to_string())?
        .read()
        .map_err(|e| e.to_string())?;

    let tag = match tagged.primary_tag().or_else(|| tagged.first_tag()) {
        Some(t) => t,
        None => return Ok(None),
    };

    let picture = tag
        .get_picture_type(PictureType::CoverFront)
        .or_else(|| tag.pictures().first());

    Ok(picture.map(|p| p.data().to_vec()))
}

fn extract_metadata(tagged: TaggedFile) -> AudioFileMetadata {
    let props = tagged.properties();
    let tag = tagged.primary_tag().or_else(|| tagged.first_tag());

    let (
        title,
        artist,
        album,
        album_artist,
        genre,
        year,
        track_number,
        disc_number,
        comment,
        rg_track_gain,
        rg_track_peak,
        rg_album_gain,
        rg_album_peak,
        has_embedded_art,
    ) = if let Some(t) = tag {
        (
            t.title().map(|s| s.into_owned()).filter(|s| !s.is_empty()),
            t.artist().map(|s| s.into_owned()).filter(|s| !s.is_empty()),
            t.album().map(|s| s.into_owned()).filter(|s| !s.is_empty()),
            t.get_string(ItemKey::AlbumArtist)
                .map(|s| s.to_owned())
                .filter(|s| !s.is_empty()),
            t.genre().map(|s| s.into_owned()).filter(|s| !s.is_empty()),
            t.date().map(|d| u32::from(d.year)),
            t.track(),
            t.disk(),
            t.comment()
                .map(|s| s.into_owned())
                .filter(|s| !s.is_empty()),
            t.get_string(ItemKey::ReplayGainTrackGain)
                .and_then(parse_replaygain_db),
            t.get_string(ItemKey::ReplayGainTrackPeak)
                .and_then(parse_replaygain_peak),
            t.get_string(ItemKey::ReplayGainAlbumGain)
                .and_then(parse_replaygain_db),
            t.get_string(ItemKey::ReplayGainAlbumPeak)
                .and_then(parse_replaygain_peak),
            t.picture_count() > 0,
        )
    } else {
        (
            None, None, None, None, None, None, None, None, None, None, None, None, None, false,
        )
    };

    AudioFileMetadata {
        sample_rate: props.sample_rate(),
        bit_depth: props.bit_depth(),
        channels: props.channels(),
        duration_ms: props.duration().as_millis() as u64,
        bitrate_kbps: props.audio_bitrate(),
        codec_name: codec_name_from_file_type(tagged.file_type()).to_string(),
        title,
        artist,
        album,
        album_artist,
        genre,
        year,
        track_number,
        disc_number,
        comment,
        replaygain_track_gain_db: rg_track_gain,
        replaygain_track_peak: rg_track_peak,
        replaygain_album_gain_db: rg_album_gain,
        replaygain_album_peak: rg_album_peak,
        has_embedded_art,
        mqa: take_mqa_source(tagged),
    }
}

/// Consume the already-read tag after extracting standard fields. Lofty keeps custom
/// fields like MQAENCODER in the Vorbis companion, outside the generic ItemKey list.
pub(crate) fn take_mqa_source(mut file: TaggedFile) -> Option<MqaSource> {
    if file.file_type() != FileType::Flac {
        return None;
    }
    let tag = file.remove(TagType::VorbisComments)?;
    let comments = VorbisComments::from(tag);
    let dedicated = comments.get_all("MQAENCODER").any(|value| {
        let value = value.trim();
        !["", "0", "false", "no", "none"]
            .iter()
            .any(|negative| value.eq_ignore_ascii_case(negative))
    });
    let encoded = comments
        .get_all("ENCODER")
        .chain(comments.get_all("ENCODEDBY"))
        .any(|value| {
            value
                .trim_start()
                .get(.."MQAEncode".len())
                .is_some_and(|prefix| prefix.eq_ignore_ascii_case("MQAEncode"))
        });
    // An original rate alone can also describe an ordinary resampled recording.
    if !dedicated && !encoded {
        return None;
    }
    const RATES: [u32; 10] = [
        44_100, 48_000, 88_200, 96_000, 176_400, 192_000, 352_800, 384_000, 705_600, 768_000,
    ];
    let original_sample_rate = comments
        .get_all("ORIGINALSAMPLERATE")
        .filter_map(|value| value.trim().parse::<u32>().ok())
        .find(|rate| RATES.contains(rate));
    Some(MqaSource {
        original_sample_rate,
    })
}

fn parse_replaygain_db(raw: &str) -> Option<f32> {
    let trimmed = raw.trim();
    let numeric = if trimmed.len() >= 2 && trimmed[trimmed.len() - 2..].eq_ignore_ascii_case("db") {
        trimmed[..trimmed.len() - 2].trim()
    } else {
        trimmed
    };
    numeric.parse::<f32>().ok().filter(|v| v.is_finite())
}

fn parse_replaygain_peak(raw: &str) -> Option<f32> {
    raw.trim().parse::<f32>().ok().filter(|v| v.is_finite())
}

fn codec_name_from_file_type(file_type: FileType) -> &'static str {
    match file_type {
        FileType::Aac => "AAC",
        FileType::Aiff => "AIFF",
        FileType::Ape => "APE",
        FileType::Flac => "FLAC",
        FileType::Mpeg => "MP3",
        FileType::Mp4 => "MP4",
        FileType::Mpc => "MPC",
        FileType::Opus => "Opus",
        FileType::Vorbis => "Vorbis",
        FileType::Speex => "Speex",
        FileType::Wav => "WAV",
        FileType::WavPack => "WavPack",
        _ => "Unknown",
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn decode_hex(hex: &str) -> Vec<u8> {
        let clean: Vec<u8> = hex.bytes().filter(|b| !b.is_ascii_whitespace()).collect();
        clean
            .as_chunks::<2>()
            .0
            .iter()
            .map(|pair| {
                let s = std::str::from_utf8(pair).unwrap();
                u8::from_str_radix(s, 16).unwrap()
            })
            .collect()
    }

    #[test]
    fn parses_replaygain_values() {
        assert_eq!(parse_replaygain_db("-6.42 dB"), Some(-6.42));
        assert_eq!(parse_replaygain_db("+1.25DB"), Some(1.25));
        assert_eq!(parse_replaygain_db("  -3.5  "), Some(-3.5));
        assert_eq!(parse_replaygain_db("NaN"), None);
        assert_eq!(parse_replaygain_peak("0.98765"), Some(0.98765));
        assert_eq!(parse_replaygain_peak("inf"), None);
    }

    #[test]
    fn reads_flac_fixture_bytes() {
        let bytes = decode_hex(include_str!("flac.hex"));
        let meta = read_audio_metadata_bytes(&bytes).expect("valid flac fixture");
        assert_eq!(meta.codec_name, "FLAC");
        assert!(meta.sample_rate.unwrap_or(0) > 0);
        assert!(meta.channels.unwrap_or(0) > 0);
    }

    fn flac_with_comments(fields: &[&str]) -> Vec<u8> {
        // Replace just the last metadata block, retaining STREAMINFO and the audio frame.
        let mut bytes = decode_hex(include_str!("flac.hex"));
        assert_eq!(&bytes[42..46], &[0x84, 0, 0, 44]);
        let mut block = b"\x04\0\0\0test".to_vec();
        block.extend((fields.len() as u32).to_le_bytes());
        for field in fields {
            block.extend((field.len() as u32).to_le_bytes());
            block.extend_from_slice(field.as_bytes());
        }
        bytes[43..46].copy_from_slice(&(block.len() as u32).to_be_bytes()[1..]);
        bytes.splice(46..90, block);
        bytes
    }

    #[test]
    fn flac_mqa_tags_reach_both_readers_without_changing_stream_rate() {
        for marker in [
            "mQaEnCoDeR=1.2",
            "encoder= mqaEncode 1.0",
            "ENCODEDBY=MQAEncode",
        ] {
            let bytes = flac_with_comments(&[marker, "OriginalSampleRate= 352800 ", "TITLE=Song"]);
            let meta = read_audio_metadata_bytes(&bytes).unwrap();
            let track = crate::library::read(Cursor::new(bytes)).unwrap();
            assert_eq!(track.title, "Song");
            assert_eq!(meta.sample_rate, Some(44_100));
            assert_eq!(track.sample_rate, 44_100);
            assert_eq!(track.mqa, meta.mqa);
            assert_eq!(track.mqa.unwrap().original_sample_rate, Some(352_800));
        }
    }

    #[test]
    fn flac_mqa_needs_an_encoder_marker_and_ignores_invalid_rates() {
        let ordinary = flac_with_comments(&[
            "TITLE=MQA",
            "MQAENCODER= ",
            "MQAENCODER=false",
            "ENCODER=other MQAEncode",
            "ORIGINALSAMPLERATE=192000",
        ]);
        assert!(read_audio_metadata_bytes(&ordinary).unwrap().mqa.is_none());
        let tagged = flac_with_comments(&[
            "ENCODER=other",
            "ENCODER=MQAEncode",
            "ORIGINALSAMPLERATE=192k",
            "ORIGINALSAMPLERATE=99999",
        ]);
        let mqa = read_audio_metadata_bytes(&tagged).unwrap().mqa.unwrap();
        assert_eq!(mqa.original_sample_rate, None);
    }

    #[test]
    fn reads_minimal_wav_bytes() {
        let sample_rate: u32 = 44_100;
        let channels: u16 = 2;
        let bits_per_sample: u16 = 16;
        let num_frames: u32 = 4410; // 100 ms
        let block_align = channels * (bits_per_sample / 8);
        let byte_rate = sample_rate * u32::from(block_align);
        let data_size = num_frames * u32::from(block_align);
        let riff_size = 36 + data_size;

        let mut wav = Vec::with_capacity(44 + data_size as usize);
        wav.extend_from_slice(b"RIFF");
        wav.extend_from_slice(&riff_size.to_le_bytes());
        wav.extend_from_slice(b"WAVE");
        wav.extend_from_slice(b"fmt ");
        wav.extend_from_slice(&16u32.to_le_bytes());
        wav.extend_from_slice(&1u16.to_le_bytes()); // PCM
        wav.extend_from_slice(&channels.to_le_bytes());
        wav.extend_from_slice(&sample_rate.to_le_bytes());
        wav.extend_from_slice(&byte_rate.to_le_bytes());
        wav.extend_from_slice(&block_align.to_le_bytes());
        wav.extend_from_slice(&bits_per_sample.to_le_bytes());
        wav.extend_from_slice(b"data");
        wav.extend_from_slice(&data_size.to_le_bytes());
        wav.resize(44 + data_size as usize, 0);

        let meta = read_audio_metadata_bytes(&wav).expect("valid wav bytes");
        assert_eq!(meta.codec_name, "WAV");
        assert_eq!(meta.sample_rate, Some(44_100));
        assert_eq!(meta.channels, Some(2));
        assert_eq!(meta.bit_depth, Some(16));
        assert_eq!(meta.duration_ms, 100);
    }
}
