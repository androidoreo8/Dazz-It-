use super::{append, journal, merge, view, MAX_BYTES};
use serde_json::{json, Value};

const EMPTY: &str = r#"{"formatVersion":1,"changes":{}}"#;
const A: &str = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
const B: &str = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

fn edit(profile: &str, device: &str, ops: Value) -> String {
    append(profile, device, &ops.to_string()).unwrap()
}

fn tags(ms: u64) -> Value {
    json!({"title": "Wave", "artist": "Sea", "album": "Blue", "durationMs": ms})
}

fn seed() -> (String, String) {
    let p = edit(EMPTY, A, json!([{"kind":"song","tags":tags(180000)}]));
    (p, format!("0000000000000001-{A}"))
}

fn read(p: &str, library: Value) -> Value {
    serde_json::from_str(&view(p, &library.to_string()).unwrap()).unwrap()
}

#[test]
fn extensions_survive_and_invalid_inputs_fail_closed() {
    let (p, song) = seed();
    let mut p = journal(&p).unwrap();
    p["extra"] = json!({"future":[1,2]});
    p["changes"][&song]["tags"]["extra"] = json!(true);
    let merged = merge(EMPTY, &p.to_string()).unwrap();
    assert_eq!(journal(&merged).unwrap(), p);
    p["changes"][&song]["tags"]["extra"] = json!(false);
    assert!(merge(&merged, &p.to_string()).is_none());
    for bad in [
        r#"{"formatVersion":2,"changes":{}}"#,
        r#"{"formatVersion":1,"changes":{},"changes":{}}"#,
        r#"{"formatVersion":1,"changes":{},"extra":{"guest_id":"x"}}"#,
        r#"{"formatVersion":1,"changes":{},"extra":"https:\/\/local?a=b"}"#,
    ] {
        assert!(journal(bad).is_none());
    }
    assert!(journal(&" ".repeat(MAX_BYTES + 1)).is_none());
    assert!(super::parse(&format!("{}0{}", "[".repeat(13), "]".repeat(13))).is_none());
    assert!(super::parse(&json!("x".repeat(513)).to_string()).is_none());
    for key in [
        "device_eq_bindings_json",
        "library_theme",
        "usb_prompt",
        "cookie",
    ] {
        let op = json!([{"kind":"setting","key":key,"value":"true"}]);
        assert!(append(EMPTY, A, &op.to_string()).is_none());
    }
}

#[test]
fn replay_restore_and_skew_cannot_inflate_plays() {
    let (seed, song) = seed();
    let base = json!({"kind":"legacy","song":null,"plays":7,"listenMs":800,"losslessMs":0});
    let play = json!({
        "kind":"play","song":song,"date":"2099-01-01","hour":0,"listenMs":40,"lossless":true
    });
    let left = edit(&seed, A, json!([base, play]));
    let right = edit(&seed, B, json!([base, play]));
    let joined = merge(&left, &right).unwrap();
    assert_eq!(joined, merge(&right, &left).unwrap());
    assert_eq!(joined, merge(&joined, &joined).unwrap());
    assert_eq!(joined, merge(&joined, &right).unwrap());
    let v = read(&joined, json!([]));
    assert_eq!(v["totals"]["plays"], 9);
    assert_eq!(v["totals"]["listenMs"], 880);
    assert_eq!(v["hourly"][0], 2);
    assert_eq!(v["songs"][&song]["missing"], true);
}

#[test]
fn concurrent_add_survives_observed_removal_and_later_edit_wins() {
    let (seed, song) = seed();
    let like = json!({"kind":"like","song":song});
    let seed = edit(&seed, A, json!([like]));
    let left = edit(
        &seed,
        A,
        json!([
            {"kind":"remove","target":format!("0000000000000002-{A}")},
            {"kind":"rating","song":song,"quarters":13},
            {"kind":"setting","key":"dark_theme","value":"false"}
        ]),
    );
    let right = edit(
        &seed,
        B,
        json!([
            like,
            {"kind":"rating","song":song,"quarters":17},
            {"kind":"setting","key":"dark_theme","value":"true"},
            {"kind":"pin","category":"song","target":song}
        ]),
    );
    let joined = merge(&left, &right).unwrap();
    assert_eq!(joined, merge(&right, &left).unwrap());
    let v = read(&joined, json!([tags(182000)]));
    assert_eq!(v["songs"][&song]["localIndex"], 0);
    assert_eq!(v["likes"][&song].as_array().unwrap().len(), 1);
    assert_eq!(v["pins"]["song"][&song].as_array().unwrap().len(), 1);
    assert_eq!(v["ratings"][&song], 17);
    assert_eq!(v["settings"]["dark_theme"], "true");
    let clear = json!([{"kind":"rating","song":song,"quarters":0}]);
    let new = edit(&joined, A, clear);
    let replay = merge(&right, &new).unwrap();
    assert_eq!(read(&replay, json!([]))["ratings"][&song], 0);
}

#[test]
fn duplicate_occurrences_keep_their_positions_even_when_missing() {
    let (seed, song) = seed();
    let list = format!("0000000000000002-{A}");
    let item = json!({"kind":"item","list":list,"song":song,"position":5});
    let playlist = json!({"kind":"playlist","name":"Blue"});
    let seed = edit(&seed, A, json!([playlist, item]));
    let another = edit(&seed, B, json!([item]));
    let moved = edit(
        &seed,
        A,
        json!([
            {"kind":"move","item":format!("0000000000000003-{A}"),"position":9},
            {"kind":"rename","list":list,"name":"Green"}
        ]),
    );
    let joined = merge(&moved, &another).unwrap();
    assert_eq!(joined, merge(&another, &moved).unwrap());
    let v = read(&joined, json!([tags(180000), tags(180100)]));
    assert_eq!(v["playlists"][&list]["name"], "Green");
    let rows = &v["playlists"][&list]["items"];
    assert_eq!(rows[0]["position"], 5);
    assert_eq!(rows[1]["position"], 9);
    assert_eq!(v["songs"][&song]["missing"], true);
}

#[test]
fn old_backup_counters_are_one_baseline_even_with_missing_metadata() {
    let mut hours = [0; 24];
    hours[6] = 2;
    let facts = json!({
        "tracks": [{
            "tags":tags(0),"liked":true,"pinned":true,"quarters":13,
            "plays":2,"listenMs":600,"losslessMs":400
        }],
        "playlists":[{"name":"Morning","pinned":true,"songs":[0,0]}],
        "artists":[],"albums":[],"shelf":["Sea"],"settings":{"dark_theme":"true"},
        "plays":2,"listenMs":600,"losslessMs":400,
        "daily":{"2024-02-29":[2,600]},"hourly":hours
    });
    let first = super::seed::import(A, &facts.to_string()).unwrap();
    let restored = super::seed::import(B, &facts.to_string()).unwrap();
    let combined = merge(&first, &restored).unwrap();
    let v = read(&combined, json!([]));
    assert_eq!(v["totals"]["plays"], 2);
    assert_eq!(v["totals"]["losslessMs"], 400);
    assert_eq!(v["daily"]["2024-02-29"]["listenMs"], 600);
    assert_eq!(v["hourly"][6], 2);
    assert_eq!(v["settings"]["dark_theme"], "true");
    let mut unsafe_facts = facts;
    unsafe_facts["settings"]["device_eq_bindings_json"] = json!("true");
    assert!(super::seed::import(A, &unsafe_facts.to_string()).is_none());
}

#[test]
fn three_devices_converge_without_transitive_duration_matches() {
    let a = edit(EMPTY, A, json!([{"kind":"song","tags":tags(180000)}]));
    let b = edit(EMPTY, B, json!([{"kind":"song","tags":tags(182000)}]));
    let c = edit(
        EMPTY,
        "cccccccccccccccccccccccccccccccc",
        json!([{"kind":"song","tags":tags(184000)}]),
    );
    let ab = merge(&a, &b).unwrap();
    let bc = merge(&b, &c).unwrap();
    let combined = merge(&ab, &c).unwrap();
    assert_eq!(combined, merge(&a, &bc).unwrap());
    let v = read(&combined, json!([]));
    assert_eq!(v["songs"].as_object().unwrap().len(), 2);
}
