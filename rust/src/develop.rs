// Shortened from craft-libs (crates/develop/src/colorops.rs, finish.rs and tone.rs) and LightCraft (crates/pipeline/src/finish.rs) by the ArtCraft Team, used under the MIT License. See NOTICE.
//! Puts a look on pixels. In this order: white balance, exposure, shadows and highlights, contrast with whites and blacks, vibrance,
//! saturation, the colour mixer and grading in OkLab, where more colour doesn't change how light something looks, and last the curves.
use crate::base::{Bases, stops};
use crate::cover::{Cover, NUMBERS, SHEET, smooth};
use crate::photo::{Photo, to_encoded, to_linear};
use rayon::prelude::*;
use std::f32::consts::{FRAC_PI_2, LOG2_E, PI};
use std::sync::OnceLock;

/// A look as Kotlin worked it out (see Recipe.kt): single numbers, and then tables.
pub const HEAD: usize = 40;
pub const LOCAL: usize = 1024;
pub const TONE: usize = 4096;
pub const WHEEL: usize = 360;
pub const CURVES: usize = 768;
pub const RECIPE: usize = HEAD + LOCAL + TONE + 3 * WHEEL + CURVES;

const LOCAL_FROM: f32 = -26.0;
const LOCAL_STEP: f32 = 40.0 / LOCAL as f32;
/// The square root of the brightest tone the table goes to.
pub const TONE_TOP: f32 = 4.0;
/// The mixer turns a colour by 35 degrees at most, about to its neighbour.
const MOST_TURN: f32 = 35.0 / 180.0 * PI;
const KNEE: f32 = 0.5;
const STEPS: usize = 4096;

struct Tables { encoded: Vec<u8>, stops: Vec<f32>, skin: f32 }

fn tables() -> &'static Tables {
    static T: OnceLock<Tables> = OnceLock::new();
    T.get_or_init(|| {
        let square = |i: usize| { let v = i as f32 / (STEPS - 1) as f32; v * v };
        let g = to_linear(25.0 / 60.0);
        let lab = to_lab([1.0, g, 0.0]);
        Tables {
            encoded: (0..STEPS).map(|i| (to_encoded(square(i)) * 255.0 + 0.5) as u8).collect(),
            stops: (0..STEPS).map(|i| stops(square(i))).collect(),
            // The hue of skin: of an orange 25 degrees round from red.
            skin: lab[2].atan2(lab[1]),
        }
    })
}

pub struct Look<'a> { n: &'a [f32], local: &'a [f32], tone: &'a [f32], turn: &'a [f32], strong: &'a [f32], bright: &'a [f32], curves: &'a [f32] }

impl<'a> Look<'a> {
    pub fn new(r: &'a [f32]) -> Self {
        let (n, r) = r.split_at(HEAD);
        let (local, r) = r.split_at(LOCAL);
        let (tone, r) = r.split_at(TONE);
        let (turn, r) = r.split_at(WHEEL);
        let (strong, r) = r.split_at(WHEEL);
        let (bright, curves) = r.split_at(WHEEL);
        Look { n, local, tone, turn, strong, bright, curves }
    }

    fn untouched(&self) -> bool { self.n[0] != 0.0 }
    fn on(&self, i: usize) -> bool { self.n[i] != 0.0 }
}

/// Room for one row's worth of numbers; each thread has its own.
struct Room { colours: Vec<[f32; 3]>, alpha: Vec<u32>, base: Vec<[f32; 2]>, middle: Vec<[f32; 2]>, cover: Vec<f32>, plain: Vec<u32>, own: Vec<u32>, line: Line }

/// The numbers of one row, each kind next to its own, so the processor can work on several pixels at once.
struct Line { r: Vec<f32>, g: Vec<f32>, b: Vec<f32>, scale: Vec<f32> }

impl Room {
    fn new(w: usize) -> Self {
        let line = Line { r: vec![0.0; w], g: vec![0.0; w], b: vec![0.0; w], scale: vec![0.0; w] };
        Room { colours: vec![[0.0; 3]; w], alpha: vec![0; w], base: vec![[0.0; 2]; w], middle: vec![[0.0; 2]; w], cover: vec![0.0; w], plain: vec![0; w], own: vec![0; w], line }
    }
}

/// Everything there is to draw: `looks` is one recipe for the whole photo and one per mask, `masks` their numbers, and `marked` whether one
/// more mask follows that is only shown in red.
pub struct Job<'a> { pub photo: &'a Photo, pub bases: &'a Bases, pub way: [f32; 6], pub looks: &'a [f32], pub masks: &'a [f32], pub sheets: &'a [Option<Vec<f32>>], pub marked: bool }

impl Job<'_> {
    pub fn fits(&self) -> bool {
        let covers = self.masks.len() / NUMBERS;
        self.looks.len() >= RECIPE && self.looks.len() / RECIPE == 1 + covers - self.marked as usize && self.sheets.len() == covers
            && self.sheets.iter().all(|s| s.as_ref().is_none_or(|s| s.len() == SHEET * SHEET))
    }

    /// Rows `top` and on into `out`, shared between the phone's processors.
    pub fn draw(&self, top: usize, out: &mut [u32]) {
        let w = self.photo.width;
        let looks: Vec<Look> = self.looks.chunks_exact(RECIPE).map(Look::new).collect();
        let covers: Vec<Cover> = self.masks.chunks_exact(NUMBERS).zip(self.sheets).map(|(n, s)| Cover::new(n, s.as_deref())).collect();
        out.par_chunks_mut(w).enumerate().for_each_init(|| Room::new(w), |room, (i, out)| self.row(top + i, &looks, &covers, room, out));
    }

    fn row(&self, y: usize, looks: &[Look], covers: &[Cover], room: &mut Room, out: &mut [u32]) {
        let Room { colours, alpha, base, middle, cover, plain, own, line } = room;
        self.photo.row(y, colours, alpha);
        self.bases.base.row(y, self.photo.height, base);
        self.bases.middle.row(y, self.photo.height, middle);
        self.look(&looks[0], y, colours, alpha, base, middle, line, out);
        // What each part changes is added up, so their order doesn't matter.
        if looks.len() > 1 { plain.copy_from_slice(out) }
        for (look, part) in looks[1..].iter().zip(covers) {
            if !part.row(&self.way, y, cover) { continue }
            self.look(look, y, colours, alpha, base, middle, line, own);
            for x in 0..out.len() {
                let a = cover[x];
                if a <= 0.002 { continue }
                let (t, o, p) = (out[x], own[x], plain[x]);
                let add = |s: u32| (((t >> s & 255) as f32 + a * ((o >> s & 255) as f32 - (p >> s & 255) as f32) + 0.5) as i32).clamp(0, 255) as u32;
                out[x] = t & 0xFF00_0000 | add(16) << 16 | add(8) << 8 | add(0);
            }
        }
        if self.marked && let Some(mark) = covers.last() && mark.row(&self.way, y, cover) {
            for (t, a) in out.iter_mut().zip(cover.iter()) {
                let a = a * 0.55;
                let mixed = |s: u32, red: f32| ((*t >> s & 255) as f32 * (1.0 - a) + red * a) as u32;
                *t = *t & 0xFF00_0000 | mixed(16, 235.0) << 16 | mixed(8, 40.0) << 8 | mixed(0, 50.0);
            }
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn look(&self, look: &Look, y: usize, colours: &[[f32; 3]], alpha: &[u32], base: &[[f32; 2]], middle: &[[f32; 2]], line: &mut Line, out: &mut [u32]) {
        if look.untouched() && let crate::photo::Pixels::Argb(p) = &self.photo.pixels {
            out.copy_from_slice(&p[y * self.photo.width..][..out.len()]);
            return;
        }
        let n = look.n;
        let t = tables();
        let (width, height) = (self.photo.width, self.photo.height);
        let (exposure, vibrance, saturation, clarity, vignette, grain) = (n[1], n[2], n[3], n[4], n[5], n[6]);
        let (balance, local, tone, mix, curves, grade) = (look.on(7), look.on(17), look.on(18), look.on(19), look.on(20), look.on(22));
        let w = out.len();
        let (r, g, b, scale) = (&mut line.r[..w], &mut line.g[..w], &mut line.b[..w], &mut line.scale[..w]);
        for x in 0..w { [r[x], g[x], b[x]] = colours[x] }
        scale.fill(exposure.exp2());
        if local || clarity != 0.0 {
            for x in 0..w {
                let light = r[x] * 0.2126 + g[x] * 0.7152 + b[x] * 0.0722;
                let own = if light <= 1.0 { t.stops[(light.sqrt() * (STEPS - 1) as f32) as usize] } else { stops(light) };
                if local {
                    let around = base[x][0] * own + base[x][1] + exposure;
                    scale[x] *= look.local[((around - LOCAL_FROM) / LOCAL_STEP + 0.5).clamp(0.0, (LOCAL - 1) as f32) as usize];
                }
                if clarity != 0.0 {
                    let around = middle[x][0] * own + middle[x][1];
                    scale[x] *= power(clarity_stops(clarity, own - around, around + exposure));
                }
            }
        }
        if vignette != 0.0 {
            let dy = 2.0 * (y as f32 + 0.5) / height as f32 - 1.0;
            for (x, s) in scale.iter_mut().enumerate() {
                let dx = 2.0 * (x as f32 + 0.5) / width as f32 - 1.0;
                *s *= power(vignette * 1.8 * smooth(0.55, 1.4, (dx * dx + dy * dy).sqrt()));
            }
        }
        if balance {
            let m: [f32; 9] = std::array::from_fn(|i| n[8 + i]);
            for ((r, g), b) in r.iter_mut().zip(g.iter_mut()).zip(b.iter_mut()) {
                let c = [*r, *g, *b];
                *r = (m[0] * c[0] + m[1] * c[1] + m[2] * c[2]).max(0.0);
                *g = (m[3] * c[0] + m[4] * c[1] + m[5] * c[2]).max(0.0);
                *b = (m[6] * c[0] + m[7] * c[1] + m[8] * c[2]).max(0.0);
            }
        }
        // A RAW photo has light over white of its own, and a curve that rolls it off; a JPG has to be kept from clipping here.
        let raw = look.on(21);
        for (((r, g), b), s) in r.iter_mut().zip(g.iter_mut()).zip(b.iter_mut()).zip(scale.iter()) {
            let k = if raw { *s } else { s * exposure_scale(r.max(*g).max(*b) * s, *s) };
            *r *= k; *g *= k; *b *= k;
        }
        if tone {
            for x in 0..w {
                let light = r[x] * 0.2126 + g[x] * 0.7152 + b[x] * 0.0722;
                let k = look.tone[(light.sqrt() * ((TONE - 1) as f32 / TONE_TOP)).min((TONE - 1) as f32) as usize];
                r[x] *= k; g[x] *= k; b[x] *= k;
                if raw {
                    // Colour fades out towards white, as on film and in every camera: what is left of it next to a burnt-out spot is a guess.
                    let light = light * k;
                    let less = 1.0 - 0.92 * smooth(0.72, 0.97, light);
                    r[x] = light + (r[x] - light) * less; g[x] = light + (g[x] - light) * less; b[x] = light + (b[x] - light) * less;
                }
            }
        }
        if vibrance != 0.0 || saturation != 0.0 || mix || grade {
            for ((r, g), b) in r.iter_mut().zip(g.iter_mut()).zip(b.iter_mut()) { [*r, *g, *b] = to_lab([*r, *g, *b]) }
            if mix {
                for ((l, aa), bb) in r.iter_mut().zip(g.iter_mut()).zip(b.iter_mut()) {
                    // Which colour it is, and less of everything the closer it is to grey, which has none.
                    let sure = smooth(0.012, 0.06, (*aa * *aa + *bb * *bb).sqrt());
                    if sure <= 0.0 { continue }
                    let d = (angle(*bb, *aa).to_degrees() + 360.0) as usize % 360;
                    let (s, c) = (look.turn[d] * sure * MOST_TURN).sin_cos();
                    let strong = look.strong[d];
                    let more = (1.0 + strong * sure * if strong > 0.0 { 1.2 } else { 1.0 }).max(0.0);
                    (*aa, *bb) = ((*aa * c - *bb * s) * more, (*aa * s + *bb * c) * more);
                    *l *= 1.0 + look.bright[d] * sure * 0.28;
                }
            }
            if vibrance != 0.0 {
                for (aa, bb) in g.iter_mut().zip(b.iter_mut()) { let k = lively(vibrance, *aa, *bb, t.skin); *aa *= k; *bb *= k }
            }
            let k = (1.0 + saturation).max(0.0);
            for (aa, bb) in g.iter_mut().zip(b.iter_mut()) { *aa *= k; *bb *= k }
            if grade {
                for ((l, aa), bb) in r.iter().zip(g.iter_mut()).zip(b.iter_mut()) {
                    // Black and white stay clean, and the three zones always add up to one.
                    let dark = 1.0 - smooth(0.2, 0.6, *l);
                    let pale = smooth(0.55, 0.95, *l);
                    let mid = 1.0 - dark - pale;
                    let fade = smooth(0.0, 0.25, *l) * (1.0 - 0.92 * smooth(0.88, 1.0, *l));
                    *aa += (n[27] * dark + n[29] * mid + n[31] * pale) * fade;
                    *bb += (n[28] * dark + n[30] * mid + n[32] * pale) * fade;
                }
            }
            for ((r, g), b) in r.iter_mut().zip(g.iter_mut()).zip(b.iter_mut()) { [*r, *g, *b] = from_lab([*r, *g, *b]) }
        }
        for ((r, g), b) in r.iter_mut().zip(g.iter_mut()).zip(b.iter_mut()) {
            // Only just too bright: a little darker all over, which can't be seen, where losing colour would be on a strong yellow.
            let dim = 1.0 / r.max(*g).max(*b).clamp(1.0, 1.05);
            let c = [*r * dim, *g * dim, *b * dim];
            // A colour no screen can show loses colour until it fits, and keeps how bright it is.
            let (top, low) = (c[0].max(c[1]).max(c[2]), c[0].min(c[1]).min(c[2]));
            let light = (c[0] * 0.2126 + c[1] * 0.7152 + c[2] * 0.0722).clamp(0.0, 1.0);
            let under = if low < 0.0 { light / (light - low).max(1e-9) } else { 1.0 };
            let over = if top > 1.0 { (1.0 - light) / (top - light).max(1e-9) } else { 1.0 };
            let k = under.min(over);
            // Kept as its square root, which is what the table goes by.
            let root = |v: f32| (light + (v - light) * k).clamp(0.0, 1.0).sqrt() * (STEPS - 1) as f32 + 0.5;
            *r = root(c[0]); *g = root(c[1]); *b = root(c[2]);
        }
        // The size of a grain follows the picture, so it looks the same on the screen and in the saved photo.
        let cell = 0.0014 * width.max(height) as f32;
        for x in 0..w {
            let mut c = [r[x], g[x], b[x]].map(|v| t.encoded[(v as usize).min(STEPS - 1)] as i32);
            if curves { c = std::array::from_fn(|i| look.curves[i * 256 + c[i] as usize] as i32) }
            if grain != 0.0 {
                // Most in the middle tones: black and white stay clean, as on film.
                let tone = (c[0] * 54 + c[1] * 183 + c[2] * 19) as f32 / 65280.0;
                let (gx, gy) = (x as f32 / cell, y as f32 / cell);
                let speck = noise(gx, gy) * 0.65 + noise(gx * 2.1 + 17.0, gy * 2.1 + 5.0) * 0.35;
                let add = (speck * grain * (0.25 + 3.0 * tone * (1.0 - tone)) * 255.0) as i32;
                c = c.map(|v| (v + add).clamp(0, 255));
            }
            out[x] = alpha[x] | (c[0] as u32) << 16 | (c[1] as u32) << 8 | c[2] as u32;
        }
    }
}

/// What to multiply a pixel by after its exposure was raised by `gain`, so its brightest channel `peak` rolls towards white instead of
/// clipping. Below middle tones nothing changes; the photo's own white stays white, and brighter stays brighter.
#[inline]
fn exposure_scale(peak: f32, gain: f32) -> f32 {
    let m = peak / gain;
    let zw = (gain - KNEE) / (1.0 - KNEE);
    let z = (peak - KNEE) / (1.0 - KNEE);
    let f = if m >= 1.0 { 1.0 + (m - 1.0) * gain } else { KNEE + (1.0 - KNEE) * z * (1.0 + z / (zw * zw)) / (1.0 + z) };
    if gain <= 1.0 || peak <= KNEE { 1.0 } else { f / peak }
}

/// How many stops Clarity moves a pixel that is `detail` stops from its surroundings, which are `base` stops from middle grey.
#[inline]
fn clarity_stops(clarity: f32, detail: f32, base: f32) -> f32 {
    clarity * 0.85 * detail.clamp(-2.5, 2.5) * (0.35 + 0.65 * power(-(base / 3.2) * (base / 3.2) * LOG2_E))
}

/// Vibrance lifts pale colours more than strong ones, and skin the least.
#[inline]
fn lively(vibrance: f32, a: f32, b: f32, skin: f32) -> f32 {
    let low = 1.0 - ((a * a + b * b).sqrt() / 0.22).min(1.0);
    let off = angle(b, a) - skin;
    let off = if off > PI { off - 2.0 * PI } else if off < -PI { off + 2.0 * PI } else { off };
    let less = if vibrance > 0.0 { 1.0 - 0.6 * power(-(off / 0.35) * (off / 0.35) * LOG2_E) } else { 1.0 };
    (1.0 + vibrance * low * low * less * 1.2).max(0.0)
}

/// How light a colour is, and how far it is from grey in two directions.
#[inline]
fn to_lab([r, g, b]: [f32; 3]) -> [f32; 3] {
    let l = cube_root(0.412_221_47 * r + 0.536_332_54 * g + 0.051_445_99 * b);
    let n = cube_root(0.211_903_5 * r + 0.680_699_55 * g + 0.107_396_96 * b);
    let s = cube_root(0.088_302_46 * r + 0.281_718_84 * g + 0.629_978_7 * b);
    [0.210_454_26 * l + 0.793_617_79 * n - 0.004_072_05 * s, 1.977_998_5 * l - 2.428_592_2 * n + 0.450_593_71 * s, 0.025_904_04 * l + 0.782_771_77 * n - 0.808_675_77 * s]
}

#[inline]
fn from_lab([l, a, b]: [f32; 3]) -> [f32; 3] {
    let cube = |v: f32| v * v * v;
    let l3 = cube(l + 0.396_337_78 * a + 0.215_803_76 * b);
    let n3 = cube(l - 0.105_561_35 * a - 0.063_854_17 * b);
    let s3 = cube(l - 0.089_484_18 * a - 1.291_485_5 * b);
    [4.076_741_7 * l3 - 3.307_711_6 * n3 + 0.230_969_93 * s3, -1.268_438 * l3 + 2.609_757_4 * n3 - 0.341_319_4 * s3, -0.004_196_09 * l3 - 0.703_418_61 * n3 + 1.707_614_7 * s3]
}

/// Close to the real one within a few millionths, and much faster: two of Halley's steps from a good first guess.
#[inline]
fn cube_root(v: f32) -> f32 {
    let v0 = v.max(1e-20);
    // A third of the exponent; a multiplication, as the processor can't divide several whole numbers at once.
    let mut y = f32::from_bits((v0.to_bits() as f32 * (1.0 / 3.0)) as u32 + 709_921_077);
    for _ in 0..2 { let c = y * y * y; y *= (c + 2.0 * v0) / (2.0 * c + v0) }
    if v <= 0.0 { 0.0 } else { y }
}

/// 2 to the power of `x`, close within a few millionths of it.
#[inline]
fn power(x: f32) -> f32 {
    let x = x.clamp(-120.0, 120.0);
    let whole = x.floor();
    let f = x - whole;
    let p = 1.0 + f * (0.693_147_2 + f * (0.240_153_6 + f * (0.055_826_3 + f * (0.008_989_3 + f * 0.001_877_6))));
    p * f32::from_bits(((whole as i32 + 127) as u32) << 23)
}

/// The angle of (x, y), close within a fiftieth of a degree.
#[inline]
fn angle(y: f32, x: f32) -> f32 {
    let (a, b) = (x.abs(), y.abs());
    let t = a.min(b) / a.max(b).max(1e-12);
    let s = t * t;
    let mut r = ((-0.046_496_475 * s + 0.159_314_22) * s - 0.327_622_76) * s * t + t;
    if b > a { r = FRAC_PI_2 - r }
    if x < 0.0 { r = PI - r }
    if y < 0.0 { -r } else { r }
}

/// Smooth noise from -1 to 1. The same place always gives the same, so grain on the screen is the grain in the saved photo.
fn noise(x: f32, y: f32) -> f32 {
    let (x0, y0) = (x.floor(), y.floor());
    let (fx, fy) = (x - x0, y - y0);
    let (i, j) = (x0 as i32, y0 as i32);
    let (u, v) = (fx * fx * (3.0 - 2.0 * fx), fy * fy * (3.0 - 2.0 * fy));
    let a = speck(i, j) + (speck(i + 1, j) - speck(i, j)) * u;
    let b = speck(i, j + 1) + (speck(i + 1, j + 1) - speck(i, j + 1)) * u;
    a + (b - a) * v
}

fn speck(i: i32, j: i32) -> f32 {
    let mut v = (i as u32).wrapping_mul(0x8da6_b343) ^ (j as u32).wrapping_mul(0xd816_3841) ^ 0x5bd1_e995;
    v ^= v >> 13;
    v = v.wrapping_mul(0x5bd1_e995);
    v ^= v >> 15;
    (v & 0xffff) as f32 / 32768.0 - 1.0
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cube_root_is_close_enough() {
        for i in 1..2000 { let v = i as f32 / 700.0; assert!((v.cbrt() - cube_root(v)).abs() < 2e-5) }
    }

    #[test]
    fn quick_maths_is_close_enough() {
        for i in -2000..2000 { let v = i as f32 / 150.0; assert!((power(v) / v.exp2() - 1.0).abs() < 1e-5, "{v}") }
        for i in 0..720 { let (y, x) = (i as f32 / 2.0).to_radians().sin_cos(); let off = (angle(y, x) - y.atan2(x)).abs(); assert!(off.min((off - 2.0 * PI).abs()) < 4e-4, "{i}: {off}") }
        assert_eq!(angle(0.0, 0.0), 0.0);
    }

    #[test]
    fn lab_leads_back() {
        for c in [[0.2, 0.5, 0.9], [1.0, 1.0, 1.0], [0.9, 0.05, 0.01]] {
            for (a, b) in c.iter().zip(from_lab(to_lab(c))) { assert!((a - b).abs() < 1e-3, "{a} {b}") }
        }
        assert!(stops(crate::base::GREY).abs() < 1e-6);
    }
}
