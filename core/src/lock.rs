//! The captures lock: a PIN or password asked for before FluidCamera shows captures.
//!
//! It hides captures inside FluidCamera only. The files are ordinary files that other apps can open, and
//! the window says so.
use anyhow::{Context, Result, bail};
use argon2::{Algorithm, Argon2, Params, Version};
use serde::{Deserialize, Serialize};
use std::path::PathBuf;
use std::time::{SystemTime, UNIX_EPOCH};
use subtle::ConstantTimeEq;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Kind {
    Pin,
    Password,
}

/// What stops a new PIN or password from being used.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum Problem {
    Digits,
    Short,
    Long,
    Common,
}

/// Wrong tries before waiting starts, as on Android.
const FREE_TRIES: u32 = 5;
/// Argon2id with 256 MiB, which takes about half a second here. Freed again right after.
const MEMORY_KIB: u32 = 256 * 1024;
const ROUNDS: u32 = 3;
const LANES: u32 = 4;

#[derive(Clone, Debug, Serialize, Deserialize)]
struct Stored {
    kind: Kind,
    salt: Vec<u8>,
    hash: Vec<u8>,
    /// Memory, rounds and lanes it was made with, so they can be raised later without breaking old locks.
    cost: (u32, u32, u32),
    #[serde(default)]
    misses: u32,
    /// Unix time in seconds until which tries are refused.
    #[serde(default)]
    until: u64,
}

pub struct Lock {
    file: PathBuf,
    cost: (u32, u32, u32),
}

/// The result of a try.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Try {
    Right,
    /// Wrong, with this many tries left before waiting starts.
    Wrong(u32),
    /// Too many wrong tries: seconds to wait.
    Wait(u64),
}

pub fn problem(kind: Kind, s: &str) -> Option<Problem> {
    let n = s.chars().count();
    let (min, max) = if kind == Kind::Pin { (4, 12) } else { (12, 64) };
    if kind == Kind::Pin && !s.chars().all(|c| c.is_ascii_digit()) {
        return Some(Problem::Digits);
    }
    if n < min {
        return Some(Problem::Short);
    }
    if n > max {
        return Some(Problem::Long);
    }
    let l = s.to_lowercase();
    let common = if kind == Kind::Pin {
        let steps: Vec<i32> = s.as_bytes().windows(2).map(|w| w[1] as i32 - w[0] as i32).collect();
        [0, 1, -1].iter().any(|d| steps.iter().all(|s| s == d)) || ["1212", "2580", "1004", "6969"].contains(&s)
    } else {
        let mut set: Vec<char> = l.chars().collect();
        set.sort_unstable();
        set.dedup();
        set.len() <= 3 || ["password", "123456", "qwerty", "letmein", "iloveyou", "welcome1", "abcdefgh", "administrator"].iter().any(|c| l.starts_with(c))
    };
    common.then_some(Problem::Common)
}

fn clock() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map_or(0, |d| d.as_secs())
}

impl Lock {
    pub fn new(file: PathBuf) -> Self {
        Self { file, cost: (MEMORY_KIB, ROUNDS, LANES) }
    }
    fn read(&self) -> Option<Stored> {
        // A lock file that can't be understood keeps the captures locked instead of opening them.
        let text = std::fs::read(&self.file).ok()?;
        Some(serde_json::from_slice(&text).unwrap_or(Stored { kind: Kind::Pin, salt: vec![0; 16], hash: vec![], cost: self.cost, misses: 0, until: 0 }))
    }
    fn write(&self, s: &Stored) -> Result<()> {
        crate::settings::write_private(&self.file, &serde_json::to_vec(s)?)
    }
    pub fn kind(&self) -> Option<Kind> {
        self.read().map(|s| s.kind)
    }

    fn derive(secret: &str, salt: &[u8], cost: (u32, u32, u32)) -> Result<[u8; 32]> {
        let p = Params::new(cost.0, cost.1, cost.2, Some(32)).ok().context("bad lock settings")?;
        let mut out = [0; 32];
        if Argon2::new(Algorithm::Argon2id, Version::V0x13, p).hash_password_into(secret.as_bytes(), salt, &mut out).is_err() {
            bail!("couldn't work out the lock");
        }
        Ok(out)
    }

    /// Turns the lock on, or changes it.
    pub fn set(&self, kind: Kind, secret: &str) -> Result<()> {
        if let Some(p) = problem(kind, secret) {
            bail!("refused: {p:?}");
        }
        let salt: [u8; 16] = rand::random();
        let hash = Self::derive(secret, &salt, self.cost)?.to_vec();
        self.write(&Stored { kind, salt: salt.to_vec(), hash, cost: self.cost, misses: 0, until: 0 })
    }

    /// Checks a try. Takes the same time whether it is right, wrong or no lock is set.
    pub fn check(&self, secret: &str) -> Result<Try> {
        self.check_at(secret, clock())
    }
    fn check_at(&self, secret: &str, now: u64) -> Result<Try> {
        let stored = self.read();
        if let Some(s) = &stored
            && s.until > now
        {
            // The longest wait is 15 minutes, so a clock that was set back can't lock anyone out for longer.
            return Ok(Try::Wait((s.until - now).min(900)));
        }
        let (salt, cost) = stored.as_ref().map_or((&[0u8; 16][..], self.cost), |s| (&s.salt, s.cost));
        let got = Self::derive(secret, salt, cost)?;
        let Some(mut s) = stored else { return Ok(Try::Right) };
        if s.hash.len() == 32 && bool::from(got.ct_eq(&s.hash)) {
            if s.misses > 0 {
                (s.misses, s.until) = (0, 0);
                self.write(&s)?;
            }
            return Ok(Try::Right);
        }
        s.misses += 1;
        let r = if s.misses < FREE_TRIES {
            Try::Wrong(FREE_TRIES - s.misses)
        } else {
            let wait = (30u64 << (s.misses - FREE_TRIES).min(5)).min(900);
            s.until = now + wait;
            Try::Wait(wait)
        };
        // If the miss can't be written down, tries would be unlimited: refuse instead.
        self.write(&s)?;
        Ok(r)
    }

    /// Turns the lock off. The caller has to have checked the PIN or password.
    pub fn off(&self) -> Result<()> {
        match std::fs::remove_file(&self.file) {
            Err(e) if e.kind() != std::io::ErrorKind::NotFound => Err(e.into()),
            _ => Ok(()),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn lock() -> (tempfile::TempDir, Lock) {
        let d = tempfile::tempdir().unwrap();
        let mut l = Lock::new(d.path().join("lock.json"));
        l.cost = (64, 1, 1);
        (d, l)
    }

    #[test]
    fn rules() {
        use Problem::*;
        for (k, s, p) in [
            (Kind::Pin, "482", Some(Short)),
            (Kind::Pin, "48a1", Some(Digits)),
            (Kind::Pin, "1111", Some(Common)),
            (Kind::Pin, "1234", Some(Common)),
            (Kind::Pin, "98765", Some(Common)),
            (Kind::Pin, "4829", None),
            (Kind::Pin, "4829017365281", Some(Long)),
            (Kind::Password, "short", Some(Short)),
            (Kind::Password, "password12345", Some(Common)),
            (Kind::Password, "aaaaaaaaaaaaaa", Some(Common)),
            (Kind::Password, "blue kettle 47", None),
        ] {
            assert_eq!(problem(k, s), p, "{s}");
        }
        assert_eq!(problem(Kind::Password, &"xy4z ".repeat(13)), Some(Long));
    }

    #[test]
    fn opens_only_with_the_right_one_and_stores_no_text() {
        let (_d, l) = lock();
        assert_eq!(l.kind(), None);
        l.set(Kind::Pin, "4829").unwrap();
        assert_eq!(l.kind(), Some(Kind::Pin));
        assert_eq!(l.check("4829").unwrap(), Try::Right);
        assert_eq!(l.check("4828").unwrap(), Try::Wrong(4));
        assert!(!std::fs::read_to_string(&l.file).unwrap().contains("4829"));
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            assert_eq!(std::fs::metadata(&l.file).unwrap().permissions().mode() & 0o777, 0o600);
        }
        assert!(l.set(Kind::Pin, "1111").is_err());
        l.off().unwrap();
        assert_eq!(l.kind(), None);
    }

    #[test]
    fn waits_grow_after_five_misses_and_reset() {
        let (_d, l) = lock();
        l.set(Kind::Pin, "4829").unwrap();
        for left in [4, 3, 2, 1] {
            assert_eq!(l.check_at("0000", 1000).unwrap(), Try::Wrong(left));
        }
        assert_eq!(l.check_at("0000", 1000).unwrap(), Try::Wait(30));
        assert_eq!(l.check_at("4829", 1010).unwrap(), Try::Wait(20), "even the right one has to wait");
        let mut t = 1031;
        for w in [60, 120, 240, 480, 900, 900] {
            assert_eq!(l.check_at("0000", t).unwrap(), Try::Wait(w));
            t += w + 1;
        }
        assert_eq!(l.check_at("4829", t).unwrap(), Try::Right);
        assert_eq!(l.check_at("0000", t).unwrap(), Try::Wrong(4));
    }

    #[test]
    fn a_damaged_file_stays_locked() {
        let (_d, l) = lock();
        std::fs::write(&l.file, "{oops").unwrap();
        assert!(l.kind().is_some());
        assert_ne!(l.check("4829").unwrap(), Try::Right);
    }

    #[test]
    fn the_real_cost_is_argon2id_with_256_mib() {
        let l = Lock::new("/nonexistent/x".into());
        assert_eq!(l.cost, (262_144, 3, 4));
    }
}
