use super::parse::SWITCHES;
use super::*;

fn mask_bytes(mask: u32) -> Vec<u8> {
    let mut b = mask.to_le_bytes().to_vec();
    while b.len() > 1 && b.last() == Some(&0) {
        b.pop();
    }
    b
}

impl Oplus {
    pub(super) fn set(&mut self, c: Change, now: u64) -> Result<(), &'static str> {
        let p = self.profile.ok_or("unsupported")?;
        if !self.state.ready {
            return Err("notReady");
        }
        if self.pending.is_some() || self.waiting.as_ref().is_some_and(|w| w.discovery.is_none()) {
            return Err("busy");
        }
        let key = c.key.as_str();
        if let Some((_, task)) = self.stop {
            if key != task || (c.value != 0 && key != "postureDetect") {
                return Err("busy");
            }
        }
        let allowed_custom_eq = key == "eq"
            && self
                .state
                .curves
                .iter()
                .any(|curve| i32::from(curve.id) == c.value);
        if key != "curve"
            && !allowed_custom_eq
            && !self
                .state
                .controls
                .get(key)
                .is_some_and(|s| s.options.contains(&c.value))
        {
            return Err("unsupported");
        }
        let v = c.value as u8;
        let mut expected = None;
        let mut removed_peer = None;
        let mut recall_transparency = false;
        let (cmd, data, read) = match key {
            "anc" => {
                let mut slot = p.anc_slot(c.value).ok_or("unsupported")?;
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
                    self.cycle_wire_mask(right, c.value).ok_or("unsupported")?,
                ));
                (0x404, data, read)
            }
            "eq" => (0x406, vec![v], query(0x10f)),
            "spatial" => (0x422, vec![v], query(0x12a)),
            "prompt" => (0x427, vec![v], query(0x130)),
            "boost" | "low" | "mid" | "high" => {
                let (lo, hi) = self
                    .state
                    .controls
                    .get(key)
                    .and_then(|s| {
                        Some((
                            *s.options.first()? as i8 as u8,
                            *s.options.last()? as i8 as u8,
                        ))
                    })
                    .unwrap_or(((-5i8) as u8, 5));
                let mut data = vec![lo, hi, v];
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
            "ring" | "fit" | "personal" | "postureCalibrate" | "postureDetect" => {
                if v > 0 {
                    if self.stop.is_some_and(|(_, task)| task != key) {
                        return Err("busy");
                    }
                    if self
                        .wear_seen
                        .is_none_or(|at| now.saturating_sub(at) >= 30_000)
                    {
                        self.enqueue(query(0x109));
                        return Err("checkWear");
                    }
                    let mut parts = self.state.parts[..2].iter();
                    if key == "ring" {
                        if !parts.all(|x| matches!(x.wear, Some(1 | 5))) {
                            return Err("remove");
                        }
                    } else if !parts.all(|x| x.wear.is_some_and(|n| n & 2 != 0)) {
                        return Err("wear");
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
                    self.stop = Some((now + timeout, task));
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
                if self.state.bands.is_empty() {
                    return Err("unsupported");
                }
                let new = c.value == -1;
                let (name, freq, lo, hi) = if new {
                    if self.state.curves.len() >= 3 {
                        return Err("full");
                    }
                    (
                        format!("OPods {}", self.state.curves.len() + 1),
                        self.state.bands.clone(),
                        -6,
                        6,
                    )
                } else {
                    let old = self
                        .state
                        .curves
                        .iter()
                        .find(|x| i32::from(x.id) == c.value)
                        .ok_or("unsupported")?;
                    (old.name.clone(), old.frequencies.clone(), old.low, old.high)
                };
                if c.gains.len() != freq.len() || !c.gains.iter().all(|g| (lo..=hi).contains(g)) {
                    return Err("range");
                }
                let mut data = vec![
                    if new { 1 } else { 2 },
                    lo as u8,
                    hi as u8,
                    if new { 0 } else { v },
                    name.len() as u8,
                ];
                data.extend(name.as_bytes());
                data.push(freq.len() as u8);
                for (f, &g) in freq.iter().zip(&c.gains) {
                    data.extend(f.to_le_bytes());
                    data.push(g as u8)
                }
                expected = Some(c.gains.clone());
                (0x418, data, query(0x122))
            }
            k if k.starts_with("gesture.") => (
                0x401,
                self.gesture_write(k, v).ok_or("unsupported")?,
                query(0x108),
            ),
            k if k.starts_with("peer.") => {
                let i = k[5..].parse::<usize>().map_err(|_| "unsupported")?;
                let peer = self.state.peers.get(i).ok_or("unsupported")?;
                if peer.local {
                    return Err("unsupported");
                }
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
                let i = k[7..].parse::<usize>().map_err(|_| "unsupported")?;
                let peer = self.state.peers.get(i).ok_or("unsupported")?;
                if peer.local || peer.connected || !self.can_manage_peers() {
                    return Err("unsupported");
                }
                let mut data = vec![3];
                data.extend(peer.address.iter().rev());
                removed_peer = Some(peer.address);
                (0x429, data, query(0x112))
            }
            "priority" => {
                if !(self.can_host() && self.priority_supported) {
                    return Err("unsupported");
                }
                let data = if c.value == -1 {
                    vec![4, 0]
                } else {
                    let i = usize::try_from(c.value).map_err(|_| "unsupported")?;
                    let peer = self.state.peers.get(i).ok_or("unsupported")?;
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
                    .ok_or("unsupported")?;
                if !self.switch_enabled(id, key) || !self.bit(7) {
                    return Err("unsupported");
                }
                if key == "hires"
                    && v == 1
                    && self.state.value("codecs").is_some()
                    && !matches!(self.state.value("codec"), Some(3 | 7 | 8))
                {
                    return Err("codec");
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
        self.state.result.clear();
        self.state.busy = Some(c.key.clone());
        self.pending = Some(Pending {
            change: c,
            read,
            expected,
            removed_peer,
            recall_transparency,
            pushed: false,
        });
        self.queue.push_front(Query {
            cmd,
            data,
            log: false,
        });
        Ok(())
    }

    pub(super) fn ack(&mut self, q: &Query, body: &[u8], now: u64) {
        let Some(p) = self.pending.as_mut() else {
            return;
        };
        if p.read.cmd == 0 {
            let key = p.change.key.clone();
            let value = p.change.value;
            let task = match key.as_str() {
                "ring" => "ring",
                "fit" => "fit",
                "postureCalibrate" => "postureCalibrate",
                "postureDetect" => "postureDetect",
                _ => "personal",
            };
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
                if value == 0 {
                    posture.active_step = None;
                } else {
                    posture.active_step = Some(value as u8);
                    posture.live_range = None;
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
                self.enqueue(query(0x122));
                return;
            }
        }
        let removed = p.removed_peer.is_some();
        if p.pushed && self.matches_target() {
            let refresh_priority = removed && self.priority_supported;
            self.finish("confirmed");
            if refresh_priority {
                self.enqueue(Query {
                    cmd: 0x132,
                    data: vec![2],
                    log: false,
                });
            }
            return;
        }
        let follow = self.pending.as_ref().map(|p| {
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
                return;
            }
            self.queue.push_front(read);
            if key == "dual" {
                self.enqueue(query(0x112));
                if self.can_host() {
                    self.enqueue(Query {
                        cmd: 0x132,
                        data: vec![2],
                        log: false,
                    });
                }
            } else if removed && self.priority_supported {
                self.enqueue(Query {
                    cmd: 0x132,
                    data: vec![2],
                    log: false,
                });
            } else if key == "curve" {
                self.enqueue(query(0x10f))
            } else if key == "bass" && self.can_bass() {
                self.enqueue(query(0x124))
            }
        }
    }
}
