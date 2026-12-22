//! OPlus frame layer. No Bluetooth socket or clock is owned here.
use super::Packet;
const LIMIT: usize = 4096;

pub fn encode(cmd: u16, seq: u8, data: &[u8]) -> Vec<u8> {
    assert!(data.len() <= LIMIT - 7);
    let mut result = vec![0xaa];
    let n = data.len() + 7;
    if n >= 128 {
        result.extend([(n as u8 & 127) | 128, (n >> 7) as u8]);
    } else {
        result.push(n as u8);
    }
    result.extend([0, 0]);
    result.extend(cmd.to_le_bytes());
    result.push(seq);
    result.extend((data.len() as u16).to_le_bytes());
    result.extend(data);
    result
}
#[derive(Default)]
pub struct Stream {
    buffer: Vec<u8>,
    parts: Option<(u8, Vec<u8>)>,
}
impl Stream {
    pub fn feed(&mut self, bytes: &[u8]) -> Vec<Packet> {
        let mut frames = Vec::new();
        for chunk in bytes.chunks(LIMIT) {
            self.buffer.extend(chunk);
            let mut pos = 0;
            while pos < self.buffer.len() {
                let b = &self.buffer[pos..];
                if b[0] != 0xaa {
                    pos += 1;
                    continue;
                }
                if b.len() < 3 {
                    break;
                }
                let (offset, size) = if b[1] & 128 == 0 {
                    (2, b[1] as usize)
                } else {
                    (3, usize::from(b[1] & 127) + (usize::from(b[2]) << 7))
                };
                if !(4..=LIMIT).contains(&size) {
                    pos += 1;
                    continue;
                }
                if b.len() < offset + 2 {
                    break;
                }
                let kind = b[offset] & !0x0c;
                if b[offset + 1] != 0 || kind > 3 || (kind == 0 && size < 7) {
                    pos += 1;
                    continue;
                }
                if b.len() < offset + size {
                    break;
                }
                let part = &b[offset + 2..offset + size];
                pos += offset + size;
                let body = match kind {
                    0 => {
                        self.parts = None;
                        part.to_vec()
                    }
                    1 => {
                        self.parts = (part[0] == 0).then(|| (1, part[1..].to_vec()));
                        continue;
                    }
                    _ => {
                        let Some((expected, mut buf)) = self.parts.take() else {
                            continue;
                        };
                        if expected != part[0] || buf.len() + part.len() > LIMIT {
                            continue;
                        }
                        buf.extend(&part[1..]);
                        if kind == 2 {
                            self.parts = Some((expected.wrapping_add(1), buf));
                            continue;
                        }
                        buf
                    }
                };
                if body.len() < 5
                    || body.len() != 5 + usize::from(u16::from_le_bytes([body[3], body[4]]))
                {
                    continue;
                }
                frames.push(Packet {
                    cmd: u16::from_le_bytes([body[0], body[1]]),
                    seq: body[2],
                    data: body[5..].to_vec(),
                })
            }
            self.buffer.drain(..pos);
        }
        frames
    }
}

#[derive(Default)]
pub struct FastPair(Vec<u8>);
impl FastPair {
    pub fn feed(&mut self, b: &[u8]) -> Option<[u8; 3]> {
        let mut last = None;
        self.0.extend_from_slice(b);
        while self.0.len() >= 4 {
            let len = u16::from_be_bytes([self.0[2], self.0[3]]) as usize;
            if len > 1024 {
                self.0.clear();
                break;
            }
            if self.0.len() < len + 4 {
                break;
            }
            if self.0[..2] == [3, 3] && len == 3 {
                last = Some([self.0[4], self.0[5], self.0[6]])
            }
            self.0.drain(..len + 4);
        }
        last
    }
}
