//! The way in from Kotlin: Engine.kt. A photo stays here, outside the space Android gives an app for its objects, and Kotlin holds its number.
use crate::base::Bases;
use crate::cover::{Cover, NUMBERS, SHEET};
use crate::detail::{self, Detail};
use crate::develop::{Job, TONE, TONE_TOP};
use crate::photo::{Photo, Pixels};
use crate::raw;
use jni::JNIEnv;
use jni::objects::{JByteArray, JClass, JFloatArray, JIntArray, JObjectArray};
use jni::sys::{jboolean, jfloat, jfloatArray, jint, jlong};
use std::panic::{AssertUnwindSafe, catch_unwind};

/// Runs `work`; a broken photo must never take the app down with it.
fn safely<T>(otherwise: T, work: impl FnOnce() -> Option<T>) -> T {
    catch_unwind(AssertUnwindSafe(work)).ok().flatten().unwrap_or(otherwise)
}

fn keep<T>(thing: T) -> jlong {
    Box::into_raw(Box::new(thing)) as jlong
}

/// # Safety
/// `at` is 0 or came from [`keep`] for the same type, and was not let go of since. Engine.kt sees to that.
unsafe fn kept<'a, T>(at: jlong) -> Option<&'a T> {
    unsafe { (at as *const T).as_ref() }
}

fn floats(env: &JNIEnv, from: &JFloatArray) -> Option<Vec<f32>> {
    let mut to = vec![0f32; env.get_array_length(from).ok()? as usize];
    env.get_float_array_region(from, 0, &mut to).ok()?;
    Some(to)
}

fn way(env: &JNIEnv, from: &JFloatArray) -> Option<[f32; 6]> {
    floats(env, from)?.try_into().ok()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_plainwright_light_image_Engine_photo(env: JNIEnv, _: JClass, pixels: JIntArray, width: jint, height: jint) -> jlong {
    safely(0, || {
        let (w, h) = (usize::try_from(width).ok()?, usize::try_from(height).ok()?);
        if w == 0 || h == 0 || env.get_array_length(&pixels).ok()? as usize != w.checked_mul(h)? { return None }
        let mut p = vec![0i32; w * h];
        env.get_int_array_region(&pixels, 0, &mut p).ok()?;
        Some(keep(Photo { width: w, height: h, pixels: Pixels::Argb(p.into_iter().map(|v| v as u32).collect()) }))
    })
}

/// Rows from `top` on into a photo that [`blank`] made, before anything else is done with it.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_plainwright_light_image_Engine_fill(env: JNIEnv, _: JClass, photo: jlong, pixels: JIntArray, top: jint, rows: jint) -> jboolean {
    safely(0, || {
        // SAFETY: Engine.kt hands in a photo it holds, and nobody else reads it yet.
        let photo = unsafe { (photo as *mut Photo).as_mut() }?;
        let (top, rows) = (usize::try_from(top).ok()?, usize::try_from(rows).ok()?);
        let Pixels::Argb(to) = &mut photo.pixels else { return None };
        let to = to.get_mut(top.checked_mul(photo.width)?..(top + rows).checked_mul(photo.width)?)?;
        let mut p = vec![0i32; to.len()];
        env.get_int_array_region(&pixels, 0, &mut p).ok()?;
        to.iter_mut().zip(p).for_each(|(t, v)| *t = v as u32);
        Some(1)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_plainwright_light_image_Engine_blank(_: JNIEnv, _: JClass, width: jint, height: jint) -> jlong {
    safely(0, || {
        let (w, h) = (usize::try_from(width).ok()?, usize::try_from(height).ok()?);
        let mut p = Vec::new();
        p.try_reserve_exact(w.checked_mul(h).filter(|n| *n > 0)?).ok()?;
        p.resize(w * h, 0);
        Some(keep(Photo { width: w, height: h, pixels: Pixels::Argb(p) }))
    })
}

/// The width and height of the RAW photo in `bytes`, in one number; 0 when it isn't one.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_plainwright_light_image_Engine_rawSize(env: JNIEnv, _: JClass, bytes: JByteArray) -> jlong {
    safely(0, || raw::size(&env.convert_byte_array(&bytes).ok()?).map(|(w, h)| (w as jlong) << 32 | h as jlong))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_plainwright_light_image_Engine_raw(env: JNIEnv, _: JClass, bytes: JByteArray, side: jint) -> jlong {
    safely(0, || Some(keep(raw::open(&env.convert_byte_array(&bytes).ok()?, side.max(0) as usize)?)))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_plainwright_light_image_Engine_size(_: JNIEnv, _: JClass, photo: jlong) -> jlong {
    // SAFETY: Engine.kt hands in a photo it holds.
    safely(0, || unsafe { kept::<Photo>(photo) }.map(|p| (p.width as jlong) << 32 | p.height as jlong))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_plainwright_light_image_Engine_cut(env: JNIEnv, _: JClass, photo: jlong, from: JFloatArray, width: jint, height: jint) -> jlong {
    safely(0, || {
        // SAFETY: Engine.kt hands in a photo it holds.
        let photo = unsafe { kept::<Photo>(photo) }?;
        if width < 1 || height < 1 { return None }
        Some(keep(photo.cut(way(&env, &from)?, width as usize, height as usize)))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_plainwright_light_image_Engine_detail(_: JNIEnv, _: JClass, photo: jlong, sharpen: jfloat, noise: jfloat, colour: jfloat) -> jlong {
    // SAFETY: Engine.kt hands in a photo it holds.
    safely(0, || Some(keep(detail::apply(unsafe { kept::<Photo>(photo) }?, &Detail { sharpen, noise, colour }))))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_plainwright_light_image_Engine_bases(_: JNIEnv, _: JClass, photo: jlong) -> jlong {
    // SAFETY: Engine.kt hands in a photo it holds.
    safely(0, || Some(keep(Bases::of(unsafe { kept::<Photo>(photo) }?))))
}

#[unsafe(no_mangle)]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_app_plainwright_light_image_Engine_draw(
    mut env: JNIEnv, _: JClass, photo: jlong, bases: jlong, from: JFloatArray, looks: JFloatArray, masks: JFloatArray, sheets: JObjectArray, marked: jboolean, top: jint, rows: jint,
    out: JIntArray,
) -> jboolean {
    safely(0, || {
        // SAFETY: Engine.kt hands in a photo and bases it holds.
        let (photo, bases) = unsafe { (kept::<Photo>(photo)?, kept::<Bases>(bases)?) };
        let (top, rows) = (usize::try_from(top).ok()?, usize::try_from(rows).ok()?);
        if top + rows > photo.height || (env.get_array_length(&out).ok()? as usize) < rows * photo.width { return None }
        let mut papers = Vec::new();
        for i in 0..env.get_array_length(&sheets).ok()? {
            let sheet: JFloatArray = env.get_object_array_element(&sheets, i).ok()?.into();
            papers.push(if sheet.is_null() { None } else { Some(floats(&env, &sheet)?) });
        }
        let (looks, masks) = (floats(&env, &looks)?, floats(&env, &masks)?);
        let job = Job { photo, bases, way: way(&env, &from)?, looks: &looks, masks: &masks, sheets: &papers, marked: marked != 0 };
        if !job.fits() { return None }
        let mut drawn = vec![0u32; rows * photo.width];
        job.draw(top, &mut drawn);
        // SAFETY: the same size and alignment, and every value is a valid one.
        let signed = unsafe { std::slice::from_raw_parts(drawn.as_ptr().cast::<i32>(), drawn.len()) };
        env.set_int_array_region(&out, 0, signed).ok()?;
        Some(1)
    })
}

/// How much of one mask lies on one spot of the photo.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_plainwright_light_image_Engine_cover(env: JNIEnv, _: JClass, mask: JFloatArray, sheet: JFloatArray, u: jfloat, v: jfloat) -> jfloat {
    safely(-1.0, || {
        let mask = floats(&env, &mask).filter(|m| m.len() == NUMBERS)?;
        let sheet = if sheet.is_null() { None } else { floats(&env, &sheet).filter(|s| s.len() == SHEET * SHEET) };
        Some(Cover::new(&mask, sheet.as_deref()).at(u, v))
    })
}

/// What becomes of the light in a RAW photo before any slider is moved: see [`raw::curve`].
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_plainwright_light_image_Engine_rawCurve(env: JNIEnv, _: JClass) -> jfloatArray {
    safely(std::ptr::null_mut(), || {
        let to = env.new_float_array(TONE as jint).ok()?;
        env.set_float_array_region(&to, 0, &raw::curve(TONE, TONE_TOP)).ok()?;
        Some(to.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_plainwright_light_image_Engine_freePhoto(_: JNIEnv, _: JClass, photo: jlong) {
    // SAFETY: Engine.kt lets go of a photo once.
    if photo != 0 { drop(unsafe { Box::from_raw(photo as *mut Photo) }) }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_plainwright_light_image_Engine_freeBases(_: JNIEnv, _: JClass, bases: jlong) {
    // SAFETY: Engine.kt lets go of them once.
    if bases != 0 { drop(unsafe { Box::from_raw(bases as *mut Bases) }) }
}
