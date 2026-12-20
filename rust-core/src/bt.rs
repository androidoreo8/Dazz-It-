//! Dazz It Bluetooth stereo blocks. Two 16-bit predictors and step indices,
//! followed by one byte per stereo frame (left in the low nibble).
use crate::api::PlayerError;

const STEPS: [i32; 89] = [
    7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66,
    73, 80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449,
    494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272,
    2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493,
    10442, 11487, 12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767,
];

fn invalid() -> PlayerError {
    PlayerError::Decode {
        msg: "Malformed Bluetooth audio block".into(),
    }
}

struct Channel {
    value: i32,
    index: usize,
}

impl Channel {
    fn apply(&mut self, code: u8) -> i16 {
        let step = STEPS[self.index];
        let mut delta = step >> 3;
        for bit in 0..3 {
            if code & (1 << bit) != 0 {
                delta += step >> (2 - bit);
            }
        }
        self.value = (self.value + if code & 8 != 0 { -delta } else { delta }).clamp(-32768, 32767);
        let change = [-1, -1, -1, -1, 2, 4, 6, 8][usize::from(code & 7)];
        self.index = (self.index as i32 + change).clamp(0, 88) as usize;
        self.value as i16
    }

    fn encode(&mut self, sample: i32) -> u8 {
        let delta = sample - self.value;
        let mut code = if delta < 0 { 8 } else { 0 };
        let mut left = delta.abs();
        for shift in 0..3 {
            let part = STEPS[self.index] >> shift;
            if left >= part {
                left -= part;
                code |= 4 >> shift;
            }
        }
        self.apply(code);
        code
    }
}

pub fn pack(pcm: &[u8], bits: u16, divisor: u8) -> Result<Vec<u8>, PlayerError> {
    let width = usize::from(bits / 8);
    if !matches!(bits, 16 | 24)
        || !(1..=16).contains(&divisor)
        || pcm.is_empty()
        || pcm.len() > 65535
        || !pcm.len().is_multiple_of(width * 2)
    {
        return Err(invalid());
    }
    let mut frames = pcm.chunks(width * 2 * usize::from(divisor)).map(|group| {
        let avg = |channel: usize| {
            let sum: i32 = group
                .chunks_exact(width * 2)
                .map(|frame| {
                    let end = (channel + 1) * width;
                    i32::from(i16::from_le_bytes([frame[end - 2], frame[end - 1]]))
                })
                .sum();
            sum / (group.len() / (width * 2)) as i32
        };
        [avg(0), avg(1)]
    });
    let first = frames.next().ok_or_else(invalid)?;
    let second = frames.next();
    let mut data = Vec::with_capacity(frames.len() + 7);
    let mut init = |ch: usize| {
        let value = first[ch];
        let diff = second.map_or(0, |f| (f[ch] - value).abs());
        let index = STEPS.partition_point(|&s| s < diff).min(88);
        data.extend_from_slice(&(value as i16).to_le_bytes());
        data.push(index as u8);
        Channel { value, index }
    };
    let mut l = init(0);
    let mut r = init(1);
    for frame in second.into_iter().chain(frames) {
        data.push(l.encode(frame[0]) | (r.encode(frame[1]) << 4));
    }
    Ok(data)
}

pub fn unpack(data: &[u8]) -> Result<Vec<u8>, PlayerError> {
    if !(6..=16388).contains(&data.len()) || data[2] > 88 || data[5] > 88 {
        return Err(invalid());
    }
    let read = |i: usize| Channel {
        value: i32::from(i16::from_le_bytes([data[i], data[i + 1]])),
        index: usize::from(data[i + 2]),
    };
    let (mut l, mut r) = (read(0), read(3));
    let mut pcm = Vec::with_capacity((data.len() - 5) * 4);
    pcm.extend_from_slice(&data[..2]);
    pcm.extend_from_slice(&data[3..5]);
    for &code in &data[6..] {
        pcm.extend_from_slice(&l.apply(code & 15).to_le_bytes());
        pcm.extend_from_slice(&r.apply(code >> 4).to_le_bytes());
    }
    Ok(pcm)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn silent_stereo_and_high_rate() {
        for (bits, div) in [(16, 1), (24, 2), (24, 16)] {
            let pcm = vec![0; 480 * usize::from(bits / 4u16) * usize::from(div)];
            let packed = pack(&pcm, bits, div).unwrap();
            assert_eq!(packed.len(), 485);
            assert_eq!(unpack(&packed).unwrap(), vec![0; 1920]);
        }
    }
    #[test]
    fn preserves_channel_order_and_rejects_malformed_input() {
        let pcm = [0x00, 0x40, 0x00, 0xc0].repeat(80);
        assert_eq!(unpack(&pack(&pcm, 16, 1).unwrap()).unwrap(), pcm);
        assert!(unpack(&[0, 0, 89, 0, 0, 0]).is_err());
        let oversized = vec![0; 65536];
        assert!(pack(&oversized, 16, 1).is_err());
        assert!(pack(&[0; 5], 16, 1).is_err());
        assert!(pack(&[0; 6], 24, 0).is_err());
    }
}
