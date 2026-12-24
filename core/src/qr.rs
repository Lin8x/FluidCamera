//! Reads QR codes from camera frames, on this computer only.
use crate::frame::Frame;

/// The text of the first QR code in view.
pub fn read(f: &Frame) -> Option<String> {
    let (d, s) = f.luma();
    let (w, h) = (f.width() as usize, f.height() as usize);
    // Big frames are read at half size first: quicker, and enough for a code held up to the camera.
    let steps: &[usize] = if w > 1400 { &[2, 1] } else { &[1] };
    steps.iter().find_map(|&k| {
        let mut img = rqrr::PreparedImage::prepare_from_greyscale(w / k, h / k, |x, y| d[y * k * s + x * k]);
        img.detect_grids().into_iter().find_map(|g| g.decode().ok()).map(|(_, t)| t).filter(|t| !t.is_empty())
    })
}

/// A web address that is safe to offer to open, or None for anything else.
pub fn link(t: &str) -> Option<&str> {
    let t = t.trim();
    let l = t.to_ascii_lowercase();
    ((l.starts_with("https://") || l.starts_with("http://")) && !t.contains(char::is_whitespace) && t.len() < 2048).then_some(t)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::frame::tests::test_frame;

    #[test]
    fn reads_a_code() {
        let code = qrcode::QrCode::new("https://example.org/menu").unwrap();
        let (n, cells) = (code.width() as u32, code.to_colors());
        let f = test_frame(640, 360, |x, y| {
            let (mx, my) = (x.wrapping_sub(200) / 8, y.wrapping_sub(60) / 8);
            if mx < n && my < n && cells[(my * n + mx) as usize] == qrcode::Color::Dark { 20 } else { 230 }
        });
        assert_eq!(read(&f).as_deref(), Some("https://example.org/menu"));
        assert_eq!(read(&test_frame(640, 360, |x, y| (x ^ y) as u8)), None);
    }

    #[test]
    fn only_web_links_can_be_opened() {
        assert_eq!(link(" https://example.org/menu "), Some("https://example.org/menu"));
        for bad in ["javascript:alert(1)", "file:///etc/passwd", "WIFI:S:x;;", "https://a b"] {
            assert_eq!(link(bad), None);
        }
    }
}
