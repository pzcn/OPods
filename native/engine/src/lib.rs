//! OPods device boundary. Times are monotonic milliseconds supplied by the host.
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, BTreeSet};
pub mod catalog;
pub mod endurance;
pub mod oplus;
pub mod testkit;
pub mod wire;

#[derive(Debug, PartialEq)]
pub struct Packet {
    pub cmd: u16,
    pub seq: u8,
    pub data: Vec<u8>,
}

#[derive(Default, Clone, PartialEq, Debug, Serialize)]
pub struct Part {
    pub percent: Option<u8>,
    pub charging: bool,
    pub wear: Option<u8>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct Control {
    pub value: i32,
    pub options: Vec<i32>,
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub experimental: bool,
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub old_tracks: bool,
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub per_ear: bool,
}
#[derive(Default, Clone, PartialEq, Debug, Serialize)]
pub struct Curve {
    pub id: u8,
    pub name: String,
    pub low: i8,
    pub high: i8,
    pub frequencies: Vec<u16>,
    pub gains: Vec<i8>,
}
#[derive(Default, Clone, PartialEq, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Peer {
    pub name: String,
    pub connected: bool,
    pub local: bool,
    pub playing: bool,
    pub device_type: u8,
    pub priority: bool,
    #[serde(skip)]
    address: [u8; 6],
}

/// Optional controls chosen for this device. Discovery never changes this set.
#[derive(Default, Clone, PartialEq, Eq, Debug, Deserialize, Serialize)]
pub struct Probe {
    pub enabled: BTreeSet<String>,
}

#[derive(Default, Clone, PartialEq, Debug, Serialize)]
pub struct Discovery {
    pub running: bool,
    pub current: String,
    pub items: Vec<DiscoveryItem>,
}

#[derive(Clone, PartialEq, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DiscoveryItem {
    pub key: String,
    pub bit: u8,
    pub cmd: u16,
    pub status: &'static str,
    pub elapsed_ms: u64,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub code: Option<u8>,
    pub request: String,
    pub response: String,
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub read_only: bool,
}

#[derive(Clone, PartialEq, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ProtocolEvent {
    pub at_ms: u64,
    pub cmd: u16,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub event: Option<u8>,
    #[serde(skip_serializing_if = "String::is_empty")]
    pub request: String,
    pub data: String,
}

#[derive(Default, Clone, PartialEq, Eq, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PostureBucket {
    pub utc: u32,
    pub normal: u16,
    pub mild: u16,
    pub bad: u16,
    pub unknown: u16,
}

#[derive(Clone, PartialEq, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PostureRange {
    pub step: u8,
    pub code: u8,
    pub angle: f32,
}

#[derive(Default, Clone, PartialEq, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct GoldenState {
    pub can_test: bool,
    pub can_scan: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub record_id: Option<u32>,
    #[serde(skip_serializing_if = "String::is_empty")]
    pub record_name: String,
    #[serde(skip_serializing_if = "String::is_empty")]
    pub ear_scan: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub scan_id: Option<u32>,
    pub scanning: bool,
    pub testing: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub status_code: Option<u8>,
    pub scan_seq: u64,
}

#[derive(Default, Clone, PartialEq, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PostureState {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub calibrated: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub calibration_code: Option<u8>,
    pub calibrating: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub active_step: Option<u8>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub live_range: Option<PostureRange>,
    /// Last matching report from a confirmed stop, including a delayed result.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub completed_range: Option<PostureRange>,
    /// Direction and deadline for a single report following a stop with no samples.
    #[serde(skip)]
    late_range: Option<(u8, u64)>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub buckets: Vec<PostureBucket>,
    pub alert_seq: u64,
    #[serde(skip_serializing_if = "String::is_empty")]
    pub alert_kind: String,
}

impl PostureState {
    fn set_active_step(&mut self, step: Option<u8>) {
        self.active_step = step;
        self.live_range = None;
        self.completed_range = None;
        self.late_range = None;
    }

    fn finish_range(&mut self, step: u8, now: u64) {
        let active = self.active_step;
        let last = self.live_range.take();
        self.set_active_step(None);
        if active != Some(step) {
            return;
        }
        match last {
            Some(range) if range.step == step => self.completed_range = Some(range),
            None => self.late_range = Some((step, now.saturating_add(2_000))),
            _ => {}
        }
    }
}

#[derive(Clone, PartialEq, Eq, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PendingOp {
    pub id: u64,
    pub key: String,
    pub value: i32,
    /// Lifecycle stage: "queued", "sent", or "verifying".
    pub stage: &'static str,
}

#[derive(Clone, PartialEq, Eq, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct OpOutcome {
    pub id: u64,
    pub key: String,
    pub value: i32,
    /// Outcome category: "confirmed", "accepted", "failed", or "cancelled".
    pub status: &'static str,
    pub reason: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub conflict_task: Option<String>,
}

#[derive(Clone, PartialEq, Eq, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct FocusTrigger {
    pub seq: u32,
    pub kind: &'static str,
    pub side: u8,
    pub action: u8,
}

/// On-earbud Zen Mode Air scene. The factory sound has the signed file ID -1.
#[derive(Clone, PartialEq, Eq, Debug, Serialize)]
pub struct ZenFile {
    pub id: i32,
    pub name: String,
    pub valid: bool,
}

#[derive(Default, Clone, PartialEq, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Device {
    pub product: String,
    pub color: Option<u8>,
    pub model: String,
    pub firmware: String,
    /// No version read is expected, or the first one has completed or expired.
    pub firmware_checked: bool,
    pub verified: bool,
    pub ready: bool,
    /// Core controls can be used while optional reads are still pending.
    pub controls_ready: bool,
    /// The initial pass, including deferred reads, has drained for this profile.
    pub initial_reads_complete: bool,
    /// Manual pull-to-refresh is running without locking already-loaded controls.
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub refreshing: bool,
    pub find_phone: bool,
    /// Number of drop reports in this session, independent of command results.
    pub drop_seq: u64,
    pub parts: [Part; 3],
    /// Validated records from this connection only, separate from local power samples.
    #[serde(skip_serializing_if = "BTreeMap::is_empty")]
    pub earbud_battery: BTreeMap<&'static str, Vec<oplus::BatteryRecord>>,
    /// Visible only while the earbud information page is open.
    #[serde(skip_serializing_if = "oplus::EarbudInfo::is_empty")]
    pub earbud_info: oplus::EarbudInfo,
    pub controls: BTreeMap<String, Control>,
    #[serde(skip_serializing_if = "BTreeMap::is_empty")]
    pub eq_modes: BTreeMap<i32, i32>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub capabilities: Vec<u16>,
    /// The resolved product profile may define no ANC modes even if bit 8 is set.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub has_anc_modes: Option<bool>,
    /// Features enabled natively by L1/L2 official whitelist for this earbud.
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub default_features: Vec<String>,
    /// Features enabled via L3 OPods overrides (e.g. Enco X3 BassWave & posture).
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub override_features: Vec<String>,
    /// The product's voice commands and conversation awareness share earbud resources.
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub voice_conversation_mutex: bool,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub voice_command_items: Vec<u8>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub custom_eq_max: Option<usize>,
    #[serde(skip_serializing_if = "BTreeMap::is_empty")]
    pub game_packages: BTreeMap<String, i32>,
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub prompt_volume_percent: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub tap_default: Option<u8>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub tone_name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub tone_install: Option<oplus::ToneProgress>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub supported_events: Vec<u8>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub protocol_log: Vec<ProtocolEvent>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub raw_gestures: Vec<[u8; 4]>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub discovery: Option<Discovery>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub posture: Option<PostureState>,
    pub peers: Vec<Peer>,
    pub curves: Vec<Curve>,
    pub bands: Vec<u16>,
    /// Per-side factory hearing values, no user name, record ID or scan blob.
    pub hearing: Option<[[i8; 6]; 2]>,
    /// Interactive Golden Sound capability, scan/test state, and active record metadata.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub golden: Option<GoldenState>,
    /// Deduplicated focus / white-noise trigger pushed via 0x0204 event 0xF1 (0x12) or 0x0A.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub focus_trigger: Option<FocusTrigger>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub zen_file: Option<ZenFile>,
    /// Active exclusive earbud task, including Golden Sound calibration and profile sync.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub active_task: Option<String>,
    /// Active and queued user operations owned by the unified command scheduler.
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub pending_ops: Vec<PendingOp>,
    /// Recent operation outcomes ordered by monotonic request ID.
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub op_outcomes: Vec<OpOutcome>,
    /// Latest completed, failed, or cancelled operation outcome with its request ID.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub last_op: Option<OpOutcome>,
    pub busy: Option<String>,
    pub result: String,
    /// Local to this connection, including in-memory preview writes.
    pub gesture_result_id: u64,
    pub revision: u64,
}
impl Device {
    pub fn value(&self, key: &str) -> Option<i32> {
        self.controls.get(key).map(|c| c.value)
    }
    fn control(&mut self, key: &str, value: i32, options: Vec<i32>) {
        self.controls.insert(
            key.to_owned(),
            Control {
                value,
                options,
                ..Default::default()
            },
        );
    }
}

#[derive(Clone, Debug, Default, Deserialize)]
pub struct Change {
    pub key: String,
    pub value: i32,
    #[serde(default)]
    pub gains: Vec<i8>,
    #[serde(default)]
    pub name: Option<String>,
    /// Optional client request ID, kept separate from the session envelope's `id`.
    #[serde(default, rename = "opId")]
    pub op_id: u64,
}
pub enum Event<'a> {
    Poll,
    Refresh,
    RefreshWear,
    EarbudBatteryHistory,
    EarbudInfo(bool),
    /// Bytes from the host's verified official catalog, never a file path or URI.
    InstallTone {
        product: String,
        color: u8,
        id: i32,
        title: String,
        legacy_sync: [u8; 4],
        package: &'a [u8],
    },
    /// Host-side foreground camera availability, scoped to this connection.
    CameraReady(bool),
    Configure(Probe),
    ReloadWhitelist,
    Discover(Vec<String>),
    QueryVendor {
        oppo: bool,
    },
    QueryPosture {
        history: bool,
    },
    SyncPosture {
        since: u32,
    },
    GoldenScan {
        start: bool,
        id: u32,
    },
    GoldenTest {
        start: bool,
    },
    GoldenTone {
        side: u8,
        band: u8,
        gain: i8,
    },
    GoldenStopTone,
    GoldenApply {
        id: u32,
        name: String,
        gains: [[i8; 6]; 2],
        ear_scan: Vec<u8>,
    },
    GoldenClear,
    ClearProtocolLog,
    Received(&'a [u8]),
    FastPair(&'a [u8]),
    FastPairClosed,
    Change(Change),
    Silence,
    DemoCase,
    Halt,
}
/// Valid battery reports, including unchanged readings suppressed by snapshot diffing.
#[derive(Serialize)]
pub struct PowerReading {
    pub parts: [Part; 3],
    pub fresh: [bool; 3],
    pub source: &'static str,
}

#[derive(Default, Serialize)]
pub struct Batch {
    /// One-shot requests. Never persist or replay these in device snapshots.
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub camera_query: bool,
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub camera_shutter: bool,
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub clean_contacts: bool,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub power: Vec<PowerReading>,
    /// Wake up only for a deadline or a scheduled fallback read.
    pub wake_ms: Option<u64>,
    pub frames: Vec<Vec<u8>>,
    /// Progress snapshots need the UI stream but no notification redraw.
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub discovery_only: bool,
    /// Persist posture history only when the reported time buckets actually changed.
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub posture_buckets_changed: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub snapshot: Option<Device>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub error: Option<&'static str>,
}
pub trait Driver: Send {
    fn update(&mut self, event: Event, now: u64) -> Batch;
    fn current(&self) -> &Device;
}
