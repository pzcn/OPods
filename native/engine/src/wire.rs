//! OPlus frame layer. No Bluetooth socket or clock is owned here.
use super::Packet;
const LIMIT: usize = 4096;

/// A resource DATA command has one logical sequence number and one reply.
/// The SPP peer may require the command to span several smaller AA frames.
pub(super) fn resource_data(seq: u8, data: &[u8], mtu: usize, out: &mut Vec<Vec<u8>>) {
    let limit = mtu.min(660);
    if data.len() + 10 <= limit {
        out.push(encode(0x302, seq, data));
        return;
    }
    let mut body = vec![0x02, 0x03, seq];
    body.extend((data.len() as u16).to_le_bytes());
    body.extend(data);
    let chunks = body.chunks(limit - 6);
    let count = chunks.len();
    for (n, part) in chunks.enumerate() {
        let size = part.len() + 3;
        let mut packet = vec![0xaa];
        if size < 128 {
            packet.push(size as u8);
        } else {
            packet.extend([size as u8 | 128, (size >> 7) as u8]);
        }
        let kind = if n == 0 {
            1
        } else if n + 1 == count {
            3
        } else {
            2
        };
        packet.extend([kind, 0, n as u8]);
        packet.extend(part);
        out.push(packet);
    }
}

pub fn encode(cmd: u16, seq: u8, data: &[u8]) -> Vec<u8> {
    assert!(data.len() <= LIMIT - 7);
    let n = data.len() + 7;
    let mut result = Vec::with_capacity(n + 3);
    result.push(0xaa);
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
            self.buffer.extend_from_slice(chunk);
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
                // A whole frame has two length fields. Reject conflicting lengths
                // as soon as the header arrives, even when the outer size is large.
                if kind == 0 && b.len() >= offset + 7 {
                    let payload = u16::from_le_bytes([b[offset + 5], b[offset + 6]]);
                    if size != 7 + usize::from(payload) {
                        self.parts = None;
                        pos += 1;
                        continue;
                    }
                }
                if b.len() < offset + size {
                    break;
                }
                let part = &b[offset + 2..offset + size];
                pos += offset + size;
                let assembled;
                let body: &[u8] = match kind {
                    0 => {
                        self.parts = None;
                        part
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
                        buf.extend_from_slice(&part[1..]);
                        if kind == 2 {
                            self.parts = Some((expected.wrapping_add(1), buf));
                            continue;
                        }
                        if buf.len() < 5
                            || buf.len() != 5 + usize::from(u16::from_le_bytes([buf[3], buf[4]]))
                        {
                            continue;
                        }
                        assembled = buf;
                        &assembled
                    }
                };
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
        self.for_each_battery(b, |report| last = Some(report));
        last
    }

    pub(crate) fn for_each_battery(&mut self, b: &[u8], mut report: impl FnMut([u8; 3])) {
        // A complete standalone battery message needs no reassembly buffer.
        if let ([], [3, 3, 0, 3, left, right, case]) = (self.0.as_slice(), b) {
            report([*left, *right, *case]);
            return;
        }
        for chunk in b.chunks(LIMIT) {
            self.0.extend_from_slice(chunk);
            let mut pos = 0;
            while self.0.len() - pos >= 4 {
                let frame = &self.0[pos..];
                let len = u16::from_be_bytes([frame[2], frame[3]]) as usize;
                if len > 1024 {
                    self.0.clear();
                    return;
                }
                if frame.len() < len + 4 {
                    break;
                }
                if frame[..2] == [3, 3] && len == 3 {
                    report([frame[4], frame[5], frame[6]]);
                }
                pos += len + 4;
            }
            self.0.drain(..pos);
        }
    }
}
