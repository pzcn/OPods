//! Normalized device facts. A profile narrows what may be queried, never grants write access.
use std::{collections::BTreeMap, sync::LazyLock};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct EqPreset {
    pub slot: i32,
    pub mode: i32,
    pub min_fw: u32,
}

#[derive(Debug)]
pub struct Profile {
    pub id: &'static str,
    pub name: &'static str,
    pub switches: Vec<u8>,
    /// For repeated modes the group slot precedes its explicit child.
    pub modes: Vec<(u8, i32)>,
    pub eq: Vec<EqPreset>,
    flags: &'static str,
}
impl Profile {
    pub fn has(&self, flag: &str) -> bool {
        self.flags.split_ascii_whitespace().any(|x| x == flag)
    }
    pub fn realme(&self) -> bool {
        self.name.starts_with("realme ")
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

pub static PROFILES: LazyLock<Vec<Profile>> = LazyLock::new(|| {
    include_str!("profiles.txt")
        .lines()
        .filter(|l| !l.starts_with('#') && !l.is_empty())
        .map(|l| {
            let mut s = l.split('|');
            let id = s.next().unwrap();
            let name = s.next().unwrap();
            let query = s.next().unwrap();
            let mut switches = (0..query.len())
                .step_by(2)
                .map(|i| u8::from_str_radix(&query[i..i + 2], 16).unwrap())
                .collect::<Vec<_>>();
            let modes = s
                .next()
                .unwrap()
                .split(',')
                .filter_map(|entry| entry.split_once('='))
                .map(|(slot, mode)| (slot.parse().unwrap(), mode.parse().unwrap()))
                .collect();
            let eq = s
                .next()
                .unwrap()
                .split(',')
                .filter(|part| !part.is_empty())
                .map(|part| {
                    let (main, min_fw) = match part.split_once('@') {
                        Some((head, tail)) => (head, tail.parse().unwrap()),
                        None => (part, 0),
                    };
                    let (slot, mode) = match main.split_once('=') {
                        Some((a, b)) => (a.parse().unwrap(), b.parse().unwrap()),
                        None => (main.parse().unwrap(), 0),
                    };
                    EqPreset { slot, mode, min_fw }
                })
                .collect();
            let flags = s.next().unwrap();
            if flags.split_whitespace().any(|f| f == "wind") && !switches.contains(&26) {
                switches.push(26)
            }
            Profile {
                id,
                name,
                switches,
                modes,
                eq,
                flags,
            }
        })
        .collect()
});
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
pub fn resolve(product: &str, name: &str) -> Option<&'static Profile> {
    let profile = PROFILES.iter().find(|m| m.id == product)?;
    let norm = |s: &str| {
        s.chars()
            .filter(|c| c.is_alphanumeric() || *c == '+')
            .flat_map(char::to_lowercase)
            .collect::<String>()
    };
    let label = norm(name);
    if product == "060C12" && label != "realmebudsq2s" {
        return None;
    }
    let matched =
        |m: &Profile| norm(m.name) == label || norm(m.name.trim_start_matches("OPPO ")) == label;
    if PROFILES.iter().any(matched) && !matched(profile) {
        return None;
    }
    Some(profile)
}

#[test]
fn transparency_follows_declared_order_even_when_slots_are_remapped() {
    let mut profile = Profile {
        id: "",
        name: "",
        switches: vec![9],
        modes: vec![(12, 2), (4, 2)],
        eq: vec![],
        flags: "",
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
