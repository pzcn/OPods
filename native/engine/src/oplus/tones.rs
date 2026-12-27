//! Installation of official earbud prompt resources (type 4). This is deliberately
//! separate from firmware updates, phone previews, and the default-theme switch.
use super::*;

#[cfg(test)]
mod tests;

const DEVICE: u8 = 4;
const MAX_SIZE: usize = 8 * 1024 * 1024;
const TIMEOUT: u64 = 5_000;

#[derive(Clone, Debug, PartialEq, Serialize)]
pub struct ToneProgress {
    pub id: i32,
    pub percent: u8,
    pub status: &'static str,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Step {
    Inspect,
    Mtu,
    Prepare,
    Sync,
    Start,
    Data,
    Block,
    Validate,
    Commit,
    Select,
    Verify,
}

struct Image {
    sync: Vec<u8>,
    start: Vec<u8>,
    payload: Vec<u8>,
}

fn le32(b: &[u8], at: usize) -> Option<u32> {
    Some(u32::from_le_bytes(b.get(at..at + 4)?.try_into().ok()?))
}

fn crc32(b: &[u8]) -> u32 {
    let mut crc = u32::MAX;
    for byte in b {
        crc ^= u32::from(*byte);
        for _ in 0..8 {
            crc = (crc >> 1) ^ (0xedb88320 & 0u32.wrapping_sub(crc & 1));
        }
    }
    !crc
}

impl Image {
    // Only the single prompt section in an official package may reach DATA.
    // Unknown containers, firmware sections and foreign PIDs are not uploadable.
    fn parse(product: &str, b: &[u8], legacy_sync: [u8; 4]) -> Option<Self> {
        if !(128..=MAX_SIZE).contains(&b.len()) {
            return None;
        }
        if !b.starts_with(b"OPKG") {
            // Only these verified older formats have no product-bearing header.
            // Their exact catalog (PID, color, digest and size) is checked by the host.
            if !matches!(product, "063C10" | "062014" | "063014" | "063414") {
                return None;
            }
            let mut sync = legacy_sync.to_vec();
            sync.push(DEVICE);
            let mut start = vec![DEVICE, 0];
            start.extend((b.len() as u32).to_le_bytes());
            return Some(Self {
                sync,
                start,
                payload: b.to_vec(),
            });
        }
        if b[4] != 1
            || b[9] != 3
            || le32(b, 42)? as usize != b.len() - 46
            || b[46] != 0
            || le32(b, 47)? != u32::from_str_radix(product, 16).ok()?
            || b[54] != 1
        {
            return None;
        }
        let header = le32(b, 5)? as usize;
        if !(46..=b.len()).contains(&header) {
            return None;
        }
        let section_len = le32(b, 9 + header)? as usize;
        if !(104..=b.len()).contains(&section_len) {
            return None;
        }
        let first = 13 + header;
        let s = b.get(first..first + section_len)?;
        let offset = le32(s, 100)? as usize;
        let size = le32(s, 60)? as usize;
        let name = s[1..33].split(|v| *v == 0).next()?;
        if s[0] != 13
            || name != b"enco_personal_prompt.bin"
            || offset < first + section_len
            || size == 0
            || le32(s, 64)? == 0
            || offset.checked_add(size)? != b.len()
        {
            return None;
        }
        let mut start = vec![DEVICE, 0];
        start.extend(&s[60..64]);
        start.push(b[46]);
        start.extend(&s[64..68]);
        start.extend(u32::from(s[0]).to_le_bytes());
        start.extend(u32::from(b[9]).to_le_bytes());
        start.extend(&s[68..100]);
        for &v in &s[33..36] {
            start.push(match v {
                0..=9 => b'0' + v,
                32..=126 => v,
                _ => return None,
            });
        }
        let date = s[36..60].split(|v| *v == 0).next()?;
        start.extend(date);
        start.resize(78, 0);
        start.extend(name);
        start.resize(110, 0);
        start.extend(s.get(104..136).unwrap_or(&[0; 32]));
        Some(Self {
            sync: vec![0, 0, 0, 0, DEVICE, 1],
            start,
            payload: b[offset..].to_vec(),
        })
    }
    fn prepare(&self) -> Step {
        if self.start.len() == 142 {
            Step::Prepare
        } else {
            Step::Sync
        }
    }
}

pub(super) struct Transfer {
    product: String,
    color: u8,
    id: i32,
    crc: u32,
    select: Vec<u8>,
    image: Image,
    step: Step,
    pub(super) mtu: usize,
    query_mtu: bool,
    block: usize,
    check: bool,
    chunk: usize,
    block_start: usize,
    offset: usize,
    end: usize,
    validation_polls: u8,
    pub(super) ready_at: u64,
}

impl Transfer {
    fn next(&mut self) -> Query {
        let (cmd, data) = match self.step {
            Step::Inspect | Step::Verify => return query(0x121),
            Step::Mtu => (0x30b, vec![DEVICE]),
            Step::Prepare => (0x30a, vec![0]),
            Step::Sync => (0x300, self.image.sync.clone()),
            Step::Start => (0x301, self.image.start.clone()),
            Step::Data => {
                let limit = if self.check {
                    self.block_start + self.block
                } else {
                    self.image.payload.len()
                };
                self.end = (self.offset + self.chunk)
                    .min(limit)
                    .min(self.image.payload.len());
                let mut d = (self.offset as u32).to_le_bytes().to_vec();
                d.extend(&self.image.payload[self.offset..self.end]);
                (0x302, d)
            }
            Step::Block => {
                let mut d = (self.block_start as u32).to_le_bytes().to_vec();
                d.extend(crc32(&self.image.payload[self.block_start..self.offset]).to_le_bytes());
                (0x303, d)
            }
            Step::Validate => return query(0x304),
            Step::Commit => return query(0x306),
            Step::Select => (0x417, self.select.clone()),
        };
        Query {
            cmd,
            data,
            log: false,
        }
    }

    fn advance(&mut self, data: &[u8], now: u64) -> Option<Step> {
        self.ready_at = now;
        let delay = |a, b| u64::from(u16::from_le_bytes([a, b]));
        match (self.step, data) {
            (Step::Mtu, [0, DEVICE, a, b, ..]) => {
                self.mtu = usize::from(u16::from_le_bytes([*a, *b])).min(6000);
                (self.mtu > 15).then(|| self.image.prepare())
            }
            (Step::Prepare, [] | [0, ..]) => Some(Step::Sync),
            // A resume point may refer to a different interrupted transfer.
            (Step::Sync, [0, DEVICE, 0, check @ 0..=1, ..]) if data.len() >= 14 => {
                self.check = *check == 1;
                self.block = (le32(data, 4)? as usize).min(self.image.payload.len());
                self.chunk = usize::from(u16::from_le_bytes([data[8], data[9]]))
                    .min(self.mtu - 15)
                    .min(self.block);
                (self.chunk > 0).then_some(Step::Start)
            }
            (Step::Start, [0, _, 0, 0, 0, 0, 0, ..]) => Some(Step::Data),
            (Step::Data, [0, a, b]) => {
                self.offset = self.end;
                self.ready_at += delay(*a, *b);
                let done = self.offset == self.image.payload.len();
                Some(
                    if self.check && (done || self.offset - self.block_start == self.block) {
                        Step::Block
                    } else if done {
                        Step::Validate
                    } else {
                        Step::Data
                    },
                )
            }
            (Step::Block, [0, ..]) => {
                self.block_start = self.offset;
                Some(if self.offset == self.image.payload.len() {
                    Step::Validate
                } else {
                    Step::Data
                })
            }
            (Step::Validate, [2, a, b, ..]) if self.validation_polls < 60 => {
                self.validation_polls += 1;
                self.ready_at += delay(*a, *b).max(10);
                Some(Step::Validate)
            }
            (Step::Validate, [0, _, _, ..]) => Some(Step::Commit),
            (Step::Commit, [0]) => Some(Step::Select),
            (Step::Select, [0, ..]) => Some(Step::Verify),
            _ => None,
        }
    }
}

impl Oplus {
    pub(super) fn apply_tone_list(&mut self, list: parse::ToneList) {
        let default = list.installed.iter().any(|(id, _)| *id == 1);
        self.state.tone_name = list.name;
        self.state.control(
            "toneTheme",
            list.selected,
            if default && list.selected != 1 {
                vec![1]
            } else {
                vec![]
            },
        );
    }

    pub(super) fn install_tone(
        &mut self,
        product: &str,
        color: u8,
        id: i32,
        title: &str,
        legacy_sync: [u8; 4],
        package: &[u8],
    ) {
        if self.tone.is_some() {
            return;
        }
        let reject = |status| {
            Some(ToneProgress {
                id,
                percent: 0,
                status,
            })
        };
        if !self.state.verified
            || !self.state.ready
            || !self.state.controls_ready
            || self.state.product != product
            || self.state.color != Some(color)
            || !self.bit(33)
            || self.state.value("toneTheme").is_none()
            || id <= 1
            || title.trim().is_empty()
            || title.len() > 96
            || title.encode_utf16().count() > 50
            || title.chars().any(char::is_control)
        {
            self.state.tone_install = reject("mismatch");
            return;
        }
        if self.pending.is_some()
            || !self.pending_changes.is_empty()
            || self.stop.is_some()
            || self.golden_write.is_some()
            || self.pending_golden.is_some()
            || !self.tx_queue.is_empty()
            || !self.urgent_stops.is_empty()
            || !self.urgent_frames.is_empty()
            || self.reload_pending
        {
            self.state.tone_install = reject("busy");
            return;
        }
        let Some(image) = Image::parse(product, package, legacy_sync) else {
            self.state.tone_install = reject("package");
            return;
        };
        let crc = crc32(package);
        if crc == 0 {
            self.state.tone_install = reject("package");
            return;
        }
        let mut select = id.to_le_bytes().to_vec();
        select.extend((package.len() as u32).to_le_bytes());
        select.extend(crc.to_le_bytes());
        select.extend(title.as_bytes());
        self.tone = Some(Transfer {
            product: product.into(),
            color,
            id,
            crc,
            select,
            image,
            step: Step::Inspect,
            query_mtu: self.has("upgradeMtu"),
            mtu: 6000,
            check: false,
            block: 0,
            chunk: 0,
            block_start: 0,
            offset: 0,
            end: 0,
            validation_polls: 0,
            ready_at: 0,
        });
        self.state.tone_install = Some(ToneProgress {
            id,
            percent: 0,
            status: "writing",
        });
    }

    pub(super) fn pump_tone(&mut self, now: u64, out: &mut Batch) {
        let Some(t) = self.tone.as_mut() else { return };
        if t.product != self.state.product || Some(t.color) != self.state.color {
            self.stop_tone("mismatch");
            self.pump(now, out);
            return;
        }
        if now < t.ready_at {
            return;
        }
        let q = t.next();
        self.send_wire(q, None, now, out);
        let waiting = self.waiting.as_mut().unwrap();
        waiting.tone_write = true;
        waiting.deadline = now + TIMEOUT;
    }

    pub(super) fn stop_tone(&mut self, status: &'static str) {
        let Some(t) = self.tone.take() else { return };
        if self.waiting.as_ref().is_some_and(|w| w.tone_write) {
            self.waiting = None;
        }
        if matches!(
            t.step,
            Step::Sync | Step::Start | Step::Data | Step::Block | Step::Validate | Step::Commit
        ) {
            self.enqueue_urgent(query(0x307));
        }
        if status != "confirmed" && matches!(t.step, Step::Commit | Step::Select | Step::Verify) {
            self.enqueue_low(query(0x121));
        }
        self.state.tone_install = Some(ToneProgress {
            id: t.id,
            percent: if status == "confirmed" { 100 } else { 0 },
            status,
        });
    }

    pub(super) fn tone_reply(&mut self, data: &[u8], now: u64) {
        let Some(t) = self.tone.as_mut() else { return };
        if matches!(t.step, Step::Inspect | Step::Verify) {
            let Some(list) = data.strip_prefix(&[0]).and_then(parse::selected_tone) else {
                return self.stop_tone("unconfirmed");
            };
            let selected = list.selected == t.id;
            let stored = list.installed.contains(&(t.id, t.crc));
            let verifying = t.step == Step::Verify;
            if verifying || selected {
                self.apply_tone_list(list);
                return self.stop_tone(if selected { "confirmed" } else { "unconfirmed" });
            }
            t.step = if stored {
                Step::Select
            } else if t.query_mtu {
                Step::Mtu
            } else {
                t.image.prepare()
            };
            self.apply_tone_list(list);
            return;
        }
        let Some(step) = t.advance(data, now) else {
            let status = match data.first() {
                Some(8 | 9) => "busy",
                Some(10) => "both",
                Some(16) => "battery",
                _ => "rejected",
            };
            return self.stop_tone(status);
        };
        t.step = step;
        if let Some(p) = &mut self.state.tone_install {
            p.percent = if matches!(step, Step::Select | Step::Verify) {
                100
            } else {
                (t.offset * 99 / t.image.payload.len()) as u8
            };
        }
    }

    pub(super) fn tone_indication(&mut self, p: &Packet, now: u64, out: &mut Batch) -> bool {
        let Some(t) = self.tone.as_mut() else {
            return false;
        };
        if p.cmd == 0x308 {
            out.frames.push(wire::encode(0x8308, p.seq, &[0]));
            self.stop_tone("rejected");
            return true;
        }
        if t.step != Step::Validate {
            return false;
        }
        out.frames.push(wire::encode(0x8305, p.seq, &[0]));
        if p.data.first() != Some(&0) {
            self.stop_tone("rejected");
        } else {
            if self.waiting.as_ref().is_some_and(|w| w.tone_write) {
                self.waiting = None;
            }
            t.ready_at = now;
            t.step = Step::Commit;
        }
        true
    }
}
