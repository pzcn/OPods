use opods_core::{
    catalog::{firmware_marker, product, resolve, Profile, PROFILES},
    oplus::Oplus,
    testkit::Preview,
    wire::{encode, FastPair, Stream},
    *,
};
use std::collections::BTreeSet;

fn change(key: &str, value: i32) -> Event<'static> {
    Event::Change(Change {
        key: key.to_owned(),
        value,
        ..Default::default()
    })
}
fn preview(clip: bool) -> Preview {
    let mut p = Preview::new(clip);
    let result = p.update(Event::Poll, 1);
    assert!(result.frames.is_empty());
    assert!(p.current().verified && p.current().ready);
    p
}
#[test]
fn profile_sanity() {
    assert_eq!(PROFILES.len(), 137);
    let mut ids = BTreeSet::new();
    let mut names = BTreeSet::new();
    for p in PROFILES.iter() {
        assert!(ids.insert(p.id.as_str()));
        names.insert(p.name.as_str());
        assert_eq!(resolve(&p.id, &p.name).unwrap().name, p.name);
        assert_eq!(product(u32::from_str_radix(&p.id, 16).unwrap()), p.id);
        assert!(p.modes.iter().all(|x| x.0 < 32));
    }
    assert_eq!(names.len(), 133);
    assert!(resolve("067410", "OPPO Enco X3i").is_none());
    assert!(resolve("060C12", "My buds").is_none());
    assert_eq!(product(0x108101), "068414");
}
#[test]
fn split_combined_and_multibyte() {
    assert_eq!(encode(0x100, 1, &[]), [0xaa, 7, 0, 0, 0, 1, 1, 0, 0]);
    let packet = encode(0x8106, 240, &[0, 3, 1, 82, 2, 76, 3, 188]);
    assert_eq!(
        packet,
        [170, 15, 0, 0, 6, 129, 240, 8, 0, 0, 3, 1, 82, 2, 76, 3, 188]
    );
    let mut raw = vec![17, 31, 170, 1, 0, 33];
    raw.extend(packet);
    raw.extend(encode(0x103, 4, &[7; 300]));
    for n in 1..24 {
        let mut s = Stream::default();
        let all = raw.chunks(n).flat_map(|b| s.feed(b)).collect::<Vec<_>>();
        assert_eq!(all.len(), 2);
        assert_eq!(all[1].data, [7; 300]);
    }
}
#[test]
fn inconsistent_header_does_not_block_the_next_valid_frame() {
    // The outer header claims 4096 bytes, the inner payload length says zero.
    let mut data = vec![0xaa, 0x80, 0x20, 0, 0, 0, 1, 1, 0, 0];
    data.extend(encode(0x106, 2, &[1, 2, 3]));
    for split in 1..=data.len() {
        let mut stream = Stream::default();
        let packets = data
            .chunks(split)
            .flat_map(|b| stream.feed(b))
            .collect::<Vec<_>>();
        assert_eq!(packets.len(), 1);
        assert_eq!((packets[0].cmd, packets[0].seq), (0x106, 2));
    }
}

#[test]
fn whole_frames_preserve_embedded_headers_and_length_boundaries() {
    for size in [0, 1, 120, 121, 122, 255, 4096 - 7] {
        let data = vec![0xaa; size];
        let bytes = encode(0x123, 1, &data);
        for split in [1, 2, 3, 7, 127, 2048, 4096] {
            let mut stream = Stream::default();
            let packets = bytes
                .chunks(split)
                .flat_map(|b| stream.feed(b))
                .collect::<Vec<_>>();
            assert_eq!(packets.len(), 1);
            assert_eq!(packets[0].data, data);
        }
    }
}

#[test]
fn checked_slices() {
    let mut s = Stream::default();
    let a = [170, 6, 9, 0, 0, 4, 2, 255];
    let z = [170, 6, 11, 0, 1, 1, 0, 5];
    assert!(s.feed(&z).is_empty());
    assert!(s.feed(&a).is_empty());
    let mut bad = z;
    bad[4] = 7;
    assert!(s.feed(&bad).is_empty());
    assert!(s.feed(&a).is_empty());
    assert_eq!(s.feed(&z)[0].data, [5]);
}
#[test]
fn battery_observations_are_independent_of_ui_changes() {
    let mut d = Oplus::new("Enco");
    d.state.product = "067410".into();
    let frame = encode(0x204, 255, &[1, 2, 1, 80, 2, 71]);
    d.update(Event::Received(&frame), 0);
    let repeated = d.update(Event::Received(&frame), 1);
    assert!(repeated.snapshot.is_none());
    assert_eq!(repeated.power[0].source, "push");
    assert_eq!(repeated.power[0].fresh, [true, true, false]);
    let mut joined = frame.clone();
    joined.extend(encode(0x204, 255, &[1, 1, 1, 79]));
    let both = d.update(Event::Received(&joined), 2);
    assert_eq!(both.power.len(), 2);
    assert_eq!(both.power[0].parts[0].percent, Some(80));
    assert_eq!(both.power[1].parts[0].percent, Some(79));
    let fast = d.update(Event::FastPair(&[3, 3, 0, 3, 44, 55, 66]), 3);
    assert_eq!(fast.power[0].source, "fast");
    assert_eq!(fast.power[0].fresh, [false, true, true]);
    let bad = encode(0x204, 255, &[1, 2, 1, 109, 2, 78]);
    assert!(d.update(Event::Received(&bad), 4).power.is_empty());
    assert!(d.update(Event::Poll, 300_005).power.is_empty());
}
#[test]
fn battery_count_excludes_extension_bytes_from_queries_and_pushes() {
    let mut d = driver_with_capabilities(resolve("067410", "").unwrap(), &[]);
    let query = only_frame(&d.update(Event::Refresh, 100));
    assert_eq!(query.cmd, 0x106);
    let reply = encode(0x8106, query.seq, &[0, 2, 1, 88, 2, 0x80 | 75, 3, 15]);
    let batch = d.update(Event::Received(&reply), 110);
    assert_eq!(batch.power.len(), 1);
    let report = &batch.power[0];
    assert_eq!(report.fresh, [true, true, false]);
    assert_eq!(report.parts[0].percent, Some(88));
    assert_eq!(report.parts[1].percent, Some(75));
    assert!(report.parts[1].charging);
    assert_eq!(report.parts[2].percent, None);

    let push = encode(0x204, 255, &[1, 2, 1, 0xff, 2, 74, 0xfe]);
    let batch = d.update(Event::Received(&push), 120);
    assert_eq!(batch.power.len(), 1);
    assert_eq!(batch.power[0].fresh, [false, true, false]);
    assert_eq!(batch.power[0].parts[0].percent, None);
    assert_eq!(batch.power[0].parts[1].percent, Some(74));
    assert!(!batch.power[0].parts[1].charging);

    for invalid in [
        &[1, 0, 1, 55][..],      // no declared readings
        &[1, 2, 1, 55, 2],       // missing value
        &[1, 2, 1, 55, 1, 3, 4], // duplicate part, even with an extension
    ] {
        let push = encode(0x204, 255, invalid);
        assert!(d.update(Event::Received(&push), 130).power.is_empty());
        assert_eq!(d.current().parts[1].percent, Some(74));
    }
}

#[test]
fn fast_pair_standalone_message_may_be_payload_of_a_buffered_frame() {
    let mut stream = FastPair::default();
    let message = [3, 3, 0, 3, 80, 70, 60];
    assert_eq!(stream.feed(&message), Some([80, 70, 60]));
    assert_eq!(stream.feed(&[2, 1, 0, 7]), None);
    assert_eq!(stream.feed(&message), None);
    assert_eq!(stream.feed(&message), Some([80, 70, 60]));
}

#[test]
fn fast_pair_stream() {
    let mut s = FastPair::default();
    assert_eq!(s.feed(&[3, 3, 0, 3, 78]), None);
    assert_eq!(s.feed(&[58, 90]), Some([78, 58, 90]));
    let mut data = [2, 1, 0, 0].repeat(1_030);
    data.extend([3, 3, 0, 3, 81, 72, 60, 3, 3, 0, 3, 80, 71, 59, 3, 3, 0]);
    assert_eq!(s.feed(&data), Some([80, 71, 59]));
    assert_eq!(s.feed(&[3, 79, 70, 58]), Some([79, 70, 58]));
}

#[test]
fn closing_fast_pair_forgets_partial_frames_and_only_supplemental_readings() {
    let mut d = preview(false);
    d.update(Event::Received(&encode(0x204, 255, &[1, 1, 1, 79])), 100);
    let wear = d.current().parts[1].wear;
    d.update(
        Event::FastPair(&[3, 3, 0, 3, 50, 0x80 | 61, 62, 3, 3, 0, 3, 21]),
        101,
    );
    assert!(d.current().parts[1].charging);
    let closed = d.update(Event::FastPairClosed, 102);
    assert!(closed.power.is_empty());
    assert_eq!(d.current().parts[0].percent, Some(79));
    assert_eq!(d.current().parts[1].wear, wear);
    assert!(!d.current().parts[1].charging);
    assert_eq!(d.current().parts[1].percent, None);
    assert_eq!(d.current().parts[2].percent, None);
    let next = d.update(Event::FastPair(&[3, 3, 0, 3, 41, 42, 43]), 103);
    assert_eq!(next.power[0].fresh, [false, true, true]);
    assert_eq!(d.current().parts[1].percent, Some(42));
    assert_eq!(d.current().parts[2].percent, Some(43));
}

#[test]
fn capabilities() {
    let x = preview(false);
    let c = preview(true);
    assert_eq!(x.current().value("anc"), Some(7));
    assert_eq!(c.current().value("anc"), None);
    assert_eq!(x.current().color, Some(2));
    assert_eq!(c.current().color, Some(1));
    assert!(x.current().bands.len() == 6 && c.current().bands.is_empty());
    assert_eq!(c.current().value("lost"), Some(1));
    assert!(x.current().parts[2].charging);
    assert_eq!(x.current().parts[2].percent, Some(60));
}
#[test]
fn write_is_not_authoritative() {
    let mut x = preview(false);
    x.ignore = true;
    x.update(change("anc", 2), 2);
    assert_eq!(x.current().result, "mismatch");
    assert_eq!(x.current().value("anc"), Some(7));
    x.ignore = false;
    x.reject = Some(14);
    x.update(change("anc", 1), 3);
    assert_eq!(x.current().result, "wear");
    x.update(change("anc", 2), 4);
    assert_eq!(x.current().value("anc"), Some(2));
    assert_eq!(x.current().result, "confirmed");
    x.update(change("anc", 911), 5);
    assert_eq!(x.current().result, "unsupported");
    let mut clip = preview(true);
    clip.update(change("anc", 1), 2);
    assert_eq!(clip.current().result, "unsupported");
}

fn noise_driver(p: impl std::borrow::Borrow<Profile>) -> Oplus {
    driver_with_capabilities(p.borrow(), &[7, 8]) // Switch writes and noise control.
}

fn driver_with_capabilities(p: impl std::borrow::Borrow<Profile>, bits: &[usize]) -> Oplus {
    let p = p.borrow();
    let id = u32::from_str_radix(&p.id, 16).unwrap().to_le_bytes();
    let mut driver = Oplus::new(&p.name);
    let mut batch = driver.update(Event::Poll, 0);
    for now in 1..=20 {
        let Some(frame) = batch.frames.first() else {
            break;
        };
        let packet = Stream::default().feed(frame).remove(0);
        let body = match packet.cmd {
            0x100 => {
                let len = bits.iter().map(|&b| 2 + b / 8).max().unwrap_or(9);
                let mut reply = vec![0; len];
                for &bit in bits {
                    reply[1 + bit / 8] |= 1 << (bit % 8);
                }
                reply
            }
            0x103 => vec![0, id[0], id[1], id[2]],
            0x106 => vec![0, 1, 1, 80],
            0x10c if packet.data == [1, 1] => vec![0, 1, 1, 1],
            0x10c => vec![0, 2, packet.data[1], 7],
            0x10d if p.switches.contains(&9) => vec![0, 1, 9, 0],
            _ => vec![0, 0],
        };
        let reply = encode(packet.cmd | 0x8000, packet.seq, &body);
        batch = driver.update(Event::Received(&reply), now);
    }
    assert!(
        driver.current().verified && driver.current().ready,
        "{}",
        p.id
    );
    driver
}

fn noise_round_trip(d: &mut Oplus, now: u64, target: i32, slot: u8, reported: u8) {
    let write = d.update(change("anc", target), now);
    assert_eq!(write.frames.len(), 1, "{}", d.current().product);
    let packet = Stream::default().feed(&write.frames[0]).remove(0);
    let mask = (1u32 << slot).to_le_bytes();
    let bytes = &mask[..=usize::from(slot / 8)];
    assert_eq!(packet.cmd, 0x404);
    assert_eq!(
        packet.data,
        [&[1, 1], bytes].concat(),
        "{}",
        d.current().product
    );
    let ack = encode(0x8404, packet.seq, &[0]);
    let read = d.update(Event::Received(&ack), now + 1);
    let query = Stream::default().feed(&read.frames[0]).remove(0);
    assert_eq!(query.cmd, 0x10c);
    assert_eq!(query.data, [1, 1]);
    let mut body = vec![0, 1, 1];
    body.extend((1u32 << reported).to_le_bytes());
    let reply = encode(0x810c, query.seq, &body);
    let done = d.update(Event::Received(&reply), now + 2);
    assert!(
        done.frames.is_empty(),
        "unexpected follow-up after noise change"
    );
}

#[test]
fn entering_anc_uses_the_group_and_accepts_the_headsets_strength() {
    for p in PROFILES.iter() {
        let mut d = noise_driver(p);
        let Some(group) = p.anc_slot(5) else {
            assert!(d.update(change("anc", 5), 21).frames.is_empty(), "{}", p.id);
            assert_eq!(d.current().result, "unsupported", "{}", p.id);
            continue;
        };
        let mut now = 21;
        for &(slot, mode) in &p.modes {
            if matches!(mode, 3 | 4 | 5 | 7 | 8) {
                noise_round_trip(&mut d, now, 5, group, slot);
                assert_eq!(d.current().value("anc"), Some(mode), "{}", p.id);
                assert_eq!(d.current().result, "confirmed", "{}", p.id);
                now += 3;
            }
        }
    }
}

#[test]
fn adaptive_group_recalls_a_level_but_explicit_levels_must_match() {
    for id in ["06EC10", "067814"] {
        let profile = PROFILES.iter().find(|p| p.id == id).unwrap();
        let mut d = noise_driver(profile);
        let mut now = 21;
        // Enco X4 and OnePlus Buds Pro 4 use slot 11 for Adaptive and 12–14 for its children.
        for (target, sent, reported, actual, result) in [
            (10, 11, 11, 10, "confirmed"),
            (10, 11, 12, 11, "confirmed"),
            (10, 11, 13, 12, "confirmed"),
            (10, 11, 14, 13, "confirmed"),
            (11, 12, 12, 11, "confirmed"),
            (12, 13, 13, 12, "confirmed"),
            (13, 14, 14, 13, "confirmed"),
            (11, 12, 13, 12, "mismatch"),
            (13, 14, 11, 10, "mismatch"),
            (10, 11, 7, 7, "mismatch"),
            (5, 1, 12, 11, "mismatch"),
        ] {
            noise_round_trip(&mut d, now, target, sent, reported);
            assert_eq!(d.current().value("anc"), Some(actual), "{id}");
            assert_eq!(d.current().result, result, "{id}: {target} -> {actual}");
            now += 3;
        }
    }
}

#[test]
fn adaptive_without_levels_rejects_level_commands() {
    for id in ["06BC10", "068C10", "06C010", "065414"] {
        let profile = PROFILES.iter().find(|p| p.id == id).unwrap();
        let mut d = noise_driver(profile);
        noise_round_trip(&mut d, 21, 10, 11, 11);
        assert_eq!(d.current().result, "confirmed", "{id}");
        for level in 11..=13 {
            assert!(d.update(change("anc", level), 24).frames.is_empty(), "{id}");
            assert_eq!(d.current().result, "unsupported", "{id}");
            assert_eq!(d.current().value("anc"), Some(10), "{id}");
        }
    }
}

#[test]
fn transparency_writes_and_readbacks_follow_each_profiles_variants() {
    for p in PROFILES.iter() {
        let mut d = noise_driver(p);
        let Some(voice) = p.anc_slot(6) else {
            assert!(d.update(change("anc", 6), 21).frames.is_empty(), "{}", p.id);
            assert_eq!(d.current().result, "unsupported", "{}", p.id);
            if let Some(group) = p.anc_slot(2) {
                noise_round_trip(&mut d, 22, 2, group, group);
                assert_eq!(d.current().result, "confirmed", "{}", p.id);
            } else {
                assert!(d.update(change("anc", 2), 22).frames.is_empty(), "{}", p.id);
            }
            continue;
        };

        // Fixtures for both protocol layouts, independent of the slot resolver.
        let standard = match voice {
            3 => 2,
            9 => {
                assert_eq!(d.current().value("cycle"), Some(7), "{}", p.id);
                8
            }
            _ => panic!("missing transparency fixture for {}", p.id),
        };
        let group = 2;
        let off = p.anc_slot(1).unwrap();
        noise_round_trip(&mut d, 21, 1, off, off);
        // Only a dedicated group can recall voice enhancement on entry.
        noise_round_trip(&mut d, 24, 2, group, voice);
        let expected = if group != standard {
            "confirmed"
        } else {
            "mismatch"
        };
        assert_eq!(d.current().result, expected, "{}", p.id);
        assert_eq!(d.current().value("anc"), Some(6), "{}", p.id);
        let anc = p.anc_slot(5).unwrap();
        noise_round_trip(&mut d, 27, 5, anc, anc);
        noise_round_trip(&mut d, 30, 2, group, standard);
        assert_eq!(d.current().result, "confirmed", "{}", p.id);
        assert_eq!(d.current().value("anc"), Some(2), "{}", p.id);
        let mut now = 33;
        for (target, sent, report, actual) in [
            (6, voice, voice, 6),
            (2, standard, voice, 6),
            (2, standard, standard, 2),
            (6, voice, standard, 2),
        ] {
            noise_round_trip(&mut d, now, target, sent, report);
            let result = if target == actual {
                "confirmed"
            } else {
                "mismatch"
            };
            assert_eq!(d.current().value("anc"), Some(actual), "{}", p.id);
            assert_eq!(d.current().result, result, "{}", p.id);
            now += 3;
        }
    }
}

#[test]
fn transparency_recalled_before_ack_does_not_trigger_another_write() {
    for p in PROFILES.iter().filter(|p| p.anc_slot(6) == Some(9)) {
        let mut d = noise_driver(p);
        let write = d.update(change("anc", 2), 21);
        let packet = Stream::default().feed(&write.frames[0]).remove(0);
        assert_eq!(packet.data, [1, 1, 4]);
        let push = encode(0x204, 255, &[3, 1, 1, 0, 2]);
        assert!(d.update(Event::Received(&push), 22).frames.is_empty());
        let ack = encode(0x8404, packet.seq, &[0]);
        assert!(d.update(Event::Received(&ack), 23).frames.is_empty());
        assert_eq!(d.current().result, "confirmed", "{}", p.id);
        assert_eq!(d.current().value("anc"), Some(6), "{}", p.id);
        noise_round_trip(&mut d, 24, 2, 8, 8);
        assert_eq!(d.current().result, "confirmed", "{}", p.id);
        assert_eq!(d.current().value("anc"), Some(2), "{}", p.id);
    }
}

#[test]
fn independent_voice_switch_does_not_change_transparency() {
    for p in PROFILES.iter().filter(|p| p.switches.contains(&9)) {
        let mut d = noise_driver(p);
        let anc = d.current().value("anc");
        let write = d.update(change("voice", 1), 21);
        let packet = Stream::default().feed(&write.frames[0]).remove(0);
        assert_eq!(packet.cmd, 0x403);
        assert_eq!(packet.data, [9, 1], "{}", p.id);
        let ack = encode(0x8403, packet.seq, &[0]);
        let read = d.update(Event::Received(&ack), 22);
        let query = Stream::default().feed(&read.frames[0]).remove(0);
        assert_eq!(query.cmd, 0x10d);
        assert_eq!(query.data, [1, 9]);
        let reply = encode(0x810d, query.seq, &[0, 1, 9, 1]);
        d.update(Event::Received(&reply), 23);
        assert_eq!(d.current().value("voice"), Some(1), "{}", p.id);
        assert_eq!(d.current().result, "confirmed", "{}", p.id);
        assert_eq!(d.current().value("anc"), anc, "{}", p.id);
    }
}

#[test]
fn timeout_recovers() {
    let mut x = preview(false);
    x.silent = true;
    x.update(change("eq", 2), 3);
    assert_eq!(x.current().value("eq"), Some(0));
    x.silent = false;
    x.update(Event::Poll, 3100);
    assert_eq!(x.current().result, "timeout");
    assert!(x.current().busy.is_none());
    x.update(change("eq", 2), 3200);
    assert_eq!(x.current().value("eq"), Some(2));
}
#[test]
fn invalid_and_missing_parts() {
    let mut x = preview(false);
    for t in [
        vec![1, 0],
        vec![1, 2, 1, 4],
        vec![1, 1, 2, 126],
        vec![1, 1, 4, 60],
    ] {
        x.update(Event::Received(&encode(0x204, 255, &t)), 5);
        assert_eq!(x.current().parts[0].percent, Some(82));
    }
    x.update(Event::DemoCase, 6);
    assert_eq!(x.current().parts[2].percent, None);
    assert_eq!(x.current().parts[1].percent, None);
    x.update(Event::DemoCase, 7);
    assert_eq!(x.current().parts[1].percent, Some(76));
}
#[test]
fn settings_and_gestures() {
    let mut x = preview(false);
    for (key, v) in [
        ("eq", 7),
        ("spatial", 2),
        ("game", 1),
        ("gesture.1.1.2", 5),
        ("prompt", 9),
        ("cycle", 6),
    ] {
        x.update(change(key, v), 10);
        assert_eq!(x.current().value(key), Some(v), "{key}");
        assert_eq!(x.current().result, "confirmed");
    }
    assert_eq!(x.current().value("gesture.2.1.2"), Some(6));
}
#[test]
fn custom_curve_bounds_and_round_trip() {
    let mut x = preview(false);
    let curve = |v, n| {
        Event::Change(Change {
            key: "curve".into(),
            value: v,
            gains: vec![n; 6],
            ..Default::default()
        })
    };
    x.update(curve(-1, 12), 10);
    assert_eq!(x.current().result, "range");
    x.update(curve(-1, -3), 11);
    assert_eq!(x.current().curves[0].gains, vec![-3; 6]);
    x.update(curve(4, 2), 12);
    assert_eq!(x.current().curves[0].gains, vec![2; 6]);
    x.update(change("eq", 4), 13);
    assert_eq!(x.current().result, "confirmed");
    assert_eq!(x.current().value("eq"), Some(4));
}
#[test]
fn test_and_find_are_exclusive() {
    let mut x = preview(false);
    x.update(change("ring", 1), 4);
    assert_eq!(x.current().result, "remove");
    x.update(change("fit", 1), 6);
    assert_eq!(x.current().value("fitLeft"), Some(1));
    x.update(Event::Poll, 10);
    x.update(change("ring", 1), 42000);
    assert_eq!(x.current().result, "remove");
}
#[test]
fn host_state() {
    let mut x = preview(true);
    assert_eq!(x.current().peers.len(), 2);
    assert_eq!(x.current().peers[0].device_type, 1);
    assert_eq!(x.current().peers[1].device_type, 2);
    assert_eq!(x.current().value("priority"), Some(-1));
    assert!(x.current().controls.contains_key("forget.1"));
    assert!(!x.current().controls.contains_key("forget.0"));

    // Connect remote peer -> forget is disallowed while connected.
    x.update(change("peer.1", 1), 7);
    assert!(x.current().peers[1].connected);
    assert!(!x.current().controls.contains_key("forget.1"));
    x.update(change("forget.1", 1), 8);
    assert_eq!(x.current().result, "unsupported");
    x.update(change("peer.0", 0), 9);
    assert_eq!(x.current().result, "unsupported");

    // Set priority to peer 1 and verify readback via 0x132.
    x.update(change("priority", 1), 10);
    assert_eq!(x.current().result, "confirmed");
    assert_eq!(x.current().value("priority"), Some(1));
    assert!(x.current().peers[1].priority);
    assert!(!x.current().peers[0].priority);

    // Revert priority to automatic (-1).
    x.update(change("priority", -1), 11);
    assert_eq!(x.current().result, "confirmed");
    assert_eq!(x.current().value("priority"), Some(-1));
    assert!(!x.current().peers[1].priority);

    // Pin peer 1 as priority again, then disconnect and forget it -> priority clears automatically.
    x.update(change("priority", 1), 12);
    assert_eq!(x.current().value("priority"), Some(1));
    x.update(change("peer.1", 0), 13);
    assert!(!x.current().peers[1].connected);
    assert!(x.current().controls.contains_key("forget.1"));
    x.update(change("forget.1", 1), 14);
    assert_eq!(x.current().result, "confirmed");
    assert_eq!(x.current().peers.len(), 1);
    assert_eq!(x.current().value("priority"), Some(-1));
    assert!(!x.current().peers[0].priority);
}
#[test]
fn unknown_device_no_write() {
    let mut x = Oplus::new("Other");
    x.update(Event::Poll, 0);
    x.update(Event::Received(&encode(0x8100, 1, &[0, 255, 255, 255])), 2);
    x.update(Event::Received(&encode(0x8103, 2, &[0, 255, 1, 1])), 3);
    assert!(!x.current().verified);
    let result = x.update(change("anc", 1), 4);
    assert!(result.frames.is_empty());
    assert_eq!(x.current().result, "unsupported");
}
#[test]
fn malformed_inputs_never_override_identification() {
    let mut demo = preview(false);
    let mut seed = 0x12345678u32;
    for i in 0..900 {
        let mut data = vec![];
        for _ in 0..i % 37 {
            seed = seed.wrapping_mul(1664525).wrapping_add(1013904223);
            data.push((seed >> 24) as u8)
        }
        demo.update(
            Event::Received(&encode([0x503, 0x204, 0x506, 0x508][i % 4], 255, &data)),
            i as u64,
        );
    }
    assert_eq!(demo.current().product, "067410");
}

#[test]
fn hearing_snapshot_has_both_sides_only_when_reported() {
    let mut x = preview(false);
    let before = x.current().hearing.unwrap();
    assert_eq!(before[0], [1, 0, -2, 3, 4, 2]);
    assert_eq!(before[1][0], 0);
    x.update(Event::Received(&encode(0x8115, 74, &[0, 3, 12, 1, 1])), 22);
    assert_eq!(x.current().hearing, Some(before));
    assert_eq!(preview(true).current().hearing, None);
}

#[test]
fn eq_modes_and_firmware_gated_presets() {
    assert_eq!(firmware_marker(""), 0);
    assert_eq!(firmware_marker("101.101"), 101);
    assert_eq!(firmware_marker("118.119.0"), 118);
    assert_eq!(firmware_marker("0.130.0"), 130);
    assert_eq!(firmware_marker("0.130"), 130);
    assert_eq!(firmware_marker("136.136.0.136.136.0"), 136);

    let x3 = preview(false);
    assert_eq!(x3.current().eq_modes.get(&0), Some(&26));
    assert_eq!(x3.current().eq_modes.get(&1), Some(&27));
    assert_eq!(x3.current().eq_modes.get(&7), Some(&30));

    // Enco Clip2 on firmware 101 hides slot 1 (requires >=130), then unlocks on >=130.
    let clip = preview(true);
    assert_eq!(
        clip.current().controls.get("eq").unwrap().options,
        vec![0, 3, 2, 4]
    );
    assert_eq!(clip.current().eq_modes.get(&0), Some(&26));
    assert_eq!(clip.current().eq_modes.get(&1), Some(&41));

    let mut d = Oplus::new("OPPO Enco Clip2");
    d.update(Event::Poll, 0);
    d.update(Event::Received(&encode(0x8100, 1, &[0, 255, 255])), 1);
    let mut batch = d.update(
        Event::Received(&encode(0x8103, 2, &[0, 0x10, 0xE0, 0x06])),
        2,
    );
    d.update(Event::Received(&encode(0x504, 255, &[0])), 3);
    assert_eq!(
        d.current().controls.get("eq").unwrap().options,
        vec![0, 3, 2, 4]
    );

    let mut fw = vec![0u8];
    fw.extend_from_slice(b"\x021,2,130,2,2,130");
    let mut now = 4u64;
    for _ in 0..8 {
        let Some(frame) = batch.frames.first() else {
            break;
        };
        let packets = Stream::default().feed(frame);
        let Some(pkt) = packets.first() else {
            break;
        };
        let reply = if pkt.cmd == 0x105 {
            fw.clone()
        } else {
            vec![0, 0]
        };
        batch = d.update(
            Event::Received(&encode(pkt.cmd | 0x8000, pkt.seq, &reply)),
            now,
        );
        if pkt.cmd == 0x105 {
            break;
        }
        now += 10;
    }
    assert_eq!(d.current().firmware, "130.130");
    assert_eq!(
        d.current().controls.get("eq").unwrap().options,
        vec![0, 3, 2, 4, 1]
    );
}

#[test]
fn fast_pair_does_not_overwrite_primary_or_closed_case() {
    let mut x = preview(false);
    x.update(Event::FastPair(&[3, 3, 0, 3, 44, 55, 66]), 100);
    assert_eq!(x.current().parts[0].percent, Some(82));
    x.update(Event::Received(&encode(0x204, 255, &[1, 1, 1, 79])), 111);
    x.update(Event::FastPair(&[3, 3, 0, 3, 44, 55, 66]), 112);
    assert_eq!(x.current().parts[2].percent, Some(66));
    x.update(Event::FastPair(&[3, 3, 0, 3, 44, 51, 63]), 113);
    assert_eq!(x.current().parts[2].percent, Some(63));
    x.update(Event::DemoCase, 115);
    x.update(Event::FastPair(&[3, 3, 0, 3, 44, 51, 63]), 116);
    assert_eq!(x.current().parts[2].percent, None);
}
#[test]
fn finder_has_deadline_and_wearing_stops_it() {
    let mut x = preview(false);
    x.update(
        Event::Received(&encode(0x204, 255, &[2, 3, 1, 5, 2, 5, 3, 4])),
        10,
    );
    let r = x.update(change("ring", 1), 12);
    assert_eq!(x.current().value("ring"), Some(1));
    assert_eq!(r.wake_ms, Some(8000));
    x.update(
        Event::Received(&encode(0x204, 255, &[2, 3, 1, 7, 2, 5, 3, 4])),
        12,
    );
    x.update(Event::Poll, 14);
    assert_eq!(x.current().value("ring"), Some(0));
}
#[test]
fn legacy_realme_only_relaxes_seq_for_known_device() {
    let mut x = Oplus::new("realme Buds T100");
    x.update(Event::Poll, 0);
    let mut wire = encode(0x8100, 93, &[0, 255, 255]);
    wire[2] = 4;
    assert!(!x.update(Event::Received(&wire), 10).frames.is_empty());
    x.update(
        Event::Received(&encode(0x8103, 17, &[0, 0x20, 0x00, 0x06])),
        12,
    );
    assert_eq!(x.current().product, "060020");
    let mut other = Oplus::new("Enco X3");
    other.update(Event::Poll, 0);
    assert!(other.update(Event::Received(&wire), 10).frames.is_empty());
    assert_eq!(other.update(Event::Poll, 4501).error, Some("handshake"));
}

#[test]
fn different_brands_decode_modes_by_slot() {
    for (name, id, raw, mode) in [
        ("OnePlus Buds 4", [0x14, 0x54, 6], 0x80, 7),
        ("realme Buds Air7 Pro", [0x12, 0x4c, 6], 0x20, 7),
        ("OPPO Enco X3", [0x10, 0x74, 6], 0x20, 8),
    ] {
        let mut driver = Oplus::new(name);
        driver.update(Event::Poll, 0);
        driver.update(Event::Received(&encode(0x8100, 1, &[0, 255, 255])), 10);
        let mut product = vec![0];
        product.extend(id);
        driver.update(Event::Received(&encode(0x8103, 2, &product)), 20);
        driver.update(Event::Received(&encode(0x204, 255, &[3, 1, 1, raw])), 30);
        assert_eq!(driver.current().value("anc"), Some(mode), "{name}");
    }
}

#[test]
fn earbud_info_identity_honors_capability_and_keeps_serials_out_of_logs() {
    let mut d = driver_with_capabilities(resolve("06E010", "").unwrap(), &[68]);
    let logs = d.current().protocol_log.clone();
    let request = only_frame(&d.update(Event::EarbudInfo(true), 100));
    assert_eq!(request.cmd, 0x117);
    assert_eq!(request.data, [6, 1, 2, 3, 4, 5, 6]);
    let body = b"\0\x06\x01\x01\0\x02\x02\x04\0L1a\0\x03\x03\0R2b\x04\x05\0CASE3\x05\x05\0ETI42\x06\x08\x0020260101";
    let stale = encode(0x8117, request.seq + 1, body);
    assert!(d.update(Event::Received(&stale), 110).snapshot.is_none());
    let reply = encode(0x8117, request.seq, body);
    let batch = d.update(Event::Received(&reply), 120);
    let value = serde_json::to_value(d.current()).unwrap();
    assert_eq!(
        value["earbudInfo"]["identity"],
        serde_json::json!({
            "brand":2, "leftSn":"L1a", "rightSn":"R2b", "boxSn":"CASE3",
            "model":"ETI42", "productDate":"20260101",
        })
    );
    assert_eq!(d.current().protocol_log, logs);
    assert!(!format!("{:?}", d.current()).contains("CASE3"));
    let charge = only_frame(&batch);
    assert_eq!(charge.cmd, 0x0f03);
    assert!(d.update(Event::EarbudInfo(true), 121).frames.is_empty());
    let closed = d.update(Event::EarbudInfo(false), 122);
    assert!(closed.frames.is_empty());
    assert!(serde_json::to_value(d.current())
        .unwrap()
        .get("earbudInfo")
        .is_none());
    let late = encode(0x8f03, charge.seq, b"\0{\"vol\":3750}");
    let ignored = d.update(Event::Received(&late), 123);
    assert!(ignored.frames.is_empty() && ignored.snapshot.is_none());
}

#[test]
fn earbud_info_diagnostic_reads_are_scoped_and_independent_of_power_samples() {
    let mut d = driver_with_capabilities(resolve("067410", "").unwrap(), &[]);
    let logs = d.current().protocol_log.clone();
    let parts = d.current().parts.clone();
    let mut batch = d.update(Event::EarbudInfo(true), 100);
    // Synthetic, field-labelled JSON. No reliance on order or unlabelled values.
    for (i, (command, json)) in [
        ("get_earbuds_charge", r#"{"data":[{"earside":"L","per":82,"vol":3989},{"earside":"R","per":255,"vol":4000,"sn":"ignored"}]}"#),
        ("get_box_charge", r#"{"result":{"per":74,"vol":3890}}"#),
        ("get_earbuds_temp", r#"{"left":{"temp":26.5},"right":{"temp":275}}"#),
        ("get_box_temp", r#"{"cmd":"get_earbuds_temp","temp":42}"#),
        ("get_box_usb_temp", r#"{"error":1,"temp":16}"#),
        ("get_tws_rssi", r#"{"rssi":-45}"#),
        ("get_earbuds_temp_history", r#"{"left":{"history":[{"temp":26.5},{"temp":27},{"temp":13},{"temp":255}]}}"#),
        ("get_box_temp_history", r#"{"status":"ok","data":[{"temperature":13}]}"#),
        ("get_box_usb_temp_history", r#"{"records":[{"temp":28},{"status":1,"temp":23}]}"#),
    ].iter().enumerate() {
        let query = only_frame(&batch);
        assert_eq!(query.cmd, 0x0f03);
        assert_eq!(query.data, format!(r#"{{"cmd":"{command}"}}"#).into_bytes());
        let reply = encode(0x8f03, query.seq, format!("\0{json}").as_bytes());
        batch = d.update(Event::Received(&reply), 110 + i as u64);
        assert!(batch.power.is_empty());
    }
    assert!(batch.frames.is_empty());
    let value = serde_json::to_value(d.current()).unwrap();
    assert_eq!(
        value["earbudInfo"],
        serde_json::json!({"readings":{
            "left":{"percent":82,"voltageMv":3989,"temperatureC":26.5,"temperatureRangeC":[13.0,27.0]},
            "right":{"voltageMv":4000},
            "buds":{"rssi":-45},
            "box":{"percent":74,"voltageMv":3890,"temperatureRangeC":[13.0,13.0]},
            "usb":{"temperatureRangeC":[28.0,28.0]},
        }})
    );
    assert_eq!(d.current().parts, parts);
    assert_eq!(d.current().protocol_log, logs);
    assert!(d.current().earbud_battery.is_empty());
    d.update(Event::Halt, 250);
    assert!(serde_json::to_value(d.current())
        .unwrap()
        .get("earbudInfo")
        .is_none());
}

#[test]
fn earbud_info_bad_replies_and_timeouts_never_create_empty_or_partial_rows() {
    let mut d = driver_with_capabilities(resolve("06E010", "").unwrap(), &[68]);
    let request = only_frame(&d.update(Event::EarbudInfo(true), 100));
    let invalid = encode(0x8117, request.seq, b"\0\x02\x02\x03\0abc\x03\xfe\xffz");
    let mut batch = d.update(Event::Received(&invalid), 110);
    assert!(batch.snapshot.is_none());
    for (n, body) in [
        &b"\x01{\"per\":80}"[..],
        b"\0{\"vol\":0,\"per\":255}",
        b"\0{\"data\":{\"left\":{\"temp\":65535}}}",
        b"\0{\"result\":\"ok\"}",
        b"\0{",
        b"\0{\"rssi\":127}",
        b"\0{\"temp\":127}",
        b"\0{\"history\":[1,2,3]}",
    ]
    .iter()
    .enumerate()
    {
        let q = only_frame(&batch);
        assert_eq!(q.cmd, 0x0f03);
        let reply = encode(0x8f03, q.seq, body);
        batch = d.update(Event::Received(&reply), 120 + n as u64);
        assert!(batch.snapshot.is_none());
    }
    let expired = d.update(Event::Poll, 1700);
    assert!(expired.frames.is_empty() && expired.error.is_none());
    assert!(serde_json::to_value(d.current())
        .unwrap()
        .get("earbudInfo")
        .is_none());
}

#[test]
fn earbud_battery_reads_are_optional_session_local_and_independent() {
    // Synthetic JSON examples. X3 and Clip2 are not in the diagnosis catalog.
    for product in ["067410", "06E010", "06EC10", "067814"] {
        let mut d = driver_with_capabilities(resolve(product, "").unwrap(), &[]);
        assert!(d.current().earbud_battery.is_empty());
        let logs = d.current().protocol_log.clone();
        let health = only_frame(&d.update(Event::EarbudBatteryHistory, 100));
        assert_eq!(health.cmd, 0x0f03);
        assert_eq!(health.data, br#"{"cmd":"get_ear_health_history"}"#);
        assert!(d.update(Event::EarbudBatteryHistory, 101).frames.is_empty());
        let mut body = vec![0];
        body.extend(
            br#"{"cmd":"get_ear_health_history","status":0,"data":[
            {"earside":"L","health_percent":94,"timestampSeconds":1700000000,"serial":"private"},
            {"earside":"R","cycles":0,"timestampMs":1700100000000},
            {"earside":"L","healthPercent":255}]}"#,
        );
        let reply = encode(0x8f03, health.seq, &body);
        assert!(d
            .update(Event::Received(&reply[..8]), 102)
            .snapshot
            .is_none());
        let result = d.update(Event::Received(&reply[8..]), 103);
        assert!(result.power.is_empty());
        let state = serde_json::to_value(result.snapshot.as_ref().unwrap()).unwrap();
        assert_eq!(
            state["earbudBattery"],
            serde_json::json!({"health":[
                {"side":"right","cycles":0,"timestampSeconds":1700100000},
                {"side":"left","healthPercent":94,"timestampSeconds":1700000000}
            ]})
        );
        let drop = only_frame(&result);
        assert_eq!(drop.cmd, 0x0f03);
        assert_eq!(drop.data, br#"{"cmd":"get_ear_bat_fast_drop_history"}"#);
        // Missing one report never prevents a different history from arriving.
        let charge = only_frame(&d.update(Event::Poll, 1600));
        assert_eq!(charge.cmd, 0x0f03);
        assert_eq!(charge.data, br#"{"cmd":"get_earbuds_charge_history"}"#);
        let history = b"\0{\"left\":{\"records\":[{\"startPercent\":18,\"endPercent\":88,\"durationSeconds\":1200}]}}";
        let stale = encode(0x8f03, drop.seq, history);
        assert!(d.update(Event::Received(&stale), 1601).snapshot.is_none());
        let charge_reply = encode(0x8f03, charge.seq, history);
        let result = d.update(Event::Received(&charge_reply), 1602);
        assert!(result.frames.is_empty() && result.power.is_empty());
        let state = serde_json::to_value(d.current()).unwrap();
        assert_eq!(
            state["earbudBattery"]["charge"][0],
            serde_json::json!({
                "side":"left","startPercent":18,"endPercent":88,"durationSeconds":1200
            })
        );
        assert_eq!(d.current().earbud_battery.len(), 2);
        assert_eq!(d.current().protocol_log, logs);
        assert!(d
            .update(Event::EarbudBatteryHistory, 2000)
            .frames
            .is_empty());
    }
}

#[test]
fn earbud_battery_status_only_and_invalid_reports_stay_hidden() {
    let mut d = driver_with_capabilities(resolve("067410", "").unwrap(), &[]);
    let mut batch = d.update(Event::EarbudBatteryHistory, 100);
    for (i, body) in [
        &b"\x01{\"healthPercent\":80}"[..],
        b"\0{\"cmd\":\"get_earbuds_charge_history\",\"dropPercent\":25}",
        b"\0{\"status\":0,\"result\":\"success\",\"records\":[]}",
    ]
    .iter()
    .enumerate()
    {
        let request = only_frame(&batch);
        let reply = encode(0x8f03, request.seq, body);
        batch = d.update(Event::Received(&reply), 110 + i as u64);
        assert!(batch.error.is_none());
        assert!(d.current().earbud_battery.is_empty());
    }
    assert!(batch.frames.is_empty());
    assert!(serde_json::to_value(d.current())
        .unwrap()
        .get("earbudBattery")
        .is_none());
}

#[test]
fn earbud_battery_missing_health_does_not_hide_a_valid_drop() {
    let mut d = driver_with_capabilities(resolve("06E010", "").unwrap(), &[]);
    let health = only_frame(&d.update(Event::EarbudBatteryHistory, 80));
    let ack = encode(
        0x8f03,
        health.seq,
        b"\0{\"data\":{\"soh\":90,\"health\":99,\"cycles\":65535}}",
    );
    let drop = only_frame(&d.update(Event::Received(&ack), 81));
    let mut data = vec![0];
    data.extend(
        br#"{"earside":"L","list":[{"drop_percent":0},{"start_percent":99,"end_percent":40},
        {"dropPercent":255},{"startPercent":10,"endPercent":20},{"status":1,"dropPercent":80},
        {"dropPercent":15,"duration_seconds":300}]}"#,
    );
    let reply = encode(0x8f03, drop.seq, &data);
    let charge = only_frame(&d.update(Event::Received(&reply), 82));
    let bad = encode(0x8f03, charge.seq, b"\0{");
    assert!(d.update(Event::Received(&bad), 83).error.is_none());
    assert_eq!(
        serde_json::to_value(d.current()).unwrap()["earbudBattery"],
        serde_json::json!({
            "fastDrop":[{"side":"left","startPercent":99,"endPercent":40},
                        {"side":"left","dropPercent":15,"durationSeconds":300}]
        })
    );
}

#[test]
fn camera_status_and_shutter_are_session_scoped_and_separate_from_phone_finder() {
    for product in ["067410", "06E010", "060C14"] {
        // 060C14 has no static camera entry. Require both capability and a live switch.
        let mut d = driver_with_capabilities(resolve(product, "").unwrap(), &[7, 20]);
        let trigger = encode(0x502, 255, &[1]);
        let request = encode(0x501, 255, &[]);
        assert!(d.update(Event::CameraReady(true), 80).frames.is_empty());
        assert!(!d.update(Event::Received(&request), 81).camera_query);
        assert!(
            !d.update(Event::Received(&encode(0x503, 255, &[1, 13, 1])), 90)
                .camera_shutter
        );
        assert!(!d.update(Event::Received(&trigger), 91).camera_shutter);
        let query = d.update(Event::Received(&request), 92);
        assert!(query.camera_query && !query.camera_shutter && query.frames.is_empty());
        let ready = d.update(Event::CameraReady(true), 93);
        let ready = Stream::default().feed(&ready.frames[0]).remove(0);
        assert_eq!((ready.cmd, ready.data), (0x40f, vec![0]));
        assert!(!d.update(Event::Received(&trigger), 94).camera_shutter);
        d.update(Event::Received(&encode(0x840f, ready.seq, &[0])), 95);
        for bytes in [&[][..], &[5], &[6], &[0x19], &[0xff], &[1, 0]] {
            assert!(
                !d.update(Event::Received(&encode(0x502, 255, bytes)), 96)
                    .camera_shutter
            );
        }
        assert!(d.update(Event::Received(&trigger), 100).camera_shutter);
        assert!(!d.update(Event::Received(&trigger), 101).camera_shutter);
        assert!(!d.update(Event::Poll, 102).camera_shutter);
        assert!(
            d.update(Event::Received(&encode(0x502, 255, &[0])), 650)
                .camera_shutter
        );
        let off = d.update(Event::CameraReady(false), 700);
        let off = Stream::default().feed(&off.frames[0]).remove(0);
        assert_eq!((off.cmd, off.data), (0x40f, vec![1]));
        assert!(!d.update(Event::Received(&trigger), 1300).camera_shutter);
    }
}

#[test]
fn camera_rejects_failed_ack_and_does_not_arm_after_switch_off() {
    let mut d = driver_with_capabilities(resolve("067410", "").unwrap(), &[7, 20]);
    d.update(Event::Received(&encode(0x503, 255, &[1, 13, 1])), 100);
    let frame = d.update(Event::CameraReady(true), 101);
    let seq = Stream::default().feed(&frame.frames[0])[0].seq;
    d.update(Event::Received(&encode(0x840f, seq, &[1])), 102);
    assert!(
        !d.update(Event::Received(&encode(0x502, 255, &[1])), 103)
            .camera_shutter
    );
    let frame = d.update(Event::CameraReady(true), 104);
    let seq = Stream::default().feed(&frame.frames[0])[0].seq;
    d.update(Event::Received(&encode(0x503, 255, &[1, 13, 0])), 105);
    d.update(Event::Received(&encode(0x840f, seq, &[0])), 106);
    assert!(
        !d.update(Event::Received(&encode(0x502, 255, &[1])), 107)
            .camera_shutter
    );
    assert!(d.update(Event::CameraReady(true), 108).frames.is_empty());
}

#[test]
fn phone_finder_requires_confirmed_model_and_switch() {
    let mut d = Oplus::new("realme Buds Air7 Pro");
    d.update(Event::Poll, 0);
    d.update(Event::Received(&encode(0x8100, 1, &[0, 255, 255])), 1);
    d.update(Event::Received(&encode(0x8103, 2, &[0, 0x12, 0x4c, 6])), 2);
    let start = encode(0x502, 255, &[5]);
    d.update(Event::Received(&start), 3);
    assert!(!d.current().find_phone);
    d.update(Event::Received(&encode(0x503, 255, &[1, 0x26, 1])), 4);
    d.update(Event::Received(&start), 5);
    assert!(d.current().find_phone);
    d.update(Event::Silence, 6);
    assert!(!d.current().find_phone);
    d.update(Event::Received(&start), 7);
    d.update(Event::Received(&encode(0x502, 255, &[6])), 8);
    assert!(!d.current().find_phone);
    let mut x = preview(false);
    x.update(Event::Received(&start), 2);
    assert!(!x.current().find_phone);
}
#[test]
fn long_idle_waits_for_battery_deadline_instead_of_busy_polling() {
    let mut x = preview(false);
    let reply = x.update(Event::Poll, 2);
    assert_eq!(reply.wake_ms, Some(299999));
    assert!(reply.frames.is_empty());
    assert!(reply.snapshot.is_none());
}

fn enable(keys: &[&str]) -> Event<'static> {
    Event::Configure(Probe {
        enabled: keys.iter().map(|&key| key.to_owned()).collect(),
    })
}

#[test]
fn gesture_options_revert_even_if_the_headset_stops_replying() {
    for clip in [false, true] {
        let mut d = preview(clip);
        let key = "gesture.1.1.2";
        let original = d.current().controls[key].clone();
        d.update(enable(&["gestures"]), 10);
        assert!(d.current().controls[key].options.contains(&13));

        d.silent = true;
        let update = d.update(enable(&[]), 20);
        assert_eq!(update.snapshot.unwrap().controls[key], original);

        // Let the refresh queries time out, then try an old experimental action.
        for now in (2000..=64000).step_by(2000) {
            d.update(Event::Poll, now);
        }
        d.update(change(key, 13), 65000);
        assert_eq!(d.current().result, "unsupported");
    }
}

#[test]
fn selected_extensions_can_be_used_and_removed_individually() {
    // Enco Clip2 (no eq6/spatial in profile) unlocks EQ, spatial, expanded gestures and probed switches.
    let mut clip = preview(true);
    assert!(clip.current().capabilities.contains(&34));
    assert!(clip.current().capabilities.contains(&47));
    assert!(clip.current().bands.is_empty());
    assert_eq!(clip.current().value("spatial"), None);
    assert_eq!(clip.current().value("freeTalk"), None);

    clip.update(
        enable(&["eq", "spatial", "gestures", "freeTalk", "windPlus"]),
        10,
    );
    assert_eq!(clip.current().bands.len(), 6);
    assert_eq!(clip.current().value("spatial"), Some(1));
    assert_eq!(clip.current().value("freeTalk"), Some(0));
    assert_eq!(clip.current().value("windPlus"), Some(0));
    assert_eq!(clip.current().value("holdVolume"), None);
    assert!(clip
        .current()
        .controls
        .get("gesture.1.1.2")
        .unwrap()
        .options
        .contains(&13));

    // Probed switches and spatial write & confirm via readback.
    clip.update(change("freeTalk", 1), 20);
    assert_eq!(clip.current().result, "confirmed");
    assert_eq!(clip.current().value("freeTalk"), Some(1));
    clip.update(change("spatial", 2), 30);
    assert_eq!(clip.current().result, "confirmed");
    assert_eq!(clip.current().value("spatial"), Some(2));

    // A late push cannot restore a switch once the user has hidden it.
    clip.update(enable(&["windPlus"]), 40);
    clip.update(Event::Received(&encode(0x503, 255, &[1, 21, 1])), 41);
    assert!(clip.current().bands.is_empty());
    assert_eq!(clip.current().value("spatial"), None);
    assert_eq!(clip.current().value("freeTalk"), None);
    assert_eq!(clip.current().value("windPlus"), Some(0));
    assert_eq!(clip.current().value("wear"), Some(1));
    clip.update(change("freeTalk", 0), 42);
    assert_eq!(clip.current().result, "unsupported");

    // The X3 can enable priority/forget and the right-ear loop without expanding gestures.
    let mut x3 = preview(false);
    assert_eq!(x3.current().value("priority"), None);
    assert_eq!(x3.current().value("cycleRight"), None);
    x3.update(enable(&["host", "cycleRight"]), 10);
    assert_eq!(x3.current().value("priority"), Some(-1));
    assert!(x3.current().controls.contains_key("forget.1"));
    assert_eq!(x3.current().value("cycleRight"), Some(7));
    assert!(!x3.current().controls.contains_key("gesture.1.1.4"));

    x3.update(change("cycleRight", 6), 20);
    assert_eq!(x3.current().result, "confirmed");
    assert_eq!(x3.current().value("cycleRight"), Some(6));
    assert_eq!(x3.current().value("cycle"), Some(7));
    x3.update(change("priority", 1), 30);
    assert_eq!(x3.current().result, "confirmed");
    assert_eq!(x3.current().value("priority"), Some(1));

    // The extra gesture choices are independent of the right ear's noise loop.
    x3.update(enable(&["gestures"]), 40);
    assert_eq!(x3.current().value("priority"), None);
    assert!(!x3.current().controls.contains_key("forget.1"));
    assert_eq!(x3.current().value("cycleRight"), None);
    assert!(x3.current().controls["gesture.1.1.4"].options.contains(&13));
}

#[test]
fn discovery_reports_only_extensions_without_enabling_them() {
    for clip in [false, true] {
        let mut d = preview(clip);
        let mut before = d.current().clone();
        let mut after = d.update(Event::Discover(vec![]), 10).snapshot.unwrap();
        let report = after.discovery.take().unwrap();
        assert!(!report.running);
        assert!(report.current.is_empty());
        let status = |key: &str| {
            report
                .items
                .iter()
                .find(|item| item.key == key)
                .map(|item| item.status)
        };
        assert_eq!(status("gestures"), Some("experimental"));
        assert_eq!(status("hiddenGestures"), Some("experimental"));
        assert_eq!(status("freeTalk"), Some("ok"));
        assert_eq!(status("holdVolume"), Some("ok"));
        assert_eq!(status("sleep"), Some("timeout"));
        assert_eq!(status("nod"), Some("unknown"));
        assert_eq!(status("callMic"), Some("condition"));
        // L3 already schedules the read. Neither demo returns switch 13.
        assert_eq!(status("camera"), None);
        assert_eq!(after.value("camera"), None);
        assert_eq!(status("wear"), None);
        assert_eq!(status("eq"), clip.then_some("ok"));
        assert_eq!(status("spatial"), clip.then_some("ok"));
        assert_eq!(status("host"), (!clip).then_some("ok"));
        assert_eq!(status("cycleRight"), (!clip).then_some("ok"));
        before.revision = after.revision;
        assert_eq!(before, after);
    }
}

fn only_frame(batch: &Batch) -> Packet {
    assert_eq!(batch.frames.len(), 1);
    Stream::default().feed(&batch.frames[0]).remove(0)
}

#[test]
fn discovery_only_sends_reads_and_never_exports_eq_presets() {
    let clip = resolve("06E010", "OPPO Enco Clip2").unwrap();
    let mut d = driver_with_capabilities(clip, &[7, 34, 47]);
    let mut batch = d.update(Event::Discover(vec![]), 100);
    let pending = d.current().discovery.as_ref().unwrap().items.len();
    for i in 1..=pending {
        let q = only_frame(&batch);
        let body: &[u8] = match (q.cmd, q.data.as_slice()) {
            (0x122, []) => &[0, 1, 1, 244, 12, 4, 4, b'U', b's', b'e', b'r', 1, 62, 0, 0],
            (0x12a, []) => &[0, 1],
            (0x10d, [1, _]) => &[1],
            _ => panic!("unexpected discovery request: {q:?}"),
        };
        let reply = encode(q.cmd | 0x8000, q.seq, body);
        batch = d.update(Event::Received(&reply), 100 + i as u64);
    }
    assert!(batch.frames.is_empty());
    let report = batch.snapshot.unwrap().discovery.unwrap();
    assert!(!report.running);
    let eq = report.items.iter().find(|i| i.key == "eq").unwrap();
    assert_eq!(eq.status, "ok");
    assert!(eq.response.is_empty());
    assert!(d.current().curves.is_empty());
    assert!(d.current().bands.is_empty());
}

#[test]
fn discovery_validates_the_requested_switch_and_reports_return_codes() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = noise_driver(x3);
    let cases: &[(&[u8], &str)] = &[
        (&[1], "unsupported"),
        (&[2], "condition"),
        (&[14], "condition"),
        (&[57], "unknown"),
        (&[0], "unknown"),
        (&[0, 0], "unknown"),
        (&[0, 1, 62, 1], "unknown"), // Right command, wrong switch.
        (&[0, 1, 21, 2], "unknown"),
        (&[0, 1, 21, 0], "ok"), // A valid OFF value still means a response.
    ];
    for (i, &(body, status)) in cases.iter().enumerate() {
        let now = (i as u64 + 1) * 100;
        let q = only_frame(&d.update(Event::Discover(vec!["freeTalk".into()]), now));
        assert_eq!(q.cmd, 0x10d);
        assert_eq!(q.data, [1, 21]);
        let reply = encode(0x810d, q.seq, body);
        let done = d.update(Event::Received(&reply), now + 32);
        assert!(done.frames.is_empty());
        let result = done.snapshot.unwrap().discovery.unwrap();
        assert!(!result.running);
        assert_eq!(result.items.len(), 1);
        let item = &result.items[0];
        assert_eq!(item.key, "freeTalk");
        assert_eq!((item.bit, item.cmd), (7, 0x10d));
        assert_eq!(item.status, status, "{body:?}");
        assert_eq!(item.request, "01 15");
        assert_eq!(item.response, if status == "ok" { "01 15 00" } else { "" });
        assert_eq!(item.elapsed_ms, 32);
        assert_eq!(item.code, Some(body[0]));
        assert!(d.current().result.is_empty());
        assert_eq!(d.current().value("freeTalk"), None);
    }
}

#[test]
fn discovery_timeout_advances_and_only_the_missing_item_is_retried() {
    let mut d = noise_driver(resolve("067410", "OPPO Enco X3").unwrap());
    let started = d.update(
        Event::Discover(vec!["freeTalk".into(), "windPlus".into()]),
        100,
    );
    let first = only_frame(&started);
    assert_eq!(first.cmd, 0x10d);
    let initial = started.snapshot.unwrap().discovery.unwrap();
    assert!(initial.running);
    assert_eq!(initial.items.len(), 2);
    let missing = initial.current;
    let deadline = 100 + started.wake_ms.unwrap();
    let progress = d.update(Event::Poll, deadline);
    let second = only_frame(&progress);
    assert_eq!(second.cmd, 0x10d);
    assert_ne!(first.data, second.data);
    let partial = progress.snapshot.unwrap().discovery.unwrap();
    assert!(partial.running);
    assert_ne!(partial.current, missing);
    assert!(partial
        .items
        .iter()
        .any(|i| i.key == missing && i.status == "timeout" && i.code.is_none()));

    // Both requests use 0x10d. A late response to the first must not finish the second.
    let reply = |q: &Packet| encode(0x810d, q.seq, &[0, 1, q.data[1], 1]);
    let late = d.update(Event::Received(&reply(&first)), deadline + 5);
    assert!(late.frames.is_empty());
    assert_eq!(d.current().discovery.as_ref(), Some(&partial));
    let done = d.update(Event::Received(&reply(&second)), deadline + 10);
    let report = done.snapshot.unwrap().discovery.unwrap();
    assert!(!report.running);
    assert!(report
        .items
        .iter()
        .any(|i| i.key == partial.current && i.status == "ok"));

    let retry = d.update(Event::Discover(vec![missing]), deadline + 20);
    let q = only_frame(&retry);
    assert_eq!((q.cmd, &q.data), (first.cmd, &first.data));
    let done = d.update(Event::Received(&reply(&q)), deadline + 30);
    assert!(done.frames.is_empty());
    let report = done.snapshot.unwrap().discovery.unwrap();
    assert!(!report.running);
    assert_eq!(report.items.len(), 1);
    assert_eq!(report.items[0].status, "ok");
}

#[test]
fn discovery_checks_cycle_side_and_redacts_priority_addresses() {
    let p = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = driver_with_capabilities(p, &[8, 29, 59]);
    let mut now = 100;
    for (side, mask, status) in [
        (1, 7, "unknown"),
        (2, 0, "unknown"),
        (2, 1, "ok"),
        (2, 32, "unknown"),
        (2, 7, "ok"),
    ] {
        let q = only_frame(&d.update(Event::Discover(vec!["cycleRight".into()]), now));
        assert_eq!(q.cmd, 0x10c);
        assert_eq!(q.data, [2, 2]);
        let reply = encode(0x810c, q.seq, &[0, 2, side, mask]);
        let done = d.update(Event::Received(&reply), now + 5);
        assert_eq!(
            done.snapshot.unwrap().discovery.unwrap().items[0].status,
            status
        );
        assert_eq!(d.current().value("cycleRight"), None);
        now += 10;
    }
    let q = only_frame(&d.update(Event::Discover(vec!["host".into()]), now));
    assert_eq!(q.cmd, 0x132);
    assert_eq!(q.data, [2]);
    let reply = encode(0x8132, q.seq, &[0, 2, 1, 17, 34, 51, 68, 85, 102]);
    let done = d.update(Event::Received(&reply), now + 5);
    let report = done.snapshot.unwrap().discovery.unwrap();
    assert_eq!(report.items[0].status, "ok");
    assert!(report.items[0].response.is_empty());
    assert_eq!(d.current().value("priority"), None);
}

#[test]
fn discovery_yields_to_user_commands_and_keeps_readbacks_separate() {
    let mut d = noise_driver(resolve("067410", "OPPO Enco X3").unwrap());
    let scan = only_frame(&d.update(
        Event::Discover(vec!["cycleRight".into(), "freeTalk".into()]),
        100,
    ));
    assert_eq!(scan.cmd, 0x10c);
    assert_eq!(scan.data, [2, 2]);

    // The user changes the left-ear loop while waiting on the right-ear query.
    assert!(d.update(change("cycle", 6), 101).frames.is_empty());
    let right = encode(0x810c, scan.seq, &[0, 2, 2, 6]);
    let write = only_frame(&d.update(Event::Received(&right), 102));
    assert_eq!(write.cmd, 0x404);
    assert_eq!(write.data, [2, 1, 6]);
    assert_eq!(d.current().value("cycle"), Some(7));
    assert_eq!(d.current().value("cycleRight"), None);
    let ack = encode(0x8404, write.seq, &[0]);
    let verify = only_frame(&d.update(Event::Received(&ack), 103));
    assert_eq!(verify.cmd, 0x10c);
    assert_eq!(verify.data, [2, 1]);

    let left = encode(0x810c, verify.seq, &[0, 2, 1, 6]);
    let next = only_frame(&d.update(Event::Received(&left), 104));
    assert_eq!(next.cmd, 0x10d);
    assert_eq!(next.data, [1, 21]);
    let rejected = encode(0x810d, next.seq, &[1]);
    d.update(Event::Received(&rejected), 105);
    assert_eq!(d.current().value("cycle"), Some(6));
    assert_eq!(d.current().result, "confirmed");
    assert!(!d.current().discovery.as_ref().unwrap().running);
}

#[test]
fn extension_selection_only_reads_new_items_and_ignores_disabled_replies() {
    let mut d = noise_driver(resolve("067410", "OPPO Enco X3").unwrap());
    let q = only_frame(&d.update(enable(&["freeTalk"]), 100));
    assert_eq!(q.cmd, 0x10d);
    assert_eq!(q.data, [1, 21]);
    let first = encode(0x810d, q.seq, &[0, 1, 21, 1]);
    assert!(d.update(Event::Received(&first), 101).frames.is_empty());
    assert_eq!(d.current().value("freeTalk"), Some(1));

    let q = only_frame(&d.update(enable(&["freeTalk", "windPlus"]), 102));
    assert_eq!(q.cmd, 0x10d);
    assert_eq!(q.data, [1, 62]);
    assert!(d.update(enable(&[]), 103).frames.is_empty());
    let late = encode(0x810d, q.seq, &[0, 1, 62, 1]);
    assert!(d.update(Event::Received(&late), 104).frames.is_empty());
    assert_eq!(d.current().value("freeTalk"), None);
    assert_eq!(d.current().value("windPlus"), None);
}

#[test]
fn read_only_protocol_probes_capture_validated_hex_and_never_enable_controls() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = driver_with_capabilities(x3, &[0, 21, 40, 55, 58, 67]);
    let keys = vec![
        "vendorId".into(),
        "focusAudio".into(),
        "focusSwitch".into(),
        "postureCalibration".into(),
        "postureHistory".into(),
        "postureSwitch22".into(),
        "postureSwitch23".into(),
        "postureSwitch24".into(),
        "postureSwitch3C".into(),
        "aiSummary".into(),
        "aiTranslate".into(),
        "voiceAssistant".into(),
    ];
    let count = keys.len();
    let mut batch = d.update(Event::Discover(keys), 100);
    for i in 1..=count {
        let q = only_frame(&batch);
        let body: Vec<u8> = match (q.cmd, q.data.as_slice()) {
            (0x102, [0xff, 0xff]) => vec![0, 0x9a, 0x07],
            (0x119, []) => vec![0, 0x05, 0x01, 0x02],
            (0x10d, [1, 0x0f]) => vec![0, 0], // Set-only switch omitted by firmware.
            (0x129, []) => vec![0, 0x01],
            (0x126, window) if window.len() == 8 => {
                let start = u32::from_le_bytes(window[..4].try_into().unwrap());
                let end = u32::from_le_bytes(window[4..].try_into().unwrap());
                assert_eq!(end.saturating_sub(start), 24 * 60 * 60);
                vec![0] // Empty ACK -> unknown, never ok.
            }
            (0x10d, [1, 0x22]) => vec![0, 1, 0x22, 0x01],
            (0x10d, [1, 0x23]) => vec![0, 1, 0x23, 0x02], // Multi-value read-only state allowed.
            (0x10d, [1, 0x24]) => vec![0, 1, 0x24, 0x00],
            (0x10d, [1, 0x3c]) => vec![0, 1, 0x3c, 0x01],
            (0x12e, []) => vec![0, 0x02],
            (0x131, []) => vec![1], // Explicitly unsupported.
            (0x135, []) => vec![0, 0x03, 0x00],
            _ => panic!("unexpected research probe: {q:?}"),
        };
        let reply = encode(q.cmd | 0x8000, q.seq, &body);
        batch = d.update(Event::Received(&reply), 100 + i as u64);
    }
    assert!(batch.frames.is_empty());
    let report = batch.snapshot.unwrap().discovery.unwrap();
    assert!(!report.running);
    let item = |key: &str| report.items.iter().find(|i| i.key == key).unwrap();
    assert!(item("vendorId").read_only);
    assert_eq!(item("vendorId").status, "ok");
    assert_eq!(item("vendorId").request, "FF FF");
    assert_eq!(item("vendorId").response, "9A 07");
    assert_eq!(item("focusAudio").status, "ok");
    assert_eq!(item("focusAudio").response, "05 01 02");
    assert!(item("focusSwitch").read_only);
    assert_eq!(item("focusSwitch").status, "unknown");
    assert_eq!(item("postureCalibration").status, "ok");
    assert_eq!(item("postureCalibration").response, "01");
    assert_eq!(item("postureHistory").status, "unknown");
    assert_eq!(item("postureHistory").request.split(' ').count(), 8);
    assert!(item("postureHistory").response.is_empty());
    assert!(item("postureSwitch22").read_only);
    assert_eq!(item("postureSwitch22").status, "ok");
    assert_eq!(item("postureSwitch22").response, "01 22 01");
    assert_eq!(item("postureSwitch23").status, "ok");
    assert_eq!(item("postureSwitch23").response, "01 23 02");
    assert_eq!(item("postureSwitch24").status, "ok");
    assert_eq!(item("postureSwitch24").response, "01 24 00");
    assert!(item("postureSwitch3C").read_only);
    assert_eq!(item("postureSwitch3C").response, "01 3C 01");
    assert_eq!(d.current().value("postureTone"), None);
    assert_eq!(item("aiSummary").status, "ok");
    assert_eq!(item("aiSummary").response, "02");
    assert_eq!(item("aiTranslate").status, "unsupported");
    assert_eq!(item("voiceAssistant").status, "ok");
    assert_eq!(item("voiceAssistant").response, "03 00");

    // Enabling a read-only key via Probe never issues queries.
    let cfg = d.update(enable(&["focusAudio", "vendorId", "postureSwitch22"]), 200);
    assert!(cfg.frames.is_empty());
}

#[test]
fn protocol_observer_tracks_supported_events_pushes_and_vendor_probes() {
    let mut d = Oplus::new("OPPO Enco X3");
    d.update(Event::Poll, 0);
    d.update(
        Event::Received(&encode(0x8100, 1, &[0, 0xff, 0xff, 0xff])),
        1,
    );
    let mut batch = d.update(
        Event::Received(&encode(0x8103, 2, &[0, 0x10, 0x74, 0x06])),
        2,
    );
    // Find and reply to 0x200 with Focus (0x0a), Gesture (0xf1), Translate Focus (0xf9), and an unknown event (0x77).
    let mut subscribed = vec![];
    for now in (3u64..).take(20) {
        let Some(frame) = batch.frames.first() else {
            break;
        };
        let q = Stream::default().feed(frame).remove(0);
        if q.cmd == 0x205 {
            subscribed = q.data[1..].to_vec();
        }
        let body: Vec<u8> = match q.cmd {
            0x200 => vec![0, 6, 1, 2, 0x0a, 0xf1, 0xf9, 0x77],
            0x106 => vec![0, 1, 1, 80],
            _ => vec![0],
        };
        batch = d.update(Event::Received(&encode(q.cmd | 0x8000, q.seq, &body)), now);
    }
    assert_eq!(
        d.current().supported_events,
        vec![1, 2, 0x0a, 0xf1, 0xf9, 0x77]
    );
    assert!(subscribed.contains(&0x0a));
    assert!(subscribed.contains(&0xf1));
    assert!(subscribed.contains(&0xf9));
    assert!(!subscribed.contains(&0x77));

    // Routine battery/peers/EQ pushes must never pollute protocol_log.
    d.update(Event::Received(&encode(0x204, 255, &[1, 1, 1, 79])), 50);
    d.update(Event::Received(&encode(0x506, 255, &[0])), 51);
    assert!(d.current().protocol_log.is_empty());

    // Interesting linkage pushes are logged with their exact payload hex.
    d.update(Event::Received(&encode(0x51c, 255, &[0x01, 0x02])), 60);
    d.update(Event::Received(&encode(0x502, 255, &[0x19])), 61);
    d.update(Event::Received(&encode(0x50f, 255, &[0x04, 0x01])), 62);
    d.update(
        Event::Received(&encode(0x204, 255, &[0x0a, 0x01, 0x03])),
        63,
    );
    d.update(
        Event::Received(&encode(0x204, 255, &[0xf1, 0x01, 0x01, 0x03, 0x12])),
        64,
    );
    d.update(Event::Received(&encode(0x204, 255, &[0xf9, 0x01])), 65);
    assert_eq!(d.current().protocol_log.len(), 6);
    assert_eq!(d.current().protocol_log[0].cmd, 0x51c);
    assert_eq!(d.current().protocol_log[0].data, "01 02");
    assert_eq!(d.current().protocol_log[1].cmd, 0x502);
    assert_eq!(d.current().protocol_log[1].data, "19");
    assert_eq!(d.current().protocol_log[2].cmd, 0x50f);
    assert_eq!(d.current().protocol_log[3].event, Some(0x0a));
    assert_eq!(d.current().protocol_log[3].data, "01 03");
    assert_eq!(d.current().protocol_log[4].event, Some(0xf1));
    assert_eq!(d.current().protocol_log[4].data, "01 01 03 12");
    assert_eq!(d.current().protocol_log[5].event, Some(0xf9));

    // Drain any queued 0x108 triggered by 0xf1 before testing manual 0x0102 vendor probe.
    d.update(Event::Poll, 2000);
    let q = only_frame(&d.update(Event::QueryVendor { oppo: true }, 2010));
    assert_eq!(q.cmd, 0x102);
    assert_eq!(q.data, [0x9a, 0x07]);
    d.update(
        Event::Received(&encode(0x8102, q.seq, &[0, 0x9a, 0x07])),
        2015,
    );
    let last = d.current().protocol_log.last().unwrap();
    assert_eq!(last.cmd, 0x8102);
    assert_eq!(last.event, Some(0));
    assert_eq!(last.request, "9A 07");
    assert_eq!(last.data, "9A 07");

    d.update(Event::ClearProtocolLog, 2020);
    assert!(d.current().protocol_log.is_empty());
}

#[test]
fn posture_observer_queries_switches_calibration_history_and_logs_50a() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = driver_with_capabilities(x3, &[0, 7, 40]);

    // 0x0500 time sync request is answered and logged.
    let sync = d.update(Event::Received(&encode(0x500, 7, &[])), 50);
    let reply = only_frame(&sync);
    assert_eq!(reply.cmd, 0x8500);
    assert_eq!(reply.seq, 7);
    assert_eq!(reply.data.len(), 5);
    assert_eq!(d.current().protocol_log.last().unwrap().cmd, 0x500);

    // Switches + calibration read-only probe.
    let q1 = only_frame(&d.update(Event::QueryPosture { history: false }, 100));
    assert_eq!(q1.cmd, 0x10d);
    assert_eq!(q1.data, [3, 0x22, 0x23, 0x24]);
    let q2 = only_frame(&d.update(
        Event::Received(&encode(0x810d, q1.seq, &[0, 3, 0x22, 1, 0x23, 0, 0x24, 1])),
        110,
    ));
    assert_eq!(q2.cmd, 0x129);
    assert!(q2.data.is_empty());
    assert!(d
        .update(Event::Received(&encode(0x8129, q2.seq, &[0, 0])), 120)
        .frames
        .is_empty());

    // Timestamped 24h posture history query + 0x050A multi-bucket push (>32 bytes preserved).
    let q3 = only_frame(&d.update(Event::QueryPosture { history: true }, 130));
    assert_eq!(q3.cmd, 0x126);
    assert_eq!(q3.data.len(), 8);
    d.update(Event::Received(&encode(0x8126, q3.seq, &[0])), 140);
    let mut bucket = vec![0x03, 0x03];
    for _ in 0..3 {
        bucket.extend([0x05, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x10, 0x0e]);
    }
    assert_eq!(bucket.len(), 38);
    d.update(Event::Received(&encode(0x50a, 255, &bucket)), 150);

    let log = &d.current().protocol_log;
    assert_eq!(log[1].cmd, 0x810d);
    assert_eq!(log[1].request, "03 22 23 24");
    assert_eq!(log[1].data, "03 22 01 23 00 24 01");
    assert_eq!(log[2].cmd, 0x8129);
    assert_eq!(log[2].data, "00");
    assert_eq!(log[3].cmd, 0x8126);
    assert_eq!(log[3].request.split(' ').count(), 8);
    assert_eq!(log[4].cmd, 0x50a);
    assert_eq!(log[4].data.split(' ').count(), 38);
}

fn worn_posture_driver() -> Oplus {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = driver_with_capabilities(x3, &[0, 4, 7, 40]);
    // Report both buds worn so posture tasks are permitted.
    d.update(
        Event::Received(&encode(0x204, 255, &[2, 2, 1, 7, 2, 7])),
        50,
    );
    d
}

fn task_driver(key: &str) -> Oplus {
    let mut d = worn_posture_driver();
    // Isolate command serialization from model-specific capability discovery.
    d.state.controls.insert(
        key.into(),
        Control {
            options: vec![0, 1],
            ..Default::default()
        },
    );
    if key == "ring" {
        d.update(
            Event::Received(&encode(0x204, 255, &[2, 2, 1, 5, 2, 5])),
            60,
        );
    }
    d
}

#[test]
fn task_exit_serializes_one_stop_and_ignores_other_windows() {
    for (key, cmd, stop_data) in [
        ("ring", 0x400, vec![0]),
        ("fit", 0x405, vec![0]),
        ("personal", 0x412, vec![3]),
        ("postureCalibrate", 0x40d, vec![6, 0]),
    ] {
        let mut d = task_driver(key);
        assert!(d.update(change(key, 0), 90).frames.is_empty());
        let start = only_frame(&d.update(change(key, 1), 100));
        assert_eq!(start.cmd, cmd);
        for t in 101..=102 {
            assert!(d.update(change(key, 0), t).frames.is_empty());
        }
        assert!(d.update(change("postureDetect", 0), 103).frames.is_empty());
        let stop =
            only_frame(&d.update(Event::Received(&encode(cmd | 0x8000, start.seq, &[0])), 104));
        assert_eq!(stop.cmd, cmd);
        assert_eq!(stop.data, stop_data);
        assert!(d.update(change(key, 0), 105).frames.is_empty());
        let done = d.update(Event::Received(&encode(cmd | 0x8000, stop.seq, &[0])), 106);
        assert!(done.frames.is_empty());
        assert_eq!(d.current().value(key), Some(0));
        assert_eq!(d.current().busy, None);
        assert!(d.update(change(key, 0), 107).frames.is_empty());
        assert!(d.update(Event::Poll, 21_000).frames.is_empty());
    }
}

#[test]
fn closing_a_task_during_discovery_never_sends_the_queued_start() {
    for key in ["fit", "personal", "ring", "postureCalibrate"] {
        let mut d = task_driver(key);
        let scan = only_frame(&d.update(Event::Discover(vec!["postureCalibration".into()]), 100));
        assert!(d.update(change(key, 1), 110).frames.is_empty());
        assert_eq!(d.current().busy.as_deref(), Some(key));
        assert!(d.update(change(key, 0), 120).frames.is_empty());
        let done = d.update(Event::Received(&encode(0x8129, scan.seq, &[0, 1])), 130);
        assert!(done.frames.is_empty());
        assert_eq!(d.current().busy, None);
        assert!(d.update(Event::Poll, 21_000).frames.is_empty());
    }
}

#[test]
fn fit_and_anc_results_win_over_late_start_ack_and_window_exit() {
    for (key, data, expected, followup) in [
        ("fit", vec![4, 1, 1, 2, 6], "fitDone", 0x405),
        ("personal", vec![11, 0], "calibrated", 0x11a),
    ] {
        let mut d = task_driver(key);
        let start = only_frame(&d.update(change(key, 1), 100));
        assert!(d.update(change(key, 0), 101).frames.is_empty());
        let next = only_frame(&d.update(Event::Received(&encode(0x204, 255, &data)), 102));
        assert_eq!(next.cmd, followup);
        if key == "fit" {
            assert_eq!(next.data, [0]);
            assert_eq!(d.current().value("fitRight"), Some(6));
        }
        d.update(
            Event::Received(&encode(start.cmd | 0x8000, start.seq, &[0])),
            103,
        );
        d.update(
            Event::Received(&encode(next.cmd | 0x8000, next.seq, &[0, 1])),
            104,
        );
        assert_eq!(d.current().result, expected);
        assert_eq!(d.current().value(key), Some(0));
        assert_eq!(d.current().busy, None);
        assert!(d.update(change(key, 0), 105).frames.is_empty());
    }
}

#[test]
fn finder_rechecks_charging_before_start_and_after_dispatch() {
    let charging = encode(0x204, 255, &[1, 2, 1, 0x80 | 81, 2, 65]);
    let mut d = task_driver("ring");
    d.update(Event::Received(&charging), 99);
    assert!(d.update(change("ring", 1), 100).frames.is_empty());
    assert_eq!(d.current().result, "remove");

    for report in [
        charging,
        encode(0x204, 255, &[2, 1, 2, 4]), // Docked
        encode(0x204, 255, &[2, 1, 1, 0]), // No longer confirmed removed
    ] {
        for confirmed in [false, true] {
            let mut d = task_driver("ring");
            let start = only_frame(&d.update(change("ring", 1), 100));
            let ack = encode(0x8400, start.seq, &[0]);
            if confirmed {
                d.update(Event::Received(&ack), 101);
            }
            let stop = only_frame(&d.update(Event::Received(&report), 102));
            assert_eq!((stop.cmd, stop.data), (0x400, vec![0]));
            assert!(d.update(Event::Received(&ack), 103).frames.is_empty());
            assert_eq!(d.current().value("ring"), Some(0));
            assert!(d.update(Event::Poll, 8_200).frames.is_empty());
        }
    }
}

#[test]
fn supplemental_charging_stops_finder_only_for_missing_primary_data() {
    let mut d = task_driver("ring");
    d.update(Event::Received(&encode(0x204, 255, &[1, 1, 1, 78])), 99);
    let start = only_frame(&d.update(change("ring", 1), 100));
    d.update(Event::Received(&encode(0x8400, start.seq, &[0])), 101);
    let primary = Event::FastPair(&[3, 3, 0, 3, 0x80 | 78, 65, 50]);
    assert!(d.update(primary, 102).frames.is_empty());
    let missing = Event::FastPair(&[3, 3, 0, 3, 78, 0x80 | 65, 50]);
    let stop = only_frame(&d.update(missing, 103));
    assert_eq!((stop.cmd, stop.data), (0x400, vec![0]));
}

#[test]
fn finder_sees_intermediate_charging_reports_in_a_single_fast_pair_read() {
    let mut d = task_driver("ring");
    let start = only_frame(&d.update(change("ring", 1), 100));
    d.update(Event::Received(&encode(0x8400, start.seq, &[0])), 101);
    // Only the left bud has primary data. A second report in the same read
    // cannot undo the stop triggered by the right bud's first report.
    let reports = [3, 3, 0, 3, 78, 0x80 | 65, 50, 3, 3, 0, 3, 78, 65, 50];
    let batch = d.update(Event::FastPair(&reports), 102);
    let stop = only_frame(&batch);
    assert_eq!((stop.cmd, stop.data), (0x400, vec![0]));
    assert!(!d.current().parts[1].charging);
    assert_eq!(d.current().value("ring"), Some(0));
}

#[test]
fn separate_or_invalid_wear_reports_cannot_authorize_ringing() {
    let mut d = task_driver("ring");
    let left = encode(0x204, 255, &[2, 1, 1, 5]);
    let right = encode(0x204, 255, &[2, 1, 2, 5]);
    let both = [left.as_slice(), right.as_slice()].concat();
    for bytes in [&left, &right, &both] {
        let report = d.update(Event::Received(bytes), 35_000);
        assert!(report.snapshot.is_none());
    }
    for payload in [
        &[2, 1, 3, 4][..],     // case only
        &[2, 2, 1, 5],         // truncated
        &[2, 2, 1, 5, 1, 7],   // duplicate
        &[2, 2, 1, 5, 4, 5],   // invalid part
        &[1, 2, 1, 64, 2, 68], // battery
    ] {
        d.update(Event::Received(&encode(0x204, 255, payload)), 35_001);
    }
    d.update(Event::FastPair(&[3, 3, 0, 3, 70, 75, 60]), 35_002);
    // Ask for a complete wear report before sending any ring command.
    assert_eq!(only_frame(&d.update(change("ring", 1), 35_003)).cmd, 0x109);
}

#[test]
fn refresh_wear_only_reads_once_and_never_starts_a_task() {
    let mut d = task_driver("ring");
    let read = only_frame(&d.update(Event::RefreshWear, 35_000));
    assert_eq!(read.cmd, 0x109);
    assert!(read.data.is_empty());
    assert!(d.update(Event::RefreshWear, 35_001).frames.is_empty());
    let wrong = encode(0x8109, read.seq - 1, &[0, 2, 1, 7, 2, 7]);
    assert!(d.update(Event::Received(&wrong), 35_002).snapshot.is_none());
    assert_eq!(d.current().parts[0].wear, Some(5));
    let reply = encode(0x8109, read.seq, &[0, 2, 1, 5, 2, 5]);
    let done = d.update(Event::Received(&reply), 35_003);
    assert!(done.frames.is_empty() && done.snapshot.is_none());
    assert!(d.current().pending_ops.is_empty() && d.current().active_task.is_none());
    assert_eq!(d.current().value("ring"), Some(0));
    let next = only_frame(&d.update(Event::RefreshWear, 35_004));
    let partial = encode(0x8109, next.seq, &[0, 1, 2, 7]);
    let report = d.update(Event::Received(&partial), 35_005);
    assert_eq!(report.snapshot.unwrap().parts[1].wear, Some(7));
    assert_eq!(d.current().parts[0].wear, Some(5));
    assert!(report.frames.is_empty());
}

#[test]
fn refresh_wear_requires_ready_verified_device_and_read_capability() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = driver_with_capabilities(x3, &[0, 7]);
    assert!(d.update(Event::RefreshWear, 100).frames.is_empty());
    let mut d = task_driver("ring");
    d.state.verified = false;
    assert!(d.update(Event::RefreshWear, 100).frames.is_empty());
    d.state.verified = true;
    d.state.ready = false;
    assert!(d.update(Event::RefreshWear, 101).frames.is_empty());
}

#[test]
fn finder_stop_does_not_wait_for_refresh_or_discovery_replies() {
    for (request, expected_read) in [
        (Event::Refresh, 0x106),
        (Event::RefreshWear, 0x109),
        (Event::Discover(vec!["postureCalibration".into()]), 0x129),
    ] {
        let mut d = task_driver("ring");
        let start = only_frame(&d.update(change("ring", 1), 100));
        d.update(Event::Received(&encode(0x8400, start.seq, &[0])), 101);
        assert!(d.update(request, 8_099).frames.is_empty());
        let stop = only_frame(&d.update(Event::Poll, 8_100));
        assert_eq!((stop.cmd, stop.data), (0x400, vec![0]));
        let resumed = d.update(Event::Received(&encode(0x8400, stop.seq, &[0])), 8_101);
        assert_eq!(only_frame(&resumed).cmd, expected_read);
    }
}

#[test]
fn halt_flushes_task_stops_queued_by_expiry_in_the_same_batch() {
    for (key, cmd, deadline, data) in [
        ("ring", 0x400, 8_100, vec![0]),
        ("fit", 0x405, 15_100, vec![0]),
        ("personal", 0x412, 15_100, vec![3]),
        ("postureCalibrate", 0x40d, 20_100, vec![6, 0]),
        ("postureDetect", 0x421, 60_100, vec![0, 1]),
    ] {
        for ack in [false, true] {
            let mut d = task_driver(key);
            let start = only_frame(&d.update(change(key, 1), 100));
            let now = if ack {
                d.update(Event::Received(&encode(cmd | 0x8000, start.seq, &[0])), 101);
                deadline
            } else {
                3_100
            };
            let stop = only_frame(&d.update(Event::Halt, now));
            assert_eq!(
                (stop.cmd, stop.data.as_slice()),
                (cmd, data.as_slice()),
                "{key}"
            );
            assert!(d.update(Event::Halt, now + 1).frames.is_empty());
        }
    }
}

#[test]
fn lost_posture_direction_ack_stops_both_possible_steps() {
    for halt in [true, false] {
        let mut d = worn_posture_driver();
        let start = only_frame(&d.update(change("postureDetect", 2), 100));
        d.update(Event::Received(&encode(0x8421, start.seq, &[0])), 101);
        let switch = only_frame(&d.update(change("postureDetect", 5), 110));
        assert_eq!(switch.data, [1, 5]);
        let stops = if halt {
            d.update(Event::Halt, 111).frames
        } else {
            let first = d.update(Event::Poll, 3110);
            let seq = only_frame(&first).seq;
            let next = d.update(Event::Received(&encode(0x8421, seq, &[0])), 3111);
            [first.frames, next.frames].concat()
        };
        let frames = Stream::default().feed(&stops.concat());
        assert_eq!(frames.len(), 2, "halt={halt}");
        assert_eq!(
            (frames[0].cmd, frames[0].data.as_slice()),
            (0x421, &[0, 5][..])
        );
        assert_eq!(
            (frames[1].cmd, frames[1].data.as_slice()),
            (0x421, &[0, 2][..])
        );
        assert_eq!(d.current().posture.as_ref().unwrap().active_step, None);
    }
}

#[test]
fn finder_wear_report_before_ack_wins_over_both_start_and_window_exit() {
    let mut d = task_driver("ring");
    let start = only_frame(&d.update(change("ring", 1), 100));
    d.update(change("ring", 0), 101);
    let worn = encode(0x204, 255, &[2, 2, 1, 7, 2, 5]);
    let stop = only_frame(&d.update(Event::Received(&worn), 102));
    assert_eq!(stop.cmd, 0x400);
    assert_eq!(stop.data, [0]);
    for (now, seq) in [(103, start.seq), (104, stop.seq)] {
        let done = d.update(Event::Received(&encode(0x8400, seq, &[0])), now);
        assert!(done.frames.is_empty());
        assert_eq!(d.current().value("ring"), Some(0));
    }
    assert_eq!(d.current().busy, None);
    assert_eq!(d.current().result, "remove");
    assert!(d.update(Event::Poll, 8101).frames.is_empty());
}

#[test]
fn finder_stop_crossing_the_deadline_is_not_sent_twice() {
    let mut d = task_driver("ring");
    let start = only_frame(&d.update(change("ring", 1), 100));
    d.update(Event::Received(&encode(0x8400, start.seq, &[0])), 101);
    let stop = only_frame(&d.update(change("ring", 0), 8099));
    assert_eq!(stop.data, [0]);
    let done = d.update(Event::Received(&encode(0x8400, stop.seq, &[0])), 8101);
    assert!(done.frames.is_empty());
    assert_eq!(d.current().value("ring"), Some(0));
}

#[test]
fn posture_stop_before_start_ack_is_sent_once_for_the_requested_step() {
    let mut d = worn_posture_driver();
    let start = only_frame(&d.update(change("postureDetect", 5), 100));
    assert_eq!(start.data, [1, 5]);
    assert!(d.update(change("postureDetect", 0), 101).frames.is_empty());
    let stop = only_frame(&d.update(Event::Received(&encode(0x8421, start.seq, &[0])), 102));
    assert_eq!(stop.cmd, 0x421);
    assert_eq!(stop.data, [0, 5]);
    assert!(d.update(change("postureDetect", 0), 103).frames.is_empty());
    let done = d.update(Event::Received(&encode(0x8421, stop.seq, &[0])), 104);
    assert!(done.frames.is_empty());
    assert_eq!(d.current().busy, None);
    assert_eq!(d.current().value("postureDetect"), Some(0));
    assert_eq!(d.current().posture.as_ref().unwrap().active_step, None);
    assert!(d.update(Event::Poll, 60_101).frames.is_empty());
}

#[test]
fn posture_stop_does_not_duplicate_the_failsafe_if_the_start_ack_is_lost() {
    let mut d = worn_posture_driver();
    let start = only_frame(&d.update(change("postureDetect", 3), 100));
    assert!(d.update(change("postureDetect", 0), 101).frames.is_empty());
    let stop = only_frame(&d.update(Event::Poll, 3_100));
    assert_eq!(stop.cmd, 0x421);
    assert_eq!(stop.data, [0, 3]);
    d.update(Event::Received(&encode(0x8421, start.seq, &[0])), 3_101);
    assert_eq!(d.current().posture.as_ref().unwrap().active_step, None);
    let next = only_frame(&d.update(Event::Received(&encode(0x8421, stop.seq, &[0])), 3_102));
    assert_ne!(next.cmd, 0x421);
}

#[test]
fn posture_cancel_during_discovery_drops_the_unsent_start() {
    let mut d = worn_posture_driver();
    let scan = only_frame(&d.update(Event::Discover(vec!["postureCalibration".into()]), 100));
    assert_eq!(scan.cmd, 0x129);
    assert!(d.update(change("postureDetect", 2), 110).frames.is_empty());
    assert!(d.update(change("postureDetect", 0), 120).frames.is_empty());
    let done = d.update(Event::Received(&encode(0x8129, scan.seq, &[0, 1])), 130);
    assert!(done.frames.is_empty());
    assert_eq!(d.current().busy, None);
    assert_eq!(d.current().value("postureDetect"), Some(0));
    assert!(d.update(Event::Poll, 60_111).frames.is_empty());
}

#[test]
fn posture_works_across_x3_and_x4_including_tone_switch_and_timezone_sync() {
    // Enco X3 (V1): supports 0x22/0x23/0x24, rejects 0x3C, expects 5-byte UTC 0x8500.
    let mut x3 = Oplus::with_probe_and_tz("OPPO Enco X3", Probe::default(), 28_800);
    let mut batch = x3.update(Event::Poll, 0);
    let mut now = 1u64;
    for _ in 0..30 {
        let Some(frame) = batch.frames.first() else {
            break;
        };
        let q = Stream::default().feed(frame).remove(0);
        let body: Vec<u8> = match (q.cmd, q.data.as_slice()) {
            (0x100, _) => vec![0, 0xff, 0, 0, 0, 0, 1], // bits 0..7 + bit 40
            (0x103, _) => vec![0, 0x10, 0x74, 0x06],
            (0x106, _) => vec![0, 1, 1, 85],
            (0x109, _) => vec![0, 2, 1, 7, 2, 7],
            (0x10d, [3, 0x22, 0x23, 0x24]) => vec![0, 3, 0x22, 1, 0x23, 0, 0x24, 1],
            (0x10d, [1, 0x3c]) => vec![1], // V1 firmware does not expose 0x3C.
            (0x129, _) => vec![0, 0],
            _ => vec![0],
        };
        batch = x3.update(Event::Received(&encode(q.cmd | 0x8000, q.seq, &body)), now);
        now += 1;
    }
    assert!(x3.current().ready);
    assert_eq!(x3.current().value("postureMonitor"), Some(1));
    assert_eq!(x3.current().value("postureFatigue"), Some(0));
    assert_eq!(x3.current().value("postureExercise"), Some(1));
    assert_eq!(x3.current().value("postureTone"), None);
    assert_eq!(
        x3.current().posture.as_ref().unwrap().calibrated,
        Some(false)
    );
    let x3_sync = only_frame(&x3.update(Event::Received(&encode(0x500, 9, &[])), 50));
    assert_eq!(x3_sync.cmd, 0x8500);
    assert_eq!(x3_sync.data.len(), 5);

    // Enco X4 (V2): supports all 4 switches including 0x3C, expects 9-byte UTC + tz 0x8500.
    let mut x4 = Oplus::with_probe_and_tz("OPPO Enco X4", Probe::default(), 28_800);
    let mut batch = x4.update(Event::Poll, 0);
    now = 1;
    for _ in 0..30 {
        let Some(frame) = batch.frames.first() else {
            break;
        };
        let q = Stream::default().feed(frame).remove(0);
        let body: Vec<u8> = match (q.cmd, q.data.as_slice()) {
            (0x100, _) => vec![0, 0xff, 0, 0, 0, 0, 1],
            (0x103, _) => vec![0, 0x10, 0xec, 0x06],
            (0x106, _) => vec![0, 1, 1, 90],
            (0x109, _) => vec![0, 2, 1, 7, 2, 7],
            (0x10d, [3, 0x22, 0x23, 0x24]) => vec![0, 3, 0x22, 1, 0x23, 1, 0x24, 1],
            (0x10d, [1, 0x3c]) => vec![0, 1, 0x3c, 1],
            (0x129, _) => vec![0, 1],
            _ => vec![0],
        };
        batch = x4.update(Event::Received(&encode(q.cmd | 0x8000, q.seq, &body)), now);
        now += 1;
    }
    assert!(x4.current().ready);
    assert_eq!(x4.current().value("postureTone"), Some(1));
    assert_eq!(
        x4.current().posture.as_ref().unwrap().calibrated,
        Some(true)
    );
    let x4_sync = only_frame(&x4.update(Event::Received(&encode(0x500, 11, &[])), 50));
    assert_eq!(x4_sync.cmd, 0x8500);
    assert_eq!(x4_sync.data.len(), 9);
    assert_eq!(
        i32::from_le_bytes(x4_sync.data[5..9].try_into().unwrap()),
        28_800
    );

    // Toggle 0x3C via standard 0x403 + readback confirmation.
    let write = only_frame(&x4.update(change("postureTone", 0), 60));
    assert_eq!(write.cmd, 0x403);
    assert_eq!(write.data, [0x3c, 0]);
    let readback = only_frame(&x4.update(Event::Received(&encode(0x8403, write.seq, &[0])), 65));
    assert_eq!(readback.cmd, 0x10d);
    assert_eq!(readback.data, [1, 0x3c]);
    x4.update(
        Event::Received(&encode(0x810d, readback.seq, &[0, 1, 0x3c, 0])),
        70,
    );
    assert_eq!(x4.current().result, "confirmed");
    assert_eq!(x4.current().value("postureTone"), Some(0));
}

#[test]
fn manual_refresh_keeps_controls_editable_and_tracks_refreshing_state() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = driver_with_capabilities(x3, &[0, 4, 7, 8, 40]);
    assert!(d.current().controls_ready);
    assert!(!d.current().refreshing);

    // Manual refresh must not flip controls_ready to false (which dims the UI),
    // while still reporting refreshing=true until the normal read pass drains.
    let refresh = d.update(Event::Refresh, 100);
    assert!(d.current().ready);
    assert!(refresh.snapshot.as_ref().unwrap().controls_ready);
    assert!(refresh.snapshot.as_ref().unwrap().refreshing);

    let first = only_frame(&refresh);
    assert_eq!(first.cmd, 0x106);
    d.update(
        Event::Received(&encode(0x8106, first.seq, &[0, 1, 1, 75])),
        101,
    );
    assert!(d.current().controls_ready);
    assert!(d.current().refreshing);

    // User changes submitted during manual refresh still preempt refresh reads.
    d.update(change("anc", 2), 102);
    assert!(d.current().controls_ready);
    assert!(d.current().pending_ops.iter().any(|op| op.key == "anc"));

    for n in 1..=80 {
        if !d.current().refreshing {
            break;
        }
        d.update(Event::Poll, 102 + n * 1500);
    }
    assert!(d.current().controls_ready);
    assert!(!d.current().refreshing);
    d.update(Event::Poll, 400_000);
    assert!(d.current().controls_ready);
    assert!(!d.current().refreshing);
}

#[test]
fn repeated_local_posture_rejection_reports_each_attempt() {
    let mut d = worn_posture_driver();
    let out = encode(0x204, 255, &[2, 2, 1, 7, 2, 5]);
    d.update(Event::Received(&out), 90);
    for now in [100, 110] {
        let attempt = d.update(change("postureDetect", 2), now);
        assert!(attempt.frames.is_empty());
        assert!(!attempt.discovery_only);
        assert_eq!(attempt.snapshot.unwrap().result, "wear");
    }
}

#[test]
fn posture_start_rejections_use_ack_status_and_allow_immediate_retry() {
    for (key, cmd) in [("postureCalibrate", 0x40d), ("postureDetect", 0x421)] {
        for (status, result) in [
            (8, "postureMusicErr"),
            (9, "postureCallErr"),
            (10, "postureTwsErr"),
            (11, "wear"),
            (0xf4, "rejected"),
        ] {
            let mut d = worn_posture_driver();
            let start = only_frame(&d.update(change(key, 1), 100));
            assert_eq!(start.cmd, cmd);
            let nack = encode(cmd | 0x8000, start.seq, &[status]);
            assert!(d.update(Event::Received(&nack), 110).frames.is_empty());
            assert_eq!(d.current().result, result);
            assert_eq!(d.current().busy, None);
            assert_eq!(d.current().value(key), Some(0));
            let log = d.current().protocol_log.last().unwrap();
            assert_eq!((log.cmd, log.event), (cmd | 0x8000, Some(status)));
            let retry = only_frame(&d.update(change(key, 1), 120));
            assert_eq!(retry.cmd, cmd);
            // A successful status followed by an arbitrary body is still success.
            d.update(
                Event::Received(&encode(cmd | 0x8000, retry.seq, &[0, 8])),
                130,
            );
            assert_eq!(d.current().value(key), Some(1));
        }
    }
}

#[test]
fn declined_direction_switch_retains_the_previous_stop_target_and_deadline() {
    for close in [false, true] {
        let mut d = worn_posture_driver();
        let first = only_frame(&d.update(change("postureDetect", 2), 100));
        d.update(Event::Received(&encode(0x8421, first.seq, &[0])), 110);
        let next = only_frame(&d.update(change("postureDetect", 4), 200));
        if close {
            d.update(change("postureDetect", 0), 205);
        }
        let denied = d.update(Event::Received(&encode(0x8421, next.seq, &[9])), 210);
        let stop = if close {
            only_frame(&denied)
        } else {
            assert_eq!(d.current().result, "postureCallErr");
            assert_eq!(d.current().value("postureDetect"), Some(2));
            only_frame(&d.update(Event::Poll, 60_100))
        };
        assert_eq!((stop.cmd, stop.data), (0x421, vec![0, 2]));
    }
}

#[test]
fn posture_calibration_push_uses_its_own_codes_and_retains_unknown_values() {
    for (code, expected) in [
        (2, "postureNotMoved"),
        (3, "postureNotStationary"),
        (4, "postureWrongDirection"),
        (6, "postureMusicErr"),
        (7, "postureCallErr"),
        (8, "postureTwsErr"),
        (9, "wear"),
        (10, "postureCalibrationTimeout"),
        (11, "postureCalibrationFailed"),
        (0xfe, "postureCalibrationFailed"),
    ] {
        let mut d = worn_posture_driver();
        let start = only_frame(&d.update(change("postureCalibrate", 1), 100));
        d.update(Event::Received(&encode(0x50a, 255, &[1, code])), 110);
        // A late ACK with the same numeric code must not reinterpret the push.
        d.update(Event::Received(&encode(0x840d, start.seq, &[code])), 120);
        assert_eq!(d.current().result, expected);
        assert_eq!(
            d.current().posture.as_ref().unwrap().calibration_code,
            Some(code)
        );
        assert_eq!(d.current().busy, None);
    }
}

fn range_report(step: u8, code: u8, angle: f32) -> Vec<u8> {
    let mut data = vec![4, step, code];
    data.extend(angle.to_le_bytes());
    encode(0x50a, 255, &data)
}

#[test]
fn range_reports_before_start_ack_belong_only_to_the_accepted_request() {
    let mut d = worn_posture_driver();
    let first = only_frame(&d.update(change("postureDetect", 2), 100));
    d.update(Event::Received(&range_report(2, 0, 80.0)), 101);
    assert!(d.current().posture.as_ref().unwrap().live_range.is_none());
    d.update(Event::Received(&encode(0x8421, first.seq, &[2])), 102);
    let retry = only_frame(&d.update(change("postureDetect", 2), 103));
    let samples = [
        range_report(2, 0, -42.0),
        range_report(2, 0, 19.0),
        range_report(1, 0, 81.0),
        encode(0x8421, retry.seq, &[0]),
        range_report(5, 0, 77.0),
    ]
    .concat();
    d.update(Event::Received(&samples), 104);
    let posture = d.current().posture.as_ref().unwrap();
    assert_eq!(posture.active_step, Some(2));
    assert_eq!(posture.live_range.as_ref().unwrap().angle, 19.0);
}

#[test]
fn x3_ninety_degree_failure_is_never_a_measurement() {
    let mut d = worn_posture_driver();
    let start = only_frame(&d.update(change("postureDetect", 2), 100));
    d.update(Event::Received(&encode(0x8421, start.seq, &[0])), 101);
    // Nine-byte payload captured from X3. Code 1 is failure despite the angle.
    let failure = encode(0x50a, 255, &[4, 2, 1, 0, 0, 0xb4, 0x42, 0, 0]);
    d.update(Event::Received(&failure), 102);
    let expected = serde_json::json!({"step":2, "code":1, "angle":90.0});
    let posture = d.current().posture.as_ref().unwrap();
    assert_eq!(serde_json::to_value(&posture.live_range).unwrap(), expected);
    d.update(Event::Received(&range_report(2, 0, 32.0)), 103);
    let live = &d.current().posture.as_ref().unwrap().live_range;
    assert_eq!(live.as_ref().unwrap().code, 0);
    d.update(Event::Received(&failure), 104);
    let stop = only_frame(&d.update(change("postureDetect", 0), 110));
    let batch = d.update(Event::Received(&encode(0x8421, stop.seq, &[0])), 111);
    let json = serde_json::to_value(batch).unwrap();
    assert_eq!(json["snapshot"]["posture"]["completedRange"], expected);
}

#[test]
fn x3_timeouts_are_not_zero_degree_measurements() {
    // X3 right tilt, left rotation, and forward flexion.
    for step in [4, 5, 2] {
        let mut d = worn_posture_driver();
        let start = only_frame(&d.update(change("postureDetect", i32::from(step)), 100));
        let report = encode(0x50a, 255, &[4, step, 10, 0, 0, 0, 0, 0, 0]);
        d.update(Event::Received(&report), 101);
        d.update(Event::Received(&encode(0x8421, start.seq, &[0])), 102);
        let posture = d.current().posture.as_ref().unwrap();
        assert_eq!(posture.live_range.as_ref().unwrap().code, 10);
        assert_eq!(posture.live_range.as_ref().unwrap().step, step);
    }
}

#[test]
fn timeout_in_stop_batch_overrides_earlier_partial_angle() {
    let mut d = worn_posture_driver();
    let start = only_frame(&d.update(change("postureDetect", 5), 100));
    d.update(Event::Received(&encode(0x8421, start.seq, &[0])), 101);
    d.update(Event::Received(&range_report(5, 0, 21.0)), 102);
    let stop = only_frame(&d.update(change("postureDetect", 0), 110));
    let bytes = [
        encode(0x50a, 255, &[4, 5, 10, 0, 0, 0, 0, 0, 0]),
        encode(0x8421, stop.seq, &[0]),
    ]
    .concat();
    let batch = d.update(Event::Received(&bytes), 111);
    let json = serde_json::to_value(&batch).unwrap();
    let completed = &json["snapshot"]["posture"]["completedRange"];
    assert_eq!(completed["code"], 10);
    assert_eq!(completed["step"], 5);
}

fn range_stopped_without_samples() -> Oplus {
    let mut d = worn_posture_driver();
    let start = only_frame(&d.update(change("postureDetect", 2), 100));
    d.update(Event::Received(&encode(0x8421, start.seq, &[0])), 101);
    let stop = only_frame(&d.update(change("postureDetect", 0), 110));
    d.update(Event::Received(&encode(0x8421, stop.seq, &[0])), 111);
    assert!(d
        .current()
        .posture
        .as_ref()
        .unwrap()
        .completed_range
        .is_none());
    d
}

#[test]
fn empty_stop_accepts_one_late_matching_result_or_diagnostic() {
    for (code, angle) in [(0, -42.5), (1, 90.0), (10, 0.0)] {
        let mut d = range_stopped_without_samples();
        d.update(Event::Received(&range_report(4, 0, 88.0)), 120);
        d.update(Event::Received(&range_report(2, 0, f32::NAN)), 121);
        d.update(Event::Received(&range_report(2, 0, 181.0)), 122);
        let bytes = [range_report(2, code, angle), range_report(2, 0, 66.0)].concat();
        let batch = d.update(Event::Received(&bytes), 2_110);
        let json = serde_json::to_value(batch).unwrap();
        let posture = &json["snapshot"]["posture"];
        assert_eq!(
            posture["completedRange"],
            serde_json::json!({"step":2,"code":code,"angle":angle})
        );
        assert!(posture["liveRange"].is_null());
    }
}

#[test]
fn delayed_range_cannot_cross_the_deadline_halt_rejected_retry_or_device() {
    for exit in ["expired", "halt", "retry", "other_device"] {
        let mut d = range_stopped_without_samples();
        let now = match exit {
            "expired" => 2_111,
            "halt" => {
                d.update(Event::Halt, 120);
                121
            }
            "retry" => {
                let start = only_frame(&d.update(change("postureDetect", 2), 120));
                d.update(Event::Received(&encode(0x8421, start.seq, &[2])), 121);
                122
            }
            _ => {
                d = worn_posture_driver();
                120
            }
        };
        d.update(Event::Received(&range_report(2, 0, 65.0)), now);
        let posture = d.current().posture.as_ref().unwrap();
        assert!(posture.completed_range.is_none(), "{exit}");
        assert!(posture.live_range.is_none());
    }
}

#[test]
fn last_range_in_the_stop_batch_is_recorded_only_for_that_run() {
    let mut d = worn_posture_driver();
    let start = only_frame(&d.update(change("postureDetect", 2), 100));
    d.update(Event::Received(&encode(0x8421, start.seq, &[0])), 101);
    let stop = only_frame(&d.update(change("postureDetect", 0), 110));
    let bytes = [
        range_report(2, 0, 79.25),
        range_report(2, 0, -48.5),
        encode(0x8421, stop.seq, &[0]),
        range_report(2, 0, 71.0),
    ]
    .concat();
    let batch = d.update(Event::Received(&bytes), 111);
    let json = serde_json::to_value(&batch).unwrap();
    let posture = &json["snapshot"]["posture"];
    assert!(posture["activeStep"].is_null() && posture["liveRange"].is_null());
    assert_eq!(
        posture["completedRange"],
        serde_json::json!({"step":2, "code":0, "angle":-48.5})
    );
    let retry = only_frame(&d.update(change("postureDetect", 2), 120));
    d.update(Event::Received(&encode(0x8421, retry.seq, &[0])), 121);
    let posture = d.current().posture.as_ref().unwrap();
    assert!(posture.completed_range.is_none());
    assert!(posture.live_range.is_none());
}

#[test]
fn posture_uses_the_last_matching_report_with_its_signed_fraction() {
    let mut d = worn_posture_driver();
    let start = only_frame(&d.update(change("postureDetect", 2), 100));
    let ack = encode(0x8421, start.seq, &[0]);
    let samples = [ack, range_report(2, 0, 68.0), range_report(2, 0, -12.75)].concat();
    let batch = d.update(Event::Received(&samples), 101);
    let json = serde_json::to_value(&batch).unwrap();
    let posture = &json["snapshot"]["posture"];
    assert_eq!(posture["liveRange"]["angle"], -12.75);
    assert!(!batch.posture_buckets_changed);

    for (step, code, angle) in [
        (4, 3, 90.0),
        (4, 0, -92.0),
        (2, 0, 180.1),
        (2, 0, -180.1),
        (2, 0, f32::INFINITY),
        (2, 0, f32::NAN),
    ] {
        d.update(Event::Received(&range_report(step, code, angle)), 102);
        let live = d
            .current()
            .posture
            .as_ref()
            .unwrap()
            .live_range
            .as_ref()
            .unwrap();
        assert_eq!((live.step, live.code, live.angle), (2, 0, -12.75));
    }
    for (code, angle) in [(0, -180.0), (3, 90.0), (0, 0.0), (0, 11.25)] {
        d.update(Event::Received(&range_report(2, code, angle)), 103);
        let live = d
            .current()
            .posture
            .as_ref()
            .unwrap()
            .live_range
            .as_ref()
            .unwrap();
        assert_eq!((live.code, live.angle), (code, angle));
    }
}

#[test]
fn live_range_resets_on_restart_and_disappears_on_stop_timeout_or_halt() {
    fn live_angle(d: &Oplus) -> Option<f32> {
        d.current()
            .posture
            .as_ref()?
            .live_range
            .as_ref()
            .map(|r| r.angle)
    }
    for exit in ["stop", "timeout", "halt"] {
        let mut d = worn_posture_driver();
        for (i, step) in [2, 2, 3].into_iter().enumerate() {
            let now = 100 + 10 * i as u64;
            let start = only_frame(&d.update(change("postureDetect", step), now));
            d.update(Event::Received(&encode(0x8421, start.seq, &[0])), now + 1);
            assert_eq!(live_angle(&d), None);
            let angle = if i == 0 { 67.0 } else { 0.0 };
            d.update(
                Event::Received(&range_report(step as u8, 0, angle)),
                now + 2,
            );
            assert_eq!(live_angle(&d), Some(angle));
        }
        match exit {
            "stop" => {
                let stop = only_frame(&d.update(change("postureDetect", 0), 150));
                d.update(Event::Received(&encode(0x8421, stop.seq, &[0])), 151);
            }
            "timeout" => {
                d.update(Event::Poll, 60_120);
            }
            _ => {
                d.update(Event::Halt, 150);
            }
        }
        assert_eq!(live_angle(&d), None, "{exit}");
        d.update(Event::Received(&range_report(3, 0, 42.0)), 60_121);
        assert_eq!(live_angle(&d), None, "{exit}");
        let completed = &d.current().posture.as_ref().unwrap().completed_range;
        assert_eq!(completed.is_some(), exit == "stop", "{exit}");
    }
}

#[test]
fn posture_range_errors_preserve_diagnostics_without_nonfinite_angles() {
    let mut d = worn_posture_driver();
    let start = only_frame(&d.update(change("postureDetect", 2), 100));
    d.update(Event::Received(&encode(0x8421, start.seq, &[0])), 110);
    for (code, angle) in [
        (1, f32::NAN),
        (2, f32::NAN),
        (3, f32::INFINITY),
        (4, 22.0),
        (6, f32::NEG_INFINITY),
        (77, 12.0),
        (0, 31.5),
    ] {
        d.update(Event::Received(&range_report(2, code, angle)), 120);
        let posture = d.current().posture.as_ref().unwrap();
        let range = posture.live_range.as_ref().unwrap();
        assert_eq!((range.step, range.code), (2, code));
        assert_eq!(range.angle, if angle.is_finite() { angle } else { 0.0 });
        assert_eq!(posture.active_step, Some(2));
    }
}

#[test]
fn six_posture_directions_refresh_expired_wear_once_without_a_second_tap() {
    let mut d = worn_posture_driver();
    for step in 1..=6 {
        let now = 100 + (step as u64 - 1) * 12_000;
        let mut command = only_frame(&d.update(change("postureDetect", step), now));
        if step == 4 {
            assert_eq!(command.cmd, 0x109);
            assert_eq!(d.current().busy.as_deref(), Some("postureDetect"));
            let reply = encode(0x8109, command.seq, &[0, 2, 1, 7, 2, 7]);
            command = only_frame(&d.update(Event::Received(&reply), now + 5));
        }
        assert_eq!((command.cmd, command.data), (0x421, vec![1, step as u8]));
        d.update(
            Event::Received(&encode(0x8421, command.seq, &[0])),
            now + 10,
        );
        let stop = only_frame(&d.update(change("postureDetect", 0), now + 8000));
        d.update(Event::Received(&encode(0x8421, stop.seq, &[0])), now + 8010);
    }
}

#[test]
fn posture_wear_check_only_resumes_on_a_complete_worn_response() {
    for (data, expected) in [
        (&[0, 2, 1, 7, 2, 5][..], "wear"),
        (&[0, 1, 1, 7], "checkWear"),
        (&[0, 2, 1, 7, 1, 7], "checkWear"),
        (&[0], "checkWear"),
    ] {
        let mut d = worn_posture_driver();
        let read = only_frame(&d.update(change("postureCalibrate", 1), 30_050));
        assert_eq!(read.cmd, 0x109);
        let reply = d.update(Event::Received(&encode(0x8109, read.seq, data)), 30_060);
        assert!(reply.frames.is_empty());
        assert_eq!(d.current().busy, None);
        assert_eq!(d.current().result, expected);
        assert!(d.update(Event::Poll, 51_000).frames.is_empty());
    }
}

#[test]
fn cancelled_or_expired_wear_checks_cannot_start_a_posture_task() {
    for event in [Event::Halt, change("postureCalibrate", 0), Event::Poll] {
        let mut d = worn_posture_driver();
        let read = only_frame(&d.update(change("postureCalibrate", 1), 30_050));
        assert_eq!(read.cmd, 0x109);
        let now = if matches!(event, Event::Poll) {
            33_050
        } else {
            30_055
        };
        assert!(d.update(event, now).frames.is_empty());
        assert_eq!(d.current().busy, None);
        let late = encode(0x8109, read.seq, &[0, 2, 1, 7, 2, 7]);
        assert!(d.update(Event::Received(&late), now + 5).frames.is_empty());
        assert_eq!(d.current().value("postureCalibrate"), Some(0));
    }
}

#[test]
fn early_posture_buckets_are_persistable_on_the_first_ready_snapshot() {
    let mut d = Oplus::new("OPPO Enco X3");
    d.update(Event::Poll, 0);
    d.update(
        Event::Received(&encode(0x8100, 1, &[0, 0, 0, 0, 0, 0, 1])),
        1,
    );
    d.update(Event::Received(&encode(0x8103, 2, &[0, 0x10, 0x74, 6])), 2);
    let bucket = [3, 1, 0, 0, 0, 100, 10, 0, 0, 0, 0, 0, 0, 0];
    d.update(Event::Received(&encode(0x50a, 255, &bucket)), 3);
    assert!(!d.current().ready);
    assert_eq!(d.current().posture.as_ref().unwrap().buckets.len(), 1);
    let battery = encode(0x204, 255, &[1, 1, 1, 80]);
    let ready = d.update(Event::Received(&battery), 4);
    assert!(ready.snapshot.unwrap().ready);
    assert!(ready.posture_buckets_changed);
    assert!(
        !d.update(Event::Received(&battery), 5)
            .posture_buckets_changed
    );
}

#[test]
fn truncated_posture_report_cannot_overwrite_previous_history() {
    let mut d = worn_posture_driver();
    let mut bucket = vec![3, 1, 0, 0, 0, 100, 10, 0, 0, 0, 0, 0, 0, 0];
    d.update(Event::Received(&encode(0x50a, 255, &bucket)), 100);
    bucket[1] = 2;
    bucket[6] = 99;
    bucket.extend([0; 11]);
    let truncated = d.update(Event::Received(&encode(0x50a, 255, &bucket)), 101);
    assert!(!truncated.posture_buckets_changed);
    assert_eq!(d.current().posture.as_ref().unwrap().buckets[0].normal, 10);
}

#[test]
fn posture_calibration_live_angle_buckets_and_alerts_follow_wire_spec() {
    let mut d = worn_posture_driver();

    // Calibration start sends 0x040D [0x06, 0x01].
    let cal = only_frame(&d.update(change("postureCalibrate", 1), 100));
    assert_eq!(cal.cmd, 0x40d);
    assert_eq!(cal.data, [6, 1]);
    d.update(Event::Received(&encode(0x840d, cal.seq, &[0])), 105);
    assert!(d.current().posture.as_ref().unwrap().calibrating);
    assert_eq!(d.current().result, "postureCalibrating");

    // Non-zero push code surfaces specific error and clears calibrating state.
    let failed = d.update(Event::Received(&encode(0x50a, 255, &[0x01, 0x03])), 110);
    assert!(ack_calibration_stop(&mut d, &failed, 111).frames.is_empty());
    assert!(!d.current().posture.as_ref().unwrap().calibrating);
    assert_eq!(d.current().result, "postureNotStationary");

    // Successful calibration push (0x01 0x00) marks calibrated and triggers 0x0129 readback.
    let cal2 = only_frame(&d.update(change("postureCalibrate", 1), 120));
    d.update(Event::Received(&encode(0x840d, cal2.seq, &[0])), 125);
    let success = d.update(Event::Received(&encode(0x50a, 255, &[0x01, 0x00])), 130);
    let verify = only_frame(&ack_calibration_stop(&mut d, &success, 131));
    assert_eq!(verify.cmd, 0x129);
    d.update(Event::Received(&encode(0x8129, verify.seq, &[0, 1])), 135);
    assert_eq!(d.current().posture.as_ref().unwrap().calibrated, Some(true));
    assert_eq!(d.current().result, "postureCalibrated");

    // Live range detection sends 0x0421 [action=1, step=2 (Forward)].
    let det = only_frame(&d.update(change("postureDetect", 2), 200));
    assert_eq!(det.cmd, 0x421);
    assert_eq!(det.data, [1, 2]);
    d.update(Event::Received(&encode(0x8421, det.seq, &[0])), 205);
    assert_eq!(d.current().posture.as_ref().unwrap().active_step, Some(2));

    let mut angle_push = vec![0x04, 0x02, 0x00];
    angle_push.extend(34.5f32.to_le_bytes());
    angle_push.push(0x00);
    d.update(Event::Received(&encode(0x50a, 255, &angle_push)), 210);
    let range = d
        .current()
        .posture
        .as_ref()
        .unwrap()
        .live_range
        .as_ref()
        .unwrap();
    assert_eq!((range.step, range.code), (2, 0));
    assert!((range.angle - 34.5).abs() < 1e-4);

    // Halt cleanly stops active range detection with [0, active_step].
    let halt = only_frame(&d.update(Event::Halt, 220));
    assert_eq!(halt.cmd, 0x421);
    assert_eq!(halt.data, [0, 2]);

    // Real X3 bucket payload decodes unknown == 3600s and deduplicates by UTC.
    let mut bucket = vec![0x03, 0x02];
    bucket.extend(1_735_000_000u32.to_le_bytes());
    bucket.extend(1800u16.to_le_bytes());
    bucket.extend(600u16.to_le_bytes());
    bucket.extend(300u16.to_le_bytes());
    bucket.extend(900u16.to_le_bytes());
    bucket.extend(5u32.to_le_bytes());
    bucket.extend([0u8; 6]);
    bucket.extend(3600u16.to_le_bytes());
    let report = encode(0x50a, 255, &bucket);
    let first = d.update(Event::Received(&report), 230);
    assert!(first.posture_buckets_changed);
    let repeated = d.update(Event::Received(&report), 231);
    assert!(!repeated.posture_buckets_changed);
    let buckets = &d.current().posture.as_ref().unwrap().buckets;
    assert_eq!(buckets.len(), 2);
    assert_eq!(buckets[0].utc, 5);
    assert_eq!(buckets[0].unknown, 3600);
    assert_eq!(
        (
            buckets[1].utc,
            buckets[1].normal,
            buckets[1].mild,
            buckets[1].bad,
            buckets[1].unknown
        ),
        (1_735_000_000, 1800, 600, 300, 900)
    );

    // Fatigue (0x05) and exercise (0x06) alerts increment alert_seq cleanly.
    let fatigue = d.update(Event::Received(&encode(0x50a, 255, &[0x05])), 240);
    assert!(!fatigue.posture_buckets_changed);
    assert_eq!(d.current().posture.as_ref().unwrap().alert_seq, 1);
    assert_eq!(d.current().posture.as_ref().unwrap().alert_kind, "fatigue");
    d.update(Event::Received(&encode(0x50a, 255, &[0x06])), 250);
    assert_eq!(d.current().posture.as_ref().unwrap().alert_seq, 2);
    assert_eq!(d.current().posture.as_ref().unwrap().alert_kind, "exercise");
}

fn ack_calibration_stop(d: &mut Oplus, batch: &Batch, now: u64) -> Batch {
    let stop = only_frame(batch);
    assert_eq!((stop.cmd, stop.data), (0x40d, vec![6, 0]));
    d.update(Event::Received(&encode(0x840d, stop.seq, &[0])), now)
}

#[test]
fn posture_calibration_terminal_push_survives_late_or_missing_start_ack() {
    for (code, expected) in [(0, "postureCalibrated"), (3, "postureNotStationary")] {
        for late_ack in [false, true] {
            let mut d = worn_posture_driver();
            let start = only_frame(&d.update(change("postureCalibrate", 1), 100));
            let terminal = d.update(Event::Received(&encode(0x50a, 255, &[1, code])), 110);
            assert_eq!(d.current().busy, None);
            assert_eq!(d.current().value("postureCalibrate"), Some(0));
            let posture = d.current().posture.as_ref().unwrap();
            assert!(!posture.calibrating);
            assert_eq!(posture.calibration_code, Some(code));
            assert_eq!(d.current().result, expected);

            if late_ack {
                assert!(d
                    .update(Event::Received(&encode(0x840d, start.seq, &[0])), 111)
                    .frames
                    .is_empty());
            }
            let duplicate = encode(0x50a, 255, &[1, if code == 0 { 3 } else { 0 }]);
            assert!(d.update(Event::Received(&duplicate), 112).frames.is_empty());
            let stopped = ack_calibration_stop(&mut d, &terminal, 115);
            if code == 0 {
                let verify = only_frame(&stopped);
                assert_eq!(verify.cmd, 0x129);
                d.update(Event::Received(&encode(0x8129, verify.seq, &[0, 1])), 120);
            } else {
                assert!(stopped.frames.is_empty());
            }
            assert!(d.update(Event::Received(&duplicate), 130).frames.is_empty());
            // Neither the write deadline nor the task deadline can undo a terminal result.
            assert!(d.update(Event::Poll, 3_100).frames.is_empty());
            assert!(d.update(Event::Poll, 20_101).frames.is_empty());
            let posture = d.current().posture.as_ref().unwrap();
            assert!(!posture.calibrating);
            assert_eq!(posture.calibration_code, Some(code));
            assert_eq!(d.current().value("postureCalibrate"), Some(0));
            assert_eq!(d.current().result, expected);
        }
    }
}

#[test]
fn cancelled_calibration_ignores_results_before_and_after_stop_ack() {
    let mut d = worn_posture_driver();
    let result = encode(0x50a, 255, &[1, 0]);
    assert!(d.update(Event::Received(&result), 90).frames.is_empty());
    let start = only_frame(&d.update(change("postureCalibrate", 1), 100));
    d.update(Event::Received(&encode(0x840d, start.seq, &[0])), 101);
    let stop = d.update(change("postureCalibrate", 0), 110);
    assert!(d.update(Event::Received(&result), 111).frames.is_empty());
    assert!(ack_calibration_stop(&mut d, &stop, 112).frames.is_empty());
    assert!(d.update(Event::Received(&result), 113).frames.is_empty());
    let posture = d.current().posture.as_ref().unwrap();
    assert_eq!(posture.calibration_code, None);
    assert!(!posture.calibrating);
    assert_eq!(d.current().result, "accepted");
}

#[test]
fn posture_calibration_late_ack_cannot_finish_a_retry() {
    let mut d = worn_posture_driver();
    let first = only_frame(&d.update(change("postureCalibrate", 1), 100));
    let failed = d.update(Event::Received(&encode(0x50a, 255, &[1, 3])), 110);
    ack_calibration_stop(&mut d, &failed, 111);
    let retry = only_frame(&d.update(change("postureCalibrate", 1), 120));
    assert_ne!(first.seq, retry.seq);
    d.update(Event::Received(&encode(0x840d, first.seq, &[0])), 125);
    assert_eq!(d.current().busy.as_deref(), Some("postureCalibrate"));
    assert!(!d.current().posture.as_ref().unwrap().calibrating);
    d.update(Event::Received(&encode(0x840d, retry.seq, &[0])), 130);
    assert_eq!(d.current().busy, None);
    assert!(d.current().posture.as_ref().unwrap().calibrating);
    assert_eq!(d.current().posture.as_ref().unwrap().calibration_code, None);
    assert_eq!(d.current().result, "postureCalibrating");
}

#[test]
fn posture_calibration_queued_start_ignores_an_old_terminal_push() {
    for code in [0, 3] {
        let mut d = worn_posture_driver();
        let scan = only_frame(&d.update(Event::Discover(vec!["postureCalibration".into()]), 100));
        assert_eq!(scan.cmd, 0x129);
        assert!(d
            .update(change("postureCalibrate", 1), 110)
            .frames
            .is_empty());
        let old = d.update(Event::Received(&encode(0x50a, 255, &[1, code])), 120);
        assert!(old.frames.is_empty());
        assert_eq!(d.current().busy.as_deref(), Some("postureCalibrate"));
        assert_eq!(d.current().posture.as_ref().unwrap().calibration_code, None);
        assert!(d.current().result.is_empty());

        let start = only_frame(&d.update(Event::Received(&encode(0x8129, scan.seq, &[0, 0])), 130));
        assert_eq!((start.cmd, start.data.as_slice()), (0x40d, &[6, 1][..]));
        d.update(Event::Received(&encode(0x840d, start.seq, &[0])), 140);
        assert!(d.current().posture.as_ref().unwrap().calibrating);
        // The queued task starts its 20s timeout when actually dispatched (130),
        // not when originally queued behind discovery (110).
        assert!(d.update(Event::Poll, 20_111).frames.is_empty());
        assert!(d.current().posture.as_ref().unwrap().calibrating);
        let stop = only_frame(&d.update(Event::Poll, 20_131));
        assert_eq!((stop.cmd, stop.data.as_slice()), (0x40d, &[6, 0][..]));
        assert!(!d.current().posture.as_ref().unwrap().calibrating);
        assert_eq!(d.current().result, "timeout");
    }
}

#[test]
fn bit_40_without_posture_firmware_hides_ui_and_stops_retrying_after_first_probe() {
    // Reproduces real OPPO Enco Clip2 (06E010) behavior: Bit 40 is set in 0x100,
    // 0x10D [3, 0x22, 0x23, 0x24] returns empty, and 0x129 times out.
    let mut d = Oplus::new("OPPO Enco Clip2");
    let mut batch = d.update(Event::Poll, 0);
    let mut now = 1u64;
    let mut seen_cmds = Vec::new();
    let mut eq_before_posture = false;

    for _ in 0..30 {
        let Some(frame) = batch.frames.first() else {
            break;
        };
        let q = Stream::default().feed(frame).remove(0);
        seen_cmds.push((q.cmd, q.data.clone()));
        if q.cmd == 0x10f && !seen_cmds.iter().any(|(c, _)| *c == 0x129) {
            eq_before_posture = true;
        }
        if q.cmd == 0x129 {
            // Simulate firmware ignoring 0x129 until timeout.
            now += 1_500;
            batch = d.update(Event::Poll, now);
            continue;
        }
        let body: Vec<u8> = match (q.cmd, q.data.as_slice()) {
            (0x100, _) => vec![0, 0xff, 0x04, 0, 0, 0, 1], // bits 0..7, 10, 40
            (0x103, _) => vec![0, 0x10, 0xe0, 0x06],
            (0x106, _) => vec![0, 1, 1, 95],
            (0x109, _) => vec![0, 2, 1, 7, 2, 7],
            (0x10f, _) => vec![0, 0],
            (0x10d, [3, 0x22, 0x23, 0x24]) => vec![0], // Clip2 empty reply
            _ => vec![0],
        };
        batch = d.update(Event::Received(&encode(q.cmd | 0x8000, q.seq, &body)), now);
        now += 10;
    }

    assert!(d.current().ready);
    assert!(
        eq_before_posture,
        "core controls must load before the tail posture probe"
    );
    assert!(
        d.current().posture.is_none(),
        "false-positive Bit 40 must not expose posture state"
    );
    assert_eq!(d.current().value("postureCalibrate"), None);
    assert_eq!(d.current().value("postureDetect"), None);
    assert!(
        !seen_cmds.iter().any(|(c, _)| *c == 0x126),
        "0x126 history must never be sent before posture is confirmed"
    );
    assert!(
        !seen_cmds
            .iter()
            .any(|(c, data)| *c == 0x10d && data.as_slice() == [1, 0x3c]),
        "0x3C tone switch must never be sent before posture is confirmed"
    );

    // Subsequent Refresh must issue zero posture queries and zero timeouts.
    let mut refresh_cmds = Vec::new();
    batch = d.update(Event::Refresh, now + 100);
    now += 110;
    for _ in 0..30 {
        let Some(frame) = batch.frames.first() else {
            break;
        };
        let q = Stream::default().feed(frame).remove(0);
        refresh_cmds.push((q.cmd, q.data.clone()));
        let body: Vec<u8> = match q.cmd {
            0x106 => vec![0, 1, 1, 94],
            0x10f => vec![0, 0],
            _ => vec![0],
        };
        batch = d.update(Event::Received(&encode(q.cmd | 0x8000, q.seq, &body)), now);
        now += 10;
    }
    assert!(
        !refresh_cmds.iter().any(|(c, data)| {
            matches!(*c, 0x129 | 0x126)
                || (*c == 0x10d && matches!(data.as_slice(), [3, 0x22, 0x23, 0x24] | [1, 0x3c]))
        }),
        "refresh should skip posture after unsupported circuit breaker trips: {refresh_cmds:?}"
    );
}

#[test]
fn bit_40_confirms_via_calibration_reply_without_duplicate_129() {
    let mut d = Oplus::new("OPPO Enco X3");
    let mut batch = d.update(Event::Poll, 0);
    let mut now = 1u64;
    let mut count_129 = 0usize;
    let mut saw_126 = false;
    let mut saw_3c = false;

    for _ in 0..30 {
        let Some(frame) = batch.frames.first() else {
            break;
        };
        let q = Stream::default().feed(frame).remove(0);
        if q.cmd == 0x129 {
            count_129 += 1;
        }
        if q.cmd == 0x126 {
            saw_126 = true;
        }
        if q.cmd == 0x10d && q.data == [1, 0x3c] {
            saw_3c = true;
        }
        let body: Vec<u8> = match (q.cmd, q.data.as_slice()) {
            (0x100, _) => vec![0, 0xff, 0, 0, 0, 0, 1],
            (0x103, _) => vec![0, 0x10, 0x74, 0x06],
            (0x106, _) => vec![0, 1, 1, 88],
            (0x109, _) => vec![0, 2, 1, 7, 2, 7],
            (0x10d, [3, 0x22, 0x23, 0x24]) => vec![0],
            (0x129, _) => vec![0, 0],
            _ => vec![0],
        };
        batch = d.update(Event::Received(&encode(q.cmd | 0x8000, q.seq, &body)), now);
        now += 10;
    }

    assert_eq!(count_129, 1, "0x129 must not be sent twice on confirmation");
    assert!(
        saw_126 && saw_3c,
        "follow-up posture reads must run once confirmed"
    );
    assert_eq!(
        d.current().posture.as_ref().and_then(|p| p.calibrated),
        Some(false)
    );
    assert_eq!(d.current().value("postureCalibrate"), Some(0));
    assert_eq!(d.current().value("postureDetect"), Some(0));
}

#[test]
fn calibration_followup_read_never_rejects_immediate_posture_monitor_toggle() {
    let mut d = worn_posture_driver();
    // Seed posture switches (0x22 postureMonitor = 0, 0x23 postureFatigue = 1).
    d.update(
        Event::Received(&encode(0x503, 255, &[3, 0x22, 0, 0x23, 1, 0x24, 1])),
        60,
    );
    // Drain the initial background probes queued by confirm_posture.
    let mut now = 65;
    let mut batch = d.update(Event::Poll, now);
    while let Some(frame) = batch.frames.first() {
        let q = Stream::default().feed(frame).remove(0);
        batch = d.update(
            Event::Received(&encode(q.cmd | 0x8000, q.seq, &[0])),
            now + 1,
        );
        now += 2;
    }

    let cal = only_frame(&d.update(change("postureCalibrate", 1), 100));
    d.update(Event::Received(&encode(0x840d, cal.seq, &[0])), 105);

    // Calibration succeeds and automatically starts background 0x129 verification.
    let success = d.update(Event::Received(&encode(0x50a, 255, &[0x01, 0x00])), 110);
    let verify = only_frame(&ack_calibration_stop(&mut d, &success, 111));
    assert_eq!(verify.cmd, 0x129);
    assert_eq!(d.current().active_task, None);

    // User immediately taps "Enable posture tracking" while 0x129 is in flight.
    let queued = d.update(change("postureMonitor", 1), 115);
    assert!(queued.frames.is_empty());
    assert_ne!(d.current().result, "busy");
    assert_eq!(d.current().pending_ops.len(), 1);
    assert_eq!(d.current().pending_ops[0].key, "postureMonitor");
    assert_eq!(d.current().pending_ops[0].value, 1);
    assert_eq!(d.current().pending_ops[0].stage, "queued");
    let op_id = d.current().pending_ops[0].id;

    // As soon as 0x8129 returns, postureMonitor write preempts immediately.
    let write = only_frame(&d.update(Event::Received(&encode(0x8129, verify.seq, &[0, 1])), 120));
    assert_eq!((write.cmd, write.data.as_slice()), (0x403, &[0x22, 1][..]));
    assert_eq!(d.current().pending_ops[0].stage, "sent");

    let readback = only_frame(&d.update(Event::Received(&encode(0x8403, write.seq, &[0])), 125));
    assert_eq!(
        (readback.cmd, readback.data.as_slice()),
        (0x10d, &[1, 0x22][..])
    );
    assert_eq!(d.current().pending_ops[0].stage, "verifying");

    let done = d.update(
        Event::Received(&encode(0x810d, readback.seq, &[0, 1, 0x22, 1])),
        130,
    );
    assert!(done.frames.is_empty());
    assert!(d.current().pending_ops.is_empty());
    assert_eq!(d.current().value("postureMonitor"), Some(1));
    assert_eq!(d.current().result, "confirmed");
    let outcome = d.current().last_op.as_ref().unwrap();
    assert_eq!(outcome.id, op_id);
    assert_eq!(outcome.key, "postureMonitor");
    assert_eq!(outcome.status, "confirmed");
}

#[test]
fn scheduler_preempts_sync_posture_and_background_polls_without_busy() {
    let mut d = worn_posture_driver();
    d.update(
        Event::Received(&encode(0x503, 255, &[3, 0x22, 1, 0x23, 1, 0x24, 1])),
        60,
    );
    let mut now = 65;
    let mut batch = d.update(Event::Poll, now);
    while let Some(frame) = batch.frames.first() {
        let q = Stream::default().feed(frame).remove(0);
        batch = d.update(
            Event::Received(&encode(q.cmd | 0x8000, q.seq, &[0])),
            now + 1,
        );
        now += 2;
    }

    // Kick off a 4-packet SyncPosture sequence.
    let first_sync = only_frame(&d.update(Event::SyncPosture { since: 0 }, 100));
    assert_eq!(first_sync.cmd, 0x10d);

    // User toggles postureFatigue mid-sync — must queue cleanly, never return busy.
    let queued = d.update(change("postureFatigue", 0), 105);
    assert!(queued.frames.is_empty());
    assert_ne!(d.current().result, "busy");
    assert_eq!(d.current().pending_ops.len(), 1);
    assert_eq!(d.current().pending_ops[0].key, "postureFatigue");

    // Once the single in-flight sync packet completes, user write preempts the remaining 3 sync packets.
    let write = only_frame(&d.update(
        Event::Received(&encode(
            0x810d,
            first_sync.seq,
            &[0, 3, 0x22, 1, 0x23, 1, 0x24, 1],
        )),
        110,
    ));
    assert_eq!((write.cmd, write.data.as_slice()), (0x403, &[0x23, 0][..]));
    let verify = only_frame(&d.update(Event::Received(&encode(0x8403, write.seq, &[0])), 115));
    assert_eq!(
        (verify.cmd, verify.data.as_slice()),
        (0x10d, &[1, 0x23][..])
    );

    // After user write confirms, remaining SyncPosture read resumes automatically.
    let resumed = only_frame(&d.update(
        Event::Received(&encode(0x810d, verify.seq, &[0, 1, 0x23, 0])),
        120,
    ));
    assert_eq!(d.current().result, "confirmed");
    assert_eq!(d.current().value("postureFatigue"), Some(0));
    assert_eq!(
        (resumed.cmd, resumed.data.as_slice()),
        (0x10d, &[1, 0x3c][..])
    );
}

#[test]
fn scheduler_coalesces_rapid_same_key_changes_and_serializes_distinct_controls() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = driver_with_capabilities(&*x3, &[7, 8, 10]);
    let off_slot = x3.anc_slot(1).unwrap();
    d.update(
        Event::Received(&encode(0x204, 255, &[3, 1, 1, 1 << off_slot])),
        24,
    );
    d.update(Event::Received(&encode(0x504, 255, &[0])), 25);
    assert_eq!(d.current().value("anc"), Some(1));
    assert_eq!(d.current().value("eq"), Some(0));

    // Rapid ANC changes: Transparency(2) -> Off(1) -> Deep ANC(4), plus distinct EQ(1).
    let w1 = only_frame(&d.update(change("anc", 2), 30));
    assert_eq!(w1.cmd, 0x404);
    assert!(d.update(change("anc", 1), 31).frames.is_empty());
    assert!(d.update(change("eq", 1), 32).frames.is_empty());
    assert!(d.update(change("anc", 4), 33).frames.is_empty());

    // In-flight anc=2 + queued coalesced anc=4 + queued eq=1 (anc=1 was coalesced away).
    let ops = &d.current().pending_ops;
    assert_eq!(ops.len(), 3);
    assert_eq!(
        (ops[0].key.as_str(), ops[0].value, ops[0].stage),
        ("anc", 2, "sent")
    );
    assert_eq!(
        (ops[1].key.as_str(), ops[1].value, ops[1].stage),
        ("anc", 4, "queued")
    );
    assert_eq!(
        (ops[2].key.as_str(), ops[2].value, ops[2].stage),
        ("eq", 1, "queued")
    );
    assert!(ops[0].id < ops[2].id && ops[2].id < ops[1].id);

    // Finish anc=2 transaction.
    let r1 = only_frame(&d.update(Event::Received(&encode(0x8404, w1.seq, &[0])), 35));
    assert_eq!(r1.cmd, 0x10c);
    let slot_trans = x3.anc_slot(2).unwrap();
    let w2 = only_frame(&d.update(
        Event::Received(&encode(0x810c, r1.seq, &[0, 1, 1, 1 << slot_trans])),
        40,
    ));

    // Next wire command must be anc=4 (Deep ANC), NEVER anc=1 (Off).
    let slot_deep = x3.anc_slot(4).unwrap();
    assert_eq!(w2.cmd, 0x404);
    assert_eq!(w2.data, vec![1, 1, 1 << slot_deep]);
    let r2 = only_frame(&d.update(Event::Received(&encode(0x8404, w2.seq, &[0])), 45));
    let w3 = only_frame(&d.update(
        Event::Received(&encode(0x810c, r2.seq, &[0, 1, 1, 1 << slot_deep])),
        50,
    ));

    // Next wire command must be eq=1.
    assert_eq!((w3.cmd, w3.data.as_slice()), (0x406, &[1][..]));
    let r3 = only_frame(&d.update(Event::Received(&encode(0x8406, w3.seq, &[0])), 55));
    assert_eq!(r3.cmd, 0x10f);
    let done = d.update(Event::Received(&encode(0x810f, r3.seq, &[0, 1])), 60);
    assert!(done.frames.is_empty());
    assert!(d.current().pending_ops.is_empty());
    assert_eq!(d.current().value("anc"), Some(4));
    assert_eq!(d.current().value("eq"), Some(1));
    assert_eq!(d.current().last_op.as_ref().unwrap().key, "eq");
    assert_eq!(d.current().last_op.as_ref().unwrap().status, "confirmed");
}

#[test]
fn active_exclusive_task_reports_specific_task_conflict_and_halt_clears_queue() {
    let mut d = worn_posture_driver();
    let start = only_frame(&d.update(change("postureCalibrate", 1), 100));
    d.update(Event::Received(&encode(0x840d, start.seq, &[0])), 105);
    assert_eq!(d.current().active_task.as_deref(), Some("postureCalibrate"));

    // Conflicting setting reports taskActive naming postureCalibrate, never "busy".
    let blocked = d.update(change("postureMonitor", 1), 110);
    assert!(blocked.frames.is_empty());
    assert_eq!(d.current().result, "taskActive");
    let outcome = d.current().last_op.as_ref().unwrap();
    assert_eq!(outcome.status, "failed");
    assert_eq!(outcome.reason, "taskActive");
    assert_eq!(outcome.conflict_task.as_deref(), Some("postureCalibrate"));

    // Halt stops the active task and clears any queued operations.
    let halt = only_frame(&d.update(Event::Halt, 120));
    assert_eq!((halt.cmd, halt.data.as_slice()), (0x40d, &[6, 0][..]));
    assert!(d.current().pending_ops.is_empty());
    assert_eq!(d.current().active_task, None);
}

#[test]
fn game_wait_for_push_yields_quickly_when_another_user_change_is_queued() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = noise_driver(x3);
    d.update(Event::Received(&encode(0x503, 255, &[1, 6, 0])), 25);

    let w_game = only_frame(&d.update(change("game", 1), 100));
    assert_eq!((w_game.cmd, w_game.data.as_slice()), (0x403, &[6, 1][..]));
    let ack = d.update(Event::Received(&encode(0x8403, w_game.seq, &[0])), 110);
    assert!(ack.frames.is_empty());
    // Normally waits 1800ms for unsolicited push.
    assert_eq!(ack.wake_ms, Some(1800));

    // User immediately changes ANC -> wake deadline tightens to 250ms from wait start.
    let queued = d.update(change("anc", 1), 120);
    assert!(queued.frames.is_empty());
    assert_eq!(queued.wake_ms, Some(240));

    // At 360ms (250ms after 110ms), fallback readback 0x10d flushes immediately.
    let read_game = only_frame(&d.update(Event::Poll, 360));
    assert_eq!(
        (read_game.cmd, read_game.data.as_slice()),
        (0x10d, &[1, 6][..])
    );
    let w_anc = only_frame(&d.update(
        Event::Received(&encode(0x810d, read_game.seq, &[0, 1, 6, 1])),
        370,
    ));
    assert_eq!(w_anc.cmd, 0x404);
}

#[test]
fn queued_peer_operations_bind_to_mac_across_list_shifts() {
    let clip = resolve("06E010", "OPPO Enco Clip2").unwrap();
    let mut d = driver_with_capabilities(clip, &[29, 59]);
    let encode_peers = |entries: &[([u8; 6], u8, u8, &str)]| {
        let mut out = vec![entries.len() as u8];
        for (mac, state, flags, name) in entries {
            out.extend(mac);
            out.push((3 + name.len()) as u8);
            out.push(*state);
            out.push(*flags);
            out.push(name.len() as u8);
            out.extend(name.as_bytes());
        }
        out
    };
    let mac_a = [1, 2, 3, 4, 5, 6];
    let mac_b = [11, 12, 13, 14, 15, 16];
    let mac_c = [21, 22, 23, 24, 25, 26];
    let initial = encode_peers(&[
        (mac_a, 2, 0x0b, "Phone"),
        (mac_b, 0, 0x10, "Tablet"),
        (mac_c, 0, 0x10, "Laptop"),
    ]);
    // Feed initial peers via 0x112 refresh + host priority via 0x132.
    let q_peers = only_frame(&d.update(Event::Refresh, 50));
    assert_eq!(q_peers.cmd, 0x106);
    let mut batch = d.update(
        Event::Received(&encode(0x8106, q_peers.seq, &[0, 1, 1, 90])),
        51,
    );
    let mut now = 52;
    while let Some(frame) = batch.frames.first() {
        let q = Stream::default().feed(frame).remove(0);
        let mut body = vec![0];
        if q.cmd == 0x112 {
            body.extend(&initial);
        } else if q.cmd == 0x132 {
            body.extend([2, 0]);
        }
        batch = d.update(Event::Received(&encode(q.cmd | 0x8000, q.seq, &body)), now);
        now += 1;
    }
    assert_eq!(d.current().peers.len(), 3);

    // Start forgetting index 1 (mac_b), queue forgetting index 2 (mac_c),
    // and queue a stale connect for index 1 (mac_b) which must NOT hit mac_c!
    let w1 = only_frame(&d.update(change("forget.1", 1), 100));
    assert_eq!(w1.cmd, 0x429);
    assert_eq!(w1.data, vec![3, 16, 15, 14, 13, 12, 11]);
    assert!(d.update(change("forget.1", 1), 101).frames.is_empty()); // duplicate MAC deduplicated
    assert!(d.update(change("peer.1", 1), 102).frames.is_empty()); // bound to mac_b
    assert!(d.update(change("forget.2", 1), 103).frames.is_empty()); // bound to mac_c
    assert_eq!(d.current().pending_ops.len(), 3);

    // Confirm forget mac_b -> peers list shifts so mac_c is now at index 1!
    let r1 = only_frame(&d.update(Event::Received(&encode(0x8429, w1.seq, &[0])), 105));
    assert_eq!(r1.cmd, 0x112);
    let mut after_b = vec![0];
    after_b.extend(encode_peers(&[
        (mac_a, 2, 0x0b, "Phone"),
        (mac_c, 0, 0x10, "Laptop"),
    ]));
    // peer.1 (bound to mac_b) must fail cleanly ("unsupported") rather than connecting mac_c,
    // and forget.2 (bound to mac_c) must immediately dispatch with mac_c's reversed MAC!
    let w2 = only_frame(&d.update(Event::Received(&encode(0x8112, r1.seq, &after_b)), 110));
    assert_eq!(w2.cmd, 0x429);
    assert_eq!(w2.data, vec![3, 26, 25, 24, 23, 22, 21]);
    assert!(d
        .current()
        .op_outcomes
        .iter()
        .any(|o| o.key == "peer.1" && o.status == "failed" && o.reason == "unsupported"));

    // Confirm forget mac_c -> only Phone remains.
    let r2 = only_frame(&d.update(Event::Received(&encode(0x8429, w2.seq, &[0])), 115));
    let mut after_c = vec![0];
    after_c.extend(encode_peers(&[(mac_a, 2, 0x0b, "Phone")]));
    d.update(Event::Received(&encode(0x8112, r2.seq, &after_c)), 120);
    assert_eq!(d.current().peers.len(), 1);
    assert_eq!(d.current().peers[0].name, "Phone");
}

#[test]
fn previous_failure_survives_immediate_next_op_and_accumulates_in_op_outcomes() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = driver_with_capabilities(&*x3, &[7, 8, 10]);
    let off_slot = x3.anc_slot(1).unwrap();
    d.update(
        Event::Received(&encode(0x204, 255, &[3, 1, 1, 1 << off_slot])),
        24,
    );
    d.update(Event::Received(&encode(0x504, 255, &[0])), 25);

    let w_anc = only_frame(&d.update(change("anc", 2), 30));
    assert!(d.update(change("eq", 1), 31).frames.is_empty());

    // ANC write fails with condition(2); EQ write starts immediately in the same update.
    let next = d.update(Event::Received(&encode(0x8404, w_anc.seq, &[2])), 35);
    let w_eq = only_frame(&next);
    assert_eq!((w_eq.cmd, w_eq.data.as_slice()), (0x406, &[1][..]));
    // The failure result MUST NOT be wiped out when EQ starts in the same cycle.
    assert_eq!(d.current().result, "condition");
    assert_eq!(d.current().op_outcomes.len(), 1);
    assert_eq!(d.current().op_outcomes[0].key, "anc");
    assert_eq!(d.current().op_outcomes[0].status, "failed");
    assert_eq!(d.current().op_outcomes[0].reason, "condition");

    // Complete EQ write; both outcomes remain observable in monotonic ID order.
    let r_eq = only_frame(&d.update(Event::Received(&encode(0x8406, w_eq.seq, &[0])), 40));
    d.update(Event::Received(&encode(0x810f, r_eq.seq, &[0, 1])), 45);
    assert_eq!(d.current().op_outcomes.len(), 2);
    assert_eq!(d.current().op_outcomes[0].reason, "condition");
    assert_eq!(d.current().op_outcomes[1].reason, "confirmed");
    assert!(d.current().op_outcomes[1].id > d.current().op_outcomes[0].id);
}

#[test]
fn rejected_task_start_releases_lock_immediately_for_all_tasks() {
    for (key, cmd) in [
        ("ring", 0x400),
        ("fit", 0x405),
        ("personal", 0x412),
        ("postureCalibrate", 0x40d),
        ("postureDetect", 0x421),
    ] {
        for (status, expected) in [
            (1, "unsupported"),
            (2, "condition"),
            (14, "wear"),
            (5, "rejected"),
        ] {
            let mut d = task_driver(key);
            if key == "postureDetect" {
                d.state.controls.insert(
                    key.into(),
                    Control {
                        options: (0..=6).collect(),
                        ..Default::default()
                    },
                );
            }
            let start = only_frame(&d.update(change(key, 1), 100));
            assert_eq!(start.cmd, cmd, "{key}");
            assert_eq!(d.current().active_task.as_deref(), Some(key));

            let rejected = d.update(
                Event::Received(&encode(cmd | 0x8000, start.seq, &[status])),
                110,
            );
            assert!(rejected.frames.is_empty(), "{key}");
            assert_eq!(d.current().result, expected, "{key} status={status}");
            assert_eq!(
                d.current().active_task,
                None,
                "{key} must release task lock"
            );
            assert_eq!(d.current().busy, None, "{key}");

            // Immediate retry must NOT fail with taskActive or wait 8-15s.
            let retry = only_frame(&d.update(change(key, 1), 120));
            assert_eq!(retry.cmd, cmd, "{key} immediate retry failed");
            d.update(Event::Received(&encode(cmd | 0x8000, retry.seq, &[0])), 130);
            assert_eq!(d.current().active_task.as_deref(), Some(key));
        }
    }
}

#[test]
fn empty_ack_on_task_start_triggers_immediate_failsafe_stop() {
    // 1. Every task start getting an empty-payload ACK must immediately emit a
    // failsafe stop (never clearing protection silently while buds might run).
    for (key, start_cmd, expected_stop) in [
        ("ring", 0x400u16, vec![0u8]),
        ("fit", 0x405, vec![0]),
        ("personal", 0x412, vec![3]),
        ("postureCalibrate", 0x40d, vec![6, 0]),
        ("postureDetect", 0x421, vec![0, 5]),
    ] {
        let mut d = task_driver(key);
        let value = if key == "postureDetect" {
            d.state.controls.insert(
                key.into(),
                Control {
                    options: (0..=6).collect(),
                    ..Default::default()
                },
            );
            5
        } else {
            1
        };
        let start = only_frame(&d.update(change(key, value), 100));
        assert_eq!(start.cmd, start_cmd, "{key}");

        // Empty-payload ACK: earbuds may actually have started the task.
        let stop = only_frame(&d.update(
            Event::Received(&encode(start_cmd | 0x8000, start.seq, &[])),
            105,
        ));
        assert_eq!(
            (stop.cmd, stop.data.as_slice()),
            (start_cmd, expected_stop.as_slice()),
            "{key} must send immediate failsafe stop on empty ACK"
        );
        assert_eq!(d.current().result, "unverified", "{key}");
        assert_eq!(d.current().active_task, None, "{key}");
        let outcome = d.current().op_outcomes.last().unwrap();
        assert_eq!(
            (
                outcome.key.as_str(),
                outcome.status,
                outcome.reason.as_str()
            ),
            (key, "failed", "unverified")
        );

        // Completing the failsafe stop must not send a second stop or overwrite result.
        let after_stop = d.update(
            Event::Received(&encode(start_cmd | 0x8000, stop.seq, &[0])),
            110,
        );
        for frame in &after_stop.frames {
            let q = Stream::default().feed(frame).remove(0);
            assert_ne!(q.cmd, start_cmd, "{key} must not send duplicate stop");
        }
        assert_eq!(d.current().result, "unverified", "{key}");
    }

    // 2. If the user already queued a stop before an empty start ACK, the stop
    // is sent once immediately and never dropped or duplicated.
    let mut d = task_driver("ring");
    let start = only_frame(&d.update(change("ring", 1), 100));
    assert!(d.update(change("ring", 0), 101).frames.is_empty());
    let stop = only_frame(&d.update(Event::Received(&encode(0x8400, start.seq, &[])), 105));
    assert_eq!((stop.cmd, stop.data.as_slice()), (0x400, &[0][..]));
    let after = d.update(Event::Received(&encode(0x8400, stop.seq, &[0])), 110);
    for frame in &after.frames {
        let q = Stream::default().feed(frame).remove(0);
        assert_ne!(q.cmd, 0x400);
    }

    // 3. Switching postureDetect from active step 1 to step 5 with empty ACK
    // stops both candidate steps so neither can stay running on the earbuds.
    let mut p = worn_posture_driver();
    let s1 = only_frame(&p.update(change("postureDetect", 1), 100));
    p.update(Event::Received(&encode(0x8421, s1.seq, &[0])), 105);
    assert_eq!(p.current().posture.as_ref().unwrap().active_step, Some(1));
    let s5 = only_frame(&p.update(change("postureDetect", 5), 110));
    let stop5 = only_frame(&p.update(Event::Received(&encode(0x8421, s5.seq, &[])), 115));
    assert_eq!((stop5.cmd, stop5.data.as_slice()), (0x421, &[0, 5][..]));
    let stop1 = only_frame(&p.update(Event::Received(&encode(0x8421, stop5.seq, &[0])), 120));
    assert_eq!((stop1.cmd, stop1.data.as_slice()), (0x421, &[0, 1][..]));
    assert_eq!(p.current().posture.as_ref().unwrap().active_step, None);
    assert_eq!(p.current().active_task, None);

    // 4. An empty ACK on a task STOP (value=0) keeps the deadline failsafe armed.
    let mut r = task_driver("ring");
    let rs = only_frame(&r.update(change("ring", 1), 100));
    r.update(Event::Received(&encode(0x8400, rs.seq, &[0])), 105);
    let rstop = only_frame(&r.update(change("ring", 0), 200));
    r.update(Event::Received(&encode(0x8400, rstop.seq, &[])), 205);
    assert_eq!(r.current().result, "unverified");
    assert_eq!(r.current().active_task.as_deref(), Some("ring"));
    assert_eq!(r.current().value("ring"), Some(1));
    // Drain the low-priority refresh started after the unverified stop.
    let mut now = 210u64;
    let mut batch = r.update(Event::Poll, now);
    while let Some(frame) = batch.frames.first() {
        let q = Stream::default().feed(frame).remove(0);
        batch = r.update(
            Event::Received(&encode(q.cmd | 0x8000, q.seq, &[0])),
            now + 1,
        );
        now += 2;
    }
    let auto_stop = only_frame(&r.update(Event::Poll, 8_101));
    assert_eq!(
        (auto_stop.cmd, auto_stop.data.as_slice()),
        (0x400, &[0][..])
    );
}

#[test]
fn custom_curve_create_rename_delete_and_validation() {
    let mut x = preview(false);

    // Invalid names are rejected locally before touching the earbuds.
    for bad in ["   ", "Line\nBreak", "一二三四五六七八九十一"] {
        x.update(
            Event::Change(Change {
                key: "curve".into(),
                value: -1,
                gains: vec![0; 6],
                name: Some(bad.into()),
                ..Default::default()
            }),
            10,
        );
        assert_eq!(x.current().result, "name", "expected reject for {bad:?}");
    }
    assert!(x.current().curves.is_empty());

    // Create two presets with custom names (including UTF-8 CJK at 30 bytes).
    x.update(
        Event::Change(Change {
            key: "curve".into(),
            value: -1,
            gains: vec![3, 2, 0, -1, 1, 2],
            name: Some("  摇滚低音  ".into()),
            ..Default::default()
        }),
        11,
    );
    assert_eq!(x.current().result, "confirmed");
    assert_eq!(x.current().curves.len(), 1);
    assert_eq!(x.current().curves[0].id, 4);
    assert_eq!(x.current().curves[0].name, "摇滚低音");
    assert_eq!(x.current().curves[0].gains, vec![3, 2, 0, -1, 1, 2]);
    assert_eq!(x.current().value("eq"), Some(4));

    x.update(
        Event::Change(Change {
            key: "curve".into(),
            value: -1,
            gains: vec![0, 1, 3, 2, 1, 0],
            name: Some("Vocal".into()),
            ..Default::default()
        }),
        12,
    );
    assert_eq!(x.current().result, "confirmed");
    assert_eq!(x.current().curves.len(), 2);
    assert_eq!(x.current().curves[1].id, 5);
    assert_eq!(x.current().curves[1].name, "Vocal");
    assert_eq!(x.current().value("eq"), Some(5));

    // Duplicate names are rejected on both create and rename.
    x.update(
        Event::Change(Change {
            key: "curve".into(),
            value: -1,
            gains: vec![0; 6],
            name: Some("Vocal".into()),
            ..Default::default()
        }),
        13,
    );
    assert_eq!(x.current().result, "duplicateName");

    x.update(
        Event::Change(Change {
            key: "curve".into(),
            value: 5,
            gains: vec![],
            name: Some("摇滚低音".into()),
            ..Default::default()
        }),
        14,
    );
    assert_eq!(x.current().result, "duplicateName");

    // Rename-only (with empty gains) preserves existing gains and confirms name change.
    x.update(
        Event::Change(Change {
            key: "curve".into(),
            value: 4,
            gains: vec![],
            name: Some("深夜流行".into()),
            ..Default::default()
        }),
        15,
    );
    assert_eq!(x.current().result, "confirmed");
    assert_eq!(x.current().curves[0].name, "深夜流行");
    assert_eq!(x.current().curves[0].gains, vec![3, 2, 0, -1, 1, 2]);

    // Saving gains while keeping the same name succeeds.
    x.update(
        Event::Change(Change {
            key: "curve".into(),
            value: 4,
            gains: vec![4, 2, 0, -1, 1, 2],
            name: Some("深夜流行".into()),
            ..Default::default()
        }),
        16,
    );
    assert_eq!(x.current().result, "confirmed");
    assert_eq!(x.current().curves[0].name, "深夜流行");
    assert_eq!(x.current().curves[0].gains, vec![4, 2, 0, -1, 1, 2]);

    // Select preset 5, then delete preset 4: remaining preset 5 renumbers to 4
    // and active EQ tracks the renumbered ID.
    x.update(change("eq", 5), 17);
    assert_eq!(x.current().value("eq"), Some(5));

    x.update(change("deleteCurve", 4), 18);
    assert_eq!(x.current().result, "confirmed");
    assert_eq!(x.current().curves.len(), 1);
    assert_eq!(x.current().curves[0].id, 4);
    assert_eq!(x.current().curves[0].name, "Vocal");
    assert_eq!(x.current().value("eq"), Some(4));

    // Ignored delete reports mismatch and preserves the preset.
    x.ignore = true;
    x.update(change("deleteCurve", 4), 19);
    assert_eq!(x.current().result, "mismatch");
    assert_eq!(x.current().curves.len(), 1);
    x.ignore = false;

    // Deleting the active custom preset clears the list and falls active EQ back to 0.
    x.update(change("deleteCurve", 4), 20);
    assert_eq!(x.current().result, "confirmed");
    assert!(x.current().curves.is_empty());
    assert_eq!(x.current().value("eq"), Some(0));

    // Deleting an unknown ID rejects locally.
    x.update(change("deleteCurve", 4), 21);
    assert_eq!(x.current().result, "unsupported");

    // Default auto-naming picks the first unused "OPods N" after deletions.
    x.update(
        Event::Change(Change {
            key: "curve".into(),
            value: -1,
            gains: vec![0; 6],
            name: None,
            ..Default::default()
        }),
        22,
    );
    x.update(
        Event::Change(Change {
            key: "curve".into(),
            value: -1,
            gains: vec![1; 6],
            name: None,
            ..Default::default()
        }),
        23,
    );
    assert_eq!(x.current().curves[0].name, "OPods 1");
    assert_eq!(x.current().curves[1].name, "OPods 2");
    x.update(change("deleteCurve", 4), 24);
    assert_eq!(x.current().curves[0].name, "OPods 2");
    x.update(
        Event::Change(Change {
            key: "curve".into(),
            value: -1,
            gains: vec![2; 6],
            name: None,
            ..Default::default()
        }),
        25,
    );
    assert_eq!(x.current().result, "confirmed");
    assert_eq!(x.current().curves[1].name, "OPods 1");
}

#[test]
fn custom_curve_delete_wire_payload_early_push_and_long_heymelody_name() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = driver_with_capabilities(x3, &[7, 8, 34]);

    // Earbud reports a curve created in HeyMelody with a 36-byte UTF-8 name (>32 bytes)
    // and a second curve named "Pop".
    let long_name = "丹拿人声增强深夜轻柔模式"; // 12 CJK chars = 36 UTF-8 bytes
    assert_eq!(long_name.len(), 36);
    let mut list = vec![2u8];
    for (id, name, gains) in [
        (4u8, long_name, [1i8, 0, 2, -1, 0, 1]),
        (5u8, "Pop", [2i8, 1, 0, 0, 1, 2]),
    ] {
        list.extend([u8::from(id == 4), (-6i8) as u8, 6, id, name.len() as u8]);
        list.extend(name.as_bytes());
        list.push(6);
        for (&f, &g) in [62u16, 250, 1000, 4000, 8000, 16000].iter().zip(&gains) {
            list.extend(f.to_le_bytes());
            list.push(g as u8);
        }
    }
    d.update(Event::Received(&encode(0x506, 255, &list)), 30);
    assert_eq!(d.current().curves.len(), 2);
    assert_eq!(d.current().curves[0].name, long_name);
    assert_eq!(d.current().curves[1].name, "Pop");

    // Delete curve 4: wire frame must send 0x0418 action 3 with full EqInfo bytes.
    let write = only_frame(&d.update(change("deleteCurve", 4), 40));
    assert_eq!(write.cmd, 0x418);
    assert_eq!(write.data[0], 3);
    assert_eq!(write.data[1], (-6i8) as u8);
    assert_eq!(write.data[2], 6);
    assert_eq!(write.data[3], 4);
    assert_eq!(write.data[4], 36);
    assert_eq!(&write.data[5..41], long_name.as_bytes());
    assert_eq!(write.data[41], 6);

    // Earbud pushes 0x0506 with renumbered remaining curve ("Pop" -> id 4) BEFORE 0x8418 ACK.
    let mut after_list = vec![1u8, 0, (-6i8) as u8, 6, 4, 3];
    after_list.extend(b"Pop");
    after_list.push(6);
    for (&f, &g) in [62u16, 250, 1000, 4000, 8000, 16000]
        .iter()
        .zip(&[2i8, 1, 0, 0, 1, 2])
    {
        after_list.extend(f.to_le_bytes());
        after_list.push(g as u8);
    }
    assert!(d
        .update(Event::Received(&encode(0x506, 255, &after_list)), 41)
        .frames
        .is_empty());

    // 0x8418 ACK immediately confirms via early push AND refreshes active EQ via 0x010F.
    let followup = only_frame(&d.update(Event::Received(&encode(0x8418, write.seq, &[0])), 42));
    assert_eq!(d.current().result, "confirmed");
    assert_eq!(d.current().curves.len(), 1);
    assert_eq!(d.current().curves[0].id, 4);
    assert_eq!(d.current().curves[0].name, "Pop");
    assert_eq!(followup.cmd, 0x10f);
}

#[test]
fn golden_sound_ear_scan_and_status_interrupts() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = driver_with_capabilities(x3, &[4, 7, 19, 30]);
    // Report both buds worn via 0x0204 event 0x02.
    d.update(
        Event::Received(&encode(0x204, 255, &[2, 3, 1, 7, 2, 7, 3, 4])),
        20,
    );
    let g = d.current().golden.as_ref().expect("golden state present");
    assert!(g.can_test);
    assert!(g.can_scan);

    // Start ear-canal scan with scan ID 0x12345678.
    let start = only_frame(&d.update(
        Event::GoldenScan {
            start: true,
            id: 0x1234_5678,
        },
        30,
    ));
    assert_eq!(start.cmd, 0x40d);
    assert_eq!(start.data, vec![4, 1, 0x12, 0x34, 0x56, 0x78]);
    assert!(d.current().golden.as_ref().unwrap().scanning);

    // ACK start.
    d.update(Event::Received(&encode(0x840d, start.seq, &[0])), 31);

    // Push status 0x08: audio playing (code 1), then resumed (code 2).
    d.update(Event::Received(&encode(0x204, 255, &[0x08, 4, 1])), 32);
    assert_eq!(d.current().golden.as_ref().unwrap().status_code, Some(1));
    d.update(Event::Received(&encode(0x204, 255, &[0x08, 4, 2])), 33);
    assert_eq!(d.current().golden.as_ref().unwrap().status_code, Some(2));

    // Earbud pushes 168-byte scan result via 0x0204 event 0x0E (LEB128 extended frame).
    let mut push = vec![0x0e, 0x03, 0xa8, 0x00];
    let scan_bytes: Vec<u8> = (0u8..168).collect();
    push.extend(&scan_bytes);
    push.extend(0x1234_5678u32.to_be_bytes());
    d.update(Event::Received(&encode(0x204, 255, &push)), 34);

    let g = d.current().golden.as_ref().unwrap();
    assert!(!g.scanning);
    assert_eq!(g.scan_seq, 1);
    assert_eq!(g.scan_id, Some(0x1234_5678));
    assert_eq!(g.ear_scan.len(), 168 * 2);
    assert_eq!(d.current().result, "goldenScanDone");

    // Rejection code 8 on scan start -> goldenMusicErr and releases scanning lock.
    let retry = only_frame(&d.update(
        Event::GoldenScan {
            start: true,
            id: 99,
        },
        40,
    ));
    d.update(Event::Received(&encode(0x840d, retry.seq, &[8])), 41);
    assert!(!d.current().golden.as_ref().unwrap().scanning);
    assert_eq!(d.current().result, "goldenMusicErr");
}

#[test]
fn golden_sound_pure_tone_test_apply_and_clear_wire_format() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = driver_with_capabilities(x3, &[4, 7, 19, 30]);
    d.update(
        Event::Received(&encode(0x204, 255, &[2, 3, 1, 7, 2, 7, 3, 4])),
        20,
    );

    // Start hearing test -> 0x040D [2, 1].
    let start = only_frame(&d.update(Event::GoldenTest { start: true }, 30));
    assert_eq!(start.cmd, 0x40d);
    assert_eq!(start.data, vec![2, 1]);
    assert!(d.current().golden.as_ref().unwrap().testing);
    d.update(Event::Received(&encode(0x840d, start.seq, &[0])), 31);

    // Emit pure tone: must send 0x040E [4] (stop) followed by exact 5-byte 0x040E [3, 1, side, band, gain].
    let stop_tone = only_frame(&d.update(
        Event::GoldenTone {
            side: 1,
            band: 3,
            gain: -30,
        },
        32,
    ));
    assert_eq!(stop_tone.cmd, 0x40e);
    assert_eq!(stop_tone.data, vec![4]);
    let play_tone =
        only_frame(&d.update(Event::Received(&encode(0x840e, stop_tone.seq, &[0])), 33));
    assert_eq!(play_tone.cmd, 0x40e);
    assert_eq!(play_tone.data, vec![3, 1, 1, 3, (-30i8) as u8]);
    d.update(Event::Received(&encode(0x840e, play_tone.seq, &[0])), 34);

    // Apply profile while test is active: must stop tone, exit test, write 0x040E (12-band),
    // write 0x0415 (ear scan), enable switch 0x0B via 0x0403, then read back 0x115/0x11E/0x10D.
    let gains = [[-35, -30, -25, -19, -11, -5], [-41, -35, -25, -19, -11, -5]];
    let scan_bytes = vec![0xab; 168];
    let mut seq_frames = Vec::new();
    let mut batch = d.update(
        Event::GoldenApply {
            id: 0x0102_0304,
            name: "Studio".into(),
            gains,
            ear_scan: scan_bytes.clone(),
        },
        35,
    );
    let mut t = 36u64;
    while !batch.frames.is_empty() {
        let f = only_frame(&batch);
        seq_frames.push((f.cmd, f.data.clone()));
        batch = d.update(Event::Received(&encode(f.cmd | 0x8000, f.seq, &[0])), t);
        t += 1;
    }
    assert!(!d.current().golden.as_ref().unwrap().testing);
    assert_eq!(seq_frames[0], (0x40e, vec![4]));
    assert_eq!(seq_frames[1], (0x40d, vec![2, 0]));
    assert_eq!(seq_frames[2].0, 0x40e);
    assert_eq!(&seq_frames[2].1[..2], &[3, 12]);
    assert_eq!(&seq_frames[2].1[38..42], &[0x01, 0x02, 0x03, 0x04]);
    assert_eq!(&seq_frames[2].1[42..], b"Studio");
    assert_eq!(seq_frames[3].0, 0x415);
    assert_eq!(&seq_frames[3].1[..3], &[3, 0xa8, 0x00]);
    assert_eq!(&seq_frames[3].1[3..171], scan_bytes.as_slice());
    assert_eq!(&seq_frames[3].1[171..175], &[0x01, 0x02, 0x03, 0x04]);
    assert_eq!(seq_frames[4], (0x403, vec![11, 1]));
    assert_eq!(seq_frames[5].0, 0x115);
    assert_eq!(seq_frames[6].0, 0x11e);
    assert_eq!(seq_frames[7], (0x10d, vec![1, 11]));

    // Clear profile: disables switch 0x0B, sends 0x040E [2] and 0x0415 [2], then reads back.
    let mut clear_frames = Vec::new();
    let mut batch = d.update(Event::GoldenClear, 60);
    let mut t = 61u64;
    while !batch.frames.is_empty() {
        let f = only_frame(&batch);
        clear_frames.push((f.cmd, f.data.clone()));
        batch = d.update(Event::Received(&encode(f.cmd | 0x8000, f.seq, &[0])), t);
        t += 1;
    }
    assert_eq!(clear_frames[0], (0x403, vec![11, 0]));
    assert_eq!(clear_frames[1], (0x40e, vec![2]));
    assert_eq!(clear_frames[2], (0x415, vec![2]));
    assert_eq!(clear_frames[3].0, 0x115);
    assert_eq!(clear_frames[4].0, 0x11e);
    assert_eq!(clear_frames[5], (0x10d, vec![1, 11]));
}

#[test]
fn golden_sound_preview_end_to_end() {
    let mut x = Preview::new(false);
    x.update(Event::Poll, 1);
    let g = x.current().golden.as_ref().expect("X3 preview has golden");
    assert!(g.can_test);
    assert!(g.can_scan);
    assert_eq!(g.record_name, "Default");
    assert_eq!(g.ear_scan.len(), 168 * 2);

    // Run ear scan in preview -> immediate simulated push 0x0E.
    x.update(
        Event::GoldenScan {
            start: true,
            id: 777,
        },
        10,
    );
    let g = x.current().golden.as_ref().unwrap();
    assert!(!g.scanning);
    assert_eq!(g.scan_seq, 1);
    assert_eq!(g.scan_id, Some(777));
    assert_eq!(x.current().result, "goldenScanDone");

    // Apply new profile & verify readback updates hearing + golden metadata + switch.
    let gains = [
        [-49, -41, -35, -25, -19, -11],
        [-41, -35, -25, -19, -11, -5],
    ];
    x.update(
        Event::GoldenApply {
            id: 888,
            name: "Night".into(),
            gains,
            ear_scan: vec![0x5a; 168],
        },
        20,
    );
    assert_eq!(x.current().hearing, Some(gains));
    assert_eq!(x.current().golden.as_ref().unwrap().record_id, Some(888));
    assert_eq!(x.current().golden.as_ref().unwrap().record_name, "Night");
    assert_eq!(x.current().value("golden"), Some(1));

    // Clear profile.
    x.update(Event::GoldenClear, 30);
    assert!(x.current().hearing.is_none());
    assert!(x.current().golden.as_ref().unwrap().ear_scan.is_empty());
    assert_eq!(x.current().value("golden"), Some(0));
}

#[test]
fn focus_gesture_0xf1_and_0x0a_deduplicate_into_single_trigger() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = driver_with_capabilities(x3, &[3, 8, 21]);

    // Real Enco X3 capture: right-ear triple-tap bound to Focus (0x12) pushes 0xF1 then 0x0A 15ms later.
    d.update(
        Event::Received(&encode(
            0x204,
            255,
            &[0xf1, 0x02, 0x01, 0x03, 0x12, 0x03, 0xca, 0x00, 0x07, 0x01],
        )),
        1000,
    );
    let trig = d
        .current()
        .focus_trigger
        .as_ref()
        .expect("focus trigger emitted");
    assert_eq!(trig.seq, 1);
    assert_eq!(trig.kind, "toggle");
    assert_eq!(trig.side, 2);
    assert_eq!(trig.action, 3);

    // Follow-up 0x0A [01] 15ms later must be deduplicated so it does not immediately toggle back off.
    d.update(Event::Received(&encode(0x204, 255, &[0x0a, 0x01])), 1015);
    assert_eq!(d.current().focus_trigger.as_ref().unwrap().seq, 1);

    // Later standalone 0x0A [00] emits an explicit stop trigger.
    d.update(Event::Received(&encode(0x204, 255, &[0x0a, 0x00])), 2500);
    let trig2 = d.current().focus_trigger.as_ref().unwrap();
    assert_eq!(trig2.seq, 2);
    assert_eq!(trig2.kind, "stop");

    // Later standalone 0x0A [01] emits a toggle trigger.
    d.update(Event::Received(&encode(0x204, 255, &[0x0a, 0x01])), 4000);
    let trig3 = d.current().focus_trigger.as_ref().unwrap();
    assert_eq!(trig3.seq, 3);
    assert_eq!(trig3.kind, "toggle");
}

#[test]
fn camera_offline_zen_and_voice_commands_only_write_reported_switches_and_read_back() {
    for (product, bit, id, key) in [
        ("067410", 20, 13, "camera"),
        ("061410", 20, 13, "camera"),
        ("062014", 21, 15, "offlineZen"),
        ("06E010", 65, 25, "voiceCommand"),
    ] {
        let mut d = driver_with_capabilities(resolve(product, "").unwrap(), &[7, bit]);
        assert!(d.update(change(key, 1), 100).frames.is_empty());
        d.update(Event::Received(&encode(0x503, 255, &[1, id, 0])), 110);
        assert_eq!(d.current().value(key), Some(0));
        if key == "offlineZen" {
            d.update(
                Event::Received(&encode(0x204, 255, &[2, 2, 1, 3, 2, 3])),
                115,
            );
        }
        let write = d.update(change(key, 1), 120);
        let write = Stream::default().feed(&write.frames[0]).remove(0);
        assert_eq!((write.cmd, write.data), (0x403, vec![id, 1]));
        let read = d.update(Event::Received(&encode(0x8403, write.seq, &[0])), 130);
        let read = Stream::default().feed(&read.frames[0]).remove(0);
        assert_eq!((read.cmd, read.data), (0x10d, vec![1, id]));
        assert_eq!(d.current().value(key), Some(0));
        d.update(
            Event::Received(&encode(0x810d, read.seq, &[0, 1, id, 1])),
            140,
        );
        assert_eq!(d.current().value(key), Some(1));
        assert_eq!(d.current().result, "confirmed");
    }
}

#[test]
fn offline_zen_does_not_launch_phone_playback_or_leak_to_phone_backed_models() {
    let mut d = driver_with_capabilities(resolve("062014", "").unwrap(), &[7, 21]);
    let refresh = d.update(Event::Received(&encode(0x204, 255, &[0x0a, 1])), 100);
    assert!(d.current().focus_trigger.is_none());
    let read = Stream::default().feed(&refresh.frames[0]).remove(0);
    assert_eq!((read.cmd, read.data), (0x10d, vec![1, 15]));
    d.update(
        Event::Received(&encode(0x204, 255, &[0xf1, 2, 1, 3, 18])),
        110,
    );
    assert!(d.current().focus_trigger.is_none());
    for product in ["067410", "06EC10", "06E010"] {
        let mut d = driver_with_capabilities(resolve(product, "").unwrap(), &[7, 21]);
        d.update(Event::Received(&encode(0x503, 255, &[1, 15, 1])), 100);
        assert_eq!(d.current().value("offlineZen"), None);
    }
}

#[test]
fn focus_gesture_rejects_unknown_events_and_keeps_immediate_stop() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let mut d = driver_with_capabilities(x3.clone(), &[3, 8, 21]);
    for data in [
        &[0x0a][..],
        &[0x0a, 2],
        &[0xf1, 0, 1, 3, 18],
        &[0xf1, 2, 6, 3, 18],
    ] {
        d.update(Event::Received(&encode(0x204, 255, data)), 900);
        assert!(d.current().focus_trigger.is_none());
    }
    d.update(Event::Received(&encode(0x204, 255, &[0x0a, 1])), 1000);
    for at in [1010, 1020] {
        d.update(
            Event::Received(&encode(0x204, 255, &[0xf1, 2, 1, 3, 18])),
            at,
        );
    }
    assert_eq!(d.current().focus_trigger.as_ref().unwrap().seq, 1);
    d.update(Event::Received(&encode(0x204, 255, &[0x0a, 0])), 1030);
    let stop = d.current().focus_trigger.as_ref().unwrap();
    assert_eq!((stop.seq, stop.kind), (2, "stop"));

    let mut other = driver_with_capabilities(x3, &[3, 8]);
    other.update(Event::Received(&encode(0x204, 255, &[0x0a, 1])), 1000);
    assert!(other.current().focus_trigger.is_none());
}

fn golden_driver() -> Oplus {
    driver_with_capabilities(resolve("067410", "OPPO Enco X3").unwrap(), &[7, 19, 30])
}

#[test]
fn golden_cancel_during_another_read_never_sends_the_queued_start() {
    for scan in [false, true] {
        let mut d = golden_driver();
        let first = only_frame(&d.update(Event::Refresh, 30));
        let task = |start| {
            if scan {
                Event::GoldenScan { start, id: 77 }
            } else {
                Event::GoldenTest { start }
            }
        };
        assert!(d.update(task(true), 31).frames.is_empty());
        assert!(d.update(task(false), 32).frames.is_empty());
        let mut frame = first;
        for t in 33..60 {
            assert!(frame.cmd < 0x400);
            let next = d.update(
                Event::Received(&encode(frame.cmd | 0x8000, frame.seq, &[0, 0])),
                t,
            );
            if next.frames.is_empty() {
                break;
            }
            frame = only_frame(&next);
        }
        assert!(d.current().active_task.is_none());
    }
}

#[test]
fn golden_start_failure_never_plays_a_queued_tone() {
    for timeout in [true, false] {
        let mut d = golden_driver();
        let start = only_frame(&d.update(Event::GoldenTest { start: true }, 30));
        d.update(
            Event::GoldenTone {
                side: 1,
                band: 1,
                gain: -30,
            },
            31,
        );
        let mut batch = if timeout {
            d.update(Event::Poll, 1500)
        } else {
            d.update(Event::Received(&encode(0x840d, start.seq, &[8])), 32)
        };
        assert!(!d.current().golden.as_ref().unwrap().testing);
        assert!(d.current().active_task.is_none());
        for t in 1501..1505 {
            if batch.frames.is_empty() {
                break;
            }
            let q = only_frame(&batch);
            assert!(q.data == [4] || q.data == [2, 0]);
            batch = d.update(Event::Received(&encode(q.cmd | 0x8000, q.seq, &[0])), t);
        }
    }
}

#[test]
fn golden_halt_sends_both_stops_even_if_exit_was_already_queued() {
    for cancel in [false, true] {
        let mut d = golden_driver();
        d.update(Event::GoldenTest { start: true }, 30);
        if cancel {
            d.update(Event::GoldenTest { start: false }, 31);
        }
        let halt = d.update(Event::Halt, 32);
        let frames = Stream::default().feed(&halt.frames.concat());
        assert_eq!(frames.len(), 2);
        assert_eq!(frames[0].data, [4]);
        assert_eq!(frames[1].data, [2, 0]);
    }
}

#[test]
fn golden_rejected_write_aborts_before_enabling_and_never_reports_success() {
    let mut d = golden_driver();
    let record = only_frame(&d.update(
        Event::GoldenApply {
            id: 12,
            name: "Demo".into(),
            gains: [[0; 6]; 2],
            ear_scan: vec![3; 168],
        },
        30,
    ));
    assert_ne!(d.current().result, "goldenApplied");
    let next = only_frame(&d.update(Event::Received(&encode(0x840e, record.seq, &[1])), 31));
    assert_eq!(next.cmd, 0x115);
    assert_eq!(d.current().result, "unsupported");
    assert!(d.current().active_task.is_none());
}

#[test]
fn golden_ignores_stale_scan_and_excludes_scan_bytes_from_protocol_log() {
    let mut d = golden_driver();
    let start = only_frame(&d.update(Event::GoldenScan { start: true, id: 7 }, 30));
    d.update(Event::Received(&encode(0x840d, start.seq, &[0])), 31);
    for id in [6, 7] {
        let data = [14, 3, 2, 0, 0xab, 0xcd, 0, 0, 0, id];
        d.update(
            Event::Received(&encode(0x204, 255, &data)),
            32 + u64::from(id),
        );
        assert_eq!(d.current().golden.as_ref().unwrap().scanning, id == 6);
        assert!(d.current().protocol_log.last().unwrap().data.is_empty());
    }
}

fn worn_golden_driver() -> Oplus {
    let mut d = driver_with_capabilities(
        resolve("067410", "OPPO Enco X3").unwrap(),
        &[1, 4, 7, 10, 19, 30],
    );
    d.update(
        Event::Received(&encode(0x204, 255, &[2, 2, 1, 7, 2, 7])),
        50,
    );
    d
}

#[test]
fn golden_scan_auto_checks_stale_wear_and_retries_before_starting() {
    let mut d = worn_golden_driver();
    // Stale wear (>30s): automatically sends 0x109 instead of returning checkWear.
    let read1 = only_frame(&d.update(
        Event::GoldenScan {
            start: true,
            id: 91,
        },
        35_000,
    ));
    assert_eq!(read1.cmd, 0x109);
    assert_eq!(d.current().result, "");
    assert_eq!(d.current().active_task.as_deref(), Some("goldenScan"));
    // Incomplete reply triggers automatic retry #1.
    let read2 = only_frame(&d.update(
        Event::Received(&encode(0x8109, read1.seq, &[0, 1, 1, 7])),
        35_010,
    ));
    assert_eq!(read2.cmd, 0x109);
    // Complete two-bud worn reply automatically starts 0x40d goldenScan without a second tap.
    let start = only_frame(&d.update(
        Event::Received(&encode(0x8109, read2.seq, &[0, 2, 1, 7, 2, 7])),
        35_020,
    ));
    assert_eq!((start.cmd, start.data), (0x40d, vec![4, 1, 0, 0, 0, 91]));
    assert!(d.current().golden.as_ref().unwrap().scanning);
}

#[test]
fn golden_test_wear_check_gives_up_after_retries() {
    let mut d = worn_golden_driver();
    let r1 = only_frame(&d.update(Event::GoldenTest { start: true }, 35_000));
    assert_eq!(r1.cmd, 0x109);
    let r2 = only_frame(&d.update(Event::Received(&encode(0x8109, r1.seq, &[0])), 35_010));
    assert_eq!(r2.cmd, 0x109);
    let r3 = only_frame(&d.update(Event::Received(&encode(0x8109, r2.seq, &[0])), 35_020));
    assert_eq!(r3.cmd, 0x109);
    let done = d.update(Event::Received(&encode(0x8109, r3.seq, &[0])), 35_030);
    assert!(done.frames.is_empty());
    assert_eq!(d.current().result, "checkWear");
    assert!(d.current().active_task.is_none());
}

#[test]
fn fit_and_ring_auto_check_stale_wear_before_starting() {
    let mut d = task_driver("fit");
    let read = only_frame(&d.update(change("fit", 1), 35_000));
    assert_eq!(read.cmd, 0x109);
    let start = only_frame(&d.update(
        Event::Received(&encode(0x8109, read.seq, &[0, 2, 1, 7, 2, 7])),
        35_010,
    ));
    assert_eq!((start.cmd, start.data), (0x405, vec![1]));
    d.update(Event::Received(&encode(0x8405, start.seq, &[0])), 35_020);
    let stop = only_frame(&d.update(change("fit", 0), 35_030));
    d.update(Event::Received(&encode(0x8405, stop.seq, &[0])), 35_040);

    // Ring with stale wear automatically checks wear and fails with "remove" when both are worn.
    let mut r = task_driver("ring");
    let ring_read = only_frame(&r.update(change("ring", 1), 70_000));
    assert_eq!(ring_read.cmd, 0x109);
    let reply = r.update(
        Event::Received(&encode(0x8109, ring_read.seq, &[0, 2, 1, 7, 2, 7])),
        70_010,
    );
    assert!(reply.frames.is_empty());
    assert_eq!(r.current().result, "remove");
}

#[test]
fn catalog_extras_respect_device_boundaries_and_contacts_are_one_shot() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    let clip2 = resolve("06E010", "OPPO Enco Clip2").unwrap();
    let x2 = resolve("063C10", "OPPO Enco X2").unwrap();
    assert_eq!(x3.extras.games.get("com.tencent.ig"), Some(&3));
    assert!(x3.extras.voice_commands.is_empty());
    assert_eq!(x2.extras.voice_commands, [3, 4, 5, 6, 7, 8, 1, 2]);
    assert_eq!(clip2.extras.voice_commands, [1, 2, 3, 4, 5, 6, 9, 10]);
    assert_eq!(
        resolve("062414", "OnePlus Nord Buds 2")
            .unwrap()
            .extras
            .eq_limit,
        Some(2)
    );
    for (profile, expected) in [(x3, true), (clip2, false)] {
        let mut d = driver_with_capabilities(profile.as_ref(), &[7]);
        assert_eq!(
            d.current().voice_command_items,
            profile.extras.voice_commands
        );
        assert_eq!(d.current().game_packages, profile.extras.games);
        for data in [vec![], vec![0], vec![2]] {
            assert!(
                !d.update(Event::Received(&encode(0x514, 1, &data)), 40)
                    .clean_contacts
            );
        }
        assert_eq!(
            d.update(Event::Received(&encode(0x514, 2, &[1])), 41)
                .clean_contacts,
            expected
        );
        assert!(!d.update(Event::Poll, 42).clean_contacts);
    }
}

// Exercise the actual scheduler. Nothing is writable from a capability bit alone.
fn extra_driver(id: &str, bits: &[usize], replies: &[(u16, &[u8])]) -> Oplus {
    let profile = PROFILES.iter().find(|p| p.id == id).unwrap();
    let mut d = driver_with_capabilities(profile, bits);
    let mut batch = d.update(Event::Refresh, 50);
    for t in 51..90 {
        if batch.frames.is_empty() {
            break;
        }
        let packet = only_frame(&batch);
        let body = replies
            .iter()
            .find(|(cmd, _)| *cmd == packet.cmd)
            .map_or(&[1u8][..], |(_, body)| *body);
        batch = d.update(
            Event::Received(&encode(packet.cmd | 0x8000, packet.seq, body)),
            t,
        );
    }
    d
}

fn extra_write(
    d: &mut Oplus,
    key: &str,
    value: i32,
    cmd: u16,
    data: &[u8],
    query: u16,
    reply: &[u8],
) {
    let w = only_frame(&d.update(change(key, value), 100));
    assert_eq!((w.cmd, w.data.as_slice()), (cmd, data));
    let r = only_frame(&d.update(Event::Received(&encode(cmd | 0x8000, w.seq, &[0])), 101));
    assert_eq!(r.cmd, query);
    d.update(Event::Received(&encode(query | 0x8000, r.seq, reply)), 102);
    assert_eq!(d.current().value(key), Some(value));
    assert_eq!(d.current().result, "confirmed");
}

#[test]
fn extra_audio_controls_require_valid_options_and_readback() {
    let mut clip = extra_driver("06B810", &[61], &[(0x133, &[0, 2, 3])]);
    assert_eq!(clip.current().tap_default, Some(3));
    assert!(clip.update(change("tapLevel", 6), 95).frames.is_empty());
    extra_write(&mut clip, "tapLevel", 4, 0x42d, &[4], 0x133, &[0, 4, 3]);
    let clip2 = extra_driver("06E010", &[61], &[(0x133, &[0, 2, 3])]);
    assert_eq!(clip2.current().value("tapLevel"), None);
    let mut head = extra_driver("06EC10", &[66], &[(0x134, &[0, 0])]);
    extra_write(&mut head, "headAction", 1, 0x431, &[1], 0x134, &[0, 1]);
    let mut dialog = extra_driver("067410", &[36], &[(0x11d, &[0, 10])]);
    assert!(dialog
        .update(change("dialogDelay", 1), 95)
        .frames
        .is_empty());
    extra_write(&mut dialog, "dialogDelay", 0, 0x414, &[0], 0x11d, &[0, 0]);
    let mut prompt = extra_driver("06C410", &[57], &[(0x130, &[0, 6])]);
    assert!(prompt.current().prompt_volume_percent);
    assert!(prompt.update(change("prompt", 1), 95).frames.is_empty());
    extra_write(&mut prompt, "prompt", 2, 0x427, &[2], 0x130, &[0, 2]);
}

#[test]
fn earbud_codec_intersects_supported_list_and_keeps_hires_for_ldac() {
    let replies: &[(u16, &[u8])] = &[
        (0x114, &[0, 2]),
        (0x123, &[0, 0xc7, 0]),
        (0x10d, &[0, 1, 24, 1]),
    ];
    let mut x2 = extra_driver("063C10", &[7, 17, 37], replies);
    assert_eq!(x2.current().controls["earbudCodec"].options, [8, 3, 2, 1]);
    assert!(x2.update(change("earbudCodec", 7), 95).frames.is_empty());
    extra_write(&mut x2, "earbudCodec", 3, 0x41a, &[3, 1, 0], 0x114, &[0, 3]);
    let x3 = extra_driver("067410", &[7, 17, 37], replies);
    assert_eq!(x3.current().value("earbudCodec"), None);
}

#[test]
fn tone_theme_only_restores_an_advertised_default() {
    let mut d = extra_driver(
        "067410",
        &[33],
        &[(
            0x121,
            &[
                0, 2, 1, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 9, 0, 0, 0, 1, 5, 6, 7, 8, 1, 3, b'S', b'k',
                b'y',
            ],
        )],
    );
    assert_eq!(d.current().tone_name.as_deref(), Some("Sky"));
    assert!(d.update(change("toneTheme", 8), 90).frames.is_empty());
    extra_write(
        &mut d,
        "toneTheme",
        1,
        0x417,
        &[1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, b'1'],
        0x121,
        &[0, 1, 1, 0, 0, 0, 1, 0, 0, 0, 0, 1],
    );
    assert!(d.current().controls["toneTheme"].options.is_empty());
}

mod tone_transfer {
    use super::*;

    const DEFAULT: &[u8] = &[0, 1, 1, 0, 0, 0, 1, 0, 0, 0, 0, 1];

    fn image() -> Vec<u8> {
        let mut b = vec![0; 208];
        b[..5].copy_from_slice(b"OPKG\x01");
        for (pos, value) in [
            (5, 55u32),
            (9, 3),
            (42, 1698),
            (47, 0x067410),
            (54, 1),
            (64, 140),
            (68, 13),
            (128, 1536),
            (132, 1500),
            (168, 208),
        ] {
            b[pos..pos + 4].copy_from_slice(&value.to_le_bytes());
        }
        b[69..93].copy_from_slice(b"enco_personal_prompt.bin");
        b.resize(1744, b'A');
        b
    }

    fn driver() -> Oplus {
        extra_driver("067410", &[33], &[(0x121, DEFAULT), (0x10b, &[0, 3])])
    }

    fn install(package: &[u8]) -> Event<'_> {
        Event::InstallTone {
            product: "067410".into(),
            color: 3,
            id: 12,
            title: "耳机".into(),
            legacy_sync: [0; 4],
            package,
        }
    }

    fn reply(d: &mut Oplus, prev: &Batch, cmd: u16, data: &[u8], now: u64) -> Batch {
        let mut packets = Stream::default().feed(&prev.frames.concat());
        assert_eq!(packets.len(), 1);
        let p = packets.remove(0);
        assert_eq!(p.cmd, cmd);
        d.update(Event::Received(&encode(p.cmd | 0x8000, p.seq, data)), now)
    }

    fn sync(d: &mut Oplus) -> Batch {
        let inspect = d.update(install(&image()), 100);
        let prepare = reply(d, &inspect, 0x121, DEFAULT, 101);
        let request = reply(d, &prepare, 0x30a, &[0], 102);
        assert_eq!(only_frame(&request).data, [0, 0, 0, 0, 4, 1]);
        request
    }

    #[test]
    fn transfer_respects_block_ack_delay_packet_limit_and_current_theme_readback() {
        let mut d = driver();
        let request = sync(&mut d);
        let start = reply(
            &mut d,
            &request,
            0x300,
            &[0, 4, 0, 1, 0, 4, 0, 0, 0, 4, 0, 0, 0, 0],
            103,
        );
        assert_eq!(only_frame(&start).data.len(), 142);
        let data = reply(&mut d, &start, 0x301, &[0, 4, 0, 0, 0, 0, 0], 104);
        assert_eq!(data.frames.len(), 2);
        assert!(data.frames.iter().all(|f| f.len() <= 660));
        let p = Stream::default().feed(&data.frames.concat()).remove(0);
        assert_eq!(&p.data[..4], &[0; 4]);
        assert_eq!(&p.data[4..], &[b'A'; 1024]);
        let stale = d.update(Event::Received(&encode(0x8302, p.seq + 1, &[0, 0, 0])), 105);
        assert!(stale.frames.is_empty());
        let delay = reply(&mut d, &data, 0x302, &[0, 10, 0], 106);
        assert!(delay.frames.is_empty());
        assert_eq!(delay.wake_ms, Some(10));
        assert!(d.update(Event::Refresh, 108).frames.is_empty());
        let first_crc = d.update(Event::Poll, 116);
        assert_eq!(
            only_frame(&first_crc).data,
            [0, 0, 0, 0, 0x1a, 0xfb, 0x37, 0xb7]
        );
        let last = reply(&mut d, &first_crc, 0x303, &[0], 117);
        assert_eq!(&only_frame(&last).data[..4], &[0, 4, 0, 0]);
        assert_eq!(&only_frame(&last).data[4..], &[b'A'; 512]);
        let crc = reply(&mut d, &last, 0x302, &[0, 0, 0], 118);
        assert_eq!(only_frame(&crc).data, [0, 4, 0, 0, 0xf4, 0x1f, 0x12, 0x66]);
        let check = reply(&mut d, &crc, 0x303, &[0], 119);
        let retry = reply(&mut d, &check, 0x304, &[2, 20, 0], 120);
        assert!(retry.frames.is_empty());
        assert_eq!(retry.wake_ms, Some(20));
        let check = d.update(Event::Poll, 140);
        let commit = reply(&mut d, &check, 0x304, &[0, 0, 0], 141);
        let select = reply(&mut d, &commit, 0x306, &[0], 142);
        let mut expected = vec![12, 0, 0, 0, 0xd0, 6, 0, 0, 4, 0x43, 0xe3, 0x71];
        expected.extend("耳机".as_bytes());
        assert_eq!(only_frame(&select).data, expected);
        let verify = reply(&mut d, &select, 0x417, &[0], 143);
        assert_eq!(d.state.value("toneTheme"), Some(1));
        assert_eq!(d.state.tone_install.as_ref().unwrap().status, "writing");
        reply(
            &mut d,
            &verify,
            0x121,
            &[
                0, 1, 12, 0, 0, 0, 1, 4, 0x43, 0xe3, 0x71, 1, 3, b'C', b'a', b't',
            ],
            144,
        );
        assert_eq!(d.state.tone_name.as_deref(), Some("Cat"));
        assert_eq!(d.state.value("toneTheme"), Some(12));
        assert_eq!(d.state.tone_install.as_ref().unwrap().status, "confirmed");
    }

    #[test]
    fn already_stored_exact_crc_skips_transfer_but_not_verification() {
        let mut d = driver();
        let inspect = d.update(install(&image()), 100);
        let select = reply(
            &mut d,
            &inspect,
            0x121,
            &[
                0, 2, 1, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 12, 0, 0, 0, 1, 4, 0x43, 0xe3, 0x71, 0,
            ],
            101,
        );
        let verify = reply(&mut d, &select, 0x417, &[0], 102);
        reply(&mut d, &verify, 0x121, DEFAULT, 103);
        assert_eq!(d.state.tone_install.unwrap().status, "unconfirmed");
    }

    #[test]
    fn wrong_color_or_foreign_package_cannot_issue_a_write() {
        let mut d = driver();
        d.state.color = Some(2);
        assert!(d.update(install(&image()), 100).frames.is_empty());
        d.state.color = Some(3);
        let mut package = image();
        package[48] = 0xe0;
        assert!(d.update(install(&package), 102).frames.is_empty());
        assert_eq!(d.state.tone_install.unwrap().status, "package");
    }

    #[test]
    fn interrupted_or_declined_transfers_never_select_an_unverified_tone() {
        for path in 0..4 {
            let mut d = driver();
            let request = sync(&mut d);
            let end = match path {
                0 => reply(
                    &mut d,
                    &request,
                    0x300,
                    &[0, 4, 0, 1, 0, 4, 0, 0, 0, 0, 0, 0, 0, 0],
                    103,
                ),
                1 => d.update(Event::Poll, 5102),
                2 => d.update(Event::Halt, 103),
                _ => d.update(Event::Received(&encode(0x308, 90, &[10])), 103),
            };
            let cmds = Stream::default()
                .feed(&end.frames.concat())
                .into_iter()
                .map(|p| p.cmd)
                .collect::<Vec<_>>();
            assert_eq!(
                cmds,
                if path == 3 {
                    vec![0x8308, 0x307]
                } else {
                    vec![0x307]
                }
            );
            assert_eq!(d.state.value("toneTheme"), Some(1));
            assert_ne!(d.state.tone_install.unwrap().status, "writing");
        }
    }
}

#[test]
fn game_sound_types_follow_whitelist_and_write_0x423() {
    let x3 = resolve("067410", "OPPO Enco X3").unwrap();
    assert_eq!(x3.game_sound_types, vec![0, 3]);
    let mut d = driver_with_capabilities(x3, &[7, 49]);
    let reads = d.update(Event::Refresh, 50);
    // Walk through refresh queries until 0x12b is issued.
    let mut frames = reads.frames;
    let mut saw_12b = false;
    let mut now = 60u64;
    while let Some(frame) = frames.first() {
        let pkt = Stream::default().feed(frame).remove(0);
        let reply = match pkt.cmd {
            0x106 => vec![0, 2, 1, 80, 2, 80],
            0x10b => vec![0, 2],
            0x10d => vec![0, 3, 6, 0, 39, 0, 40, 0],
            0x12b => {
                saw_12b = true;
                // Buds report [0, 1, 3]; X3 whitelist only allows [0, 3].
                vec![0, 0, 3, 0, 1, 3]
            }
            _ => vec![0],
        };
        frames = d
            .update(
                Event::Received(&encode(pkt.cmd | 0x8000, pkt.seq, &reply)),
                now,
            )
            .frames;
        now += 10;
    }
    assert!(saw_12b);
    let ctrl = d
        .current()
        .controls
        .get("gameSound")
        .expect("gameSound control");
    assert_eq!(ctrl.value, 0);
    assert_eq!(ctrl.options, vec![0, 3]);

    // Writing type 3 sends 0x423 <03 01> and reads back 0x12b.
    let write = only_frame(&d.update(change("gameSound", 3), now));
    assert_eq!((write.cmd, write.data), (0x423, vec![3, 1]));
    let verify = only_frame(&d.update(Event::Received(&encode(0x8423, write.seq, &[0])), now + 10));
    assert_eq!(verify.cmd, 0x12b);
    d.update(
        Event::Received(&encode(0x812b, verify.seq, &[0, 3, 2, 0, 3])),
        now + 20,
    );
    assert_eq!(d.current().value("gameSound"), Some(3));
    assert_eq!(d.current().result, "confirmed");
}

#[test]
fn golden_wear_check_reserves_task_until_cancelled() {
    let mut d = worn_golden_driver();
    d.state.controls.insert(
        "fit".into(),
        Control {
            options: vec![0, 1],
            ..Default::default()
        },
    );
    let read = only_frame(&d.update(
        Event::GoldenScan {
            start: true,
            id: 17,
        },
        35_000,
    ));
    assert_eq!(read.cmd, 0x109);
    d.update(change("fit", 1), 35_001);
    assert_eq!(d.current().result, "taskActive");
    d.update(
        Event::GoldenScan {
            start: false,
            id: 18,
        },
        35_002,
    );
    assert_eq!(d.current().active_task.as_deref(), Some("goldenScan"));
    d.update(
        Event::GoldenScan {
            start: false,
            id: 17,
        },
        35_003,
    );
    let late = d.update(
        Event::Received(&encode(0x8109, read.seq, &[0, 2, 1, 7, 2, 7])),
        35_004,
    );
    assert!(late.frames.is_empty());
    assert!(d.current().active_task.is_none());
}

#[test]
fn finder_never_bypasses_wear_checks_when_only_pushes_are_available() {
    let mut d = driver_with_capabilities(resolve("067410", "OPPO Enco X3").unwrap(), &[5, 7]);
    d.update(
        Event::Received(&encode(0x204, 255, &[2, 2, 1, 7, 2, 7])),
        50,
    );
    assert!(d.current().controls.contains_key("ring"));
    assert!(d.update(change("ring", 1), 51).frames.is_empty());
    assert_eq!(d.current().result, "remove");
    d.update(
        Event::Received(&encode(0x204, 255, &[2, 2, 1, 5, 2, 5])),
        60,
    );
    assert!(d.update(change("ring", 1), 35_000).frames.is_empty());
    assert_eq!(d.current().result, "checkWear");
}

#[test]
fn game_sound_reports_current_type_without_making_unknown_types_writable() {
    let mut d = driver_with_capabilities(resolve("067410", "OPPO Enco X3").unwrap(), &[7, 49]);
    let mut frames = d.update(Event::Refresh, 50).frames;
    for now in 51..80 {
        let pkt = Stream::default().feed(&frames[0]).remove(0);
        let reply = if pkt.cmd == 0x12b {
            vec![0, 1, 3, 0, 1, 3]
        } else {
            vec![0]
        };
        frames = d
            .update(
                Event::Received(&encode(pkt.cmd | 0x8000, pkt.seq, &reply)),
                now,
            )
            .frames;
        if pkt.cmd == 0x12b {
            break;
        }
    }
    let ctrl = &d.current().controls["gameSound"];
    assert_eq!(ctrl.value, 1);
    assert_eq!(ctrl.options, vec![0, 3]);
    d.update(change("gameSound", 1), 90);
    assert_eq!(d.current().result, "unsupported");
}
