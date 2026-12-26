use super::*;

impl ZenFile {
    /// 0x8119 after the success byte: signed LE resource ID, file health, UTF-8 name.
    pub(super) fn parse(body: &[u8]) -> Option<Self> {
        let (id, rest) = body.split_first_chunk::<4>()?;
        let id = i32::from_le_bytes(*id);
        let (&quality, bytes) = rest.split_first()?;
        if !matches!(id, -1 | 1..) || bytes.is_empty() {
            return None;
        }
        // Firmware may pad the final filename field with zeros. The factory
        // sound is identified by its ID and has a localized title on the host.
        let name = std::str::from_utf8(bytes)
            .ok()?
            .trim_end_matches('\0')
            .trim();
        if (id != -1 && name.is_empty())
            || name.chars().any(char::is_control)
            || name.encode_utf16().count() > 50
        {
            return None;
        }
        Some(Self {
            id,
            name: name.to_owned(),
            valid: quality == 0,
        })
    }
}

impl Oplus {
    pub(super) fn refresh_offline_zen(&mut self) {
        if self.native_switch(15)
            && self
                .pending
                .as_ref()
                .is_none_or(|p| p.change.key != "offlineZen")
        {
            self.enqueue_low(Query {
                cmd: 0x10d,
                data: vec![1, 15],
                log: false,
            });
        }
    }

    pub(super) fn offline_zen_event(&mut self, data: &[u8]) {
        let Some(&status @ (0 | 1)) = data.first() else {
            return;
        };
        if !self.native_switch(15) {
            return;
        }
        // On these models 0x0A is a state notification, not a phone player
        // toggle. Wait for a real switch response before enabling writes.
        if let Some(control) = self.state.controls.get_mut("offlineZen") {
            control.value = status.into();
        } else {
            self.state.control("offlineZen", status.into(), vec![]);
        }
        self.refresh_offline_zen();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn device(product: &str) -> Oplus {
        let mut d = Oplus::new("Test buds");
        d.profile = catalog::resolve(product, "");
        d.state.product = product.into();
        d.state.verified = true;
        d.state.ready = true;
        d.normal_reads.clear();
        d.bitmap = vec![0x90, 0, 0x20]; // wear, switches and Zen
        d
    }

    fn toggle(value: i32) -> Event<'static> {
        Event::Change(Change {
            key: "offlineZen".into(),
            value,
            ..Default::default()
        })
    }

    fn only_frame(batch: Batch) -> Packet {
        assert_eq!(batch.frames.len(), 1);
        wire::Stream::default().feed(&batch.frames[0]).remove(0)
    }

    fn reply(d: &mut Oplus, q: &Packet, payload: &[u8], now: u64) -> Batch {
        d.update(
            Event::Received(&wire::encode(q.cmd | 0x8000, q.seq, payload)),
            now,
        )
    }

    #[test]
    fn only_onboard_models_read_scene_metadata_without_requiring_a_switch_reply() {
        let scene_read = |d: &Oplus| d.deferred_reads().into_iter().find(|q| q.cmd == 0x119);
        for product in ["060C14", "062014", "063014", "063414"] {
            let mut d = device(product);
            d.bitmap[0] = 0;
            d.enqueue_low(scene_read(&d).unwrap());
            let read = only_frame(d.update(Event::Poll, 100));
            assert!(read.data.is_empty());
            let body = [&[0, 0x34, 0x12, 0, 0, 0][..], "海岸\0".as_bytes()].concat();
            let batch = reply(&mut d, &read, &body, 110);
            let value = serde_json::to_value(batch.snapshot.unwrap()).unwrap();
            assert_eq!(
                value["zenFile"],
                serde_json::json!({"id":0x1234,"name":"海岸","valid":true})
            );
            assert_eq!(d.state.value("offlineZen"), None);
            assert!(d.state.focus_trigger.is_none());
            d.bitmap[2] = 0;
            assert!(scene_read(&d).is_none());
        }
        for product in ["067410", "064014", "06EC10", "067814", "06E010"] {
            assert!(scene_read(&device(product)).is_none());
        }
    }

    #[test]
    fn factory_id_is_signed_and_failed_reads_cannot_retain_a_saved_scene() {
        let factory = ZenFile::parse(&[255, 255, 255, 255, 0, 0]).unwrap();
        assert_eq!(factory.id, -1);
        assert!(factory.valid);
        for invalid in [
            &b"\x01\0\0\0\0"[..],
            b"\x01\0\0\0\0\xff",
            b"\x01\0\0\0\0A\0B",
            b"\0\0\0\0\0A",
            b"\xfe\xff\xff\xff\0A",
        ] {
            assert!(ZenFile::parse(invalid).is_none());
        }
        let mut d = device("062014");
        for bytes in [Some(&[1][..]), Some(&[0, 1, 2]), None] {
            d.state.zen_file = Some(factory.clone());
            d.enqueue_low(query(0x119));
            let read = only_frame(d.update(Event::Poll, 0));
            if let Some(bytes) = bytes {
                reply(&mut d, &read, bytes, 1);
            } else {
                d.update(Event::Poll, 1500);
            }
            assert!(d.state.zen_file.is_none());
        }
    }

    #[test]
    fn offline_status_is_not_a_phone_gesture_or_a_write_grant() {
        let mut d = device("062014");
        let push = |d: &mut Oplus, status| {
            d.update(
                Event::Received(&wire::encode(0x204, 255, &[10, status])),
                100,
            )
        };
        d.keys.push([1, 1, 3, 18]);
        d.probe.enabled.insert("phoneLinkGestures".into());
        assert!(push(&mut d, 0xff).frames.is_empty());
        let read = only_frame(push(&mut d, 1));
        assert_eq!(d.state.value("offlineZen"), Some(1));
        assert!(d.state.controls["offlineZen"].options.is_empty());
        assert!(d.state.focus_trigger.is_none());
        reply(&mut d, &read, &[0, 1, 15, 1], 101);
        assert_eq!(d.state.controls["offlineZen"].options, [0, 1]);
        push(&mut d, 0);
        assert_eq!(d.state.value("offlineZen"), Some(0));
        assert!(d.state.focus_trigger.is_none());
    }

    #[test]
    fn only_start_needs_worn_buds_and_an_intact_scene() {
        let mut d = device("062014");
        d.apply(0x10d, &[1, 15, 0], 0);
        let wear = only_frame(d.update(toggle(1), 100));
        assert_eq!(wear.cmd, 0x109);
        assert!(reply(&mut d, &wear, &[0, 2, 1, 3, 2, 1], 110)
            .frames
            .is_empty());
        assert_eq!(d.state.result, "wear");
        let wear = only_frame(d.update(toggle(1), 31_000));
        assert_eq!(wear.cmd, 0x109);
        let start = only_frame(reply(&mut d, &wear, &[0, 2, 1, 3, 2, 3], 31_010));
        assert_eq!((start.cmd, start.data), (0x403, vec![15, 1]));

        let mut d = device("062014");
        d.apply(0x10d, &[1, 15, 0], 0);
        d.apply(0x109, &[2, 1, 3, 2, 3], 1);
        d.state.zen_file = ZenFile::parse(b"\x01\0\0\0\x01broken");
        assert!(d.update(toggle(1), 2).frames.is_empty());
        assert_eq!(d.state.result, "condition");
        d.apply(0x10d, &[1, 15, 1], 3);
        let stop = only_frame(d.update(toggle(0), 40_000));
        assert_eq!((stop.cmd, stop.data), (0x403, vec![15, 0]));
    }
}
