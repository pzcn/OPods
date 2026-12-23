//! Synthetic inputs only. A matching profile does not establish physical compatibility.
use opods_core::{catalog::PROFILES, oplus::Oplus, testkit::Preview, wire::encode, Driver, Event};

fn start(name: &str, id: &str, features: u8) -> Oplus {
    let mut d = Oplus::new(name);
    d.update(Event::Poll, 0);
    d.update(Event::Received(&encode(0x8100, 1, &[0, 0, features])), 1);
    let raw = u32::from_str_radix(id, 16).unwrap().to_le_bytes();
    d.update(
        Event::Received(&encode(0x8103, 2, &[0, raw[0], raw[1], raw[2]])),
        2,
    );
    d
}

#[test]
fn catalog_handshakes_and_synthetic_mode_reports() {
    for p in PROFILES.iter() {
        let mut d = start(&p.name, &p.id, 0xff);
        assert_eq!(d.current().product, p.id);
        assert!(d.current().verified, "{}", p.name);
        assert!(d.current().controls.is_empty());
        for &(slot, expected) in &p.modes {
            let mut payload = vec![3, 1, 1];
            payload.extend((1u32 << slot).to_le_bytes());
            d.update(Event::Received(&encode(0x204, 255, &payload)), 4);
            assert_eq!(
                d.current().value("anc"),
                Some(expected),
                "{} slot {}",
                p.name,
                slot
            );
        }
        for eq in &p.eq {
            d.update(Event::Received(&encode(0x504, 255, &[eq.slot as u8])), 5);
            assert_eq!(d.current().value("eq"), Some(eq.slot), "{}", p.name);
            if eq.mode > 0 {
                assert_eq!(
                    d.current().eq_modes.get(&eq.slot),
                    Some(&eq.mode),
                    "{} slot {}",
                    p.name,
                    eq.slot
                );
            }
        }
    }
}

#[test]
fn missing_capability_bits_keep_controls_hidden_for_every_profile() {
    for p in PROFILES.iter() {
        let mut d = start(&p.name, &p.id, 0);
        d.update(Event::Received(&encode(0x204, 255, &[3, 1, 1, 2])), 3);
        d.update(Event::Received(&encode(0x504, 255, &[0])), 4);
        assert!(d.current().controls.is_empty(), "{}", p.name);
    }
}

#[test]
fn repeated_reports_are_idempotent_and_replays_are_deterministic() {
    let replay = || {
        let mut d = Preview::new(false);
        d.update(Event::Poll, 0);
        let report = encode(0x204, 255, &[1, 2, 1, 91, 2, 87]);
        let first = d.update(Event::Received(&report), 10);
        let duplicate = d.update(Event::Received(&report), 11);
        assert!(duplicate.snapshot.is_none());
        assert_eq!(d.current().parts[0].percent, Some(91));
        first.snapshot.unwrap()
    };
    assert_eq!(replay(), replay());
}
