//! What the person chose, kept in one small JSON file.
use anyhow::{Context, Result};
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Settings {
    // How the camera was last used
    pub category: String,
    pub mode: String,
    pub camera: String,
    /// Chosen quality per camera id.
    pub quality: std::collections::BTreeMap<String, String>,
    /// Empty: the desktop's default microphone. "off": no sound.
    pub mic: String,
    pub shape: usize,
    pub grid: bool,
    pub mirror: bool,
    pub enhance: bool,
    // General
    /// "photo" or "last"
    pub open_with: String,
    pub sound: bool,
    // Saving
    pub photos: PathBuf,
    pub videos: PathBuf,
    pub background: PathBuf,
    pub editor: String,
    pub strip: bool,
    pub keep_original: bool,
    // Background capture and timelapse
    /// Seconds between photos, and between timelapse frames.
    pub every: u32,
    pub looped: bool,
    pub minimise: bool,
    pub mini: bool,
    /// Minutes, 0 for never.
    pub stop_after: u32,
    /// Global shortcuts are on. Only Windows needs this; on Linux the desktop remembers them.
    pub shortcuts: bool,
    // Updates
    pub check: bool,
    pub beta: bool,
    pub last_check: i64,
    // The window
    pub width: u32,
    pub height: u32,
}

#[cfg(not(windows))]
fn home() -> PathBuf {
    std::env::var_os("HOME").map(PathBuf::from).unwrap_or_else(|| "/".into())
}
#[cfg(not(windows))]
fn xdg(var: &str, fallback: &str) -> PathBuf {
    std::env::var_os(var).map(PathBuf::from).filter(|p| p.is_absolute()).unwrap_or_else(|| home().join(fallback))
}
/// Settings and the lock.
#[cfg(not(windows))]
pub fn config_dir() -> PathBuf {
    xdg("XDG_CONFIG_HOME", ".config").join("fluidcamera")
}
/// Background captures and own photo frames.
#[cfg(not(windows))]
pub fn data_dir() -> PathBuf {
    xdg("XDG_DATA_HOME", ".local/share").join("fluidcamera")
}
/// Small pictures that can be made again.
#[cfg(not(windows))]
pub fn cache_dir() -> PathBuf {
    xdg("XDG_CACHE_HOME", ".cache").join("fluidcamera")
}

/// The desktop's own Pictures or Videos folder, whatever it is called in the person's language.
#[cfg(not(windows))]
fn user_dir(key: &str, fallback: &str) -> PathBuf {
    let text = std::fs::read_to_string(xdg("XDG_CONFIG_HOME", ".config").join("user-dirs.dirs")).unwrap_or_default();
    parse_user_dir(&text, key, &home()).unwrap_or_else(|| home().join(fallback))
}

/// Windows: under AppData, or all under FLUIDCAMERA_HOME when that is set, which the tests use.
#[cfg(windows)]
fn app_data(var: &str, test: &str) -> PathBuf {
    match std::env::var_os("FLUIDCAMERA_HOME") {
        Some(h) => PathBuf::from(h).join(test),
        None => std::env::var_os(var).map(PathBuf::from).unwrap_or_else(std::env::temp_dir),
    }
}
#[cfg(windows)]
pub fn config_dir() -> PathBuf {
    app_data("APPDATA", "c").join("fluidcamera")
}
#[cfg(windows)]
pub fn data_dir() -> PathBuf {
    app_data("LOCALAPPDATA", "d").join("fluidcamera")
}
#[cfg(windows)]
pub fn cache_dir() -> PathBuf {
    app_data("LOCALAPPDATA", "d").join("fluidcamera").join("cache")
}
#[cfg(windows)]
fn user_dir(key: &str, fallback: &str) -> PathBuf {
    if let Some(h) = std::env::var_os("FLUIDCAMERA_HOME") {
        return PathBuf::from(h).join(fallback);
    }
    let home = || std::env::var_os("USERPROFILE").map(PathBuf::from).unwrap_or_default().join(fallback);
    crate::desktop::known_folder(key == "VIDEOS").unwrap_or_else(home)
}
#[cfg(not(windows))]
fn parse_user_dir(text: &str, key: &str, home: &Path) -> Option<PathBuf> {
    let line = text.lines().find_map(|l| l.trim().strip_prefix(&format!("XDG_{key}_DIR=")))?;
    let v = line.trim().trim_matches('"');
    let p = match v.strip_prefix("$HOME") {
        Some(r) => home.join(r.trim_start_matches('/')),
        None => PathBuf::from(v),
    };
    // A folder set to the home folder itself means "not used".
    (p.is_absolute() && p != home).then_some(p)
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            category: "photo".into(),
            mode: "photo".into(),
            camera: String::new(),
            quality: Default::default(),
            mic: String::new(),
            shape: 0,
            grid: false,
            mirror: true,
            enhance: true,
            open_with: "photo".into(),
            sound: true,
            photos: user_dir("PICTURES", "Pictures").join("FluidCamera"),
            videos: user_dir("VIDEOS", "Videos").join("FluidCamera"),
            background: data_dir().join("background"),
            editor: String::new(),
            strip: true,
            keep_original: false,
            every: 10,
            looped: false,
            minimise: true,
            mini: true,
            stop_after: 0,
            shortcuts: false,
            check: true,
            beta: false,
            last_check: 0,
            width: 1080,
            height: 648,
        }
    }
}

impl Settings {
    pub fn load(file: &Path) -> Self {
        let Ok(text) = std::fs::read(file) else { return Self::default() };
        let Ok(mine) = serde_json::from_slice::<serde_json::Value>(&text) else {
            // Keep the damaged file for a look, and start fresh.
            let _ = std::fs::rename(file, file.with_extension("json.broken"));
            return Self::default();
        };
        // One value of the wrong kind must not throw the others away.
        let mut all = serde_json::to_value(Self::default()).unwrap_or_default();
        for (k, v) in mine.as_object().into_iter().flatten() {
            let old = all[k].clone();
            all[k] = v.clone();
            if serde_json::from_value::<Self>(all.clone()).is_err() {
                all[k] = old;
            }
        }
        serde_json::from_value(all).unwrap_or_default()
    }
    pub fn save(&self, file: &Path) -> Result<()> {
        write_private(file, &serde_json::to_vec_pretty(self)?)
    }
}

/// Writes a file only this user can read, in one step.
pub fn write_private(file: &Path, bytes: &[u8]) -> Result<()> {
    use std::io::Write;
    let dir = file.parent().context("no folder")?;
    std::fs::create_dir_all(dir)?;
    let tmp = file.with_extension("tmp");
    let mut o = std::fs::OpenOptions::new();
    o.write(true).create(true).truncate(true);
    #[cfg(unix)]
    std::os::unix::fs::OpenOptionsExt::mode(&mut o, 0o600);
    let mut f = o.open(&tmp)?;
    f.write_all(bytes)?;
    f.sync_all()?;
    std::fs::rename(&tmp, file)?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn survives_saving_damage_and_odd_values() {
        let d = tempfile::tempdir().unwrap();
        let f = d.path().join("s/settings.json");
        assert_eq!(Settings::load(&f), Settings::default());
        let s = Settings { every: 30, mic: "off".into(), ..Default::default() };
        s.save(&f).unwrap();
        assert_eq!(Settings::load(&f), s);
        std::fs::write(&f, r#"{"every":"ten","grid":true,"future":1}"#).unwrap();
        let s = Settings::load(&f);
        assert_eq!((s.every, s.grid), (10, true));
        std::fs::write(&f, "not json").unwrap();
        assert_eq!(Settings::load(&f), Settings::default());
        assert!(f.with_extension("json.broken").exists());
    }

    #[cfg(not(windows))]
    #[test]
    fn finds_the_picture_folder_in_any_language() {
        let h = Path::new("/home/ada");
        let t = "# comment\nXDG_PICTURES_DIR=\"$HOME/Bilder\"\nXDG_VIDEOS_DIR=\"/data/Filme\"\nXDG_MUSIC_DIR=\"$HOME/\"\n";
        assert_eq!(parse_user_dir(t, "PICTURES", h), Some("/home/ada/Bilder".into()));
        assert_eq!(parse_user_dir(t, "VIDEOS", h), Some("/data/Filme".into()));
        assert_eq!(parse_user_dir(t, "MUSIC", h), None);
    }
}
