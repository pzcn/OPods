//! Generate both demonstration devices for the Android UI contract tests.
use opods_core::{testkit::Preview, Driver, Event};

fn main() {
    let mut snapshots = Vec::new();
    for clip in [false, true] {
        let mut demo = Preview::new(clip);
        demo.update(Event::Poll, 0);
        snapshots.push(serde_json::to_value(demo.current()).unwrap());
    }
    println!("{}", serde_json::to_string(&snapshots).unwrap());
}
