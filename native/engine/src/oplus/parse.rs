use super::*;

pub(super) fn read_mask(bytes: &[u8]) -> u32 {
    bytes.iter().rev().fold(0, |n, x| (n << 8) | u32::from(*x))
}

fn pairs(b: &[u8]) -> Option<Vec<(u8, u8)>> {
    let (&n, d) = b.split_first()?;
    if n == 0 || d.len() != 2 * n as usize {
        return None;
    }
    let mut seen = [false; 256];
    let mut v = vec![];
    for pair in d.as_chunks::<2>().0 {
        if std::mem::replace(&mut seen[pair[0] as usize], true) {
            return None;
        }
        v.push((pair[0], pair[1]))
    }
    Some(v)
}
pub(super) struct ToneList {
    pub selected: i32,
    pub name: Option<String>,
    pub installed: Vec<(i32, u32)>,
}

// A tone record has no file size. Its ID and CRC alone cannot authorize an upload.
pub(super) fn selected_tone(b: &[u8]) -> Option<ToneList> {
    let (&count, mut rest) = b.split_first()?;
    let mut selected = None;
    let mut seen = std::collections::BTreeSet::new();
    let mut installed = Vec::new();
    for index in 0..count {
        let (header, tail) = rest.split_at_checked(10)?;
        let id = i32::from_le_bytes(header[..4].try_into().ok()?);
        if id <= 0 || !seen.insert(id) || header[4] > 1 || header[9] > 1 {
            return None;
        }
        rest = tail;
        let name = if rest.is_empty() && index + 1 == count {
            None
        } else {
            let (&length, bytes) = rest.split_first()?;
            let (name, next) = bytes.split_at_checked(length as usize)?;
            rest = next;
            std::str::from_utf8(name)
                .ok()
                .map(|s| s.trim_end_matches('\0').trim())
                .filter(|s| !s.is_empty() && s.len() <= 96 && !s.chars().any(char::is_control))
                .map(str::to_owned)
        };
        if header[4] == 1 {
            installed.push((id, u32::from_le_bytes(header[5..9].try_into().ok()?)));
        }
        if header[9] == 1 {
            if selected.is_some() || header[4] != 1 {
                return None;
            }
            selected = Some((id, name));
        }
    }
    let (id, name) = selected?;
    rest.is_empty().then_some(ToneList {
        selected: id,
        name,
        installed,
    })
}

fn parts(b: &[u8]) -> Option<Vec<(u8, u8)>> {
    pairs(b).filter(|v| v.iter().all(|(id, _)| (1..=3).contains(id)))
}
pub(super) const V2_SUPERSEDES_V1: &[(&str, &str, u8)] = &[
    ("windPlus", "wind", 26),
    ("conversation", "freeTalk", 21),
    ("autoVolume", "smartVolume", 28),
];

pub(super) const SWITCHES: &[(u8, &str)] = &[
    (4, "wear"),
    (6, "game"),
    (8, "answer"),
    (9, "voice"),
    (11, "golden"),
    (12, "personalized"),
    (13, "camera"),
    (15, "offlineZen"),
    (17, "dual"),
    (21, "freeTalk"),
    (22, "lost"),
    (23, "eco"),
    (24, "hires"),
    (25, "voiceCommand"),
    (26, "wind"),
    (27, "surround"),
    (28, "smartVolume"),
    (29, "bass"),
    (33, "gameEq"),
    (34, "postureMonitor"),
    (35, "postureFatigue"),
    (36, "postureExercise"),
    (38, "phone"),
    (39, "gameAudio"),
    (40, "gaming"),
    (48, "autoVolume"),
    (49, "adaptiveEar"),
    (50, "conversation"),
    (52, "callMic"),
    (53, "holdVolume"),
    (54, "virtualBass"),
    (55, "swift"),
    (56, "hearingAid"),
    (57, "voiceCall"),
    (58, "sleep"),
    (59, "nod"),
    (60, "postureTone"),
    (62, "windPlus"),
];
impl Oplus {
    pub(super) fn push(&mut self, cmd: u16, p: &[u8], now: u64) {
        if cmd == 0x502 {
            self.log_protocol(now, cmd, None, &[], p);
            if self.has("finder") {
                match p {
                    [5] if self.state.value("phone") == Some(1) => self.state.find_phone = true,
                    [6] => self.state.find_phone = false,
                    _ => {}
                }
            }
            return;
        }
        if cmd != 0x204 {
            let key = match cmd {
                0x503 => 0x10d,
                0x504 => 0x10f,
                0x506 => 0x122,
                0x508 => 0x124,
                0x50a => {
                    self.log_protocol(now, cmd, None, &[], p);
                    self.apply_posture_push(p, now);
                    return;
                }
                0x510 => 0x12a,
                0x500..=0x5ff => {
                    self.log_protocol(now, cmd, None, &[], p);
                    return;
                }
                _ => return,
            };
            self.apply(key, p, now);
            return;
        }
        let Some((&event, data)) = p.split_first() else {
            return;
        };
        match event {
            2 => {
                self.wear(data, now, true);
            }
            1 => {
                self.battery(data, "push", now);
            }
            3 | 6 => {
                self.apply(if event == 3 { 0x10c } else { 0x112 }, data, now);
            }
            4 if self.stop.is_some_and(|v| v.1 == "fit") && data.len() == 4 => {
                if !self.task_result("fit", "fitDone") {
                    return;
                }
                let mut scores = [-1; 2];
                for t in data.as_chunks::<2>().0 {
                    if (1..=2).contains(&t[0]) {
                        scores[t[0] as usize - 1] = t[1] as i32;
                    }
                }
                for (i, k) in ["fitLeft", "fitRight"].into_iter().enumerate() {
                    self.state.control(k, scores[i], vec![])
                }
            }
            5 if self.profile.is_some() => {
                if let Some(&v) = data.last().filter(|&&x| x <= 1) {
                    for key in ["game", "gaming"] {
                        if let Some(c) = self.state.controls.get_mut(key) {
                            c.value = i32::from(v)
                        }
                    }
                }
            }
            8 if self.profile.is_some() && !data.is_empty() => {
                self.log_protocol(now, 0x204, Some(event), &[], data);
                self.apply_golden_status_push(data);
            }
            0x0e if self.profile.is_some() && !data.is_empty() => {
                // Keep ear-canal data out of exported diagnostics.
                self.log_protocol(now, 0x204, Some(event), &[], &[]);
                self.apply_golden_scan(data, true);
            }
            11 if self.stop.is_some_and(|v| v.1 == "personal") && !data.is_empty() => {
                let result = if data[0] == 0 {
                    "calibrated"
                } else {
                    "calibrationFailed"
                };
                if self.task_result("personal", result) {
                    self.enqueue_low(query(0x11a));
                }
            }
            0x0a => {
                self.log_protocol(now, 0x204, Some(event), &[], data);
                if self.has("offlineZen") {
                    self.offline_zen_event(data);
                    return;
                }
                if self.bit(21) || self.keys.iter().any(|row| row[1] == 1 && row[3] == 18) {
                    match data.first() {
                        Some(0) => self.emit_focus_trigger("stop", 0, 0, now),
                        Some(1) => self.emit_focus_trigger("toggle", 0, 0, now),
                        _ => {}
                    }
                }
            }
            0xf9 => {
                self.log_protocol(now, 0x204, Some(event), &[], data);
            }
            0xf1 => {
                self.log_protocol(now, 0x204, Some(event), &[], data);
                if matches!(data, [1 | 2 | 4, 1, 1..=6, 0x12, ..]) {
                    self.emit_focus_trigger("toggle", data[0], data[2], now);
                }
                if self.bit(3) && self.profile.is_some() {
                    self.enqueue_low(query(0x108));
                }
            }
            _ => {
                self.log_protocol(now, 0x204, Some(event), &[], data);
            }
        }
    }
    fn battery(&mut self, b: &[u8], source: &'static str, now: u64) -> bool {
        // Both 0x8106 and 0x0204/1 carry a counted list. A vendor extension
        // after the list is not another reading. Keep strict lengths elsewhere.
        let Some(list) = b
            .first()
            .and_then(|&count| b.get(..1 + usize::from(count) * 2))
            .and_then(parts)
        else {
            return false;
        };
        if list.iter().any(|(_, v)| v & 127 > 100 && v & 127 != 127) {
            return false;
        }
        self.fast_part = [false; 3];
        let lid_closed = self.state.parts[2].wear.is_some_and(|w| w & 4 == 0);
        for part in &mut self.state.parts {
            part.percent = None;
            part.charging = false;
        }
        for (id, value) in list {
            if id == 3 && lid_closed {
                continue;
            }
            let part = &mut self.state.parts[id as usize - 1];
            part.percent = (1..=100).contains(&(value & 127)).then_some(value & 127);
            part.charging = part.percent.is_some() && value & 128 != 0;
        }
        self.recheck_finder(now);
        self.readings.push(PowerReading {
            parts: self.state.parts.clone(),
            fresh: self.state.parts.each_ref().map(|p| p.percent.is_some()),
            source,
        });
        self.state.ready = true;
        true
    }
    pub(super) fn apply(&mut self, cmd: u16, b: &[u8], now: u64) -> bool {
        if b.is_empty() {
            return false;
        }
        match cmd {
            0x106 => return self.battery(b, "query", now),
            0x10b => {
                self.state.color = Some(b[0]);
            }
            0x109 => return self.wear(b, now, false),
            0x105 => {
                let Ok(text) = std::str::from_utf8(&b[1..]) else {
                    return false;
                };
                let entries = text.split(',').collect::<Vec<_>>();
                if b[0] == 0 || entries.len() != b[0] as usize * 3 {
                    return false;
                }
                let values = entries
                    .as_chunks::<3>()
                    .0
                    .iter()
                    .filter(|e| e[1] == "2")
                    .map(|e| e[2])
                    .collect::<Vec<_>>();
                self.state.firmware = values.join(".");
                self.sync_gestures();
                self.sync_feature_sources();
                if let (Some(p), Some(cur)) = (self.profile.clone(), self.state.value("eq")) {
                    let opts = p.eq_options(&self.state.firmware, Some(cur));
                    self.state.control("eq", cur, opts);
                }
            }
            _ => return self.settings(cmd, b),
        }
        true
    }
    fn wear(&mut self, data: &[u8], now: u64, pushed: bool) -> bool {
        let Some(list) = parts(data) else {
            return false;
        };
        let lid = self.state.parts[2].wear;
        let mut mask = 0;
        let mut dropped = false;
        for (id, flags) in list {
            self.state.parts[id as usize - 1].wear = Some(flags & 7);
            if id <= 2 {
                mask |= 1 << (id - 1);
                dropped |= flags & 8 != 0;
            }
        }
        // A status read can repeat a previous drop. One report can flag both buds.
        if pushed && dropped && self.state.value("lost") == Some(1) {
            self.state.drop_seq += 1;
            self.state.result = "dropped".into();
        }
        // Both readings must come from the same report to refresh the safety check.
        if mask == 3 {
            self.wear_seen = Some(now);
        }
        if self
            .stop
            .is_some_and(|(_, k)| matches!(k, "goldenScan" | "goldenTest"))
            && self.state.parts[..2]
                .iter()
                .any(|part| part.wear.is_some_and(|v| v & 2 == 0))
        {
            self.cancel_golden();
            self.state.result = "wear".into();
        }
        if self.state.parts[2].wear.is_some_and(|v| v & 4 == 0) {
            self.state.parts[2].percent = None;
            self.state.parts[2].charging = false;
        }
        if lid.is_some() && lid != self.state.parts[2].wear {
            self.enqueue_low(query(0x106))
        }
        self.recheck_finder(now);
        if self.profile.is_some() {
            if self.bit(5) && !self.has("noFind") {
                self.enable_task("ring");
            }
            if self.bit(9) && self.events.contains(&4) {
                self.enable_task("fit");
            }
        }
        true
    }
    pub(super) fn recheck_finder(&mut self, now: u64) {
        if self.stop.is_none_or(|(_, task)| task != "ring") || self.both_removed() {
            return;
        }
        if self
            .pending
            .as_ref()
            .is_some_and(|p| p.change.key == "ring" && p.change.value == 1)
        {
            // A wear or charging report can precede the start ACK. Cancel an
            // unsent start or stop immediately and ignore the late ACK.
            if self.waiting.as_ref().is_some_and(|w| w.q.cmd == 0x400) {
                self.waiting = None;
                self.enqueue_urgent(self.stop_command("ring"));
            } else {
                self.tx_queue.retain(|q| q.cmd != 0x400);
            }
            self.finish("remove");
            self.urgent_stops.retain(|u| u.change.key != "ring");
            self.stop = None;
        } else {
            self.stop = Some((now, "ring"));
            self.expire_task(now);
        }
    }

    fn enable_task(&mut self, key: &str) {
        if !self.state.controls.contains_key(key) {
            self.state.control(key, 0, vec![0, 1])
        }
    }
    fn task_result(&mut self, key: &str, result: &str) -> bool {
        // The first calibration result disarms the task. Ignore duplicates
        // and results received after a user has requested cancellation.
        if key == "postureCalibrate"
            && (self.stop.is_none_or(|(_, task)| task != key)
                || self.urgent_stops.iter().any(|op| op.change.key == key))
        {
            return false;
        }
        if self
            .pending_changes
            .iter()
            .any(|op| op.change.key == key && op.change.value > 0)
        {
            // Ignore an old terminal push while a fresh start is queued.
            return false;
        }
        let mut stopping = false;
        if let Some(pending) = self.pending.as_ref().filter(|p| p.change.key == key) {
            // Ignore a previous run's result while this start is queued behind a read.
            let cmd = self.stop_command(key).cmd;
            if self.waiting.as_ref().is_none_or(|w| w.q.cmd != cmd) {
                return false;
            }
            // A terminal push supersedes the ACK, even if that ACK is lost.
            stopping = pending.change.value == 0;
            if stopping && key == "postureCalibrate" {
                return false;
            }
            self.waiting = None;
            self.finish(result);
        } else {
            self.state.result = result.into();
        }
        if self.stop.is_some_and(|(_, task)| task == key) {
            self.stop = None;
            self.urgent_stops.retain(|u| u.change.key != key);
        }
        self.state.control(key, 0, vec![0, 1]);
        if matches!(key, "fit" | "postureCalibrate") && !stopping {
            self.enqueue_urgent(self.stop_command(key));
        }
        true
    }
    fn settings(&mut self, cmd: u16, b: &[u8]) -> bool {
        let Some(p) = self.profile.clone() else {
            return false;
        };
        let v = b[0] as i32;
        match cmd {
            0x10c if self.bit(8) && b.len() >= 3 && b.len() <= 6 => {
                let mask = read_mask(&b[2..]);
                if b[0] == 2 {
                    return self.apply_cycle(b[1], mask);
                }
                if b[..2] != [1, 1] || mask.count_ones() != 1 {
                    return false;
                }
                let slot = mask.trailing_zeros() as u8;
                let Some((_, value)) = p.modes.iter().find(|(s, _)| *s == slot) else {
                    return false;
                };
                let mut choices = vec![];
                for &(_, k) in &p.modes {
                    if !choices.contains(&k) {
                        choices.push(k)
                    }
                }
                self.state.control("anc", *value, choices);
            }
            0x10d => {
                let Some(items) = pairs(b) else { return false };
                for (id, value) in items {
                    let Some(&(_, key)) = SWITCHES.iter().find(|(x, _)| *x == id) else {
                        continue;
                    };
                    let spatial_active = self.state.controls.contains_key("spatial")
                        || (self.can_spatial() && !self.spatial_v2_rejected);
                    if !self.switch_enabled(id, key) || value > 1 || id == 27 && spatial_active {
                        continue;
                    }
                    // If v2 of a replacement family already responded, suppress v1 so
                    // Controls never show duplicate entries for the same feature.
                    if V2_SUPERSEDES_V1
                        .iter()
                        .any(|&(v2, v1, _)| v1 == key && self.state.controls.contains_key(v2))
                    {
                        continue;
                    }
                    if id == 38 && value == 0 {
                        self.state.find_phone = false;
                    }
                    if matches!(id, 34 | 35 | 36 | 60) {
                        self.confirm_posture();
                    }
                    let opts = if self.bit(7) { vec![0, 1] } else { vec![] };
                    self.state.control(key, value.into(), opts);
                    // When v2 arrives, supersede any active v1 in the same family.
                    if let Some(&(_, v1, _)) =
                        V2_SUPERSEDES_V1.iter().find(|&&(v2, _, _)| v2 == key)
                    {
                        self.state.controls.remove(v1);
                    }
                }
            }
            0x10f if self.bit(10) && b.len() == 1 && !p.eq.is_empty() => {
                let opts = p.eq_options(&self.state.firmware, Some(v));
                self.state.eq_modes = p.eq_modes();
                self.state.control("eq", v, opts);
            }
            0x115 if self.bit(19) && self.can_golden() => {
                return self.apply_golden_record(b);
            }
            0x11e if self.bit(30) && self.can_golden() => {
                return self.apply_golden_scan(b, false);
            }
            0x114 if self.bit(17) && b.len() == 1 => {
                self.state.control("codec", v, vec![]);
                self.refresh_earbud_codec();
            }
            0x123 if self.bit(37) && b.len() == 2 => {
                self.state
                    .control("codecs", u16::from_le_bytes([b[0], b[1]]) as i32, vec![]);
                self.refresh_earbud_codec();
            }
            0x11d if self.bit(36) && matches!(b, [0 | 5 | 10 | 15]) => {
                self.state.control("dialogDelay", v, vec![5, 10, 15, 0]);
            }
            0x121 if self.bit(33) => {
                let Some(list) = selected_tone(b) else {
                    return false;
                };
                self.apply_tone_list(list);
            }
            0x133 if self.bit(61) && p.has("tapLevelSetting") && matches!(b, [1..=5, 1..=5]) => {
                self.state.tap_default = Some(b[1]);
                self.state.control("tapLevel", v, (1..=5).collect());
            }
            0x134 if self.bit(66) && p.has("headMotion") && matches!(b, [0 | 1]) => {
                self.state.control("headAction", v, vec![0, 1]);
            }
            0x130 if self.bit(57) && b.len() == 1 => {
                let (low, high) = p.extras.prompt_range.unwrap_or((1, 10));
                if !(low..=high).contains(&b[0]) {
                    return false;
                }
                self.state
                    .control("prompt", v, (i32::from(low)..=i32::from(high)).collect())
            }
            0x12a if self.can_spatial() && b.len() == 1 && v <= 2 => {
                self.spatial_v2_rejected = false;
                self.state.controls.remove("surround");
                self.state.control("spatial", v, vec![0, 1, 2])
            }
            0x12b if self.can_game_sound() && b.len() >= 2 && b.len() == 2 + b[1] as usize => {
                let reported: Vec<i32> = b[2..].iter().map(|&t| i32::from(t)).collect();
                // A firmware-only current value is readable, but not a permitted write.
                let opts: Vec<i32> = p
                    .game_sound_types
                    .iter()
                    .copied()
                    .filter(|t| reported.contains(t))
                    .collect();
                if opts.is_empty() || !reported.contains(&v) {
                    return false;
                }
                self.state.control("gameSound", v, opts);
            }
            0x11a if self.bit(26) && self.can_personal() => {
                self.state.control("personalSaved", v, vec![]);
                if self.events.contains(&11) {
                    self.enable_task("personal")
                }
            }
            0x124 if b.len() >= 3 && (self.bit(38) || self.bit(54)) => return self.band(b),
            0x12c if self.bit(54) && b.len() == 1 + v as usize * 4 => {
                for band in b[1..].as_chunks::<4>().0 {
                    self.band(band);
                }
            }
            0x108 if self.bit(3) => return self.gestures(b),
            0x112 if self.bit(29) => return self.hosts(b),
            0x126 if self.can_posture() => {
                if b.len() >= 14 && b[0] == 0x03 {
                    self.apply_posture_buckets(b);
                }
                return true;
            }
            0x129 if self.can_posture() && b[0] <= 1 => {
                let posture = self.state.posture.get_or_insert_with(PostureState::default);
                posture.calibrated = Some(b[0] != 0);
                self.confirm_posture();
            }
            0x132 if self.can_host() => return self.priority_info(b),
            0x122 if self.can_custom_eq() => return self.custom(b),
            _ => return false,
        }
        true
    }
    fn band(&mut self, b: &[u8]) -> bool {
        let k = match b.get(3) {
            None if self.can_boost() => "boost",
            Some(1) if self.can_bands() => "low",
            Some(2) if self.can_bands() => "mid",
            Some(3) if self.can_bands() => "high",
            _ => return false,
        };
        let (lo, hi, n) = (b[0] as i8 as i32, b[1] as i8 as i32, b[2] as i8 as i32);
        if lo < -12 || hi > 12 || lo >= hi || n < lo || n > hi {
            return false;
        }
        self.state.control(k, n, (lo..=hi).collect());
        true
    }
    fn hosts(&mut self, b: &[u8]) -> bool {
        let mut peers = vec![];
        let mut input = &b[1..];
        for _ in 0..b[0] {
            if input.len() < 10 || input[6] as usize != 3 + input[9] as usize {
                return false;
            }
            let end = 10 + input[9] as usize;
            let Some(name) = input.get(10..end) else {
                return false;
            };
            let Ok(name) = std::str::from_utf8(name) else {
                return false;
            };
            peers.push(Peer {
                name: name.chars().filter(|c| !c.is_control()).take(64).collect(),
                connected: input[7] == 2,
                local: input[8] & 1 != 0,
                playing: input[8] & 4 != 0,
                device_type: (input[8] >> 3) & 7,
                priority: false,
                address: input[..6].try_into().unwrap(),
            });
            input = &input[end..];
        }
        if !input.is_empty() {
            return false;
        }
        self.state.peers = peers;
        self.sync_peers();
        true
    }
    pub(super) fn sync_peers(&mut self) {
        self.state
            .controls
            .retain(|k, _| !k.starts_with("peer.") && !k.starts_with("forget."));
        let can_host = self.can_manage_peers();
        let can_switch = can_host || self.has("remote");
        for i in 0..self.state.peers.len() {
            let peer = &self.state.peers[i];
            if peer.local {
                continue;
            }
            let connected = peer.connected;
            if can_switch {
                self.state
                    .control(&format!("peer.{i}"), connected as i32, vec![0, 1])
            }
            if !connected && can_host {
                self.state.control(&format!("forget.{i}"), 0, vec![1])
            }
        }
        self.sync_priority();
    }
    fn priority_info(&mut self, b: &[u8]) -> bool {
        if b.len() < 2 || b[0] != 2 {
            return false;
        }
        if b[1] == 0 {
            self.priority_supported = true;
            self.priority_mac = None;
            self.sync_peers();
            return true;
        }
        if b.len() < 8 {
            return false;
        }
        let mac: [u8; 6] = b[2..8].try_into().unwrap();
        self.priority_supported = true;
        self.priority_mac = if mac == [0; 6] { None } else { Some(mac) };
        self.sync_peers();
        true
    }
    pub(super) fn sync_priority(&mut self) {
        if !self.priority_supported || !self.can_host() {
            self.state.controls.remove("priority");
            for peer in &mut self.state.peers {
                peer.priority = false;
            }
            return;
        }
        let mut current = -1i32;
        for (i, peer) in self.state.peers.iter_mut().enumerate() {
            let is_priority = self.priority_mac.is_some_and(|mac| mac == peer.address);
            peer.priority = is_priority;
            if is_priority {
                current = i as i32;
            }
        }
        let mut opts = vec![-1];
        opts.extend(0..self.state.peers.len() as i32);
        self.state.control("priority", current, opts);
    }
    fn custom(&mut self, b: &[u8]) -> bool {
        let Some(curves) = Self::decode_curves(b) else {
            return false;
        };
        self.state.curves = curves;
        self.state.bands = if let Some(first) = self.state.curves.first() {
            first.frequencies.clone()
        } else if self.has("eq10") {
            vec![31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000]
        } else {
            vec![62, 250, 1000, 4000, 8000, 16000]
        };
        true
    }
    pub(super) fn decode_curves(b: &[u8]) -> Option<Vec<Curve>> {
        let mut curves = vec![];
        let (&n_curves, mut bytes) = b.split_first()?;
        for _ in 0..n_curves {
            if bytes.len() < 6 {
                return None;
            }
            let n = 5 + bytes[4] as usize;
            let &count = bytes.get(n)?;
            if !(1..=16).contains(&count) {
                return None;
            }
            let data = bytes.get(n + 1..n + 1 + count as usize * 3)?;
            let mut curve = Curve {
                id: bytes[3],
                low: bytes[1] as i8,
                high: bytes[2] as i8,
                name: String::from_utf8_lossy(&bytes[5..n]).into_owned(),
                ..Default::default()
            };
            if curve.low < -12
                || curve.high > 12
                || curve.low >= curve.high
                || curve.name.len() > 128
            {
                return None;
            }
            for triple in data.as_chunks::<3>().0 {
                let gain = triple[2] as i8;
                if !(curve.low..=curve.high).contains(&gain) {
                    return None;
                }
                curve
                    .frequencies
                    .push(u16::from_le_bytes([triple[0], triple[1]]));
                curve.gains.push(gain);
            }
            curves.push(curve);
            bytes = &bytes[n + 1 + data.len()..];
        }
        if !bytes.is_empty() {
            return None;
        }
        Some(curves)
    }

    pub(super) fn apply_posture_buckets(&mut self, p: &[u8]) {
        if !self.can_posture() || p.len() < 2 || p[0] != 0x03 {
            return;
        }
        // A truncated history report must not replace a previously complete
        // bucket or establish posture support from a partial reply.
        let Some(records) = p.get(2..2 + usize::from(p[1]) * 12) else {
            return;
        };
        self.confirm_posture();
        let posture = self.state.posture.get_or_insert_with(PostureState::default);
        for rec in records.as_chunks::<12>().0 {
            let bucket = PostureBucket {
                utc: u32::from_le_bytes([rec[0], rec[1], rec[2], rec[3]]),
                normal: u16::from_le_bytes([rec[4], rec[5]]),
                mild: u16::from_le_bytes([rec[6], rec[7]]),
                bad: u16::from_le_bytes([rec[8], rec[9]]),
                unknown: u16::from_le_bytes([rec[10], rec[11]]),
            };
            if let Some(existing) = posture.buckets.iter_mut().find(|b| b.utc == bucket.utc) {
                *existing = bucket;
            } else {
                posture.buckets.push(bucket);
            }
        }
        posture.buckets.sort_by_key(|b| b.utc);
        if posture.buckets.len() > 168 {
            let drain = posture.buckets.len() - 168;
            posture.buckets.drain(..drain);
        }
    }

    pub(super) fn apply_posture_push(&mut self, p: &[u8], now: u64) {
        if !self.can_posture() || p.is_empty() {
            return;
        }
        match p[0] {
            0x01 if p.len() >= 2 => {
                self.confirm_posture();
                let code = p[1];
                // The supplied 0x050A/01 reference has its own code table.
                // Preserve the raw value even for unknown firmware variants.
                let result = match code {
                    0 => "postureCalibrated",
                    2 => "postureNotMoved",
                    3 => "postureNotStationary",
                    4 => "postureWrongDirection",
                    6 => "postureMusicErr",
                    7 => "postureCallErr",
                    8 => "postureTwsErr",
                    9 => "wear",
                    10 => "postureCalibrationTimeout",
                    _ => "postureCalibrationFailed",
                };
                if !self.task_result("postureCalibrate", result) {
                    return;
                }
                let posture = self.state.posture.get_or_insert_with(PostureState::default);
                posture.calibrating = false;
                posture.calibration_code = Some(code);
                if code == 0 {
                    posture.calibrated = Some(true);
                    self.enqueue_low(query(0x129));
                }
            }
            0x03 => self.apply_posture_buckets(p),
            0x04 if p.len() >= 7 => {
                let angle = f32::from_le_bytes([p[3], p[4], p[5], p[6]]);
                let step = p[1];
                let code = p[2];
                if !(1..=6).contains(&step)
                    || (code == 0 && (!angle.is_finite() || angle.abs() > 180.0))
                {
                    return;
                }
                // Nonzero codes (including 1 with a plausible angle) are errors.
                // Keep the raw code even if its angle cannot be serialized.
                let range = PostureRange {
                    step,
                    code,
                    angle: if angle.is_finite() { angle } else { 0.0 },
                };
                self.confirm_posture();
                // Match the actual start on the wire, not a queued operation
                // or its preliminary wear check. A refused start drops its data.
                let pending = self.pending.as_mut().filter(|pending| {
                    pending.change.key == "postureDetect"
                        && pending.change.value == i32::from(step)
                        && self.waiting.as_ref().is_some_and(|w| w.q.cmd == 0x421)
                });
                if let Some(pending) = pending {
                    pending.early_range = Some(range);
                    return;
                }
                // Each matching report replaces the previous one, including
                // errors. Preserve the sign and fraction until presentation.
                let posture = self.state.posture.get_or_insert_with(PostureState::default);
                if posture.active_step == Some(step) {
                    posture.live_range = Some(range);
                } else if posture.active_step.is_none()
                    && posture
                        .late_range
                        .is_some_and(|(expected, deadline)| step == expected && now < deadline)
                {
                    posture.late_range = None;
                    posture.completed_range = Some(range);
                }
            }
            0x05 => {
                self.confirm_posture();
                let posture = self.state.posture.get_or_insert_with(PostureState::default);
                posture.alert_seq += 1;
                posture.alert_kind = "fatigue".into();
                self.state.result = "postureFatigueAlert".into();
            }
            0x06 => {
                self.confirm_posture();
                let posture = self.state.posture.get_or_insert_with(PostureState::default);
                posture.alert_seq += 1;
                posture.alert_kind = "exercise".into();
                self.state.result = "postureExerciseAlert".into();
            }
            _ => {}
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_valid_wear_pushes_signal_a_new_drop() {
        let mut driver = Oplus::new("OPPO Enco Clip2");
        let both = [2, 2, 1, 9, 2, 9];
        driver.push(0x204, &both, 1);
        assert_eq!(driver.state.drop_seq, 0);

        driver.state.control("lost", 1, vec![0, 1]);
        driver.push(0x204, &both, 2);
        assert_eq!(driver.state.drop_seq, 1);
        assert_eq!(driver.state.parts[0].wear, Some(1));
        assert_eq!(driver.state.parts[1].wear, Some(1));

        // Polling, a case report and malformed reports cannot replay the alert.
        assert!(driver.apply(0x109, &both[1..], 3));
        driver.push(0x204, &[2, 1, 3, 12], 4);
        driver.push(0x204, &[2, 2, 1, 9, 1, 9], 5);
        assert_eq!(driver.state.drop_seq, 1);

        driver.push(0x204, &both, 6);
        assert_eq!(driver.state.drop_seq, 2);
    }
}
