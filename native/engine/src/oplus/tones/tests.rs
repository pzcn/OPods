use super::*;

const PID: &str = "067410";
const DATA: &[u8] = b"123456789abcde";

// One synthetic OPKG v1 section. Distinct hashes and sizes catch field swaps.
fn prompt() -> Vec<u8> {
    let mut b = vec![0; 208];
    b[..5].copy_from_slice(b"OPKG\x01");
    b[5..9].copy_from_slice(&55u32.to_le_bytes());
    b[9] = 3;
    b[10..42].fill(0xaa);
    b[42..46].copy_from_slice(&176u32.to_le_bytes());
    b[47..51].copy_from_slice(&0x067410u32.to_le_bytes());
    b[54] = 1;
    b[64..68].copy_from_slice(&140u32.to_le_bytes());
    b[68] = 13;
    b[69..93].copy_from_slice(b"enco_personal_prompt.bin");
    b[101..104].copy_from_slice(&[0, 2, b'A']);
    b[104..114].copy_from_slice(b"2026-01-02");
    b[115] = 0xff; // Padding after the NUL must not leak into START.
    b[128..132].copy_from_slice(&(DATA.len() as u32).to_le_bytes());
    b[132..136].copy_from_slice(&19u32.to_le_bytes());
    b[136..168].fill(0xbb);
    b[168..172].copy_from_slice(&208u32.to_le_bytes());
    b[172..204].fill(0xcc);
    b.extend(DATA);
    b
}

fn transfer() -> Transfer {
    let mut device = Oplus::new("Test earbuds");
    device.state.product = PID.into();
    device.state.color = Some(3);
    device.state.verified = true;
    device.state.ready = true;
    device.state.controls_ready = true;
    device.state.control("toneTheme", 1, vec![]);
    device.bitmap = vec![0, 0, 0, 0, 2];
    device.install_tone(PID, 3, 12, "测试", [0; 4], &prompt());
    device.tone.unwrap()
}

#[test]
fn opkg_start_reorders_section_metadata_and_transmits_only_the_payload() {
    let mut t = transfer();
    assert_eq!(t.image.payload, DATA);
    t.step = t.image.prepare();
    let prep = t.next();
    assert_eq!((prep.cmd, prep.data), (0x30a, vec![0]));
    t.step = t.advance(&[], 0).unwrap();
    let sync = t.next();
    assert_eq!((sync.cmd, sync.data), (0x300, vec![0, 0, 0, 0, 4, 1]));

    t.step = Step::Start;
    let start = t.next();
    assert_eq!(start.cmd, 0x301);
    let mut expected = [0; 142];
    expected[0] = 4;
    expected[2..6].copy_from_slice(&14u32.to_le_bytes());
    expected[7..11].copy_from_slice(&19u32.to_le_bytes());
    expected[11..15].copy_from_slice(&13u32.to_le_bytes());
    expected[15..19].copy_from_slice(&3u32.to_le_bytes());
    expected[19..51].fill(0xbb);
    expected[51..54].copy_from_slice(b"02A");
    expected[54..64].copy_from_slice(b"2026-01-02");
    expected[78..102].copy_from_slice(b"enco_personal_prompt.bin");
    expected[110..].fill(0xcc);
    assert_eq!(start.data, expected);

    // Selection carries the size and CRC of the entire package, including its header.
    t.step = Step::Select;
    let select = t.next();
    assert_eq!(select.cmd, 0x417);
    assert_eq!(&select.data[..4], &12u32.to_le_bytes());
    assert_eq!(&select.data[4..8], &222u32.to_le_bytes());
    assert_eq!(&select.data[8..12], &0x5fc89371u32.to_le_bytes());
    assert_eq!(&select.data[12..], "测试".as_bytes());
}

#[test]
fn short_section_descriptor_cannot_read_payload_bytes_as_a_hash() {
    let mut b = prompt();
    b[64..68].copy_from_slice(&104u32.to_le_bytes());
    let image = Image::parse(PID, &b, [0; 4]).unwrap();
    assert_eq!(image.payload, DATA);
    assert_eq!(&image.start[110..], &[0; 32]);
}

#[test]
fn legacy_sync_uses_digest_suffix_and_start_uses_entire_file_size() {
    let suffix = [0x11, 0x22, 0x33, 0x44];
    let mut bytes = [0; 513];
    bytes[512] = 0xff;
    for product in ["063C10", "062014", "063014", "063414"] {
        let image = Image::parse(product, &bytes, suffix).unwrap();
        assert_eq!(image.prepare(), Step::Sync);
        assert_eq!(image.sync, [0x11, 0x22, 0x33, 0x44, 4]);
        assert_eq!(image.start, [4, 0, 1, 2, 0, 0]);
        assert_eq!(image.payload, bytes);
    }
    for product in [PID, "06E010", "000000"] {
        assert!(Image::parse(product, &bytes, suffix).is_none());
    }
    assert!(Image::parse("063C10", &bytes[..127], suffix).is_none());
    assert!(Image::parse("063C10", &vec![0; MAX_SIZE + 1], suffix).is_none());
}

#[test]
fn wrong_product_or_malformed_opkg_cannot_fall_back_to_legacy() {
    let b = prompt();
    for pid in ["06E010", "063C10", "invalid"] {
        assert!(Image::parse(pid, &b, [0; 4]).is_none());
    }
    for n in 0..b.len() {
        assert!(Image::parse(PID, &b[..n], [0; 4]).is_none(), "length {n}");
    }
    for (at, value) in [
        (4, 2),
        (9, 0),
        (46, 1),
        (54, 2), // version, hash, type, section count
        (68, 1),
        (69, b'x'),
        (101, 0xff), // section ID, name, soft version
    ] {
        let mut bad = b.clone();
        bad[at] = value;
        assert!(Image::parse(PID, &bad, [0; 4]).is_none(), "byte {at}");
    }
    for (at, value) in [
        (5, 45u32),
        (5, u32::MAX),
        (42, 0),
        (64, 103),
        (64, u32::MAX),
        (128, 0),
        (128, u32::MAX),
        (132, 0),
        (168, 207),
        (168, u32::MAX),
    ] {
        let mut bad = b.clone();
        bad[at..at + 4].copy_from_slice(&value.to_le_bytes());
        assert!(
            Image::parse(PID, &bad, [0; 4]).is_none(),
            "field {at} = {value}"
        );
    }
    let mut overlap = b;
    overlap[168..172].copy_from_slice(&207u32.to_le_bytes());
    overlap[128..132].copy_from_slice(&15u32.to_le_bytes());
    assert!(Image::parse(PID, &overlap, [0; 4]).is_none());
}

#[test]
fn data_offsets_and_crc_are_relative_to_the_section_and_reset_per_block() {
    let mut t = transfer();
    t.step = Step::Sync;
    let sync = [0, 4, 0, 1, 9, 0, 0, 0, 6, 0, 0, 0, 0, 0];
    t.step = t.advance(&sync, 0).unwrap();
    assert_eq!(t.step, Step::Start);
    t.step = t.advance(&[0, 4, 0, 0, 0, 0, 0], 1).unwrap();
    for (offset, payload, block) in [
        (0u32, &DATA[..6], None),
        (6, &DATA[6..9], Some((0u32, 0xcbf43926u32))),
        (9, &DATA[9..], Some((9, 0x8587d865))),
    ] {
        let packet = t.next();
        assert_eq!(packet.cmd, 0x302);
        assert_eq!(&packet.data[..4], &offset.to_le_bytes());
        assert_eq!(&packet.data[4..], payload);
        t.step = t.advance(&[0, 2, 1], 100).unwrap();
        assert_eq!(t.ready_at, 358);
        if let Some((start, crc)) = block {
            let packet = t.next();
            assert_eq!(packet.cmd, 0x303);
            assert_eq!(&packet.data[..4], &start.to_le_bytes());
            assert_eq!(&packet.data[4..], &crc.to_le_bytes());
            t.step = t.advance(&[0], 358).unwrap();
        }
    }
    assert_eq!(t.step, Step::Validate);
}

#[test]
fn sync_honors_mtu_block_and_peer_limits() {
    let mut t = transfer();
    t.step = Step::Mtu;
    assert_eq!(t.advance(&[0, 4, 20, 0], 0), Some(Step::Prepare));
    t.step = Step::Sync;
    for (block, peer, expected) in [(9, 8, 5), (4, 7, 4), (6, 3, 3)] {
        let sync = [0, 4, 0, 0, block, 0, 0, 0, peer, 0, 0, 0, 0, 0];
        assert_eq!(t.advance(&sync, 0), Some(Step::Start));
        assert_eq!(t.chunk, expected);
    }
}

#[test]
fn validation_waits_for_the_requested_delay_and_stops_polling() {
    let mut t = transfer();
    t.step = Step::Validate;
    for _ in 0..60 {
        let now = t.ready_at;
        assert_eq!(t.advance(&[2, 3, 1], now), Some(Step::Validate));
        assert_eq!(t.ready_at, now + 259);
    }
    assert_eq!(t.advance(&[2, 3, 1], t.ready_at), None);
}

#[test]
fn invalid_replies_and_foreign_resume_points_do_not_advance() {
    for (step, reply) in [
        (Step::Mtu, &[0, 4, 15, 0][..]),
        (Step::Mtu, &[0, 3, 64, 0]),
        (Step::Prepare, &[10]),
        (Step::Sync, &[0, 4, 0, 1, 9, 0, 0, 0, 6, 0]),
        (Step::Start, &[0, 4, 0, 0, 0, 0]),
        (Step::Start, &[0, 4, 1, 0, 0, 0, 0]),
        (Step::Start, &[0, 4, 0, 1, 0, 0, 0]),
        (Step::Data, &[0, 0]),
        (Step::Data, &[0, 0, 0, 0]),
        (Step::Block, &[0x11]),
        (Step::Validate, &[0]),
        (Step::Validate, &[1, 0, 0]),
        (Step::Commit, &[0, 0]),
        (Step::Select, &[1]),
    ] {
        let mut t = transfer();
        t.step = step;
        assert_eq!(t.advance(reply, 0), None, "{step:?}: {reply:?}");
    }
    for (at, value) in [(0, 1), (1, 3), (2, 2), (3, 9), (4, 0), (8, 0)] {
        let mut t = transfer();
        t.step = Step::Sync;
        let mut sync = [0, 4, 0, 1, 9, 0, 0, 0, 6, 0, 0, 0, 0, 0];
        sync[at] = value;
        assert_eq!(t.advance(&sync, 0), None, "SYNC {sync:?}");
    }
}
