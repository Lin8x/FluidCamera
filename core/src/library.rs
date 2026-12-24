//! The captures FluidCamera made: finding them on disk, small pictures of them, moving and deleting.
//!
//! The folders are the list. Nothing is kept in a database that could disagree with the files.
use crate::frame::Rgb;
use crate::photo;
use crate::settings::{Settings, cache_dir};
use anyhow::{Context, Result, bail};
use serde::Serialize;
use sha2::{Digest, Sha256};
use std::path::{Path, PathBuf};
use std::time::UNIX_EPOCH;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum Kind {
    Photo,
    Video,
    Scan,
    /// From background capture, until it is moved to the ordinary folders.
    Bg,
}

#[derive(Clone, Debug, PartialEq, Serialize)]
pub struct Item {
    pub path: PathBuf,
    pub name: String,
    pub kind: Kind,
    pub video: bool,
    pub pdf: bool,
    /// Milliseconds since 1970.
    pub time: u64,
    /// The small picture, once there is one. Photos don't need it.
    pub thumb: Option<PathBuf>,
    /// Seconds, for videos that have been looked at.
    pub length: Option<f64>,
}

fn ext(p: &Path) -> String {
    p.extension().unwrap_or_default().to_string_lossy().to_lowercase()
}

/// What a file is, or None if FluidCamera didn't make it.
fn kind(p: &Path) -> Option<(Kind, bool, bool)> {
    let name = p.file_name()?.to_str()?;
    let e = ext(p);
    let (video, pdf, picture) = (matches!(&*e, "mp4" | "webm"), e == "pdf", matches!(&*e, "jpg" | "png"));
    let kind = match name.split(['_', ' ', '-', '.']).next()? {
        "BG" if video || picture => Kind::Bg,
        "IMG" if picture => Kind::Photo,
        "VID" if video => Kind::Video,
        _ if (pdf || picture) && is_scan(p) => Kind::Scan,
        _ => return None,
    };
    Some((kind, video, pdf))
}

/// Scans can be called anything, so FluidCamera remembers which files are its own.
fn scans_file() -> PathBuf {
    crate::settings::data_dir().join("scans.json")
}
fn scans() -> Vec<PathBuf> {
    std::fs::read(scans_file()).ok().and_then(|b| serde_json::from_slice(&b).ok()).unwrap_or_default()
}
fn is_scan(p: &Path) -> bool {
    p.file_name().is_some_and(|n| n.to_string_lossy().starts_with("Scan ")) || scans().iter().any(|s| s == p)
}
pub fn remember_scan(p: &Path) -> Result<()> {
    let mut l = scans();
    l.retain(|s| s != p && s.exists());
    l.push(p.into());
    crate::settings::write_private(&scans_file(), &serde_json::to_vec(&l)?)
}

/// Every capture, newest first. Files still being written are left out.
pub fn list(s: &Settings, busy: &[PathBuf]) -> Vec<Item> {
    let mut dirs = vec![&s.photos, &s.videos, &s.background];
    dirs.dedup();
    let mut out: Vec<Item> = vec![];
    for d in dirs {
        for e in std::fs::read_dir(d).into_iter().flatten().flatten() {
            let path = e.path();
            let Some((kind, video, pdf)) = kind(&path) else { continue };
            let Ok(m) = e.metadata() else { continue };
            if m.len() == 0 || busy.contains(&path) || out.iter().any(|o| o.path == path) {
                continue;
            }
            let time = m.modified().ok().and_then(|t| t.duration_since(UNIX_EPOCH).ok()).map_or(0, |d| d.as_millis() as u64);
            let t = thumb_path(&path, time);
            out.push(Item {
                name: path.file_name().unwrap_or_default().to_string_lossy().into(),
                thumb: ((video || pdf) && t.exists()).then(|| t.clone()),
                length: video.then(|| std::fs::read_to_string(t.with_extension("len")).ok()?.parse().ok()).flatten(),
                path,
                kind,
                video,
                pdf,
                time,
            });
        }
    }
    out.sort_by(|a, b| (b.time, &b.name).cmp(&(a.time, &a.name)));
    out
}

fn thumb_path(p: &Path, time: u64) -> PathBuf {
    let h = Sha256::digest(format!("{}\n{time}", p.display()).as_bytes());
    let name: String = h.iter().take(16).map(|b| format!("{b:02x}")).collect();
    cache_dir().join("thumbs").join(name + ".jpg")
}
fn modified(p: &Path) -> u64 {
    std::fs::metadata(p).and_then(|m| m.modified()).ok().and_then(|t| t.duration_since(UNIX_EPOCH).ok()).map_or(0, |d| d.as_millis() as u64)
}

/// Keeps a small picture of a file (a scan's first page, or a video's first frame).
pub fn save_thumb(p: &Path, pic: &Rgb, length: Option<f64>) -> Result<PathBuf> {
    let t = thumb_path(p, modified(p));
    // Pages are shown large in the viewer, so theirs stay readable.
    let max = if length.is_some() { 960 } else { 1600 };
    crate::settings::write_private(&t, &photo::jpeg(&pic.shrunk(max), 85, None)?)?;
    if let Some(l) = length {
        crate::settings::write_private(&t.with_extension("len"), l.to_string().as_bytes())?;
    }
    Ok(t)
}
/// Makes a video's small picture.
pub fn make_thumb(p: &Path) -> Result<(PathBuf, f64)> {
    // One at a time: the list asks again while the first is still being made.
    static ONE: std::sync::Mutex<()> = std::sync::Mutex::new(());
    let _one = ONE.lock().unwrap_or_else(|e| e.into_inner());
    let t = thumb_path(p, modified(p));
    if let (true, Some(l)) = (t.exists(), std::fs::read_to_string(t.with_extension("len")).ok().and_then(|l| l.parse().ok())) {
        return Ok((t, l));
    }
    let (len, pic) = crate::record::peek(p)?;
    Ok((save_thumb(p, &pic, Some(len.as_secs_f64()))?, len.as_secs_f64()))
}
fn forget_thumb(p: &Path, time: u64) {
    let t = thumb_path(p, time);
    let _ = std::fs::remove_file(t.with_extension("len"));
    let _ = std::fs::remove_file(t);
}

/// Only files FluidCamera made can be moved or deleted through it.
fn own(s: &Settings, p: &Path) -> Result<Kind> {
    let dir = p.parent().context("no folder")?;
    let known = [&s.photos, &s.videos, &s.background].iter().any(|d| d.as_path() == dir);
    match kind(p) {
        Some((k, ..)) if known => Ok(k),
        _ => bail!("not one of FluidCamera's captures"),
    }
}

/// To the desktop's trash, so it can be brought back.
pub fn to_trash(s: &Settings, p: &Path) -> Result<()> {
    own(s, p)?;
    let t = modified(p);
    trash::delete(p).map_err(|e| anyhow::anyhow!("couldn't move it to the trash: {e}"))?;
    forget_thumb(p, t);
    Ok(())
}

/// Moves a background capture to the ordinary Pictures or Videos folder.
pub fn publish(s: &Settings, p: &Path) -> Result<PathBuf> {
    if own(s, p)? != Kind::Bg {
        bail!("only background captures can be moved");
    }
    let video = matches!(&*ext(p), "mp4" | "webm");
    let (dir, prefix) = if video { (&s.videos, "VID") } else { (&s.photos, "IMG") };
    std::fs::create_dir_all(dir)?;
    let name = p.file_name().unwrap_or_default().to_string_lossy().replacen("BG", prefix, 1);
    let mut to = dir.join(&name);
    let mut n = 2;
    while to.exists() {
        to = dir.join(&name).with_extension(format!("{n}.{}", ext(p)));
        n += 1;
    }
    let t = modified(p);
    if std::fs::rename(p, &to).is_err() {
        // Another drive: copy, check, and only then remove the original.
        let tmp = to.with_extension("part");
        let done = (|| -> Result<()> {
            let n = std::fs::copy(p, &tmp)?;
            if n != std::fs::metadata(p)?.len() {
                bail!("the copy is incomplete");
            }
            let f = std::fs::File::options().write(true).open(&tmp)?;
            f.set_modified(std::fs::metadata(p)?.modified()?)?;
            f.sync_all()?;
            std::fs::rename(&tmp, &to)?;
            Ok(())
        })();
        if let Err(e) = done {
            let _ = std::fs::remove_file(&tmp);
            return Err(e);
        }
        std::fs::remove_file(p)?;
    }
    forget_thumb(p, t);
    Ok(to)
}

/// Free space where `p` is (or will be), in bytes.
pub fn free_space(p: &Path) -> u64 {
    if let Some(v) = std::env::var("FLUIDCAMERA_TEST_FREE").ok().and_then(|f| std::fs::read_to_string(f).ok()).and_then(|t| t.trim().parse().ok()) {
        return v;
    }
    free_on(p.ancestors().find(|a| a.exists()).unwrap_or(Path::new("/")))
}
#[cfg(windows)]
use crate::desktop::free_space as free_on;
#[cfg(unix)]
fn free_on(real: &Path) -> u64 {
    use std::os::unix::ffi::OsStrExt;
    let Ok(c) = std::ffi::CString::new(real.as_os_str().as_bytes()) else { return u64::MAX };
    // SAFETY: `c` is a valid string and `s` is written by the call before it is read.
    unsafe {
        let mut s: libc::statvfs = std::mem::zeroed();
        if libc::statvfs(c.as_ptr(), &mut s) == 0 { s.f_bavail as u64 * s.f_frsize as u64 } else { u64::MAX }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn setup() -> (tempfile::TempDir, Settings) {
        let d = tempfile::tempdir().unwrap();
        let s = Settings { photos: d.path().join("p"), videos: d.path().join("v"), background: d.path().join("b"), ..Default::default() };
        for x in [&s.photos, &s.videos, &s.background] {
            std::fs::create_dir_all(x).unwrap();
        }
        (d, s)
    }

    #[test]
    fn lists_only_its_own_finished_files_newest_first() {
        let (_d, s) = setup();
        let put = |dir: &Path, n: &str, age: u64, text: &str| {
            let p = dir.join(n);
            std::fs::write(&p, text).unwrap();
            let f = std::fs::File::options().write(true).open(&p).unwrap();
            f.set_modified(std::time::SystemTime::now() - std::time::Duration::from_secs(age)).unwrap();
            p
        };
        put(&s.photos, "IMG_20261223_180400_001.jpg", 50, "x");
        put(&s.photos, "holiday.jpg", 1, "x");
        put(&s.photos, "Scan 2026-12-23.pdf", 30, "x");
        put(&s.photos, ".IMG_1.jpg.part", 1, "x");
        put(&s.videos, "VID_1.mp4", 40, "x");
        put(&s.videos, "VID_2.mp4", 1, "");
        let busy = put(&s.videos, "VID_3.mp4", 1, "x");
        put(&s.background, "BG_1.mp4", 10, "x");
        let l = list(&s, &[busy]);
        assert_eq!(l.iter().map(|i| i.kind).collect::<Vec<_>>(), [Kind::Bg, Kind::Scan, Kind::Video, Kind::Photo]);
    }

    #[test]
    fn moving_renames_and_never_replaces() {
        let (_d, s) = setup();
        let p = s.background.join("BG_7.mp4");
        std::fs::write(&p, "new").unwrap();
        std::fs::write(s.videos.join("VID_7.mp4"), "old").unwrap();
        let to = publish(&s, &p).unwrap();
        assert!(!p.exists());
        assert_eq!(std::fs::read_to_string(&to).unwrap(), "new");
        assert_eq!(std::fs::read_to_string(s.videos.join("VID_7.mp4")).unwrap(), "old");
        assert!(kind(&to).is_some(), "{to:?} is still listed");
        assert!(publish(&s, &to).is_err());
    }

    #[test]
    fn refuses_files_that_are_not_captures() {
        let (d, s) = setup();
        let other = d.path().join("IMG_1.jpg");
        std::fs::write(&other, "x").unwrap();
        std::fs::write(s.photos.join("holiday.jpg"), "x").unwrap();
        assert!(to_trash(&s, &other).is_err() && to_trash(&s, &s.photos.join("holiday.jpg")).is_err());
        assert!(other.exists());
    }

    #[test]
    fn knows_the_free_space() {
        assert!(free_space(Path::new("/tmp/not/there/yet")) > 0);
    }
}
