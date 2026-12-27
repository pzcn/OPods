use super::*;

pub(super) fn encode_hex(bytes: &[u8]) -> String {
    const HEX: &[u8; 16] = b"0123456789abcdef";
    let mut out = String::with_capacity(bytes.len() * 2);
    for &b in bytes {
        out.push(HEX[(b >> 4) as usize] as char);
        out.push(HEX[(b & 0x0f) as usize] as char);
    }
    out
}

fn sanitize_golden_name(raw: &str) -> String {
    let trimmed: String = raw.trim().chars().filter(|c| !c.is_control()).collect();
    if trimmed.is_empty() {
        return "Golden Sound".into();
    }
    let mut out = String::new();
    for ch in trimmed.chars() {
        if out.len() + ch.len_utf8() > 32 {
            break;
        }
        out.push(ch);
    }
    if out.is_empty() {
        "Golden Sound".into()
    } else {
        out
    }
}

pub(super) struct ProfileWrite {
    pub frames: VecDeque<Query>,
    record: Vec<u8>,
    scan: Option<Vec<u8>>,
    enable: bool,
    verified: bool,
}

#[derive(Clone, Copy, Debug)]
pub(super) enum PendingGolden {
    Scan { id: u32, retries: u8 },
    Test { retries: u8 },
}

impl PendingGolden {
    pub(super) fn task_name(&self) -> &'static str {
        match self {
            Self::Scan { .. } => "goldenScan",
            Self::Test { .. } => "goldenTest",
        }
    }
}

impl Oplus {
    fn golden_available(&self) -> bool {
        self.state.ready && self.state.golden.as_ref().is_some_and(|g| g.can_test)
    }

    fn golden_busy(&self) -> bool {
        self.tone.is_some()
            || self.golden_write.is_some()
            || self.pending_golden.is_some()
            || self.pending.is_some()
            || !self.pending_changes.is_empty()
    }

    pub(super) fn cancel_golden(&mut self) {
        if self.pending_golden.take().is_some()
            && self.tx_queue.front().is_some_and(|q| q.cmd == 0x109)
        {
            self.tx_queue.pop_front();
        }
        let Some((_, key @ ("goldenScan" | "goldenTest"))) = self.stop else {
            return;
        };
        self.stop = None;
        let kind = if key == "goldenScan" { 4 } else { 2 };
        let unsent = self
            .tx_queue
            .iter()
            .any(|q| q.cmd == 0x40d && q.data.starts_with(&[kind, 1]));
        self.tx_queue.retain(|q| {
            !(q.cmd == 0x40d && q.data.starts_with(&[kind, 1])
                || q.cmd == 0x40e && (q.data == [4] || q.data.starts_with(&[3, 1])))
        });
        if let Some(g) = self.state.golden.as_mut() {
            g.scanning = false;
            g.testing = false;
            g.status_code = None;
        }
        if !unsent {
            if kind == 2 {
                self.enqueue_urgent(Query {
                    cmd: 0x40e,
                    data: vec![4],
                    log: false,
                });
            }
            self.enqueue_urgent(self.stop_command(key));
        }
    }

    pub(super) fn sync_golden(&mut self) {
        if !self.can_golden() || !self.bit(19) {
            self.cancel_golden();
            self.golden_write = None;
            self.state.golden = None;
            self.state.hearing = None;
        }
    }

    pub(super) fn apply_golden_record(&mut self, b: &[u8]) -> bool {
        if !self.bit(19) || !self.can_golden() {
            return false;
        }
        if b == [0] {
            self.state
                .golden
                .get_or_insert_with(GoldenState::default)
                .can_test = true;
            self.state.hearing = None;
            if let Some(g) = self.state.golden.as_mut() {
                g.record_id = None;
                g.record_name.clear();
            }
            return true;
        }
        if b.len() < 42 || b[..2] != [3, 12] {
            return false;
        }
        let mut values = [[0i8; 6]; 2];
        for (pos, &[side, band, gain]) in b[2..38].as_chunks::<3>().0.iter().enumerate() {
            if side as usize != pos / 6 + 1 || band as usize != pos % 6 + 1 {
                return false;
            }
            values[pos / 6][pos % 6] = gain as i8;
        }
        let id = u32::from_be_bytes([b[38], b[39], b[40], b[41]]);
        let name = String::from_utf8_lossy(&b[42..])
            .trim_matches('\0')
            .trim()
            .chars()
            .filter(|c| !c.is_control())
            .collect::<String>();
        self.state
            .golden
            .get_or_insert_with(GoldenState::default)
            .can_test = true;
        self.state.hearing = Some(values);
        if let Some(g) = self.state.golden.as_mut() {
            g.record_id = Some(id);
            g.record_name = name;
        }
        true
    }

    pub(super) fn apply_golden_scan(&mut self, b: &[u8], pushed: bool) -> bool {
        if !self.bit(30) || !self.bit(19) || !self.can_golden() {
            return false;
        }
        if !pushed && b == [0] {
            self.state
                .golden
                .get_or_insert_with(GoldenState::default)
                .can_scan = true;
            if let Some(g) = self.state.golden.as_mut() {
                g.ear_scan.clear();
                g.scan_id = None;
            }
            return true;
        }
        if b.len() < 7 || b[0] != 3 {
            return false;
        }
        let len = u16::from_le_bytes([b[1], b[2]]) as usize;
        if !(1..=512).contains(&len) || b.len() < 3 + len + 4 {
            return false;
        }
        let scan = &b[3..3 + len];
        let id_off = 3 + len;
        let id = u32::from_be_bytes([b[id_off], b[id_off + 1], b[id_off + 2], b[id_off + 3]]);
        if pushed
            && (self.golden_scan_id != id
                || !self.state.golden.as_ref().is_some_and(|g| g.scanning)
                || self
                    .tx_queue
                    .iter()
                    .any(|q| q.cmd == 0x40d && q.data.starts_with(&[4, 1])))
        {
            return false;
        }
        self.state
            .golden
            .get_or_insert_with(GoldenState::default)
            .can_scan = true;
        if let Some(g) = self.state.golden.as_mut() {
            g.ear_scan = encode_hex(scan);
            g.scan_id = Some(id);
            if pushed {
                g.scanning = false;
                g.status_code = None;
                g.scan_seq += 1;
            }
        }
        if pushed {
            if self.stop.is_some_and(|(_, k)| k == "goldenScan") {
                self.stop = None;
            }
            self.state.result = "goldenScanDone".into();
        }
        true
    }

    pub(super) fn apply_golden_status_push(&mut self, data: &[u8]) {
        if data.len() < 2 || !self.can_golden() || !self.bit(19) {
            return;
        }
        let kind = data[0];
        let code = data[1];
        let Some(g) = self.state.golden.as_mut() else {
            return;
        };
        if !((kind == 4 && g.scanning) || (kind == 2 && g.testing)) {
            return;
        }
        g.status_code = Some(code);
        if matches!(code, 5 | 7) {
            self.cancel_golden();
            self.state.result = if code == 5 { "wear" } else { "timeout" }.into();
        }
    }

    pub(super) fn golden_failure(&mut self, q: &Query, status: Option<u8>) -> bool {
        let task = match (q.cmd, q.data.as_slice()) {
            (0x40d, [4, 1, ..]) => "goldenScan",
            (0x40d, [2, 1]) | (0x40e, _) => "goldenTest",
            _ => return false,
        };
        if self.stop.is_none_or(|(_, k)| k != task)
            || self
                .tx_queue
                .iter()
                .any(|q| q.cmd == 0x40d && q.data.get(1) == Some(&1))
        {
            return true;
        }
        self.cancel_golden();
        self.state.result = match status {
            None => "timeout",
            Some(1) => "unsupported",
            Some(8 | 9) => "goldenMusicErr",
            Some(14) => "wear",
            Some(15) => "goldenDeviceBusy",
            _ => "rejected",
        }
        .into();
        true
    }

    fn require_both_buds_worn(&mut self) -> bool {
        if !self.bit(4) {
            return true;
        }
        if !self.state.parts[..2]
            .iter()
            .all(|x| x.wear.is_some_and(|n| n & 2 != 0))
        {
            self.state.result = "wear".into();
            return false;
        }
        true
    }

    pub(super) fn resume_pending_golden(&mut self, now: u64) {
        let Some(pending) = self.pending_golden.take() else {
            return;
        };
        match pending {
            PendingGolden::Scan { id, .. } => self.golden_scan(true, id, now),
            PendingGolden::Test { .. } => self.golden_test(true, now),
        }
    }

    pub(super) fn golden_wear_failed(&mut self) {
        let Some(mut pending) = self.pending_golden.take() else {
            return;
        };
        let retries = match &mut pending {
            PendingGolden::Scan { retries, .. } | PendingGolden::Test { retries } => retries,
        };
        if *retries < 2 {
            *retries += 1;
            self.pending_golden = Some(pending);
            self.tx_queue.push_front(query(0x109));
        } else {
            self.state.result = "checkWear".into();
        }
    }

    pub(super) fn golden_scan(&mut self, start: bool, id: u32, now: u64) {
        if !start {
            let pending_matches = matches!(
                self.pending_golden,
                Some(PendingGolden::Scan { id: pending_id, .. }) if id == 0 || id == pending_id
            );
            if pending_matches
                || (self.stop.is_some_and(|(_, k)| k == "goldenScan")
                    && (id == 0 || id == self.golden_scan_id))
            {
                self.cancel_golden();
            }
            return;
        }
        if !self.golden_available() || !self.state.golden.as_ref().is_some_and(|g| g.can_scan) {
            self.state.result = "unsupported".into();
            return;
        }
        if self.stop.is_some() || self.golden_busy() {
            self.state.result = "taskActive".into();
            return;
        }
        if self.bit(4) && !self.fresh_wear(now) {
            self.pending_golden = Some(PendingGolden::Scan { id, retries: 0 });
            self.state.result.clear();
            self.tx_queue.push_front(query(0x109));
            return;
        }
        if !self.require_both_buds_worn() {
            return;
        }
        self.golden_scan_id = id;
        self.stop = Some((now.saturating_add(20_000), "goldenScan"));
        if let Some(g) = self.state.golden.as_mut() {
            g.scanning = true;
            g.status_code = None;
        }
        self.state.result.clear();
        let mut data = vec![4, 1];
        data.extend(id.to_be_bytes());
        self.tx_queue.push_back(Query {
            cmd: 0x40d,
            data,
            log: false,
        });
    }

    pub(super) fn golden_test(&mut self, start: bool, now: u64) {
        if !start {
            if matches!(self.pending_golden, Some(PendingGolden::Test { .. }))
                || self.stop.is_some_and(|(_, k)| k == "goldenTest")
            {
                self.cancel_golden();
            }
            return;
        }
        if !self.golden_available() {
            self.state.result = "unsupported".into();
            return;
        }
        if self.stop.is_some() || self.golden_busy() {
            self.state.result = "taskActive".into();
            return;
        }
        if self.bit(4) && !self.fresh_wear(now) {
            self.pending_golden = Some(PendingGolden::Test { retries: 0 });
            self.state.result.clear();
            self.tx_queue.push_front(query(0x109));
            return;
        }
        if !self.require_both_buds_worn() {
            return;
        }
        self.stop = Some((now.saturating_add(300_000), "goldenTest"));
        if let Some(g) = self.state.golden.as_mut() {
            g.testing = true;
            g.status_code = None;
        }
        self.state.result.clear();
        self.tx_queue.push_back(Query {
            cmd: 0x40d,
            data: vec![2, 1],
            log: false,
        });
    }

    pub(super) fn golden_tone(&mut self, side: u8, band: u8, gain: i8, now: u64) {
        if !self.state.golden.as_ref().is_some_and(|g| g.testing)
            || !(1..=2).contains(&side)
            || !(1..=6).contains(&band)
            || !(-120..=17).contains(&gain)
        {
            return;
        }
        self.stop = Some((now.saturating_add(300_000), "goldenTest"));
        self.tx_queue
            .retain(|q| !(q.cmd == 0x40e && (q.data == [4] || q.data.starts_with(&[3, 1]))));
        self.tx_queue.push_back(Query {
            cmd: 0x40e,
            data: vec![4],
            log: false,
        });
        self.tx_queue.push_back(Query {
            cmd: 0x40e,
            data: vec![3, 1, side, band, gain as u8],
            log: false,
        });
    }

    pub(super) fn golden_stop_tone(&mut self) {
        if !self.state.golden.as_ref().is_some_and(|g| g.testing) {
            return;
        }
        self.tx_queue
            .retain(|q| !(q.cmd == 0x40e && q.data.starts_with(&[3, 1])));
        self.tx_queue.push_back(Query {
            cmd: 0x40e,
            data: vec![4],
            log: false,
        });
    }

    pub(super) fn golden_apply(
        &mut self,
        id: u32,
        name: String,
        gains: [[i8; 6]; 2],
        ear_scan: Vec<u8>,
    ) {
        if !self.golden_available() || ear_scan.len() > 512 {
            self.state.result = "unsupported".into();
            return;
        }
        if self.golden_busy()
            || self
                .stop
                .is_some_and(|(_, k)| !matches!(k, "goldenScan" | "goldenTest"))
        {
            self.state.result = "taskActive".into();
            return;
        }
        self.cancel_golden();
        let clean_name = sanitize_golden_name(&name);
        let mut hearing_data = Vec::with_capacity(2 + 36 + 4 + clean_name.len());
        hearing_data.extend([3, 12]);
        for (side_idx, ear) in gains.iter().enumerate() {
            for (band_idx, &val) in ear.iter().enumerate() {
                hearing_data.extend([(side_idx + 1) as u8, (band_idx + 1) as u8, val as u8]);
            }
        }
        hearing_data.extend(id.to_be_bytes());
        hearing_data.extend(clean_name.as_bytes());
        let scan = if ear_scan.is_empty() {
            None
        } else {
            let mut data = vec![3];
            data.extend((ear_scan.len() as u16).to_le_bytes());
            data.extend(ear_scan);
            data.extend(id.to_be_bytes());
            Some(data)
        };
        self.write_golden(Some(hearing_data), scan);
    }

    pub(super) fn golden_clear(&mut self) {
        if !self.golden_available() {
            self.state.result = "unsupported".into();
            return;
        }
        if self.stop.is_some() || self.golden_busy() {
            self.state.result = "taskActive".into();
            return;
        }
        self.write_golden(None, None);
    }

    fn write_golden(&mut self, record: Option<Vec<u8>>, scan: Option<Vec<u8>>) {
        let enable = record.is_some();
        let mut frames = VecDeque::new();
        let switch = Query {
            cmd: 0x403,
            data: vec![11, u8::from(enable)],
            log: false,
        };
        if self.bit(7) && !enable {
            frames.push_back(switch.clone());
        }
        frames.push_back(Query {
            cmd: 0x40e,
            data: record.clone().unwrap_or_else(|| vec![2]),
            log: false,
        });
        // A profile without scan data must not inherit another profile's ear scan.
        let scan = if self.state.golden.as_ref().is_some_and(|g| g.can_scan) {
            frames.push_back(Query {
                cmd: 0x415,
                data: scan.clone().unwrap_or_else(|| vec![2]),
                log: false,
            });
            Some(scan.unwrap_or_else(|| vec![0]))
        } else {
            None
        };
        if self.bit(7) && enable {
            frames.push_back(switch);
        }
        frames.push_back(query(0x115));
        if scan.is_some() {
            frames.push_back(query(0x11e));
        }
        if self.bit(7) {
            frames.push_back(Query {
                cmd: 0x10d,
                data: vec![1, 11],
                log: false,
            });
        }
        self.golden_write = Some(ProfileWrite {
            frames,
            record: record.unwrap_or_else(|| vec![0]),
            scan,
            enable,
            verified: true,
        });
        self.state.result.clear();
    }

    pub(super) fn golden_reply(&mut self, q: &Query, reply: Option<&[u8]>, now: u64) {
        let Some(mut write) = self.golden_write.take() else {
            return;
        };
        let Some((&0, body)) = reply.and_then(|r| r.split_first()) else {
            self.state.result = match reply.and_then(|r| r.first()) {
                None => "timeout",
                Some(1) => "unsupported",
                Some(2) => "condition",
                _ => "rejected",
            }
            .into();
            // A partially written profile must be re-read, never enabled on failure.
            self.enqueue_normal(query(0x115));
            if write.scan.is_some() {
                self.enqueue_normal(query(0x11e));
            }
            if self.bit(7) {
                self.enqueue_normal(Query {
                    cmd: 0x10d,
                    data: vec![1, 11],
                    log: false,
                });
            }
            return;
        };
        if q.cmd < 0x400 {
            let parsed = self.apply(q.cmd, body, now);
            write.verified &= parsed
                && match q.cmd {
                    0x115 => body == write.record,
                    0x11e => Some(body) == write.scan.as_deref(),
                    0x10d => body == [1, 11, u8::from(write.enable)],
                    _ => false,
                };
        }
        if write.frames.is_empty() {
            self.state.result = if !write.verified {
                "unverified"
            } else if write.enable {
                "goldenApplied"
            } else {
                "confirmed"
            }
            .into();
        } else {
            self.golden_write = Some(write);
        }
    }
}
