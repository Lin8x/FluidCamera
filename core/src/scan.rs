//! Document scanning: finds a page's edges, straightens it, cleans it up and saves a PDF.
use crate::frame::{Frame, Rgb};
use crate::photo;
use anyhow::{Context, Result};
use lopdf::{Document, Object, Stream, dictionary};
use std::collections::BTreeMap;
use std::sync::Arc;

/// Four corners, 0..=1 across and down: top left, top right, bottom right, bottom left.
pub type Quad = [(f32, f32); 4];
pub const WHOLE: Quad = [(0.0, 0.0), (1.0, 0.0), (1.0, 1.0), (0.0, 1.0)];

/// Finds the page in a camera frame.
pub fn find(f: &Frame) -> Option<Quad> {
    let (d, s) = f.luma();
    find_quad(f.width() as usize, f.height() as usize, |x, y| d[y * s + x])
}
/// Finds the page in a picture that was opened from a file.
pub fn find_in(p: &Rgb) -> Option<Quad> {
    find_quad(p.w as usize, p.h as usize, |x, y| {
        let c = p.at(x as u32, y as u32);
        ((c[0] as u32 * 77 + c[1] as u32 * 150 + c[2] as u32 * 29) >> 8) as u8
    })
}

/// The Android app's page finder: on a copy about 120 pixels wide, split light from dark (Otsu), take the
/// biggest light patch that isn't the background, and read its corners.
fn find_quad(w: usize, h: usize, lum: impl Fn(usize, usize) -> u8) -> Option<Quad> {
    let step = (w.max(h) / 120).max(1);
    let (sw, sh) = (w / step, h / step);
    if sw < 16 || sh < 16 {
        return None;
    }
    let mut g: Vec<u8> = (0..sw * sh).map(|i| lum(i % sw * step, i / sw * step)).collect();
    for _ in 0..2 {
        g = blur(&g, sw, sh);
    }
    let t = otsu(&g);
    let mut label = vec![0u32; sw * sh];
    let mut stack = vec![];
    let (mut best, mut best_area, mut next) = (0, 0, 1);
    for start in 0..sw * sh {
        if label[start] != 0 || g[start] <= t {
            continue;
        }
        let id = next;
        next += 1;
        label[start] = id;
        stack.push(start);
        let (mut area, mut touch) = (0, 0);
        while let Some(i) = stack.pop() {
            area += 1;
            let (x, y) = (i % sw, i / sw);
            if x == 0 || y == 0 || x == sw - 1 || y == sh - 1 {
                touch += 1;
            }
            let near = [(x > 0).then(|| i - 1), (x < sw - 1).then(|| i + 1), (y > 0).then(|| i - sw), (y < sh - 1).then(|| i + sw)];
            for j in near.into_iter().flatten() {
                if label[j] == 0 && g[j] > t {
                    label[j] = id;
                    stack.push(j);
                }
            }
        }
        // A patch along most of the picture's edge is the table or the wall.
        if touch <= (sw + sh) / 2 && area > best_area {
            (best, best_area) = (id, area);
        }
    }
    let total = (sw * sh) as f32;
    let area = best_area as f32;
    if best == 0 || area < total * 0.08 || area > total * 0.97 {
        return None;
    }
    let inside = || (0..sw * sh).filter(|i| label[*i] == best);
    let at = |i: usize| ((i % sw) as i64, (i / sw) as i64);
    let corner = |k: &dyn Fn((i64, i64)) -> i64| inside().min_by_key(|i| k(at(*i))).map(|i| ((i % sw) as f32 + 0.5, (i / sw) as f32 + 0.5));
    let q = [corner(&|(x, y)| x + y)?, corner(&|(x, y)| y - x)?, corner(&|(x, y)| -x - y)?, corner(&|(x, y)| x - y)?];
    let size = quad_area(&q);
    let side = (0..4).map(|i| dist(q[i], q[(i + 1) % 4])).fold(f32::MAX, f32::min);
    if size < area * 0.6 || size > area * 1.6 || side < 0.12 * sw.max(sh) as f32 {
        return None;
    }
    Some(q.map(|(x, y)| (x / sw as f32, y / sh as f32)))
}

fn blur(a: &[u8], w: usize, h: usize) -> Vec<u8> {
    (0..w * h)
        .map(|i| {
            let (x, y) = (i % w, i / w);
            let (mut s, mut n) = (0u32, 0);
            for yy in y.saturating_sub(1)..=(y + 1).min(h - 1) {
                for xx in x.saturating_sub(1)..=(x + 1).min(w - 1) {
                    s += a[yy * w + xx] as u32;
                    n += 1;
                }
            }
            (s / n) as u8
        })
        .collect()
}

fn otsu(a: &[u8]) -> u8 {
    let mut hist = [0f64; 256];
    a.iter().for_each(|v| hist[*v as usize] += 1.0);
    let (n, sum) = (a.len() as f64, hist.iter().enumerate().map(|(i, c)| i as f64 * c).sum::<f64>());
    let (mut wb, mut sb, mut best, mut t) = (0.0, 0.0, 0.0, 128);
    for (i, c) in hist.iter().enumerate() {
        wb += c;
        sb += i as f64 * c;
        if wb == 0.0 || wb == n {
            continue;
        }
        let d = sb / wb - (sum - sb) / (n - wb);
        let between = wb * (n - wb) * d * d;
        if between > best {
            (best, t) = (between, i as u8);
        }
    }
    t
}

fn dist(a: (f32, f32), b: (f32, f32)) -> f32 {
    (a.0 - b.0).hypot(a.1 - b.1)
}
fn quad_area(q: &Quad) -> f32 {
    (0..4).map(|i| q[i].0 * q[(i + 1) % 4].1 - q[(i + 1) % 4].0 * q[i].1).sum::<f32>().abs() / 2.0
}

/// A page looks right only if its corners go round without crossing.
pub fn valid(q: &Quad) -> bool {
    let turn = |a: (f32, f32), b: (f32, f32), c: (f32, f32)| (b.0 - a.0) * (c.1 - b.1) - (b.1 - a.1) * (c.0 - b.0);
    (0..4).all(|i| turn(q[i], q[(i + 1) % 4], q[(i + 2) % 4]) > 0.0) && quad_area(q) > 0.005
}

/// Cuts the page out and straightens it.
pub fn straighten(p: &Rgb, q: &Quad) -> Rgb {
    let px = q.map(|(x, y)| (x * p.w as f32, y * p.h as f32));
    let w = dist(px[0], px[1]).max(dist(px[3], px[2])).round().clamp(16.0, 8000.0) as u32;
    let h = dist(px[0], px[3]).max(dist(px[1], px[2])).round().clamp(16.0, 8000.0) as u32;
    let m = square_to_quad(&px);
    let mut out = Rgb::new(w, h, [255; 3]);
    for y in 0..h {
        let v = (y as f32 + 0.5) / h as f32;
        for x in 0..w {
            let u = (x as f32 + 0.5) / w as f32;
            let k = m[6] * u + m[7] * v + 1.0;
            let sx = ((m[0] * u + m[1] * v + m[2]) / k - 0.5).clamp(0.0, p.w as f32 - 1.0);
            let sy = ((m[3] * u + m[4] * v + m[5]) / k - 0.5).clamp(0.0, p.h as f32 - 1.0);
            out.put(x, y, smooth(p, sx, sy));
        }
    }
    out
}

fn smooth(p: &Rgb, x: f32, y: f32) -> [u8; 3] {
    let (x0, y0) = (x as u32, y as u32);
    let (x1, y1) = ((x0 + 1).min(p.w - 1), (y0 + 1).min(p.h - 1));
    let (fx, fy) = (x.fract(), y.fract());
    let (a, b, c, d) = (p.at(x0, y0), p.at(x1, y0), p.at(x0, y1), p.at(x1, y1));
    std::array::from_fn(|i| {
        let t = a[i] as f32 * (1.0 - fx) + b[i] as f32 * fx;
        let u = c[i] as f32 * (1.0 - fx) + d[i] as f32 * fx;
        (t * (1.0 - fy) + u * fy).round() as u8
    })
}

/// The projection that maps the unit square onto the four corners.
fn square_to_quad(q: &Quad) -> [f32; 8] {
    let [(x0, y0), (x1, y1), (x2, y2), (x3, y3)] = *q;
    let (dx1, dx2, dx3) = (x1 - x2, x3 - x2, x0 - x1 + x2 - x3);
    let (dy1, dy2, dy3) = (y1 - y2, y3 - y2, y0 - y1 + y2 - y3);
    let det = dx1 * dy2 - dx2 * dy1;
    let (g, h) = if det.abs() < 1e-9 { (0.0, 0.0) } else { ((dx3 * dy2 - dx2 * dy3) / det, (dx1 * dy3 - dx3 * dy1) / det) };
    [x1 - x0 + g * x1, x3 - x0 + h * x3, x0, y1 - y0 + g * y1, y3 - y0 + h * y3, y0, g, h]
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, serde::Serialize, serde::Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Style {
    Orig,
    Auto,
    Gray,
    Bw,
}

/// Cleans a straightened page. Auto and black-and-white even out shadows by comparing every spot with how
/// bright the paper is around it.
pub fn clean(p: &Rgb, s: Style) -> Rgb {
    if s == Style::Orig {
        return p.clone();
    }
    let mut out = p.clone();
    if s == Style::Gray {
        for c in out.px.chunks_exact_mut(3) {
            let y = ((c[0] as u32 * 77 + c[1] as u32 * 150 + c[2] as u32 * 29) >> 8) as u8;
            c.fill(y);
        }
        return out;
    }
    let paper = paper(p);
    let (w, h) = (p.w as usize, p.h as usize);
    for y in 0..h {
        for x in 0..w {
            let b = paper.at(x as f32 / w as f32, y as f32 / h as f32);
            let i = (y * w + x) * 3;
            let px = &mut out.px[i..i + 3];
            if s == Style::Bw {
                let r = (0..3).map(|k| px[k] as f32 / b[k]).sum::<f32>() / 3.0;
                // A short ramp instead of a hard step keeps the letters' edges smooth.
                px.fill((((r - 0.62) / 0.16).clamp(0.0, 1.0) * 255.0) as u8);
            } else {
                for k in 0..3 {
                    let r = (px[k] as f32 / b[k]).min(1.0);
                    px[k] = (((r - 0.12) / 0.80).clamp(0.0, 1.0) * 255.0) as u8;
                }
            }
        }
    }
    out
}

/// How bright the bare paper is across the page: the 90th percentile of each tile, smoothed.
struct Paper {
    n: usize,
    v: Vec<[f32; 3]>,
}
impl Paper {
    fn at(&self, u: f32, v: f32) -> [f32; 3] {
        let f = |t: f32| (t * self.n as f32 - 0.5).clamp(0.0, self.n as f32 - 1.0);
        let (x, y) = (f(u), f(v));
        let (x0, y0) = (x as usize, y as usize);
        let (x1, y1) = ((x0 + 1).min(self.n - 1), (y0 + 1).min(self.n - 1));
        let (a, b) = (x.fract(), y.fract());
        std::array::from_fn(|k| {
            (self.v[y0 * self.n + x0][k] * (1.0 - a) + self.v[y0 * self.n + x1][k] * a) * (1.0 - b)
                + (self.v[y1 * self.n + x0][k] * (1.0 - a) + self.v[y1 * self.n + x1][k] * a) * b
        })
    }
}
fn paper(p: &Rgb) -> Paper {
    const N: usize = 16;
    let mut v = Vec::with_capacity(N * N);
    for ty in 0..N as u32 {
        for tx in 0..N as u32 {
            let span = |t: u32, len: u32| (t * len / N as u32, ((t + 1) * len / N as u32).max(t * len / N as u32 + 1).min(len));
            let ((x0, x1), (y0, y1)) = (span(tx, p.w), span(ty, p.h));
            let mut hist = [[0u32; 256]; 3];
            let mut n = 0;
            for y in (y0.min(p.h - 1)..y1).step_by(2) {
                for x in (x0.min(p.w - 1)..x1).step_by(2) {
                    let c = p.at(x, y);
                    (0..3).for_each(|k| hist[k][c[k] as usize] += 1);
                    n += 1;
                }
            }
            v.push(std::array::from_fn(|k| {
                let mut left = n / 10;
                (0..256)
                    .rev()
                    .find(|i| {
                        let c = hist[k][*i];
                        let hit = c > left;
                        left = left.saturating_sub(c);
                        hit
                    })
                    .unwrap_or(255) as f32
            }));
        }
    }
    // A tile full of ink or a photo is darker than the paper: lift it towards its neighbours.
    let raw = v.clone();
    for (i, t) in v.iter_mut().enumerate() {
        let (x, y) = (i % N, i / N);
        for k in 0..3 {
            let mut near: Vec<f32> = vec![];
            for yy in y.saturating_sub(2)..=(y + 2).min(N - 1) {
                for xx in x.saturating_sub(2)..=(x + 2).min(N - 1) {
                    near.push(raw[yy * N + xx][k]);
                }
            }
            near.sort_by(f32::total_cmp);
            t[k] = raw[i][k].max(near[near.len() * 3 / 5]).max(40.0);
        }
    }
    Paper { n: N, v }
}

/// One scanned page: the picture as taken, and what to do with it. Everything can be changed until it's saved.
#[derive(Clone)]
pub struct Page {
    /// The shot, kept as a high-quality JPEG so many pages fit in memory.
    shot: Vec<u8>,
    pub quad: Quad,
    pub style: Style,
    /// Quarter turns to the right.
    pub turns: u8,
}
impl Page {
    pub fn new(p: &Rgb, quad: Option<Quad>) -> Result<Self> {
        Ok(Self { shot: photo::jpeg(p, 95, None)?, quad: quad.unwrap_or(WHOLE), style: Style::Auto, turns: 0 })
    }
    pub fn shot(&self) -> Result<Rgb> {
        let i = image::load_from_memory(&self.shot)?.into_rgb8();
        Ok(Rgb { w: i.width(), h: i.height(), px: i.into_raw() })
    }
    pub fn render(&self) -> Result<Rgb> {
        let mut p = clean(&straighten(&self.shot()?, &self.quad), self.style);
        for _ in 0..self.turns % 4 {
            p = p.turned();
        }
        Ok(p)
    }
}

/// A PDF with one picture per page, as wide as A4. With a password it is encrypted with AES-256.
pub fn pdf(pages: &[Rgb], title: &str, password: Option<&str>) -> Result<Vec<u8>> {
    let mut doc = Document::with_version(if password.is_some() { "2.0" } else { "1.7" });
    let tree = doc.new_object_id();
    let mut kids = vec![];
    for p in pages {
        let long = p.w > p.h;
        let w = if long { 842.0 } else { 595.0f32 };
        let h = w * p.h as f32 / p.w as f32;
        let img = doc.add_object(Stream::new(
            dictionary! {
                "Type" => "XObject", "Subtype" => "Image", "Width" => p.w as i64, "Height" => p.h as i64,
                "ColorSpace" => "DeviceRGB", "BitsPerComponent" => 8, "Filter" => "DCTDecode",
            },
            photo::jpeg(p, 88, None)?,
        ));
        let draw = doc.add_object(Stream::new(dictionary! {}, format!("q {w} 0 0 {h} 0 0 cm /Im0 Do Q").into_bytes()));
        kids.push(Object::Reference(doc.add_object(dictionary! {
            "Type" => "Page", "Parent" => tree, "Contents" => draw,
            "MediaBox" => vec![0.into(), 0.into(), w.into(), h.into()],
            "Resources" => dictionary! { "XObject" => dictionary! { "Im0" => img } },
        })));
    }
    let count = kids.len() as i64;
    doc.objects.insert(tree, Object::Dictionary(dictionary! { "Type" => "Pages", "Kids" => kids, "Count" => count }));
    let root = doc.add_object(dictionary! { "Type" => "Catalog", "Pages" => tree });
    let info = doc.add_object(dictionary! { "Title" => text(title), "Producer" => Object::string_literal("FluidCamera") });
    doc.trailer.set("Root", root);
    doc.trailer.set("Info", info);
    let id: [u8; 16] = rand::random();
    let id = Object::String(id.to_vec(), lopdf::StringFormat::Hexadecimal);
    doc.trailer.set("ID", vec![id.clone(), id]);
    if let Some(pw) = password {
        let key: [u8; 32] = rand::random();
        let filter: Arc<dyn lopdf::encryption::crypt_filters::CryptFilter> = Arc::new(lopdf::encryption::crypt_filters::Aes256CryptFilter);
        let v = lopdf::EncryptionVersion::V5 {
            encrypt_metadata: true,
            crypt_filters: BTreeMap::from([(b"StdCF".to_vec(), filter)]),
            file_encryption_key: &key,
            stream_filter: b"StdCF".to_vec(),
            string_filter: b"StdCF".to_vec(),
            owner_password: pw,
            user_password: pw,
            permissions: lopdf::Permissions::all(),
        };
        let state = lopdf::EncryptionState::try_from(v).context("couldn't set the PDF password")?;
        doc.encrypt(&state).context("couldn't encrypt the PDF")?;
    }
    let mut out = vec![];
    doc.save_to(&mut out)?;
    Ok(out)
}

/// Any language's text in the form PDF wants (UTF-16 with a mark in front).
fn text(t: &str) -> Object {
    let mut b = vec![0xFE, 0xFF];
    t.encode_utf16().for_each(|c| b.extend(c.to_be_bytes()));
    Object::String(b, lopdf::StringFormat::Hexadecimal)
}

#[cfg(test)]
mod tests {
    use super::*;

    const PAPER: Quad = [(0.36, 0.12), (0.62, 0.15), (0.64, 0.90), (0.33, 0.86)];
    /// A sheet of paper with lines of "text" on a dark desk, lit from the left.
    fn desk() -> Rgb {
        let mut p = Rgb::new(960, 540, [90, 60, 40]);
        let m = square_to_quad(&PAPER.map(|(x, y)| (x * 960.0, y * 540.0)));
        for v in 0..1400 {
            for u in 0..1200 {
                let (a, b) = (u as f32 / 1200.0, v as f32 / 1400.0);
                let k = m[6] * a + m[7] * b + 1.0;
                let (x, y) = ((m[0] * a + m[1] * b + m[2]) / k, (m[3] * a + m[4] * b + m[5]) / k);
                let ink = (v / 70) % 2 == 1 && (0.15..0.85).contains(&a) && (0.1..0.9).contains(&b);
                let light = 1.0 - a * 0.35;
                let c = if ink { 50.0 } else { 240.0 } * light;
                p.put(x as u32, y as u32, [c as u8; 3]);
            }
        }
        p
    }

    #[test]
    fn finds_a_page_on_a_desk() {
        let q = find_in(&desk()).expect("a page");
        for (a, b) in q.iter().zip(PAPER) {
            assert!(dist(*a, b) < 0.04, "{q:?}");
        }
        assert!(valid(&q));
    }

    #[test]
    fn sees_no_page_where_there_is_none() {
        assert!(find_in(&Rgb::new(640, 360, [120; 3])).is_none());
        let mut p = Rgb::new(640, 360, [200; 3]);
        (0..640).for_each(|x| (0..60).for_each(|y| p.put(x, y, [30; 3])));
        assert!(find_in(&p).is_none(), "a wall is not a page");
    }

    #[test]
    fn straightening_puts_corners_in_the_corners() {
        let s = straighten(&desk(), &PAPER);
        assert!(s.h > s.w);
        assert!(s.at(4, 4)[0] > 150 && s.at(s.w - 5, s.h - 5)[0] > 120);
        assert!(s.at(s.w / 2, (s.h as f32 * 0.175) as u32)[0] < 120, "a line of text");
    }

    #[test]
    fn cleaning_evens_out_the_light() {
        let s = straighten(&desk(), &PAPER);
        for st in [Style::Auto, Style::Bw] {
            let c = clean(&s, st);
            assert!(c.at(12, 12)[0] > 235 && c.at(c.w - 12, 12)[0] > 235, "{st:?}: paper is white on both sides");
            assert!(c.at(c.w / 2, (c.h as f32 * 0.175) as u32)[0] < 90, "{st:?}: ink stays dark");
        }
        let g = clean(&Rgb::new(4, 4, [200, 10, 10]), Style::Gray).at(1, 1);
        assert!(g[0] == g[1] && g[1] == g[2]);
    }

    #[test]
    fn crossed_corners_are_refused() {
        assert!(valid(&WHOLE));
        assert!(!valid(&[(0.0, 0.0), (1.0, 1.0), (1.0, 0.0), (0.0, 1.0)]));
    }

    #[test]
    fn pdf_has_every_page_and_the_password_works() {
        let mut page = Page::new(&desk(), Some(PAPER)).unwrap();
        page.turns = 1;
        let r = page.render().unwrap();
        assert!(r.w > r.h);
        let pages = [r.clone(), r];
        let plain = pdf(&pages, "Scan 2026-12-23", None).unwrap();
        assert_eq!(Document::load_mem(&plain).unwrap().get_pages().len(), 2);
        let locked = pdf(&pages, "Scan", Some("made-up words 7")).unwrap();
        assert!(!locked.windows(4).any(|w| w == [0xFF, 0xD8, 0xFF, 0xE0]), "the pictures must not be readable");
        let open = |pw: &str| Document::load_mem_with_options(&locked, lopdf::LoadOptions::with_password(pw));
        assert!(open("wrong").is_err());
        assert_eq!(open("made-up words 7").unwrap().get_pages().len(), 2);
    }
}
