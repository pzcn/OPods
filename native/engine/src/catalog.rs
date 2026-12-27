//! Layered device whitelist catalog (priority from lowest to highest):
//!
//! 1. **L1 Built-in offline snapshot** (`legacy_fallback.json` + `heymelody_snapshot.json`)
//!    for offline boot and legacy/realme models absent from HeyMelody's cloud list.
//! 2. **L2 HeyMelody cloud whitelist** (`v1/earphone/new/latestWhiteList`), replacing matching
//!    L1 entries wholesale (so additions, edits, and removals from HeyMelody take effect).
//! 3. **L3 OPods explicit overrides** (`whitelist_overrides.json`), applying targeted
//!    OPods-specific fixes above L1/L2.
//! 4. **L4 User manual unlocks** (`Probe` in `oplus::discovery`), highest priority at runtime.
//!
//! A profile narrows what may be queried and never grants write access on its own.
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::{
    collections::{BTreeMap, BTreeSet},
    sync::{Arc, LazyLock, RwLock},
};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize, Serialize)]
pub struct EqPreset {
    pub slot: i32,
    #[serde(default)]
    pub mode: i32,
    #[serde(default, rename = "minFw")]
    pub min_fw: u32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize, Serialize)]
pub struct GestureRow {
    pub style: u8,
    #[serde(default)]
    pub mask: u32,
    #[serde(default, rename = "minSelected")]
    pub min_selected: Option<u32>,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Deserialize, Serialize)]
pub struct GestureSpec {
    #[serde(default)]
    pub normal: Vec<GestureRow>,
    #[serde(default)]
    pub calls: Vec<GestureRow>,
    #[serde(default, rename = "holdMask")]
    pub hold_mask: u32,
    #[serde(default)]
    pub traits: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GestureVersion {
    pub min_fw: u32,
    pub spec: GestureSpec,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Profile {
    pub id: String,
    pub name: String,
    pub aliases: Vec<String>,
    pub switches: Vec<u8>,
    /// For repeated modes the group slot precedes its explicit child.
    pub modes: Vec<(u8, i32)>,
    pub eq: Vec<EqPreset>,
    pub game_sound_types: Vec<i32>,
    pub extras: ControlExtras,
    pub traits: Vec<String>,
    pub l3_switches: Vec<u8>,
    pub l3_traits: Vec<String>,
    pub gestures: Option<GestureSpec>,
    pub gesture_versions: Vec<GestureVersion>,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct ControlExtras {
    pub voice_commands: Vec<u8>,
    pub games: BTreeMap<String, i32>,
    pub prompt_range: Option<(u8, u8)>,
    pub eq_limit: Option<usize>,
}

impl Profile {
    pub fn has(&self, flag: &str) -> bool {
        self.traits.iter().any(|x| x == flag)
    }
    pub fn realme(&self) -> bool {
        self.name.starts_with("realme ")
    }
    pub fn gesture_spec(&self, firmware: &str) -> Option<&GestureSpec> {
        let version = firmware_marker(firmware);
        self.gesture_versions
            .iter()
            .filter(|v| v.min_fw <= version)
            .max_by_key(|v| v.min_fw)
            .map(|v| &v.spec)
            .or(self.gestures.as_ref())
    }
    fn anc_slots(&self, mode: i32) -> impl DoubleEndedIterator<Item = u8> + '_ {
        self.modes
            .iter()
            .filter_map(move |&(slot, id)| (id == mode).then_some(slot))
    }
    pub fn anc_slot(&self, mode: i32) -> Option<u8> {
        self.anc_slots(mode).next()
    }
    /// A dedicated standard child exists only on profiles with both a
    /// separate transparency group and a voice-enhanced variant.
    pub(crate) fn standard_transparency_child(&self) -> Option<u8> {
        self.anc_slot(6)?;
        let mut slots = self.anc_slots(2);
        slots.next()?; // The first slot enters the group.
        slots.next_back()
    }
    pub fn eq_options(&self, firmware: &str, active: Option<i32>) -> Vec<i32> {
        let marker = firmware_marker(firmware);
        self.eq
            .iter()
            .filter(|e| e.min_fw == 0 || marker >= e.min_fw || active == Some(e.slot))
            .map(|e| e.slot)
            .collect()
    }
    pub fn eq_modes(&self) -> BTreeMap<i32, i32> {
        self.eq
            .iter()
            .filter(|e| e.mode > 0)
            .map(|e| (e.slot, e.mode))
            .collect()
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct WhitelistInfo {
    pub source: String,
    pub version: u64,
    pub compat_version: u64,
    pub model_count: usize,
    pub builtin_count: usize,
    pub cloud_count: usize,
    pub cloud_only_count: usize,
    pub override_count: usize,
}

#[derive(Debug, Clone)]
struct CatalogState {
    profiles: Vec<Arc<Profile>>,
    by_id: BTreeMap<String, Arc<Profile>>,
    info: WhitelistInfo,
}

#[derive(Deserialize)]
struct FallbackFile {
    models: BTreeMap<String, FallbackModel>,
}

#[derive(Clone, Deserialize)]
struct AncEntry {
    slot: u8,
    mode: i32,
}

#[derive(Deserialize)]
struct FallbackModel {
    name: String,
    #[serde(default)]
    aliases: Vec<String>,
    #[serde(default)]
    switches: Vec<u8>,
    #[serde(default, rename = "ancModes")]
    anc_modes: Vec<AncEntry>,
    #[serde(default, rename = "eqPresets")]
    eq_presets: Vec<EqPreset>,
    #[serde(default)]
    traits: Vec<String>,
    #[serde(default)]
    gestures: Option<GestureSpec>,
}

#[derive(Deserialize)]
struct OverridesFile {
    #[serde(default)]
    overrides: BTreeMap<String, ModelOverride>,
}

#[derive(Clone, Default, Deserialize)]
#[serde(rename_all = "camelCase")]
struct ModelOverride {
    name: Option<String>,
    #[serde(default)]
    add_aliases: Vec<String>,
    anc_modes: Option<Vec<AncEntry>>,
    #[serde(default)]
    add_switches: Vec<u8>,
    #[serde(default)]
    remove_switches: Vec<u8>,
    eq_presets: Option<Vec<EqPreset>>,
    #[serde(default)]
    add_eq_presets: Vec<EqPreset>,
    #[serde(default)]
    eq_mode_map: BTreeMap<String, i32>,
    #[serde(default)]
    add_traits: Vec<String>,
    #[serde(default)]
    remove_traits: Vec<String>,
    #[serde(default)]
    add_gesture_masks: BTreeMap<String, u32>,
    #[serde(default)]
    add_gesture_traits: Vec<String>,
    #[serde(default)]
    remove_gesture_traits: Vec<String>,
}

struct BuiltinLayers {
    snapshot_version: u64,
    snapshot_compat_version: u64,
    fallback: Vec<Profile>,
    snapshot: Vec<Profile>,
    overrides: BTreeMap<String, ModelOverride>,
}

fn push_unique_u8(vec: &mut Vec<u8>, value: u8) {
    if !vec.contains(&value) {
        vec.push(value);
    }
}

fn push_unique_str(vec: &mut Vec<String>, value: &str) {
    if !vec.iter().any(|x| x == value) {
        vec.push(value.to_owned());
    }
}

fn parse_fallback(raw: &str) -> Result<Vec<Profile>, String> {
    let parsed: FallbackFile =
        serde_json::from_str(raw).map_err(|e| format!("invalid fallback json: {e}"))?;
    let mut list = Vec::with_capacity(parsed.models.len());
    for (raw_id, m) in parsed.models {
        let id = raw_id.trim().to_ascii_uppercase();
        if id.is_empty() || m.name.trim().is_empty() {
            continue;
        }
        let mut switches = m.switches;
        if m.traits.iter().any(|t| t == "wind") {
            push_unique_u8(&mut switches, 26);
        }
        list.push(Profile {
            id,
            name: m.name.trim().to_owned(),
            aliases: m.aliases,
            switches,
            modes: m.anc_modes.into_iter().map(|a| (a.slot, a.mode)).collect(),
            eq: m.eq_presets,
            game_sound_types: vec![],
            extras: ControlExtras::default(),
            traits: m.traits,
            l3_switches: vec![],
            l3_traits: vec![],
            gestures: m.gestures,
            gesture_versions: vec![],
        });
    }
    Ok(list)
}

fn parse_overrides(raw: &str) -> Result<BTreeMap<String, ModelOverride>, String> {
    let parsed: OverridesFile =
        serde_json::from_str(raw).map_err(|e| format!("invalid overrides json: {e}"))?;
    Ok(parsed
        .overrides
        .into_iter()
        .map(|(k, v)| (k.trim().to_ascii_uppercase(), v))
        .collect())
}

fn apply_override(profile: &mut Profile, ov: &ModelOverride) {
    if let Some(name) = ov.name.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
        profile.name = name.to_owned();
    }
    for alias in &ov.add_aliases {
        if !alias.trim().is_empty() {
            push_unique_str(&mut profile.aliases, alias.trim());
        }
    }
    if let Some(modes) = &ov.anc_modes {
        profile.modes = modes.iter().map(|a| (a.slot, a.mode)).collect();
    }
    if !ov.remove_switches.is_empty() {
        profile
            .switches
            .retain(|sw| !ov.remove_switches.contains(sw));
        profile
            .l3_switches
            .retain(|sw| !ov.remove_switches.contains(sw));
    }
    for &sw in &ov.add_switches {
        if !profile.switches.contains(&sw) {
            profile.switches.push(sw);
            push_unique_u8(&mut profile.l3_switches, sw);
        }
    }
    if let Some(presets) = &ov.eq_presets {
        profile.eq = presets.clone();
    }
    for &preset in &ov.add_eq_presets {
        if !profile.eq.iter().any(|e| e.slot == preset.slot) {
            profile.eq.push(preset);
        }
    }
    if !ov.eq_mode_map.is_empty() {
        for preset in &mut profile.eq {
            if let Some(&mapped) = ov.eq_mode_map.get(&preset.mode.to_string()) {
                preset.mode = mapped;
            }
        }
    }
    if !ov.remove_traits.is_empty() {
        profile
            .traits
            .retain(|tr| !ov.remove_traits.iter().any(|r| r == tr));
        profile
            .l3_traits
            .retain(|tr| !ov.remove_traits.iter().any(|r| r == tr));
    }
    for tr in &ov.add_traits {
        if !profile.traits.iter().any(|x| x == tr) {
            profile.traits.push(tr.clone());
            push_unique_str(&mut profile.l3_traits, tr);
        }
    }
    if !ov.add_gesture_masks.is_empty()
        || !ov.add_gesture_traits.is_empty()
        || !ov.remove_gesture_traits.is_empty()
    {
        let base = profile.gestures.get_or_insert_with(GestureSpec::default);
        for gestures in
            std::iter::once(base).chain(profile.gesture_versions.iter_mut().map(|v| &mut v.spec))
        {
            for (style_key, &extra_mask) in &ov.add_gesture_masks {
                let Ok(style) = style_key.parse::<u8>() else {
                    continue;
                };
                // A missing ordinary gesture must not borrow a matching call
                // style. Older cloud menus may also have separate left/right rows.
                for row in gestures.normal.iter_mut().filter(|r| r.style == style) {
                    row.mask |= extra_mask;
                }
            }
            if !ov.remove_gesture_traits.is_empty() {
                gestures
                    .traits
                    .retain(|tr| !ov.remove_gesture_traits.iter().any(|r| r == tr));
            }
            for tr in &ov.add_gesture_traits {
                push_unique_str(&mut gestures.traits, tr);
            }
        }
    }
}

fn int_field(obj: &serde_json::Map<String, Value>, key: &str) -> i64 {
    obj.get(key)
        .and_then(|v| v.as_i64().or_else(|| v.as_bool().map(i64::from)))
        .unwrap_or(0)
}

fn parse_heymelody_gestures(fn_obj: &serde_json::Map<String, Value>) -> Option<GestureSpec> {
    let controls = fn_obj
        .get("control")
        .and_then(Value::as_array)
        .filter(|a| !a.is_empty());
    let calls = fn_obj.get("callControl").and_then(Value::as_array);
    let hold_mask = int_field(fn_obj, "longPressType").max(0) as u32;
    let hold_volume = int_field(fn_obj, "longPressVolume") > 0;

    let mut normal = Vec::new();
    let mut call_rows = Vec::new();
    let mut buttons = BTreeSet::new();

    if let Some(items) = controls {
        for item in items {
            let Some(o) = item.as_object() else { continue };
            let Some(action) = o
                .get("action")
                .and_then(Value::as_u64)
                .and_then(|v| u8::try_from(v).ok())
            else {
                continue;
            };
            let mask = o.get("support").and_then(Value::as_u64).unwrap_or(0) as u32;
            let min_selected = o
                .get("minSelectCount")
                .and_then(Value::as_u64)
                .map(|v| v as u32);
            if let Some(btn) = o.get("button").and_then(Value::as_i64) {
                buttons.insert(btn);
            }
            normal.push(GestureRow {
                style: action,
                mask,
                min_selected,
            });
        }
    }
    if let Some(items) = calls {
        for item in items {
            let Some(o) = item.as_object() else { continue };
            let Some(action) = o
                .get("action")
                .and_then(Value::as_u64)
                .and_then(|v| u8::try_from(v).ok())
            else {
                continue;
            };
            let mask = o.get("support").and_then(Value::as_u64).unwrap_or(0) as u32;
            let min_selected = o
                .get("minSelectCount")
                .and_then(Value::as_u64)
                .map(|v| v as u32);
            if let Some(btn) = o.get("button").and_then(Value::as_i64) {
                buttons.insert(btn);
            }
            call_rows.push(GestureRow {
                style: action,
                mask,
                min_selected,
            });
        }
    }
    let mut traits = Vec::new();
    let is_legacy_oneplus_gesture =
        normal.len() == 1 && normal[0].style == 2 && normal[0].mask == 101 && call_rows.is_empty();
    if is_legacy_oneplus_gesture {
        traits.push("oldTrackBytes".to_owned());
    }
    if hold_volume {
        traits.push("holdVolume".to_owned());
    }
    if buttons.len() == 1 && buttons.contains(&5) {
        traits.push("button5".to_owned());
    }
    if normal.is_empty() && call_rows.is_empty() && hold_mask == 0 && traits.is_empty() {
        return None;
    }
    Some(GestureSpec {
        normal,
        calls: call_rows,
        hold_mask,
        traits,
    })
}

fn translate_heymelody_entry(item: &Value) -> Option<Profile> {
    let obj = item.as_object()?;
    let id = obj.get("id")?.as_str()?.trim().to_ascii_uppercase();
    let name = obj.get("name")?.as_str()?.trim().to_owned();
    if id.len() != 6 || !id.bytes().all(|b| b.is_ascii_hexdigit()) || name.is_empty() {
        return None;
    }
    let mut aliases = Vec::new();
    if let Some(children) = obj.get("children").and_then(Value::as_array) {
        for child in children {
            if let Some(cname) = child.get("name").and_then(Value::as_str).map(str::trim) {
                if !cname.is_empty() && !cname.eq_ignore_ascii_case(&name) {
                    push_unique_str(&mut aliases, cname);
                }
            }
        }
    }
    let Some(fn_obj) = obj.get("function").and_then(Value::as_object) else {
        return Some(Profile {
            id,
            name,
            aliases,
            switches: vec![],
            modes: vec![],
            eq: vec![],
            game_sound_types: vec![],
            extras: ControlExtras::default(),
            traits: vec![],
            l3_switches: vec![],
            l3_traits: vec![],
            gestures: None,
            gesture_versions: vec![],
        });
    };

    // 1. ANC modes (parent slot precedes its children).
    let mut modes = Vec::new();
    if let Some(nr) = fn_obj.get("noiseReductionMode").and_then(Value::as_array) {
        for m in nr {
            if let (Some(slot), Some(mode)) = (
                m.get("protocolIndex")
                    .and_then(Value::as_u64)
                    .and_then(|v| u8::try_from(v).ok())
                    .filter(|&v| v < 32),
                m.get("modeType")
                    .and_then(Value::as_i64)
                    .and_then(|v| i32::try_from(v).ok()),
            ) {
                modes.push((slot, mode));
            }
            if let Some(children) = m.get("childrenMode").and_then(Value::as_array) {
                for ch in children {
                    if let (Some(slot), Some(mode)) = (
                        ch.get("protocolIndex")
                            .and_then(Value::as_u64)
                            .and_then(|v| u8::try_from(v).ok())
                            .filter(|&v| v < 32),
                        ch.get("modeType")
                            .and_then(Value::as_i64)
                            .and_then(|v| i32::try_from(v).ok()),
                    ) {
                        modes.push((slot, mode));
                    }
                }
            }
        }
    }

    // 2. EQ presets across equalizerMode / equalizerModeCompat / equalizerModeByVersion.
    let eq_kind = int_field(fn_obj, "equalizer");
    let mut eq = Vec::new();
    let mut seen_eq_slots = BTreeSet::new();
    for field in [
        "equalizerMode",
        "equalizerModeCompat",
        "equalizerModeByVersion",
    ] {
        if let Some(arr) = fn_obj.get(field).and_then(Value::as_array) {
            for m in arr {
                let (Some(slot), Some(mode)) = (
                    m.get("protocolIndex")
                        .and_then(Value::as_u64)
                        .and_then(|v| u8::try_from(v).ok()),
                    m.get("modeType")
                        .and_then(Value::as_i64)
                        .and_then(|v| i32::try_from(v).ok()),
                ) else {
                    continue;
                };
                let slot = i32::from(slot);
                let mapped_mode = if eq_kind == 2 {
                    match mode {
                        1 => 22,
                        2 => 31,
                        3 => 32,
                        4 => 15,
                        other => other,
                    }
                } else {
                    mode
                };
                let min_fw = match m.get("minFirmVersion") {
                    None => 0,
                    Some(v) => {
                        let Some(version) = v.as_u64().and_then(|v| u32::try_from(v).ok()) else {
                            continue;
                        };
                        version
                    }
                };
                if !seen_eq_slots.insert(slot) {
                    continue;
                }
                eq.push(EqPreset {
                    slot,
                    mode: mapped_mode,
                    min_fw,
                });
            }
        }
    }

    // 3. Protocol traits.
    let mut traits = Vec::new();
    if int_field(fn_obj, "customEqualizer") > 0 {
        let bands = fn_obj
            .get("customEqFrequency")
            .and_then(Value::as_array)
            .map(Vec::len)
            .unwrap_or(0);
        push_unique_str(&mut traits, if bands >= 10 { "eq10" } else { "eq6" });
    }
    let has_personal = int_field(fn_obj, "personalNoise") > 0
        || fn_obj
            .get("personalNoiseCompat")
            .and_then(Value::as_object)
            .is_some_and(|c| int_field(c, "personalNoise") > 0);
    if has_personal {
        push_unique_str(&mut traits, "personal");
    }
    let has_mcf = fn_obj
        .get("multiConnectFunctions")
        .and_then(Value::as_array)
        .is_some_and(|a| !a.is_empty());
    if has_mcf {
        push_unique_str(&mut traits, "host");
    }
    let spatial_types: Vec<i64> = fn_obj
        .get("spatialTypes")
        .and_then(Value::as_array)
        .map(|a| a.iter().filter_map(Value::as_i64).collect())
        .unwrap_or_default();
    if spatial_types.contains(&2) {
        push_unique_str(&mut traits, "spatial");
    }
    if int_field(fn_obj, "deviceLostRemind") > 0 {
        push_unique_str(&mut traits, "lost");
    }
    if int_field(fn_obj, "bassEngineSupport") > 0 {
        push_unique_str(&mut traits, "bass");
    }
    if int_field(fn_obj, "spineHealth") > 0 {
        push_unique_str(&mut traits, "posture");
    }
    if int_field(fn_obj, "utcTimeZone") > 0 {
        push_unique_str(&mut traits, "tz");
    }
    // A phone sound library entry does not imply a writable earbud gesture.
    if int_field(fn_obj, "whiteNoise") == 1 {
        push_unique_str(&mut traits, "whiteNoise");
    }
    if int_field(fn_obj, "upgradeMtu") == 1 {
        push_unique_str(&mut traits, "upgradeMtu");
    }

    // 4. Queryable switches (0x010D).
    let mut switches = Vec::new();
    if !fn_obj.is_empty() {
        push_unique_u8(&mut switches, 0x05);
    }
    if int_field(fn_obj, "wearDetection") > 0 {
        push_unique_u8(&mut switches, 0x04);
    }
    if int_field(fn_obj, "hearingEnhancement") > 0 || int_field(fn_obj, "hearingEnhancementNew") > 0
    {
        push_unique_u8(&mut switches, 0x0b);
    }
    if has_personal {
        push_unique_u8(&mut switches, 0x0c);
    }
    if int_field(fn_obj, "clickTakePic") > 0 || int_field(fn_obj, "clickTakePicNew") > 0 {
        push_unique_u8(&mut switches, 0x0d);
    }
    let zen_mode = int_field(fn_obj, "zenMode");
    if zen_mode > 0 {
        push_unique_u8(&mut switches, 0x0f);
    }
    // Only the first generation plays an audio file stored on the earbuds.
    if zen_mode == 1 {
        push_unique_str(&mut traits, "offlineZen");
    }
    if int_field(fn_obj, "multiDevicesConnect") > 0 {
        push_unique_u8(&mut switches, 0x11);
    }
    if int_field(fn_obj, "headSetSoundRecord") > 0 {
        push_unique_u8(&mut switches, 0x13);
    }
    if int_field(fn_obj, "voiceWake") > 0 {
        push_unique_u8(&mut switches, 0x14);
    }
    if int_field(fn_obj, "deviceLostRemind") > 0 {
        push_unique_u8(&mut switches, 0x16);
    }
    if int_field(fn_obj, "highToneQuality") > 0 || int_field(fn_obj, "highAudio") > 0 {
        push_unique_u8(&mut switches, 0x18);
    }
    let voice_command = int_field(fn_obj, "voiceCommand");
    if matches!(voice_command, 1 | 2) {
        push_unique_u8(&mut switches, 0x19);
        if voice_command == 2 {
            push_unique_str(&mut traits, "voiceCommandV2");
        }
        if fn_obj
            .get("mutexFunctions")
            .and_then(Value::as_array)
            .is_some_and(|pairs| {
                pairs.iter().any(|pair| {
                    matches!(
                        pair.as_str(),
                        Some("speechPerception:voiceCommand" | "voiceCommand:speechPerception")
                    )
                })
            })
        {
            push_unique_str(&mut traits, "voiceConversationMutex");
        }
    }
    if int_field(fn_obj, "gameMode") > 0 {
        push_unique_u8(&mut switches, 0x06);
    }
    if int_field(fn_obj, "vocalEnhance") > 0 {
        push_unique_u8(&mut switches, 0x09);
    }
    if !spatial_types.is_empty() {
        push_unique_u8(&mut switches, 0x1b);
    }
    if int_field(fn_obj, "controlAutoVolumeSupport") > 0 {
        push_unique_u8(&mut switches, 0x1c);
    }
    if int_field(fn_obj, "bassEngineSupport") > 0 {
        push_unique_u8(&mut switches, 0x1d);
    }
    if int_field(fn_obj, "promptVolume") > 0 {
        push_unique_u8(&mut switches, 0x1e);
    }
    for feature in [
        "cleanGuide",
        "tapLevelSetting",
        "headMotion",
        "promptVolumePercent",
        "highAudio",
    ] {
        if int_field(fn_obj, feature) > 0 {
            push_unique_str(&mut traits, feature);
        }
    }
    let mut extras = ControlExtras::default();
    if voice_command > 0 {
        if let Some(items) = fn_obj.get("voiceCommandItems").and_then(Value::as_array) {
            for n in items
                .iter()
                .filter_map(Value::as_u64)
                .filter(|n| (1..=13).contains(n))
            {
                push_unique_u8(&mut extras.voice_commands, n as u8);
            }
        } else {
            extras.voice_commands = vec![3, 4, 5, 6, 7, 8, 1, 2];
        }
        if modes.is_empty() {
            extras
                .voice_commands
                .retain(|n| !matches!(n, 7 | 8 | 11 | 12));
        }
    }
    if let limit @ 1..=3 = int_field(fn_obj, "customEqMax") {
        extras.eq_limit = Some(limit as usize);
    }
    if let Some(range) = fn_obj.get("promptVolumeRange").and_then(Value::as_object) {
        let (low, high) = (int_field(range, "min"), int_field(range, "max"));
        if (1..=10).contains(&low) && (low..=10).contains(&high) {
            extras.prompt_range = Some((low as u8, high as u8));
        }
    }
    let mut game_sound_types = Vec::new();
    if let Some(list) = fn_obj.get("gameSoundList").and_then(Value::as_array) {
        if !list.is_empty() {
            push_unique_u8(&mut switches, 0x27);
            push_unique_u8(&mut switches, 0x28);
        }
        for item in list {
            let Some(kind) = item.get("type").and_then(Value::as_u64) else {
                continue;
            };
            if (1..=255).contains(&kind) && !game_sound_types.contains(&(kind as i32)) {
                game_sound_types.push(kind as i32);
            }
            if (1..=255).contains(&kind) {
                for name in item
                    .get("packageName")
                    .into_iter()
                    .chain(
                        item.get("packageNameList")
                            .and_then(Value::as_array)
                            .into_iter()
                            .flatten(),
                    )
                    .filter_map(Value::as_str)
                    .take(128)
                {
                    if name.len() <= 200
                        && name.contains('.')
                        && name
                            .bytes()
                            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'.' | b'_'))
                    {
                        extras.games.entry(name.to_owned()).or_insert(kind as i32);
                    }
                }
            }
        }
        if !game_sound_types.is_empty() {
            game_sound_types.insert(0, 0); // Off precedes the catalog's presets.
        }
    }
    if fn_obj
        .get("gameModeList")
        .and_then(Value::as_array)
        .is_some_and(|a| !a.is_empty())
    {
        push_unique_u8(&mut switches, 0x28);
    }
    if int_field(fn_obj, "adaptiveEar") > 0 {
        push_unique_u8(&mut switches, 0x31);
    }
    if int_field(fn_obj, "speechPerception") > 0 {
        push_unique_u8(&mut switches, 0x32);
    }
    if int_field(fn_obj, "longPressVolume") > 0 {
        push_unique_u8(&mut switches, 0x35);
    }
    if int_field(fn_obj, "swiftPair") > 0 {
        push_unique_u8(&mut switches, 0x37);
    }
    if int_field(fn_obj, "hearingOptimize") > 0 {
        push_unique_u8(&mut switches, 0x38);
    }
    if int_field(fn_obj, "sleepDetection") > 0 {
        push_unique_u8(&mut switches, 0x3a);
    }
    if int_field(fn_obj, "headMotion") > 0 {
        push_unique_u8(&mut switches, 0x3b);
    }
    if int_field(fn_obj, "windNoiseOptimization") > 0 {
        push_unique_u8(&mut switches, 0x3e);
    }

    let mut gestures = parse_heymelody_gestures(fn_obj);
    let mut gesture_versions = Vec::new();
    if let Some(versions) = fn_obj.get("controlList").and_then(Value::as_array) {
        for version in versions {
            let Some(min_fw) = version
                .get("version")
                .and_then(Value::as_u64)
                .and_then(|v| u32::try_from(v).ok())
            else {
                continue;
            };
            let Some(control) = version.get("control").filter(|v| v.is_array()) else {
                continue;
            };
            let mut fields = fn_obj.clone();
            fields.insert("control".into(), control.clone());
            if let Some(spec) = parse_heymelody_gestures(&fields) {
                gesture_versions.push(GestureVersion { min_fw, spec });
            }
        }
    }
    if gestures
        .as_ref()
        .is_some_and(|g| g.traits.iter().any(|t| t == "oldTrackBytes"))
    {
        push_unique_str(&mut traits, "old");
    }
    // Flat ANC levels including Smart ANC (7) without a top-level ANC group (5)
    // combine ANC levels into one hold-cycle entry (e.g. OnePlus Buds Pro).
    let has_mode_5 = modes.iter().any(|&(_, m)| m == 5);
    let has_mode_7 = modes.iter().any(|&(_, m)| m == 7);
    if !has_mode_5 && has_mode_7 {
        for g in gestures
            .iter_mut()
            .chain(gesture_versions.iter_mut().map(|v| &mut v.spec))
        {
            if g.normal.iter().any(|r| r.style == 11 && r.mask == 128) {
                push_unique_str(&mut g.traits, "holdAncOne");
            }
        }
    }
    Some(Profile {
        id,
        name,
        aliases,
        switches,
        modes,
        eq,
        game_sound_types,
        extras,
        traits,
        l3_switches: vec![],
        l3_traits: vec![],
        gestures,
        gesture_versions,
    })
}

fn parse_heymelody_document(
    raw_json: &str,
    explicit_version: u64,
) -> Result<(u64, u64, Vec<Profile>), String> {
    let root: Value =
        serde_json::from_str(raw_json).map_err(|e| format!("invalid whitelist json: {e}"))?;
    let obj = root
        .as_object()
        .ok_or_else(|| "whitelist root must be an object".to_owned())?;
    let primary = obj.get("whiteList").and_then(Value::as_array);
    let compat = obj.get("compatWhiteList").and_then(Value::as_array);
    let items = match (primary, compat) {
        (Some(a), _) if !a.is_empty() => a,
        (_, Some(b)) if !b.is_empty() => b,
        _ => return Err("heymelody whitelist contains no models".to_owned()),
    };
    let list: Vec<Profile> = items.iter().filter_map(translate_heymelody_entry).collect();
    if list.is_empty() {
        return Err("no valid models parsed from heymelody whitelist".to_owned());
    }
    let version = if explicit_version > 0 {
        explicit_version
    } else {
        obj.get("version")
            .and_then(Value::as_u64)
            .filter(|&v| v > 0)
            .or_else(|| {
                obj.get("versionCode")
                    .and_then(Value::as_u64)
                    .filter(|&v| v > 0)
            })
            .or_else(|| obj.get("compatVersionCode").and_then(Value::as_u64))
            .unwrap_or(0)
    };
    let compat_version = obj
        .get("compatVersionCode")
        .and_then(Value::as_u64)
        .unwrap_or(0);
    Ok((version, compat_version, list))
}

/// Compose the layered catalog in strict priority order:
/// L1b (`legacy_fallback`) <- L1a (`heymelody_snapshot`) <- L2 (cloud HeyMelody, whole-entry replace) <- L3 (`whitelist_overrides`).
fn compose_catalog(
    layers: &BuiltinLayers,
    cloud: Option<(Vec<Profile>, u64, u64)>,
) -> CatalogState {
    // 1. L1b: legacy/realme fallback
    let mut models: BTreeMap<String, Profile> = layers
        .fallback
        .iter()
        .map(|p| (p.id.clone(), p.clone()))
        .collect();
    // 2. L1a: built-in HeyMelody official snapshot
    for p in &layers.snapshot {
        models.insert(p.id.clone(), p.clone());
    }
    let builtin_count = models.len();

    // 3. L2: cloud HeyMelody latest whitelist (whole-entry replace per productId — never unions stale L1a fields)
    let (source, version, compat_version, cloud_count, cloud_only_count) =
        if let Some((incoming, ver, compat_ver)) = cloud {
            let mut cloud_only = 0usize;
            let count = incoming.len();
            for entry in incoming {
                if !models.contains_key(&entry.id) {
                    cloud_only += 1;
                }
                models.insert(entry.id.clone(), entry);
            }
            ("heymelody".to_owned(), ver, compat_ver, count, cloud_only)
        } else {
            (
                "builtin".to_owned(),
                layers.snapshot_version,
                layers.snapshot_compat_version,
                0,
                0,
            )
        };

    // 4. L3: OPods explicit overrides (always win over L1 and L2)
    let mut applied_overrides = 0usize;
    for (id, ov) in &layers.overrides {
        if let Some(profile) = models.get_mut(id) {
            apply_override(profile, ov);
            applied_overrides += 1;
        }
    }

    let model_count = models.len();
    let mut arcs = Vec::with_capacity(model_count);
    let mut by_id = BTreeMap::new();
    for p in models.into_values() {
        let arc = Arc::new(p);
        by_id.insert(arc.id.clone(), Arc::clone(&arc));
        arcs.push(arc);
    }
    CatalogState {
        profiles: arcs,
        by_id,
        info: WhitelistInfo {
            source,
            version,
            compat_version,
            model_count,
            builtin_count,
            cloud_count,
            cloud_only_count,
            override_count: applied_overrides,
        },
    }
}

static BUILTIN: LazyLock<BuiltinLayers> = LazyLock::new(|| {
    let fallback =
        parse_fallback(include_str!("legacy_fallback.json")).expect("valid legacy_fallback.json");
    let (snapshot_version, snapshot_compat_version, snapshot) =
        parse_heymelody_document(include_str!("heymelody_snapshot.json"), 0)
            .expect("valid heymelody_snapshot.json");
    let overrides = parse_overrides(include_str!("whitelist_overrides.json"))
        .expect("valid whitelist_overrides.json");
    BuiltinLayers {
        snapshot_version,
        snapshot_compat_version,
        fallback,
        snapshot,
        overrides,
    }
});

/// Built-in offline baseline profiles (L1 + L3, immutable compile-time snapshot).
pub static PROFILES: LazyLock<Vec<Profile>> = LazyLock::new(|| {
    compose_catalog(&BUILTIN, None)
        .profiles
        .into_iter()
        .map(|arc| (*arc).clone())
        .collect()
});

static STORE: LazyLock<RwLock<CatalogState>> =
    LazyLock::new(|| RwLock::new(compose_catalog(&BUILTIN, None)));

/// Official EqualizerVO firmware marker: three-part versions compare the smaller
/// non-zero value of the first two components; other formats use the first non-zero component.
pub fn firmware_marker(firmware: &str) -> u32 {
    let parts: Vec<&str> = firmware.trim_end_matches('.').split('.').collect();
    let Some(first) = parts.first().and_then(|s| s.parse::<u32>().ok()) else {
        return 0;
    };
    if parts.len() == 3 {
        let Some(second) = parts[1].parse::<u32>().ok() else {
            return 0;
        };
        return if first == 0 {
            second
        } else if second == 0 {
            first
        } else {
            first.min(second)
        };
    }
    if first == 0 {
        return parts
            .get(1)
            .and_then(|s| s.parse::<u32>().ok())
            .unwrap_or(0);
    }
    first
}

pub fn product(raw: u32) -> String {
    let base = match raw {
        0x100100..=0x100102 => 0x060414,
        0x100200..=0x100202 => 0x060814,
        0x108100..=0x108102 => 0x068414,
        0x108200..=0x108202 => 0x068814,
        _ => raw,
    };
    format!("{base:06X}")
}

fn normalize_label(s: &str) -> String {
    s.chars()
        .filter(|c| c.is_alphanumeric() || *c == '+')
        .flat_map(char::to_lowercase)
        .collect()
}

fn profile_matches_label(profile: &Profile, label: &str) -> bool {
    if normalize_label(&profile.name) == label
        || normalize_label(profile.name.trim_start_matches("OPPO ")) == label
    {
        return true;
    }
    profile.aliases.iter().any(|alias| {
        normalize_label(alias) == label
            || normalize_label(alias.trim_start_matches("OPPO ")) == label
    })
}

pub fn resolve(product: &str, name: &str) -> Option<Arc<Profile>> {
    let guard = STORE.read().ok()?;
    let profile = guard.by_id.get(product)?;
    let label = normalize_label(name);
    if product == "060C12" && label != "realmebudsq2s" {
        return None;
    }
    if guard
        .profiles
        .iter()
        .any(|m| profile_matches_label(m, &label))
        && !profile_matches_label(profile, &label)
    {
        return None;
    }
    Some(Arc::clone(profile))
}

pub fn is_legacy_name(name: &str) -> bool {
    let Ok(guard) = STORE.read() else {
        return false;
    };
    guard
        .profiles
        .iter()
        .any(|v| v.has("legacy") && v.name.eq_ignore_ascii_case(name))
}

pub fn whitelist_info() -> WhitelistInfo {
    STORE
        .read()
        .map(|g| g.info.clone())
        .unwrap_or_else(|_| compose_catalog(&BUILTIN, None).info)
}

pub fn model_names() -> BTreeMap<String, String> {
    let Ok(guard) = STORE.read() else {
        return BTreeMap::new();
    };
    guard
        .profiles
        .iter()
        .filter(|p| p.name.starts_with("OPPO ") || p.name.starts_with("OnePlus "))
        .map(|p| (p.id.clone(), p.name.clone()))
        .collect()
}

pub fn reset_whitelist() -> WhitelistInfo {
    let next = compose_catalog(&BUILTIN, None);
    let info = next.info.clone();
    if let Ok(mut guard) = STORE.write() {
        *guard = next;
    }
    info
}

/// Apply L2 HeyMelody cloud JSON on top of L1 (whole-entry replace per productId),
/// then re-apply L3 OPods overrides above L2.
pub fn load_whitelist(raw_json: &str, cloud_version: u64) -> Result<WhitelistInfo, String> {
    let (version, compat_version, incoming) = parse_heymelody_document(raw_json, cloud_version)?;
    let next = compose_catalog(&BUILTIN, Some((incoming, version, compat_version)));
    let info = next.info.clone();
    if let Ok(mut guard) = STORE.write() {
        *guard = next;
    }
    Ok(info)
}

#[test]
fn transparency_follows_declared_order_even_when_slots_are_remapped() {
    let mut profile = Profile {
        id: String::new(),
        name: String::new(),
        aliases: vec![],
        switches: vec![9],
        modes: vec![(12, 2), (4, 2)],
        eq: vec![],
        game_sound_types: vec![],
        extras: ControlExtras::default(),
        traits: vec![],
        l3_switches: vec![],
        l3_traits: vec![],
        gestures: None,
        gesture_versions: vec![],
    };
    // A separate voice switch does not make transparency a two-variant mode.
    assert_eq!(profile.standard_transparency_child(), None);
    profile.modes.push((7, 6));
    assert_eq!(profile.anc_slot(2), Some(12));
    assert_eq!(profile.standard_transparency_child(), Some(4));
    assert_eq!(profile.anc_slot(6), Some(7));
    profile.modes.remove(1);
    assert_eq!(profile.standard_transparency_child(), None);
}

#[test]
fn layered_priority_l2_replaces_l1_and_l3_overrides_l2() {
    // Feed a cloud L2 update where:
    // 1. 067410 (Enco X3) removes wearDetection and changes EQ to a single new slot 9.
    //    L2 must replace L1a wholesale (removing switch 0x04 and old EQ slots),
    //    while L3 still adds the Focus bit to the triple-press menu (style 18).
    // 2. 06FE10 (brand-new Enco X5) is added solely from L2 cloud.
    let cloud_json = r#"{
        "compatVersionCode": 117006099,
        "compatWhiteList": [
            {
                "id": "067410",
                "name": "OPPO Enco X3",
                "function": {
                    "wearDetection": 0,
                    "equalizer": 4,
                    "equalizerMode": [{"protocolIndex": 9, "modeType": 44, "minFirmVersion": 150}],
                    "control": [{"action": 18, "support": 8801}]
                }
            },
            {
                "id": "06fe10",
                "name": "OPPO Enco X5",
                "children": [{"name": "OPPO Enco Nova"}],
                "function": {
                    "wearDetection": 1,
                    "bassEngineSupport": 1,
                    "utcTimeZone": 1,
                    "spatialTypes": [0, 1, 2],
                    "customEqualizer": 1,
                    "customEqFrequency": [31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000],
                    "multiConnectFunctions": [{"functionType": "setPriorityDevice"}],
                    "noiseReductionMode": [
                        {"protocolIndex": 1, "modeType": 5, "childrenMode": [
                            {"protocolIndex": 7, "modeType": 7},
                            {"protocolIndex": 4, "modeType": 4}
                        ]},
                        {"protocolIndex": 0, "modeType": 1},
                        {"protocolIndex": 2, "modeType": 2}
                    ],
                    "equalizerMode": [{"protocolIndex": 0, "modeType": 26}],
                    "longPressType": 8833,
                    "control": [{"action": 16, "support": 516}, {"action": 20}],
                    "callControl": [{"action": 32, "support": 524800}]
                }
            }
        ]
    }"#;

    let (ver, compat, incoming) = parse_heymelody_document(cloud_json, 2610130001).unwrap();
    let state = compose_catalog(&BUILTIN, Some((incoming, ver, compat)));
    assert_eq!(state.info.source, "heymelody");
    assert_eq!(state.info.version, 2610130001);
    assert_eq!(state.info.cloud_only_count, 1);
    assert_eq!(state.info.model_count, 138);

    // L2 replaced L1a wholesale for 067410 (old switch 0x04 and old EQ slot 0 are gone)...
    let x3 = &state.by_id["067410"];
    assert!(!x3.switches.contains(&0x04));
    assert_eq!(x3.eq.len(), 1);
    assert_eq!(x3.eq[0].slot, 9);
    // L3 restores the system-only entries without enabling the AI actions.
    assert!(x3.has("bass"));
    assert!(x3.has("posture"));
    for id in [13, 15, 29] {
        assert!(x3.l3_switches.contains(&id));
    }
    assert_eq!(x3.gesture_spec("").unwrap().normal[0].mask, 8801 | 65536);

    // Brand-new L2 cloud model works cleanly with full traits & aliases.
    let x5 = &state.by_id["06FE10"];
    assert_eq!(x5.name, "OPPO Enco X5");
    assert_eq!(x5.aliases, vec!["OPPO Enco Nova"]);
    assert!(x5.has("eq10"));
    assert!(x5.has("spatial"));
    assert!(x5.has("bass"));
    assert!(x5.has("host"));
    assert!(x5.has("tz"));
}

#[test]
fn focus_overlay_preserves_app_menus_and_fills_only_normal_triple_press_rows() {
    let profiles = compose_catalog(&BUILTIN, None);
    for id in ["06EC10", "067814", "067410", "064014"] {
        let original = BUILTIN.snapshot.iter().find(|p| p.id == id).unwrap();
        let app_menu = original.gesture_spec("").unwrap();
        let menu = profiles.by_id[id].gesture_spec("").unwrap();
        let native = matches!(id, "06EC10" | "067814");
        assert_eq!(menu.calls, app_menu.calls);
        assert_eq!(menu.normal.len(), app_menu.normal.len());
        let triple = app_menu.normal.iter().find(|r| r.style == 18).unwrap();
        assert_eq!(triple.mask & 65536 != 0, native);
        for (before, after) in app_menu.normal.iter().zip(&menu.normal) {
            assert_eq!(before.style, after.style);
            let extra = if before.style == 18 { 65536 } else { 0 };
            assert_eq!(after.mask, before.mask | extra);
        }

        let mut cloud = translate_heymelody_entry(&serde_json::json!({
            "id": id, "name": original.name,
            "function": {
                "control": [{"action": 17, "support": 512}],
                "callControl": [{"action": 18, "support": 512}],
                "controlList": [{"version": 100, "control": [
                    {"action": 18, "ear": 1, "support": 32},
                    {"action": 18, "ear": 2, "support": 64}
                ]}]
            }
        }))
        .unwrap();
        apply_override(&mut cloud, &BUILTIN.overrides[id]);
        let old = cloud.gesture_spec("99").unwrap();
        assert_eq!(old.normal.len(), 1);
        assert_eq!(old.normal[0].mask, 512);
        assert_eq!(old.calls[0].mask, 512);
        let new = cloud.gesture_spec("100").unwrap();
        assert_eq!(new.calls, old.calls);
        assert_eq!(new.normal[0].mask, 32 | 65536);
        assert_eq!(new.normal[1].mask, 64 | 65536);
    }
}

#[test]
fn system_catalog_distinguishes_camera_phone_audio_and_earbud_zen() {
    let profiles = &compose_catalog(&BUILTIN, None).by_id;
    let count =
        |predicate: fn(&Profile) -> bool| profiles.values().filter(|p| predicate(p)).count();
    assert_eq!(count(|p| p.switches.contains(&13)), 88);
    assert_eq!(count(|p| p.has("whiteNoise")), 12);
    assert_eq!(count(|p| p.switches.contains(&15)), 8);
    assert_eq!(count(|p| p.has("offlineZen")), 4);
    assert_eq!(
        count(|p| p.has("whiteNoise") && p.switches.contains(&15)),
        2
    );
    // clickTakePicNew shares the normal camera switch.
    for id in ["061410", "061810", "061C10"] {
        assert!(profiles[id].l3_switches.contains(&13));
    }
    assert!(!profiles["060C14"].switches.contains(&13));
    assert!(!profiles["067410"].has("whiteNoise"));
}

#[test]
fn firmware_selects_the_matching_gesture_menu() {
    let air2 = PROFILES.iter().find(|p| p.id == "063410").unwrap();
    for firmware in ["", "119"] {
        assert!(!air2
            .gesture_spec(firmware)
            .unwrap()
            .normal
            .iter()
            .any(|r| r.style == 1));
    }
    assert!(air2
        .gesture_spec("120")
        .unwrap()
        .normal
        .iter()
        .any(|r| r.style == 1));
    let buds = PROFILES.iter().find(|p| p.id == "061414").unwrap();
    let double_tap = |firmware| {
        buds.gesture_spec(firmware)
            .unwrap()
            .normal
            .iter()
            .find(|r| r.style == 2)
            .unwrap()
            .mask
    };
    assert_eq!(double_tap("107"), 613);
    assert_eq!(double_tap("108"), 8805);
}

#[test]
fn downloaded_slots_must_fit_the_wire_representation() {
    let entry = serde_json::json!({
        "id": "06FE10", "name": "OPPO Enco Future", "function": {
            "noiseReductionMode": [
                {"protocolIndex": 32, "modeType": 5},
                {"protocolIndex": 1, "modeType": 5, "childrenMode": [
                    {"protocolIndex": 255, "modeType": 7},
                    {"protocolIndex": 7, "modeType": 7}
                ]}
            ],
            "equalizerMode": [
                {"protocolIndex": -1, "modeType": 1},
                {"protocolIndex": 256, "modeType": 2},
                {"protocolIndex": 0, "modeType": 1}
            ]
        }
    });
    let p = translate_heymelody_entry(&entry).unwrap();
    assert_eq!(p.modes, vec![(1, 5), (7, 7)]);
    assert_eq!(p.eq.iter().map(|e| e.slot).collect::<Vec<_>>(), vec![0]);
}
