//! A photo in memory, in linear light when it is read, however it is kept.

/// The brightest linear value a RAW photo keeps: three stops over white, so a blown-out sky can still be brought back.
pub const TOP: f32 = 8.0;

pub enum Pixels {
    /// 0xAARRGGBB in sRGB, as Android keeps a picture.
    Argb(Vec<u32>),
    /// The square root of linear sRGB over [`TOP`]: fine steps in the dark, where the eye and the sliders need them.
    Linear(Vec<[u16; 3]>),
}

pub struct Photo {
    pub width: usize,
    pub height: usize,
    pub pixels: Pixels,
}

fn table() -> &'static [f32; 256] {
    static T: std::sync::OnceLock<[f32; 256]> = std::sync::OnceLock::new();
    T.get_or_init(|| std::array::from_fn(|i| to_linear(i as f32 / 255.0)))
}

pub fn to_linear(v: f32) -> f32 {
    if v <= 0.04045 { v / 12.92 } else { ((v + 0.055) / 1.055).powf(2.4) }
}

pub fn to_encoded(v: f32) -> f32 {
    if v <= 0.0031308 { v * 12.92 } else { 1.055 * v.powf(1.0 / 2.4) - 0.055 }
}

/// Light from linear red, green and blue.
#[inline]
pub fn luminance(c: [f32; 3]) -> f32 {
    c[0] * 0.2126 + c[1] * 0.7152 + c[2] * 0.0722
}

#[inline]
pub fn pack(c: [f32; 3]) -> [u16; 3] {
    c.map(|v| ((v.max(0.0) / TOP).sqrt() * 65535.0 + 0.5).min(65535.0) as u16)
}

#[inline]
pub fn unpack(c: [u16; 3]) -> [f32; 3] {
    c.map(|v| { let s = v as f32 * (1.0 / 65535.0); s * s * TOP })
}

impl Photo {
    /// Row `y` in linear light into `out`, and how see-through it is into `alpha`, as the top byte of a colour.
    pub fn row(&self, y: usize, out: &mut [[f32; 3]], alpha: &mut [u32]) {
        let from = y * self.width;
        match &self.pixels {
            Pixels::Argb(p) => {
                let t = table();
                for ((o, a), c) in out.iter_mut().zip(alpha).zip(&p[from..from + self.width]) {
                    *o = [t[(c >> 16 & 255) as usize], t[(c >> 8 & 255) as usize], t[(c & 255) as usize]];
                    *a = c & 0xFF00_0000;
                }
            }
            Pixels::Linear(p) => {
                alpha.fill(0xFF00_0000);
                for (o, c) in out.iter_mut().zip(&p[from..from + self.width]) {
                    *o = unpack(*c);
                }
            }
        }
    }

    pub fn linear(&self, x: usize, y: usize) -> [f32; 3] {
        match &self.pixels {
            Pixels::Argb(p) => { let c = p[y * self.width + x]; let t = table(); [t[(c >> 16 & 255) as usize], t[(c >> 8 & 255) as usize], t[(c & 255) as usize]] }
            Pixels::Linear(p) => unpack(p[y * self.width + x]),
        }
    }

    /// The `width` by `height` picture whose pixel (x, y) lies at `way` on this photo: x = way[0] + way[1] x + way[2] y, and y with the next
    /// three, where 1 is the photo's longer side. Pixels that fall on pixels are copied; others are blended from the four around them.
    pub fn cut(&self, way: [f32; 6], width: usize, height: usize) -> Photo {
        use rayon::prelude::*;
        let long = self.width.max(self.height) as f64;
        let w = way.map(|v| v as f64 * long);
        let mut out = vec![[0u16; 3]; width * height];
        out.par_chunks_mut(width.max(1)).enumerate().for_each(|(y, row)| {
            for (x, o) in row.iter_mut().enumerate() {
                let (px, py) = (x as f64 + 0.5, y as f64 + 0.5);
                let sx = (w[0] + w[1] * px + w[2] * py - 0.5).clamp(0.0, (self.width - 1) as f64);
                let sy = (w[3] + w[4] * px + w[5] * py - 0.5).clamp(0.0, (self.height - 1) as f64);
                let (x0, y0) = (sx as usize, sy as usize);
                let (tx, ty) = ((sx - x0 as f64) as f32, (sy - y0 as f64) as f32);
                let near = |t: f32| !(0.01..=0.99).contains(&t);
                *o = if near(tx) && near(ty) {
                    pack(self.linear((sx + 0.5) as usize, (sy + 0.5) as usize))
                } else {
                    let (x1, y1) = ((x0 + 1).min(self.width - 1), (y0 + 1).min(self.height - 1));
                    let (a, b, c, d) = (self.linear(x0, y0), self.linear(x1, y0), self.linear(x0, y1), self.linear(x1, y1));
                    pack(std::array::from_fn(|i| {
                        let top = a[i] + (b[i] - a[i]) * tx;
                        let low = c[i] + (d[i] - c[i]) * tx;
                        top + (low - top) * ty
                    }))
                };
            }
        });
        Photo { width, height, pixels: Pixels::Linear(out) }
    }
}
