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

pub(crate) fn write_copy(path: &str, edit: crate::api::TagEdit) -> Result<(), String> {
    use lofty::{
        config::WriteOptions,
        picture::{Picture, PictureType},
        tag::Tag,
    };
    let mut file = lofty::read_from_path(path).map_err(|e| e.to_string())?;
    let kind = file.primary_tag_type();
    if file.tag(kind).is_none() {
        file.insert_tag(Tag::new(kind));
    }
    let tag = file.tag_mut(kind).ok_or("No writable tag")?;
    tag.set_title(edit.title.clone());
    tag.set_artist(edit.artist.clone());
    tag.set_album(edit.album.clone());
    if let Some(bytes) = &edit.cover {
        let mut pic =
            Picture::from_reader(&mut std::io::Cursor::new(bytes)).map_err(|e| e.to_string())?;
        pic.set_pic_type(PictureType::CoverFront);
        tag.remove_picture_type(PictureType::CoverFront);
        tag.push_picture(pic);
    }
    file.save_to_path(path, WriteOptions::default())
        .map_err(|e| e.to_string())?;
    let check = lofty::read_from_path(path).map_err(|e| e.to_string())?;
    let tag = check.tag(kind).ok_or("Tag missing after write")?;
    if tag.title().unwrap_or_default() != edit.title
        || tag.artist().unwrap_or_default() != edit.artist
        || tag.album().unwrap_or_default() != edit.album
        || edit.cover.as_ref().is_some_and(|bytes| {
            tag.get_picture_type(PictureType::CoverFront)
                .map(|p| p.data())
                != Some(bytes.as_slice())
        })
    {
        return Err("Format did not retain requested tags".into());
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Cursor;

    #[test]
    fn flac_export_roundtrip() {
        let s = include_str!("flac.hex")
            .split_whitespace()
            .collect::<String>();
        let data: Vec<u8> = (0..s.len())
            .step_by(2)
            .map(|i| u8::from_str_radix(&s[i..i + 2], 16).unwrap())
            .collect();
        let path = std::env::temp_dir().join(format!("dazzit-{}-tags.flac", std::process::id()));
        std::fs::write(&path, data).unwrap();
        let result = write_copy(
            path.to_str().unwrap(),
            crate::api::TagEdit {
                title: "Test".into(),
                artist: "Artist".into(),
                album: "Album".into(),
                cover: Some(vec![
                    137, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82, 0, 0, 0, 1, 0, 0,
                    0, 1, 8, 4, 0, 0, 0, 181, 28, 12, 2, 0, 0, 0, 11, 73, 68, 65, 84, 120, 218, 99,
                    100, 248, 15, 0, 1, 5, 1, 1, 39, 24, 227, 102, 0, 0, 0, 0, 73, 69, 78, 68, 174,
                    66, 96, 130,
                ]),
            },
        );
        std::fs::remove_file(path).unwrap();
        result.unwrap();
    }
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
