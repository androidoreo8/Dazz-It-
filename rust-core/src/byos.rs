//! BYOS v1. Catalogs describe audio resources, never programs or request headers.
use crate::api::{SourceCatalog, SourceTrack};

fn label(s: &str) -> bool {
    s.chars().count() <= 256 && !s.chars().any(char::is_control)
}

fn playlist(body: &str) -> Result<SourceCatalog, &'static str> {
    let mut name = "Playlist";
    let mut next = None;
    let mut tracks = Vec::new();
    for line in body.lines().map(str::trim).filter(|l| !l.is_empty()) {
        if let Some(title) = line.strip_prefix("#PLAYLIST:") {
            name = title.trim();
        } else if let Some(info) = line.strip_prefix("#EXTINF:") {
            next = info.split_once(',').map(|(_, t)| t.trim());
        } else if line.starts_with("#EXT-X-") {
            return Err("HLS is not an audio file playlist");
        } else if !line.starts_with('#') {
            let file = line
                .split('?')
                .next()
                .unwrap_or_default()
                .rsplit('/')
                .next()
                .unwrap_or_default();
            let title = next.take().filter(|t| !t.is_empty()).unwrap_or(file);
            tracks.push(SourceTrack {
                title: title.into(),
                url: line.into(),
                artist: String::new(),
                album: String::new(),
            });
            if tracks.len() > 2000 {
                return Err("Too many tracks");
            }
        }
    }
    Ok(SourceCatalog {
        version: 1,
        name: name.into(),
        tracks,
    })
}

pub fn parse(body: &str) -> Result<SourceCatalog, &'static str> {
    if body.len() > 1048576 {
        return Err("Catalog exceeds 1 MiB");
    }
    let body = body.trim_start_matches('\u{feff}').trim();
    let catalog = if body.starts_with('#') || body.starts_with("https://") {
        playlist(body)?
    } else {
        serde_json::from_str(body).map_err(|_| "Expected Dazz-It source JSON or UTF-8 M3U")?
    };
    if catalog.version != 1
        || !label(&catalog.name)
        || catalog.name.trim().is_empty()
        || !(1..=2000).contains(&catalog.tracks.len())
    {
        return Err("Invalid v1 catalog name or track count");
    }
    for t in &catalog.tracks {
        if t.title.trim().is_empty()
            || ![&t.title, &t.artist, &t.album]
                .into_iter()
                .all(|v| label(v))
        {
            return Err("Invalid track metadata");
        }
        let path = t
            .url
            .strip_prefix("https://")
            .ok_or("HTTPS tracks required")?;
        let host = path.split(['/', '?']).next().unwrap_or_default();
        if t.url.len() > 4096
            || host.is_empty()
            || host.contains('@')
            || path.contains(['#', '\\'])
            || path.chars().any(|c| c.is_control() || c.is_whitespace())
        {
            return Err("Invalid track URL");
        }
    }
    Ok(catalog)
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn reads_example() {
        let source = parse(include_str!("../../docs/dazzit-source.json")).unwrap();
        assert_eq!(source.tracks.len(), 1);
        assert!(parse(
            &include_str!("../../docs/dazzit-source.json")
                .replace("\"version\": 1", "\"version\": 2")
        )
        .is_err());
    }
    #[test]
    fn reads_m3u() {
        let c = parse(
            "\u{feff}#EXTM3U\r\n#PLAYLIST:Hi\n#EXTINF:-1,First\nhttps://example.org/a\nhttps://example.org/b.wav?key=foo",
        )
        .unwrap();
        assert_eq!(c.name, "Hi");
        assert_eq!(c.tracks[0].title, "First");
        assert_eq!(c.tracks[1].title, "b.wav");
    }
    #[test]
    fn rejects_invalid() {
        for v in [
            "#EXTM3U\nfile:///a.wav",
            "https://user@example.org/audio",
            "<html></html>",
            "#EXT-X-TARGETDURATION:1\nhttps://example.org/a",
            "https://example.org/a\rheader",
            r#"{"version":1,"name":"x","tracks":[],"script":"exec"}"#,
        ] {
            assert!(parse(v).is_err());
        }
        assert!(parse(&"https://example.org/a\n".repeat(2001)).is_err());
    }
}
