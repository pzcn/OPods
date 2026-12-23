//! Synchronous, versioned JNI entry. Android owns the service and serializes calls.
//! No raw handles or JVM references are retained between calls.
use jni::{
    objects::{JByteArray, JClass, JString},
    sys::{jlong, jstring},
    JNIEnv,
};
use opods_core::{oplus::Oplus, testkit::Preview, Driver, Event, Probe};
use serde_json::Value;
use std::sync::Mutex;

static ACTIVE: Mutex<Option<(i64, Box<dyn Driver>)>> = Mutex::new(None);

fn exchange(id: i64, request: &str, bytes: &[u8], now: u64) -> Option<String> {
    let req: Value = serde_json::from_str(request).ok()?;
    if req.get("v")?.as_u64() != Some(1) {
        return None;
    }
    let op = req.get("op")?.as_str()?;
    // The history worker owns the serialized model per device. It must never
    // acquire the radio session lock or replace an active driver.
    if op == "endurance" {
        let mut model: opods_core::endurance::Model =
            serde_json::from_value(req["model"].clone()).unwrap_or_default();
        let sample = serde_json::from_value(req["input"].clone()).ok()?;
        let estimate = model.observe(sample);
        return Some(serde_json::json!({"model": model, "estimate": estimate}).to_string());
    }
    if op == "loadWhitelist" {
        let json = req["json"].as_str()?;
        let version = req["version"].as_u64().unwrap_or(0);
        return Some(match opods_core::catalog::load_whitelist(json, version) {
            Ok(info) => serde_json::json!({
                "ok": true,
                "whitelist": info,
                "models": opods_core::catalog::model_names(),
            })
            .to_string(),
            Err(err) => serde_json::json!({
                "ok": false,
                "error": err,
                "whitelist": opods_core::catalog::whitelist_info(),
            })
            .to_string(),
        });
    }
    if op == "resetWhitelist" {
        let info = opods_core::catalog::reset_whitelist();
        return Some(
            serde_json::json!({
                "ok": true,
                "whitelist": info,
                "models": opods_core::catalog::model_names(),
            })
            .to_string(),
        );
    }
    if op == "whitelistStatus" {
        return Some(
            serde_json::json!({
                "whitelist": opods_core::catalog::whitelist_info(),
                "models": opods_core::catalog::model_names(),
            })
            .to_string(),
        );
    }
    let mut guard = ACTIVE.lock().ok()?;
    let event = match op {
        "open" => {
            let name = req["name"].as_str()?;
            let probe: Probe = req
                .get("probe")
                .and_then(|v| serde_json::from_value(v.clone()).ok())
                .unwrap_or_default();
            let tz_offset = req
                .get("tzOffset")
                .and_then(|v| v.as_i64())
                .map(|v| v.clamp(-50_400, 50_400) as i32)
                .unwrap_or(0);
            *guard = Some((
                id,
                Box::new(Oplus::with_probe_and_tz(name, probe, tz_offset)),
            ));
            Event::Poll
        }
        "preview" => {
            let probe: Probe = req
                .get("probe")
                .and_then(|v| serde_json::from_value(v.clone()).ok())
                .unwrap_or_default();
            *guard = Some((
                id,
                Box::new(Preview::with_probe(
                    req["clip"].as_bool().unwrap_or(false),
                    probe,
                )),
            ));
            Event::Poll
        }
        "configure" => Event::Configure(serde_json::from_value(req["probe"].clone()).ok()?),
        "reloadWhitelist" => Event::ReloadWhitelist,
        "discover" => Event::Discover(match req.get("keys") {
            None => vec![],
            Some(keys) => serde_json::from_value(keys.clone()).ok()?,
        }),
        "vendorProbe" => Event::QueryVendor {
            oppo: req["oppo"].as_bool().unwrap_or(false),
        },
        "postureProbe" => Event::QueryPosture {
            history: req["history"].as_bool().unwrap_or(false),
        },
        "syncPosture" => Event::SyncPosture {
            since: req["since"].as_u64().unwrap_or(0).min(u32::MAX as u64) as u32,
        },
        "clearLog" => Event::ClearProtocolLog,
        "close" => {
            if guard.as_ref().is_some_and(|v| v.0 == id) {
                *guard = None
            }
            return Some("{}".into());
        }
        "bytes" => Event::Received(bytes),
        "fast" => Event::FastPair(bytes),
        "tick" => Event::Poll,
        "halt" => Event::Halt,
        "case" => Event::DemoCase,
        "silence" => Event::Silence,
        "refresh" => Event::Refresh,
        "change" => Event::Change(serde_json::from_value(req).ok()?),
        _ => return None,
    };
    let (token, driver) = guard.as_mut()?;
    if id != *token {
        return Some("{}".into());
    }
    serde_json::to_string(&driver.update(event, now)).ok()
}
#[no_mangle]
pub extern "system" fn Java_dev_pedroz_opods_Native_exchange(
    mut env: JNIEnv,
    _class: JClass,
    id: jlong,
    request: JString,
    bytes: JByteArray,
    now: jlong,
) -> jstring {
    let text = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let req: String = env.get_string(&request).ok()?.into();
        let data = env.convert_byte_array(&bytes).ok()?;
        exchange(id, &req, &data, now.max(0) as u64)
    }))
    .ok()
    .flatten()
    .unwrap_or_else(|| r#"{"error":"bridge"}"#.into());
    env.new_string(text)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[test]
fn five_minute_battery_samples_survive_model_round_trips() {
    // A reference discharge of 20 percentage points/hour, reported every
    // five minutes and rounded up by the simulated firmware.
    for (step, first) in [(1, 20), (5, 45), (10, 90)] {
        let mut model = Value::Null;
        let mut first_seen = None;
        for minute in (0..=120).step_by(5) {
            let level = 100 - minute / (3 * step) * step;
            let request = serde_json::json!({
                "v": 1, "op": "endurance", "model": model,
                "input": {
                    "t": minute * 60_000, "session": 123, "active": [true, false],
                    "levels": [level, null], "mode": "anc", "target": "anc",
                    "fresh": [true, false], "supplemental": [false, false]
                }
            });
            let response = exchange(0, &request.to_string(), &[], 0).unwrap();
            let mut result: Value = serde_json::from_str(&response).unwrap();
            model = result["model"].take();
            assert!(result["estimate"]["minutes"][1].is_null());
            if let Some(prediction) = result["estimate"]["minutes"][0].as_i64() {
                first_seen.get_or_insert(minute);
                if minute == 120 {
                    assert!((prediction - 180).abs() <= 10);
                }
            }
        }
        assert_eq!(first_seen, Some(first), "step {step}");
    }
}

#[cfg(test)]
static TEST_LOCK: Mutex<()> = Mutex::new(());

#[test]
fn changes_session_and_discards_late_events() {
    let _guard = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
    let open = r#"{"v":1,"op":"preview","clip":true}"#;
    assert!(exchange(101, open, &[], 1).unwrap().contains("Clip2"));
    exchange(102, open, &[], 2).unwrap();
    assert_eq!(
        exchange(101, r#"{"v":1,"op":"case"}"#, &[], 3).unwrap(),
        "{}"
    );
    assert!(exchange(102, r#"{"v":1,"op":"case"}"#, &[], 4)
        .unwrap()
        .contains("percent"));
    let report = exchange(
        102,
        r#"{"v":1,"op":"discover","keys":["freeTalk","eq"]}"#,
        &[],
        5,
    )
    .unwrap();
    let report: Value = serde_json::from_str(&report).unwrap();
    let snapshot = &report["snapshot"];
    assert_eq!(snapshot["discovery"]["running"], false);
    assert_eq!(snapshot["discovery"]["items"].as_array().unwrap().len(), 2);
    assert!(snapshot["controls"]["freeTalk"].is_null());
    let configured = exchange(
        102,
        r#"{"v":1,"op":"configure","probe":{"enabled":["eq","spatial","freeTalk"]}}"#,
        &[],
        6,
    )
    .unwrap();
    let configured: Value = serde_json::from_str(&configured).unwrap();
    assert_eq!(configured["snapshot"]["controls"]["spatial"]["value"], 1);
    assert_eq!(configured["snapshot"]["controls"]["freeTalk"]["value"], 0);
    let probed = exchange(102, r#"{"v":1,"op":"vendorProbe","oppo":true}"#, &[], 7).unwrap();
    let probed: Value = serde_json::from_str(&probed).unwrap();
    let vendor_logs = probed["snapshot"]["protocolLog"].as_array().unwrap();
    assert!(vendor_logs
        .iter()
        .any(|e| e["cmd"] == 0x8102 && e["request"] == "9A 07"));
    let posture = exchange(
        102,
        r#"{"v":1,"op":"postureProbe","history":false}"#,
        &[],
        8,
    )
    .unwrap();
    let posture: Value = serde_json::from_str(&posture).unwrap();
    let logs = posture["snapshot"]["protocolLog"].as_array().unwrap();
    assert!(logs
        .iter()
        .any(|e| e["cmd"] == 0x810d && e["request"] == "03 22 23 24"));
    assert!(logs.iter().any(|e| e["cmd"] == 0x8129));
    // Diagnostics on Clip2 must not turn a readable posture register into a
    // normal control when the profile does not enable that feature.
    assert!(posture["snapshot"]["posture"].is_null());
    let synced = exchange(102, r#"{"v":1,"op":"syncPosture","since":0}"#, &[], 9).unwrap();
    let synced: Value = serde_json::from_str(&synced).unwrap();
    assert!(synced["frames"].as_array().unwrap().is_empty());
    let cleared = exchange(102, r#"{"v":1,"op":"clearLog"}"#, &[], 10).unwrap();
    let cleared: Value = serde_json::from_str(&cleared).unwrap();
    assert!(cleared["snapshot"]["protocolLog"].is_null());
    assert!(exchange(102, r#"{"v":2,"op":"open"}"#, &[], 6).is_none());

    // Session envelope `id` must never overwrite monotonic per-operation request IDs.
    let first = exchange(
        102,
        r#"{"v":1,"op":"change","id":999999999,"key":"eq","value":2}"#,
        &[],
        11,
    )
    .unwrap();
    let first: Value = serde_json::from_str(&first).unwrap();
    let second = exchange(
        102,
        r#"{"v":1,"op":"change","id":999999999,"key":"eq","value":3}"#,
        &[],
        12,
    )
    .unwrap();
    let second: Value = serde_json::from_str(&second).unwrap();
    let id1 = first["snapshot"]["lastOp"]["id"].as_u64().unwrap();
    let id2 = second["snapshot"]["lastOp"]["id"].as_u64().unwrap();
    assert_ne!(id1, 999_999_999);
    assert_ne!(id2, 999_999_999);
    assert!(id2 > id1);
    let outcomes = second["snapshot"]["opOutcomes"].as_array().unwrap();
    assert_eq!(outcomes.len(), 2);
    assert_eq!(outcomes[0]["id"].as_u64(), Some(id1));
    assert_eq!(outcomes[1]["id"].as_u64(), Some(id2));

    // Custom EQ name and deleteCurve pass cleanly through the JSON bridge.
    let created = exchange(
        102,
        r#"{"v":1,"op":"change","key":"curve","value":-1,"gains":[1,2,0,-1,1,2],"name":"Rock"}"#,
        &[],
        13,
    )
    .unwrap();
    let created: Value = serde_json::from_str(&created).unwrap();
    assert_eq!(created["snapshot"]["result"], "confirmed");
    assert_eq!(created["snapshot"]["curves"][0]["name"], "Rock");
    let renamed = exchange(
        102,
        r#"{"v":1,"op":"change","key":"curve","value":4,"gains":[1,2,0,-1,1,2],"name":"Jazz"}"#,
        &[],
        14,
    )
    .unwrap();
    let renamed: Value = serde_json::from_str(&renamed).unwrap();
    assert_eq!(renamed["snapshot"]["result"], "confirmed");
    assert_eq!(renamed["snapshot"]["curves"][0]["name"], "Jazz");
    let deleted = exchange(
        102,
        r#"{"v":1,"op":"change","key":"deleteCurve","value":4}"#,
        &[],
        15,
    )
    .unwrap();
    let deleted: Value = serde_json::from_str(&deleted).unwrap();
    assert_eq!(deleted["snapshot"]["result"], "confirmed");
    assert!(deleted["snapshot"]["curves"].as_array().unwrap().is_empty());
}

#[test]
fn whitelist_overlay_adds_new_cloud_model_and_reloads_live_session() {
    let _guard = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
    let status: Value =
        serde_json::from_str(&exchange(0, r#"{"v":1,"op":"whitelistStatus"}"#, &[], 1).unwrap())
            .unwrap();
    assert_eq!(status["whitelist"]["source"], "builtin");
    let builtin_count = status["whitelist"]["modelCount"].as_u64().unwrap();
    assert_eq!(builtin_count, 137);

    // Connect an unknown future product ID before syncing the cloud whitelist.
    let open = r#"{"v":1,"op":"open","name":"OPPO Enco Nova"}"#;
    exchange(201, open, &[], 2).unwrap();
    let cap = opods_core::wire::encode(0x8100, 1, &[0, 0xff, 0xff]);
    exchange(201, r#"{"v":1,"op":"bytes"}"#, &cap, 3).unwrap();
    let pid = opods_core::wire::encode(0x8103, 2, &[0, 0x10, 0xfe, 0x06]);
    let before: Value =
        serde_json::from_str(&exchange(201, r#"{"v":1,"op":"bytes"}"#, &pid, 4).unwrap()).unwrap();
    assert_eq!(before["snapshot"]["product"], "06FE10");
    assert_eq!(before["snapshot"]["verified"], false);

    // Load a HeyMelody compatWhiteList overlay containing the new model.
    let cloud_json = r#"{
        "compatVersionCode": 117006009,
        "compatWhiteList": [{
            "id": "06FE10",
            "name": "OPPO Enco X5",
            "children": [{"name": "OPPO Enco Nova"}],
            "function": {
                "wearDetection": 1,
                "noiseReductionMode": [
                    {"protocolIndex": 1, "modeType": 5},
                    {"protocolIndex": 0, "modeType": 1},
                    {"protocolIndex": 2, "modeType": 2}
                ]
            }
        }]
    }"#;
    let loaded: Value = serde_json::from_str(
        &exchange(
            0,
            &serde_json::json!({
                "v": 1,
                "op": "loadWhitelist",
                "version": 2610120001u64,
                "json": cloud_json
            })
            .to_string(),
            &[],
            5,
        )
        .unwrap(),
    )
    .unwrap();
    assert_eq!(loaded["ok"], true);
    assert_eq!(loaded["whitelist"]["source"], "heymelody");
    assert_eq!(loaded["whitelist"]["version"], 2610120001u64);
    assert_eq!(loaded["whitelist"]["cloudOnlyCount"], 1);
    assert_eq!(loaded["whitelist"]["modelCount"], builtin_count + 1);
    assert_eq!(loaded["models"]["06FE10"], "OPPO Enco X5");

    // Finish the read already in flight before applying the new profile.
    exchange(201, r#"{"v":1,"op":"reloadWhitelist"}"#, &[], 6).unwrap();
    let frames: Vec<Vec<u8>> = serde_json::from_value(before["frames"].clone()).unwrap();
    let pending = opods_core::wire::Stream::default()
        .feed(&frames[0])
        .remove(0);
    let reply = opods_core::wire::encode(pending.cmd | 0x8000, pending.seq, &[0, 0]);
    let reloaded: Value =
        serde_json::from_str(&exchange(201, r#"{"v":1,"op":"bytes"}"#, &reply, 7).unwrap())
            .unwrap();
    assert_eq!(reloaded["snapshot"]["verified"], true);
    assert_eq!(reloaded["snapshot"]["model"], "OPPO Enco X5");

    // Resetting restores the built-in baseline cleanly.
    let reset: Value =
        serde_json::from_str(&exchange(0, r#"{"v":1,"op":"resetWhitelist"}"#, &[], 8).unwrap())
            .unwrap();
    assert_eq!(reset["ok"], true);
    assert_eq!(reset["whitelist"]["source"], "builtin");
    assert_eq!(reset["whitelist"]["modelCount"], builtin_count);
    exchange(201, r#"{"v":1,"op":"close"}"#, &[], 9).unwrap();
}
