use super::*;

fn headset(product: &str) -> Oplus {
    let mut d = Oplus::new("Test buds");
    d.profile = catalog::resolve(product, "Test buds");
    d.state.product = product.to_owned();
    d.state.verified = true;
    d.state.ready = true;
    d.bitmap = vec![8, 1]; // gesture and ANC capabilities
    d.normal_reads.clear();
    d
}

fn configure(d: &mut Oplus, flags: &[&str]) {
    d.configure(Probe {
        enabled: flags.iter().map(|s| (*s).to_owned()).collect(),
    });
}

fn change(key: &str, value: i32) -> Event<'static> {
    Event::Change(Change {
        key: key.into(),
        value,
        ..Default::default()
    })
}

fn frame(b: Batch) -> Packet {
    assert_eq!(b.frames.len(), 1);
    wire::Stream::default().feed(&b.frames[0]).remove(0)
}

fn reply(d: &mut Oplus, request: &Packet, data: &[u8], at: u64) -> Batch {
    d.update(
        Event::Received(&wire::encode(request.cmd | 0x8000, request.seq, data)),
        at,
    )
}

#[test]
fn firmware_read_updates_a_gesture_table_received_before_the_version() {
    let mut d = headset("063410");
    assert!(d.gestures(&[1, 1, 1, 1, 1]));
    assert!(!d.state.controls.contains_key("gesture.1.1.1"));
    assert!(d.apply(0x105, b"\x011,2,120", 10));
    assert!(d.state.controls["gesture.1.1.1"].options.contains(&1));
}

#[test]
fn catalog_covers_the_supported_products_and_no_preview_only_rows() {
    let supported: Vec<&catalog::Profile> =
        catalog::PROFILES.iter().filter(|p| !p.realme()).collect();
    assert_eq!(supported.len(), 92);
    assert_eq!(
        supported
            .iter()
            .filter_map(|p| p.gestures.as_ref().map(Rules::from_spec))
            .filter(|r| r.masks.keys().any(|k| k.0 == MAIN))
            .count(),
        84
    );
    assert_eq!(
        supported
            .iter()
            .filter_map(|p| p.gestures.as_ref().map(Rules::from_spec))
            .filter(|r| r.masks.keys().any(|k| k.0 == CALL))
            .count(),
        51
    );
    for p in supported {
        let id = p.id.as_str();
        let mut d = headset(id);
        configure(&mut d, &["gestures", "hiddenGestures"]);
        assert!(d.state.controls.is_empty());
        if d.has_cycle() {
            let kind = d.cycle_read(false).data[1];
            let bits = d.cycle_bits(0);
            assert!(bits.len() >= 2, "{id}");
            let all = bits.iter().fold(0, |mask, (_, slot)| mask | slot);
            assert!(d.apply_cycle(kind, all), "{id}");
            let cycle = &d.state.controls["cycle"];
            assert!(cycle.options.contains(&cycle.value), "{id}");
            assert_eq!(d.cycle_wire_mask(false, cycle.value), Some(all), "{id}");
        }
    }
}

#[test]
fn x3_intersects_each_menu_and_uses_a_single_hold_selector() {
    let mut d = headset("067410");
    assert!(d.gestures(&[
        7, 1, 1, 1, 1, 2, 1, 1, 42, 1, 1, 4, 8, 1, 1, 5, 7, 1, 1, 6, 13, 4, 6, 1, 29, 4, 6, 2, 28
    ]));
    assert_eq!(d.state.controls["gesture.1.1.1"].options, [0, 1]);
    assert_eq!(d.state.controls["gesture.2.1.1"].value, 42);
    assert_eq!(d.state.controls["gesture.2.1.1"].options, [0, 1]);
    assert_eq!(d.state.controls["gesture.1.1.5"].options, [0, 7, 10]);
    assert_eq!(d.state.controls["gesture.4.6.1"].options, [0, 29]);
    assert_eq!(d.state.controls["gesture.4.6.2"].options, [0, 28]);
    assert_eq!(d.state.value("gesture.1.1.2"), None);
    assert_eq!(d.state.value("gesture.1.1.6"), None);
    assert_eq!(d.state.value("gesture.1.1.4"), Some(8));
    assert!(d.apply_cycle(1, 7));
    assert_eq!(d.state.value("gesture.1.1.4"), None);
    assert_eq!(d.state.controls["cycle"].options, [1, 2, 3, 4, 5, 6, 7]);
    assert!(!d.apply_cycle(1, 0x21));
    assert_eq!(d.state.value("cycle"), Some(7));
    assert!(d.submit_change(
        Change {
            key: "gesture.1.1.1".into(),
            value: 42,
            ..Default::default()
        },
        1
    ));
    assert_eq!(d.state.result, "unsupported");
    assert_eq!(d.state.gesture_result_id, 0);
}

#[test]
fn hidden_rows_and_extra_actions_are_independent_and_revoke_writes_immediately() {
    let mut d = headset("067410");
    let hidden = "gesture.1.1.6";
    assert!(d.gestures(&[2, 1, 1, 6, 0, 1, 1, 1, 1]));
    configure(&mut d, &["gestures"]);
    assert!(d.state.value(hidden).is_none());
    assert!(d.state.controls["gesture.1.1.1"].options.contains(&13));
    configure(&mut d, &["hiddenGestures"]);
    assert!(d.state.controls[hidden].experimental);
    assert!(d.state.controls[hidden].options.is_empty());
    assert_eq!(d.state.controls["gesture.1.1.1"].options, [0, 1]);
    assert!(d.update(change(hidden, 13), 1).frames.is_empty());
    configure(&mut d, &["hiddenGestures", "gestures"]);
    assert!(d.state.controls[hidden].options.contains(&13));
    configure(&mut d, &[]);
    assert!(d.update(change(hidden, 13), 2).frames.is_empty());
    assert_eq!(d.state.result, "unsupported");
    assert!(d.state.value(hidden).is_none());
}

#[test]
fn long_hold_can_be_real_or_call_only() {
    let mut x = headset("061410");
    assert!(x.gestures(&[1, 2, 1, 6, 13]));
    assert_eq!(x.state.controls["gesture.2.1.6"].options, [0, 13]);
    let mut buds = headset("065414");
    assert!(buds.gestures(&[2, 2, 1, 6, 13, 4, 6, 6, 28]));
    assert_eq!(buds.state.value("gesture.2.1.6"), None);
    assert_eq!(buds.state.controls["gesture.4.6.6"].options, [0, 28]);
    let mut older = headset("062414");
    assert!(older.gestures(&[1, 4, 6, 6, 28]));
    configure(&mut older, &["gestures"]);
    assert!(older.state.controls["gesture.4.6.6"].options.is_empty());
}

#[test]
fn no_menu_or_legacy_byte_layout_is_read_only() {
    for id in ["050010", "060414", "051014"] {
        let mut d = headset(id);
        configure(&mut d, &["gestures", "hiddenGestures"]);
        assert!(d.gestures(&[1, 1, 1, 2, 5]));
        let row = &d.state.controls["gesture.1.1.2"];
        assert!(row.options.is_empty());
        assert_eq!(row.old_tracks, id == "060414");
        assert!(!d.can_edit_gestures());
        assert!(d.update(change("gesture.1.1.2", 0), 1).frames.is_empty());
        assert_eq!(d.state.result, "unsupported");
    }
}

#[test]
fn writes_preserve_unrecognized_bytes_and_confirm_the_exact_raw_slot() {
    let mut d = headset("067410");
    let table = [4, 4, 6, 1, 29, 1, 1, 6, 0, 2, 1, 6, 11, 91, 88, 99, 200];
    assert!(d.gestures(&table));
    for bad in [&[][..], &[0], &[1, 1, 1, 2], &[2, 1, 1, 2, 5, 1, 1, 2, 6]] {
        assert!(!d.gestures(bad));
    }
    configure(&mut d, &["hiddenGestures", "gestures"]);
    let write = frame(d.update(change("gesture.1.1.6", 13), 10));
    let mut expected = table;
    expected[8] = 13;
    assert_eq!(write.cmd, 0x401);
    assert_eq!(write.data, expected);
    configure(&mut d, &[]);
    let read = frame(reply(&mut d, &write, &[0], 11));
    assert_eq!(read.cmd, 0x108);
    assert_eq!(d.state.gesture_result_id, 0);
    reply(&mut d, &read, &[&[0][..], &expected].concat(), 12);
    assert_eq!(d.state.result, "confirmed");
    assert_eq!(d.state.gesture_result_id, 1);
    assert!(d.state.value("gesture.1.1.6").is_none());
}

#[test]
fn only_valid_readback_confirms_gesture_writes() {
    for (ack, data, result) in [
        (2, None, "rejected"),
        (0, None, "timeout"),
        (0, Some(&[1][..]), "unverified"),
        (0, Some(&[0, 0][..]), "unverified"),
        (0, Some(&[0, 1, 1, 1, 2, 0][..]), "mismatch"),
        (0, Some(&[0, 1, 1, 1, 2, 5][..]), "confirmed"),
    ] {
        let mut d = headset("067410");
        assert!(d.gestures(&[1, 1, 1, 2, 1]));
        let write = frame(d.update(change("gesture.1.1.2", 5), 1));
        let response = reply(&mut d, &write, &[ack], 2);
        if ack == 0 {
            let read = frame(response);
            assert_eq!(d.state.gesture_result_id, 0);
            if let Some(body) = data {
                reply(&mut d, &read, body, 3);
            } else {
                d.update(Event::Poll, 3003);
            }
        }
        assert_eq!(d.state.result, result);
        assert_eq!(d.state.gesture_result_id, 1);
        if result == "mismatch" {
            assert_eq!(d.state.value("gesture.1.1.2"), Some(0));
        }
    }
}

#[test]
fn per_ear_holds_use_separate_queries_and_variable_width_cycle_masks() {
    let mut d = headset("06EC10");
    let holds: Vec<_> = d
        .reads()
        .into_iter()
        .filter(|q| q.cmd == 0x10c)
        .map(|q| q.data)
        .collect();
    assert_eq!(holds, [vec![1, 1], vec![2, 3], vec![2, 4]]);
    assert!(!d.apply_cycle(1, 7));
    assert!(d.apply_cycle(3, 7) && d.apply_cycle(4, 6));
    assert!(d.gestures(&[2, 1, 1, 4, 3, 2, 1, 4, 8]));
    assert_eq!(d.state.controls["gesture.1.1.4"].options, [0, 3, 8, 17]);
    assert!(d.state.value("cycle").is_none());
    assert!(d.state.controls["cycleRight"].per_ear);
    assert!(!d.state.controls["cycleRight"].options.contains(&1));
    let write = frame(d.update(change("cycleRight", 2054), 10));
    assert_eq!(write.cmd, 0x404);
    assert_eq!(write.data, [2, 4, 6, 8]);
    let read = frame(reply(&mut d, &write, &[0], 11));
    assert_eq!(read.data, [2, 4]);
    reply(&mut d, &read, &[0, 2, 4, 6, 8], 12);
    assert_eq!(d.state.result, "confirmed");
    assert_eq!(d.state.value("cycleRight"), Some(2054));
    assert!(d.gestures(&[2, 1, 1, 4, 8, 2, 1, 4, 8]));
    assert_eq!(d.state.value("cycle"), Some(7));
}

#[test]
fn adaptive_cycle_discovery_uses_the_same_mask_as_the_settings() {
    for (id, status) in [("065414", "ok"), ("067410", "unknown")] {
        let mut d = headset(id);
        let request = frame(d.update(Event::Discover(vec!["cycleRight".into()]), 1));
        assert_eq!(request.data, [2, 2]);
        reply(&mut d, &request, &[0, 2, 2, 7, 8], 2);
        assert_eq!(d.state.discovery.as_ref().unwrap().items[0].status, status);
        assert!(d.state.value("cycleRight").is_none());
        configure(&mut d, &["cycleRight"]);
        assert_eq!(d.apply_cycle(2, 2055), status == "ok");
    }
}

#[test]
fn declared_hold_volume_switch_is_queried_once_and_requires_a_reply() {
    for id in ["065C14", "06B810"] {
        let mut d = headset(id);
        d.bitmap[0] |= 1 << 7;
        let reads = d.reads();
        let switches = reads.iter().find(|q| q.cmd == 0x10d).unwrap();
        assert_eq!(switches.data[0] as usize, switches.data.len() - 1);
        assert_eq!(switches.data[1..].iter().filter(|&&x| x == 53).count(), 1);
        assert_eq!(d.state.value("holdVolume"), None);
        assert!(!d
            .extension_reads(|_| true)
            .iter()
            .any(|(k, _, _, _)| *k == "holdVolume"));
        assert!(d.apply(0x10d, &[1, 53, 1], 10));
        assert_eq!(d.state.value("holdVolume"), Some(1));
    }
}

#[test]
fn cycle_options_follow_slot_order_and_minimum_for_each_family() {
    let mut buds = headset("065414");
    assert!(buds.apply_cycle(1, 7));
    assert!(buds.state.controls["cycle"].options.contains(&2048));
    let mut nord = headset("062414");
    assert!(nord.apply_cycle(1, 5));
    assert_eq!(nord.state.value("cycle"), Some(6));
    assert_eq!(nord.cycle_wire_mask(false, 3), Some(3));
    assert_eq!(nord.cycle_wire_mask(false, 5), Some(6));
    assert!(!nord.state.controls["cycle"].options.contains(&1));
    let mut pro = headset("060C14");
    assert!(pro.apply_cycle(1, 9));
    assert_eq!(pro.state.value("cycle"), Some(3));
    assert_eq!(pro.cycle_wire_mask(false, 6), Some(10));
}

#[test]
fn system_focus_requires_a_real_editable_triple_press_and_zen_capability() {
    for id in ["067410", "064014", "06EC10", "067814"] {
        let mut d = headset(id);
        assert!(d.gestures(&[1, 1, 1, 3, 5]));
        assert!(!d.state.controls["gesture.1.1.3"].options.contains(&18));
        d.bitmap.push(1 << 5); // Bit 21
        assert!(d.gestures(&[2, 1, 1, 3, 5, 2, 1, 2, 3]));
        assert!(d.state.controls["gesture.1.1.3"].options.contains(&18));
        assert!(!d.state.controls["gesture.2.1.2"].options.contains(&18));
        assert!(!d.state.controls.contains_key("gesture.2.1.3"));
        d.bitmap[0] = 0;
        d.sync_gestures();
        assert!(d.state.controls["gesture.1.1.3"].options.is_empty());
    }
    // A white-noise entry (Clip2) or an older Zen mode (Buds Pro 2)
    // without a corresponding menu item must not grant a new write.
    for id in ["06E010", "062014"] {
        let mut d = headset(id);
        d.bitmap.push(1 << 5);
        assert!(d.gestures(&[1, 1, 1, 3, 5]));
        assert!(!d.state.controls["gesture.1.1.3"].options.contains(&18));
        configure(&mut d, &["phoneLinkGestures"]);
        assert!(d.state.controls["gesture.1.1.3"].options.contains(&18));
    }
}

#[test]
fn all_phone_focus_models_round_trip_the_binding_and_emit_one_playback_trigger() {
    for id in ["067410", "064014", "06EC10", "067814"] {
        let mut d = headset(id);
        d.bitmap.push(1 << 5);
        let mut table = [2, 1, 1, 2, 3, 2, 1, 3, 6];
        assert!(d.gestures(&table));
        let write = frame(d.update(change("gesture.2.1.3", 18), 10));
        table[8] = 18;
        assert_eq!(write.cmd, 0x401);
        assert_eq!(write.data, table);
        let read = frame(reply(&mut d, &write, &[0], 11));
        assert_eq!(read.cmd, 0x108);
        reply(&mut d, &read, &[&[0][..], &table].concat(), 12);
        assert_eq!(d.state.result, "confirmed");
        assert_eq!(d.state.value("gesture.2.1.3"), Some(18));

        let gesture = wire::encode(0x204, 255, &[0xf1, 2, 1, 3, 18]);
        let event = d.update(Event::Received(&gesture), 100);
        let trigger = event.snapshot.unwrap().focus_trigger.unwrap();
        assert_eq!(trigger.kind, "toggle");
        assert_eq!((trigger.side, trigger.action), (2, 3));
        let duplicate = wire::encode(0x204, 255, &[0x0a, 1]);
        d.update(Event::Received(&duplicate), 110);
        assert_eq!(d.state.focus_trigger.as_ref(), Some(&trigger));
    }
}

#[test]
fn system_focus_writes_without_unlocking_summary_or_translation() {
    // Enco X3 firmware declares Bit 21 (Focus), Bit 55 (AI Summary) and Bit 58 (AI Translate).
    let mut x3 = headset("067410");
    x3.bitmap = vec![0; 8];
    for bit in [3, 8, 21, 55, 58] {
        x3.bitmap[bit / 8] |= 1 << (bit % 8);
    }
    let table = [3, 1, 1, 3, 5, 2, 1, 3, 6, 4, 6, 3, 0];
    assert!(x3.gestures(&table));
    assert_eq!(
        x3.state.raw_gestures,
        vec![[1, 1, 3, 5], [2, 1, 3, 6], [4, 6, 3, 0]]
    );
    assert!(x3.state.controls["gesture.1.1.3"].options.contains(&18));
    assert!(!x3.state.controls["gesture.1.1.3"].options.contains(&26));
    assert!(!x3.state.controls["gesture.1.1.3"].options.contains(&27));
    assert!(x3.state.controls["gesture.4.6.3"].options.is_empty());

    // Write Focus (18) and confirm via 0x108 readback.
    let write = frame(x3.update(change("gesture.1.1.3", 18), 10));
    assert_eq!(write.cmd, 0x401);
    let mut updated = table;
    updated[4] = 18;
    assert_eq!(write.data, updated);
    let read = frame(reply(&mut x3, &write, &[0], 11));
    assert_eq!(read.cmd, 0x108);
    reply(&mut x3, &read, &[&[0][..], &updated].concat(), 12);
    assert_eq!(x3.state.result, "confirmed");
    assert_eq!(x3.state.value("gesture.1.1.3"), Some(18));
    assert_eq!(x3.state.raw_gestures[0], [1, 1, 3, 18]);

    configure(&mut x3, &["phoneLinkGestures"]);
    assert!(x3.state.controls["gesture.1.1.3"].options.contains(&18));
    assert!(x3.state.controls["gesture.1.1.3"].options.contains(&26));
    assert!(x3.state.controls["gesture.1.1.3"].options.contains(&27));
    assert_eq!(x3.state.controls["gesture.4.6.3"].options, [0, 25]);

    // Write Call AI Summary (25) and confirm via 0x108 readback.
    let write = frame(x3.update(change("gesture.4.6.3", 25), 20));
    updated[12] = 25;
    assert_eq!(write.data, updated);
    let read = frame(reply(&mut x3, &write, &[0], 21));
    reply(&mut x3, &read, &[&[0][..], &updated].concat(), 22);
    assert_eq!(x3.state.result, "confirmed");
    assert_eq!(x3.state.value("gesture.4.6.3"), Some(25));

    // Disabling revokes experimental writes immediately.
    configure(&mut x3, &[]);
    assert!(x3.state.controls["gesture.1.1.3"].options.contains(&18));
    assert!(x3.update(change("gesture.1.1.3", 26), 30).frames.is_empty());
    assert_eq!(x3.state.result, "unsupported");
    assert!(x3.state.controls["gesture.4.6.3"].options.is_empty());

    // Enco Clip2 firmware declares Bit 55 and Bit 58, but not Bit 21 (Focus).
    let mut clip = headset("06E010");
    clip.bitmap = vec![0; 8];
    for bit in [3, 55, 58] {
        clip.bitmap[bit / 8] |= 1 << (bit % 8);
    }
    assert!(clip.gestures(&[2, 1, 1, 3, 5, 4, 6, 3, 0]));
    configure(&mut clip, &["phoneLinkGestures"]);
    assert!(!clip.state.controls["gesture.1.1.3"].options.contains(&18));
    assert!(clip.state.controls["gesture.1.1.3"].options.contains(&26));
    assert_eq!(clip.state.controls["gesture.4.6.3"].options, [0, 25]);
}
