//! ONNX ModelProto (onnx/onnx.proto). Plan edits from field headers, then stream
//! the weights. Only hash-pinned Basic files are rewritten. Imports are inspected
//! for half precision and unsupported structures before ORT sees the graph.
use std::fs::File;
use std::io::{self, BufReader, BufWriter, ErrorKind, Read, Seek, SeekFrom, Write};

type Input = BufReader<File>;
const BAD: ErrorKind = ErrorKind::InvalidData;

fn number(input: &mut Input) -> io::Result<u64> {
    let mut n = 0;
    for shift in (0..64).step_by(7) {
        let mut byte = [0];
        input.read_exact(&mut byte)?;
        if shift == 63 && byte[0] > 1 {
            return Err(BAD.into());
        }
        n |= u64::from(byte[0] & 127) << shift;
        if byte[0] < 128 {
            return Ok(n);
        }
    }
    Err(BAD.into())
}

fn encode(mut n: u64) -> Vec<u8> {
    let mut bytes = Vec::new();
    while n >= 128 {
        bytes.push(n as u8 | 128);
        n >>= 7;
    }
    bytes.push(n as u8);
    bytes
}

struct Edit {
    start: u64,
    end: u64,
    // None denotes a run of little-endian binary16 weights.
    replacement: Option<Vec<u8>>,
}

#[derive(Clone, Copy)]
enum Message {
    Model,
    Graph,
    Node,
    Attribute,
    Tensor,
    Value,
    Type,
    TensorType,
}

fn scan(input: &mut Input, end: u64, kind: Message, edits: &mut Vec<Edit>) -> io::Result<u64> {
    use Message::*;
    let mut growth = 0;
    let mut raw = None;
    let mut type_attr = false;
    let mut scalar = None;
    loop {
        let pos = input.stream_position()?;
        if pos == end {
            break;
        }
        if pos > end || edits.len() > 65536 {
            return Err(BAD.into());
        }
        let tag = number(input)?;
        let field = tag >> 3;
        let start = input.stream_position()?;
        match tag & 7 {
            0 => {
                let n = number(input)?;
                if n == 10
                    && matches!(
                        (kind, field),
                        (Tensor, 2) | (TensorType, 1) | (Attribute, 3)
                    )
                {
                    scalar = Some(Edit {
                        start,
                        end: input.stream_position()?,
                        replacement: Some(vec![1]),
                    });
                }
                if matches!((kind, field), (Tensor, 14)) && n != 0 {
                    return Err(BAD.into()); // external data
                }
            }
            1 => input.seek_relative(8)?,
            5 => input.seek_relative(4)?,
            2 => {
                let len = number(input)?;
                let data = input.stream_position()?;
                let stop = data.checked_add(len).filter(|&n| n <= end).ok_or(BAD)?;
                let child = match (kind, field) {
                    (Model, 7) => Some(Graph),
                    (Graph, 1) => Some(Node),
                    (Graph, 5) | (Attribute, 5 | 10) => Some(Tensor),
                    (Graph, 11..=13) => Some(Value),
                    (Node, 5) => Some(Attribute),
                    (Value, 2) | (Attribute, 14 | 15) => Some(Type),
                    (Type, 1) => Some(TensorType),
                    // Only flat, self-contained tensor graphs are supported.
                    (Model, 20 | 25)
                    | (Graph, 15)
                    | (Attribute, 6 | 11 | 22 | 23)
                    | (Type, 4 | 5 | 7..=9)
                    | (Tensor, 13) => return Err(BAD.into()),
                    (Tensor, 9) => {
                        raw = Some((start, data, stop));
                        None
                    }
                    (Attribute, 1) if len <= 16 => {
                        let mut name = [0; 16];
                        input.read_exact(&mut name[..len as usize])?;
                        type_attr =
                            matches!(&name[..len as usize], b"to" | b"dtype" | b"output_dtype");
                        continue;
                    }
                    _ => None,
                };
                if let Some(child) = child {
                    let extra = scan(input, stop, child, edits)?;
                    if extra > 0 {
                        let bytes = encode(len + extra);
                        let expanded = extra + bytes.len() as u64;
                        growth += expanded.checked_sub(data - start).ok_or(BAD)?;
                        edits.push(Edit {
                            start,
                            end: data,
                            replacement: Some(bytes),
                        });
                    }
                } else {
                    input.seek_relative(len as i64)?;
                }
            }
            _ => return Err(BAD.into()),
        }
    }
    if matches!(kind, Attribute) && !type_attr {
        return Ok(growth);
    }
    if let Some(edit) = scalar {
        edits.push(edit);
        if matches!(kind, Tensor) {
            let (start, data, stop) = raw.ok_or(BAD)?;
            let len = stop - data;
            if !len.is_multiple_of(2) || len == 0 {
                return Err(BAD.into());
            }
            let bytes = encode(len * 2);
            growth += (len + bytes.len() as u64)
                .checked_sub(data - start)
                .ok_or(BAD)?;
            edits.push(Edit {
                start,
                end: data,
                replacement: Some(bytes),
            });
            edits.push(Edit {
                start: data,
                end: stop,
                replacement: None,
            });
        }
    }
    Ok(growth)
}

// Binary16 normals have the same significand in binary32 after shifting the
// fraction by 13 bits. Subnormals are exact multiples of 2^-24.
fn widen(bits: u16) -> io::Result<f32> {
    let sign = u32::from(bits & 0x8000) << 16;
    let magnitude = u32::from(bits & 0x7fff);
    let value = match magnitude >> 10 {
        31 => return Err(BAD.into()),
        0 => (magnitude as f32 / 16777216.0).to_bits(),
        _ => (magnitude << 13) + (112 << 23),
    };
    Ok(f32::from_bits(sign | value))
}

pub(crate) fn prepare(source: &str, destination: Option<&str>) -> io::Result<bool> {
    let file = File::open(source)?;
    let len = file.metadata()?.len();
    if !(1..=96 << 20).contains(&len) {
        return Err(BAD.into());
    }
    let mut input = BufReader::new(file);
    let mut edits = Vec::new();
    scan(&mut input, len, Message::Model, &mut edits)?;
    let Some(path) = destination else {
        return Ok(!edits.is_empty());
    };
    if edits.is_empty() || len > 48 << 20 {
        return Err(BAD.into());
    }
    edits.sort_unstable_by_key(|e| e.start);
    input.rewind()?;
    let mut output = BufWriter::new(File::create_new(path)?);
    let mut buf = [0u8; 16384];
    for edit in edits {
        let copy = edit
            .start
            .checked_sub(input.stream_position()?)
            .ok_or(BAD)?;
        if io::copy(&mut input.by_ref().take(copy), &mut output)? != copy {
            return Err(BAD.into());
        }
        if let Some(bytes) = edit.replacement {
            output.write_all(&bytes)?;
            input.seek(SeekFrom::Start(edit.end))?;
        } else {
            let mut left = edit.end - edit.start;
            while left > 0 {
                let n = left.min(buf.len() as u64) as usize;
                input.read_exact(&mut buf[..n])?;
                for pair in buf[..n].as_chunks::<2>().0 {
                    output.write_all(&widen(u16::from_le_bytes(*pair))?.to_le_bytes())?;
                }
                left -= n as u64;
            }
        }
    }
    io::copy(&mut input, &mut output)?;
    output.flush()?;
    Ok(true)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn widens_normal_subnormal_and_signed_zero_exactly() {
        assert_eq!(widen(0x8000).unwrap().to_bits(), (-0.0f32).to_bits());
        assert_eq!(widen(1).unwrap(), 2.0f32.powi(-24));
        assert_eq!(widen(0x7bff).unwrap(), 65504.0);
        assert!(widen(0x7c00).is_err());
        assert!(widen(0x7e00).is_err());
    }

    #[test]
    fn expands_only_half_weights_casts_and_tensor_types() {
        let dir = std::env::temp_dir().join(format!("stem-precision-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let src = dir.join("source");
        let dst = dir.join("converted");
        // Model -> graph -> Cast(to=FLOAT16), initializer (-2), value_info.
        let data = [
            58, 28, 10, 8, 42, 6, 10, 2, b't', b'o', 24, 10, 42, 6, 16, 10, 74, 2, 0, 192, 106, 8,
            18, 6, 10, 4, 8, 10, 18, 0,
        ];
        std::fs::write(&src, data).unwrap();
        let source = src.to_str().unwrap();
        let dest = dst.to_str().unwrap();
        assert!(prepare(source, None).unwrap());
        assert!(prepare(source, Some(dest)).unwrap());
        let expected = [
            58, 30, 10, 8, 42, 6, 10, 2, b't', b'o', 24, 1, 42, 8, 16, 1, 74, 4, 0, 0, 0, 192, 106,
            8, 18, 6, 10, 4, 8, 1, 18, 0,
        ];
        assert_eq!(std::fs::read(&dst).unwrap(), expected);
        assert!(!prepare(dest, None).unwrap());
        std::fs::write(&src, &data[..data.len() - 1]).unwrap();
        assert!(prepare(source, None).is_err());
        std::fs::remove_dir_all(dir).unwrap();
    }
}
