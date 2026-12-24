//! Turning frames into photos: joining several shots to cut noise, evening out the light, and the file itself.
use crate::frame::{Frame, Rgb, blank};
use anyhow::{Context, Result};
use gst_video::prelude::*;
use image::ImageEncoder;
use std::path::{Path, PathBuf};
use std::sync::Arc;

/// Averages several shots of the same scene into the first one, which cuts noise. A spot that differs too
/// much from the first shot has moved, and is left out, so moving things stay sharp instead of ghosting.
pub fn merge(shots: &[Arc<Frame>], tolerance: u8) -> Result<Arc<Frame>> {
    let first = shots.first().context("no shots")?;
    let same: Vec<_> = shots[1..].iter().filter(|s| s.vf.info() == first.vf.info()).collect();
    if same.is_empty() {
        return Ok(first.clone());
    }
    let info = first.vf.info().clone();
    let mut out = blank(&info)?;
    for p in 0..3u32 {
        let (w, h) = (first.vf.comp_width(p) as usize, first.vf.comp_height(p) as usize);
        let stride = first.vf.plane_stride()[p as usize] as usize;
        let base = first.vf.plane_data(p)?;
        let others: Vec<&[u8]> = same.iter().filter_map(|s| s.vf.plane_data(p).ok()).collect();
        let ds = out.plane_stride()[p as usize] as usize;
        let dst = out.plane_data_mut(p)?;
        for y in 0..h {
            let b = &base[y * stride..y * stride + w];
            let d = &mut dst[y * ds..y * ds + w];
            let mut sum: Vec<u16> = b.iter().map(|v| *v as u16).collect();
            let mut n = vec![1u16; w];
            for o in &others {
                let o = &o[y * stride..y * stride + w];
                for x in 0..w {
                    let use_it = (o[x].abs_diff(b[x]) <= tolerance) as u16;
                    sum[x] += o[x] as u16 * use_it;
                    n[x] += use_it;
                }
            }
            for x in 0..w {
                d[x] = ((sum[x] + n[x] / 2) / n[x]) as u8;
            }
        }
    }
    Frame::new(out.into_buffer(), &info, first.t)
}

fn luma(c: [u8; 3]) -> u8 {
    ((c[0] as u32 * 77 + c[1] as u32 * 150 + c[2] as u32 * 29) >> 8) as u8
}

/// Evens out the light, the same way the Android app does: black and white points from the photo itself, a
/// gentle lift for dark photos and shadows, and light sharpening (less in the dark, where it would sharpen
/// noise). `night` allows a stronger lift.
pub fn enhance(p: &mut Rgb, night: bool) {
    let (w, h) = (p.w as usize, p.h as usize);
    let y: Vec<u8> = p.px.chunks_exact(3).map(|c| luma([c[0], c[1], c[2]])).collect();
    let mut hist = [0u32; 256];
    y.iter().for_each(|v| hist[*v as usize] += 1);
    let n = y.len() as f64;
    let mean = hist.iter().enumerate().map(|(v, c)| v as f64 * *c as f64).sum::<f64>() / n / 255.0;
    let part = |q: f64| {
        let mut a = 0.0;
        hist.iter().position(|c| {
            a += *c as f64;
            a >= n * q
        })
    };
    let (max_lo, min_hi) = if night { (24, 120) } else { (40, 200) };
    let lo = part(0.004).unwrap_or(0).min(max_lo) as f64;
    let hi = part(0.997).unwrap_or(255).max(min_hi) as f64;
    let dark = mean < 0.38;
    let gamma = if dark { (0.42f64.ln() / mean.max(0.03).ln()).clamp(if night { 0.5 } else { 0.62 }, 1.0) } else { 1.0 };
    let curve: [u8; 256] = std::array::from_fn(|v| ((((v as f64 - lo) / (hi - lo).max(1.0)).clamp(0.0, 1.0)).powf(gamma) * 255.0).round() as u8);
    let shadow = if dark { 0.35f32 } else { 0.15 };
    let amount = if night {
        0.0f32
    } else if dark {
        0.15
    } else {
        0.35
    };

    // Average brightness of 32-pixel tiles, read back smoothly: how dark each region is.
    let (tw, th) = (w.div_ceil(32), h.div_ceil(32));
    let mut tiles = vec![(0u32, 0u32); tw * th];
    for (i, v) in y.iter().enumerate() {
        let t = &mut tiles[(i / w / 32) * tw + (i % w) / 32];
        t.0 += *v as u32;
        t.1 += 1;
    }
    let tiles: Vec<f32> = tiles.iter().map(|t| t.0 as f32 / t.1.max(1) as f32 / 255.0).collect();
    let axis = |i: usize, n: usize| {
        let f = ((i as f32 + 0.5) / 32.0 - 0.5).clamp(0.0, n as f32 - 1.0);
        (f as usize, (f as usize + 1).min(n - 1), f.fract())
    };
    let ax: Vec<_> = (0..w).map(|x| axis(x, tw)).collect();
    for (j, row) in p.px.chunks_exact_mut(w * 3).enumerate() {
        let (t0, t1, fy) = axis(j, th);
        let (up, down) = (j.saturating_sub(1) * w, (j + 1).min(h - 1) * w);
        for (i, px) in row.chunks_exact_mut(3).enumerate() {
            let (l0, l1, fx) = ax[i];
            let mix = |t: usize| tiles[t * tw + l0] * (1.0 - fx) + tiles[t * tw + l1] * fx;
            let local = mix(t0) * (1.0 - fy) + mix(t1) * fy;
            let gain = 1.0 + shadow * (1.0 - local) * (1.0 - local);
            let edge = if amount > 0.0 {
                let c = j * w + i;
                let (l, r) = (j * w + i.saturating_sub(1), j * w + (i + 1).min(w - 1));
                let soft = (y[c] as f32 * 4.0 + y[l] as f32 + y[r] as f32 + y[up + i] as f32 + y[down + i] as f32) / 8.0;
                (y[c] as f32 - soft) * amount * 2.0
            } else {
                0.0
            };
            for v in px {
                let c = curve[(*v as f32 + edge).round().clamp(0.0, 255.0) as usize];
                *v = (c as f32 * gain).min(255.0) as u8;
            }
        }
    }
}

/// What is written into a photo's details. There is no place for a location on purpose.
#[derive(Clone, Debug, Default)]
pub struct Details {
    /// Local time as `YYYY:MM:DD HH:MM:SS`, and the offset from UTC as `+HH:MM`.
    pub taken: String,
    pub offset: String,
    /// The camera's and computer's names, only when the person chose to keep them.
    pub camera: Option<String>,
    pub computer: Option<String>,
    pub enhanced: bool,
}
impl Details {
    pub fn now() -> Self {
        let t = chrono::Local::now();
        Self { taken: t.format("%Y:%m:%d %H:%M:%S").to_string(), offset: t.format("%:z").to_string(), ..Default::default() }
    }
    /// The EXIF block: a small TIFF structure with text fields only.
    fn exif(&self) -> Vec<u8> {
        let soft = if self.enhanced { "FluidCamera (enhanced)" } else { "FluidCamera" };
        let mut main: Vec<(u16, &str)> = vec![];
        if let Some(c) = &self.camera {
            main.push((0x0110, c));
        }
        main.push((0x0131, soft));
        main.push((0x0132, &self.taken));
        if let Some(c) = &self.computer {
            main.push((0x013C, c));
        }
        let sub: Vec<(u16, &str)> = vec![(0x9003, &self.taken), (0x9004, &self.taken), (0x9010, &self.offset), (0x9011, &self.offset)];
        let main_len = 2 + (main.len() + 1) * 12 + 4;
        let sub_at = 8 + main_len;
        let mut data_at = sub_at + 2 + sub.len() * 12 + 4;
        let mut out = b"II*\0\x08\0\0\0".to_vec();
        let mut data = vec![];
        let mut table = |out: &mut Vec<u8>, l: &[(u16, &str)], link: Option<usize>| {
            out.extend(((l.len() + link.is_some() as usize) as u16).to_le_bytes());
            for (tag, text) in l {
                let mut b = text.as_bytes().to_vec();
                b.push(0);
                out.extend(tag.to_le_bytes());
                out.extend(2u16.to_le_bytes());
                out.extend((b.len() as u32).to_le_bytes());
                if b.len() <= 4 {
                    b.resize(4, 0);
                    out.extend(b);
                } else {
                    out.extend((data_at as u32).to_le_bytes());
                    if b.len() % 2 == 1 {
                        b.push(0);
                    }
                    data_at += b.len();
                    data.extend(b);
                }
            }
            if let Some(at) = link {
                out.extend(0x8769u16.to_le_bytes());
                out.extend(4u16.to_le_bytes());
                out.extend(1u32.to_le_bytes());
                out.extend((at as u32).to_le_bytes());
            }
            out.extend(0u32.to_le_bytes());
        };
        table(&mut out, &main, Some(sub_at));
        table(&mut out, &sub, None);
        out.extend(data);
        out
    }
}

pub fn jpeg(p: &Rgb, quality: u8, details: Option<&Details>) -> Result<Vec<u8>> {
    let mut out = Vec::with_capacity(p.px.len() / 8);
    let mut e = image::codecs::jpeg::JpegEncoder::new_with_quality(&mut out, quality);
    if let Some(d) = details {
        e.set_exif_metadata(d.exif())?;
    }
    e.write_image(&p.px, p.w, p.h, image::ExtendedColorType::Rgb8)?;
    Ok(out)
}

/// Writes a file in one step: it either appears complete or not at all.
pub fn write_whole(path: &Path, bytes: &[u8]) -> Result<()> {
    let dir = path.parent().context("no folder")?;
    std::fs::create_dir_all(dir).with_context(|| format!("can't create {}", dir.display()))?;
    let tmp = dir.join(format!(".{}.part", path.file_name().unwrap_or_default().to_string_lossy()));
    let r = std::fs::write(&tmp, bytes).and_then(|_| std::fs::rename(&tmp, path));
    if r.is_err() {
        let _ = std::fs::remove_file(&tmp);
    }
    r.with_context(|| format!("can't write {}", path.display()))
}

/// `dir/PREFIX_20261223_180412_345.ext`, the same names as on Android, never one that exists.
pub fn new_path(dir: &Path, prefix: &str, ext: &str) -> PathBuf {
    let stamp = chrono::Local::now().format("%Y%m%d_%H%M%S_%3f").to_string();
    let mut p = dir.join(format!("{prefix}_{stamp}.{ext}"));
    let mut n = 2;
    while p.exists() {
        p = dir.join(format!("{prefix}_{stamp}_{n}.{ext}"));
        n += 1;
    }
    p
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::frame::tests::test_frame;

    /// Repeatable noise in -range..=range.
    fn noise(seed: u32, x: u32, y: u32, range: i32) -> i32 {
        let mut v = seed.wrapping_mul(0x9E37_79B9) ^ x.wrapping_mul(0x85EB_CA6B) ^ y.wrapping_mul(0xC2B2_AE35);
        v ^= v >> 15;
        v = v.wrapping_mul(0x2C1B_3C6D);
        v ^= v >> 12;
        v = v.wrapping_mul(0x297A_2D39);
        v ^= v >> 15;
        (v % (2 * range as u32 + 1)) as i32 - range
    }
    fn spread(f: &Frame, want: f64) -> f64 {
        let (d, s) = f.luma();
        let (w, h) = (f.width() as usize, f.height() as usize);
        let sum: f64 = (0..h).flat_map(|y| d[y * s..y * s + w].iter()).map(|v| (*v as f64 - want).powi(2)).sum();
        (sum / (w * h) as f64).sqrt()
    }

    #[test]
    fn joining_shots_cuts_noise() {
        let shots: Vec<_> = (0..8).map(|i| test_frame(160, 90, |x, y| (100 + noise(i, x, y, 12)) as u8)).collect();
        let (one, all) = (spread(&shots[0], 100.0), spread(&merge(&shots, 26).unwrap(), 100.0));
        assert!(all < one * 0.45, "noise {one:.1} → {all:.1}");
    }

    #[test]
    fn moving_things_do_not_ghost() {
        let shots: Vec<_> = (0..4u32).map(|i| test_frame(160, 90, move |x, _| if (i * 30..i * 30 + 20).contains(&x) { 220 } else { 40 })).collect();
        let m = merge(&shots, 16).unwrap();
        let (d, s) = m.luma();
        assert_eq!((d[45 * s + 10], d[45 * s + 40], d[45 * s + 70]), (220, 40, 40));
    }

    #[test]
    fn dark_photos_get_brighter_and_good_ones_stay() {
        let mean = |p: &Rgb| p.px.iter().map(|v| *v as f64).sum::<f64>() / p.px.len() as f64;
        let mut dark = Rgb::new(128, 128, [0; 3]);
        let mut good = dark.clone();
        for y in 0..128 {
            for x in 0..128 {
                dark.put(x, y, [(x / 3) as u8 + 10; 3]);
                good.put(x, y, [(x * 2) as u8; 3]);
            }
        }
        let (d0, g0) = (mean(&dark), mean(&good));
        enhance(&mut dark, true);
        enhance(&mut good, false);
        assert!(mean(&dark) > d0 * 1.8, "{d0} → {}", mean(&dark));
        assert!((mean(&good) - g0).abs() < 22.0, "{g0} → {}", mean(&good));
    }

    #[test]
    fn details_have_no_names_unless_asked() {
        let mut d = Details::now();
        let j = jpeg(&Rgb::new(32, 32, [9, 99, 199]), 90, Some(&d)).unwrap();
        let has = |j: &[u8], t: &[u8]| j.windows(t.len()).any(|w| w == t);
        assert!(has(&j, b"FluidCamera") && has(&j, d.taken.as_bytes()) && !has(&j, b"Desk camera"));
        d.camera = Some("Desk camera".into());
        assert!(has(&jpeg(&Rgb::new(32, 32, [0; 3]), 90, Some(&d)).unwrap(), b"Desk camera"));
        // The pointers inside the block must line up: read the date back through them.
        let x = d.exif();
        let u16_at = |i: usize| u16::from_le_bytes([x[i], x[i + 1]]) as usize;
        let u32_at = |i: usize| u32::from_le_bytes([x[i], x[i + 1], x[i + 2], x[i + 3]]) as usize;
        let n = u16_at(8);
        let sub = (0..n).map(|i| 10 + i * 12).find(|i| u16_at(*i) == 0x8769).map(|i| u32_at(i + 8)).unwrap();
        assert_eq!(u16_at(sub + 2), 0x9003);
        let at = u32_at(sub + 10);
        assert_eq!(&x[at..at + 19], d.taken.as_bytes());
    }

    #[test]
    fn files_appear_whole_and_names_never_clash() {
        let d = tempfile::tempdir().unwrap();
        let p = new_path(&d.path().join("new"), "IMG", "jpg");
        write_whole(&p, b"x").unwrap();
        assert_eq!(std::fs::read(&p).unwrap(), b"x");
        assert_eq!(std::fs::read_dir(p.parent().unwrap()).unwrap().count(), 1);
        assert!(write_whole(&p.join("x.jpg"), b"x").is_err(), "a file is not a folder");
    }
}
