use crate::api::TrackTags;
use lofty::{config::ParseOptions, prelude::*, probe::Probe};
use std::io::{Read, Seek};

pub(crate) fn read(input: impl Read + Seek) -> Option<TrackTags> {
    let file = Probe::new(input)
        .options(ParseOptions::new().read_cover_art(false))
        .guess_file_type()
        .ok()?
        .read()
        .ok()?;
    let tag = file.primary_tag().or_else(|| file.first_tag());
    let props = file.properties();
    Some(TrackTags {
        title: tag.and_then(|t| t.title()).unwrap_or_default().into_owned(),
        artist: tag
            .and_then(|t| t.artist())
            .unwrap_or_default()
            .into_owned(),
        album: tag.and_then(|t| t.album()).unwrap_or_default().into_owned(),
        seconds: props.duration().as_secs(),
        sample_rate: props.sample_rate().unwrap_or_default(),
        bits: props.bit_depth().unwrap_or_default(),
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Cursor;

    #[test]
    fn ignores_unknown_data() {
        assert!(read(Cursor::new(b"not audio")).is_none());
    }

    #[test]
    fn untagged_wav_without_extension() {
        let mut wav = b"RIFF".to_vec();
        wav.extend(32036u32.to_le_bytes());
        wav.extend(b"WAVEfmt ");
        for n in [16u32, 0x20001, 8000, 32000, 0x100004] {
            wav.extend(n.to_le_bytes());
        }
        wav.extend(b"data");
        wav.extend(32000u32.to_le_bytes());
        wav.resize(32044, 0);
        let t = read(Cursor::new(wav)).unwrap();
        assert_eq!((t.sample_rate, t.bits, t.seconds), (8000, 16, 1));
        assert!(t.title.is_empty());
    }
}
