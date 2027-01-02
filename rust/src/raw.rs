//! RAW photos: from what the camera's sensor measured to a picture in linear light.
use crate::photo::{Photo, Pixels, luminance, pack};
use craft_develop::raster::Rgb32f;
use craft_develop::raster::resample::{Filter, resize};
use craft_develop::sensor::color::{as_shot_white_xy, camera_transform};
use craft_develop::sensor::{Method, RawDevelopExt, highlight};
use craft_raw::{Orientation, RawImage};
use rayon::prelude::*;

/// Just below the level at which a sensor is full.
const CLIP: f32 = 0.99;

/// From Rec. 2020, which the engine works in, to sRGB, both linear.
const TO_SRGB: [[f32; 3]; 3] = [[1.660_491, -0.587_641_1, -0.072_849_9], [-0.124_550_5, 1.132_899_9, -0.008_349_4], [-0.018_150_8, -0.100_578_9, 1.118_729_7]];

/// How big the upright picture in `bytes` is; `None` when it isn't a RAW photo this app can read.
pub fn size(bytes: &[u8]) -> Option<(usize, usize)> {
    craft_raw::probe(bytes)?;
    let info = craft_raw::probe_info(bytes).ok()?;
    let (w, h) = (info.crop.width, craft_raw::stretched_height(info.crop.height, info.pixel_aspect));
    (w > 0 && h > 0).then_some(if sideways(info.orientation) { (h, w) } else { (w, h) })
}

fn sideways(o: Orientation) -> bool {
    matches!(o, Orientation::Transpose | Orientation::Rotate90 | Orientation::Transverse | Orientation::Rotate270)
}

/// Develops the RAW photo in `bytes`, its longer side at most `side`, or as large as it is when that is 0.
pub fn open(bytes: &[u8], side: usize) -> Option<Photo> {
    craft_raw::probe(bytes)?;
    develop(&craft_raw::decode(bytes).ok()?, side)
}

pub fn develop(raw: &RawImage, side: usize) -> Option<Photo> {
    let long = raw.crop.width.max(raw.crop.height);
    let t = camera_transform(raw, as_shot_white_xy(raw));
    // For the screen, whole blocks of the sensor become one pixel, which is many times faster.
    let k = if side == 0 { 1 } else { (long / side).clamp(1, 8) };
    let small = if k >= 2 && raw.can_bin(k) { raw.develop_binned_masked(k, CLIP).ok()? } else { None };
    let mut img: Rgb32f = match small {
        Some((mut img, mask)) => {
            highlight::reconstruct_masked(&mut img, t.wb, CLIP, [1.0; 3], &mask);
            img
        }
        None => {
            let (mut img, mask) = raw.develop_balanced_masked(Method::Ahd, t.wb, CLIP).ok()?;
            if let Some(mask) = mask { highlight::reconstruct_masked(&mut img, t.wb, CLIP, [1.0; 3], &mask); } else { highlight::reconstruct(&mut img, t.wb, CLIP); }
            img
        }
    };
    if side > 0 && img.width.max(img.height) > side {
        let by = side as f32 / img.width.max(img.height) as f32;
        let to = |v: usize| ((v as f32 * by).round() as usize).max(1);
        img = resize(&img, to(img.width), to(img.height), Filter::Mitchell);
    }
    let gain = 2f32.powf(t.baseline_exposure.clamp(-4.0, 4.0) as f32);
    let m: [[f32; 3]; 3] = std::array::from_fn(|r| std::array::from_fn(|c| (0..3).map(|i| TO_SRGB[r][i] * t.matrix.0[i][c] as f32).sum::<f32>() * t.wb[c] * gain));
    let (w, h) = (img.width, img.height);
    let turn = raw.orientation;
    let (width, height) = if sideways(turn) { (h, w) } else { (w, h) };
    let mut out = vec![[0u16; 3]; width * height];
    out.par_chunks_mut(width).enumerate().for_each(|(y, row)| {
        for (x, o) in row.iter_mut().enumerate() {
            let (sx, sy) = match turn {
                Orientation::Normal => (x, y),
                Orientation::FlipH => (w - 1 - x, y),
                Orientation::Rotate180 => (w - 1 - x, h - 1 - y),
                Orientation::FlipV => (x, h - 1 - y),
                Orientation::Transpose => (y, x),
                Orientation::Rotate90 => (y, h - 1 - x),
                Orientation::Transverse => (w - 1 - y, h - 1 - x),
                Orientation::Rotate270 => (w - 1 - y, x),
            };
            let p = img.data[sy * w + sx];
            *o = pack(shown(std::array::from_fn(|r| m[r][0] * p[0] + m[r][1] * p[1] + m[r][2] * p[2])));
        }
    });
    Some(Photo { width, height, pixels: Pixels::Linear(out) })
}

/// A colour stronger than sRGB can hold loses colour until it fits, and keeps how bright it is.
fn shown(c: [f32; 3]) -> [f32; 3] {
    let low = c[0].min(c[1]).min(c[2]);
    if !(low < 0.0) { return c.map(|v| if v.is_finite() { v } else { 0.0 }) }
    let y = luminance(c).max(0.0);
    let t = y / (y - low).max(1e-9);
    c.map(|v| if v.is_finite() { (y + (v - y) * t).max(0.0) } else { 0.0 })
}

/// What becomes of the light in a RAW photo before any slider is moved: a table over the square root of it, up to `top` squared.
pub fn curve(steps: usize, top: f32) -> Vec<f32> {
    let tone = craft_develop::tone::ToneMap::rolloff_hdr(0.0, 0.0, 0.0, 1.0);
    (0..steps).map(|i| { let s = i as f32 * top / (steps - 1) as f32; tone.apply(s * s) }).collect()
}
