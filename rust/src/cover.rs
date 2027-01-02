//! How much of a mask lies on each pixel, from 0 to 1.

/// Numbers per mask, in this order: what kind, from (x, y), to (x, y), wide, high, the angle in degrees, and whether it is inverted.
pub const NUMBERS: usize = 9;

/// The side of the square sheet a brush paints on.
pub const SHEET: usize = 768;

pub struct Cover<'a> {
    kind: u8,
    from: [f32; 2],
    dx: f32,
    dy: f32,
    long: f32,
    wide: f32,
    high: f32,
    cos: f32,
    sin: f32,
    invert: bool,
    sheet: Option<&'a [f32]>,
}

/// 0 below `from`, 1 above `to`, and a smooth slope between.
#[inline]
pub fn smooth(from: f32, to: f32, x: f32) -> f32 {
    let t = ((x - from) / (to - from)).clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

impl<'a> Cover<'a> {
    pub fn new(n: &[f32], sheet: Option<&'a [f32]>) -> Self {
        let (dx, dy) = (n[3] - n[1], n[4] - n[2]);
        let angle = n[7].to_radians();
        Cover {
            kind: n[0] as u8, from: [n[1], n[2]], dx, dy, long: (dx * dx + dy * dy).max(1e-8), wide: n[5].max(1e-4), high: n[6].max(1e-4),
            cos: angle.cos(), sin: angle.sin(), invert: n[8] != 0.0, sheet: sheet.filter(|s| s.len() >= SHEET * SHEET),
        }
    }

    #[inline]
    pub fn at(&self, u: f32, v: f32) -> f32 {
        let a = match self.kind {
            0 => 1.0 - smooth(0.0, 1.0, ((u - self.from[0]) * self.dx + (v - self.from[1]) * self.dy) / self.long),
            1 => {
                let (x, y) = (u - self.from[0], v - self.from[1]);
                let a = (x * self.cos + y * self.sin) / self.wide;
                let b = (y * self.cos - x * self.sin) / self.high;
                1.0 - smooth(0.35, 1.0, (a * a + b * b).sqrt())
            }
            _ => self.sheet.map_or(0.0, |s| painted(s, u, v)),
        };
        if self.invert { 1.0 - a } else { a }
    }

    /// Row `y` into `out`; true when there is anything on it. `way` leads from the picture's pixels to the photo.
    pub fn row(&self, way: &[f32; 6], y: usize, out: &mut [f32]) -> bool {
        let py = y as f32 + 0.5;
        let mut any = false;
        for (x, o) in out.iter_mut().enumerate() {
            let px = x as f32 + 0.5;
            *o = self.at(way[0] + way[1] * px + way[2] * py, way[3] + way[4] * px + way[5] * py);
            any |= *o > 0.002;
        }
        any
    }
}

fn painted(sheet: &[f32], u: f32, v: f32) -> f32 {
    let x = (u * SHEET as f32 - 0.5).clamp(0.0, SHEET as f32 - 1.001);
    let y = (v * SHEET as f32 - 0.5).clamp(0.0, SHEET as f32 - 1.001);
    let (i, j) = (x as usize, y as usize);
    let k = j * SHEET + i;
    let top = sheet[k] + (sheet[k + 1] - sheet[k]) * (x - i as f32);
    let low = sheet[k + SHEET] + (sheet[k + SHEET + 1] - sheet[k + SHEET]) * (x - i as f32);
    top + (low - top) * (y - j as f32)
}
