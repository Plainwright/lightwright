// Shortened from craft-libs (crates/develop/src/local.rs, the fast guided filter of He and Sun, 2015) by the ArtCraft Team, used under the MIT License. See NOTICE.
//! How bright the surroundings of every pixel are, without looking across edges: Shadows and Highlights follow it, so a dark tree against
//! the sky opens up and gets no glowing rim. It is measured once, on a small copy, and read at any size, so the finished photo matches
//! what was on the screen.
use crate::photo::{Photo, luminance};
use rayon::prelude::*;

const SIDE: usize = 512;

/// How big a step in light, in stops squared, counts as an edge: for shadows and highlights, and for clarity.
const EDGE: f32 = 0.35;
const SOFT_EDGE: f32 = 0.8;

/// Middle grey, in linear light.
pub const GREY: f32 = 0.18;

pub fn stops(y: f32) -> f32 {
    (y.max(1e-7) / GREY).log2()
}

pub struct Base {
    width: usize,
    height: usize,
    slope: Vec<f32>,
    level: Vec<f32>,
}

/// The two measures of a picture's surroundings that the sliders need.
pub struct Bases {
    pub base: Base,
    pub middle: Base,
}

impl Bases {
    pub fn of(photo: &Photo) -> Bases {
        let step = 1.max((photo.width.max(photo.height) + SIDE - 1) / SIDE);
        let (w, h) = (photo.width.div_ceil(step), photo.height.div_ceil(step));
        let mut p = vec![0f32; w * h];
        p.par_chunks_mut(w).enumerate().for_each(|(y, out)| {
            let mut row = vec![[0f32; 3]; photo.width];
            let mut alpha = vec![0u32; photo.width];
            let mut n = 0;
            for yy in y * step..((y + 1) * step).min(photo.height) {
                photo.row(yy, &mut row, &mut alpha);
                for (o, part) in out.iter_mut().zip(row.chunks(step)) {
                    *o += part.iter().map(|c| stops(luminance(*c))).sum::<f32>() / part.len() as f32;
                }
                n += 1;
            }
            out.iter_mut().for_each(|o| *o /= n as f32);
        });
        let sigma = (0.015 * w.max(h) as f32).max(1.0);
        let mean = blur(&p, w, h, sigma);
        let square = blur(&p.iter().map(|v| v * v).collect::<Vec<_>>(), w, h, sigma);
        let of = |edge: f32| {
            let a: Vec<f32> = square.iter().zip(&mean).map(|(s, m)| { let v = (s - m * m).max(0.0); v / (v + edge) }).collect();
            let b: Vec<f32> = mean.iter().zip(&a).map(|(m, a)| m - a * m).collect();
            Base { width: w, height: h, slope: blur(&a, w, h, sigma), level: blur(&b, w, h, sigma) }
        };
        Bases { base: of(EDGE), middle: of(SOFT_EDGE) }
    }
}

impl Base {
    /// The slope and the level for each pixel of row `y` of `rows`, stretched over `out`.
    pub fn row(&self, y: usize, rows: usize, out: &mut [[f32; 2]]) {
        let columns = out.len();
        let fy = ((y as f32 + 0.5) * self.height as f32 / rows as f32 - 0.5).clamp(0.0, self.height as f32 - 1.0);
        let y0 = fy as usize;
        let y1 = (y0 + 1).min(self.height - 1);
        let ty = fy - y0 as f32;
        // Down first, so that only the way across is left for every pixel.
        let line: Vec<[f32; 2]> = (0..self.width)
            .map(|x| {
                let (i, j) = (y0 * self.width + x, y1 * self.width + x);
                [self.slope[i] + (self.slope[j] - self.slope[i]) * ty, self.level[i] + (self.level[j] - self.level[i]) * ty]
            })
            .collect();
        let step = self.width as f32 / columns as f32;
        for (x, o) in out.iter_mut().enumerate() {
            let fx = ((x as f32 + 0.5) * step - 0.5).clamp(0.0, self.width as f32 - 1.0);
            let x0 = fx as usize;
            let x1 = (x0 + 1).min(self.width - 1);
            let t = fx - x0 as f32;
            *o = [line[x0][0] + (line[x1][0] - line[x0][0]) * t, line[x0][1] + (line[x1][1] - line[x0][1]) * t];
        }
    }
}

/// Three box blurs, which together are as good as a Gaussian one.
fn blur(p: &[f32], w: usize, h: usize, sigma: f32) -> Vec<f32> {
    let r = ((sigma * 0.94).round() as usize).max(1);
    let mut from = p.to_vec();
    let mut to = vec![0f32; p.len()];
    for _ in 0..3 {
        for y in 0..h { line(&from, &mut to, y * w, 1, w, r) }
        for x in 0..w { line(&to, &mut from, x, w, h, r) }
    }
    from
}

/// The mean of 2r + 1 values around each of `n`, the ones at the ends repeated.
pub fn line(from: &[f32], to: &mut [f32], start: usize, step: usize, n: usize, r: usize) {
    let at = |i: isize| from[start + i.clamp(0, n as isize - 1) as usize * step] as f64;
    let r = r as isize;
    let share = 1.0 / (2 * r + 1) as f64;
    let mut sum: f64 = (-r..=r).map(at).sum();
    for i in 0..n as isize {
        to[start + i as usize * step] = (sum * share) as f32;
        sum += at(i + r + 1) - at(i - r);
    }
}
