//! On-demand earbud history. Only the command names and transport are documented
//! by the catalog. Do not infer units from raw diagnostic counters or voltages.
use super::{Device, Query};
use serde::Serialize;
use serde_json::{Map, Value};

pub(super) const CMD: u16 = 0x0f03;
pub(super) enum History {
    Health,
    Drop,
    Charge,
}

// Do not include the active ear_bat_fast_drop test.
pub(super) static READS: [History; 3] = [History::Health, History::Drop, History::Charge];

impl History {
    fn command(&self) -> &'static str {
        match self {
            Self::Health => "get_ear_health_history",
            Self::Drop => "get_ear_bat_fast_drop_history",
            Self::Charge => "get_earbuds_charge_history",
        }
    }

    fn key(&self) -> &'static str {
        match self {
            Self::Health => "health",
            Self::Drop => "fastDrop",
            Self::Charge => "charge",
        }
    }

    pub(super) fn query(&self) -> Query {
        read_query(self.command())
    }
}

pub(super) fn read_query(command: &'static str) -> Query {
    Query {
        cmd: CMD,
        data: format!(r#"{{"cmd":"{command}"}}"#).into_bytes(),
        log: false,
    }
}

pub(super) fn is_request(query: &Query, cmd: &str) -> bool {
    query
        .data
        .strip_prefix(br#"{"cmd":""#)
        .and_then(|s| s.strip_suffix(br#""}"#))
        == Some(cmd.as_bytes())
}

#[derive(Debug, Clone, Default, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct BatteryRecord {
    #[serde(skip_serializing_if = "Option::is_none")]
    side: Option<&'static str>,
    #[serde(skip_serializing_if = "Option::is_none")]
    timestamp_seconds: Option<u64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    health_percent: Option<u8>,
    #[serde(skip_serializing_if = "Option::is_none")]
    cycles: Option<u64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    start_percent: Option<u8>,
    #[serde(skip_serializing_if = "Option::is_none")]
    end_percent: Option<u8>,
    #[serde(skip_serializing_if = "Option::is_none")]
    drop_percent: Option<u8>,
    #[serde(skip_serializing_if = "Option::is_none")]
    duration_seconds: Option<u64>,
}

type Object = Map<String, Value>;

fn number(fields: &Object, keys: &[&str]) -> Option<u64> {
    keys.iter().find_map(|k| fields.get(*k)?.as_u64())
}

fn percent(fields: &Object, keys: &[&str]) -> Option<u8> {
    number(fields, keys).filter(|&n| n <= 100).map(|n| n as u8)
}

fn record(kind: &History, fields: &Object, side: Option<&'static str>) -> Option<BatteryRecord> {
    let mut row = BatteryRecord {
        side,
        timestamp_seconds: number(fields, &["timestampSeconds", "timestamp_seconds"])
            .or_else(|| number(fields, &["timestampMs", "timestamp_ms"]).map(|ms| ms / 1000))
            .filter(|t| (946684800..4102444800).contains(t)),
        ..Default::default()
    };
    match kind {
        History::Health => {
            row.health_percent = percent(
                fields,
                &[
                    "healthPercent",
                    "health_percent",
                    "sohPercent",
                    "soh_percent",
                ],
            );
            row.cycles =
                number(fields, &["cycles", "cycleCount", "cycle_count"]).filter(|&v| v < 65535);
            if row.health_percent.is_none() && row.cycles.is_none() {
                return None;
            }
        }
        History::Drop | History::Charge => {
            let start = percent(fields, &["startPercent", "start_percent"]);
            let end = percent(fields, &["endPercent", "end_percent"]);
            if matches!(kind, History::Drop) {
                row.drop_percent =
                    percent(fields, &["dropPercent", "drop_percent"]).filter(|&v| v > 0);
            }
            if let (Some(a), Some(b)) = (start, end) {
                match kind {
                    History::Charge if b > a => {}
                    History::Drop if a > b && row.drop_percent.is_none_or(|v| v == a - b) => {}
                    _ => return None,
                }
                row.start_percent = start;
                row.end_percent = end;
            } else if row.drop_percent.is_none() {
                return None;
            }
            row.duration_seconds = number(fields, &["durationSeconds", "duration_seconds"])
                .filter(|&v| v > 0 && v <= i32::MAX as u64);
        }
    }
    Some(row)
}

pub(super) fn failed(fields: &Object) -> bool {
    fields.iter().any(|(key, v)| match key.as_str() {
        "success" | "ok" => v != true && v != 1,
        "error" | "err" | "errno" | "errorCode" | "error_code" | "code" | "ret" => {
            !v.is_null() && v != 0 && v != "0" && v != false && v != ""
        }
        "status" | "result" if !v.is_object() && !v.is_array() => {
            v != 0 && v != "0" && v != "ok" && v != "success" && v != true
        }
        _ => false,
    })
}

fn collect(
    kind: &History,
    node: &Value,
    side: Option<&'static str>,
    rows: &mut Vec<BatteryRecord>,
    depth: u8,
) {
    if depth > 6 || rows.len() >= 64 {
        return;
    }
    match node {
        Value::Array(items) => {
            for item in items {
                collect(kind, item, side, rows, depth + 1);
            }
        }
        Value::Object(fields) => {
            if failed(fields) || fields.get("cmd").is_some_and(|v| v != kind.command()) {
                return;
            }
            let side = match fields
                .get("earside")
                .or_else(|| fields.get("side"))
                .and_then(Value::as_str)
            {
                Some("left" | "L" | "l") => Some("left"),
                Some("right" | "R" | "r") => Some("right"),
                _ => side,
            };
            if let Some(row) = record(kind, fields, side) {
                rows.push(row);
                return;
            }
            for (key, value) in fields {
                let ear = match key.as_str() {
                    "data" | "history" | "records" | "list" | "result" => side,
                    "left" | "L" => Some("left"),
                    "right" | "R" => Some("right"),
                    _ => continue,
                };
                collect(kind, value, ear, rows, depth + 1);
            }
        }
        _ => {}
    }
}

pub(super) fn apply(device: &mut Device, query: &Query, reply: &[u8]) {
    let [0, body @ ..] = reply else { return };
    let Some(kind) = READS.iter().find(|h| is_request(query, h.command())) else {
        return;
    };
    let Ok(value) = serde_json::from_slice::<Value>(body) else {
        return;
    };
    let mut rows = Vec::new();
    collect(kind, &value, None, &mut rows, 0);
    if !rows.is_empty() {
        if rows.iter().all(|r| r.timestamp_seconds.is_some()) {
            rows.sort_by_key(|r| std::cmp::Reverse(r.timestamp_seconds));
        }
        device.earbud_battery.insert(kind.key(), rows);
    }
}
