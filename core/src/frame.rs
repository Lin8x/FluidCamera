//! One picture from a camera, and everything that is done to pixels before they are shown or saved.
//!
//! Frames are I420 (full brightness, half-size colour), the format every encoder and the GPU preview
//! take without another conversion. A frame is shared, never copied, until something has to change it.
use anyhow::{Context, Result, anyhow};
use gst_video::prelude::*;
use gst_video::{VideoFormat, VideoFrame, VideoInfo, video_frame::Readable};
use std::sync::Arc;

/// The shapes a picture can have, as width : height. The first is the default.
pub const SHAPES: [(u32, u32); 4] = [(16, 9), (4, 3), (1, 1), (9, 16)];

pub struct Frame {
    pub vf: VideoFrame<Readable>,
    /// When it was taken, on the system clock that every pipeline here shares.
    pub t: gst::ClockTime,
}

/// The two sliders and warmth, 0..=100 with 50 as "leave it alone".
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Adjust {
    pub brightness: u8,
    pub contrast: u8,
    pub warmth: u8,
}
impl Default for Adjust {
    fn default() -> Self {
        Self { brightness: 50, contrast: 50, warmth: 50 }
    }
}
impl Adjust {
    pub fn neutral(&self) -> bool {
        *self == Self::default()
    }
    /// Brightness and contrast as one lookup table for the brightness plane.
    fn luma_table(&self) -> [u8; 256] {
        let b = (self.brightness as f32 - 50.0) * 1.6;
        let c = if self.contrast >= 50 { 1.0 + (self.contrast as f32 - 50.0) / 50.0 } else { 0.4 + self.contrast as f32 / 50.0 * 0.6 };
        std::array::from_fn(|i| ((i as f32 - 128.0) * c + 128.0 + b).round().clamp(0.0, 255.0) as u8)
    }
    /// How far the blue and red colour planes move: warm takes blue away and adds red.
    fn chroma_shift(&self) -> (i16, i16) {
        let w = self.warmth as i16 - 50;
        (-w * 2 / 3, w / 2)
    }
}

impl Frame {
    pub fn new(buffer: gst::Buffer, info: &VideoInfo, t: gst::ClockTime) -> Result<Arc<Self>> {
        let vf = VideoFrame::from_buffer_readable(buffer, info).map_err(|_| anyhow!("unreadable frame"))?;
        Ok(Arc::new(Self { vf, t }))
    }
    pub fn width(&self) -> u32 {
        self.vf.width()
    }
    pub fn height(&self) -> u32 {
        self.vf.height()
    }

    /// The same picture with brightness, contrast and warmth applied, or itself when nothing changes.
    pub fn adjusted(self: &Arc<Self>, a: Adjust) -> Result<Arc<Self>> {
        if a.neutral() {
            return Ok(self.clone());
        }
        let info = self.vf.info().clone();
        let mut out = blank(&info)?;
        let table = a.luma_table();
        let (du, dv) = a.chroma_shift();
        map_plane(&self.vf, &mut out, 0, |v| table[v as usize]);
        map_plane(&self.vf, &mut out, 1, |v| (v as i16 + du).clamp(0, 255) as u8);
        map_plane(&self.vf, &mut out, 2, |v| (v as i16 + dv).clamp(0, 255) as u8);
        Self::new(out.into_buffer(), &info, self.t)
    }

    /// Red, green, blue bytes, for work that isn't time-critical.
    pub fn to_rgb(&self) -> Result<Rgb> {
        let (w, h) = (self.width(), self.height());
        let out = VideoInfo::builder(VideoFormat::Rgb, w, h).fps(self.vf.info().fps()).build()?;
        let conv = gst_video::VideoConverter::new(self.vf.info(), &out, None)?;
        let mut dst = blank(&out)?;
        conv.frame(&self.vf, &mut dst);
        let stride = dst.plane_stride()[0] as usize;
        let data = dst.plane_data(0).map_err(|e| anyhow!("{e}"))?;
        let mut px = Vec::with_capacity((w * h * 3) as usize);
        for row in data.chunks(stride).take(h as usize) {
            px.extend_from_slice(&row[..w as usize * 3]);
        }
        Ok(Rgb { w, h, px })
    }

    /// The brightness plane, as (bytes, bytes per row).
    pub fn luma(&self) -> (&[u8], usize) {
        (self.vf.plane_data(0).unwrap_or(&[]), self.vf.plane_stride()[0] as usize)
    }
}

/// A new, writable frame.
pub fn blank(info: &VideoInfo) -> Result<VideoFrame<gst_video::video_frame::Writable>> {
    let buf = gst::Buffer::with_size(info.size()).context("out of memory")?;
    VideoFrame::from_buffer_writable(buf, info).map_err(|_| anyhow!("unwritable frame"))
}

fn map_plane(src: &VideoFrame<Readable>, dst: &mut VideoFrame<gst_video::video_frame::Writable>, p: u32, f: impl Fn(u8) -> u8) {
    let (ss, ds) = (src.plane_stride()[p as usize] as usize, dst.plane_stride()[p as usize] as usize);
    let w = src.comp_width(p) as usize;
    let h = src.comp_height(p) as usize;
    let (Ok(s), Ok(d)) = (src.plane_data(p), dst.plane_data_mut(p)) else { return };
    for (a, b) in s.chunks(ss).zip(d.chunks_mut(ds)).take(h) {
        for (x, y) in a[..w].iter().zip(&mut b[..w]) {
            *y = f(*x);
        }
    }
}

/// An 8-bit RGB picture.
#[derive(Clone, PartialEq, Eq, Debug)]
pub struct Rgb {
    pub w: u32,
    pub h: u32,
    pub px: Vec<u8>,
}
impl Rgb {
    pub fn new(w: u32, h: u32, fill: [u8; 3]) -> Self {
        Self { w, h, px: fill.repeat((w * h) as usize) }
    }
    #[inline]
    pub fn at(&self, x: u32, y: u32) -> [u8; 3] {
        let i = ((y * self.w + x) * 3) as usize;
        [self.px[i], self.px[i + 1], self.px[i + 2]]
    }
    #[inline]
    pub fn put(&mut self, x: u32, y: u32, c: [u8; 3]) {
        let i = ((y * self.w + x) * 3) as usize;
        self.px[i..i + 3].copy_from_slice(&c);
    }
    pub fn from_file(path: &std::path::Path) -> Result<Self> {
        let i = image::ImageReader::open(path)?.with_guessed_format()?.decode()?.into_rgb8();
        Ok(Self { w: i.width(), h: i.height(), px: i.into_raw() })
    }
    /// A copy no wider or taller than `max`, averaged so small text stays readable.
    pub fn shrunk(&self, max: u32) -> Self {
        let long = self.w.max(self.h);
        if long <= max {
            return self.clone();
        }
        let (w, h) = ((self.w * max / long).max(1), (self.h * max / long).max(1));
        let img = image::RgbImage::from_raw(self.w, self.h, self.px.clone()).expect("size matches");
        let s = image::imageops::thumbnail(&img, w, h);
        Self { w, h, px: s.into_raw() }
    }
    pub fn turned(&self) -> Self {
        let mut o = Self::new(self.h, self.w, [0; 3]);
        for y in 0..self.h {
            for x in 0..self.w {
                o.put(self.h - 1 - y, x, self.at(x, y));
            }
        }
        o
    }
}

/// How the second camera is shown.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Default)]
pub enum Dual {
    #[default]
    Off,
    Inset,
    Side,
}

/// What part of the camera's picture is kept, and how two cameras are put together.
#[derive(Clone, Copy, Debug, PartialEq, Default)]
pub struct Look {
    /// Index into [`SHAPES`].
    pub shape: usize,
    pub zoom: f64,
    pub dual: Dual,
}

/// The largest picture of this shape that fits in a w×h camera picture (even sizes, as encoders need).
pub fn shaped(w: u32, h: u32, shape: (u32, u32)) -> (u32, u32) {
    let (sw, sh) = shape;
    let (a, b) = if w * sh > h * sw { (h * sw / sh, h) } else { (w, w * sh / sw) };
    ((a & !1).max(2), (b & !1).max(2))
}

/// The centred part of a w×h picture that fills `to` (width, height) at this zoom: x, y, width, height.
pub fn crop(w: u32, h: u32, to: (u32, u32), zoom: f64) -> (i32, i32, i32, i32) {
    let (cw, ch) = {
        let r = to.0 as f64 / to.1 as f64;
        if w as f64 / h as f64 > r { (h as f64 * r, h as f64) } else { (w as f64, w as f64 / r) }
    };
    let z = zoom.clamp(1.0, 200.0);
    let cw = (((cw / z).round() as u32).clamp(4, w)) & !1;
    let ch = (((ch / z).round() as u32).clamp(4, h)) & !1;
    ((((w - cw) / 2) & !1) as i32, (((h - ch) / 2) & !1) as i32, cw as i32, ch as i32)
}

struct Placed {
    conv: gst_video::VideoConverter,
    key: Key,
}
type Key = (VideoInfo, VideoInfo, (i32, i32, i32, i32), (i32, i32, i32, i32));

/// Crops, zooms and combines camera frames into the picture that gets saved. Keeps its scalers between
/// frames, because setting one up costs more than using it.
#[derive(Default)]
pub struct Composer {
    a: Option<Placed>,
    b: Option<Placed>,
}

impl Composer {
    /// The picture to save, `out` pixels in size. Shares the camera's own frame when nothing has to change.
    pub fn compose(&mut self, main: &Arc<Frame>, second: Option<&Arc<Frame>>, look: Look, out: (u32, u32)) -> Result<Arc<Frame>> {
        let second = second.filter(|_| look.dual != Dual::Off);
        let whole = (0, 0, out.0 as i32, out.1 as i32);
        if second.is_none() && (main.width(), main.height()) == out && look.zoom <= 1.0 {
            return Ok(main.clone());
        }
        let mi = main.vf.info();
        let info = VideoInfo::builder(VideoFormat::I420, out.0, out.1).colorimetry(&mi.colorimetry()).fps(mi.fps()).build()?;
        let mut dst = blank(&info)?;
        match (look.dual, second) {
            (Dual::Side, Some(s)) => {
                let half = (whole.2 / 2) & !1;
                fill(&mut dst, whole, 16);
                place(&mut self.a, main, &mut dst, (0, 0, half - 2, whole.3), look.zoom)?;
                place(&mut self.b, s, &mut dst, (half + 2, 0, whole.2 - half - 2, whole.3), 1.0)?;
            }
            (_, s) => {
                place(&mut self.a, main, &mut dst, whole, look.zoom)?;
                if let Some(s) = s {
                    let (x, y, w, h) = inset(out);
                    fill(&mut dst, (x - 2, y - 2, w + 4, h + 4), 235);
                    place(&mut self.b, s, &mut dst, (x, y, w, h), 1.0)?;
                }
            }
        }
        Frame::new(dst.into_buffer(), &info, main.t)
    }
}

/// Where the second camera's small picture goes: 27 % wide, near the top right corner.
pub fn inset(out: (u32, u32)) -> (i32, i32, i32, i32) {
    let w = (out.0 as i32 * 27 / 100) & !1;
    let h = (w * 9 / 16) & !1;
    let x = (out.0 as i32 - w - out.0 as i32 * 3 / 100) & !1;
    (x, ((out.1 as i32 * 5 / 100) & !1).max(2), w, h)
}

fn place(slot: &mut Option<Placed>, src: &Arc<Frame>, dst: &mut VideoFrame<gst_video::video_frame::Writable>, to: (i32, i32, i32, i32), zoom: f64) -> Result<()> {
    let from = crop(src.width(), src.height(), (to.2 as u32, to.3 as u32), zoom);
    let key = (src.vf.info().clone(), dst.info().clone(), from, to);
    if slot.as_ref().is_none_or(|p| p.key != key) {
        let mut c = gst_video::VideoConverterConfig::new();
        c.set_src_x(from.0);
        c.set_src_y(from.1);
        c.set_src_width(Some(from.2));
        c.set_src_height(Some(from.3));
        c.set_dest_x(to.0);
        c.set_dest_y(to.1);
        c.set_dest_width(Some(to.2));
        c.set_dest_height(Some(to.3));
        c.set_fill_border(false);
        c.set_resampler_method(gst_video::VideoResamplerMethod::Linear);
        c.set_threads(2);
        *slot = Some(Placed { conv: gst_video::VideoConverter::new(&key.0, &key.1, Some(c))?, key });
    }
    slot.as_ref().expect("just set").conv.frame(&src.vf, dst);
    Ok(())
}

/// Fills a box with one grey level (even coordinates).
fn fill(dst: &mut VideoFrame<gst_video::video_frame::Writable>, r: (i32, i32, i32, i32), level: u8) {
    let (w, h) = (dst.width() as i32, dst.height() as i32);
    let (x0, y0) = (r.0.max(0), r.1.max(0));
    let (x1, y1) = ((r.0 + r.2).min(w), (r.1 + r.3).min(h));
    for p in 0..3u32 {
        let (d, v) = if p == 0 { (1, level) } else { (2, 128) };
        let stride = dst.plane_stride()[p as usize] as usize;
        let Ok(data) = dst.plane_data_mut(p) else { return };
        for row in data.chunks_mut(stride).skip((y0 / d) as usize).take(((y1 - y0) / d) as usize) {
            row[(x0 / d) as usize..(x1 / d) as usize].fill(v);
        }
    }
}

/// A photo frame ready to be put on video: the see-through picture as planes, blended row by row.
pub struct Stamp {
    planes: [Vec<u8>; 4],
    size: (u32, u32),
}
impl Stamp {
    /// `rgba` is w×h pixels; `like` gives the colour encoding to match.
    pub fn new(rgba: Vec<u8>, w: u32, h: u32, like: &VideoInfo) -> Result<Self> {
        let i = VideoInfo::builder(VideoFormat::Rgba, w, h).build()?;
        let o = VideoInfo::builder(VideoFormat::A420, w, h).colorimetry(&like.colorimetry()).build()?;
        let src = VideoFrame::from_buffer_readable(gst::Buffer::from_mut_slice(rgba), &i).map_err(|_| anyhow!("bad overlay"))?;
        let mut dst = blank(&o)?;
        gst_video::VideoConverter::new(&i, &o, None)?.frame(&src, &mut dst);
        let planes = std::array::from_fn(|p| {
            let (stride, w, h) = (dst.plane_stride()[p] as usize, dst.comp_width(p as u32) as usize, dst.comp_height(p as u32) as usize);
            let d = dst.plane_data(p as u32).unwrap_or(&[]);
            d.chunks(stride).take(h).flat_map(|r| &r[..w]).copied().collect()
        });
        Ok(Self { planes, size: (w, h) })
    }
    pub fn size(&self) -> (u32, u32) {
        self.size
    }
    pub fn put_on(&self, f: &Arc<Frame>) -> Result<Arc<Frame>> {
        let info = f.vf.info().clone();
        if (info.width(), info.height()) != self.size {
            return Ok(f.clone());
        }
        let mut out = blank(&info)?;
        f.vf.copy(&mut out)?;
        let w = self.size.0 as usize;
        for p in 0..3usize {
            let (pw, step) = if p == 0 { (w, 1) } else { (w.div_ceil(2), 2) };
            let stride = out.plane_stride()[p] as usize;
            let Ok(d) = out.plane_data_mut(p as u32) else { continue };
            for (y, (row, s)) in d.chunks_mut(stride).zip(self.planes[p].chunks_exact(pw)).enumerate() {
                let a = &self.planes[3][(y * step * w).min(self.planes[3].len() - w)..];
                for x in 0..pw {
                    let a = a[x * step] as u32;
                    if a != 0 {
                        row[x] = ((s[x] as u32 * a + row[x] as u32 * (255 - a) + 127) / 255) as u8;
                    }
                }
            }
        }
        Frame::new(out.into_buffer(), &info, f.t)
    }
}

/// Puts a see-through picture (RGBA, the size of `img`) on top. This is how photo frames are saved.
pub fn overlay(img: &mut Rgb, rgba: &[u8]) {
    for (d, s) in img.px.chunks_exact_mut(3).zip(rgba.chunks_exact(4)) {
        let a = s[3] as u32;
        for i in 0..3 {
            d[i] = ((s[i] as u32 * a + d[i] as u32 * (255 - a) + 127) / 255) as u8;
        }
    }
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;

    /// A frame of one colour, or with `f(x, y)` as its brightness.
    pub fn test_frame(w: u32, h: u32, f: impl Fn(u32, u32) -> u8) -> Arc<Frame> {
        gst::init().unwrap();
        let info = VideoInfo::builder(VideoFormat::I420, w, h).fps(gst::Fraction::new(30, 1)).build().unwrap();
        let mut vf = blank(&info).unwrap();
        let s = vf.plane_stride()[0] as usize;
        for (y, row) in vf.plane_data_mut(0).unwrap().chunks_mut(s).take(h as usize).enumerate() {
            for (x, v) in row[..w as usize].iter_mut().enumerate() {
                *v = f(x as u32, y as u32);
            }
        }
        for p in 1..3 {
            vf.plane_data_mut(p).unwrap().fill(128);
        }
        Frame::new(vf.into_buffer(), &info, gst::ClockTime::ZERO).unwrap()
    }
    fn y(f: &Frame, px: usize, py: usize) -> u8 {
        let (d, s) = f.luma();
        d[py * s + px]
    }

    #[test]
    fn shapes_fit_inside_the_camera_picture() {
        assert_eq!(shaped(1920, 1080, SHAPES[0]), (1920, 1080));
        assert_eq!(shaped(1920, 1080, SHAPES[1]), (1440, 1080));
        assert_eq!(shaped(1920, 1080, SHAPES[2]), (1080, 1080));
        assert_eq!(shaped(1920, 1080, SHAPES[3]), (606, 1080));
        assert_eq!(shaped(640, 480, SHAPES[0]), (640, 360));
    }

    #[test]
    fn crop_is_centred_and_survives_200x() {
        assert_eq!(crop(1920, 1080, (1920, 1080), 1.0), (0, 0, 1920, 1080));
        assert_eq!(crop(1920, 1080, (1920, 1080), 2.0), (480, 270, 960, 540));
        assert_eq!(crop(1920, 1080, (1080, 1080), 1.0), (420, 0, 1080, 1080));
        for s in SHAPES {
            for z in [0.0, 1.0, 3.7, 200.0, 9e9] {
                let (x, y, w, h) = crop(640, 480, s, z);
                assert!(w >= 4 && h >= 4 && x >= 0 && y >= 0 && x + w <= 640 && y + h <= 480, "{s:?} {z}");
            }
        }
    }

    #[test]
    fn untouched_frames_are_shared_not_copied() {
        let f = test_frame(320, 180, |_, _| 90);
        assert!(Arc::ptr_eq(&f, &f.adjusted(Adjust::default()).unwrap()));
        let look = Look { zoom: 1.0, ..Default::default() };
        assert!(Arc::ptr_eq(&f, &Composer::default().compose(&f, None, look, (320, 180)).unwrap()));
    }

    #[test]
    fn sliders_change_the_picture_the_right_way() {
        let f = test_frame(64, 64, |x, _| if x < 32 { 60 } else { 200 });
        let b = f.adjusted(Adjust { brightness: 70, ..Default::default() }).unwrap();
        assert!(y(&b, 5, 5) > 60 && y(&b, 40, 5) > 200);
        let c = f.adjusted(Adjust { contrast: 80, ..Default::default() }).unwrap();
        assert!(y(&c, 5, 5) < 60 && y(&c, 40, 5) > 200);
        let w = f.adjusted(Adjust { warmth: 90, ..Default::default() }).unwrap();
        let rgb = w.to_rgb().unwrap().at(40, 5);
        assert!(rgb[0] > rgb[2], "warm means more red than blue: {rgb:?}");
    }

    #[test]
    fn zoom_shows_the_middle() {
        let f = test_frame(320, 180, |x, _| if (80..240).contains(&x) { 200 } else { 20 });
        let look = Look { zoom: 2.0, ..Default::default() };
        let o = Composer::default().compose(&f, None, look, (320, 180)).unwrap();
        assert!(y(&o, 4, 90) > 180 && y(&o, 315, 90) > 180);
    }

    #[test]
    fn two_cameras_are_placed_as_shown() {
        let a = test_frame(320, 180, |_, _| 50);
        let b = test_frame(320, 180, |_, _| 200);
        let mut c = Composer::default();
        let o = c.compose(&a, Some(&b), Look { zoom: 1.0, dual: Dual::Inset, shape: 0 }, (320, 180)).unwrap();
        let (x, yy, w, h) = inset((320, 180));
        assert!(y(&o, (x + w / 2) as usize, (yy + h / 2) as usize) > 180);
        assert!(y(&o, 20, 160) < 70);
        let o = c.compose(&a, Some(&b), Look { zoom: 1.0, dual: Dual::Side, shape: 0 }, (320, 180)).unwrap();
        assert!(y(&o, 60, 90) < 70 && y(&o, 260, 90) > 180);
    }

    #[test]
    fn stamps_match_the_overlay() {
        let f = test_frame(64, 32, |_, _| 128);
        let mut rgba = vec![0u8; 64 * 32 * 4];
        for px in rgba.chunks_exact_mut(4).take(64 * 8) {
            px.copy_from_slice(&[255, 255, 255, 255]);
        }
        let o = Stamp::new(rgba, 64, 32, f.vf.info()).unwrap().put_on(&f).unwrap();
        assert!(y(&o, 10, 3) > 225 && y(&o, 10, 20) == 128);
    }

    #[test]
    fn overlay_respects_transparency() {
        let mut p = Rgb::new(2, 1, [100, 100, 100]);
        overlay(&mut p, &[255, 0, 0, 255, 255, 0, 0, 0]);
        assert_eq!(p.px, vec![255, 0, 0, 100, 100, 100]);
    }
}
