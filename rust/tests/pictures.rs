//! Whole pictures through the engine. The RAW photos are made here, so none of them is anybody's.
use craft_raw::{BlackLevel, Cfa, ColorData, DngWriteOptions, Orientation, RawData, RawFormat, RawImage, Rect, write_dng};
use lightwright::detail::{self, Detail};
use lightwright::photo::{Photo, Pixels, luminance};
use lightwright::raw;

/// sRGB's own primaries as a camera: XYZ to camera.
const CAMERA: [[f64; 3]; 3] = [[3.2404542, -1.5371385, -0.4985314], [-0.9692660, 1.8760108, 0.0415560], [0.0556434, -0.2040259, 1.0572252]];

/// What a sensor would have measured of `scene`, which gives linear sRGB, with daylight's usual lack of red and blue.
fn sensor(w: usize, h: usize, turn: Orientation, scene: impl Fn(f32, f32) -> [f32; 3]) -> Vec<u8> {
    let cfa = Cfa::bayer("RGGB").unwrap();
    let less = [0.5, 1.0, 0.62];
    let data = (0..w * h).map(|i| {
        let (x, y) = (i % w, i / w);
        let c = cfa.color_at(x, y) as usize;
        let v = scene((x as f32 + 0.5) / w as f32, (y as f32 + 0.5) / h as f32)[c] * less[c];
        (512.0 + v.clamp(0.0, 1.0) * (16383.0 - 512.0)) as u16
    });
    let mut camera = CAMERA;
    for (row, k) in camera.iter_mut().zip(less) { row.iter_mut().for_each(|v| *v *= k as f64) }
    let color = ColorData { illuminant: [21, 0], color_matrix: [Some(camera), None], as_shot_neutral: Some(less.map(f64::from)), ..Default::default() };
    let raw = RawImage {
        format: RawFormat::Dng, width: w, height: h, cpp: 1, data: RawData::U16(data.collect()), cfa: Some(cfa), bits: 14, black: BlackLevel::uniform(512.0), white: vec![16383.0],
        active_area: Rect::new(0, 0, w, h), crop: Rect::new(0, 0, w, h), orientation: turn, color, wb_multipliers: None, linearized: true, pixel_aspect: 1.0,
        lens_metadata: Default::default(), opcodes: Default::default(), linearization_table: None, camera: Default::default(), cinema: Default::default(),
        level_sources: Default::default(), notices: Default::default(),
    };
    write_dng(&raw, &DngWriteOptions::default()).unwrap()
}

fn hills(x: f32, y: f32) -> [f32; 3] {
    let edge = 0.55 + 0.08 * (x * 9.0).sin();
    // The sun is far over white, and only partly over it at its rim.
    let sun = 6.0 * (-((x - 0.7).powi(2) + (y - 0.2).powi(2)) * 160.0).exp();
    if y < edge { [0.25 + sun, 0.42 + sun * 0.95, 0.72 + sun * 0.8] } else { let k = 0.02 + 0.05 * (x * 40.0).sin().abs() * (y - edge); [k * 1.2, k * 1.6, k * 0.5] }
}

#[test]
fn a_raw_photo_opens_in_its_own_colours() {
    let bytes = sensor(480, 320, Orientation::Normal, |x, _| if x < 0.5 { [0.18, 0.18, 0.18] } else { [0.30, 0.12, 0.08] });
    assert_eq!(raw::size(&bytes), Some((480, 320)));
    for side in [0, 120] {
        let p = raw::open(&bytes, side).unwrap();
        assert_eq!((p.width, p.height), if side == 0 { (480, 320) } else { (120, 80) });
        for (at, want) in [(0.25, [0.18, 0.18, 0.18]), (0.75, [0.30, 0.12, 0.08])] {
            let got = p.linear((p.width as f32 * at) as usize, p.height / 2);
            for (g, w) in got.iter().zip(want) { assert!((g - w).abs() < 0.012, "{side}: {got:?}, not {want:?}") }
        }
    }
}

#[test]
fn a_raw_photo_stands_upright() {
    // Bright at the top left of what the sensor saw.
    let scene = |x: f32, y: f32| if x < 0.25 && y < 0.25 { [0.8; 3] } else { [0.05; 3] };
    for (turn, corner) in [(Orientation::Normal, (0, 0)), (Orientation::Rotate90, (1, 0)), (Orientation::Rotate180, (1, 1)), (Orientation::Rotate270, (0, 1))] {
        let bytes = sensor(160, 96, turn, scene);
        let p = raw::open(&bytes, 0).unwrap();
        assert_eq!(raw::size(&bytes), Some((p.width, p.height)), "{turn:?}");
        for x in 0..2 { for y in 0..2 {
            let light = luminance(p.linear(8 + x * (p.width - 17), 8 + y * (p.height - 17)));
            assert_eq!(light > 0.4, (x, y) == corner, "{turn:?} at {x} {y}: {light}");
        } }
    }
}

#[test]
fn a_raw_photo_keeps_more_than_white() {
    let p = raw::open(&sensor(640, 480, Orientation::Normal, hills), 0).unwrap();
    let sun = p.linear((640.0 * 0.7) as usize, (480.0 * 0.2) as usize);
    assert!(luminance(sun) > 1.05, "{sun:?}");
    // And no pink or green in it, which half-full pixels would give.
    let (low, high) = (sun.iter().cloned().fold(f32::MAX, f32::min), sun.iter().cloned().fold(0.0, f32::max));
    assert!(high / low < 1.12, "{sun:?}");
}

#[test]
fn what_is_no_raw_photo_is_left_alone() {
    let whole = sensor(160, 96, Orientation::Normal, hills);
    assert!(raw::open(b"\xFF\xD8\xFF\xE0 a JPG", 0).is_none());
    assert!(raw::size(&[]).is_none());
    // A file that broke off, or got mixed up: nothing, or a picture, but never a crash.
    for n in (0..whole.len()).step_by(whole.len() / 60) {
        let _ = raw::open(&whole[..n], 0);
        let mut mixed = whole.clone();
        mixed[n] ^= 0x5A;
        let _ = raw::open(&mixed, 0);
    }
}

#[test]
fn the_curve_for_raw_photos_only_rises() {
    let c = raw::curve(4096, 4.0);
    assert!(c.windows(2).all(|v| v[1] >= v[0] - 1e-6) && c[0] == 0.0 && *c.last().unwrap() <= 1.0 + 1e-4, "{:?}", (c[0], c.last()));
    let grey = c[(0.18f32.sqrt() / 4.0 * 4095.0) as usize];
    assert!((0.12..0.35).contains(&grey), "{grey}");
}

fn random(seed: &mut u32) -> f32 { *seed = seed.wrapping_mul(1664525).wrapping_add(1013904223); (*seed >> 8) as f32 / (1 << 24) as f32 }

/// Two greys side by side, with noise in every colour.
fn noisy(w: usize, h: usize, much: f32) -> Photo {
    let mut seed = 7;
    let px = (0..w * h).map(|i| {
        let g = if i % w < w / 2 { 80.0 } else { 170.0 };
        (0..3).fold(255u32, |c, _| c << 8 | (g + (random(&mut seed) + random(&mut seed) - 1.0) * much).clamp(0.0, 255.0) as u32)
    });
    Photo { width: w, height: h, pixels: Pixels::Argb(px.collect()) }
}

fn bytes(p: &Photo) -> Vec<[i32; 3]> {
    let Pixels::Argb(p) = &p.pixels else { panic!() };
    p.iter().map(|c| [16, 8, 0].map(|s| (c >> s & 255) as i32)).collect()
}

fn spread(v: impl Iterator<Item = f32> + Clone) -> f32 {
    let n = v.clone().count() as f32;
    let mean = v.clone().sum::<f32>() / n;
    (v.map(|x| (x - mean) * (x - mean)).sum::<f32>() / n).sqrt()
}

#[test]
fn nothing_asked_changes_nothing() {
    let p = noisy(300, 280, 60.0);
    assert_eq!(bytes(&p), bytes(&detail::apply(&p, &Detail { sharpen: 0.0, noise: 0.0, colour: 0.0 })));
}

#[test]
fn noise_goes_and_edges_stay() {
    let (w, h) = (600, 400);
    let p = noisy(w, h, 26.0);
    let q = detail::apply(&p, &Detail { sharpen: 0.0, noise: 0.7, colour: 0.7 });
    let flat = |p: &Photo, f: fn(&[i32; 3]) -> f32| { let b = bytes(p); spread((60..340).flat_map(|y| (40..240).map(move |x| y * w + x)).map(|i| f(&b[i])).collect::<Vec<_>>().into_iter()) };
    let light = |c: &[i32; 3]| c[1] as f32;
    let colour = |c: &[i32; 3]| (c[0] - c[2]) as f32;
    assert!(flat(&q, light) < flat(&p, light) * 0.55, "{} {}", flat(&q, light), flat(&p, light));
    assert!(flat(&q, colour) < flat(&p, colour) * 0.35, "{} {}", flat(&q, colour), flat(&p, colour));
    let b = bytes(&q);
    let side = |x: usize| (60..340).map(|y| b[y * w + x][1]).sum::<i32>() / 280;
    assert!((side(296) - 80).abs() < 7 && (side(303) - 170).abs() < 7, "{} {}", side(296), side(303));
}

#[test]
fn sharpening_steepens_edges_and_leaves_flat_parts() {
    let (w, h) = (900, 300);
    // A soft edge over nine pixels.
    let px = (0..w * h).map(|i| { let g = (90.0 + 80.0 * ((i % w) as f32 / w as f32 * 100.0 - 49.5).clamp(0.0, 1.0)) as u32; 0xFF00_0000 | g << 16 | g << 8 | g });
    let p = Photo { width: w, height: h, pixels: Pixels::Argb(px.collect()) };
    let b = bytes(&detail::apply(&p, &Detail { sharpen: 1.0, noise: 0.0, colour: 0.0 }));
    let before = bytes(&p);
    let step = |b: &[[i32; 3]]| (430..470).map(|x| b[150 * w + x + 1][1] - b[150 * w + x][1]).max().unwrap();
    assert!(step(&b) > step(&before), "{} {}", step(&b), step(&before));
    assert_eq!(b[150 * w + 100], before[150 * w + 100]);
}

/// Bands are worked on apart; where one ends must not show.
#[test]
fn no_seams_between_bands() {
    let (w, h) = (200, 400);
    let px = (0..w * h).map(|i| { let g = 60 + (i / w) as u32 / 4 + (i % w) as u32 / 4; 0xFF00_0000 | g << 16 | g << 8 | g });
    let p = Photo { width: w, height: h, pixels: Pixels::Argb(px.collect()) };
    let b = bytes(&detail::apply(&p, &Detail { sharpen: 0.8, noise: 0.8, colour: 0.8 }));
    for y in 10..h - 10 { for x in 10..w - 10 { let d = b[y * w + x][1] - b[(y - 1) * w + x][1]; assert!((-1..=2).contains(&d), "{x} {y}: {d}") } }
}

#[test]
fn a_cut_takes_the_right_part() {
    let p = noisy(120, 80, 200.0);
    let long = 120.0;
    let whole = p.cut([0.0, 1.0 / long, 0.0, 0.0, 0.0, 1.0 / long], 120, 80);
    for (x, y) in [(0, 0), (119, 79), (37, 21)] { for (a, b) in whole.linear(x, y).iter().zip(p.linear(x, y)) { assert!((a - b).abs() < 1e-3) } }
    let part = p.cut([30.0 / long, 1.0 / long, 0.0, 10.0 / long, 0.0, 1.0 / long], 50, 40);
    for (a, b) in part.linear(5, 6).iter().zip(p.linear(35, 16)) { assert!((a - b).abs() < 1e-3) }
}

/// Writes a RAW photo of invented hills to the file named in LIGHTWRIGHT_DNG, to try the app with.
#[test]
fn a_raw_photo_to_try() {
    if let Ok(to) = std::env::var("LIGHTWRIGHT_DNG") { std::fs::write(to, sensor(4032, 3024, Orientation::Normal, hills)).unwrap() }
}
