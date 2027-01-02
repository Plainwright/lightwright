# Changelog

Everything added, changed or removed in LightWright, newest first.
Versions follow major.minor.patch.

## [0.2.0] - unreleased

### Added
- **RAW photos.** Open what the camera's sensor measured: DNG, and the files of Canon (CR2, CR3, CRW), Nikon (NEF), Sony (ARW), Fujifilm (RAF),
  Olympus and OM (ORF), Panasonic (RW2), Pentax (PEF), Samsung (SRW) and Hasselblad cameras. There is more light in them than a screen can show, so
  Highlights and Exposure can bring back a sky that is white in the JPG. "Open RAW" on the home page finds files that a gallery doesn't show.
- **Detail,** next to Effects: Sharpness, Noise and Colour noise.
- **Grading,** next to the mixer: a tint of its own for the shadows, the middle tones and the highlights.

### Changed
- **A new About page** with the real icons of the Plainwright apps, Open for the ones on your phone, What's new, and Report a problem.
- The part that works on pixels is now written in Rust and works outside the memory Android gives an app, which leaves more room for big photos.
- The download is bigger than before, because the engine is in it.

### Good to know
- RAW photos were tested with files made for the tests, and not yet with a file from every camera. If yours doesn't open or has odd colours,
  please report it with the camera's name.
- Noise and sharpness are worked out for the whole photo, not for a mask.

### Permissions
- None, as before.

## [0.1.0] - 2026-12-28

The first test release. The APK on the Releases page is signed and has a SHA-256 checksum next to it.

### Added
- **Your work,** a home page with every photo you worked on, the last one first. All of it is kept by itself after every change: tap a
  picture to go on where you stopped, with everything still changeable.
- **Masks.** Change only a part of the photo: a gradient for a sky, a circle for a face, or what you paint with the brush. Each has eight
  sliders of its own, and there can be eight of them.
- **Curve,** for everything and for red, green and blue.
- **Mixer:** hue, saturation and lightness for each of eight colours.
- **Use on many photos:** one look on up to 50 photos at once, each saved as a copy (Android 10 and newer).
- Zoom in with two fingers. A new first screen.

### Changed
- Selected buttons, sheets and menus are in LightWright's own colours, with a lighter brown in dark mode.
- The tools are a row of icons at the bottom: Presets, Light with the curve, Colour with the mixer, Effects, Masks and Crop. The photo has more
  room, and editing is always on a dark screen.
- Back goes one step at a time: first the picked mask, then the tool, then the photo. A photo opened from the gallery goes back to the gallery.

### Good to know
- Photos you work on are copied into the app, so that your work stays when a photo is deleted from the gallery. Deleting a work frees that
  space again.

### Permissions
- None, as before.

## [0.0.5] - 2026-12-28

### Added
- Copy look and Paste look, under Presets: use the look of one photo on the next, without its crop. It is still there after the app was
  closed.
- Save copy and Share ask for a size when the photo is large enough: full, or smaller, or a width of your own.

### Permissions
- None, as before.

## [0.0.4] - 2026-12-28

### Fixed
- Auto made some photos darker that were only light in places. It now does so only when much of a photo is nearly white.
- Auto brought colour back into a grey photo. It now leaves saturation alone, and vibrance too when it was set.
- With the phone on its side, the photo was squeezed into a strip. The sliders now stand next to it.
- A photo shared to LightWright while cropping another one showed without its look.

### Changed
- Tabs and numbers are easier to read, and the slider for straightening fills from the middle.
- Deleting a preset of your own asks first, and saving one under a name you already have says that it replaces the old one.
- Screen readers say the number a slider stands at.

## [0.0.3] - 2026-12-27

### Added
- Auto: sets the light sliders from the photo itself and adds a little vibrance, as a start to go on from.
- Presets: nine to begin with, and your own, saved from any photo under a name you give.
- Crop: free or held to a shape, straighten, turn by quarters and flip.
- Effects: clarity, vignette and grain.
- Reset for one group of sliders at a time.

### Permissions
- None, as before.

## [0.0.2] - 2026-12-27

### Added
- Open a photo with Android's own photo picker, or share it to LightWright from the gallery.
- Light: exposure, contrast, highlights, shadows, whites and blacks. Raising exposure doesn't burn out the sky, and opening shadows
  leaves no glowing edges.
- Colour: temperature, tint, vibrance, which spares skin, and saturation.
- Hold the photo to see the original. Tap a number to set its slider back, Reset for all of them, and undo and redo.
- Save copy: at full size, into Pictures/LightWright. The photo you opened is never changed. Or share it straight away.
- docs/FEEL.md: how LightWright should feel to people coming from Lightroom, written clean-room.

### Good to know
- A saved copy doesn't carry the original's date, place or camera details.
- RAW photos and masks come later.

### Development
- The light and colour maths is ported to Kotlin from [craft-libs](https://github.com/storytold/craft-libs) and
  [LightCraft](https://github.com/storytold/lightcraft) by the ArtCraft Team, under the MIT License. See NOTICE.

### Permissions
- None, as in 0.0.1.

## [0.0.1] - 2026-12-26

### Added
- App setup: Kotlin and Jetpack Compose, for Android 9 (API 28) and newer.
- Application ID `app.plainwright.light`.
- Photo screen with an empty state. Opening a photo comes in the next versions.
- About Plainwright screen, from plainwright-common.
- LightWright app icon, including the themed icon on Android 13 and newer.
- Backup rules: edits and presets can move to a new phone directly but are never copied to a cloud account.
- Automatic build and tests on GitHub Actions for every push and pull request.

### Permissions
- None. LightWright does not ask for internet access or anything else.
