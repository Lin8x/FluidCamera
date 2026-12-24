//! Drives the whole core the way a window does, with made-up cameras and a made-up microphone.
//! Every test starts its own process state, so they run one at a time in one function.
use fluidcamera_core::engine::Engine;
use serde_json::{Value, json};
use std::path::{Path, PathBuf};
use std::sync::mpsc::{Receiver, channel};
use std::time::{Duration, Instant};

struct App {
    e: Engine,
    rx: Receiver<(String, Value)>,
    state: Value,
}
impl App {
    fn call(&self, c: &str, a: Value) -> Value {
        self.e.call(c, &a)
    }
    /// Waits for an event, keeping the state up to date meanwhile.
    fn wait(&mut self, name: &str) -> Value {
        self.until(name, |_| true)
    }
    fn until(&mut self, name: &str, f: impl Fn(&Value) -> bool) -> Value {
        let end = Instant::now() + Duration::from_secs(15);
        while let Ok((n, v)) = self.rx.recv_timeout(end.saturating_duration_since(Instant::now())) {
            if n == "state" {
                for (k, x) in v.as_object().unwrap() {
                    self.state[k] = x.clone();
                }
            }
            if n == name && f(if n == "state" { &self.state } else { &v }) {
                return v;
            }
            assert!(n != "problem" || name == "problem", "while waiting for {name}: {v}");
        }
        panic!("no {name}; state: {:#}", self.state);
    }
    fn state(&mut self, f: impl Fn(&Value) -> bool) {
        if !f(&self.state) {
            self.until("state", f);
        }
    }
}
fn files(d: &Path) -> Vec<PathBuf> {
    let mut l: Vec<_> = std::fs::read_dir(d).into_iter().flatten().flatten().map(|e| e.path()).collect();
    l.sort();
    l
}

#[test]
fn a_day_with_the_camera() {
    let home = tempfile::tempdir().unwrap();
    let free = home.path().join("free");
    std::fs::write(&free, "50000000000").unwrap();
    // SAFETY: nothing else runs yet.
    unsafe {
        for (k, v) in [
            ("HOME", ""),
            ("FLUIDCAMERA_HOME", ""),
            ("XDG_CONFIG_HOME", "c"),
            ("XDG_DATA_HOME", "d"),
            ("XDG_CACHE_HOME", "k"),
            ("XDG_RUNTIME_DIR", "r"),
            ("FLUIDCAMERA_TEST_FREE", "free"),
        ] {
            std::env::set_var(k, home.path().join(v));
        }
        std::env::set_var("FLUIDCAMERA_NO_DESKTOP", "1");
        std::env::set_var("FLUIDCAMERA_TEST_CAMERAS", "Laptop webcam|Built in|smpte|640x360@30;Desk camera|USB|ball|320x180@120");
    }
    let (tx, rx) = channel();
    let e = Engine::start(
        "0.0.0",
        None,
        Box::new(move |n, v| {
            let _ = tx.send((n.into(), v));
        }),
        // A frame that is a solid red band on top.
        Box::new(|_, w, h| Some((0..w * h).flat_map(|i| if i / w < h / 10 { [255, 0, 0, 255] } else { [0; 4] }).collect())),
    )
    .unwrap();
    let mut a = App { e, rx, state: json!({}) };
    a.state(|s| s["cameras"].as_array().is_some_and(|c| c.len() == 2));
    let (photos, videos, bg) = (home.path().join("Pictures/FluidCamera"), home.path().join("Videos/FluidCamera"), home.path().join("d/fluidcamera/background"));

    // Nothing is opened until the window shows the camera.
    assert_eq!(a.state["live"], false);
    a.call("show", json!(true));
    a.state(|s| s["live"] == true);
    assert_eq!(a.state["camera"], "test:Laptop webcam");

    // A photo with a frame, in a 4:3 shape, zoomed in.
    a.call("set", json!({ "shape": 1, "zoom": 2.0, "frame": "instant" }));
    a.call("photo", json!({}));
    let p = PathBuf::from(a.wait("saved")["path"].as_str().unwrap());
    let pic = fluidcamera_core::frame::Rgb::from_file(&p).unwrap();
    assert_eq!((pic.w, pic.h), (480, 360));
    let top = pic.at(240, 10);
    assert!(top[0] > 200 && top[1] < 60, "the frame is in the photo: {top:?}");
    a.call("set", json!({ "shape": 0, "zoom": 1.0, "frame": "" }));

    // Burst and night.
    a.call("set", json!({ "mode": "burst" }));
    a.call("photo", json!({}));
    a.wait("burst");
    assert_eq!(files(&photos).len(), 6);
    a.call("set", json!({ "mode": "night" }));
    a.call("photo", json!({}));
    a.wait("saved");

    // A video, with a photo taken meanwhile and a pause.
    a.call("set", json!({ "category": "video" }));
    a.state(|s| s["mode"] == "video");
    a.call("record", json!({}));
    a.wait("started");
    assert!(a.call("set", json!({ "shape": 2 }))["error"].is_string(), "the shape can't change while recording");
    a.until("tick", |t| t["seconds"].as_u64() >= Some(1));
    a.call("photo", json!({}));
    a.wait("saved");
    a.call("pause", json!(null));
    a.state(|s| s["rec"]["paused"] == true);
    a.call("pause", json!(null));
    a.call("set", json!({ "zoom": 3.0 }));
    std::thread::sleep(Duration::from_millis(300));
    a.call("record", json!({}));
    let s = a.wait("stopped");
    assert_eq!((&s["why"], s["paths"].as_array().unwrap().len()), (&json!("user"), 1));
    let t = a.wait("thumb");
    assert!((1.0..3.0).contains(&t["length"].as_f64().unwrap()), "{t}");
    a.state(|s| s["rec"].is_null());

    // Slow motion exists only on the fast camera, and switches it to its fast mode.
    a.call("set", json!({ "mode": "slow" }));
    a.state(|s| s["mode"] == "video");
    a.call("set", json!({ "camera": "test:Desk camera" }));
    a.call("set", json!({ "mode": "slow" }));
    a.state(|s| s["mode"] == "slow" && s["quality"].as_str().unwrap().contains("120") && s["live"] == true);

    // Two cameras.
    a.call("set", json!({ "mode": "video", "dual": 1 }));
    a.state(|s| s["dual"] == 1 && s["live"] == true);
    let end = Instant::now() + Duration::from_secs(5);
    while a.e.view(1).latest().0.is_none() {
        assert!(Instant::now() < end, "the second camera shows");
        std::thread::sleep(Duration::from_millis(20));
    }
    // Their speeds differ (30 and 120 a second), and a photo and a video still have both.
    a.call("photo", json!({}));
    a.wait("saved");
    a.call("record", json!({}));
    a.wait("started");
    a.until("tick", |t| t["seconds"].as_u64() >= Some(1));
    a.call("record", json!({}));
    assert_eq!(a.wait("stopped")["paths"].as_array().unwrap().len(), 1);
    a.wait("thumb");
    a.call("set", json!({ "dual": 0 }));

    // Background video goes on with the window away, and the camera closes when it ends.
    a.call("set", json!({ "mode": "bg" }));
    a.call("record", json!({ "background": true }));
    a.wait("started");
    a.call("show", json!(false));
    a.until("tick", |t| t["seconds"].as_u64() >= Some(1));
    // Space runs out: a warning first, then it stops and saves by itself.
    std::fs::write(&free, "900000000").unwrap();
    a.wait("low-space");
    std::fs::write(&free, "90000000").unwrap();
    assert_eq!(a.wait("stopped")["why"], "space");
    a.state(|s| s["live"] == false);
    assert_eq!(files(&bg).len(), 1);
    a.call("record", json!({ "background": true }));
    assert_eq!(a.wait("problem")["code"], "no-space");
    std::fs::write(&free, "50000000000").unwrap();

    // Background photos.
    a.call("settings", json!({ "every": 1 }));
    a.call("set", json!({ "category": "photo", "mode": "bg" }));
    a.call("record", json!({ "background": true }));
    a.until("tick", |t| t["count"].as_u64() >= Some(2));
    a.call("stop", json!(null));
    assert!(a.wait("stopped")["photos"].as_u64() >= Some(2));

    // A quick photo with the window away opens the camera and closes it again.
    a.call("photo", json!({ "once": true }));
    a.wait("saved");
    a.state(|s| s["live"] == false);

    // Captures: background ones are apart until they're moved.
    let l = a.call("captures", json!(null));
    let of = |l: &Value, k: &str| l.as_array().unwrap().iter().filter(|i| i["kind"] == k).map(|i| i["path"].clone()).collect::<Vec<_>>();
    assert!(of(&l, "bg").len() >= 3 && of(&l, "video").len() == 2);
    assert_eq!(a.call("move", json!(of(&l, "bg"))), json!(of(&l, "bg").len()));
    assert!(files(&bg).is_empty() && files(&videos).len() == 3);

    // The lock hides them from the window until the PIN is right.
    a.call("lock-set", json!({ "kind": "pin", "secret": "4829" }));
    a.wait("lock");
    a.state(|s| s["locked"] == true);
    assert_eq!(a.call("captures", json!(null)), json!([]));
    assert!(a.call("trash", json!(of(&l, "video")))["error"].is_string());
    a.call("unlock", json!({ "secret": "0000" }));
    assert_eq!(a.wait("lock")["left"], 4);
    a.call("unlock", json!({ "secret": "4829" }));
    assert_eq!(a.wait("lock")["right"], true);
    assert!(!a.call("captures", json!(null)).as_array().unwrap().is_empty());
    a.call("unlock", json!({ "secret": "4829", "off": true }));
    a.wait("lock");
    a.state(|s| s["lock"].is_null());

    // Scanning from a picture, with changes, into a PDF and images.
    let mut desk = fluidcamera_core::frame::Rgb::new(640, 480, [70, 50, 30]);
    (150..450).for_each(|x| (40..440).for_each(|y| desk.put(x, y, [235; 3])));
    let img = home.path().join("desk.jpg");
    std::fs::write(&img, fluidcamera_core::photo::jpeg(&desk, 95, None).unwrap()).unwrap();
    a.call("import", json!([img]));
    a.wait("page-added");
    let page = a.state["pages"][0].clone();
    a.call("page", json!({ "at": 0, "style": "bw" }));
    a.state(|s| s["pages"][0]["style"] == "bw");
    assert_ne!(a.state["pages"][0]["file"], page["file"]);
    assert!(a.call("page", json!({ "at": 0, "quad": [[0, 0], [1, 1], [1, 0], [0, 1]] }))["error"].is_string());
    a.call("save-scan", json!({ "name": "../Lease: made up", "format": "both", "password": "" }));
    let saved = a.wait("scan-saved");
    for p in saved["paths"].as_array().unwrap() {
        assert_eq!(Path::new(p.as_str().unwrap()).parent().unwrap(), photos, "a name can't leave the folder");
    }
    assert_eq!(of(&a.call("captures", json!(null)), "scan").len(), 2);
    let left: Vec<_> = if cfg!(windows) {
        files(&home.path().join("d/fluidcamera/cache")).into_iter().filter(|f| f.to_string_lossy().contains("fluidcamera-")).collect()
    } else {
        files(&home.path().join("r")).into_iter().filter(|f| !f.ends_with("pulse")).collect()
    };
    assert!(left.is_empty(), "a page is left behind: {left:?}");

    // Playing the video that was recorded.
    a.call("play", l.as_array().unwrap().iter().find(|i| i["kind"] == "video").unwrap()["path"].clone());
    a.wait("played");
    assert!(a.e.view(2).latest().0.is_some());

    // Quitting while recording saves it.
    let before = files(&videos).len();
    a.call("show", json!(true));
    a.call("set", json!({ "category": "video", "mode": "video" }));
    a.call("record", json!({}));
    a.wait("started");
    a.until("tick", |t| t["seconds"].as_u64() >= Some(1));
    let shots = files(&photos).len();
    a.call("photo", json!({}));
    a.e.shutdown();
    assert_eq!(files(&photos).len(), shots + 1, "a photo taken just before quitting is kept");
    assert_eq!(files(&videos).len(), before + 1);
    assert!(fluidcamera_core::record::peek(files(&videos).last().unwrap()).is_ok());
}
