//! Optional features share an allow-list of read commands. Discovery consumes
//! replies separately from normal controls, so a scan can never unlock a write.
use super::*;

pub(super) struct InFlight {
    index: usize,
    started: u64,
}

pub(super) fn hex(bytes: &[u8]) -> String {
    bytes
        .iter()
        .map(|n| format!("{n:02X}"))
        .collect::<Vec<_>>()
        .join(" ")
}

/// Last 24 hours as two little-endian Unix-second timestamps for 0x0126.
pub(super) fn posture_history_window() -> [u8; 8] {
    posture_window_since(0)
}

/// Time window `[start, now]` as two little-endian Unix-second timestamps for 0x0126.
/// When `since == 0`, defaults to the last 24 hours (clamped to 30 days max otherwise).
pub(super) fn posture_window_since(since: u32) -> [u8; 8] {
    let end = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .unwrap_or_default()
        .as_secs() as u32;
    let default_start = end.saturating_sub(24 * 60 * 60);
    let min_start = end.saturating_sub(30 * 24 * 60 * 60);
    let start = if since == 0 {
        default_start
    } else {
        since.clamp(min_start, end)
    };
    let mut out = [0u8; 8];
    out[..4].copy_from_slice(&start.to_le_bytes());
    out[4..].copy_from_slice(&end.to_le_bytes());
    out
}

impl Oplus {
    fn native_switch(&self, id: u8) -> bool {
        // Bit 43 declares earbud-side spatial rendering. A readable 0x1B
        // switch alone can instead depend on an unsupported phone spatializer.
        if id == 27 && !self.bit(43) {
            return false;
        }
        self.profile
            .as_deref()
            .is_some_and(|p| p.switches.contains(&id) && (id != 22 || p.has("lost")))
            || (id == 53 && self.has_hold_volume())
            || (self.can_posture() && matches!(id, 34 | 35 | 36 | 60))
    }

    pub(super) fn switch_enabled(&self, id: u8, key: &str) -> bool {
        self.native_switch(id) || (self.bit(7) && self.probe.enabled.contains(key))
    }

    /// Only commands implemented by this driver, excluding native controls.
    /// The caller supplies either scan scope or the user's saved selection.
    pub(super) fn extension_reads(
        &self,
        include: impl Fn(&str) -> bool,
    ) -> Vec<(&'static str, u8, bool, Query)> {
        let Some(p) = self.profile.as_deref() else {
            return Vec::new();
        };
        let mut reads = Vec::new();
        let mut add = |key, bit: u8, read_only: bool, cmd, data: &[u8]| {
            if self.bit(bit.into()) && include(key) {
                reads.push((
                    key,
                    bit,
                    read_only,
                    Query {
                        cmd,
                        data: data.to_vec(),
                        log: false,
                    },
                ));
            }
        };
        if !p.has("eq6") && !p.has("eq10") {
            add("eq", 34, false, 0x122, &[]);
        }
        if !p.has("spatial") || !self.bit(43) {
            add("spatial", 47, false, 0x12a, &[]);
        }
        if !p.has("host") {
            add("host", 59, false, 0x132, &[2]);
        }
        if self.has_cycle() && !self.per_ear_cycle() {
            add("cycleRight", 8, false, 0x10c, &[2, 2]);
        }
        for &(id, key) in parse::SWITCHES {
            if matches!(id, 34 | 35 | 36 | 60)
                || self.native_switch(id)
                || (id == 27 && p.has("spatial") && self.bit(47) && self.bit(43))
            {
                continue;
            }
            add(key, 7, false, 0x10d, &[1, id]);
        }
        // Read-only research queries for ColorOS-linked earbud capabilities.
        add("vendorId", 0, true, 0x102, &[0xff, 0xff]);
        add("focusAudio", 21, true, 0x119, &[]);
        add("focusSwitch", 21, true, 0x10d, &[1, 0x0f]);
        add("postureCalibration", 40, true, 0x129, &[]);
        let history_window = posture_history_window();
        add("postureHistory", 40, true, 0x126, &history_window);
        add("postureSwitch22", 40, true, 0x10d, &[1, 0x22]);
        add("postureSwitch23", 40, true, 0x10d, &[1, 0x23]);
        add("postureSwitch24", 40, true, 0x10d, &[1, 0x24]);
        add("postureSwitch3C", 40, true, 0x10d, &[1, 0x3c]);
        add("aiSummary", 55, true, 0x12e, &[]);
        add("aiTranslate", 58, true, 0x131, &[]);
        add("voiceAssistant", 67, true, 0x135, &[]);
        reads
    }

    pub(super) fn configure(&mut self, probe: Probe) {
        if self.probe == probe {
            return;
        }
        let previous = std::mem::replace(&mut self.probe, probe);
        let Some(p) = self.profile.clone() else {
            return;
        };
        let enabled = &self.probe.enabled;
        let reads =
            self.extension_reads(|key| enabled.contains(key) && !previous.enabled.contains(key));
        if !self.can_custom_eq() {
            self.state.bands.clear();
            self.state.curves.clear();
        }
        let restore_surround = !self.can_spatial()
            && self.state.controls.remove("spatial").is_some()
            && self.switch_enabled(27, "surround");
        if !enabled.contains("cycleRight") && !self.per_ear_cycle() {
            self.cycles[1] = None;
        }
        if previous.enabled.contains("host") && !enabled.contains("host") && !p.has("host") {
            self.priority_supported = false;
            self.priority_mac = None;
            self.sync_peers();
        }
        if [
            "gestures",
            "hiddenGestures",
            "phoneLinkGestures",
            "cycleRight",
        ]
        .iter()
        .any(|&k| previous.enabled.contains(k) != self.probe.enabled.contains(k))
        {
            self.sync_gestures();
        }
        for &(id, key) in parse::SWITCHES {
            if !self.switch_enabled(id, key) {
                self.state.controls.remove(key);
            }
        }
        if restore_surround {
            self.enqueue_normal(Query {
                cmd: 0x10d,
                data: vec![1, 27],
                log: false,
            });
        }
        for (_, _, read_only, q) in reads {
            if !read_only {
                self.enqueue_normal(q);
            }
        }
    }

    pub(super) fn discover(&mut self, keys: &[String]) -> bool {
        if self.state.discovery.as_ref().is_some_and(|r| r.running) {
            return false;
        }
        let include = |key: &str| keys.is_empty() || keys.iter().any(|k| k == key);
        let mut report = Discovery::default();
        for (key, bit, read_only, q) in self.extension_reads(include) {
            let index = report.items.len();
            report.items.push(DiscoveryItem {
                key: key.into(),
                bit,
                cmd: q.cmd,
                status: "pending",
                elapsed_ms: 0,
                code: None,
                request: hex(&q.data),
                response: String::new(),
                read_only,
            });
            self.scans.push_back((index, q));
        }
        // The action palette is local. Reading a mapping cannot verify that a
        // different action would be accepted; it has no corresponding query.
        if self.can_edit_gestures() {
            for key in ["hiddenGestures", "gestures", "phoneLinkGestures"]
                .into_iter()
                .filter(|k| include(k))
            {
                report.items.push(DiscoveryItem {
                    key: key.into(),
                    bit: 3,
                    cmd: 0,
                    status: "experimental",
                    elapsed_ms: 0,
                    code: None,
                    request: String::new(),
                    response: String::new(),
                    read_only: false,
                });
            }
        }
        report.running = !self.scans.is_empty();
        self.state.discovery = Some(report);
        true
    }

    pub(super) fn next_scan(&mut self, now: u64) -> Option<(Query, InFlight)> {
        if self.pending.is_some()
            || self.stop.is_some()
            || !self.pending_changes.is_empty()
            || !self.urgent_stops.is_empty()
        {
            return None;
        }
        let report = self.state.discovery.as_mut()?;
        let (index, q) = self.scans.pop_front()?;
        let item = &mut report.items[index];
        item.status = "reading";
        report.current.clone_from(&item.key);
        Some((
            q,
            InFlight {
                index,
                started: now,
            },
        ))
    }

    pub(super) fn complete_scan(
        &mut self,
        scan: InFlight,
        q: &Query,
        data: Option<&[u8]>,
        now: u64,
    ) {
        let read_only = self
            .state
            .discovery
            .as_ref()
            .and_then(|r| r.items.get(scan.index))
            .is_some_and(|i| i.read_only);
        let valid = data.is_some_and(|bytes| {
            matches!(bytes.split_first(),
            Some((0, body)) if valid_reply(self, q, body, read_only))
        });
        let Some(report) = self.state.discovery.as_mut() else {
            return;
        };
        let item = &mut report.items[scan.index];
        report.current.clear();
        report.running = !self.scans.is_empty();
        item.elapsed_ms = now.saturating_sub(scan.started);
        let Some(bytes) = data else {
            item.status = "timeout";
            return;
        };
        item.code = bytes.first().copied();
        item.status = match bytes.split_first() {
            Some((0, body)) if valid => {
                // A priority reply can include a MAC; EQ records can include
                // user-defined names. Expose only validated short numeric data.
                if matches!(q.cmd, 0x10d | 0x10c | 0x12a) {
                    item.response = hex(body);
                } else if matches!(q.cmd, 0x102 | 0x119 | 0x126 | 0x129 | 0x12e | 0x131 | 0x135) {
                    item.response = hex(&body[..body.len().min(64)]);
                }
                "ok"
            }
            Some((1, _)) => "unsupported",
            Some((2 | 14, _)) => "condition",
            _ => "unknown",
        };
    }
}

// An ACK alone, an empty switch list, or a response for another side/ID
// cannot establish support for the control we asked about.
fn valid_reply(device: &Oplus, q: &Query, b: &[u8], read_only: bool) -> bool {
    match q.cmd {
        0x10d if read_only => matches!(b, [1, id, _] if q.data.get(1) == Some(id)),
        0x10d => matches!(b, [1, id, 0..=1] if q.data.get(1) == Some(id)),
        0x10c if (3..=6).contains(&b.len()) && b[..2] == q.data => {
            device.valid_cycle_mask(parse::read_mask(&b[2..]))
        }
        0x12a => matches!(b, [0..=2]),
        0x132 => matches!(b, [2, 0] | [2, 0..=1, _, _, _, _, _, _]),
        0x122 => Oplus::decode_curves(b).is_some(),
        0x102 | 0x119 | 0x126 | 0x129 | 0x12e | 0x131 | 0x135 => !b.is_empty(),
        _ => false,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn firmware_gate_opens_without_support_or_after_first_reply_or_timeout() {
        let mut no_version = Oplus::new("OPPO Enco X3");
        no_version.update(Event::Poll, 0);
        let caps = wire::encode(0x8100, 1, &[0, 0]);
        no_version.update(Event::Received(&caps), 1);
        assert!(no_version.state.firmware_checked);

        for response in [None, Some(&[1][..]), Some(b"\x00\x011,2,101")] {
            let mut d = Oplus::new("OPPO Enco X3");
            d.normal_reads = VecDeque::from([query(0x105)]);
            let start = d.update(Event::Poll, 0);
            assert!(!d.state.firmware_checked);
            if let Some(body) = response {
                let packet = wire::encode(0x8105, 1, body);
                d.update(Event::Received(&packet), 1);
            } else {
                d.update(Event::Poll, start.wake_ms.unwrap());
            }
            assert!(d.state.firmware_checked);
            assert_eq!(
                !d.state.firmware.is_empty(),
                response.is_some_and(|b| b[0] == 0)
            );
        }
    }
}
