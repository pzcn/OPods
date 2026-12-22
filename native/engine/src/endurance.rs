//! Per-device, on-device prediction. The host owns persistence and timestamps.
use serde::{Deserialize, Serialize};

const MINUTE: u64 = 60_000;
const MAX_GAP: u64 = 15 * MINUTE;

#[derive(Deserialize)]
pub struct Input {
    pub t: u64,
    pub session: i64,
    /// Current activity and the mode that would be used for media playback.
    pub mode: String,
    pub target: String,
    pub levels: [Option<u8>; 2],
    pub active: [bool; 2],
    /// A repeated reading is fresh. A context change with cached levels isn't.
    pub fresh: [bool; 2],
    /// Fast Pair reports may use different rounding from the primary protocol.
    #[serde(default)]
    pub supplemental: [bool; 2],
}

#[derive(Default, Serialize)]
pub struct Estimate {
    pub minutes: [Option<u32>; 2],
    pub rates: [Option<f64>; 2],
    pub steps: [Option<u8>; 2],
    pub samples: [u32; 2],
    /// Mean absolute error of past predictions of discharge, in percentage points.
    pub errors: [Option<f64>; 2],
}

#[derive(Default, Deserialize, Serialize)]
pub struct Model {
    ears: [Ear; 2],
}

#[derive(Copy, Clone, PartialEq, Deserialize, Serialize)]
enum Mode {
    Normal,
    Anc,
    Idle,
}

impl Mode {
    fn parse(value: &str) -> Option<Self> {
        match value {
            "normal" => Some(Self::Normal),
            "anc" => Some(Self::Anc),
            "idle" => Some(Self::Idle),
            _ => None,
        }
    }
}

#[derive(Default, Deserialize, Serialize)]
struct Ear {
    history: [History; 3],
    latest: Option<Reading>,
    segment: Option<Segment>,
    steps: Vec<u8>,
    displayed: Option<(Mode, u32)>,
}

#[derive(Deserialize, Serialize)]
struct Reading {
    session: i64,
    t: u64,
    supplemental: bool,
    level: u8,
}

#[derive(Default, Deserialize, Serialize)]
struct History {
    rate: Option<f64>,
    samples: u32,
    error: Option<f64>,
}

struct Fit {
    rate: f64,
    hours: f64,
    loss: f64,
}

impl History {
    // Preview this update during the session but commit it exactly once at the end.
    fn blend(&self, fit: &Fit) -> f64 {
        let weight = 0.5 * fit.hours.min(1.0);
        self.rate
            .map_or(fit.rate, |old| old + weight * (fit.rate - old))
    }

    fn learn(&mut self, fit: &Fit) {
        // Use the prediction made before this segment, never its fitted rate.
        if let Some(rate) = self.rate {
            let miss = (fit.loss - rate * fit.hours).abs();
            let mean = self.error.unwrap_or_default();
            self.error = Some(mean + (miss - mean) / self.samples.max(1) as f64);
        }
        self.rate = Some(self.blend(fit));
        self.samples = self.samples.saturating_add(1);
    }
}

#[derive(Deserialize, Serialize)]
struct Segment {
    mode: Mode,
    level: u8,
    // Strictly descending integer levels bound this list to 99 entries.
    drops: Vec<(u64, u8)>,
}

impl Segment {
    fn fit(&self) -> Option<Fit> {
        // The level on connection may be almost depleted. Only regress between
        // observed transitions, excluding polls which repeated the same level.
        let &(start, high) = self.drops.first()?;
        let &(end, low) = self.drops.last()?;
        let elapsed = end.checked_sub(start)?;
        let loss = high.checked_sub(low)?;
        if self.drops.len() < 3 || elapsed < 15 * MINUTE || loss < 3 {
            return None;
        }
        let (mut x, mut y, mut xx, mut xy) = (0., 0., 0., 0.);
        for &(t, level) in &self.drops {
            let hours = t.checked_sub(start)? as f64 / (60 * MINUTE) as f64;
            let drop = high.checked_sub(level)? as f64;
            x += hours;
            y += drop;
            xx += hours * hours;
            xy += hours * drop;
        }
        let n = self.drops.len() as f64;
        let rate = (n * xy - x * y) / (n * xx - x * x);
        (1.0..=80.0).contains(&rate).then_some(Fit {
            rate,
            hours: elapsed as f64 / (60 * MINUTE) as f64,
            loss: loss as f64,
        })
    }
}

impl Ear {
    fn finish(&mut self) {
        if let Some(segment) = self.segment.take() {
            if let Some(fit) = segment.fit() {
                self.history[segment.mode as usize].learn(&fit);
            }
        }
        self.displayed = None;
    }

    // Cached levels can support a forecast during a pause, but must not keep an
    // expired observation alive or carry it into another connection.
    fn reading(&mut self, input: &Input, side: usize) -> Option<u8> {
        let t = input.t;
        let session = input.session;
        let supplemental = input.supplemental[side];
        if self.latest.as_ref().is_some_and(|r| {
            r.session != session || r.supplemental != supplemental || t < r.t || t - r.t > MAX_GAP
        }) {
            self.finish();
            self.latest = None;
        }
        let level = input.levels[side].filter(|v| (1..=100).contains(v) && input.mode != "end");
        if input.fresh[side] || level.is_none() {
            self.latest = level.map(|level| Reading {
                session,
                t,
                supplemental,
                level,
            });
        }
        self.latest
            .as_ref()
            .filter(|_| input.active[side])
            .map(|r| r.level)
    }

    fn observe(&mut self, input: &Input, side: usize, level: Option<u8>) {
        let (Some(mode), Some(level)) = (Mode::parse(&input.mode), level) else {
            return self.finish();
        };
        let t = input.t;
        if self
            .segment
            .as_ref()
            .is_some_and(|s| s.mode != mode || level > s.level.saturating_add(1))
        {
            self.finish();
        }
        if !input.fresh[side] {
            return;
        }
        let s = self.segment.get_or_insert(Segment {
            mode,
            level,
            drops: Vec::new(),
        });
        // Ignore a one-point rebound and the return to the previous low.
        if level < s.level {
            let step = s.level - level;
            s.level = level;
            if let Some(last) = s.drops.last_mut().filter(|last| last.0 == t) {
                last.1 = level;
                return;
            }
            s.drops.push((t, level));
            if self.steps.len() >= 16 {
                self.steps.remove(0);
            }
            self.steps.push(step);
        }
    }

    fn step(&self) -> Option<u8> {
        // Polling may skip transitions (1, 2, 2 or 5, 10, 10). Prefer the
        // largest step that explains at least 80% of recent decreases.
        if self.steps.len() < 3 {
            return None;
        }
        (1..=10).rev().find(|step| {
            let matched = self.steps.iter().filter(|&&d| d % step == 0).count();
            matched * 5 >= self.steps.len() * 4
        })
    }

    fn minutes(&mut self, mode: Mode, rate: f64, level: u8, step: Option<u8>) -> u32 {
        let raw = 60.0 * level as f64 / rate;
        let quantum = match step {
            _ if raw < 30.0 => 5,
            Some(1) => 5,
            Some(2..=5) => 10,
            _ => 15,
        };
        if let Some((old_mode, previous)) = self.displayed {
            if raw >= 5.0
                && old_mode == mode
                && (raw - previous as f64).abs() < quantum as f64 * 0.75
            {
                return previous;
            }
        }
        let minutes = if raw < 5.0 {
            (raw.floor() as u32).max(1)
        } else {
            (raw / quantum as f64).round() as u32 * quantum
        };
        self.displayed = Some((mode, minutes));
        minutes
    }
}

impl Model {
    pub fn observe(&mut self, input: Input) -> Estimate {
        let mut out = Estimate::default();
        let target = Mode::parse(&input.target).filter(|m| *m != Mode::Idle);
        for (i, ear) in self.ears.iter_mut().enumerate() {
            let level = ear.reading(&input, i);
            ear.observe(&input, i, level);
            out.steps[i] = ear.step();
            let Some(mode) = target else { continue };
            let history = &ear.history[mode as usize];
            let fit = ear
                .segment
                .as_ref()
                .filter(|s| s.mode == mode)
                .and_then(Segment::fit);
            let rate = fit.map(|f| history.blend(&f)).or(history.rate);
            out.samples[i] = history.samples;
            out.errors[i] = history.error;
            out.rates[i] = rate;
            if let (Some(level), Some(rate)) = (level, rate) {
                let level = ear.segment.as_ref().map_or(level, |s| s.level);
                out.minutes[i] = Some(ear.minutes(mode, rate, level, out.steps[i]));
            }
        }
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn reading(minute: u64, level: u8) -> Input {
        Input {
            t: minute * MINUTE,
            session: 1,
            mode: "normal".into(),
            target: "normal".into(),
            levels: [Some(level); 2],
            active: [true; 2],
            fresh: [true; 2],
            supplemental: [false; 2],
        }
    }

    fn close(model: &mut Model) -> Estimate {
        let mut input = reading(0, 0);
        input.mode = "end".into();
        model.observe(input)
    }

    fn near(value: Option<f64>, expected: f64) {
        assert!((value.unwrap() - expected).abs() < 1e-6);
    }

    #[test]
    fn excludes_partial_first_interval_repeated_polls_and_rebounds() {
        let mut model = Model::default();
        for (t, level) in [
            (0, 80),
            (1, 79),
            (4, 79),
            (6, 78),
            (7, 79),
            (9, 78),
            (11, 77),
        ] {
            assert_eq!(model.observe(reading(t, level)).minutes, [None; 2]);
        }
        let p = model.observe(reading(16, 76));
        near(p.rates[0], 12.);
        assert_eq!(p.minutes, [Some(380); 2]);
        assert_eq!(p.samples, [0; 2]);
        assert_eq!(p.steps, [Some(1); 2]);
        let ended = close(&mut model);
        assert_eq!(ended.minutes, [None; 2]);
        assert_eq!(ended.samples, [1; 2]);
        assert_eq!(ended.errors, [None; 2]);
    }

    #[test]
    fn learns_each_ear_independently_even_with_a_missed_report() {
        let mut model = Model::default();
        for (t, left, right) in [(0, 100, 95), (5, 95, 94), (15, 90, 93), (25, 80, 92)] {
            model.observe(Input {
                levels: [Some(left), Some(right)],
                ..reading(t, left)
            });
        }
        let p = model.observe(Input {
            levels: [Some(75), Some(91)],
            ..reading(35, 75)
        });
        assert_eq!(p.steps, [Some(5), Some(1)]);
        near(p.rates[0], 42.);
        near(p.rates[1], 6.);
        assert_eq!(p.minutes, [Some(110), Some(910)]);
        let single = model.observe(Input {
            active: [false, true],
            ..reading(36, 91)
        });
        assert_eq!(single.minutes, [None, Some(910)]);
        assert_eq!(single.samples, [1, 0]);
    }

    #[test]
    fn interruptions_never_join_unrelated_drops() {
        for interruption in [
            Input {
                mode: "anc".into(),
                ..reading(14, 70)
            },
            Input {
                mode: "unknown".into(),
                ..reading(14, 70)
            },
            Input {
                mode: "call".into(),
                ..reading(14, 70)
            },
            Input {
                mode: "idle".into(),
                ..reading(14, 70)
            },
            Input {
                active: [false; 2],
                ..reading(14, 70)
            },
            Input {
                session: 2,
                ..reading(14, 70)
            },
            Input {
                levels: [None, Some(127)],
                ..reading(14, 70)
            },
            reading(14, 0),
            reading(14, 95), // Charged without a charging flag.
            reading(0, 70),  // Clock reset.
            reading(30, 70), // Missing reports.
        ] {
            let mut model = Model::default();
            for (t, level) in [(0, 85), (2, 80), (12, 75)] {
                model.observe(reading(t, level));
            }
            model.observe(interruption);
            model.observe(reading(32, 65));
            assert_eq!(close(&mut model).samples, [0; 2]);
        }
    }

    #[test]
    fn context_events_do_not_substitute_for_a_fresh_sample() {
        let mut model = Model::default();
        for (t, level) in [(0, 95), (1, 90), (11, 90), (21, 85), (31, 85), (41, 80)] {
            model.observe(Input {
                fresh: [true, t != 11 && t != 31],
                ..reading(t, level)
            });
        }
        let result = close(&mut model);
        near(result.rates[0], 15.);
        assert_eq!(result.rates[1], None);
    }

    #[test]
    fn source_change_splits_only_the_affected_ear() {
        let mut model = Model::default();
        for (t, level) in [(0, 99), (5, 95), (15, 90), (25, 85)] {
            model.observe(Input {
                supplemental: [t >= 15, false],
                ..reading(t, level)
            });
        }
        let p = close(&mut model);
        assert_eq!(p.samples, [0, 1]);
        near(p.rates[1], 30.);
    }

    #[test]
    fn detects_step_from_mixed_multiples_and_adapts_to_new_resolution() {
        let mut model = Model::default();
        for (i, level) in [100, 99, 97, 95, 94, 92, 90].into_iter().enumerate() {
            model.observe(reading(i as u64 * 5, level));
        }
        assert_eq!(close(&mut model).steps, [Some(1); 2]);
        for session in 2..=4 {
            for (i, level) in [100, 95, 85, 75, 70, 60, 50].into_iter().enumerate() {
                model.observe(Input {
                    session,
                    ..reading(i as u64 * 10, level)
                });
            }
        }
        assert_eq!(close(&mut model).steps, [Some(5); 2]);
    }

    #[test]
    fn playback_estimate_ignores_rebounds_and_expires_without_reports() {
        let mut model = Model::default();
        for i in 0..=4 {
            model.observe(reading(i * 5, 80 - i as u8));
        }
        let rebound = model.observe(reading(21, 77));
        assert_eq!(rebound.minutes, [Some(380); 2]);
        for t in [25, 37] {
            let paused = model.observe(Input {
                mode: "idle".into(),
                fresh: [false; 2],
                ..reading(t, 77)
            });
            assert_eq!(paused.minutes[0].is_some(), t == 25);
        }
        assert_eq!(model.observe(reading(40, 75)).minutes, [Some(375); 2]);
    }

    #[test]
    fn idle_and_anc_do_not_contaminate_playback_or_share_baselines() {
        let mut model = Model::default();
        for mode in ["normal", "idle", "anc"] {
            for i in 0..=4 {
                let loss = match mode {
                    "normal" => 2,
                    "idle" => 1,
                    _ => 3,
                };
                let p = model.observe(Input {
                    mode: mode.into(),
                    target: if mode == "anc" {
                        "anc".into()
                    } else {
                        "normal".into()
                    },
                    ..reading(i * 10, 90 - i as u8 * loss)
                });
                if mode == "idle" {
                    near(p.rates[0], 12.);
                }
                if mode == "anc" && i == 0 {
                    assert_eq!(p.minutes, [None; 2]);
                }
            }
        }
        close(&mut model);
        near(model.ears[0].history[Mode::Idle as usize].rate, 6.);
        near(model.ears[0].history[Mode::Normal as usize].rate, 12.);
        near(model.ears[0].history[Mode::Anc as usize].rate, 18.);
        assert_eq!(
            model
                .observe(Input {
                    target: "unknown".into(),
                    ..reading(50, 70)
                })
                .minutes,
            [None; 2]
        );
    }

    #[test]
    fn evaluates_prior_prediction_and_commits_each_segment_once() {
        let mut model = Model::default();
        for session in 1..=2 {
            for i in 0..=7 {
                let p = model.observe(Input {
                    session,
                    ..reading(i * 10, 100 - (i * session as u64 * 2) as u8)
                });
                if session == 2 && i == 0 {
                    near(p.rates[0], 12.);
                    assert_eq!(p.samples, [1; 2]);
                }
            }
        }
        let p = close(&mut model);
        near(p.rates[0], 18.);
        near(p.errors[0], 12.);
        assert_eq!(p.samples, [2; 2]);
        assert_eq!(close(&mut model).samples, [2; 2]);
    }
}
