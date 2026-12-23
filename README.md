# Wallpaper Switcher

An Android live wallpaper that shows images from a folder you pick, one at a time. You switch to the next one
when you feel like it. Wide images, such as panoramas, scroll sideways as you swipe between home screen pages.

<p>
  <img src="docs/screenshots/home.png" width="200" alt="The main screen: the current wallpaper, a favorite, with Trash, Favorite and Next below it">
  <img src="docs/screenshots/library.png" width="200" alt="The Library: a grid of the folder's images, with badges for the one on screen and the favorites">
  <img src="docs/screenshots/viewer.png" width="200" alt="The viewer: one image full screen, with Trash, Flip, Whole image, Favorite and Use as">
  <img src="docs/screenshots/home-screen.png" width="200" alt="A home screen with the panorama as its wallpaper">
</p>

## Features

- **Your own folder.** Pick any folder of images (JPEG, PNG, WebP, BMP or GIF). The app reads it in place and
  never copies or changes your files.
- **Next** shows an image you haven't seen this round, so the whole folder comes round before anything repeats.
- **Panoramas scroll.** An image wider than the screen pans as you swipe between home screen pages, like a
  built-in wallpaper. Flip mirrors an image if it looks better the other way round.
- **Library** with four tabs: All, Favorites, Trash, and Queue (what's up next, and what you've already seen).
  Search by name, sort by name or date, and swipe through the images full screen.
- **Trash** marks images you want gone, and they stop showing. Nothing is deleted: delete the files yourself when
  you're ready.
- **Lock screen:** "Use as" can also put an image on the lock screen as a still picture.
- **Notch bar:** an optional bar across the top of the wallpaper that hides a camera cutout.
- Material 3 design that follows your phone's colours.

Favorites, Trash and the history are plain text files of image names, in the folder shown under Settings → App data
folder.

## Install

There's no Play Store release. Build it from source:

1. Install [Android Studio](https://developer.android.com/studio), or a JDK 21 and the Android SDK.
2. Connect a phone running **Android 15 or later** with USB debugging on.
3. Run:

   ```sh
   ./gradlew installDebug
   ```

This installs "Wallpapers (Debug)". Open it, pick your folder under Settings → Image folder, then choose Settings →
Live wallpaper picker and set it as your wallpaper.

### Xiaomi phones

If wide images stop scrolling on a Xiaomi phone (MIUI or HyperOS), the launcher has stopped reporting scrolling to
wallpapers. Settings → "Scroll with the home screen" turns it back on, with [Shizuku](https://shizuku.rikka.app/) the
first time. [docs/xiaomi.md](docs/xiaomi.md) has the steps.

## Development

Kotlin and Jetpack Compose, with Hilt for dependency injection. [AGENTS.md](AGENTS.md) describes the code layout,
how a wallpaper change reaches the engine, the conventions, and the design decisions to keep.

```sh
./gradlew spotlessCheck assembleDebug testDebugUnitTest
```

CI runs the same command on every pull request.
