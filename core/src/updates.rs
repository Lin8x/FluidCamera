//! In-app updates from GitHub Releases. A download is installed only after its checksum matches the
//! release's list, and that list carries a valid signature from the FluidCamera release key.
use anyhow::{Context, Result, bail};
use pgp::composed::{Deserializable, DetachedSignature, SignedPublicKey};
use pgp::types::KeyDetails;
use serde::Serialize;
use sha2::{Digest, Sha256};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};

const REPO: &str = "Lin8x/FluidCamera";
const KEY: &str = include_str!("../../docs/release-key.asc");
const FINGERPRINT: &str = include_str!("../../docs/release-key.fingerprint");
const MAX_DOWNLOAD: u64 = 400 * 1024 * 1024;

/// How this copy was installed, which decides how it updates.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum Install {
    Deb,
    AppImage,
    Tarball,
    /// The Windows installer.
    Setup,
    /// The unpacked Windows .zip.
    Zip,
    Flatpak,
    Snap,
    /// Another package manager owns the files.
    Package,
    /// Built from source.
    Dev,
}

impl Install {
    #[cfg(windows)]
    pub fn detect() -> Self {
        let exe = std::env::current_exe().unwrap_or_default();
        if exe.to_string_lossy().to_lowercase().contains("\\scoop\\apps\\") {
            Self::Package
        } else if !exe.with_file_name("fluidcamera-bundle").is_file() {
            Self::Dev
        } else if exe.with_file_name("unins000.exe").is_file() {
            Self::Setup
        } else {
            Self::Zip
        }
    }
    #[cfg(not(windows))]
    pub fn detect() -> Self {
        let exe = std::env::current_exe().unwrap_or_default();
        if Path::new("/.flatpak-info").exists() {
            Self::Flatpak
        } else if std::env::var_os("SNAP").is_some() {
            Self::Snap
        } else if appimage().is_some() {
            Self::AppImage
        } else if exe == Path::new("/usr/bin/fluidcamera") {
            if Path::new("/var/lib/dpkg/info/fluidcamera.list").exists() { Self::Deb } else { Self::Package }
        } else if tarball_root(&exe).is_some() {
            Self::Tarball
        } else {
            Self::Dev
        }
    }
    /// The release file for this kind of copy, if FluidCamera updates itself here.
    pub fn asset(self) -> Option<String> {
        // Computers with an ARM processor run this one too.
        match self {
            Self::Setup => return Some("FluidCamera-Windows-x64.exe".into()),
            Self::Zip => return Some("FluidCamera-Windows-x64.zip".into()),
            _ => {}
        }
        let arch = match std::env::consts::ARCH {
            "x86_64" => "amd64",
            "aarch64" => "arm64",
            _ => return None,
        };
        let end = match self {
            Self::Deb => "deb",
            Self::AppImage => "AppImage",
            Self::Tarball => "tar.gz",
            _ => return None,
        };
        Some(format!("FluidCamera-Linux-{arch}.{end}"))
    }
}
fn appimage() -> Option<PathBuf> {
    std::env::var_os("APPIMAGE").map(PathBuf::from).filter(|p| p.is_file())
}
/// The unpacked tarball this program runs from (it has a marker file at its top).
fn tarball_root(exe: &Path) -> Option<PathBuf> {
    let root = exe.parent()?.parent()?;
    root.join("share/fluidcamera/tarball").is_file().then(|| root.to_path_buf())
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
pub struct Release {
    pub version: String,
    pub notes: String,
    #[serde(skip)]
    pub tag: String,
    #[serde(skip)]
    pub asset: String,
    #[serde(skip)]
    pub size: u64,
}

/// 1.2.10 is newer than 1.2.9, and 1.3.0 is newer than 1.3.0-beta.2.
pub fn newer(a: &str, b: &str) -> bool {
    type Key = ([u64; 3], bool, Vec<Result<u64, String>>);
    fn key(v: &str) -> Key {
        let v = v.trim_start_matches('v');
        let (n, pre) = v.split_once('-').map_or((v, ""), |(a, b)| (a, b));
        let mut p = n.split('.').map(|x| x.parse().unwrap_or(0));
        let n = std::array::from_fn(|_| p.next().unwrap_or(0));
        (n, pre.is_empty(), pre.split('.').map(|x| x.parse().map_err(|_| x.to_string())).collect())
    }
    key(a) > key(b)
}

/// The newest release that is newer than `current` and has a file for this copy.
pub fn pick(json: &serde_json::Value, current: &str, beta: bool, asset: &str) -> Option<Release> {
    let list: Vec<&serde_json::Value> = json.as_array().map_or_else(|| vec![json], |a| a.iter().collect());
    let mut best: Option<Release> = None;
    for r in list {
        if r["draft"].as_bool() != Some(false) || (r["prerelease"].as_bool() != Some(false) && !beta) {
            continue;
        }
        let Some(tag) = r["tag_name"].as_str() else { continue };
        let version = tag.trim_start_matches('v');
        let plain = |c: char| c.is_ascii_alphanumeric() || ".-".contains(c);
        if !version.chars().all(plain) || !newer(version, current) || best.as_ref().is_some_and(|b| !newer(version, &b.version)) {
            continue;
        }
        let find = |n: &str| r["assets"].as_array()?.iter().find(|a| a["name"] == n);
        let (Some(a), Some(_), Some(_)) = (find(asset), find("SHA256SUMS"), find("SHA256SUMS.asc")) else { continue };
        best = Some(Release {
            version: version.into(),
            notes: r["body"].as_str().unwrap_or("").into(),
            tag: tag.into(),
            asset: asset.into(),
            size: a["size"].as_u64().unwrap_or(0),
        });
    }
    best
}

/// Is `signature` a valid signature of `data` by the FluidCamera release key?
pub fn signed_by_us(data: &[u8], signature: &str) -> Result<()> {
    signed_by(KEY, FINGERPRINT, data, signature)
}
fn signed_by(key: &str, fingerprint: &str, data: &[u8], signature: &str) -> Result<()> {
    let (key, _) = SignedPublicKey::from_string(key).context("the release key can't be read")?;
    let mine = key.fingerprint().to_string().to_uppercase();
    if mine != fingerprint.trim() {
        bail!("the release key isn't the expected one");
    }
    key.verify_bindings().context("the release key is damaged")?;
    let (sig, _) = DetachedSignature::from_string(signature).context("the signature can't be read")?;
    let by_part = key.public_subkeys.iter().any(|k| sig.verify(k, data).is_ok());
    if !by_part && sig.verify(&key, data).is_err() {
        bail!("the signature isn't from the FluidCamera release key");
    }
    Ok(())
}

/// The checksum that a signed SHA256SUMS lists for a file.
fn listed(sums: &str, file: &str) -> Option<String> {
    sums.lines().find_map(|l| {
        let (h, n) = l.split_once(' ')?;
        (n.trim_start_matches([' ', '*']) == file && h.len() == 64).then(|| h.to_lowercase())
    })
}
fn hex(b: &[u8]) -> String {
    b.iter().map(|b| format!("{b:02x}")).collect()
}

/// Fetching, so that tests can stand in for GitHub.
pub trait Net {
    fn open(&self, url: &str) -> Result<Box<dyn Read>>;
    fn text(&self, url: &str) -> Result<String> {
        let mut s = String::new();
        self.open(url)?.take(4 * 1024 * 1024).read_to_string(&mut s)?;
        Ok(s)
    }
}
/// GitHub over HTTPS. Sends a fixed program name and nothing about this computer or person.
pub struct GitHub(ureq::Agent);
impl Default for GitHub {
    fn default() -> Self {
        let c = ureq::Agent::config_builder()
            .https_only(true)
            .user_agent("FluidCamera-updater")
            .timeout_connect(Some(std::time::Duration::from_secs(15)))
            .timeout_recv_response(Some(std::time::Duration::from_secs(30)))
            .build();
        Self(c.into())
    }
}
impl Net for GitHub {
    fn open(&self, url: &str) -> Result<Box<dyn Read>> {
        let r = self.0.get(url).call()?;
        Ok(Box::new(r.into_body().into_with_config().limit(MAX_DOWNLOAD).reader()))
    }
}

/// Asks GitHub for a newer release.
pub fn check(net: &dyn Net, current: &str, beta: bool, how: Install) -> Result<Option<Release>> {
    let asset = how.asset().unwrap_or_else(|| "SHA256SUMS".into());
    let url = format!("https://api.github.com/repos/{REPO}/releases{}", if beta { "?per_page=10" } else { "/latest" });
    let json = serde_json::from_str(&net.text(&url)?)?;
    Ok(pick(&json, current, beta, &asset))
}

/// Downloads a release's file into `dir` and checks it. Whatever fails a check is deleted.
pub fn download(net: &dyn Net, r: &Release, dir: &Path, progress: &dyn Fn(u64, u64)) -> Result<PathBuf> {
    let base = format!("https://github.com/{REPO}/releases/download/{}", r.tag);
    let sums = net.text(&format!("{base}/SHA256SUMS"))?;
    signed_by_us(sums.as_bytes(), &net.text(&format!("{base}/SHA256SUMS.asc"))?)?;
    fetch(net, &format!("{base}/{}", r.asset), &sums, r, dir, progress)
}
fn fetch(net: &dyn Net, url: &str, sums: &str, r: &Release, dir: &Path, progress: &dyn Fn(u64, u64)) -> Result<PathBuf> {
    let want = listed(sums, &r.asset).context("the release doesn't list this file")?;
    std::fs::create_dir_all(dir)?;
    let part = dir.join(format!("{}.part", r.asset));
    let got = (|| -> Result<String> {
        let mut from = net.open(url)?.take(MAX_DOWNLOAD);
        let mut to = std::fs::File::create(&part)?;
        let (mut h, mut n, mut b) = (Sha256::new(), 0, vec![0; 128 * 1024]);
        loop {
            let k = from.read(&mut b)?;
            if k == 0 {
                break;
            }
            h.update(&b[..k]);
            to.write_all(&b[..k])?;
            n += k as u64;
            progress(n, r.size.max(n));
        }
        to.sync_all()?;
        Ok(hex(&h.finalize()))
    })();
    match got {
        Ok(g) if g == want => {
            let done = dir.join(&r.asset);
            std::fs::rename(&part, &done)?;
            Ok(done)
        }
        other => {
            let _ = std::fs::remove_file(&part);
            other?;
            bail!("the download doesn't match its checksum");
        }
    }
}

/// Installs a checked download. The running copy keeps working; the new one opens next time.
pub fn install(how: Install, file: &Path) -> Result<()> {
    match how {
        Install::Deb => {
            // PolicyKit asks for the password; apt then also gets anything new the package needs.
            let ok = std::process::Command::new("pkexec").args(["/usr/bin/apt-get", "install", "-y"]).arg(file).status()?;
            if !ok.success() {
                bail!("the system didn't install it");
            }
            Ok(())
        }
        Install::AppImage => replace_file(&appimage().context("the AppImage is gone")?, file),
        #[cfg(windows)]
        Install::Setup | Install::Zip => on_windows::prepare(how, file),
        Install::Tarball => replace_tree(&tarball_root(&std::env::current_exe()?).context("the folder is gone")?, file),
        _ => bail!("this copy is updated by its package manager"),
    }
}

#[cfg(windows)]
pub use on_windows::{finish, tidy};

/// Windows doesn't let a running program's files be replaced, so an update is made ready here and put in place
/// when the window has closed.
#[cfg(windows)]
mod on_windows {
    use super::*;
    use crate::settings::cache_dir;
    use std::os::windows::process::CommandExt;
    use std::process::Command;
    use std::sync::Mutex;

    const NO_WINDOW: u32 = 0x0800_0000;
    static READY: Mutex<Option<(Install, PathBuf)>> = Mutex::new(None);

    fn root() -> Result<PathBuf> {
        Ok(std::env::current_exe()?.parent().context("no folder")?.to_path_buf())
    }

    pub fn prepare(how: Install, file: &Path) -> Result<()> {
        let ready = if how == Install::Setup {
            let dir = cache_dir().join("ready");
            std::fs::create_dir_all(&dir)?;
            let to = dir.join("FluidCamera-Setup.exe");
            std::fs::rename(file, &to)?;
            to
        } else {
            let new = root()?.join("new");
            let _ = std::fs::remove_dir_all(&new);
            std::fs::create_dir(&new).context("this folder can't be written to")?;
            // Windows' own unpacker, by its full path so that no other program of that name can step in.
            let tar = PathBuf::from(std::env::var_os("SystemRoot").context("no system folder")?).join("System32").join("tar.exe");
            let ok = Command::new(tar).arg("-xf").arg(file).arg("-C").arg(&new).arg("--strip-components=1").creation_flags(NO_WINDOW).status()?;
            if !ok.success() || !new.join("FluidCamera.exe").is_file() || !new.join("fluidcamera-bundle").is_file() {
                let _ = std::fs::remove_dir_all(&new);
                bail!("the download couldn't be unpacked");
            }
            new
        };
        *READY.lock().unwrap() = Some((how, ready));
        Ok(())
    }

    /// The last thing the program does. The installer waits for the program to end by itself.
    pub fn finish() {
        let r = match READY.lock().unwrap().take() {
            Some((Install::Setup, f)) => Command::new(f).args(["/VERYSILENT", "/SUPPRESSMSGBOXES", "/NORESTART"]).spawn().map(drop).map_err(Into::into),
            Some((_, new)) => root().and_then(|r| swap(&r, &new, &r.join("old"))),
            None => Ok(()),
        };
        if let Err(e) = r {
            eprintln!("update: {e:#}");
        }
    }

    /// Removes what the last update left behind.
    pub fn tidy() {
        let _ = std::fs::remove_dir_all(cache_dir().join("ready"));
        if Install::detect() == Install::Zip
            && let Ok(r) = root()
        {
            let _ = std::fs::remove_dir_all(r.join("old"));
            let _ = std::fs::remove_dir_all(r.join("new"));
        }
    }
}

/// Moves the files of `new` into `root`, and the ones they replace into `old`. Puts everything back if one can't
/// be moved. Files that are in use can be moved, but folders that hold them can't, so this goes file by file.
#[cfg(any(windows, test))]
fn swap(root: &Path, new: &Path, old: &Path) -> Result<()> {
    fn files(d: &Path, out: &mut Vec<PathBuf>) -> std::io::Result<()> {
        for e in std::fs::read_dir(d)? {
            let e = e?;
            if e.file_type()?.is_dir() { files(&e.path(), out)? } else { out.push(e.path()) }
        }
        Ok(())
    }
    let _ = std::fs::remove_dir_all(old);
    let (mut away, mut here) = (vec![], vec![]);
    files(new, &mut here)?;
    for e in std::fs::read_dir(new)? {
        // A whole folder of ours goes, so that no library of the old version stays among the new ones.
        // Anything else the person keeps next to the program isn't touched.
        let was = root.join(e?.file_name());
        if was.is_dir() {
            files(&was, &mut away)?;
        } else if was.exists() {
            away.push(was);
        }
    }
    let moves: Vec<(PathBuf, PathBuf)> = away
        .into_iter()
        .map(|f| (old.join(f.strip_prefix(root).unwrap_or(&f)), f))
        .map(|(to, f)| (f, to))
        .chain(here.into_iter().map(|f| (f.clone(), root.join(f.strip_prefix(new).unwrap_or(&f)))))
        .collect();
    for (n, (from, to)) in moves.iter().enumerate() {
        let r = std::fs::create_dir_all(to.parent().unwrap_or(root)).and_then(|()| std::fs::rename(from, to));
        if let Err(e) = r {
            for (from, to) in moves[..n].iter().rev() {
                let _ = std::fs::rename(to, from);
            }
            return Err(e).with_context(|| format!("can't replace {}", to.display()));
        }
    }
    let _ = std::fs::remove_dir_all(new);
    Ok(())
}

/// Puts `new` where `old` is, in one step, and keeps `old` if anything goes wrong.
fn replace_file(old: &Path, new: &Path) -> Result<()> {
    let tmp = old.with_extension("new");
    let r = (|| -> Result<()> {
        std::fs::copy(new, &tmp)?;
        #[cfg(unix)]
        std::fs::set_permissions(&tmp, std::os::unix::fs::PermissionsExt::from_mode(0o755))?;
        std::fs::File::options().write(true).open(&tmp)?.sync_all()?;
        std::fs::rename(&tmp, old)?;
        Ok(())
    })();
    if r.is_err() {
        let _ = std::fs::remove_file(&tmp);
    }
    r
}

/// Unpacks a tarball next to the current folder and swaps the two; puts the old one back on failure.
fn replace_tree(root: &Path, tar: &Path) -> Result<()> {
    let side = |s: &str| root.with_file_name(format!("{}.{s}", root.file_name().unwrap_or_default().to_string_lossy()));
    let (new, old) = (side("new"), side("old"));
    let _ = std::fs::remove_dir_all(&new);
    let _ = std::fs::remove_dir_all(&old);
    std::fs::create_dir_all(&new)?;
    let ok = std::process::Command::new("tar").arg("-xzf").arg(tar).arg("-C").arg(&new).args(["--strip-components=1", "--no-same-owner"]).status()?;
    if !ok.success() || !new.join("bin/fluidcamera").is_file() {
        let _ = std::fs::remove_dir_all(&new);
        bail!("the download couldn't be unpacked");
    }
    std::fs::rename(root, &old)?;
    if let Err(e) = std::fs::rename(&new, root) {
        std::fs::rename(&old, root)?;
        return Err(e.into());
    }
    let _ = std::fs::remove_dir_all(&old);
    Ok(())
}

/// Whether this very program was signed with the release key: release builds ship their own signature.
pub fn official() -> bool {
    let check = || -> Option<bool> {
        let exe = std::env::current_exe().ok()?;
        let sig = if cfg!(windows) { exe.with_file_name("fluidcamera.asc") } else { exe.parent()?.parent()?.join("share/fluidcamera/fluidcamera.asc") };
        let sig = std::fs::read_to_string(sig).ok()?;
        Some(signed_by_us(&std::fs::read(&exe).ok()?, &sig).is_ok())
    };
    check().unwrap_or(false)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashMap;

    struct Fake(HashMap<String, Vec<u8>>);
    impl Net for Fake {
        fn open(&self, url: &str) -> Result<Box<dyn Read>> {
            Ok(Box::new(std::io::Cursor::new(self.0.get(url).context("404")?.clone())))
        }
    }
    fn release(tag: &str, pre: bool, files: &[&str]) -> serde_json::Value {
        serde_json::json!({ "tag_name": tag, "draft": false, "prerelease": pre, "body": "Notes",
            "assets": files.iter().map(|f| serde_json::json!({ "name": f, "size": 5 })).collect::<Vec<_>>() })
    }
    const DEB: &str = "FluidCamera-Linux-amd64.deb";
    const ALL: [&str; 3] = [DEB, "SHA256SUMS", "SHA256SUMS.asc"];

    #[test]
    fn versions_compare() {
        for (a, b) in [("1.2.10", "1.2.9"), ("0.6.0", "0.5.9"), ("1.3.0", "1.3.0-beta.2"), ("1.3.0-beta.10", "1.3.0-beta.9"), ("v1.0.0", "0.9")] {
            assert!(newer(a, b) && !newer(b, a), "{a} {b}");
        }
        assert!(!newer("1.0.0", "1.0.0"));
    }

    #[test]
    fn picks_the_newest_that_has_a_signed_file_for_this_copy() {
        let j = serde_json::json!([
            release("v0.8.0", false, &["FluidCamera.apk", "SHA256SUMS", "SHA256SUMS.asc"]),
            release("v0.7.1", false, &[DEB, "SHA256SUMS"]),
            release("v0.7.0-beta.1", true, &ALL),
            release("v0.6.1", false, &ALL),
            release("v0.5.0", false, &ALL)
        ]);
        assert_eq!(pick(&j, "0.6.0", false, DEB).unwrap().version, "0.6.1");
        assert_eq!(pick(&j, "0.6.0", true, DEB).unwrap().version, "0.7.0-beta.1");
        assert_eq!(pick(&j, "0.9.0", true, DEB), None);
        assert_eq!(pick(&release("v9/../../evil", false, &ALL), "0.6.0", false, DEB), None);
    }

    #[test]
    fn swapping_replaces_our_files_and_nothing_else() {
        let d = tempfile::tempdir().unwrap();
        let (root, new, old) = (d.path().to_path_buf(), d.path().join("new"), d.path().join("old"));
        let put = |p: PathBuf, t: &str| {
            std::fs::create_dir_all(p.parent().unwrap()).unwrap();
            std::fs::write(p, t).unwrap();
        };
        put(root.join("app.exe"), "1");
        put(root.join("lib/gst/gone.dll"), "1");
        put(root.join("lib/gst/kept.dll"), "1");
        put(root.join("mine.txt"), "mine");
        put(new.join("app.exe"), "2");
        put(new.join("lib/gst/kept.dll"), "2");
        put(new.join("lib/gst/added.dll"), "2");
        swap(&root, &new, &old).unwrap();
        let read = |p: &str| std::fs::read_to_string(root.join(p)).unwrap_or_default();
        assert_eq!([read("app.exe"), read("lib/gst/kept.dll"), read("lib/gst/added.dll"), read("mine.txt")], ["2", "2", "2", "mine"]);
        assert!(!root.join("lib/gst/gone.dll").exists() && old.join("lib/gst/gone.dll").exists() && !new.exists());

        // A folder where a file has to go: nothing may change.
        put(new.join("app.exe"), "3");
        put(new.join("mine"), "3");
        put(root.join("mine/in the way.txt"), "x");
        std::fs::remove_dir_all(&old).unwrap();
        std::fs::write(&old, "a file, so nothing can be moved into it").unwrap();
        assert!(swap(&root, &new, &old).is_err());
        assert_eq!([read("app.exe"), read("mine/in the way.txt")], ["2", "x"]);
    }

    #[test]
    fn the_built_in_key_is_the_published_one() {
        let (k, _) = SignedPublicKey::from_string(KEY).unwrap();
        assert_eq!(k.fingerprint().to_string().to_uppercase(), FINGERPRINT.trim());
    }

    #[test]
    fn a_wrong_checksum_is_deleted() {
        let d = tempfile::tempdir().unwrap();
        let r = Release { version: "1".into(), notes: String::new(), tag: "v1".into(), asset: DEB.into(), size: 5 };
        let net = Fake(HashMap::from([("u".into(), b"hello".to_vec())]));
        let good = format!("{}  {DEB}\n", hex(&Sha256::digest(b"hello")));
        let bad = format!("{}  {DEB}\n", hex(&Sha256::digest(b"other")));
        assert!(fetch(&net, "u", &bad, &r, d.path(), &|_, _| ()).is_err());
        assert!(fetch(&net, "u", "", &r, d.path(), &|_, _| ()).is_err());
        assert_eq!(std::fs::read_dir(d.path()).unwrap().count(), 0);
        assert_eq!(std::fs::read(fetch(&net, "u", &good, &r, d.path(), &|_, _| ()).unwrap()).unwrap(), b"hello");
    }

    #[test]
    fn an_unsigned_or_foreign_list_stops_the_update() {
        let d = tempfile::tempdir().unwrap();
        let r = Release { version: "1".into(), notes: String::new(), tag: "v1".into(), asset: DEB.into(), size: 5 };
        let base = format!("https://github.com/{REPO}/releases/download/v1");
        for sig in ["", "not a signature", include_str!("../tests/foreign.asc")] {
            let net = Fake(HashMap::from([
                (format!("{base}/SHA256SUMS"), include_bytes!("../tests/signed.txt").to_vec()),
                (format!("{base}/SHA256SUMS.asc"), sig.as_bytes().to_vec()),
                (format!("{base}/{DEB}"), b"hello".to_vec()),
            ]));
            assert!(download(&net, &r, d.path(), &|_, _| ()).is_err());
            assert_eq!(std::fs::read_dir(d.path()).unwrap().count(), 0);
        }
    }

    #[test]
    fn a_good_signature_passes_and_a_changed_text_does_not() {
        // A throw-away key made for this test, in tests/make-signature.sh.
        let (key, fp) = (include_str!("../tests/foreign-key.asc"), include_str!("../tests/foreign-key.fingerprint"));
        let (text, sig) = (include_bytes!("../tests/signed.txt"), include_str!("../tests/foreign.asc"));
        signed_by(key, fp, text, sig).unwrap();
        assert!(signed_by(key, fp, b"changed", sig).is_err());
        assert!(signed_by(key, FINGERPRINT, text, sig).is_err());
    }

    #[test]
    fn swapping_files_and_folders_keeps_the_old_copy_on_failure() {
        let d = tempfile::tempdir().unwrap();
        let (old, new) = (d.path().join("app"), d.path().join("dl"));
        std::fs::write(&old, "1").unwrap();
        assert!(replace_file(&old, &new).is_err());
        assert_eq!(std::fs::read_to_string(&old).unwrap(), "1");
        std::fs::write(&new, "2").unwrap();
        replace_file(&old, &new).unwrap();
        assert_eq!(std::fs::read_to_string(&old).unwrap(), "2");

        let root = d.path().join("FluidCamera");
        std::fs::create_dir_all(root.join("bin")).unwrap();
        std::fs::write(root.join("bin/fluidcamera"), "1").unwrap();
        assert!(replace_tree(&root, &new).is_err(), "not a tarball");
        assert_eq!(std::fs::read_to_string(root.join("bin/fluidcamera")).unwrap(), "1");
        let src = d.path().join("x/FluidCamera/bin");
        std::fs::create_dir_all(&src).unwrap();
        std::fs::write(src.join("fluidcamera"), "2").unwrap();
        let tar = d.path().join("t.tar.gz");
        assert!(std::process::Command::new("tar").arg("-czf").arg(&tar).arg("-C").arg(d.path().join("x")).arg("FluidCamera").status().unwrap().success());
        replace_tree(&root, &tar).unwrap();
        assert_eq!(std::fs::read_to_string(root.join("bin/fluidcamera")).unwrap(), "2");
    }
}
