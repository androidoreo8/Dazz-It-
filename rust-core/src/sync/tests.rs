use super::update::{collapse, update, Links};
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
fn replay_and_any_order_cannot_inflate_plays() {
    let (seed, song) = seed();
    let base = json!({"kind":"legacy","song":null,"plays":7,"listenMs":800,"losslessMs":0});
    let tally = |plays: u32, ms: u64| {
        let row = |scope: &str, target: &str| {
            json!({
                "kind":"tally","scope":scope,"target":target,
                "plays":plays,"listenMs":ms,"losslessMs":ms
            })
        };
        json!([row("total", ""), row("hour", "0"), row("song", &song)])
    };
    let seed = edit(&seed, A, json!([base]));
    let early = edit(&seed, A, tally(1, 40));
    let left = edit(&early, A, tally(3, 90));
    let right = edit(&seed, B, tally(1, 40));
    let joined = merge(&left, &right).unwrap();
    assert_eq!(joined, merge(&right, &left).unwrap());
    assert_eq!(joined, merge(&joined, &joined).unwrap());
    assert_eq!(joined, merge(&joined, &right).unwrap());
    // An old copy returning from a phone that slept adds nothing.
    assert_eq!(joined, merge(&early, &joined).unwrap());
    let v = read(&joined, json!([]));
    assert_eq!(v["totals"]["plays"], 7 + 3 + 1);
    assert_eq!(v["totals"]["listenMs"], 800 + 90 + 40);
    assert_eq!(v["hourly"][0], 4);
    assert_eq!(v["tracks"][&song]["plays"], 4);
    assert_eq!(v["songs"][&song]["local"], json!([]));
    assert!(append(
        &seed,
        A,
        r#"[{"kind":"tally","scope":"hour","target":"24","plays":1,"listenMs":0,"losslessMs":0}]"#
    )
    .is_none());
}

#[test]
fn a_year_of_listening_does_not_grow_the_journal() {
    let (mut p, song) = seed();
    for n in 1..400 {
        let rows = json!([
            {"kind":"tally","scope":"song","target":song,"plays":n,"listenMs":n,"losslessMs":0},
            {"kind":"rating","song":song,"quarters":n % 20},
            {"kind":"setting","key":"dark_theme","value":(n % 2 == 0).to_string()}
        ]);
        p = edit(&p, A, rows);
    }
    assert_eq!(
        journal(&p).unwrap()["changes"].as_object().unwrap().len(),
        4
    );
    assert_eq!(read(&p, json!([]))["tracks"][&song]["plays"], 399);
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
    assert_eq!(v["songs"][&song]["local"], json!([0]));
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
fn duplicate_occurrences_keep_their_positions() {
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
    assert_eq!(v["songs"][&song]["local"], json!([0, 1]));
}

fn facts() -> Value {
    let mut hours = [0; 24];
    hours[6] = 2;
    let row = |id: &str, title: &str| {
        json!({
            "id":id,"tags":{"title":title,"artist":"Sea","album":"Blue","durationMs":180000},
            "liked":false,"pinned":false,"quarters":0,"plays":0,"listenMs":0,"losslessMs":0
        })
    };
    let mut facts = json!({
        "tracks": [row("a", "Wave"), row("b", "Tide"), row("c", "Foam")],
        "playlists":[{"id":"l","name":"Morning","pinned":true,"songs":[0,1,0]}],
        "artists":[],"albums":[],"shelf":["Sea"],"settings":{"dark_theme":"true"},
        "plays":2,"listenMs":600,"losslessMs":400,
        "daily":{"2024-02-29":[2,600]},"hourly":hours
    });
    let first = &mut facts["tracks"][0];
    first["liked"] = json!(true);
    first["pinned"] = json!(true);
    first["quarters"] = json!(13);
    first["plays"] = json!(2);
    first["listenMs"] = json!(600);
    first["losslessMs"] = json!(400);
    facts
}

fn capture(p: &str, writer: &str, base: Option<&Value>, now: &Value, l: &Links) -> (String, Links) {
    let base = base.map(Value::to_string);
    update(p, writer, base.as_deref(), &now.to_string(), l.clone()).unwrap()
}

fn rows(v: &Value, list: &str) -> Vec<String> {
    let title = |row: &Value| {
        let song = row["song"].as_str().unwrap();
        v["songs"][song]["tags"]["title"]
            .as_str()
            .unwrap()
            .to_owned()
    };
    let items = v["playlists"][list]["items"].as_array().unwrap();
    items.iter().map(title).collect()
}

#[test]
fn one_backup_on_two_phones_counts_once_and_joins_its_playlist() {
    let (first, _) = capture(EMPTY, A, None, &facts(), &Links::new());
    let (second, links) = capture(EMPTY, B, None, &facts(), &Links::new());
    let combined = merge(&first, &second).unwrap();
    assert_eq!(
        read(&combined, json!([]))["playlists"]
            .as_object()
            .unwrap()
            .len(),
        2
    );
    let (joined, links) = collapse(&combined, B, links).unwrap();
    assert_eq!(merge(&second, &joined).unwrap(), joined);
    let v = read(&joined, json!([]));
    let lists: Vec<_> = v["playlists"].as_object().unwrap().keys().collect();
    assert_eq!(lists, [&links["l"]]);
    assert!(links["l"].ends_with(A));
    assert_eq!(rows(&v, &links["l"]), ["Wave", "Tide", "Wave"]);
    assert_eq!(v["totals"]["plays"], 2);
    assert_eq!(v["totals"]["losslessMs"], 400);
    assert_eq!(v["daily"]["2024-02-29"]["listenMs"], 600);
    assert_eq!(v["hourly"][6], 2);
    assert_eq!(v["likes"].as_object().unwrap().len(), 1);
    // Neither phone may overrule the other's settings at the first meeting.
    assert_eq!(v["settings"], json!({}));
}

#[test]
fn only_what_changed_here_is_captured() {
    let base = facts();
    let (p, links) = capture(EMPTY, A, None, &base, &Links::new());
    assert_eq!(
        capture(&p, A, Some(&base), &base, &links),
        (p.clone(), links.clone())
    );

    let mut now = base.clone();
    now["tracks"][0]["liked"] = json!(false);
    now["tracks"][0]["quarters"] = json!(0);
    now["tracks"][0]["plays"] = json!(5);
    now["tracks"][0]["listenMs"] = json!(900);
    now["tracks"][1]["liked"] = json!(true);
    now["plays"] = json!(5);
    now["listenMs"] = json!(900);
    now["daily"]["2024-03-01"] = json!([3, 300]);
    now["shelf"] = json!(["Sky"]);
    now["settings"]["dark_theme"] = json!("false");
    let (q, _) = capture(&p, A, Some(&base), &now, &links);
    let v = read(&q, json!([]));
    assert_eq!(v["likes"].as_object().unwrap().len(), 1);
    let liked = v["likes"].as_object().unwrap().keys().next().unwrap();
    assert_eq!(v["songs"][liked]["tags"]["title"], "Tide");
    assert_eq!(v["totals"]["plays"], 5);
    assert_eq!(v["totals"]["listenMs"], 900);
    assert_eq!(v["daily"]["2024-03-01"]["plays"], 3);
    assert_eq!(
        v["pins"]["shelf"]
            .as_object()
            .unwrap()
            .keys()
            .next()
            .unwrap(),
        "sky"
    );
    assert_eq!(v["settings"]["dark_theme"], "false");

    // A card taken out hides the tags, not the choices.
    let mut ejected = base.clone();
    ejected["tracks"][0]["tags"]["durationMs"] = json!(0);
    ejected["tracks"][0]["tags"]["album"] = json!("");
    assert_eq!(capture(&p, A, Some(&base), &ejected, &links).0, p);

    let mut blocked = base.clone();
    blocked["settings"]["device_eq_bindings_json"] = json!("true");
    let blocked = blocked.to_string();
    assert!(update(&p, A, Some(&base.to_string()), &blocked, links).is_none());
}

#[test]
fn reordering_a_missing_song_retains_its_original_tags() {
    let mut base = facts();
    let (profile, links) = capture(EMPTY, A, None, &base, &Links::new());
    let list = &links["l"];
    let v = read(&profile, json!([]));
    base["tracks"][1]["placeholder"] = v["playlists"][list]["items"][1]["song"].clone();
    base["tracks"][1]["tags"] = json!({
        "title":"Tide", "artist":"", "album":"", "durationMs":0
    });
    let mut now = base.clone();
    now["playlists"][0]["songs"] = json!([1, 0, 0]);
    let (next, _) = capture(&profile, A, Some(&base), &now, &links);
    assert_eq!(
        rows(&read(&next, json!([])), list),
        ["Tide", "Wave", "Wave"]
    );
}

#[test]
fn playlist_edits_on_two_phones_both_survive() {
    let base = facts();
    let (p, links) = capture(EMPTY, A, None, &base, &Links::new());
    let list = links["l"].clone();
    let extra = json!({"title":"Only there","artist":"Sea","album":"","durationMs":90000});
    let song = json!([{"kind":"song","tags":extra}]);
    let other = edit(&p, B, song);
    let id = journal(&other).unwrap()["changes"]
        .as_object()
        .unwrap()
        .keys()
        .max()
        .unwrap()
        .clone();
    let item = json!([{"kind":"item","list":list,"song":id,"position":2}]);
    let other = edit(&other, B, item);

    // This phone never had that song. It moves one, drops one and adds one.
    let mut now = base.clone();
    now["playlists"][0]["songs"] = json!([1, 0, 2]);
    now["playlists"][0]["name"] = json!("Evening");
    let (mine, _) = capture(&other, A, Some(&base), &now, &links);
    let v = read(&mine, json!([]));
    assert_eq!(v["playlists"][&list]["name"], "Evening");
    let titles = rows(&v, &list);
    assert_eq!(titles.len(), 4);
    assert!(titles.contains(&"Only there".to_owned()));
    let here: Vec<_> = titles.iter().filter(|t| *t != "Only there").collect();
    assert_eq!(here, ["Tide", "Wave", "Foam"]);

    now["playlists"] = json!([]);
    let (gone, left) = capture(&mine, A, Some(&base), &now, &links);
    assert!(left.is_empty());
    assert_eq!(read(&gone, json!([]))["playlists"], json!({}));
}

#[test]
fn odd_titles_never_stop_a_sync() {
    let mut odd = facts();
    odd["tracks"][0]["tags"]["title"] = json!("Live Session: Path to You");
    odd["tracks"][1]["tags"]["title"] = json!("https://example.test/a");
    odd["tracks"][1]["liked"] = json!(true);
    odd["tracks"][2]["tags"]["artist"] = json!("Sea\u{0}\n");
    let (p, links) = capture(EMPTY, A, None, &odd, &Links::new());
    assert_eq!(merge(EMPTY, &p).unwrap(), p);
    let library = json!([odd["tracks"][1]["tags"], odd["tracks"][0]["tags"]]);
    let v = read(&p, library);
    assert_eq!(rows(&v, &links["l"]).len(), 2);
    let found: Vec<_> = v["songs"].as_object().unwrap().values().collect();
    assert!(found.iter().any(|song| song["local"] == json!([1])));
    assert!(!p.contains("example.test"));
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

#[test]
fn selective_backup_restored_twice_and_rejoined_preserves_writer_counts() {
    let start = facts();
    let (first, links) = capture(EMPTY, A, None, &start, &Links::new());
    let mut later = start.clone();
    later["plays"] = json!(5);
    later["tracks"][0]["plays"] = json!(5);
    let (latest, _) = capture(&first, A, Some(&start), &later, &links);
    let backup = super::history(&latest).unwrap();
    let restored = merge(EMPTY, &backup).unwrap();
    let twice = merge(&restored, &backup).unwrap();
    assert_eq!(restored, twice);
    assert_eq!(merge(&latest, &twice).unwrap(), latest);
    let visible = read(&twice, json!([]));
    assert_eq!(visible["totals"]["plays"], 5);
    assert_eq!(visible["likes"], json!({}));
    assert_eq!(visible["playlists"], json!({}));
    assert_eq!(visible["pins"], json!({}));
}

#[test]
fn undo_keeps_later_local_plays_with_their_original_identity() {
    let start = facts();
    let (first, links) = capture(EMPTY, A, None, &start, &Links::new());
    let mut remote = start.clone();
    remote["plays"] = json!(7);
    let (joined, _) = capture(&first, B, Some(&start), &remote, &links);
    let mut played = remote.clone();
    played["plays"] = json!(8);
    let (latest, _) = capture(&joined, A, Some(&remote), &played, &links);
    let undone = super::undo(&first, &latest, A).unwrap();
    assert_eq!(read(&undone, json!([]))["totals"]["plays"], 3);
    assert_eq!(merge(&undone, &latest).unwrap(), latest);
}
