//! The camera's own hardware controls: exposure, gain and focus, set directly on the video device.
//! Only what the camera says it has is offered.
use serde::Serialize;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum Control {
    Exposure,
    Gain,
    Focus,
}
pub const ALL: [Control; 3] = [Control::Exposure, Control::Gain, Control::Focus];

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Range {
    pub min: i32,
    pub max: i32,
    pub step: i32,
    pub default: i32,
}

/// Slider position (0..=100) to a control value. Exposure times double and halve rather than add up, so
/// that slider is logarithmic; without it, everything useful would sit in the first few steps.
pub fn to_value(c: Control, r: Range, slider: u8) -> i32 {
    let s = slider.min(100) as f64 / 100.0;
    let v = if c == Control::Exposure && r.min >= 0 {
        let lo = (r.min.max(1)) as f64;
        lo * (r.max.max(1) as f64 / lo).powf(s)
    } else {
        r.min as f64 + (r.max as f64 - r.min as f64) * s
    };
    let step = r.step.max(1) as f64;
    ((((v - r.min as f64) / step).round() * step) as i32 + r.min).clamp(r.min, r.max)
}
pub fn to_slider(c: Control, r: Range, value: i32) -> u8 {
    if r.max <= r.min {
        return 50;
    }
    let s = if c == Control::Exposure && r.min >= 0 {
        let lo = r.min.max(1) as f64;
        (value.max(1) as f64 / lo).ln() / (r.max.max(2) as f64 / lo).ln()
    } else {
        (value - r.min) as f64 / (r.max as f64 - r.min as f64)
    };
    (s * 100.0).round().clamp(0.0, 100.0) as u8
}

#[cfg(target_os = "linux")]
pub use v4l2::Device;

/// Not on this system yet, so no camera is listed as having any and Pro stays hidden.
#[cfg(not(target_os = "linux"))]
pub struct Device;
#[cfg(not(target_os = "linux"))]
impl Device {
    pub fn open(_: &str) -> Option<Self> {
        None
    }
    pub fn list(&self) -> Vec<(Control, u8)> {
        vec![]
    }
    pub fn set(&self, _: Control, _: u8) -> bool {
        false
    }
    pub fn automatic(&self) {}
}

#[cfg(target_os = "linux")]
mod v4l2 {
    use super::*;
    use std::fs::{File, OpenOptions};
    use std::os::fd::AsRawFd;
    use std::os::unix::fs::OpenOptionsExt;

    // From linux/v4l2-controls.h and linux/videodev2.h. These numbers are the kernel's fixed interface.
    const EXPOSURE_AUTO: u32 = 0x009a_0901;
    const EXPOSURE_ABSOLUTE: u32 = 0x009a_0902;
    const EXPOSURE: u32 = 0x0098_0911;
    const AUTOGAIN: u32 = 0x0098_0912;
    const GAIN: u32 = 0x0098_0913;
    const FOCUS_ABSOLUTE: u32 = 0x009a_090a;
    const FOCUS_AUTO: u32 = 0x009a_090c;
    const DISABLED: u32 = 0x0001;
    const READ_ONLY: u32 = 0x0004;

    #[repr(C)]
    #[derive(Default)]
    struct Query {
        id: u32,
        kind: u32,
        name: [u8; 32],
        min: i32,
        max: i32,
        step: i32,
        default: i32,
        flags: u32,
        reserved: [u32; 2],
    }
    #[repr(C)]
    struct Value {
        id: u32,
        value: i32,
    }
    const fn iowr(nr: u64, size: usize) -> u64 {
        (3 << 30) | ((size as u64) << 16) | ((b'V' as u64) << 8) | nr
    }
    const QUERYCTRL: u64 = iowr(36, size_of::<Query>());
    const G_CTRL: u64 = iowr(27, size_of::<Value>());
    const S_CTRL: u64 = iowr(28, size_of::<Value>());

    /// A second, control-only handle to a camera that may be streaming.
    pub struct Device(File);

    impl Device {
        pub fn open(path: &str) -> Option<Self> {
            OpenOptions::new().read(true).write(true).custom_flags(libc::O_NONBLOCK | libc::O_CLOEXEC).open(path).ok().map(Self)
        }
        fn query(&self, id: u32) -> Option<Range> {
            let mut q = Query { id, ..Default::default() };
            // SAFETY: the fd is open and `q` is the struct this request number describes.
            let r = unsafe { libc::ioctl(self.0.as_raw_fd(), QUERYCTRL as _, &mut q) };
            (r == 0 && q.flags & (DISABLED | READ_ONLY) == 0).then_some(Range { min: q.min, max: q.max, step: q.step, default: q.default })
        }
        fn set_id(&self, id: u32, value: i32) -> bool {
            let mut v = Value { id, value };
            // SAFETY: as above.
            unsafe { libc::ioctl(self.0.as_raw_fd(), S_CTRL as _, &mut v) == 0 }
        }
        fn get_id(&self, id: u32) -> Option<i32> {
            let mut v = Value { id, value: 0 };
            // SAFETY: as above.
            (unsafe { libc::ioctl(self.0.as_raw_fd(), G_CTRL as _, &mut v) } == 0).then_some(v.value)
        }
        fn find(&self, c: Control) -> Option<(u32, Range)> {
            let ids: &[u32] = match c {
                Control::Exposure => &[EXPOSURE_ABSOLUTE, EXPOSURE],
                Control::Gain => &[GAIN],
                Control::Focus => &[FOCUS_ABSOLUTE],
            };
            ids.iter().find_map(|i| self.query(*i).filter(|r| r.max > r.min).map(|r| (*i, r)))
        }
        /// The controls this camera has, with the slider position each is at now.
        pub fn list(&self) -> Vec<(Control, u8)> {
            ALL.into_iter()
                .filter_map(|c| {
                    let (id, r) = self.find(c)?;
                    Some((c, to_slider(c, r, self.get_id(id).unwrap_or(r.default))))
                })
                .collect()
        }
        /// Sets one control by hand (which turns its automatic mode off first).
        pub fn set(&self, c: Control, slider: u8) -> bool {
            let Some((id, r)) = self.find(c) else { return false };
            match c {
                Control::Exposure => self.set_id(EXPOSURE_AUTO, 1),
                Control::Gain => self.set_id(AUTOGAIN, 0),
                Control::Focus => self.set_id(FOCUS_AUTO, 0),
            };
            self.set_id(id, to_value(c, r, slider))
        }
        /// Everything back to automatic.
        pub fn automatic(&self) {
            // 3 is "aperture priority", which webcams use for automatic; 0 is what others call it.
            let _ = self.set_id(EXPOSURE_AUTO, 3) || self.set_id(EXPOSURE_AUTO, 0);
            if !self.set_id(AUTOGAIN, 1)
                && let Some(r) = self.query(GAIN)
            {
                self.set_id(GAIN, r.default);
            }
            if !self.set_id(FOCUS_AUTO, 1)
                && let Some(r) = self.query(FOCUS_ABSOLUTE)
            {
                self.set_id(FOCUS_ABSOLUTE, r.default);
            }
        }
    }

    #[cfg(test)]
    #[test]
    fn matches_the_kernel_interface() {
        // From strace of v4l2-ctl on x86_64: VIDIOC_QUERYCTRL, VIDIOC_G_CTRL, VIDIOC_S_CTRL.
        assert_eq!((QUERYCTRL, G_CTRL, S_CTRL), (0xc044_5624, 0xc008_561b, 0xc008_561c));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sliders_and_values_agree() {
        let r = Range { min: 3, max: 2047, step: 1, default: 250 };
        for c in ALL {
            for s in [0, 10, 25, 50, 75, 100] {
                let v = to_value(c, r, s);
                assert!((3..=2047).contains(&v));
                assert!(to_slider(c, r, v).abs_diff(s) <= 5, "{c:?} {s} → {v} → {}", to_slider(c, r, v));
            }
            assert_eq!((to_value(c, r, 0), to_value(c, r, 100)), (3, 2047));
        }
        assert_eq!(to_value(Control::Focus, Range { min: 0, max: 250, step: 5, default: 0 }, 51) % 5, 0);
    }
}
