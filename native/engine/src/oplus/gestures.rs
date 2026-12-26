//! Model menus restrict the writable choices. Only the current headset can
//! supply a binding, and every write must preserve the full raw table.
use super::*;

#[cfg(test)]
mod tests;

const MAIN: u8 = 1;
const CALL: u8 = 6;
const HOLD: u8 = 4;
const SLIDE: u8 = 5;
const ANC: u32 = 128;
const NONE: u32 = 512;
const FOCUS: u32 = 1 << 16;
// Bits in the source menu are not firmware function numbers. Unknown bits
// (including actions requiring a phone-side service) grant no write access.
const ACTIONS: &[(u32, i32)] = &[
    (NONE, 0),
    (4, 1),
    (1, 3),
    (32, 5),
    (64, 6),
    (1024, 7),
    (ANC, 8),
    (256, 9),
    (2048, 10),
    (8, 11),
    (16, 12),
    (4096, 13),
    (8192, 17),
    (FOCUS, 18),
    (32768, 22),
];
const CALL_ACTIONS: &[(u32, i32)] = &[(NONE, 0), (262144, 28), (524288, 29)];
const PHONE_LINK_ACTIONS: &[(u32, i32)] = &[(1048576, 26), (2097152, 27)];
const PHONE_LINK_CALL_ACTIONS: &[(u32, i32)] = &[(131072, 25)];

#[derive(Default)]
struct Rules {
    masks: BTreeMap<(u8, u8), u32>,
    cycle: bool,
    min_modes: Option<u32>,
    per_ear: bool,
    grouped_levels: bool,
    hold_volume: bool,
    old_tracks: bool,
    button5: bool,
}

impl Rules {
    fn from_spec(spec: &catalog::GestureSpec) -> Self {
        let flag = |name: &str| spec.traits.iter().any(|v| v == name);
        let hold = spec.hold_mask;
        let mut rules = Self {
            per_ear: hold != 0,
            grouped_levels: flag("holdAncOne"),
            hold_volume: flag("holdVolume"),
            old_tracks: flag("oldTrackBytes"),
            button5: flag("button5"),
            ..Default::default()
        };
        for (group, entries) in [(MAIN, &spec.normal), (CALL, &spec.calls)] {
            for entry in entries {
                // Styles describe the vendor UI. Only translate styles with a
                // known wire action, never the instructional rows in that UI.
                let action = match entry.style {
                    n @ 1..=6 => n,
                    16 | 28 | 32 => 1,
                    17 | 26 | 29 | 33 | 36 => 2,
                    18 | 30 | 34 => 3,
                    11 | 20 | 27 => {
                        rules.cycle = true;
                        rules.min_modes = entry.min_selected;
                        HOLD
                    }
                    22 | 31 | 35 => 6,
                    _ => continue,
                };
                let mut mask = entry.mask;
                if group == MAIN && action == HOLD && rules.cycle {
                    mask = if hold == 0 { ANC } else { hold };
                }
                rules.masks.insert((group, action), mask);
            }
        }
        rules
    }
}

pub(super) fn key([side, group, action, _]: &[u8; 4]) -> String {
    format!("gesture.{side}.{group}.{action}")
}

impl Oplus {
    fn rules(&self) -> Option<Rules> {
        self.profile
            .as_deref()?
            .gesture_spec(&self.state.firmware)
            .map(Rules::from_spec)
    }

    pub(super) fn can_edit_gestures(&self) -> bool {
        self.bit(3)
            && !self.has("old")
            && !self.has("legacy")
            && self
                .rules()
                .is_some_and(|r| !r.masks.is_empty() && !r.button5)
    }

    pub(super) fn has_cycle(&self) -> bool {
        self.rules().is_some_and(|r| r.cycle)
            && self.profile.as_deref().is_some_and(|p| !p.modes.is_empty())
    }

    pub(super) fn has_hold_volume(&self) -> bool {
        self.bit(7) && self.rules().is_some_and(|r| r.hold_volume)
    }

    pub(super) fn per_ear_cycle(&self) -> bool {
        self.rules().is_some_and(|r| r.per_ear)
    }

    pub(super) fn cycle_read(&self, right: bool) -> Query {
        // Kind 1 is shared. Some devices expose a second experimental
        // selector (2). Models with independent holds use kinds 3 and 4.
        let first = if self.per_ear_cycle() { 3 } else { 1 };
        Query {
            cmd: 0x10c,
            data: vec![2, first + u8::from(right)],
            log: false,
        }
    }

    // UI bits are stable across products. Wire bits come from the device's
    // own top-level slots; never include ANC strength or voice submodes.
    fn cycle_bits(&self, raw: u32) -> Vec<(i32, u32)> {
        let Some(p) = self.profile.as_deref() else {
            return vec![];
        };
        let mut bits = Vec::new();
        let grouped = self.rules().is_some_and(|r| r.grouped_levels);
        let modes: &[(i32, i32)] = if p.anc_slot(5).is_none() && !grouped {
            &[(1, 1), (4, 2), (8, 4), (16, 3)]
        } else {
            &[(1, 1), (2, 5), (4, 2), (2048, 10)]
        };
        for &(bit, mode) in modes {
            let slot = if grouped && mode == 5 {
                // Preserve the selected ANC level when changing another bit.
                let levels = [7, 4, 3];
                levels
                    .iter()
                    .filter_map(|&level| p.anc_slot(level))
                    .find(|slot| raw & (1u32 << slot) != 0)
                    .or_else(|| {
                        self.state
                            .value("anc")
                            .filter(|v| levels.contains(v))
                            .and_then(|v| p.anc_slot(v))
                    })
                    .or_else(|| p.anc_slot(7))
            } else {
                p.anc_slot(mode)
            };
            if let Some(slot) = slot {
                bits.push((bit, 1u32 << slot));
            }
        }
        bits
    }

    pub(super) fn cycle_wire_mask(&self, right: bool, value: i32) -> Option<u32> {
        let raw = self.cycles[usize::from(right)]?;
        Some(
            self.cycle_bits(raw)
                .iter()
                .filter(|(bit, _)| value & bit != 0)
                .fold(0, |mask, (_, slot)| mask | slot),
        )
    }

    pub(super) fn valid_cycle_mask(&self, raw: u32) -> bool {
        let allowed = self
            .cycle_bits(raw)
            .iter()
            .fold(0, |mask, (_, slot)| mask | slot);
        self.has_cycle() && raw != 0 && raw & !allowed == 0
    }

    pub(super) fn apply_cycle(&mut self, kind: u8, raw: u32) -> bool {
        let index = match (self.per_ear_cycle(), kind) {
            (false, 1) | (true, 3) => 0,
            (false, 2) if self.probe.enabled.contains("cycleRight") => 1,
            (true, 4) => 1,
            _ => return false,
        };
        if !self.valid_cycle_mask(raw) {
            return false;
        }
        self.cycles[index] = Some(raw);
        self.sync_gestures();
        true
    }

    fn sync_cycles(&mut self) {
        let Some(rules) = self.rules().filter(|r| r.cycle) else {
            return;
        };
        let oneplus = self
            .profile
            .as_deref()
            .is_some_and(|p| p.name.starts_with("OnePlus "));
        let min = rules
            .min_modes
            .unwrap_or(if oneplus || rules.per_ear { 2 } else { 1 });
        for (index, name) in ["cycle", "cycleRight"].into_iter().enumerate() {
            self.state.controls.remove(name);
            let Some(raw) = self.cycles[index] else {
                continue;
            };
            if rules.per_ear
                && self.keys.iter().any(|&[side, group, action, function]| {
                    side == index as u8 + 1 && group == MAIN && action == HOLD && function != 8
                })
            {
                continue;
            }
            let mut value = 0;
            let mut options = vec![0i32];
            for (bit, slot) in self.cycle_bits(raw) {
                if raw & slot != 0 {
                    value |= bit;
                }
                for i in 0..options.len() {
                    options.push(options[i] | bit);
                }
            }
            options.retain(|mask| mask.count_ones() >= min);
            self.state.controls.insert(
                name.to_owned(),
                Control {
                    value,
                    options,
                    per_ear: rules.per_ear,
                    ..Default::default()
                },
            );
        }
    }

    pub(super) fn gestures(&mut self, b: &[u8]) -> bool {
        let Some((&count, bytes)) = b.split_first() else {
            return false;
        };
        if !(1..=32).contains(&count) || bytes.len() != usize::from(count) * 4 {
            return false;
        }
        let (rows, _) = bytes.as_chunks::<4>();
        if rows
            .iter()
            .enumerate()
            .any(|(i, r)| rows[..i].iter().any(|v| v[..3] == r[..3]))
        {
            return false;
        }
        self.keys = rows.to_vec();
        self.state.raw_gestures = self.keys.clone();
        self.sync_gestures();
        true
    }

    pub(super) fn gesture_write(&self, target: &str, value: u8) -> Option<Vec<u8>> {
        let index = self.keys.iter().position(|row| key(row) == target)?;
        let mut data = Vec::with_capacity(1 + self.keys.len() * 4);
        data.push(self.keys.len() as u8);
        data.extend_from_slice(self.keys.as_flattened());
        data[1 + index * 4 + 3] = value;
        Some(data)
    }

    pub(super) fn sync_gestures(&mut self) {
        self.sync_cycles();
        self.state
            .controls
            .retain(|k, _| !k.starts_with("gesture."));
        let rules = self.rules();
        let table = rules.as_ref().filter(|r| !r.masks.is_empty() && !r.button5);
        let editable = self.can_edit_gestures();
        let hidden = editable && self.probe.enabled.contains("hiddenGestures");
        let expanded = editable && self.probe.enabled.contains("gestures");
        let phone_link = editable && self.probe.enabled.contains("phoneLinkGestures");
        let anc = self.bit(8) && self.profile.as_deref().is_some_and(|p| !p.modes.is_empty());
        for row @ &[side, group, action, function] in &self.keys {
            if !matches!(side, 1 | 2 | 4)
                || !(1..=6).contains(&action)
                || !(matches!(group, MAIN | CALL)
                    || (group == 5 && rules.as_ref().is_some_and(|r| r.button5)))
            {
                continue;
            }
            let declared = table.and_then(|r| r.masks.get(&(group, action))).copied();
            let experimental = table.is_some() && declared.is_none();
            if experimental && !hidden {
                continue;
            }
            let mut mask = declared.unwrap_or_default();
            let fixed_cycle = group == MAIN && action == HOLD && mask == ANC;
            // The cycle selector already displays this binding. Keep a row for
            // an unexpected current value or if the cycle read was unavailable.
            if fixed_cycle && !expanded && function == 8 && self.state.value("cycle").is_some() {
                continue;
            }
            let actions = if group == CALL { CALL_ACTIONS } else { ACTIONS };
            let fixed_call = group == CALL && declared.is_some() && mask & NONE == 0;
            if phone_link && !fixed_call && action == 3 {
                if group == MAIN {
                    if self.bit(21) {
                        mask |= FOCUS;
                    }
                    if self.bit(58) {
                        mask |= 1048576 | 2097152;
                    }
                } else if group == CALL && self.bit(55) {
                    mask |= 131072;
                }
            }
            if expanded && !fixed_call {
                mask |= match (group, action) {
                    (CALL, _) => {
                        let extra = NONE | 262144 | 524288;
                        if phone_link && action == 3 {
                            extra | 131072
                        } else {
                            extra
                        }
                    }
                    (MAIN, SLIDE) => NONE | 1024 | 2048,
                    (MAIN, _) => {
                        let mut extra = NONE | 1 | 8 | 16 | 4096 | 8192 | ANC;
                        if action <= 3 {
                            extra |= 4 | 32 | 64;
                        }
                        if phone_link && action == 3 {
                            extra |= FOCUS | 1048576 | 2097152;
                        }
                        extra
                    }
                    _ => 0,
                };
            }
            // Without an explicit user unlock, only an advertised normal
            // triple press on a Zen-capable headset can start phone audio.
            let supports_focus = group == MAIN && action == 3 && self.bit(21);
            if !phone_link && !supports_focus {
                mask &= !FOCUS;
            }
            if !anc {
                mask &= !ANC;
            }
            let extra_actions: &[(u32, i32)] = if !phone_link {
                &[]
            } else if group == CALL {
                PHONE_LINK_CALL_ACTIONS
            } else {
                PHONE_LINK_ACTIONS
            };
            let mut options = if !editable || fixed_call {
                Vec::new()
            } else {
                actions
                    .iter()
                    .chain(extra_actions.iter())
                    .filter_map(|&(bit, id)| (mask & bit != 0).then_some(id))
                    .collect()
            };
            // Do not offer a one-way "disable" for an unsupported phone action.
            if options == [0] || options == [i32::from(function)] {
                options.clear();
            }
            self.state.controls.insert(
                key(row),
                Control {
                    value: function.into(),
                    options,
                    experimental,
                    old_tracks: rules.as_ref().is_some_and(|r| r.old_tracks),
                    ..Default::default()
                },
            );
        }
    }
}
