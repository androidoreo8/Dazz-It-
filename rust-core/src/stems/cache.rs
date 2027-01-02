use super::{invalid, Result};
use crate::api::PlayerError;
use serde::{Deserialize, Serialize};
use std::fs;
use std::path::{Path, PathBuf};

fn io(_: std::io::Error) -> PlayerError {
    PlayerError::Io {
        msg: "Stem cache unavailable".into(),
    }
}

fn digest(key: &str) -> bool {
    key.len() == 64 && key.bytes().all(|b| b.is_ascii_hexdigit())
}

#[derive(Clone, Copy, PartialEq, Serialize, Deserialize)]
pub(super) struct Layout {
    pub rate: u32,
    pub channels: u8,
    pub start: u64,
    pub total: u64,
    pub hop: u64,
    pub overlap: u64,
}

impl Layout {
    pub fn progress(self, frames: u64) -> u32 {
        (100 * frames / self.total) as u32
    }

    fn size(self, frame: u64) -> u64 {
        (self.total - frame).min(self.hop) * 12 + 4
    }
}

pub(super) struct Cache {
    dir: PathBuf,
    pub layout: Layout,
}

fn publish(path: &Path, data: &[u8]) -> Result<()> {
    let tmp = path.with_extension("partial");
    if let Err(err) = fs::write(&tmp, data).and_then(|()| fs::rename(&tmp, path)) {
        let _ = fs::remove_file(&tmp);
        return Err(io(err));
    }
    Ok(())
}

fn clean_partials(dir: &Path) {
    let Ok(entries) = fs::read_dir(dir) else {
        return;
    };
    for entry in entries.flatten() {
        if entry.path().extension().is_some_and(|e| e == "partial") {
            let _ = fs::remove_file(entry.path());
        }
    }
}

fn storage_full() -> PlayerError {
    PlayerError::Io {
        msg: "storage".into(),
    }
}

impl Cache {
    pub(super) fn temp_path(&self, name: &str) -> PathBuf {
        self.dir.join(format!("{name}.partial"))
    }

    pub(super) fn chunk_path(&self, frame: u64) -> PathBuf {
        self.dir.join(frame.to_string())
    }

    pub(super) fn clean_temp(&self) {
        clean_partials(&self.dir);
    }

    fn directory(root: &str, key: &str) -> Result<PathBuf> {
        if !digest(key) {
            return Err(invalid());
        }
        Ok(Path::new(root).join(key))
    }

    pub fn create(root: &str, key: &str, layout: Layout) -> Result<Self> {
        let dir = Self::directory(root, key)?;
        fs::create_dir_all(&dir).map_err(io)?;
        clean_partials(&dir);
        let index = dir.join("index");
        if index.exists() {
            if Self::open(root, key)?.layout != layout {
                return Err(invalid());
            }
        } else {
            let bytes = serde_json::to_vec(&layout).map_err(|_| invalid())?;
            publish(&index, &bytes)?;
        }
        Ok(Self { dir, layout })
    }

    pub fn open(root: &str, key: &str) -> Result<Self> {
        let dir = Self::directory(root, key)?;
        let bytes = fs::read(dir.join("index")).map_err(io)?;
        let layout: Layout = serde_json::from_slice(&bytes).map_err(|_| invalid())?;
        if !(8000..=192000).contains(&layout.rate)
            || !(1..=2).contains(&layout.channels)
            || layout.total == 0
            || layout.total > u64::from(u32::MAX)
            || !(100..=3840000).contains(&layout.hop)
        {
            return Err(invalid());
        }
        Ok(Self { dir, layout })
    }

    pub fn read(&self, frame: u64) -> Option<Vec<u8>> {
        let path = self.dir.join(frame.to_string());
        if frame >= self.layout.total || path.metadata().ok()?.len() != self.layout.size(frame) {
            return None;
        }
        let mut data = fs::read(path).ok()?;
        if data.len() as u64 != self.layout.size(frame) {
            return None;
        }
        let crc = data.split_off(data.len() - 4);
        (crc == crc32fast::hash(&data).to_le_bytes()).then_some(data)
    }

    pub fn ready(&self) -> u64 {
        let mut frame = 0;
        while self.read(frame).is_some() {
            frame += self.layout.hop;
        }
        frame.min(self.layout.total)
    }

    pub fn write(&self, frame: u64, samples: &[f32]) -> Result<()> {
        if samples.len() as u64 * 2 + 4 != self.layout.size(frame) {
            return Err(invalid());
        }
        let mut bytes = Vec::with_capacity(samples.len() * 2 + 4);
        for x in samples {
            if !x.is_finite() {
                return Err(super::commit_error("nonfinite", "all", 1));
            }
            bytes.extend_from_slice(&((x * 32768.0).round() as i16).to_le_bytes());
        }
        bytes.extend_from_slice(&crc32fast::hash(&bytes).to_le_bytes());
        publish(&self.dir.join(frame.to_string()), &bytes)
    }

    // One preparer owns this private directory. Never follow links or evict either live song.
    pub fn reserve(&self, limit: u64, free: u64, playing: &str, ready: u64) -> Result<()> {
        let l = self.layout;
        let remaining = l.total - ready;
        let needed = remaining * 12 + 4 * remaining.div_ceil(l.hop);
        // Reserve room for temporary per-stem files while a window commits.
        let margin = if l.rate > 48000 { 96 << 20 } else { 64 << 20 };
        if needed > limit || needed > free.saturating_sub(margin) {
            return Err(storage_full());
        }
        let mut used = 0;
        let mut oldest = Vec::new();
        let root = self.dir.parent().ok_or_else(invalid)?;
        for item in fs::read_dir(root).map_err(io)? {
            let item = item.map_err(io)?;
            let name = item.file_name();
            let key = name.to_string_lossy();
            if !digest(&key) || !item.file_type().map_err(io)?.is_dir() {
                continue;
            }
            if key != playing && item.path() != self.dir {
                clean_partials(&item.path());
            }
            let mut size = 0;
            for child in fs::read_dir(item.path()).map_err(io)? {
                size += child.map_err(io)?.metadata().map_err(io)?.len();
            }
            used += size;
            if key != playing && item.path() != self.dir {
                let modified = item.metadata().map_err(io)?.modified().map_err(io)?;
                oldest.push((modified, item.path(), size));
            }
        }
        oldest.sort_unstable();
        if used - oldest.iter().map(|entry| entry.2).sum::<u64>() + needed > limit {
            return Err(storage_full());
        }
        for (_, path, size) in oldest {
            if used + needed <= limit {
                break;
            }
            fs::remove_dir_all(path).map_err(io)?;
            used -= size;
        }
        Ok(())
    }
}
