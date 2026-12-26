use super::*;

fn previously_supported() -> Oplus {
    let mut d = Oplus::new("OPPO Enco Future");
    d.profile = catalog::resolve("067410", "OPPO Enco X3");
    d.bitmap = vec![0xff; 9];
    d.state.product = "06FE10".into();
    d.state.model = "OPPO Enco Future".into();
    d.state.verified = true;
    d.state.ready = true;
    d.state.controls_ready = true;
    d.state.initial_reads_complete = true;
    d.normal_reads.clear();
    d
}

#[test]
fn reset_retracts_cloud_only_device_controls_and_verification() {
    let mut d = previously_supported();
    d.state.control("spatial", 1, vec![0, 1, 2]);
    d.state.control("wear", 1, vec![0, 1]);
    d.state.control("anc", 5, vec![1, 2, 5]);
    d.state.bands = vec![100, 200];
    d.state.posture = Some(PostureState::default());
    d.state.hearing = Some([[0; 6]; 2]);
    d.keys = vec![[1, 1, 1, 1]];
    d.cycles = [Some(7), Some(7)];

    d.update(Event::ReloadWhitelist, 10);

    assert!(!d.current().verified);
    assert!(!d.current().controls_ready);
    assert!(!d.current().initial_reads_complete);
    assert!(d.current().controls.is_empty());
    assert!(d.current().bands.is_empty());
    assert!(d.current().posture.is_none());
    assert!(d.current().hearing.is_none());
    assert!(d.keys.is_empty());
    assert_eq!(d.cycles, [None, None]);
}

#[test]
fn changed_profile_requires_fresh_reads_instead_of_retaining_removed_features() {
    let mut d = previously_supported();
    d.name = "OPPO Enco Clip2".into();
    d.state.product = "06E010".into();
    d.state.control("spatial", 1, vec![0, 1, 2]);
    d.state.control("anc", 5, vec![1, 2, 5]);
    d.state.control("eq", 7, vec![0, 7]);
    d.update(Event::ReloadWhitelist, 10);
    assert!(d.current().verified);
    assert_eq!(d.current().model, "OPPO Enco Clip2");
    assert!(!d.current().controls_ready);
    assert!(!d.current().initial_reads_complete);
    assert!(d.current().controls.is_empty());
}

#[test]
fn reload_waits_until_an_active_task_can_be_stopped() {
    let mut d = previously_supported();
    d.state.control("ring", 1, vec![0, 1]);
    d.stop = Some((10_000, "ring"));
    d.update(Event::ReloadWhitelist, 10);
    assert!(d.profile.is_some());
    assert!(d.current().verified);

    let batch = d.update(
        Event::Change(Change {
            key: "ring".into(),
            value: 0,
            ..Default::default()
        }),
        11,
    );
    let request = wire::Stream::default().feed(&batch.frames[0]).remove(0);
    assert_eq!(request.cmd, 0x400);
    assert_eq!(request.data, [0]);
    d.update(
        Event::Received(&wire::encode(0x8400, request.seq, &[0])),
        12,
    );
    assert!(d.stop.is_none());
    assert!(!d.current().verified);
    assert!(d.current().controls.is_empty());
}

#[test]
fn default_spatial_controls_need_earbud_rendering_not_just_readable_switches() {
    for product in ["067410", "06E010"] {
        let mut d = Oplus::new("Test buds");
        d.profile = catalog::resolve(product, "Test buds");
        d.bitmap = vec![0; 9];
        for bit in [7, 47] {
            d.bitmap[bit / 8] |= 1 << (bit % 8);
        }
        assert!(d.apply(0x10d, &[1, 27, 0], 1));
        assert!(!d.apply(0x12a, &[0], 1));
        assert_eq!(d.state.value("spatial"), None);
        assert_eq!(d.state.value("surround"), None);

        d.bitmap[43 / 8] |= 1 << (43 % 8);
        if product == "067410" {
            assert!(d.apply(0x12a, &[1], 2));
            assert_eq!(d.state.value("spatial"), Some(1));
        } else {
            assert!(d.apply(0x10d, &[1, 27, 0], 2));
            assert_eq!(d.state.value("surround"), Some(0));
        }
    }
}

#[test]
fn posture_push_and_diagnostic_reply_do_not_bypass_the_profile_gate() {
    let mut d = Oplus::new("OPPO Enco Clip2");
    d.profile = catalog::resolve("06E010", "OPPO Enco Clip2");
    d.bitmap = vec![0xff; 9];
    assert!(!d.can_posture());
    d.apply_posture_push(&[5], 1);
    assert!(!d.apply(0x129, &[0], 1));
    assert!(d.state.posture.is_none());
    assert!(d.state.controls.is_empty());
}
