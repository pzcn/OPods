//! In-memory peripheral for preview and regression tests. No transport leaves this module.
use super::*;
use crate::oplus::Oplus;
use crate::wire::{encode, Stream};
use std::collections::HashMap;
struct MockPeer {
    addr: [u8; 6],
    state: u8,
    flags: u8,
    name: &'static str,
}
pub struct Preview {
    inner: Oplus,
    replies: HashMap<u16, Vec<u8>>,
    switches: HashMap<u8, u8>,
    pub reject: Option<u8>,
    pub ignore: bool,
    pub silent: bool,
    lid: bool,
    cycle: u8,
    cycle_right: u8,
    clip: bool,
    peers: Vec<MockPeer>,
    priority: Option<[u8; 6]>,
}
impl Preview {
    pub fn new(clip: bool) -> Self {
        Self::with_probe(clip, Probe::default())
    }
    pub fn with_probe(clip: bool, probe: Probe) -> Self {
        let name = if clip {
            "OPPO Enco Clip2"
        } else {
            "OPPO Enco X3"
        };
        let mut replies = HashMap::from([
            (0x100, vec![255; 8]),
            (0x103, vec![16, if clip { 224 } else { 116 }, 6]),
            (0x10b, vec![if clip { 1 } else { 2 }]),
            (
                0x200,
                if clip {
                    vec![4, 1, 2, 5, 6]
                } else {
                    vec![8, 1, 2, 3, 4, 5, 6, 8, 14]
                },
            ),
            (
                0x106,
                vec![
                    3,
                    1,
                    if clip { 96 } else { 82 },
                    2,
                    if clip { 91 } else { 76 },
                    3,
                    188,
                ],
            ),
            (0x109, vec![3, 1, 7, 2, 7, 3, 4]),
            (0x10c, vec![1, 1, 128]),
            (0x10f, vec![0]),
            (0x114, vec![8]),
            (0x123, vec![70, 1]),
            (0x130, vec![4]),
            (0x12a, vec![1]),
            (0x12b, vec![0, 2, 0, 3]),
            (0x122, vec![0]),
            (0x102, vec![0x9a, 0x07]),
            (0x119, vec![1, 1]),
            (0x129, vec![0]),
            (0x126, vec![0]),
            (0x12e, vec![0]),
            (0x131, vec![0]),
            (0x105, b"\x021,2,101,2,2,101".to_vec()),
        ]);
        if !clip {
            let mut record = vec![3, 12];
            for (i, v) in [1, 0, -2, 3, 4, 2, 0, 1, 1, -1, 3, 2].iter().enumerate() {
                record.extend([1 + (i / 6) as u8, 1 + (i % 6) as u8, *v as u8]);
            }
            let default_id: u32 = 1_735_000_000;
            record.extend(default_id.to_be_bytes());
            record.extend(b"Default");
            replies.insert(0x115, record);
            let mut scan = vec![3, 0xa8, 0x00];
            for i in 0u8..168 {
                scan.push(i.wrapping_mul(7).wrapping_add(13));
            }
            scan.extend(default_id.to_be_bytes());
            replies.insert(0x11e, scan);
        }
        let mut gestures = vec![0];
        for side in [1, 2] {
            for (a, f) in [(1, 1), (2, 6), (3, 5), (4, 8), (5, 7)] {
                if clip && (a == 1 || a == 4) {
                    continue;
                }
                gestures.extend([side, 1, a, f]);
                gestures[0] += 1;
            }
        }
        for (action, function) in if clip {
            [(2, 29), (3, 0)]
        } else {
            [(1, 29), (2, 28)]
        } {
            gestures.extend([4, 6, action, function]);
            gestures[0] += 1;
        }
        replies.insert(0x108, gestures);
        Self {
            inner: Oplus::with_probe(name, probe),
            replies,
            switches: HashMap::from([(4, 1), (17, 1), (24, 1), (22, 1), (34, 1), (35, 1), (36, 1)]),
            reject: None,
            ignore: false,
            silent: false,
            lid: true,
            cycle: 7,
            cycle_right: 7,
            clip,
            peers: vec![
                MockPeer {
                    addr: [1, 2, 3, 4, 5, 6],
                    state: 2,
                    flags: 0x0b,
                    name: "Phone",
                },
                MockPeer {
                    addr: [7, 8, 9, 10, 11, 12],
                    state: 0,
                    flags: 0x10,
                    name: "Laptop",
                },
            ],
            priority: None,
        }
    }
    fn encode_peers(&self) -> Vec<u8> {
        let mut out = vec![self.peers.len() as u8];
        for peer in &self.peers {
            out.extend(peer.addr);
            out.push((3 + peer.name.len()) as u8);
            out.push(peer.state);
            out.push(peer.flags);
            out.push(peer.name.len() as u8);
            out.extend(peer.name.as_bytes());
        }
        out
    }
    fn scanning(&self) -> bool {
        self.current()
            .discovery
            .as_ref()
            .is_some_and(|d| !d.current.is_empty())
    }
    fn respond(&mut self, p: Packet) -> Vec<u8> {
        let mut result = vec![0];
        let b = p.data;
        if p.cmd >> 8 == 4 {
            if let Some(r) = self.reject.take() {
                result[0] = r
            } else if !self.ignore {
                match p.cmd {
                    0x403 => {
                        self.switches.insert(b[0], b[1]);
                    }
                    0x404 if b[0] == 2 => {
                        if b.get(1) == Some(&2) {
                            self.cycle_right = b[2];
                        } else {
                            self.cycle = b[2];
                        }
                    }
                    0x404 | 0x406 | 0x422 | 0x427 | 0x401 => {
                        let cmd = match p.cmd {
                            0x404 => 0x10c,
                            0x406 => 0x10f,
                            0x422 => 0x12a,
                            0x427 => 0x130,
                            _ => 0x108,
                        };
                        self.replies.insert(cmd, b.clone());
                    }
                    0x423 if !b.is_empty() => {
                        self.replies.insert(0x12b, vec![b[0], 2, 0, 3]);
                    }
                    0x429 if !b.is_empty() => match b[0] {
                        1 | 2 if b.len() == 7 => {
                            let mut mac = [0u8; 6];
                            for (dst, &src) in mac.iter_mut().zip(b[1..7].iter().rev()) {
                                *dst = src;
                            }
                            if let Some(peer) = self.peers.iter_mut().find(|p| p.addr == mac) {
                                peer.state = if b[0] == 1 { 2 } else { 0 };
                            } else {
                                result[0] = 2;
                            }
                        }
                        3 if b.len() == 7 => {
                            let mut mac = [0u8; 6];
                            for (dst, &src) in mac.iter_mut().zip(b[1..7].iter().rev()) {
                                *dst = src;
                            }
                            if let Some(pos) = self.peers.iter().position(|p| p.addr == mac) {
                                if self.peers[pos].state == 2 {
                                    result[0] = 2;
                                } else {
                                    self.peers.remove(pos);
                                    if self.priority == Some(mac) {
                                        self.priority = None;
                                    }
                                }
                            } else {
                                result[0] = 2;
                            }
                        }
                        4 if b.len() >= 2 => {
                            if b[1] == 0 {
                                self.priority = None;
                            } else if b[1] == 1 && b.len() == 8 {
                                let mut mac = [0u8; 6];
                                for (dst, &src) in mac.iter_mut().zip(b[2..8].iter().rev()) {
                                    *dst = src;
                                }
                                if self.peers.iter().any(|p| p.addr == mac) {
                                    self.priority = Some(mac);
                                } else {
                                    result[0] = 2;
                                }
                            } else {
                                result[0] = 2;
                            }
                        }
                        _ => result[0] = 1,
                    },
                    0x418 if b.len() >= 6 => {
                        let action = b[0];
                        let mut preset = b.clone();
                        let active_eq = self
                            .replies
                            .get(&0x10f)
                            .and_then(|v| v.first().copied())
                            .unwrap_or(0);
                        let mut next_eq = active_eq;
                        let list = self.replies.get_mut(&0x122).unwrap();
                        match action {
                            1 => {
                                if list[0] >= 3 {
                                    result[0] = 2;
                                } else {
                                    preset[3] = 4 + list[0];
                                    list[0] += 1;
                                    preset[0] = 1;
                                    next_eq = preset[3];
                                    result.push(preset[3]);
                                    list.extend(preset);
                                }
                            }
                            2 => {
                                let mut pos = 1;
                                let mut found = false;
                                while pos < list.len() {
                                    let end = pos + 6 + list[pos + 4] as usize;
                                    let next = end + 3 * list[end - 1] as usize;
                                    if list[pos + 3] == preset[3] {
                                        preset[0] = 1;
                                        next_eq = preset[3];
                                        list.splice(pos..next, preset);
                                        found = true;
                                        break;
                                    }
                                    pos = next;
                                }
                                if !found {
                                    result[0] = 2;
                                }
                            }
                            3 => {
                                let target_id = preset[3];
                                let mut pos = 1;
                                let mut found = false;
                                while pos < list.len() {
                                    let end = pos + 6 + list[pos + 4] as usize;
                                    let next = end + 3 * list[end - 1] as usize;
                                    if list[pos + 3] == target_id {
                                        list.drain(pos..next);
                                        list[0] = list[0].saturating_sub(1);
                                        found = true;
                                        break;
                                    }
                                    pos = next;
                                }
                                if !found {
                                    result[0] = 2;
                                } else {
                                    if active_eq == target_id {
                                        next_eq = 0;
                                    }
                                    // Simulate OPPO firmware renumbering remaining custom presets.
                                    let mut renum_pos = 1;
                                    let mut next_id = 4u8;
                                    while renum_pos < list.len() {
                                        let old_id = list[renum_pos + 3];
                                        if active_eq == old_id && active_eq != target_id {
                                            next_eq = next_id;
                                        }
                                        list[renum_pos + 3] = next_id;
                                        let end = renum_pos + 6 + list[renum_pos + 4] as usize;
                                        renum_pos = end + 3 * list[end - 1] as usize;
                                        next_id += 1;
                                    }
                                }
                            }
                            _ => result[0] = 1,
                        }
                        if result[0] == 0 {
                            // Keep the `selected` flag byte consistent with active EQ.
                            let mut pos = 1;
                            while pos < list.len() {
                                list[pos] = u8::from(list[pos + 3] == next_eq);
                                let end = pos + 6 + list[pos + 4] as usize;
                                pos = end + 3 * list[end - 1] as usize;
                            }
                            self.replies.insert(0x10f, vec![next_eq]);
                        }
                    }
                    0x40e => {
                        if b == [2] {
                            self.replies.insert(0x115, vec![0]);
                        } else if b.len() >= 42 && b[..2] == [3, 12] {
                            self.replies.insert(0x115, b.clone());
                        }
                    }
                    0x415 => {
                        if b == [2] {
                            self.replies.insert(0x11e, vec![0]);
                        } else if b.len() >= 7 && b[0] == 3 {
                            self.replies.insert(0x11e, b.clone());
                        }
                    }
                    _ => {}
                }
            }
        } else if p.cmd == 0x10d {
            let pairs = b[1..]
                .iter()
                .filter(|id| {
                    matches!(
                        id,
                        4 | 6 | 11 | 17 | 21 | 22 | 24 | 28 | 34 | 35 | 36 | 53 | 55 | 62
                    ) || (!self.clip && matches!(id, 39 | 40))
                })
                .copied()
                .collect::<Vec<_>>();
            // For unmapped switches simulate several plausible report outcomes.
            if pairs.is_empty() && b.len() == 2 && self.scanning() {
                let reply: &[u8] = match b[1] {
                    58 => return Vec::new(), // No reply.
                    52 => &[14],             // Requires wearing the earbuds.
                    59 => &[0, 0],           // Acknowledged without switch data.
                    _ => &[1],               // Explicitly unsupported.
                };
                return encode(0x810d, p.seq, reply);
            }
            result.push(pairs.len() as u8);
            for id in pairs {
                result.extend([id, *self.switches.get(&id).unwrap_or(&0)])
            }
        } else if p.cmd == 0x10c && b.first() == Some(&2) {
            let side = b.get(1).copied().unwrap_or(1);
            result.extend([
                2,
                side,
                if side == 2 {
                    self.cycle_right
                } else {
                    self.cycle
                },
            ])
        } else if p.cmd == 0x112 {
            result.extend(self.encode_peers())
        } else if p.cmd == 0x132 && b.first() == Some(&2) {
            if let Some(mac) = self.priority {
                result.extend([2, 1]);
                result.extend(mac);
            } else {
                result.extend([2, 0]);
            }
        } else if let Some(d) = self.replies.get(&p.cmd) {
            result.extend(d)
        }
        let mut response = encode(p.cmd | 0x8000, p.seq, &result);
        if p.cmd == 0x403 && result[0] == 0 && !self.ignore {
            if let Some(&v) = self.switches.get(&6) {
                response.extend(encode(0x503, 255, &[1, 6, v]));
            }
        }
        if p.cmd == 0x405 && result[0] == 0 {
            response.extend(encode(0x204, 255, &[4, 1, 1, 2, 1]));
        }
        if p.cmd == 0x40d && result[0] == 0 && b == [6, 1] && !self.ignore {
            self.replies.insert(0x129, vec![1]);
            response.extend(encode(0x50a, 255, &[0x01, 0x00]));
        }
        if p.cmd == 0x40d && result[0] == 0 && b.len() >= 6 && b[..2] == [4, 1] && !self.ignore {
            let mut push = vec![0x0e, 0x03, 0xa8, 0x00];
            for i in 0u8..168 {
                push.push(i.wrapping_mul(11).wrapping_add(5));
            }
            push.extend_from_slice(&b[2..6]);
            response.extend(encode(0x204, 255, &push));
        }
        if p.cmd == 0x421 && result[0] == 0 && b.len() == 2 && b[0] == 1 && !self.ignore {
            let angle: f32 = match b[1] {
                1 => 42.5,
                2 => 48.0,
                3 => 39.5,
                4 => 41.0,
                5 => 64.0,
                _ => 62.5,
            };
            let mut push = vec![0x04, b[1], 0x00];
            push.extend(angle.to_le_bytes());
            push.push(0x00);
            response.extend(encode(0x50a, 255, &push));
        }
        if p.cmd == 0x126 && result[0] == 0 && b.len() == 8 && !self.scanning() {
            let end = u32::from_le_bytes([b[4], b[5], b[6], b[7]]);
            let hour = end - (end % 3600);
            let mut push = vec![0x03, 0x04];
            for (offset, normal, mild, bad, unknown) in [
                (3u32, 2400u16, 480u16, 120u16, 600u16),
                (2, 2100, 720, 300, 480),
                (1, 2700, 540, 60, 300),
                (0, 1800, 360, 120, 1320),
            ] {
                let utc = hour.saturating_sub(offset * 3600);
                push.extend(utc.to_le_bytes());
                push.extend(normal.to_le_bytes());
                push.extend(mild.to_le_bytes());
                push.extend(bad.to_le_bytes());
                push.extend(unknown.to_le_bytes());
            }
            response.extend(encode(0x50a, 255, &push));
        }
        response
    }
}
impl Driver for Preview {
    fn current(&self) -> &Device {
        self.inner.current()
    }
    fn update(&mut self, event: Event, now: u64) -> Batch {
        let input = if matches!(event, Event::DemoCase) {
            self.lid = !self.lid;
            let b = if self.lid {
                vec![3, 1, 7, 2, 7, 3, 4]
            } else {
                vec![3, 1, 3, 2, 0, 3, 0]
            };
            self.replies.insert(0x109, b.clone());
            self.replies.insert(
                0x106,
                if self.lid {
                    vec![
                        3,
                        1,
                        if self.clip { 96 } else { 82 },
                        2,
                        if self.clip { 91 } else { 76 },
                        3,
                        188,
                    ]
                } else {
                    vec![1, 1, 79]
                },
            );
            encode(0x204, 255, &[vec![2], b].concat())
        } else {
            vec![]
        };
        let event = if input.is_empty() {
            event
        } else {
            Event::Received(&input)
        };
        let mut batch = self.inner.update(event, now);
        let mut changed = batch.snapshot.is_some();
        let mut buckets_changed = batch.posture_buckets_changed;
        let mut wear_report = batch.wear_report;
        let mut clock = now;
        for _ in 0..96 {
            if batch.frames.is_empty() || self.silent {
                break;
            }
            let mut bytes = Vec::new();
            for frame in batch.frames {
                for p in Stream::default().feed(&frame) {
                    if p.cmd < 0x8000 {
                        bytes.extend(self.respond(p))
                    }
                }
            }
            if self.scanning() {
                // Advance the in-memory transport without blocking the app.
                let elapsed = if bytes.is_empty() {
                    batch.wake_ms.unwrap_or(0)
                } else {
                    25
                };
                clock = clock.saturating_add(elapsed);
            }
            batch = self.inner.update(Event::Received(&bytes), clock);
            changed |= batch.snapshot.is_some();
            buckets_changed |= batch.posture_buckets_changed;
            wear_report |= batch.wear_report;
        }
        batch.posture_buckets_changed = buckets_changed;
        batch.wear_report = wear_report;
        batch.frames.clear();
        if changed {
            batch.snapshot = Some(self.current().clone())
        }
        batch
    }
}

#[test]
fn simulated_reports_finish_synchronously_including_timeouts() {
    for clip in [false, true] {
        let mut preview = Preview::new(clip);
        preview.update(Event::Poll, 0);
        assert!(preview.current().firmware_checked);
        let result = preview.update(Event::Discover(vec![]), 1);
        let report = result.snapshot.unwrap().discovery.unwrap();
        assert!(!report.running && result.frames.is_empty());
        for expected in [
            "ok",
            "experimental",
            "unknown",
            "condition",
            "timeout",
            "unsupported",
        ] {
            assert!(
                report.items.iter().any(|item| item.status == expected),
                "{expected}"
            );
        }
    }
}

#[test]
fn progress_never_suppresses_a_simultaneous_battery_change() {
    let mut preview = Preview::new(false);
    let _ = preview.update(Event::Poll, 0);
    let d = &mut preview.inner;
    let start = d.update(Event::Discover(vec!["freeTalk".into()]), 10);
    assert!(start.discovery_only);
    let query = Stream::default().feed(&start.frames[0]).remove(0);
    let mut frames = encode(0x810d, query.seq, &[0, 1, 21, 1]);
    frames.extend(encode(0x204, 255, &[1, 1, 1, 52]));
    let update = d.update(Event::Received(&frames), 20);
    assert!(!update.discovery_only);
    let device = update.snapshot.unwrap();
    assert_eq!(device.parts[0].percent, Some(52));
    assert!(!device.discovery.unwrap().running);
}
