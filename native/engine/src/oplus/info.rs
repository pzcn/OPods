//! Optional, page-scoped reads. No diagnostic mode switch, active test or raw
//! response is exposed to the UI, saved device inventory or power chart.
use super::{battery, Query};
use serde::Serialize;
use serde_json::Value;
use std::collections::{BTreeMap, VecDeque};

pub(super) const IDENTITY: u16 = 0x0117;

#[derive(Clone, Default, PartialEq, Debug, Serialize)]
pub struct EarbudInfo {
    #[serde(skip_serializing_if = "Option::is_none")]
    identity: Option<Identity>,
    #[serde(skip_serializing_if = "BTreeMap::is_empty")]
    readings: BTreeMap<&'static str, Reading>,
}

impl EarbudInfo {
    pub(crate) fn is_empty(&self) -> bool {
        self.identity.is_none() && self.readings.is_empty()
    }
}

#[derive(Clone, Default, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
struct Identity {
    #[serde(skip_serializing_if = "Option::is_none")]
    brand: Option<u8>,
    #[serde(skip_serializing_if = "Option::is_none")]
    left_sn: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    right_sn: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    box_sn: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    model: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    product_date: Option<String>,
}

impl std::fmt::Debug for Identity {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("Identity").finish_non_exhaustive()
    }
}

fn text(bytes: &[u8]) -> Option<String> {
    let value = std::str::from_utf8(bytes)
        .ok()?
        .trim_end_matches('\0')
        .trim();
    if value.is_empty()
        || value.len() > 64
        || value.chars().any(char::is_control)
        || !value.chars().any(char::is_alphanumeric)
        || value.bytes().all(|b| b == b'0' || b == b'F' || b == b'f')
        || matches!(
            value.to_ascii_lowercase().as_str(),
            "unknown" | "null" | "n/a"
        )
    {
        return None;
    }
    Some(value.to_owned())
}

fn identity(reply: &[u8]) -> Option<Identity> {
    let [0, count, data @ ..] = reply else {
        return None;
    };
    let mut rest = data;
    let mut id = Identity::default();
    for _ in 0..*count {
        let [kind, low, high, tail @ ..] = rest else {
            return None;
        };
        let (value, next) = tail.split_at_checked(u16::from_le_bytes([*low, *high]) as usize)?;
        rest = next;
        match *kind {
            1 => id.brand = value.first().copied().filter(|&b| b != 255),
            2 => id.left_sn = text(value),
            3 => id.right_sn = text(value),
            4 => id.box_sn = text(value),
            5 => id.model = text(value),
            6 => {
                id.product_date = text(value).filter(|s| {
                    s.chars()
                        .all(|c| c.is_ascii_digit() || matches!(c, '-' | '/' | '.'))
                        && matches!(s.chars().filter(char::is_ascii_digit).count(), 6 | 8)
                })
            }
            _ => {}
        }
    }
    (rest.is_empty() && id != Identity::default()).then_some(id)
}

#[derive(Clone, Default, PartialEq, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
struct Reading {
    #[serde(skip_serializing_if = "Option::is_none")]
    voltage_mv: Option<u16>,
    #[serde(skip_serializing_if = "Option::is_none")]
    percent: Option<u8>,
    #[serde(skip_serializing_if = "Option::is_none")]
    temperature_c: Option<f64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    temperature_range_c: Option<[f64; 2]>,
    #[serde(skip_serializing_if = "Option::is_none")]
    rssi: Option<i8>,
}

#[derive(Clone, Copy)]
enum Metric {
    Charge,
    Temperature,
    History,
    Signal,
}

// The system catalog provides the names and ranges, not a guarantee that
// a given firmware implements a command or a specific JSON layout.
const READS: &[(&str, &str, Metric)] = &[
    ("get_earbuds_charge", "buds", Metric::Charge),
    ("get_box_charge", "box", Metric::Charge),
    ("get_earbuds_temp", "buds", Metric::Temperature),
    ("get_box_temp", "box", Metric::Temperature),
    ("get_box_usb_temp", "usb", Metric::Temperature),
    ("get_tws_rssi", "buds", Metric::Signal),
    ("get_earbuds_temp_history", "buds", Metric::History),
    ("get_box_temp_history", "box", Metric::History),
    ("get_box_usb_temp_history", "usb", Metric::History),
];

pub(super) fn reads(has_identity: bool) -> VecDeque<Query> {
    let mut queue = VecDeque::new();
    if has_identity {
        queue.push_back(Query {
            cmd: IDENTITY,
            data: vec![6, 1, 2, 3, 4, 5, 6],
            log: false,
        });
    }
    queue.extend(READS.iter().map(|&(cmd, _, _)| battery::read_query(cmd)));
    queue
}

fn collect(
    info: &mut EarbudInfo,
    command: &str,
    metric: Metric,
    part: &'static str,
    node: &Value,
    depth: u8,
) {
    if depth > 6 {
        return;
    }
    if let Some(items) = node.as_array() {
        for item in items.iter().take(128) {
            collect(info, command, metric, part, item, depth + 1);
        }
        return;
    }
    let Some(fields) = node.as_object() else {
        return;
    };
    if battery::failed(fields) || fields.get("cmd").is_some_and(|v| v != command) {
        return;
    }
    let side = fields.get("earside").or_else(|| fields.get("side"));
    let part = match (part, side.and_then(Value::as_str)) {
        ("buds", Some("left" | "l" | "L")) => "left",
        ("buds", Some("right" | "r" | "R")) => "right",
        (_, Some(name)) if name == part => part,
        _ if side.is_some() => return,
        _ => part,
    };
    let number = |keys: &[&str]| keys.iter().find_map(|k| fields.get(*k)?.as_i64());
    match metric {
        Metric::Charge => {
            if let Some(mv @ 2000..=5000) = number(&["vol", "voltageMv", "voltage_mv"]) {
                info.readings.entry(part).or_default().voltage_mv = Some(mv as u16);
            }
            if let Some(p @ 1..=100) = number(&["per", "percent", "battery_percent"]) {
                info.readings.entry(part).or_default().percent = Some(p as u8);
            }
        }
        Metric::Temperature | Metric::History => {
            let temp = [
                "temp",
                "temperature",
                "temperatureC",
                "temperature_c",
                "temp_c",
            ]
            .iter()
            .find_map(|k| fields.get(*k)?.as_f64());
            if let Some(t) = temp.filter(|t| (-40.0..=100.0).contains(t)) {
                let reading = info.readings.entry(part).or_default();
                if matches!(metric, Metric::History) {
                    let range = reading.temperature_range_c.get_or_insert([t, t]);
                    range[0] = range[0].min(t);
                    range[1] = range[1].max(t);
                } else {
                    reading.temperature_c = Some(t);
                }
            }
        }
        Metric::Signal => {
            if let Some(dbm @ -126..=-1) = number(&["rssi", "tws_rssi", "rssiDbm"]) {
                info.readings.entry(part).or_default().rssi = Some(dbm as i8);
            }
        }
    }
    for (key, value) in fields {
        let child = match key.as_str() {
            "data" | "records" | "list" | "result" => part,
            "history" if matches!(metric, Metric::History) => part,
            "left" | "L" | "l" if part == "buds" => "left",
            "right" | "R" | "r" if part == "buds" => "right",
            "box" | "usb" | "buds" if key == part => part,
            _ => continue,
        };
        collect(info, command, metric, child, value, depth + 1);
    }
}

pub(super) fn apply(info: &mut EarbudInfo, query: &Query, reply: &[u8]) {
    if query.cmd == IDENTITY {
        info.identity = identity(reply);
        return;
    }
    let Some(&(cmd, part, metric)) = READS
        .iter()
        .find(|&&(cmd, _, _)| battery::is_request(query, cmd))
    else {
        return;
    };
    if let [0, body @ ..] = reply {
        if let Ok(value) = serde_json::from_slice::<Value>(body) {
            collect(info, cmd, metric, part, &value, 0);
        }
    }
}
