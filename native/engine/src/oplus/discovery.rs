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
    pub(super) fn native_switch(&self, id: u8) -> bool {
        // A headset declaring setSystemCameraStatus can advertise the native
        // gesture even before its product is added to the camera whitelist.
        if id == 13 {
            return self.profile.is_some() && self.bit(20);
        }
        if id == 15 && !(self.has("offlineZen") && self.bit(21)) {
            return false;
        }
        // Voice command v2 needs EF09 (capability bit 65). X2 uses v1.
        if id == 25 && self.has("voiceCommandV2") && !self.bit(65) {
            return false;
        }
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
        // For phone-backed Zen modes, 0x0F is diagnostic only, even with
        // manual unlocks. Do not turn it into a second playback control.
        // Do not bypass the voice-command generation or capability with a probe.
        if matches!(id, 15 | 25) {
            return self.native_switch(id);
        }
        self.native_switch(id)
            || (self.bit(7)
                && (self.probe.enabled.contains(key)
                    || (id == 27
                        && self.probe.enabled.contains("spatial")
                        && (!self.bit(47) || self.spatial_v2_rejected))))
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
            if matches!(id, 15 | 25 | 34 | 35 | 36 | 60)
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
        if !self.native_switch(15) {
            add("focusSwitch", 21, true, 0x10d, &[1, 0x0f]);
        }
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
        let was_posture = self.can_posture();
        let was_boost = self.can_boost();
        let was_bands = self.can_bands();
        let was_personal = self.can_personal();
        let was_golden = self.can_golden();
        let previous = std::mem::replace(&mut self.probe, probe);
        let Some(p) = self.profile.clone() else {
            return;
        };
        if previous.enabled.contains("spatial") != self.probe.enabled.contains("spatial") {
            self.spatial_v2_rejected = false;
        }
        let enabled = &self.probe.enabled;
        let reads =
            self.extension_reads(|key| enabled.contains(key) && !previous.enabled.contains(key));
        if !self.can_custom_eq() {
            self.state.bands.clear();
            self.state.curves.clear();
        }
        if !self.can_boost() {
            self.state.controls.remove("boost");
        }
        if !self.can_bands() {
            for k in ["low", "mid", "high"] {
                self.state.controls.remove(k);
            }
        }
        if !self.can_personal() {
            self.state.controls.remove("personalSaved");
            self.state.controls.remove("personal");
        }
        if was_posture && !self.can_posture() {
            self.state.posture = None;
            self.posture_support = PostureSupport::Unknown;
            for k in [
                "postureMonitor",
                "postureFatigue",
                "postureExercise",
                "postureTone",
                "postureCalibrate",
                "postureDetect",
            ] {
                self.state.controls.remove(k);
            }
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
        self.sync_golden();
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
        let mut restore_v1_switches = Vec::new();
        for &(id, key) in parse::SWITCHES {
            if !self.switch_enabled(id, key) {
                let removed = self.state.controls.remove(key).is_some();
                if removed {
                    if let Some(&(_, v1, v1_id)) = parse::V2_SUPERSEDES_V1
                        .iter()
                        .find(|&&(v2, _, _)| v2 == key)
                    {
                        if self.switch_enabled(v1_id, v1) && !self.state.controls.contains_key(v1) {
                            restore_v1_switches.push(v1_id);
                        }
                    }
                }
            }
        }
        if restore_surround {
            self.enqueue_normal(Query {
                cmd: 0x10d,
                data: vec![1, 27],
                log: false,
            });
        }
        for v1_id in restore_v1_switches {
            self.enqueue_normal(Query {
                cmd: 0x10d,
                data: vec![1, v1_id],
                log: false,
            });
        }
        if !was_boost && self.can_boost() && self.bit(38) {
            self.enqueue_normal(query(0x124));
        }
        if !was_bands && self.can_bands() && self.bit(54) {
            self.enqueue_normal(query(0x12c));
        }
        if !was_personal && self.can_personal() && self.bit(26) {
            self.enqueue_normal(query(0x11a));
        }
        if !was_golden && self.can_golden() && self.bit(19) {
            self.enqueue_normal(query(0x115));
            if self.bit(30) {
                self.enqueue_normal(query(0x11e));
            }
        }
        if !was_posture && self.can_posture() {
            self.posture_support = PostureSupport::Unknown;
            self.enqueue_normal(Query {
                cmd: 0x10d,
                data: vec![3, 0x22, 0x23, 0x24],
                log: false,
            });
            self.enqueue_normal(query(0x129));
        }
        if !previous.enabled.contains("spatial")
            && self.probe.enabled.contains("spatial")
            && !self.bit(47)
            && self.bit(7)
        {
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

    fn identify(name: &str, product_bytes: [u8; 3], bits: &[usize]) -> Oplus {
        let mut d = Oplus::new(name);
        let mut bitmap = vec![0u8; 9];
        for &b in bits {
            bitmap[b / 8] |= 1 << (b % 8);
        }
        d.update(Event::Poll, 0);
        let mut cap_payload = vec![0u8];
        cap_payload.extend(&bitmap);
        let caps = wire::encode(0x8100, 1, &cap_payload);
        d.update(Event::Received(&caps), 1);
        let mut prod_payload = vec![0u8];
        prod_payload.extend(product_bytes);
        let prod = wire::encode(0x8103, 2, &prod_payload);
        d.update(Event::Received(&prod), 2);
        d
    }

    fn handshake(name: &str, product_bytes: [u8; 3], bits: &[usize]) -> Oplus {
        let mut d = identify(name, product_bytes, bits);
        // Drain bootstrap queue so tests can inspect subsequent L4 commands cleanly.
        d.waiting = None;
        d.normal_reads.clear();
        d.low_reads.clear();
        d
    }

    #[test]
    fn feature_sources_distinguish_l12_defaults_from_l3_overrides() {
        // Enco X3 (067410): BassWave & posture come from L3 overrides, wear/dual from L1/L2.
        let d = handshake(
            "OPPO Enco X3",
            [0x10, 0x74, 0x06],
            &[7, 34, 38, 40, 43, 47, 59],
        );
        assert!(d.state.default_features.iter().any(|k| k == "wear"));
        assert!(d.state.default_features.iter().any(|k| k == "dual"));
        assert!(d.state.override_features.iter().any(|k| k == "bass"));
        assert!(d.state.override_features.iter().any(|k| k == "posture"));
        assert!(!d.state.default_features.iter().any(|k| k == "bass"));
        assert!(!d.state.default_features.iter().any(|k| k == "posture"));
    }

    #[test]
    fn posture_profiles_require_the_capability_and_a_reply_before_exposing_controls() {
        for (product, from_override) in [
            ([0x14, 0x20, 0x06], true),  // Buds Pro 2
            ([0x14, 0x40, 0x06], true),  // Buds Pro 3
            ([0x10, 0x74, 0x06], true),  // Enco X3
            ([0x14, 0x78, 0x06], false), // Buds Pro 4
            ([0x10, 0xec, 0x06], false), // Enco X4
        ] {
            let mut d = handshake("", product, &[7, 40]);
            assert_eq!(
                d.state.override_features.iter().any(|k| k == "posture"),
                from_override
            );
            assert!(d.deferred_reads().iter().any(|q| q.cmd == 0x129));
            assert!(!d.state.controls.contains_key("postureDetect"));
            assert!(d.apply(0x10d, &[1, 34, 0xff], 10));
            assert!(!d.apply(0x129, &[0xff], 10));
            assert!(d.state.posture.is_none());
            assert!(d.apply(0x10d, &[1, 34, 0], 11));
            assert_eq!(d.state.value("postureMonitor"), Some(0));
            assert!(d.state.controls.contains_key("postureDetect"));
            let mut missing_bit = handshake("", product, &[7]);
            assert!(!missing_bit.deferred_reads().iter().any(|q| q.cmd == 0x129));
            assert!(missing_bit.apply(0x10d, &[1, 34, 1], 10));
            assert!(missing_bit.state.posture.is_none());
        }
        // Buds Pro 2 Lite and 2R explicitly have spineHealth=0.
        for product in [[0x14, 0x30, 0x06], [0x14, 0x34, 0x06]] {
            let d = handshake("", product, &[7, 40]);
            assert!(!d.can_posture());
        }
    }

    #[test]
    fn voice_command_follows_the_profile_and_the_v2_capability() {
        let reads_voice = |d: &Oplus| {
            d.core_reads()
                .iter()
                .any(|q| q.cmd == 0x10d && q.data[1..].contains(&25))
        };
        for (product, mutex) in [
            ([0x10, 0xe0, 0x06], false), // Enco Clip2
            ([0x10, 0xe4, 0x06], false), // Buds Clip
            ([0x10, 0xec, 0x06], true),  // Enco X4
            ([0x14, 0x78, 0x06], true),  // Buds Pro 4
        ] {
            let mut d = handshake("", product, &[7, 65]);
            assert!(reads_voice(&d));
            assert_eq!(d.state.voice_conversation_mutex, mutex);
            assert!(d.apply(0x10d, &[1, 25, 0xff], 10));
            assert_eq!(d.state.value("voiceCommand"), None);
            assert!(d.apply(0x10d, &[1, 25, 1], 11));
            assert_eq!(d.state.controls["voiceCommand"].options, [0, 1]);

            let mut missing_bit = handshake("", product, &[7, 64, 66]);
            assert!(!reads_voice(&missing_bit));
            assert!(missing_bit.apply(0x10d, &[1, 25, 1], 10));
            assert_eq!(missing_bit.state.value("voiceCommand"), None);
        }
        let mut x2 = handshake("", [0x10, 0x3c, 0x06], &[7]);
        assert!(reads_voice(&x2));
        assert!(x2.apply(0x10d, &[1, 25, 0], 10));
        assert_eq!(x2.state.value("voiceCommand"), Some(0));
        let mut clip = handshake("", [0x10, 0xe0, 0x06], &[65]);
        assert!(clip.apply(0x10d, &[1, 25, 1], 10));
        assert!(clip.state.controls["voiceCommand"].options.is_empty());
        let mut x3 = handshake("", [0x10, 0x74, 0x06], &[7, 65]);
        assert!(!reads_voice(&x3));
        assert!(x3.apply(0x10d, &[1, 25, 0], 10));
        assert_eq!(x3.state.value("voiceCommand"), None);
    }

    #[test]
    fn camera_requires_system_camera_capability_and_a_valid_switch_reply() {
        let mut d = handshake("OPPO Enco Clip2", [0x10, 0xe0, 0x06], &[7, 20]);
        assert!(d.state.default_features.iter().any(|k| k == "white"));
        assert!(d.state.override_features.iter().any(|k| k == "camera"));
        let reads = d.core_reads();
        let switches = reads.iter().find(|q| q.cmd == 0x10d).unwrap();
        assert_eq!(switches.data[1..].iter().filter(|&&id| id == 13).count(), 1);
        assert!(!switches.data[1..].contains(&15));
        assert!(d.apply(0x10d, &[1, 13, 0xff], 10));
        assert_eq!(d.state.value("camera"), None);
        assert!(d.apply(0x10d, &[1, 13, 0], 11));
        assert_eq!(d.state.controls["camera"].options, [0, 1]);

        let mut unsupported = handshake("OPPO Enco X3", [0x10, 0x74, 0x06], &[7]);
        assert!(unsupported.apply(0x10d, &[1, 13, 1], 10));
        assert_eq!(unsupported.state.value("camera"), None);
        let mut read_only = handshake("OPPO Enco X3", [0x10, 0x74, 0x06], &[20]);
        assert!(read_only.apply(0x10d, &[1, 13, 0], 10));
        assert!(read_only.state.controls["camera"].options.is_empty());
        let mut extra = handshake("OnePlus Buds Pro", [0x14, 0x0c, 0x06], &[7, 20]);
        assert!(!extra.profile.as_ref().unwrap().switches.contains(&13));
        let reads = extra.core_reads();
        let request = reads.iter().find(|q| q.cmd == 0x10d).unwrap();
        assert_eq!(usize::from(request.data[0]), request.data.len() - 1);
        assert!(request.data[1..].contains(&13));
        assert_eq!(extra.state.value("camera"), None);
        assert!(extra.apply(0x10d, &[1, 13, 0], 11));
        assert_eq!(extra.state.controls["camera"].options, [0, 1]);
    }

    #[test]
    fn v2_switch_supersedes_v1_and_turning_off_v2_restores_v1() {
        let mut d = handshake("OPPO Enco X3", [0x10, 0x74, 0x06], &[7]);
        d.configure(Probe {
            enabled: ["wind".into(), "windPlus".into()].into_iter().collect(),
        });
        // v1 arrives first, then v2 arrives and supersedes v1.
        assert!(d.apply(0x10d, &[1, 26, 1], 10));
        assert_eq!(d.state.value("wind"), Some(1));
        assert!(d.apply(0x10d, &[1, 62, 1], 11));
        assert_eq!(d.state.value("windPlus"), Some(1));
        assert!(!d.state.controls.contains_key("wind"));
        // Subsequent v1 report stays suppressed while v2 is active.
        assert!(d.apply(0x10d, &[1, 26, 0], 12));
        assert!(!d.state.controls.contains_key("wind"));
        // Removing v2 while v1 stays enabled enqueues a restore read for v1 (0x1A = 26).
        d.normal_reads.clear();
        d.configure(Probe {
            enabled: ["wind".into()].into_iter().collect(),
        });
        assert!(!d.state.controls.contains_key("windPlus"));
        assert!(d
            .normal_reads
            .iter()
            .any(|q| q.cmd == 0x10d && q.data == vec![1, 26]));
    }

    #[test]
    fn spatial_unlock_falls_back_to_v1_surround_when_v2_is_rejected() {
        // Enco Clip2 (06E010) has Bit 7 + Bit 47, no official spatial/surround in L1.
        let mut d = handshake("OPPO Enco Clip2", [0x10, 0xE0, 0x06], &[7, 47]);
        d.configure(Probe {
            enabled: ["spatial".into()].into_iter().collect(),
        });
        let b = d.update(Event::Poll, 10);
        assert_eq!(b.frames.len(), 1);
        let seq = d.waiting.as_ref().unwrap().seq;
        assert_eq!(d.waiting.as_ref().unwrap().q.cmd, 0x12a);
        // Earbud rejects 0x012A (status = 1) -> engine marks v2 rejected and falls back to 0x10D [1, 27].
        let reject = wire::encode(0x812a, seq, &[1]);
        let b2 = d.update(Event::Received(&reject), 11);
        assert_eq!(b2.frames.len(), 1);
        assert_eq!(d.waiting.as_ref().unwrap().q.cmd, 0x10d);
        assert_eq!(d.waiting.as_ref().unwrap().q.data, vec![1, 27]);
        let seq2 = d.waiting.as_ref().unwrap().seq;
        let ok = wire::encode(0x810d, seq2, &[0, 1, 27, 1]);
        d.update(Event::Received(&ok), 12);
        assert_eq!(d.state.value("surround"), Some(1));
    }

    #[test]
    fn l4_bass_unlock_queries_linked_boost_slider_and_cleans_up_on_disable() {
        let mut d = handshake("OPPO Enco Clip2", [0x10, 0xE0, 0x06], &[7, 38]);
        d.configure(Probe {
            enabled: ["bass".into()].into_iter().collect(),
        });
        assert!(d.normal_reads.iter().any(|q| q.cmd == 0x124));
        assert!(d
            .normal_reads
            .iter()
            .any(|q| q.cmd == 0x10d && q.data == vec![1, 29]));
        assert!(d.apply(0x10d, &[1, 29, 1], 10));
        assert!(d.apply(0x124, &[0xfb, 5, 2], 11));
        assert_eq!(d.state.value("bass"), Some(1));
        assert_eq!(d.state.value("boost"), Some(2));
        d.configure(Probe::default());
        assert!(!d.state.controls.contains_key("bass"));
        assert!(!d.state.controls.contains_key("boost"));
    }

    #[test]
    fn spatial_unlock_falls_back_after_timeout_even_with_a_profile_spatial_trait() {
        for (name, product) in [
            ("OPPO Enco Clip2", [0x10, 0xe0, 0x06]),
            ("OPPO Enco X3", [0x10, 0x74, 0x06]),
        ] {
            let mut d = handshake(name, product, &[7, 47]);
            d.configure(Probe {
                enabled: ["spatial".into()].into_iter().collect(),
            });
            d.update(Event::Poll, 10);
            let waiting = d.waiting.as_ref().unwrap();
            assert_eq!(waiting.q.cmd, 0x12a);
            let deadline = waiting.deadline;
            d.update(Event::Poll, deadline);
            let fallback = d.waiting.as_ref().expect("timeout must read surround");
            assert_eq!(fallback.q.cmd, 0x10d);
            assert_eq!(fallback.q.data, [1, 27]);
            let response = wire::encode(0x810d, fallback.seq, &[0, 1, 27, 1]);
            d.update(Event::Received(&response), deadline + 1);
            assert_eq!(d.state.value("surround"), Some(1));
            // A later refresh must continue to read the selected fallback.
            assert!(d
                .reads()
                .iter()
                .any(|q| q.cmd == 0x10d && q.data == [1, 27]));
            d.configure(Probe::default());
            assert!(!d.state.controls.contains_key("surround"));
        }
    }

    #[test]
    fn disabling_bass_unlock_keeps_native_boost_but_removes_unlocked_bands() {
        let mut d = handshake("OPPO Enco X3", [0x10, 0x74, 0x06], &[7, 38, 54]);
        d.configure(Probe {
            enabled: ["bass".into()].into_iter().collect(),
        });
        assert!(d.normal_reads.iter().any(|q| q.cmd == 0x12c));
        assert!(d.apply(0x124, &[0xfb, 5, 2], 10));
        assert!(d.apply(0x12c, &[3, 0xfb, 5, 1, 1, 0xfb, 5, 2, 2, 0xfb, 5, 3, 3], 11));
        assert_eq!(d.state.value("low"), Some(1));
        d.configure(Probe::default());
        assert_eq!(d.state.value("boost"), Some(2));
        for key in ["low", "mid", "high"] {
            assert!(!d.state.controls.contains_key(key), "{key} must be revoked");
        }
        // Late reads from the withdrawn unlock cannot re-enable its sliders.
        assert!(d.apply(0x12c, &[1, 0xfb, 5, 1, 1], 12));
        assert!(!d.state.controls.contains_key("low"));
    }

    #[test]
    fn firmware_read_refreshes_feature_sources_for_versioned_gestures() {
        let mut d = handshake("OPPO Enco X3", [0x10, 0x74, 0x06], &[3, 7, 8]);
        let profile = std::sync::Arc::make_mut(d.profile.as_mut().unwrap());
        profile.gestures = Some(catalog::GestureSpec::default());
        profile.gesture_versions = vec![catalog::GestureVersion {
            min_fw: 120,
            spec: catalog::GestureSpec {
                hold_mask: 128,
                traits: vec!["holdVolume".into()],
                ..Default::default()
            },
        }];
        d.sync_feature_sources();
        assert!(!d.state.default_features.iter().any(|k| k == "cycleRight"));
        assert!(!d.state.default_features.iter().any(|k| k == "holdVolume"));
        assert!(d.apply(0x105, b"\x011,2,120", 10));
        assert!(d.state.default_features.iter().any(|k| k == "cycleRight"));
        assert!(d.state.default_features.iter().any(|k| k == "holdVolume"));
    }

    #[test]
    fn early_noise_change_preempts_the_remaining_bootstrap_reads() {
        let mut d = identify(
            "OPPO Enco X3",
            [0x10, 0x74, 0x06],
            &[0, 3, 4, 7, 8, 17, 37, 47],
        );
        let mut reply = |cmd, body: &[u8], now| {
            let w = d.waiting.as_ref().unwrap();
            assert_eq!(w.q.cmd, cmd);
            let packet = wire::encode(cmd | 0x8000, w.seq, body);
            d.update(Event::Received(&packet), now)
        };
        reply(0x200, &[0, 0], 3);
        reply(0x106, &[0, 1, 1, 75], 4);
        let batch = reply(0x10c, &[0, 1, 1, 1], 5);
        let snapshot = batch.snapshot.unwrap();
        assert!(snapshot.ready && !snapshot.controls_ready);
        assert!(snapshot.value("anc").is_some());

        let change = Event::Change(Change {
            key: "anc".into(),
            value: 2,
            ..Default::default()
        });
        assert!(d.update(change, 6).frames.is_empty());
        let w = d.waiting.as_ref().unwrap();
        assert_eq!(w.q.cmd, 0x10d);
        let switches = wire::encode(0x810d, w.seq, &[0, 1, 4, 1]);
        let batch = d.update(Event::Received(&switches), 7);
        assert_eq!(batch.frames.len(), 1);
        assert_eq!(d.waiting.as_ref().unwrap().q.cmd, 0x404);
        assert!(!d.current().controls_ready);
    }

    #[test]
    fn bootstrap_marks_controls_ready_before_deferred_probes() {
        let mut d = identify(
            "OPPO Enco X3",
            [0x10, 0x74, 0x06],
            &[
                0, 3, 4, 7, 8, 10, 17, 19, 26, 29, 30, 34, 37, 38, 40, 43, 47, 49, 57, 59,
            ],
        );
        // Core dashboard reads stay in normal_reads (Lane 2).
        for cmd in [0x106, 0x10b, 0x10c, 0x10f, 0x114, 0x123, 0x12a] {
            assert!(
                d.normal_reads.iter().any(|q| q.cmd == cmd),
                "core cmd 0x{cmd:x} should stay in normal_reads"
            );
        }
        // Optional probes, including peer and posture data, run after core settings.
        for cmd in [0x108, 0x130, 0x115, 0x11e, 0x12b, 0x112, 0x129] {
            assert!(
                !d.normal_reads.iter().any(|q| q.cmd == cmd),
                "deferred cmd 0x{cmd:x} must not block controls_ready"
            );
            assert!(
                d.low_reads.iter().any(|q| q.cmd == cmd),
                "deferred cmd 0x{cmd:x} should still run in low_reads"
            );
        }
        // Drive the real reply path, including battery readiness and the final core reply.
        for now in 3..50 {
            let w = d.waiting.as_ref().unwrap();
            let body: &[u8] = match w.q.cmd {
                0x106 => &[0, 1, 1, 75],
                0x12a => &[0, 1],
                _ => &[0, 0],
            };
            let reply = wire::encode(w.q.cmd | 0x8000, w.seq, body);
            let batch = d.update(Event::Received(&reply), now);
            if d.current().controls_ready {
                assert!(batch.snapshot.unwrap().controls_ready);
                assert_eq!(d.waiting.as_ref().unwrap().q.cmd, 0x112);
                break;
            }
        }
        assert!(d.current().controls_ready);
        assert_eq!(d.current().value("spatial"), Some(1));
        // Even when optional commands time out, keep the UI usable and publish
        // cache readiness only once the last in-flight request has finished.
        for _ in 0..32 {
            let Some(w) = d.waiting.as_ref() else { break };
            assert!(!d.current().initial_reads_complete);
            let batch = d.update(Event::Poll, w.deadline);
            assert!(d.current().controls_ready);
            if d.waiting.is_none() {
                assert!(batch.snapshot.unwrap().initial_reads_complete);
            }
        }
        assert!(d.current().initial_reads_complete);
        d.update(Event::Refresh, 60_000);
        assert!(d.current().initial_reads_complete);
    }
}
