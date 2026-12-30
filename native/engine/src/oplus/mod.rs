use crate::{
    catalog::{self, Profile},
    wire, *,
};
use std::{collections::VecDeque, sync::Arc};

mod battery;
pub use battery::BatteryRecord;
mod controls;
mod discovery;
mod gestures;
mod golden;
mod info;
pub use info::EarbudInfo;
mod parse;
mod tones;
pub use tones::ToneProgress;
mod zen;

#[cfg(test)]
mod whitelist_tests;

#[derive(Clone)]
struct Query {
    cmd: u16,
    data: Vec<u8>,
    log: bool,
}
fn query(cmd: u16) -> Query {
    Query {
        cmd,
        data: match cmd {
            0x10c => vec![1, 1],
            _ => vec![],
        },
        log: false,
    }
}
fn logged_query(cmd: u16, data: Vec<u8>) -> Query {
    Query {
        cmd,
        data,
        log: true,
    }
}
struct Waiting {
    tone_write: bool,
    golden_write: bool,
    info_read: bool,
    q: Query,
    seq: u8,
    deadline: u64,
    discovery: Option<discovery::InFlight>,
}
pub(super) struct QueuedChange {
    pub(super) id: u64,
    pub(super) change: Change,
    /// Stable MAC captured at submit time for `peer.*`, `forget.*`, and `priority`.
    pub(super) target_peer: Option<[u8; 6]>,
}
pub(super) enum CurveExpect {
    Saved {
        name: String,
        gains: Vec<i8>,
    },
    Deleted {
        name: String,
        gains: Vec<i8>,
        before_count: usize,
        before_matching: usize,
    },
}

struct Pending {
    id: u64,
    change: Change,
    target_peer: Option<[u8; 6]>,
    read: Query,
    stage: &'static str,
    expected_curve: Option<CurveExpect>,
    removed_peer: Option<[u8; 6]>,
    recall_transparency: bool,
    pushed: bool,
    // If a change of direction is declined, the old step still owns its deadline.
    previous_stop: Option<(u64, &'static str)>,
    // A 0x050A/04 report can arrive before the matching 0x8421 reply.
    // Keep it on this request until the earbuds accept the new direction.
    early_range: Option<PostureRange>,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum PostureSupport {
    Unknown,
    Confirmed,
    Unsupported,
}

pub struct Oplus {
    name: String,
    profile: Option<Arc<Profile>>,
    probe: Probe,
    bitmap: Vec<u8>,
    stream: wire::Stream,
    fast: wire::FastPair,
    pub state: Device,
    /// Lane 0a: immediate protocol failsafe frames (wear-triggered stops, task timeouts).
    urgent_frames: VecDeque<Query>,
    /// Lane 0b: user-requested task stops (highest user priority).
    urgent_stops: VecDeque<QueuedChange>,
    /// Lane 1a: wire frames belonging to the active user transaction (write + readback).
    tx_queue: VecDeque<Query>,
    /// Lane 1b: queued user operations waiting for the active transaction / wire slot.
    pending_changes: VecDeque<QueuedChange>,
    /// Lane 2: bootstrap, manual refresh, SyncPosture, and explicit diagnostic reads.
    normal_reads: VecDeque<Query>,
    /// Lane 3a: periodic polls, push-triggered auto reads, post-write refreshes, recovery reads.
    low_reads: VecDeque<Query>,
    /// Lane 3b: background capability discovery scans.
    scans: VecDeque<(usize, Query)>,
    waiting: Option<Waiting>,
    pending: Option<Pending>,
    next_op_id: u64,
    keys: Vec<[u8; 4]>,
    cycles: [Option<u32>; 2],
    events: Vec<u8>,
    seq: u8,
    last_refresh: u64,
    first: bool,
    fatal: Option<&'static str>,
    stop: Option<(u64, &'static str)>,
    wear_seen: Option<u64>,
    fast_part: [bool; 3],
    readings: Vec<PowerReading>,
    wait_for_push: Option<u64>,
    wait_for_push_started: u64,
    priority_supported: bool,
    priority_mac: Option<[u8; 6]>,
    tz_offset: i32,
    posture_step: u8,
    posture_support: PostureSupport,
    golden_scan_id: u32,
    golden_write: Option<golden::ProfileWrite>,
    tone: Option<tones::Transfer>,
    pending_golden: Option<golden::PendingGolden>,
    focus_trigger_seq: u32,
    last_focus_trigger_ms: Option<u64>,
    camera_update: Option<bool>,
    camera_ready: bool,
    last_shutter_ms: Option<u64>,
    battery_reads: Option<std::slice::Iter<'static, battery::History>>,
    info_reads: Option<VecDeque<Query>>,
    spatial_v2_rejected: bool,
    reload_pending: bool,
}
impl Oplus {
    pub fn new(name: &str) -> Self {
        Self::with_probe(name, Probe::default())
    }
    pub fn with_probe(name: &str, probe: Probe) -> Self {
        Self::with_probe_and_tz(name, probe, 0)
    }
    pub fn with_probe_and_tz(name: &str, probe: Probe, tz_offset: i32) -> Self {
        Self {
            name: name.into(),
            profile: None,
            probe,
            bitmap: vec![],
            stream: Default::default(),
            fast: Default::default(),
            state: Device {
                model: name.to_owned(),
                ..Default::default()
            },
            urgent_frames: VecDeque::new(),
            urgent_stops: VecDeque::new(),
            tx_queue: VecDeque::new(),
            pending_changes: VecDeque::new(),
            normal_reads: VecDeque::from([query(0x100)]),
            low_reads: VecDeque::new(),
            scans: VecDeque::new(),
            waiting: None,
            pending: None,
            next_op_id: 1,
            keys: vec![],
            cycles: [None; 2],
            events: vec![],
            seq: 0,
            last_refresh: 0,
            first: true,
            fatal: None,
            stop: None,
            wear_seen: None,
            fast_part: [false; 3],
            readings: vec![],
            wait_for_push: None,
            wait_for_push_started: 0,
            priority_supported: false,
            priority_mac: None,
            tz_offset,
            posture_step: 2,
            posture_support: PostureSupport::Unknown,
            golden_scan_id: 0,
            golden_write: None,
            tone: None,
            pending_golden: None,
            focus_trigger_seq: 0,
            last_focus_trigger_ms: None,
            camera_update: None,
            camera_ready: false,
            last_shutter_ms: None,
            battery_reads: None,
            info_reads: None,
            spatial_v2_rejected: false,
            reload_pending: false,
        }
    }
    pub(super) fn emit_focus_trigger(
        &mut self,
        kind: &'static str,
        side: u8,
        action: u8,
        now: u64,
    ) {
        // Either the gesture or its notification can arrive first. For
        // offline Zen, refresh the earbud switch without starting phone audio.
        let manual_phone_binding = self.probe.enabled.contains("phoneLinkGestures")
            && self.keys.iter().any(|row| row[1] == 1 && row[3] == 18);
        if self.has("offlineZen") && !manual_phone_binding {
            self.refresh_offline_zen();
            return;
        }
        // Never discard an explicit stop just because a toggle preceded it.
        if self
            .last_focus_trigger_ms
            .is_some_and(|at| now.saturating_sub(at) < 800)
            && self
                .state
                .focus_trigger
                .as_ref()
                .is_some_and(|last| last.kind == kind)
        {
            return;
        }
        self.focus_trigger_seq = self.focus_trigger_seq.wrapping_add(1).max(1);
        self.last_focus_trigger_ms = Some(now);
        self.state.focus_trigger = Some(FocusTrigger {
            seq: self.focus_trigger_seq,
            kind,
            side,
            action,
        });
    }
    pub(super) fn confirm_posture(&mut self) {
        if !self.can_posture() {
            return;
        }
        let first = self.posture_support != PostureSupport::Confirmed;
        self.posture_support = PostureSupport::Confirmed;
        self.state.posture.get_or_insert_with(PostureState::default);
        if !self.state.controls.contains_key("postureCalibrate") {
            self.state.control("postureCalibrate", 0, vec![0, 1]);
        }
        if !self.state.controls.contains_key("postureDetect") {
            self.state.control("postureDetect", 0, (0..=6).collect());
        }
        if first {
            // Optional earbud-tone reminder switch (V2 / X4); isolated so V1 ignores cleanly.
            self.enqueue_low(Query {
                cmd: 0x10d,
                data: vec![1, 0x3c],
                log: false,
            });
            if self
                .state
                .posture
                .as_ref()
                .is_some_and(|p| p.calibrated.is_none())
            {
                self.enqueue_low(query(0x129));
            }
            self.enqueue_low(Query {
                cmd: 0x126,
                data: discovery::posture_window_since(0).to_vec(),
                log: false,
            });
        }
    }
    pub(super) fn bit(&self, n: usize) -> bool {
        self.bitmap
            .get(n / 8)
            .is_some_and(|v| v & (1 << (n % 8)) != 0)
    }
    pub(super) fn reload_whitelist(&mut self, now: u64) {
        if self.state.product.is_empty() {
            return;
        }
        self.reload_pending = true;
        // Finish writes/readbacks and retain the old task controls until their
        // stop has completed. Never reinterpret an in-flight reply with new rules.
        if self.tone.is_some()
            || self.golden_write.is_some()
            || self.pending_golden.is_some()
            || self.waiting.is_some()
            || self.pending.is_some()
            || self.stop.is_some()
            || !self.urgent_frames.is_empty()
            || !self.urgent_stops.is_empty()
            || !self.tx_queue.is_empty()
            || !self.pending_changes.is_empty()
        {
            return;
        }
        self.reload_pending = false;
        let next = catalog::resolve(&self.state.product, &self.name);
        let changed = self.profile.as_deref() != next.as_deref();
        self.profile = next;
        if !changed {
            return;
        }
        self.state.verified = self.profile.is_some();
        self.state.model = self
            .profile
            .as_ref()
            .map_or_else(|| self.name.clone(), |m| m.name.clone());
        self.state.controls_ready = false;
        self.state.initial_reads_complete = false;
        self.state.refreshing = false;
        self.state.controls.clear();
        self.state.tone_name = None;
        self.state.tap_default = None;
        self.state.eq_modes.clear();
        self.state.bands.clear();
        self.state.curves.clear();
        self.state.hearing = None;
        self.state.golden = None;
        self.state.zen_file = None;
        self.state.posture = None;
        self.state.peers.clear();
        self.state.find_phone = false;
        self.state.raw_gestures.clear();
        self.state.discovery = None;
        self.state.supported_events.clear();
        self.keys.clear();
        self.cycles = [None, None];
        self.priority_supported = false;
        self.priority_mac = None;
        self.posture_support = PostureSupport::Unknown;
        self.spatial_v2_rejected = false;
        self.sync_feature_sources();
        self.events.clear();
        self.normal_reads.clear();
        self.low_reads.clear();
        self.scans.clear();
        // Rebuild task support and subscriptions as well as ordinary settings.
        // Battery, firmware, packet sequencing and operation outcomes survive.
        self.enqueue_normal(query(0x200));
        self.refresh_normal(now);
    }
    pub(super) fn has(&self, name: &str) -> bool {
        self.profile.as_deref().is_some_and(|p| p.has(name))
    }
    pub(super) fn can_boost(&self) -> bool {
        self.has("bass") || self.probe.enabled.contains("bass")
    }
    pub(super) fn can_bands(&self) -> bool {
        self.has("bands") || self.probe.enabled.contains("bass")
    }
    pub(super) fn can_personal(&self) -> bool {
        self.has("personal") || self.probe.enabled.contains("personalized")
    }
    pub(super) fn can_golden(&self) -> bool {
        self.switch_enabled(11, "golden")
    }
    pub(super) fn can_custom_eq(&self) -> bool {
        self.bit(34) && (self.has("eq6") || self.has("eq10") || self.probe.enabled.contains("eq"))
    }
    pub(super) fn can_host(&self) -> bool {
        self.bit(59) && (self.has("host") || self.probe.enabled.contains("host"))
    }
    pub(super) fn can_manage_peers(&self) -> bool {
        self.can_host() && (self.has("host") || self.priority_supported)
    }
    pub(super) fn can_spatial(&self) -> bool {
        self.bit(47)
            && ((self.bit(43) && self.has("spatial")) || self.probe.enabled.contains("spatial"))
    }
    pub(super) fn can_game_sound(&self) -> bool {
        self.bit(49)
            && self
                .profile
                .as_deref()
                .is_some_and(|p| !p.game_sound_types.is_empty())
    }
    pub(super) fn can_posture(&self) -> bool {
        self.profile.is_some()
            && self.bit(40)
            && (self.has("posture") || self.probe.enabled.contains("posture"))
    }
    fn fallback_spatial(&mut self) {
        if self.probe.enabled.contains("spatial")
            && !self.spatial_v2_rejected
            && !self.state.controls.contains_key("spatial")
        {
            self.spatial_v2_rejected = true;
            if self.bit(7) {
                self.enqueue_low(Query {
                    cmd: 0x10d,
                    data: vec![1, 27],
                    log: false,
                });
            }
        }
    }
    pub(super) fn sync_feature_sources(&mut self) {
        self.state.default_features.clear();
        self.state.override_features.clear();
        self.state.voice_conversation_mutex = self.has("voiceConversationMutex");
        self.state.prompt_volume_percent = self.has("promptVolumePercent");
        self.state.has_anc_modes = self.profile.as_ref().map(|p| !p.modes.is_empty());
        self.state.custom_eq_max = self.profile.as_ref().and_then(|p| p.extras.eq_limit);
        self.state.voice_command_items.clear();
        self.state.game_packages.clear();
        let Some(p) = self.profile.as_deref() else {
            return;
        };
        self.state
            .voice_command_items
            .clone_from(&p.extras.voice_commands);
        self.state.game_packages.clone_from(&p.extras.games);
        let mut defaults = BTreeSet::new();
        let mut overrides = BTreeSet::new();
        let mut record = |key: &str, is_override: bool| {
            if is_override {
                overrides.insert(key.to_owned());
            } else {
                defaults.insert(key.to_owned());
            }
        };
        for &(id, key) in parse::SWITCHES {
            if matches!(id, 34 | 35 | 36 | 60 | 29 | 12) {
                continue;
            }
            if self.native_switch(id) {
                record(key, p.l3_switches.contains(&id));
            }
        }
        if p.has("bass") || p.has("bands") || p.switches.contains(&29) {
            let l12 = (p.has("bass") && !p.l3_traits.iter().any(|t| t == "bass"))
                || (p.has("bands") && !p.l3_traits.iter().any(|t| t == "bands"))
                || (p.switches.contains(&29) && !p.l3_switches.contains(&29));
            record("bass", !l12);
        }
        if p.has("personal") || p.switches.contains(&12) {
            let l12 = (p.has("personal") && !p.l3_traits.iter().any(|t| t == "personal"))
                || (p.switches.contains(&12) && !p.l3_switches.contains(&12));
            record("personalized", !l12);
        }
        if p.has("eq6") || p.has("eq10") {
            let l3 = p.l3_traits.iter().any(|t| t == "eq6" || t == "eq10");
            record("eq", l3);
        }
        if p.has("spatial") && self.bit(43) {
            let l3 = p.l3_traits.iter().any(|t| t == "spatial");
            record("spatial", l3);
        }
        if p.has("host") {
            let l3 = p.l3_traits.iter().any(|t| t == "host");
            record("host", l3);
        }
        if p.has("posture") {
            let l3 = p.l3_traits.iter().any(|t| t == "posture");
            record("posture", l3);
        }
        if self.per_ear_cycle() {
            record("cycleRight", false);
        }
        if self.has_hold_volume() && !p.l3_switches.contains(&53) {
            record("holdVolume", false);
        }
        if p.has("whiteNoise") {
            record("white", p.l3_traits.iter().any(|t| t == "whiteNoise"));
        }
        self.state.default_features = defaults.into_iter().collect();
        self.state.override_features = overrides.into_iter().collect();
    }
    fn core_reads(&self) -> Vec<Query> {
        // Battery opens the dashboard. Request the mode and switch values immediately
        // afterwards so the app can use them while unrelated settings are in flight.
        let mut v = vec![query(0x106)];
        if let Some(p) = self.profile.as_deref() {
            if self.bit(8) && !p.modes.is_empty() {
                v.push(query(0x10c));
            }
            if !p.switches.is_empty() || self.has_hold_volume() || self.native_switch(13) {
                let mut data = vec![0];
                data.extend(
                    p.switches
                        .iter()
                        .copied()
                        .filter(|&id| id != 25 || self.native_switch(id)),
                );
                if self.has_hold_volume() && !p.switches.contains(&53) {
                    data.push(53);
                }
                if self.native_switch(13) && !p.switches.contains(&13) {
                    data.push(13);
                }
                if data.len() > 1 {
                    data[0] = (data.len() - 1) as u8;
                    v.push(Query {
                        cmd: 0x10d,
                        data,
                        log: false,
                    })
                }
            }
            if self.bit(47) && self.can_spatial() {
                v.push(query(0x12a));
            }
            if self.bit(17) {
                v.push(query(0x114));
            }
            if self.bit(37) {
                v.push(query(0x123));
            }
        }
        v.push(query(0x10b));
        if self.bit(4) {
            v.push(query(0x109));
        }
        if self.bit(0) {
            v.push(query(0x105));
        }
        let Some(p) = self.profile.as_deref() else {
            return v;
        };
        if self.bit(10) && !p.eq.is_empty() {
            v.push(query(0x10f));
        }
        if (!self.bit(47) || self.spatial_v2_rejected)
            && self.bit(7)
            && self.probe.enabled.contains("spatial")
        {
            v.push(Query {
                cmd: 0x10d,
                data: vec![1, 27],
                log: false,
            });
        }
        v
    }
    fn deferred_reads(&self) -> Vec<Query> {
        let Some(p) = self.profile.as_deref() else {
            return Vec::new();
        };
        let mut v = Vec::new();
        if self.bit(29) {
            v.push(query(0x112));
        }
        if self.bit(8) && self.has_cycle() {
            v.push(self.cycle_read(false));
            if self.per_ear_cycle() {
                v.push(self.cycle_read(true));
            }
        }
        for (bit, cmd, allow) in [
            (3, 0x108, !p.has("legacy")),
            (57, 0x130, true),
            (61, 0x133, p.has("tapLevelSetting")),
            (66, 0x134, p.has("headMotion")),
            (36, 0x11d, true),
            (33, 0x121, true),
            (21, 0x119, p.has("offlineZen")),
            (38, 0x124, self.can_boost()),
            (54, 0x12c, self.can_bands()),
            (34, 0x122, p.has("eq6") || p.has("eq10")),
            (19, 0x115, self.can_golden()),
            (30, 0x11e, self.can_golden() && self.bit(19)),
            (49, 0x12b, self.can_game_sound()),
            (26, 0x11a, self.can_personal()),
        ] {
            if allow && self.bit(bit) {
                v.push(query(cmd))
            }
        }
        if self.bit(59) && p.has("host") {
            v.push(Query {
                cmd: 0x132,
                data: vec![2],
                log: false,
            });
        }
        v.extend(
            self.extension_reads(|key| self.probe.enabled.contains(key))
                .into_iter()
                .filter(|(_, _, read_only, _)| !read_only)
                .map(|(_, _, _, q)| q),
        );
        // Probe posture in the background so slow/unsupported replies never block initial dashboard readiness.
        if self.can_posture() {
            match self.posture_support {
                PostureSupport::Unknown => {
                    v.push(Query {
                        cmd: 0x10d,
                        data: vec![3, 0x22, 0x23, 0x24],
                        log: false,
                    });
                    v.push(query(0x129));
                }
                PostureSupport::Confirmed => {
                    v.push(Query {
                        cmd: 0x10d,
                        data: vec![3, 0x22, 0x23, 0x24],
                        log: false,
                    });
                    v.push(Query {
                        cmd: 0x10d,
                        data: vec![1, 0x3c],
                        log: false,
                    });
                    v.push(query(0x129));
                    v.push(Query {
                        cmd: 0x126,
                        data: discovery::posture_window_since(0).to_vec(),
                        log: false,
                    });
                }
                PostureSupport::Unsupported => {}
            }
        }
        v
    }
    fn reads(&self) -> Vec<Query> {
        let mut v = self.core_reads();
        v.extend(self.deferred_reads());
        v
    }
    fn alloc_op_id(&mut self, requested: u64) -> u64 {
        if requested != 0 && requested >= self.next_op_id {
            self.next_op_id = requested.saturating_add(1);
            requested
        } else {
            let id = self.next_op_id;
            self.next_op_id = self.next_op_id.saturating_add(1);
            id
        }
    }
    fn enqueue_urgent(&mut self, q: Query) {
        if !self
            .urgent_frames
            .iter()
            .any(|r| r.cmd == q.cmd && r.data == q.data)
        {
            self.urgent_frames.push_back(q);
        }
    }
    fn enqueue_normal(&mut self, q: Query) {
        self.low_reads
            .retain(|r| !(r.cmd == q.cmd && r.data == q.data));
        if !self
            .normal_reads
            .iter()
            .any(|r| r.cmd == q.cmd && r.data == q.data)
        {
            self.normal_reads.push_back(q);
        }
    }
    fn enqueue_low(&mut self, q: Query) {
        if self
            .normal_reads
            .iter()
            .any(|r| r.cmd == q.cmd && r.data == q.data)
            || self
                .low_reads
                .iter()
                .any(|r| r.cmd == q.cmd && r.data == q.data)
        {
            return;
        }
        self.low_reads.push_back(q);
    }
    fn refresh_normal(&mut self, now: u64) {
        if self.state.product.is_empty() {
            return;
        }
        self.last_refresh = now;
        for q in self.core_reads() {
            self.enqueue_normal(q);
        }
        for q in self.deferred_reads() {
            self.enqueue_low(q);
        }
    }
    fn refresh_low(&mut self, now: u64) {
        if self.state.product.is_empty() {
            return;
        }
        self.last_refresh = now;
        for q in self.reads() {
            self.enqueue_low(q);
        }
    }
    fn outcome_status(reason: &str) -> &'static str {
        match reason {
            "confirmed" => "confirmed",
            "accepted" | "testing" | "postureCalibrating" | "postureDetecting" | "fitDone"
            | "calibrated" | "postureCalibrated" => "accepted",
            "cancelled" => "cancelled",
            _ => "failed",
        }
    }
    fn record_outcome(
        &mut self,
        id: u64,
        key: String,
        value: i32,
        status: &'static str,
        reason: &str,
        conflict_task: Option<&'static str>,
    ) {
        const MAX_OUTCOMES: usize = 16;
        let outcome = OpOutcome {
            id,
            key,
            value,
            status,
            reason: reason.to_owned(),
            conflict_task: conflict_task.map(str::to_owned),
        };
        if self.state.op_outcomes.len() >= MAX_OUTCOMES {
            let overflow = self.state.op_outcomes.len() + 1 - MAX_OUTCOMES;
            self.state.op_outcomes.drain(..overflow);
        }
        self.state.op_outcomes.push(outcome.clone());
        self.state.last_op = Some(outcome);
    }
    fn record_failure(&mut self, id: u64, key: String, value: i32, err: controls::OpError) {
        self.state.result = err.reason.to_owned();
        self.record_outcome(id, key, value, "failed", err.reason, err.conflict_task);
    }
    fn finish(&mut self, reason: &str) {
        self.wait_for_push = None;
        self.state.result = reason.to_owned();
        if let Some(p) = self.pending.take() {
            if p.change.key == "earbudCodec" && self.bit(7) && self.native_switch(24) {
                self.enqueue_low(Query {
                    cmd: 0x10d,
                    data: vec![1, 24],
                    log: false,
                });
            }
            if p.change.key.starts_with("gesture.")
                || matches!(p.change.key.as_str(), "cycle" | "cycleRight")
            {
                self.state.gesture_result_id += 1;
            }
            self.record_outcome(
                p.id,
                p.change.key,
                p.change.value,
                Self::outcome_status(reason),
                reason,
                None,
            );
        }
    }
    fn cancel_wear_check(&mut self) {
        if self.pending.as_ref().is_some_and(|p| p.read.cmd == 0x109) {
            // A queued read may be behind an in-flight packet. An in-flight read can
            // finish normally, but no longer has permission to start a task.
            if self.tx_queue.front().is_some_and(|q| q.cmd == 0x109) {
                self.tx_queue.pop_front();
            }
            if let Some(p) = self.pending.take() {
                self.wait_for_push = None;
                self.state.result = "accepted".to_owned();
                self.record_outcome(
                    p.id,
                    p.change.key,
                    p.change.value,
                    "cancelled",
                    "cancelled",
                    None,
                );
            }
        }
    }
    fn sync_op_state(&mut self) {
        self.state.active_task = self
            .stop
            .map(|(_, task)| task.to_owned())
            .or_else(|| {
                self.pending_golden
                    .as_ref()
                    .map(|pg| pg.task_name().to_owned())
            })
            .or_else(|| self.golden_write.as_ref().map(|_| "goldenApply".to_owned()));
        let mut ops = Vec::with_capacity(
            usize::from(self.pending.is_some())
                + self.urgent_stops.len()
                + self.pending_changes.len(),
        );
        if let Some(p) = &self.pending {
            ops.push(PendingOp {
                id: p.id,
                key: p.change.key.clone(),
                value: p.change.value,
                stage: p.stage,
            });
        }
        for u in &self.urgent_stops {
            ops.push(PendingOp {
                id: u.id,
                key: u.change.key.clone(),
                value: u.change.value,
                stage: "queued",
            });
        }
        for q in &self.pending_changes {
            ops.push(PendingOp {
                id: q.id,
                key: q.change.key.clone(),
                value: q.change.value,
                stage: "queued",
            });
        }
        self.state.busy = ops.first().map(|op| op.key.clone());
        self.state.pending_ops = ops;
    }
    fn matches_target(&self) -> bool {
        let Some(p) = self.pending.as_ref() else {
            return false;
        };
        if let Some(addr) = p.removed_peer {
            return !self.state.peers.iter().any(|peer| peer.address == addr);
        }
        if let Some(expect) = &p.expected_curve {
            return match expect {
                CurveExpect::Saved { name, gains } => {
                    p.change.value >= 0
                        && self.state.curves.iter().any(|r| {
                            r.id == p.change.value as u8 && r.name == *name && r.gains == *gains
                        })
                }
                CurveExpect::Deleted {
                    name,
                    gains,
                    before_count,
                    before_matching,
                } => {
                    let after_matching = self
                        .state
                        .curves
                        .iter()
                        .filter(|r| r.name == *name && r.gains == *gains)
                        .count();
                    self.state.curves.len() + 1 == *before_count
                        && after_matching < *before_matching
                }
            };
        }
        let key = &p.change.key;
        if key.starts_with("peer.") {
            if let Some(addr) = p.target_peer {
                return self
                    .state
                    .peers
                    .iter()
                    .find(|peer| peer.address == addr)
                    .is_some_and(|peer| i32::from(peer.connected) == p.change.value);
            }
        }
        if key == "priority" {
            return if p.change.value == -1 {
                self.priority_mac.is_none()
            } else if let Some(addr) = p.target_peer {
                self.priority_mac == Some(addr)
            } else {
                self.state.value(key) == Some(p.change.value)
            };
        }
        // A selection can change while the write is in flight. Compare the
        // original protocol tuple, even if its row is no longer displayed.
        if key.starts_with("gesture.") {
            return self
                .keys
                .iter()
                .any(|r| gestures::key(r) == *key && i32::from(r[3]) == p.change.value);
        }
        let Some(v) = self.state.value(key) else {
            return false;
        };
        // Group commands may restore a variant. Explicit choices must match.
        v == p.change.value
            || (p.recall_transparency && v == 6)
            || (key == "anc" && matches!((p.change.value, v), (5, 3 | 4 | 7 | 8) | (10, 11..=13)))
    }
    fn stop_command(&self, key: &str) -> Query {
        match key {
            "ring" => Query {
                cmd: 0x400,
                data: vec![0],
                log: false,
            },
            "fit" => Query {
                cmd: 0x405,
                data: vec![0],
                log: false,
            },
            "postureCalibrate" => Query {
                cmd: 0x40d,
                data: vec![6, 0],
                log: false,
            },
            "postureDetect" => Query {
                cmd: 0x421,
                data: vec![0, self.posture_step.clamp(1, 6)],
                log: false,
            },
            "goldenScan" => {
                let mut data = vec![4, 0];
                data.extend(self.golden_scan_id.to_be_bytes());
                Query {
                    cmd: 0x40d,
                    data,
                    log: false,
                }
            }
            "goldenTest" => Query {
                cmd: 0x40d,
                data: vec![2, 0],
                log: false,
            },
            _ => Query {
                cmd: 0x412,
                data: vec![if key == "personal" { 3 } else { 0 }],
                log: false,
            },
        }
    }
    fn enqueue_task_stop(&mut self, key: &str) {
        self.enqueue_urgent(self.stop_command(key));
        // During an unconfirmed direction change, either the requested step
        // or the last acknowledged one may still be active on the earbuds.
        if key == "postureDetect" {
            if let Some(prev) = self
                .state
                .posture
                .as_ref()
                .and_then(|p| p.active_step)
                .filter(|&s| s != self.posture_step)
            {
                self.enqueue_urgent(Query {
                    cmd: 0x421,
                    data: vec![0, prev],
                    log: false,
                });
            }
        }
    }
    fn expire(&mut self, now: u64) {
        if self.waiting.as_ref().is_some_and(|w| w.deadline <= now) {
            let waiting = self.waiting.take().unwrap();
            let cmd = waiting.q.cmd;
            if waiting.tone_write {
                self.stop_tone("timeout");
                return;
            }
            if cmd == 0x105 {
                self.state.firmware_checked = true;
            }
            if cmd == 0x119 && waiting.discovery.is_none() {
                self.state.zen_file = None;
            }
            if cmd == 0x12a && waiting.discovery.is_none() && !waiting.q.log {
                self.fallback_spatial();
            }
            if cmd == 0x129
                && waiting.discovery.is_none()
                && !waiting.q.log
                && self.posture_support == PostureSupport::Unknown
            {
                // Firmware declared Bit 40 but does not answer posture queries.
                self.posture_support = PostureSupport::Unsupported;
            }
            if matches!(cmd, 0x100 | 0x103) {
                self.fatal = Some("handshake")
            }
            if waiting.golden_write {
                self.golden_reply(&waiting.q, None, now);
            } else if let Some(scan) = waiting.discovery {
                self.complete_scan(scan, &waiting.q, None, now);
            } else if waiting.q.log {
                self.log_protocol(now, cmd, None, &waiting.q.data, &[]);
            } else if self.golden_failure(&waiting.q, None) {
                // The pending tone and its test have been stopped together.
            } else if cmd == 0x109 && self.pending_golden.is_some() {
                self.golden_wear_failed();
            } else if cmd == 0x109 && self.pending.is_some() {
                self.finish("timeout");
            } else if self.pending.is_some() {
                if matches!(cmd, 0x400 | 0x405 | 0x40d | 0x412 | 0x421) {
                    self.stop = self.stop.map(|(_, key)| (now, key));
                }
                if self.pending.as_ref().is_some_and(|p| p.pushed) && self.matches_target() {
                    self.finish("confirmed")
                } else {
                    self.finish("timeout");
                    self.refresh_low(now);
                }
            }
        }
        self.expire_task(now);
    }

    fn expire_task(&mut self, now: u64) {
        if let Some((deadline, key)) = self.stop {
            if now >= deadline {
                if matches!(key, "goldenScan" | "goldenTest") {
                    self.cancel_golden();
                    self.state.result = "timeout".into();
                    return;
                }
                self.cancel_wear_check();
                // A stop already on the wire has its own timeout and retry.
                if let Some(waiting) = &self.waiting {
                    if self
                        .pending
                        .as_ref()
                        .is_some_and(|p| p.change.key == key && p.change.value == 0)
                    {
                        self.stop = Some((waiting.deadline, key));
                        return;
                    }
                }
                self.stop = None;
                self.urgent_stops.retain(|u| u.change.key != key);
                self.enqueue_task_stop(key);
                if let Some(c) = self.state.controls.get_mut(key) {
                    c.value = 0;
                }
                if key == "postureCalibrate" {
                    if let Some(posture) = self.state.posture.as_mut() {
                        posture.calibrating = false;
                    }
                    if self.state.result == "postureCalibrating" {
                        self.state.result = "timeout".into();
                    }
                } else if key == "postureDetect" {
                    if let Some(posture) = self.state.posture.as_mut() {
                        posture.set_active_step(None);
                    }
                    if self.state.result == "postureDetecting" {
                        self.state.result = "accepted".into();
                    }
                } else if key != "ring" && self.state.result == "testing" {
                    self.state.result = "timeout".into()
                }
            }
        }
    }
    fn stop_task(&mut self, stop: QueuedChange, now: u64) {
        let key = stop.change.key.clone();
        if self.stop.is_none_or(|(_, task)| task != key) {
            return;
        }
        if self.pending.as_ref().is_some_and(|p| p.change.key == key) {
            // Never send an unsent task start after its window was closed.
            let cmd = self.stop_command(&key).cmd;
            self.tx_queue.retain(|q| q.cmd != cmd);
            self.finish("accepted");
        }
        let Some(value) = self.state.value(&key).filter(|&v| v > 0) else {
            self.stop = None;
            return;
        };
        if key == "postureDetect" {
            // A cancelled direction change must stop the previous step.
            self.posture_step = value as u8;
        }
        let id = stop.id;
        let value = stop.change.value;
        if let Err(err) = self.start_change(stop, now) {
            self.record_failure(id, key, value, err);
        }
    }
    fn effective_wait_push_deadline(&self, now: u64) -> Option<u64> {
        self.wait_for_push.map(|until| {
            if !self.urgent_frames.is_empty() || !self.urgent_stops.is_empty() {
                now
            } else if !self.pending_changes.is_empty() {
                until.min(self.wait_for_push_started.saturating_add(250))
            } else {
                until
            }
        })
    }
    fn send_wire(
        &mut self,
        q: Query,
        discovery: Option<discovery::InFlight>,
        now: u64,
        out: &mut Batch,
    ) {
        self.seq = self.seq % 0xbf + 1;
        let seq = match q.cmd {
            0x106 => 0xf0,
            0x109 => 0xf2,
            _ => self.seq,
        };
        if let (0x302, Some(tone)) = (q.cmd, &self.tone) {
            wire::resource_data(seq, &q.data, tone.mtu, &mut out.frames);
        } else {
            out.frames.push(wire::encode(q.cmd, seq, &q.data));
        }
        let wait = match q.cmd {
            0x100 | 0x103 => 4500,
            _ if self.pending.is_some() => 3000,
            _ => 1400,
        };
        self.waiting = Some(Waiting {
            tone_write: false,
            golden_write: false,
            info_read: false,
            q,
            seq,
            deadline: now + wait,
            discovery,
        });
    }
    fn pump(&mut self, now: u64, out: &mut Batch) {
        if let Some(effective_until) = self.effective_wait_push_deadline(now) {
            if now < effective_until {
                return;
            }
            self.wait_for_push = None;
            if let Some(p) = self.pending.as_mut() {
                p.stage = "verifying";
                self.tx_queue.push_front(p.read.clone());
            }
        }
        if self.waiting.is_some() || self.fatal.is_some() {
            return;
        }
        // Lane 0a: immediate protocol failsafe stops.
        if let Some(q) = self.urgent_frames.pop_front() {
            self.send_wire(q, None, now, out);
            return;
        }
        // Lane 1a: active user transaction's write or confirmation readback.
        if self.tone.is_some() {
            self.pump_tone(now, out);
            return;
        }
        if let Some(q) = self.tx_queue.pop_front() {
            self.send_wire(q, None, now, out);
            return;
        }
        // Keep profile writes and their verification reads together.
        if let Some(q) = self
            .golden_write
            .as_mut()
            .and_then(|w| w.frames.pop_front())
        {
            self.send_wire(q, None, now, out);
            self.waiting.as_mut().unwrap().golden_write = true;
            return;
        }
        // Lane 0b: urgent user task stops.
        while self.pending.is_none() {
            let Some(stop) = self.urgent_stops.pop_front() else {
                break;
            };
            self.stop_task(stop, now);
            if let Some(q) = self.tx_queue.pop_front() {
                self.send_wire(q, None, now, out);
                return;
            }
        }
        // Lane 1b: queued user operations preempt ordinary/background reads.
        while self.pending.is_none() {
            let Some(next) = self.pending_changes.pop_front() else {
                break;
            };
            let id = next.id;
            let key = next.change.key.clone();
            let value = next.change.value;
            match self.start_change(next, now) {
                Ok(()) => {
                    if let Some(q) = self.tx_queue.pop_front() {
                        self.send_wire(q, None, now, out);
                        return;
                    }
                }
                Err(err) => {
                    self.record_failure(id, key, value, err);
                }
            }
        }
        // Keep the wire free for a finder stop. A read starting just before
        // the deadline could otherwise delay the stop until its own timeout.
        if self.stop.is_some_and(|(_, key)| key == "ring") {
            return;
        }
        // Camera availability is transient. Only send the most recent value,
        // never interrupt a control write, its readback or an urgent stop.
        if let Some(ready) = self.camera_update.take() {
            if !ready || self.camera_enabled() {
                self.send_wire(Self::camera_status(ready), None, now, out);
                return;
            }
        }
        // Lane 2: bootstrap, manual refresh, SyncPosture, and explicit probes.
        if self.reload_pending {
            self.reload_whitelist(now);
        }
        if let Some(q) = self.normal_reads.pop_front() {
            self.send_wire(q, None, now, out);
            return;
        }
        // Finish the initial settings read before starting background probes.
        // Ordinary writes, manual refreshes and periodic polls must not reset controls_ready.
        if self.state.ready && self.pending.is_none() && self.urgent_frames.is_empty() {
            self.state.controls_ready = true;
            self.state.refreshing = false;
        }
        // Lane 3a: deferred settings, periodic polls, push auto-reads and recovery reads.
        if let Some(q) = self.low_reads.pop_front() {
            self.send_wire(q, None, now, out);
            return;
        }
        // Only replace the offline control inventory after the last deferred reply or timeout.
        if self.state.controls_ready {
            self.state.initial_reads_complete = true;
        }
        // Only the battery and device detail pages request these. Keep bootstrap, live
        // readings, time-sensitive tasks and control writes ahead of them.
        if self.state.verified
            && self.state.controls_ready
            && self.stop.is_none()
            && self.pending.is_none()
            && self.pending_golden.is_none()
        {
            if let Some(history) = self.battery_reads.as_mut().and_then(Iterator::next) {
                self.send_wire(history.query(), None, now, out);
                return;
            }
            if let Some(q) = self.info_reads.as_mut().and_then(VecDeque::pop_front) {
                self.send_wire(q, None, now, out);
                if let Some(w) = &mut self.waiting {
                    w.info_read = true;
                }
                return;
            }
        }
        // Lane 3b: background capability discovery scans.
        if let Some((q, scan)) = self.next_scan(now) {
            self.send_wire(q, Some(scan), now, out);
        }
    }
    fn response(&mut self, p: Packet, now: u64) {
        let Some(w) = &self.waiting else { return };
        // A handful of early realme firmwares number their replies independently.
        // Relax matching only for a known legacy label during bootstrap and a
        // verified legacy product thereafter. A different command never matches.
        let relaxed = !w.tone_write
            && !matches!(w.q.cmd, battery::CMD | info::IDENTITY)
            && (self.has("legacy")
                || (matches!(w.q.cmd, 0x100 | 0x103) && catalog::is_legacy_name(&self.name)));
        if p.cmd != (w.q.cmd | 0x8000) || (p.seq != w.seq && !relaxed) {
            return;
        }
        let waiting = self.waiting.take().unwrap();
        let q = waiting.q;
        if waiting.tone_write {
            self.tone_reply(&p.data, now);
            return;
        }
        if matches!(q.cmd, battery::CMD | info::IDENTITY) {
            if waiting.info_read {
                info::apply(&mut self.state.earbud_info, &q, &p.data);
            } else if q.cmd == battery::CMD {
                battery::apply(&mut self.state, &q, &p.data);
            }
            return;
        }
        if q.cmd == 0x40f {
            self.camera_ready = q.data == [0]
                && p.data.first() == Some(&0)
                && self.camera_enabled()
                && self.camera_update != Some(false);
            return;
        }
        if waiting.golden_write {
            self.golden_reply(&q, Some(&p.data), now);
            return;
        }
        if let Some(scan) = waiting.discovery {
            self.complete_scan(scan, &q, Some(&p.data), now);
            return;
        }
        if q.cmd == 0x119 {
            self.state.zen_file = p.data.strip_prefix(&[0]).and_then(ZenFile::parse);
            return;
        }
        if q.log {
            let status = p.data.first().copied();
            let payload = if p.data.len() > 1 { &p.data[1..] } else { &[] };
            self.log_protocol(now, p.cmd, status, &q.data, payload);
            if q.cmd == 0x102 {
                return;
            }
        }
        if q.cmd == 0x105 {
            self.state.firmware_checked = true;
        }
        let status = p.data.first().copied().unwrap_or(0xff);
        let body = if status == 0 {
            if q.cmd == 0x421 {
                // Distinguish a confirmed start with no reports from a missing ACK.
                self.log_protocol(now, p.cmd, Some(status), &q.data, &p.data[1..]);
            }
            &p.data[1..]
        } else if q.cmd == 0x109 && p.data.len() == 1 + 2 * usize::from(status) {
            &p.data
        } else {
            if matches!(q.cmd, 0x100 | 0x103) {
                self.fatal = Some("handshake")
            }
            if q.cmd == 0x129 && self.posture_support == PostureSupport::Unknown {
                self.posture_support = PostureSupport::Unsupported;
            }
            if q.cmd == 0x12a {
                self.fallback_spatial();
            }
            if self.golden_failure(&q, p.data.first().copied()) {
                return;
            }
            if matches!(q.cmd, 0x400 | 0x405 | 0x40d | 0x412 | 0x421) {
                if !p.data.is_empty() {
                    if matches!(q.cmd, 0x40d | 0x421) {
                        // 0x840D/0x8421 use the ACK status byte, independent of
                        // the error codes in 0x050A push subtypes.
                        self.log_protocol(now, p.cmd, Some(status), &q.data, &[]);
                    }
                    if let Some(start) = self
                        .pending
                        .as_ref()
                        .filter(|p| p.change.value > 0 && controls::is_task(&p.change.key))
                    {
                        self.stop = start.previous_stop;
                        if self.stop.is_none() {
                            let key = start.change.key.clone();
                            self.urgent_stops.retain(|u| u.change.key != key);
                        } else if matches!(q.cmd, 0x40d | 0x421) {
                            if let Some(step) =
                                self.state.posture.as_ref().and_then(|p| p.active_step)
                            {
                                self.posture_step = step;
                            }
                        }
                        let reason = if matches!(q.cmd, 0x40d | 0x421) {
                            match status {
                                1 => "unsupported",
                                2 => "condition",
                                8 => "postureMusicErr",
                                9 => "postureCallErr",
                                10 => "postureTwsErr",
                                11 | 14 => "wear",
                                _ => "rejected",
                            }
                        } else {
                            match status {
                                1 => "unsupported",
                                2 => "condition",
                                14 => "wear",
                                _ => "rejected",
                            }
                        };
                        self.finish(reason);
                        return;
                    }
                } else if let Some(start) = self
                    .pending
                    .as_ref()
                    .filter(|p| p.change.value > 0 && controls::is_task(&p.change.key))
                {
                    // An empty-payload ACK cannot prove the earbuds declined
                    // the start command. Trigger an immediate failsafe stop
                    // (matching a lost start ACK) so the headset cannot keep
                    // ringing or running a task unchecked.
                    let task = controls::task_name(&start.change.key);
                    self.stop = None;
                    self.urgent_stops.retain(|u| u.change.key != task);
                    self.enqueue_task_stop(task);
                    if let Some(c) = self.state.controls.get_mut(task) {
                        c.value = 0;
                    }
                    if task == "postureCalibrate" {
                        if let Some(posture) = self.state.posture.as_mut() {
                            posture.calibrating = false;
                        }
                    } else if task == "postureDetect" {
                        if let Some(posture) = self.state.posture.as_mut() {
                            posture.set_active_step(None);
                        }
                    }
                    self.finish("unverified");
                    self.refresh_low(now);
                    return;
                }
            }
            if q.cmd == 0x109 && self.pending_golden.is_some() {
                self.golden_wear_failed();
                return;
            }
            if self.pending.is_some() {
                self.finish(match status {
                    _ if q.cmd == 0x108
                        || (q.cmd == 0x10c && q.data.first() == Some(&2))
                        || p.data.is_empty() =>
                    {
                        "unverified"
                    }
                    14 => "wear",
                    _ if q.cmd == 0x401 || (q.cmd == 0x404 && q.data.first() == Some(&2)) => {
                        "rejected"
                    }
                    1 => "unsupported",
                    2 => "condition",
                    _ => "rejected",
                });
                self.refresh_low(now);
            }
            return;
        };
        match q.cmd {
            0x100 if !body.is_empty() => {
                self.bitmap = body.to_vec();
                self.state.capabilities = (0..self.bitmap.len() * 8)
                    .filter(|&n| self.bit(n))
                    .map(|n| n as u16)
                    .collect();
                self.state.firmware_checked = !self.bit(0);
                self.enqueue_normal(query(0x103))
            }
            0x103 if body.len() >= 3 => {
                let id = catalog::product(u32::from_le_bytes([body[0], body[1], body[2], 0]));
                self.profile = catalog::resolve(&id, &self.name);
                self.state.product = id;
                if let Some(m) = self.profile.as_deref() {
                    self.state.verified = true;
                    self.state.model = m.name.clone();
                }
                self.sync_feature_sources();
                self.sync_golden();
                self.enqueue_normal(query(0x200));
                self.refresh_normal(now);
            }
            0x100 | 0x103 => self.fatal = Some("handshake"),
            0x200 => self.subscribe(body),
            0x400..=0x4ff => self.ack(&q, body, now),
            0x109 if self.pending_golden.is_some() => {
                self.wear_seen = None;
                if self.apply(q.cmd, body, now) && self.wear_seen == Some(now) {
                    self.resume_pending_golden(now);
                } else {
                    self.golden_wear_failed();
                }
            }
            0x109 if self.pending.as_ref().is_some_and(|p| p.read.cmd == q.cmd) => {
                let pending = self.pending.take().unwrap();
                let id = pending.id;
                let key = pending.change.key.clone();
                let value = pending.change.value;
                self.wait_for_push = None;
                // Only a complete two-bud response to this read can authorize
                // resuming the same request. Never loop on malformed replies.
                self.wear_seen = None;
                if self.apply(q.cmd, body, now) && self.wear_seen == Some(now) {
                    if let Err(err) = self.start_change(
                        QueuedChange {
                            id,
                            change: pending.change,
                            target_peer: pending.target_peer,
                        },
                        now,
                    ) {
                        self.record_failure(id, key, value, err);
                    }
                } else {
                    self.state.result = "checkWear".into();
                    self.record_outcome(id, key, value, "failed", "checkWear", None);
                }
            }
            _ => {
                let parsed =
                    (q.cmd != 0x10c || body.starts_with(&q.data)) && self.apply(q.cmd, body, now);
                if q.cmd == 0x129 && !parsed && self.posture_support == PostureSupport::Unknown {
                    self.posture_support = PostureSupport::Unsupported;
                }
                if q.cmd == 0x12a && !parsed {
                    self.fallback_spatial();
                }
                if self.pending.as_ref().is_some_and(|v| v.read.cmd == q.cmd) {
                    let matches = self.matches_target();
                    self.finish(if !parsed {
                        "unverified"
                    } else if matches {
                        "confirmed"
                    } else {
                        "mismatch"
                    });
                }
            }
        }
    }
    fn subscribe(&mut self, b: &[u8]) {
        if b.is_empty() || b[0] as usize + 1 != b.len() {
            return;
        }
        self.state.supported_events = b[1..].to_vec();
        let allowed = if self.profile.is_some() {
            &[1, 2, 3, 4, 5, 6, 8, 9, 0x0a, 11, 0x0e, 0xf1, 0xf2, 0xf9][..]
        } else {
            &[1, 2][..]
        };
        self.events = b[1..]
            .iter()
            .copied()
            .filter(|v| allowed.contains(v))
            .collect();
        if self.events.is_empty() {
            return;
        }
        if self.bit(22) {
            let mut data = vec![self.events.len() as u8];
            data.extend(&self.events);
            self.normal_reads.push_front(Query {
                cmd: 0x205,
                data,
                log: false,
            })
        } else {
            for &ev in self.events.iter().rev() {
                self.normal_reads.push_front(Query {
                    cmd: 0x201,
                    data: vec![ev],
                    log: false,
                })
            }
        }
    }
    pub(super) fn log_protocol(
        &mut self,
        now: u64,
        cmd: u16,
        event: Option<u8>,
        request: &[u8],
        data: &[u8],
    ) {
        const MAX_LOG: usize = 40;
        if self.state.protocol_log.len() >= MAX_LOG {
            self.state.protocol_log.remove(0);
        }
        self.state.protocol_log.push(ProtocolEvent {
            at_ms: now,
            cmd,
            event,
            request: discovery::hex(&request[..request.len().min(8)]),
            data: discovery::hex(&data[..data.len().min(64)]),
        });
    }
    fn camera_enabled(&self) -> bool {
        self.state.ready && self.native_switch(13) && self.state.value("camera") == Some(1)
    }
    fn camera_status(ready: bool) -> Query {
        Query {
            cmd: 0x40f,
            data: vec![u8::from(!ready)],
            log: false,
        }
    }
    fn receive(&mut self, p: Packet, now: u64, out: &mut Batch) {
        if matches!(p.cmd, 0x305 | 0x308) && self.tone_indication(&p, now, out) {
            return;
        }
        if p.cmd & 0x8000 != 0 {
            self.response(p, now);
            return;
        }
        let reply = match p.cmd {
            0x500 => {
                let t = std::time::SystemTime::now()
                    .duration_since(std::time::UNIX_EPOCH)
                    .unwrap_or_default()
                    .as_secs() as u32;
                let mut b = vec![0];
                b.extend(t.to_le_bytes());
                if self.has("tz") {
                    b.extend(self.tz_offset.to_le_bytes());
                }
                self.log_protocol(now, p.cmd, None, &p.data, &b[1..]);
                Some(b)
            }
            0x50c => {
                self.log_protocol(now, p.cmd, None, &[], &p.data);
                Some(vec![0, 1, 0])
            }
            0x51c => {
                self.log_protocol(now, p.cmd, None, &[], &p.data);
                Some(vec![0, 0, 0])
            }
            0x51d => {
                self.log_protocol(now, p.cmd, None, &[], &p.data);
                Some(vec![1])
            }
            0x204 if p.data.first() == Some(&0xf2) => {
                self.log_protocol(now, p.cmd, Some(0xf2), &[], &p.data[1..]);
                Some(vec![0, 0xf2])
            }
            _ => None,
        };
        if let Some(data) = reply {
            out.frames.push(wire::encode(p.cmd | 0x8000, p.seq, &data));
            return;
        }
        if self.state.product.is_empty() {
            return;
        }
        if p.cmd == 0x514 && p.data.first() == Some(&1) && self.has("cleanGuide") {
            out.clean_contacts = true;
        }
        if self.camera_enabled() {
            match (p.cmd, p.data.as_slice()) {
                (0x501, _) => out.camera_query = true,
                // The reference app forwards operation requests wholesale.
                // Accept only short camera signals while armed, never finder
                // actions 5/6, unrecognized payloads or a switch notification.
                (0x502, [0 | 1])
                    if self.camera_ready
                        && self
                            .last_shutter_ms
                            .is_none_or(|t| now.saturating_sub(t) >= 500) =>
                {
                    self.last_shutter_ms = Some(now);
                    out.camera_shutter = true;
                }
                _ => {}
            }
        }
        // Only a write awaiting confirmation needs a per-push state copy.
        // Gesture and mode-cycle writes always require their own readback.
        if self.pending.as_ref().is_none_or(|p| {
            p.read.cmd == 0x108 || (p.read.cmd == 0x10c && p.read.data.first() == Some(&2))
        }) {
            self.push(p.cmd, &p.data, now);
            return;
        }
        let before = self.state.clone();
        self.push(p.cmd, &p.data, now);
        if self.state != before && self.matches_target() {
            if self.wait_for_push.is_some() {
                self.finish("confirmed");
                return;
            }
            if let Some(p) = self.pending.as_mut() {
                p.pushed = true;
            }
        }
    }
}
impl Driver for Oplus {
    fn current(&self) -> &Device {
        &self.state
    }
    fn update(&mut self, event: Event, now: u64) -> Batch {
        let mut out = Batch::default();
        let mut old = self.state.clone();
        self.expire(now);
        let mut report_requested = false;
        let mut change_rejected = false;
        match event {
            Event::Poll => {
                if self.state.ready && now.saturating_sub(self.last_refresh) >= 300_000 {
                    self.last_refresh = now;
                    self.enqueue_low(query(0x106));
                    if self.bit(4) {
                        self.enqueue_low(query(0x109))
                    }
                }
            }
            Event::Refresh => {
                self.state.result.clear();
                self.refresh_normal(now);
                if self.state.controls_ready
                    && (!self.normal_reads.is_empty() || self.waiting.is_some())
                {
                    self.state.refreshing = true;
                }
            }
            Event::RefreshWear => {
                // Opening the finder only refreshes wear state. Starting requires confirmation.
                if self.state.ready
                    && self.state.verified
                    && self.bit(4)
                    && self.waiting.as_ref().is_none_or(|w| w.q.cmd != 0x109)
                    && !self.tx_queue.iter().any(|q| q.cmd == 0x109)
                {
                    self.enqueue_normal(query(0x109));
                }
            }
            Event::Configure(probe) => self.configure(probe),
            Event::EarbudBatteryHistory => {
                if self.state.ready && self.state.verified && self.profile.is_some() {
                    self.battery_reads
                        .get_or_insert_with(|| battery::READS.iter());
                }
            }
            Event::EarbudInfo(active) => {
                if !active {
                    self.info_reads = None;
                    self.state.earbud_info = EarbudInfo::default();
                    // Keep the wire slot until ACK or timeout, but ignore any
                    // response from a previous visit if the page reopens.
                    if let Some(w) = &mut self.waiting {
                        w.info_read = false;
                    }
                } else if self.state.ready
                    && self.state.verified
                    && self.profile.is_some()
                    && self.info_reads.is_none()
                {
                    self.info_reads = Some(info::reads(self.bit(68)));
                }
            }
            Event::InstallTone {
                product,
                color,
                id,
                title,
                legacy_sync,
                package,
            } => {
                self.install_tone(&product, color, id, &title, legacy_sync, package);
                report_requested = true;
            }
            Event::CameraReady(ready) => {
                if self.camera_enabled() || (!ready && self.camera_ready) {
                    self.camera_update = Some(ready);
                }
            }
            Event::ReloadWhitelist => self.reload_whitelist(now),
            Event::Discover(keys) => report_requested = self.discover(&keys),
            Event::QueryVendor { oppo } => {
                if self.state.ready && self.profile.is_some() {
                    self.enqueue_normal(logged_query(
                        0x102,
                        if oppo {
                            vec![0x9a, 0x07]
                        } else {
                            vec![0xff, 0xff]
                        },
                    ));
                }
            }
            Event::QueryPosture { history } => {
                if self.state.ready && self.profile.is_some() && self.bit(40) {
                    if history {
                        self.enqueue_normal(logged_query(
                            0x126,
                            discovery::posture_history_window().to_vec(),
                        ));
                    } else {
                        self.enqueue_normal(logged_query(0x10d, vec![3, 0x22, 0x23, 0x24]));
                        self.enqueue_normal(logged_query(0x129, vec![]));
                    }
                }
            }
            Event::SyncPosture { since } => {
                if self.state.ready
                    && self.profile.is_some()
                    && self.can_posture()
                    && self.posture_support == PostureSupport::Confirmed
                {
                    self.enqueue_normal(Query {
                        cmd: 0x10d,
                        data: vec![3, 0x22, 0x23, 0x24],
                        log: false,
                    });
                    self.enqueue_normal(Query {
                        cmd: 0x10d,
                        data: vec![1, 0x3c],
                        log: false,
                    });
                    self.enqueue_normal(query(0x129));
                    self.enqueue_normal(Query {
                        cmd: 0x126,
                        data: discovery::posture_window_since(since).to_vec(),
                        log: false,
                    });
                }
            }
            Event::GoldenScan { start, id } => {
                self.golden_scan(start, id, now);
                change_rejected = start && !self.state.result.is_empty();
            }
            Event::GoldenTest { start } => {
                self.golden_test(start, now);
                change_rejected = start && !self.state.result.is_empty();
            }
            Event::GoldenTone { side, band, gain } => self.golden_tone(side, band, gain, now),
            Event::GoldenStopTone => self.golden_stop_tone(),
            Event::GoldenApply {
                id,
                name,
                gains,
                ear_scan,
            } => self.golden_apply(id, name, gains, ear_scan),
            Event::GoldenClear => self.golden_clear(),
            Event::ClearProtocolLog => self.state.protocol_log.clear(),
            Event::Received(bytes) => {
                for packet in self.stream.feed(bytes) {
                    self.receive(packet, now, &mut out)
                }
            }
            Event::FastPairClosed => {
                // A new message stream can start while the control link stays open.
                self.fast = wire::FastPair::default();
                for (part, supplemental) in self.state.parts.iter_mut().zip(&mut self.fast_part) {
                    if std::mem::take(supplemental) {
                        part.percent = None;
                        part.charging = false;
                    }
                }
            }
            Event::FastPair(bytes) => {
                // Socket reads can contain multiple reports. Even a transient
                // charging report must stop the finder, regardless of chunking.
                let mut stream = std::mem::take(&mut self.fast);
                stream.for_each_battery(bytes, |v| {
                    let mut fresh = [false; 3];
                    let lid_closed = self.state.parts[2].wear.is_some_and(|w| w & 4 == 0);
                    for (i, &raw) in v.iter().enumerate() {
                        if i == 2 && lid_closed {
                            continue;
                        }
                        if self.state.parts[i].percent.is_none() || self.fast_part[i] {
                            self.fast_part[i] = true;
                            self.state.parts[i].percent =
                                (1..=100).contains(&(raw & 127)).then_some(raw & 127);
                            self.state.parts[i].charging =
                                self.state.parts[i].percent.is_some() && raw & 128 != 0;
                            fresh[i] = self.state.parts[i].percent.is_some();
                        }
                    }
                    self.recheck_finder(now);
                    if fresh.contains(&true) {
                        self.readings.push(PowerReading {
                            parts: self.state.parts.clone(),
                            fresh,
                            source: "fast",
                        });
                    }
                });
                self.fast = stream;
            }
            Event::Change(change) => {
                change_rejected = self.submit_change(change, now);
            }
            Event::Silence => self.state.find_phone = false,
            Event::DemoCase => {}
            Event::Halt => {
                self.stop_tone("interrupted");
                if self.camera_ready
                    || self.camera_update == Some(false)
                    || self
                        .waiting
                        .as_ref()
                        .is_some_and(|w| w.q.cmd == 0x40f && w.q.data == [0])
                {
                    self.enqueue_urgent(Self::camera_status(false));
                }
                self.camera_ready = false;
                self.camera_update = None;
                self.cancel_wear_check();
                self.golden_write = None;
                self.cancel_golden();
                // expire() can have moved the active task's stop to the
                // failsafe queue in this very update. Flush every queued stop
                // before the host closes the transport, without any starts.
                if let Some((_, key)) = self.stop.take() {
                    self.enqueue_task_stop(key);
                }
                if let Some(posture) = self.state.posture.as_mut() {
                    posture.set_active_step(None);
                }
                for q in self.urgent_frames.drain(..) {
                    self.seq = self.seq % 0xbf + 1;
                    out.frames.push(wire::encode(q.cmd, self.seq, &q.data));
                }
                self.urgent_stops.clear();
                self.tx_queue.clear();
                self.pending_changes.clear();
                self.normal_reads.clear();
                self.low_reads.clear();
                self.scans.clear();
                self.battery_reads = None;
                self.state.earbud_battery.clear();
                self.info_reads = None;
                self.state.earbud_info = EarbudInfo::default();
                self.pending = None;
                self.waiting = None;
                self.wait_for_push = None;
                self.sync_op_state();
                return out;
            }
        }
        if !self.camera_enabled() {
            out.camera_query = false;
            out.camera_shutter = false;
            if self.camera_ready {
                self.camera_update = Some(false);
            } else if self.camera_update == Some(true) {
                self.camera_update = None;
            }
        }
        if self.camera_update == Some(false) {
            self.camera_ready = false;
        }
        self.pump(now, &mut out);
        self.sync_op_state();
        out.power = std::mem::take(&mut self.readings);
        out.error = self.fatal;
        out.wake_ms = [
            self.waiting.as_ref().map(|w| w.deadline),
            self.tone
                .as_ref()
                .filter(|_| self.waiting.is_none())
                .map(|t| t.ready_at),
            self.effective_wait_push_deadline(now),
            self.stop.map(|x| x.0),
            self.state
                .ready
                .then_some(self.last_refresh.saturating_add(300_000)),
        ]
        .into_iter()
        .flatten()
        .min()
        .map(|t| t.saturating_sub(now).max(1));
        if self.first || change_rejected || report_requested || old != self.state {
            out.posture_buckets_changed = self.state.posture.as_ref().is_some_and(|posture| {
                // Android starts history persistence with the first battery
                // reading. Include any posture reports received before it.
                !posture.buckets.is_empty()
                    && ((!old.ready && self.state.ready)
                        || old
                            .posture
                            .as_ref()
                            .is_none_or(|prev| prev.buckets != posture.buckets))
            });
            if !self.first
                && !change_rejected
                && (report_requested
                    || old.discovery != self.state.discovery
                    || old.tone_install != self.state.tone_install)
            {
                // A single receive can contain both a query reply and a push.
                old.discovery.clone_from(&self.state.discovery);
                // Remove stale notification actions once per transfer, then only
                // refresh the UI for progress until the controls are enabled again.
                if old.tone_install.as_ref().map(|p| p.status)
                    == self.state.tone_install.as_ref().map(|p| p.status)
                {
                    old.tone_install.clone_from(&self.state.tone_install);
                }
                out.discovery_only = old == self.state;
            }
            self.first = false;
            self.state.revision += 1;
            out.snapshot = Some(self.state.clone());
        }
        out
    }
}
