//! Noise and sharpness, which look at the pixels around each one. They are worked out once and kept, so the sliders for light stay quick.
//! The reach follows the size of the picture, so the screen shows what the saved photo gets.
use crate::photo::{Photo, Pixels, pack, to_linear};
use rayon::prelude::*;

/// Rows worked on together.
const BAND: usize = 128;

pub struct Detail { pub sharpen: f32, pub noise: f32, pub colour: f32 }

pub fn apply(photo: &Photo, d: &Detail) -> Photo {
    let (w, h) = (photo.width, photo.height);
    let long = w.max(h) as f32;
    let near = ((long * 0.0008).round() as usize).clamp(1, 6);
    let far = ((long * 0.003).round() as usize).clamp(2, 24);
    let fine = ((long * 0.0004).round() as usize).clamp(1, 4);
    let pad = 3 * far + 3 * near + 3 * fine;
    let bands: Vec<usize> = (0..h).step_by(BAND).collect();
    let work = |top: &usize| {
        let (y0, y1) = (top.saturating_sub(pad), (top + BAND + pad).min(h));
        let rows = y1 - y0;
        // Light and two differences of colour, spaced as the eye sees them.
        let mut light = vec![0f32; w * rows];
        let (mut red, mut blue) = (light.clone(), light.clone());
        let mut line = vec![[0f32; 3]; w];
        let mut alpha = vec![0u32; w * rows];
        for y in 0..rows {
            let at = y * w;
            photo.row(y0 + y, &mut line, &mut alpha[at..at + w]);
            for (x, c) in line.iter().enumerate() {
                let [r, g, b] = c.map(f32::sqrt);
                let y = 0.25 * r + 0.6 * g + 0.15 * b;
                (light[at + x], red[at + x], blue[at + x]) = (y, r - y, b - y);
            }
        }
        if d.colour > 0.0 {
            let k = d.colour * d.colour;
            for c in [&mut red, &mut blue] {
                let smooth = guided(&light, c, w, rows, far, 0.0004 + 0.012 * k);
                c.iter_mut().zip(smooth).for_each(|(c, s)| *c += (s - *c) * (d.colour * 1.6).min(1.0));
            }
        }
        if d.noise > 0.0 {
            let smooth = guided(&light, &light, w, rows, near, 0.00002 + 0.004 * d.noise * d.noise);
            light.iter_mut().zip(smooth).for_each(|(l, s)| *l += (s - *l) * (d.noise * 1.8).min(1.0));
        }
        if d.sharpen > 0.0 {
            let soft = boxed(&boxed(&light, w, rows, fine), w, rows, fine);
            let square: Vec<f32> = light.iter().zip(&soft).map(|(l, s)| (l - s) * (l - s)).collect();
            let edges = boxed(&square, w, rows, fine + 1);
            for ((l, s), e) in light.iter_mut().zip(soft).zip(edges) {
                // Flat areas hold only noise, and a strong edge would get a rim.
                let detail = *l - s;
                *l = (*l + d.sharpen * 2.2 * detail / (1.0 + detail.abs() * 9.0) * (e / (e + 0.000_02))).max(0.0);
            }
        }
        let first = (top - y0) * w;
        let n = w * (h - top).min(BAND);
        let colour = |i: usize| {
            let (y, r, b) = (light[i], red[i], blue[i]);
            let g = y - (0.25 * r + 0.15 * b) / 0.6;
            [y + r, g, y + b].map(|v| v.max(0.0).powi(2))
        };
        match photo.pixels {
            Pixels::Argb(_) => Part::Argb((first..first + n).map(|i| {
                let c = colour(i).map(byte);
                alpha[i] | (c[0] as u32) << 16 | (c[1] as u32) << 8 | c[2] as u32
            }).collect()),
            Pixels::Linear(_) => Part::Linear((first..first + n).map(|i| pack(colour(i))).collect()),
        }
    };
    // A few bands at a time are spread over the processors, so a big photo doesn't need twice the memory.
    let parts: Vec<Part> = bands.par_iter().map(work).collect();
    let pixels = match photo.pixels {
        Pixels::Argb(_) => Pixels::Argb(parts.into_iter().flat_map(|p| if let Part::Argb(p) = p { p } else { Vec::new() }).collect()),
        Pixels::Linear(_) => Pixels::Linear(parts.into_iter().flat_map(|p| if let Part::Linear(p) = p { p } else { Vec::new() }).collect()),
    };
    Photo { width: w, height: h, pixels }
}

enum Part { Argb(Vec<u32>), Linear(Vec<[u16; 3]>) }

/// Linear light to the nearest of the 256 steps of sRGB, so that a colour nothing was done to comes back as it was.
fn byte(v: f32) -> u8 {
    static T: std::sync::OnceLock<Vec<f32>> = std::sync::OnceLock::new();
    let middle = T.get_or_init(|| (0..255).map(|i| to_linear((i as f32 + 0.5) / 255.0)).collect());
    middle.partition_point(|m| *m <= v) as u8
}

/// `p` smoothed over `r` pixels, but not across the edges of `guide`: the guided filter of He and others (2010).
fn guided(guide: &[f32], p: &[f32], w: usize, h: usize, r: usize, edge: f32) -> Vec<f32> {
    let times = |a: &[f32], b: &[f32]| a.iter().zip(b).map(|(a, b)| a * b).collect::<Vec<_>>();
    let mg = boxed(guide, w, h, r);
    let mp = boxed(p, w, h, r);
    let both = boxed(&times(guide, p), w, h, r);
    let square = boxed(&times(guide, guide), w, h, r);
    let a: Vec<f32> = (0..p.len()).map(|i| (both[i] - mg[i] * mp[i]) / ((square[i] - mg[i] * mg[i]).max(0.0) + edge)).collect();
    let b: Vec<f32> = (0..p.len()).map(|i| mp[i] - a[i] * mg[i]).collect();
    let (a, b) = (boxed(&a, w, h, r), boxed(&b, w, h, r));
    (0..p.len()).map(|i| a[i] * guide[i] + b[i]).collect()
}

/// The mean of the square of 2r + 1 pixels around each one, the ones at the sides repeated.
fn boxed(p: &[f32], w: usize, h: usize, r: usize) -> Vec<f32> {
    let share = 1.0 / (2 * r + 1) as f32;
    let mut across = vec![0f32; p.len()];
    for (from, to) in p.chunks_exact(w).zip(across.chunks_exact_mut(w)) {
        let at = |i: isize| from[i.clamp(0, w as isize - 1) as usize];
        let mut sum: f64 = (-(r as isize)..=r as isize).map(|i| at(i) as f64).sum();
        for (x, o) in to.iter_mut().enumerate() {
            *o = sum as f32 * share;
            sum += (at((x + r + 1) as isize) - at(x as isize - r as isize)) as f64;
        }
    }
    // Whole rows at a time, which the processor does many pixels of at once.
    let mut out = vec![0f32; p.len()];
    let mut sum = vec![0f64; w];
    let row = |i: isize| { let y = i.clamp(0, h as isize - 1) as usize; &across[y * w..][..w] };
    for i in -(r as isize)..=r as isize { sum.iter_mut().zip(row(i)).for_each(|(s, v)| *s += *v as f64) }
    for y in 0..h {
        out[y * w..][..w].iter_mut().zip(&sum).for_each(|(o, s)| *o = *s as f32 * share);
        let (next, last) = (row((y + r + 1) as isize), row(y as isize - r as isize));
        for x in 0..w { sum[x] += (next[x] - last[x]) as f64 }
    }
    out
}
