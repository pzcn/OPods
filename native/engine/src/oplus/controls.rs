use super::parse::SWITCHES;
use super::*;

fn mask_bytes(mask: u32) -> Vec<u8> {
    let mut b = mask.to_le_bytes().to_vec();
    while b.len() > 1 && b.last() == Some(&0) {
        b.pop();
    }
    b
}

pub(super) fn is_task(key: &str) -> bool {
    matches!(
        key,
        "ring" | "fit" | "personal" | "postureCalibrate" | "postureDetect"
    )
}

pub(super) fn task_name(key: &str) -> &'static str {
    match key {
        "ring" => "ring",
        "fit" => "fit",
        "postureCalibrate" => "postureCalibrate",
        "postureDetect" => "postureDetect",
        _ => "personal",
    }
}

pub(super) const MAX_CURVE_NAME_BYTES: usize = 32;

fn clean_curve_name(raw: &str) -> Result<String, OpError> {
    let name = raw.trim();
    if name.is_empty() || name.len() > MAX_CURVE_NAME_BYTES || name.chars().any(char::is_control) {
        return Err(OpError::new("name"));
    }
    Ok(name.to_owned())
}

fn encode_curve_payload(
    action: u8,
    id: u8,
    low: i8,
    high: i8,
    name: &str,
    freq: &[u16],
    gains: &[i8],
) -> Vec<u8> {
    let mut data = vec![action, low as u8, high as u8, id, name.len() as u8];
    data.extend(name.as_bytes());
    data.push(freq.len() as u8);
    for (f, &g) in freq.iter().zip(gains) {
        data.extend(f.to_le_bytes());
        data.push(g as u8);
    }
    data
}

pub(super) fn is_coalesceable(c: &Change) -> bool {
    !(is_task(&c.key)
        || c.key.starts_with("forget.")
        || c.key == "deleteCurve"
        || (c.key == "curve" && c.value == -1))
}

#[derive(Clone, Copy, Debug)]
pub(super) struct OpError {
    pub reason: &'static str,
    pub conflict_task: Option<&'static str>,
}

impl OpError {
    pub(super) const fn new(reason: &'static str) -> Self {
        Self {
            reason,
            conflict_task: None,
        }
    }
    pub(super) const fn conflict(task: &'static str) -> Self {
        Self {
            reason: "taskActive",
            conflict_task: Some(task),
        }
    }
}

struct ResolvedCurve {
    is_new: bool,
    name: String,
    freq: Vec<u16>,
    lo: i8,
    hi: i8,
    gains: Vec<i8>,
}

impl Oplus {
    fn active_conflict(&self, c: &Change) -> Option<&'static str> {
        if let Some(pending) = self.pending_golden {
            return Some(pending.task_name());
        }
        let key = c.key.as_str();
        if let Some((_, task)) = self.stop {
            if key != task || (c.value != 0 && key != "postureDetect") {
                return Some(task);
            }
        }
        if let Some(p) = &self.pending {
            if is_task(&p.change.key) && p.change.value > 0 {
                let task = task_name(&p.change.key);
                if key != task || (c.value != 0 && key != "postureDetect") {
                    return Some(task);
                }
            }
        }
        if let Some(q) = self
            .pending_changes
            .iter()
            .find(|q| is_task(&q.change.key) && q.change.value > 0)
        {
            let task = task_name(&q.change.key);
            if key != task || (c.value != 0 && key != "postureDetect") {
                return Some(task);
            }
        }
        None
    }

    fn default_curve_name(&self) -> String {
        (1..=99)
            .map(|n| format!("OPods {n}"))
            .find(|cand| !self.state.curves.iter().any(|r| r.name == *cand))
            .unwrap_or_else(|| format!("OPods {}", self.state.curves.len() + 1))
    }

    pub(super) fn refresh_earbud_codec(&mut self) {
        self.state.controls.remove("earbudCodec");
        if !self.bit(17) || !self.bit(37) || !self.has("highAudio") {
            return;
        }
        let (Some(current), Some(mask)) = (self.state.value("codec"), self.state.value("codecs"))
        else {
            return;
        };
        let options: Vec<_> = [8, 7, 3, 6, 5, 4, 2, 1]
            .into_iter()
            .filter(|&id| mask & (1 << (id - 1)) != 0 && !(id == 7 && mask & 128 != 0))
            .collect();
        if options.len() > 1 && options.contains(&current) {
            self.state.control("earbudCodec", current, options);
        }
    }

    fn resolve_curve_save(&self, c: &Change) -> Result<ResolvedCurve, OpError> {
        if self.state.bands.is_empty() {
            return Err(OpError::new("unsupported"));
        }
        let is_new = c.value == -1;
        let (name, freq, lo, hi, gains) = if is_new {
            if self.state.curves.len() >= self.state.custom_eq_max.unwrap_or(3) {
                return Err(OpError::new("full"));
            }
            let name = match c.name.as_deref() {
                Some(raw) => clean_curve_name(raw)?,
                None => self.default_curve_name(),
            };
            if self.state.curves.iter().any(|x| x.name == name) {
                return Err(OpError::new("duplicateName"));
            }
            (name, self.state.bands.clone(), -6, 6, c.gains.clone())
        } else {
            let old = self
                .state
                .curves
                .iter()
                .find(|x| i32::from(x.id) == c.value)
                .ok_or(OpError::new("unsupported"))?;
            let name = match c.name.as_deref() {
                Some(raw) => {
                    let clean = clean_curve_name(raw)?;
                    if self
                        .state
                        .curves
                        .iter()
                        .any(|x| x.id != old.id && x.name == clean)
                    {
                        return Err(OpError::new("duplicateName"));
                    }
                    clean
                }
                None => {
                    if old.name.len() > 255 {
                        return Err(OpError::new("name"));
                    }
                    old.name.clone()
                }
            };
            let gains = if c.gains.is_empty() && c.name.is_some() {
                old.gains.clone()
            } else {
                c.gains.clone()
            };
            (name, old.frequencies.clone(), old.low, old.high, gains)
        };
        if gains.len() != freq.len() || !gains.iter().all(|g| (lo..=hi).contains(g)) {
            return Err(OpError::new("range"));
        }
        Ok(ResolvedCurve {
            is_new,
            name,
            freq,
            lo,
            hi,
            gains,
        })
    }

    fn resolve_curve_delete(&self, c: &Change) -> Result<&Curve, OpError> {
        if self.state.bands.is_empty() {
            return Err(OpError::new("unsupported"));
        }
        let old = self
            .state
            .curves
            .iter()
            .find(|x| i32::from(x.id) == c.value)
            .ok_or(OpError::new("unsupported"))?;
        if old.name.len() > 255 || old.frequencies.len() != old.gains.len() {
            return Err(OpError::new("unsupported"));
        }
        Ok(old)
    }

    fn validate_options(&self, c: &Change) -> Result<(), OpError> {
        let _p = self.profile.as_deref().ok_or(OpError::new("unsupported"))?;
        if !self.state.ready {
            return Err(OpError::new("notReady"));
        }
        if let Some(task) = self.active_conflict(c) {
            return Err(OpError::conflict(task));
        }
        let key = c.key.as_str();
        let allowed_custom_eq = key == "eq"
            && self
                .state
                .curves
                .iter()
                .any(|curve| i32::from(curve.id) == c.value);
        if key != "curve"
            && key != "deleteCurve"
            && !allowed_custom_eq
            && !self
                .state
                .controls
                .get(key)
                .is_some_and(|s| s.options.contains(&c.value))
        {
            return Err(OpError::new("unsupported"));
        }
        match key {
            "curve" => {
                self.resolve_curve_save(c)?;
            }
            "deleteCurve" => {
                self.resolve_curve_delete(c)?;
            }
            k if k.starts_with("peer.") => {
                let i = k[5..]
                    .parse::<usize>()
                    .map_err(|_| OpError::new("unsupported"))?;
                let peer = self.state.peers.get(i).ok_or(OpError::new("unsupported"))?;
                if peer.local {
                    return Err(OpError::new("unsupported"));
                }
            }
            k if k.starts_with("forget.") => {
                let i = k[7..]
                    .parse::<usize>()
                    .map_err(|_| OpError::new("unsupported"))?;
                let peer = self.state.peers.get(i).ok_or(OpError::new("unsupported"))?;
                if peer.local || peer.connected || !self.can_manage_peers() {
                    return Err(OpError::new("unsupported"));
                }
            }
            "priority" => {
                if !(self.can_host() && self.priority_supported) {
                    return Err(OpError::new("unsupported"));
                }
                if c.value != -1 {
                    let i = usize::try_from(c.value).map_err(|_| OpError::new("unsupported"))?;
                    if i >= self.state.peers.len() {
                        return Err(OpError::new("unsupported"));
                    }
                }
            }
            "anc" | "cycle" | "cycleRight" | "eq" | "spatial" | "gameSound" | "prompt"
            | "tapLevel" | "dialogDelay" | "headAction" | "earbudCodec" | "toneTheme" | "boost"
            | "low" | "mid" | "high" | "ring" | "fit" | "personal" | "postureCalibrate"
            | "postureDetect" => {}
            k if k.starts_with("gesture.") => {}
            _ => {
                let &(id, _) = SWITCHES
                    .iter()
                    .find(|(_, k)| *k == key)
                    .ok_or(OpError::new("unsupported"))?;
                if !self.switch_enabled(id, key) || !self.bit(7) {
                    return Err(OpError::new("unsupported"));
                }
                if key == "hires"
                    && c.value as u8 == 1
                    && self.state.value("codecs").is_some()
                    && !matches!(self.state.value("codec"), Some(3 | 7 | 8))
                {
                    return Err(OpError::new("codec"));
                }
            }
        }
        Ok(())
    }

    fn resolve_submit_peer(&self, c: &Change) -> Result<Option<[u8; 6]>, OpError> {
        let key = c.key.as_str();
        if let Some(rest) = key.strip_prefix("peer.") {
            let i = rest
                .parse::<usize>()
                .map_err(|_| OpError::new("unsupported"))?;
            let peer = self.state.peers.get(i).ok_or(OpError::new("unsupported"))?;
            if peer.local {
                return Err(OpError::new("unsupported"));
            }
            return Ok(Some(peer.address));
        }
        if let Some(rest) = key.strip_prefix("forget.") {
            let i = rest
                .parse::<usize>()
                .map_err(|_| OpError::new("unsupported"))?;
            let peer = self.state.peers.get(i).ok_or(OpError::new("unsupported"))?;
            if peer.local || peer.connected || !self.can_manage_peers() {
                return Err(OpError::new("unsupported"));
            }
            return Ok(Some(peer.address));
        }
        if key == "priority" {
            if !(self.can_host() && self.priority_supported) {
                return Err(OpError::new("unsupported"));
            }
            if c.value == -1 {
                return Ok(None);
            }
            let i = usize::try_from(c.value).map_err(|_| OpError::new("unsupported"))?;
            let peer = self.state.peers.get(i).ok_or(OpError::new("unsupported"))?;
            return Ok(Some(peer.address));
        }
        Ok(None)
    }

    /// Submit a user operation into the unified command scheduler.
    /// Returns `true` if the operation was rejected locally.
    pub(super) fn submit_change(&mut self, c: Change, _now: u64) -> bool {
        let id = self.alloc_op_id(c.op_id);
        let key = c.key.as_str();
        if self.tone.is_some() {
            self.record_failure(id, c.key, c.value, OpError::conflict("toneTheme"));
            return true;
        }

        // Retire the previous result before even the wear check of a new run.
        if key == "postureDetect" && c.value > 0 {
            if let Some(posture) = self.state.posture.as_mut() {
                posture.completed_range = None;
                posture.late_range = None;
            }
        }

        // Lane 0: urgent task cancellation / stop.
        if c.value == 0 && is_task(key) {
            if let Some(pos) = self
                .pending_changes
                .iter()
                .position(|op| op.change.key == key && op.change.value > 0)
            {
                let cancelled = self.pending_changes.remove(pos).unwrap();
                self.record_outcome(
                    cancelled.id,
                    cancelled.change.key,
                    cancelled.change.value,
                    "cancelled",
                    "cancelled",
                    None,
                );
            }
            if self.pending.as_ref().is_some_and(|p| p.change.key == key) {
                self.cancel_wear_check();
            }
            if self.stop.is_some_and(|(_, task)| task == key)
                && self
                    .pending
                    .as_ref()
                    .is_none_or(|p| p.change.key != key || p.change.value != 0)
                && self.urgent_stops.iter().all(|u| u.change.key != key)
            {
                self.urgent_stops.push_back(QueuedChange {
                    id,
                    change: c,
                    target_peer: None,
                });
            }
            return false;
        }

        if let Err(err) = self.validate_options(&c) {
            self.record_failure(id, c.key, c.value, err);
            return true;
        }
        let target_peer = match self.resolve_submit_peer(&c) {
            Ok(peer) => peer,
            Err(err) => {
                self.record_failure(id, c.key, c.value, err);
                return true;
            }
        };

        // Deduplicate duplicate non-coalesceable task starts or forget operations.
        if is_task(key) && c.value > 0 {
            if key == "postureDetect" {
                if let Some(existing) = self
                    .pending_changes
                    .iter_mut()
                    .find(|q| q.change.key == "postureDetect" && q.change.value > 0)
                {
                    *existing = QueuedChange {
                        id,
                        change: c,
                        target_peer: None,
                    };
                    return false;
                }
            } else if self
                .pending
                .as_ref()
                .is_some_and(|p| p.change.key == key && p.change.value > 0)
                || self
                    .pending_changes
                    .iter()
                    .any(|q| q.change.key == key && q.change.value > 0)
            {
                return false;
            }
        } else if (key.starts_with("forget.")
            && (self.pending.as_ref().is_some_and(|p| {
                p.change.key.starts_with("forget.") && p.target_peer == target_peer
            }) || self
                .pending_changes
                .iter()
                .any(|q| q.change.key.starts_with("forget.") && q.target_peer == target_peer)))
            || (key == "deleteCurve"
                && (self
                    .pending
                    .as_ref()
                    .is_some_and(|p| p.change.key == "deleteCurve" && p.change.value == c.value)
                    || self
                        .pending_changes
                        .iter()
                        .any(|q| q.change.key == "deleteCurve" && q.change.value == c.value)))
        {
            return false;
        }

        // Coalesce pending declarative settings so rapid taps keep only the latest target.
        if is_coalesceable(&c) {
            let existing = (0..self.pending_changes.len()).rev().find(|&idx| {
                let q = &self.pending_changes[idx];
                if key == "curve" {
                    q.change.key == "curve"
                        && q.change.value == c.value
                        && self
                            .pending_changes
                            .range(idx + 1..)
                            .all(|later| later.change.key != "deleteCurve")
                } else if key.starts_with("peer.") {
                    q.change.key.starts_with("peer.") && q.target_peer == target_peer
                } else {
                    q.change.key == key
                }
            });
            if let Some(idx) = existing {
                let mut merged = c;
                if merged.key == "curve" {
                    let prev = &self.pending_changes[idx].change;
                    if merged.name.is_none() {
                        merged.name = prev.name.clone();
                    }
                    if merged.gains.is_empty() {
                        merged.gains = prev.gains.clone();
                    }
                }
                self.pending_changes[idx] = QueuedChange {
                    id,
                    change: merged,
                    target_peer,
                };
                if self.pending.is_none() {
                    self.state.result.clear();
                }
                return false;
            }
        }

        self.pending_changes.push_back(QueuedChange {
            id,
            change: c,
            target_peer,
        });
        if self.pending.is_none() {
            self.state.result.clear();
        }
        false
    }

    pub(super) fn start_change(&mut self, op: QueuedChange, now: u64) -> Result<(), OpError> {
        let p = self.profile.clone().ok_or(OpError::new("unsupported"))?;
        let c = op.change;
        if !self.state.ready {
            return Err(OpError::new("notReady"));
        }
        let key = c.key.as_str();
        if let Some((_, task)) = self.stop {
            if key != task || (c.value != 0 && key != "postureDetect") {
                return Err(OpError::conflict(task));
            }
        }
        let peer_bound = op.target_peer.is_some()
            && (key.starts_with("peer.") || key.starts_with("forget.") || key == "priority");
        let allowed_custom_eq = key == "eq"
            && self
                .state
                .curves
                .iter()
                .any(|curve| i32::from(curve.id) == c.value);
        if key != "curve"
            && key != "deleteCurve"
            && !peer_bound
            && !allowed_custom_eq
            && !self
                .state
                .controls
                .get(key)
                .is_some_and(|s| s.options.contains(&c.value))
        {
            return Err(OpError::new("unsupported"));
        }
        let v = c.value as u8;
        let previous_stop = self.stop;
        let mut expected_curve = None;
        let mut removed_peer = None;
        let mut target_peer = op.target_peer;
        let mut recall_transparency = false;
        let (cmd, data, read) = match key {
            "anc" => {
                let mut slot = p.anc_slot(c.value).ok_or(OpError::new("unsupported"))?;
                // Mode 2 means either entering transparency or explicitly
                // picking Standard while already in the group.
                if let (2, Some(standard)) = (c.value, p.standard_transparency_child()) {
                    if matches!(self.state.value("anc"), Some(2 | 6)) {
                        slot = standard;
                    } else {
                        recall_transparency = true;
                    }
                }
                let mut b = vec![1, 1];
                b.extend(mask_bytes(1 << slot));
                (0x404, b, query(0x10c))
            }
            "cycle" | "cycleRight" => {
                let right = key == "cycleRight";
                let read = self.cycle_read(right);
                let mut data = read.data.clone();
                data.extend(mask_bytes(
                    self.cycle_wire_mask(right, c.value)
                        .ok_or(OpError::new("unsupported"))?,
                ));
                (0x404, data, read)
            }
            "eq" => (0x406, vec![v], query(0x10f)),
            "spatial" => (0x422, vec![v], query(0x12a)),
            "gameSound" => (0x423, vec![v, 1], query(0x12b)),
            "prompt" => (0x427, vec![v], query(0x130)),
            "tapLevel" => (0x42d, vec![v], query(0x133)),
            "toneTheme" if c.value == 1 && self.bit(33) => {
                // The built-in default needs no downloaded tone file. Never send
                // another theme's ID with a fabricated file length or CRC.
                let mut data = vec![0; 13];
                data[0] = 1;
                data[12] = b'1';
                (0x417, data, query(0x121))
            }
            "dialogDelay" => (0x414, vec![v], query(0x11d)),
            "headAction" => (0x431, vec![v], query(0x134)),
            "earbudCodec" => {
                if ["spatial", "surround"]
                    .iter()
                    .any(|key| self.state.value(key).is_some_and(|n| n > 0))
                {
                    return Err(OpError::new("condition"));
                }
                let hires = u8::from(matches!(v, 3 | 8) && self.state.value("hires") == Some(1));
                (0x41a, vec![v, hires, 0], query(0x114))
            }
            "boost" | "low" | "mid" | "high" => {
                let mut data = vec![251, 5, v];
                if key != "boost" {
                    data.push(match key {
                        "low" => 1,
                        "mid" => 2,
                        _ => 3,
                    })
                }
                (
                    0x41b,
                    data,
                    query(if key == "boost" { 0x124 } else { 0x12c }),
                )
            }
            // A wear-gated task can outlast the 30 s wear cache. Keep the
            // original intent pending and read both buds before arming the task.
            "ring" | "fit" | "personal" | "postureCalibrate" | "postureDetect" | "offlineZen"
                if v > 0 && self.bit(4) && !self.fresh_wear(now) =>
            {
                (0x109, vec![], query(0x109))
            }
            "ring" | "fit" | "personal" | "postureCalibrate" | "postureDetect" => {
                if v > 0 {
                    // A push can expose the finder even without a wear-read capability.
                    // Require fresh evidence for both buds before arming any task.
                    if !self.fresh_wear(now) {
                        return Err(OpError::new("checkWear"));
                    }
                    if key == "ring" {
                        if !self.both_removed() {
                            return Err(OpError::new("remove"));
                        }
                    } else if !self.state.parts[..2]
                        .iter()
                        .all(|x| x.wear.is_some_and(|n| n & 2 != 0))
                    {
                        return Err(OpError::new("wear"));
                    }
                }
                // Arm the stop deadline before the write, including when its ACK gets lost.
                if v > 0 {
                    let (task, timeout) = match key {
                        "ring" => ("ring", 8_000),
                        "fit" => ("fit", 15_000),
                        "postureCalibrate" => ("postureCalibrate", 20_000),
                        "postureDetect" => ("postureDetect", 60_000),
                        _ => ("personal", 15_000),
                    };
                    if key == "postureDetect" {
                        self.posture_step = v;
                    }
                    // Start the task timeout when the start command is actually dispatched.
                    self.stop = Some((now.saturating_add(timeout), task));
                }
                match key {
                    "ring" => (0x400, vec![v], query(0)),
                    "fit" => (0x405, vec![v], query(0)),
                    "postureCalibrate" => (0x40d, vec![6, v], query(0)),
                    "postureDetect" => {
                        let step = if v == 0 {
                            self.posture_step.clamp(1, 6)
                        } else {
                            v
                        };
                        let action = u8::from(v > 0);
                        (0x421, vec![action, step], query(0))
                    }
                    _ => (0x412, vec![if v == 0 { 3 } else { v }], query(0)),
                }
            }
            "curve" => {
                let resolved = self.resolve_curve_save(&c)?;
                let data = encode_curve_payload(
                    if resolved.is_new { 1 } else { 2 },
                    if resolved.is_new { 0 } else { v },
                    resolved.lo,
                    resolved.hi,
                    &resolved.name,
                    &resolved.freq,
                    &resolved.gains,
                );
                expected_curve = Some(CurveExpect::Saved {
                    name: resolved.name,
                    gains: resolved.gains,
                });
                (0x418, data, query(0x122))
            }
            "deleteCurve" => {
                let old = self.resolve_curve_delete(&c)?.clone();
                let before_count = self.state.curves.len();
                let before_matching = self
                    .state
                    .curves
                    .iter()
                    .filter(|r| r.name == old.name && r.gains == old.gains)
                    .count();
                let data = encode_curve_payload(
                    3,
                    old.id,
                    old.low,
                    old.high,
                    &old.name,
                    &old.frequencies,
                    &old.gains,
                );
                expected_curve = Some(CurveExpect::Deleted {
                    name: old.name,
                    gains: old.gains,
                    before_count,
                    before_matching,
                });
                (0x418, data, query(0x122))
            }
            k if k.starts_with("gesture.") => (
                0x401,
                self.gesture_write(k, v)
                    .ok_or(OpError::new("unsupported"))?,
                query(0x108),
            ),
            k if k.starts_with("peer.") => {
                let peer = if let Some(addr) = op.target_peer {
                    self.state
                        .peers
                        .iter()
                        .find(|peer| peer.address == addr)
                        .ok_or(OpError::new("unsupported"))?
                } else {
                    let i = k[5..]
                        .parse::<usize>()
                        .map_err(|_| OpError::new("unsupported"))?;
                    self.state.peers.get(i).ok_or(OpError::new("unsupported"))?
                };
                if peer.local || !(c.value == 0 || c.value == 1) {
                    return Err(OpError::new("unsupported"));
                }
                target_peer = Some(peer.address);
                if self.can_manage_peers() {
                    let mut data = vec![if v == 1 { 1 } else { 2 }];
                    data.extend(peer.address.iter().rev());
                    (0x429, data, query(0x112))
                } else {
                    let mut data = vec![1];
                    data.extend(peer.address);
                    data.push(v);
                    (0x40b, data, query(0x112))
                }
            }
            k if k.starts_with("forget.") => {
                let peer = if let Some(addr) = op.target_peer {
                    self.state
                        .peers
                        .iter()
                        .find(|peer| peer.address == addr)
                        .ok_or(OpError::new("unsupported"))?
                } else {
                    let i = k[7..]
                        .parse::<usize>()
                        .map_err(|_| OpError::new("unsupported"))?;
                    self.state.peers.get(i).ok_or(OpError::new("unsupported"))?
                };
                if peer.local || peer.connected || !self.can_manage_peers() {
                    return Err(OpError::new("unsupported"));
                }
                let mut data = vec![3];
                data.extend(peer.address.iter().rev());
                removed_peer = Some(peer.address);
                target_peer = Some(peer.address);
                (0x429, data, query(0x112))
            }
            "priority" => {
                if !(self.can_host() && self.priority_supported) {
                    return Err(OpError::new("unsupported"));
                }
                let data = if c.value == -1 {
                    target_peer = None;
                    vec![4, 0]
                } else {
                    let peer = if let Some(addr) = op.target_peer {
                        self.state
                            .peers
                            .iter()
                            .find(|peer| peer.address == addr)
                            .ok_or(OpError::new("unsupported"))?
                    } else {
                        let i =
                            usize::try_from(c.value).map_err(|_| OpError::new("unsupported"))?;
                        self.state.peers.get(i).ok_or(OpError::new("unsupported"))?
                    };
                    target_peer = Some(peer.address);
                    let mut data = vec![4, 1];
                    data.extend(peer.address.iter().rev());
                    data
                };
                (
                    0x429,
                    data,
                    Query {
                        cmd: 0x132,
                        data: vec![2],
                        log: false,
                    },
                )
            }
            _ => {
                let &(id, _) = SWITCHES
                    .iter()
                    .find(|(_, k)| *k == key)
                    .ok_or(OpError::new("unsupported"))?;
                if !self.switch_enabled(id, key) || !self.bit(7) {
                    return Err(OpError::new("unsupported"));
                }
                if key == "offlineZen" && v == 1 {
                    if !self.fresh_wear(now) {
                        return Err(OpError::new("checkWear"));
                    }
                    if self.state.parts[..2]
                        .iter()
                        .any(|p| p.charging || p.wear.is_none_or(|flags| flags & 2 == 0))
                    {
                        return Err(OpError::new("wear"));
                    }
                    if self.state.zen_file.as_ref().is_some_and(|f| !f.valid) {
                        return Err(OpError::new("condition"));
                    }
                }
                if key == "hires"
                    && v == 1
                    && self.state.value("codecs").is_some()
                    && !matches!(self.state.value("codec"), Some(3 | 7 | 8))
                {
                    return Err(OpError::new("codec"));
                }
                (
                    0x403,
                    vec![id, v],
                    Query {
                        cmd: 0x10d,
                        data: vec![1, id],
                        log: false,
                    },
                )
            }
        };
        // Preserve any previous op outcome set earlier in this update cycle;
        // fresh idle submissions clear `state.result` in `submit_change`.
        self.pending = Some(Pending {
            id: op.id,
            change: c,
            target_peer,
            read,
            stage: "sent",
            expected_curve,
            removed_peer,
            recall_transparency,
            pushed: false,
            previous_stop,
            early_range: None,
        });
        self.tx_queue.push_front(Query {
            cmd,
            data,
            log: false,
        });
        Ok(())
    }

    pub(super) fn fresh_wear(&self, now: u64) -> bool {
        self.wear_seen
            .is_some_and(|at| now.saturating_sub(at) < 30_000)
    }

    pub(super) fn both_removed(&self) -> bool {
        self.state.parts[..2]
            .iter()
            .all(|part| !part.charging && matches!(part.wear, Some(1 | 5)))
    }

    pub(super) fn ack(&mut self, q: &Query, body: &[u8], now: u64) {
        let Some(p) = self.pending.as_mut() else {
            return;
        };
        if p.read.cmd == 0 {
            let key = p.change.key.clone();
            let value = p.change.value;
            let task = task_name(&key);
            let opts = if task == "postureDetect" {
                (0..=6).collect()
            } else {
                vec![0, 1]
            };
            self.state.control(task, value, opts);
            if value == 0 {
                self.stop = None;
            }
            if task == "fit" && value == 1 {
                self.state.controls.remove("fitLeft");
                self.state.controls.remove("fitRight");
            }
            if task == "postureCalibrate" {
                let posture = self.state.posture.get_or_insert_with(PostureState::default);
                posture.calibrating = value == 1;
                if value == 1 {
                    posture.calibration_code = None;
                }
            }
            if task == "postureDetect" {
                let posture = self.state.posture.get_or_insert_with(PostureState::default);
                if value > 0 {
                    posture.set_active_step(Some(value as u8));
                    posture.live_range = p.early_range.take();
                } else if self.pending_changes.iter().any(|op| op.change.key == task) {
                    // A new direction was requested while this stop was in flight.
                    posture.set_active_step(None);
                } else {
                    posture.finish_range(self.posture_step, now);
                }
            }
            self.finish(match task {
                "postureCalibrate" if value == 1 => "postureCalibrating",
                "postureDetect" if value > 0 => "postureDetecting",
                _ if value == 1 && task != "ring" => "testing",
                _ => "accepted",
            });
            return;
        }
        if q.cmd == 0x418 && p.change.value == -1 {
            if let Some(&id) = body.first() {
                p.change.value = id.into()
            } else {
                self.finish("unverified");
                self.enqueue_low(query(0x122));
                return;
            }
        }
        let removed = p.removed_peer.is_some();
        let refresh_eq = matches!(p.change.key.as_str(), "curve" | "deleteCurve");
        if p.pushed && self.matches_target() {
            let refresh_priority = removed && self.priority_supported;
            self.finish("confirmed");
            if refresh_priority {
                self.enqueue_low(Query {
                    cmd: 0x132,
                    data: vec![2],
                    log: false,
                });
            }
            if refresh_eq {
                self.enqueue_low(query(0x10f));
            }
            return;
        }
        let follow = self.pending.as_mut().map(|p| {
            p.stage = "verifying";
            (
                p.change.key.clone(),
                p.read.clone(),
                p.removed_peer.is_some(),
            )
        });
        if let Some((key, read, removed)) = follow {
            // Game mode often reports its new state a second after accepting
            // the command. Allow the push to win, then read back if silent.
            if matches!(key.as_str(), "game" | "gaming") {
                self.wait_for_push = Some(now + 1800);
                self.wait_for_push_started = now;
                return;
            }
            self.tx_queue.push_front(read);
            if key == "dual" {
                self.enqueue_low(query(0x112));
                if self.can_host() {
                    self.enqueue_low(Query {
                        cmd: 0x132,
                        data: vec![2],
                        log: false,
                    });
                }
            } else if removed && self.priority_supported {
                self.enqueue_low(Query {
                    cmd: 0x132,
                    data: vec![2],
                    log: false,
                });
            } else if matches!(key.as_str(), "curve" | "deleteCurve") {
                self.enqueue_low(query(0x10f))
            }
        }
    }
}
