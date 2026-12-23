# Xiaomi phones

Findings from a Xiaomi phone on HyperOS 3.0 (Android 16), December 2026.

## The wallpaper doesn't pan on the home screen

**Symptom.** Our live wallpaper stays centred when you swipe between home screen pages. The app's own dashboard
still pans it.

**Cause.** The engine pans by the `xOffset` the launcher reports in `onOffsetsChanged`. Xiaomi's launcher only
reports scrolling while this setting is 1:

```sh
adb shell settings get secure pref_key_wallpaper_screen_scrolled_span   # 0 = off, 1 = on
```

When it's 0, the launcher reports the same offset on every page. Older MIUI versions showed the switch when you held
the image in the Gallery's set-wallpaper preview. HyperOS 3 has no menu for it any more, so once it's off the phone
itself has no way to turn it back on.

**How to tell.** Swipe between home screen pages while you watch what the launcher reports:

```sh
adb shell dumpsys window windows | grep -o "mWallpaperX=[^ ]*\|mWallpaperXStep=[^ ]*"
```

If `mWallpaperX` stays the same on every page, the launcher isn't reporting scrolling, and the engine isn't at fault.

**Fix, on the phone.** Settings → "Scroll with the home screen", which only shows on Xiaomi phones:

1. In Developer options, turn on **USB debugging (Security settings)**, next to the normal USB debugging switch.
   Without it, adb isn't allowed to change secure settings and fails with
   `Permission denial, must have one of: [android.permission.WRITE_SECURE_SETTINGS]`. Shizuku runs as adb, so it has
   the same limit. Xiaomi asks you to sign in to a Xiaomi account first, and sometimes to have a SIM card in the phone.
2. Install [Shizuku](https://shizuku.rikka.app/) and start it with wireless debugging.
3. Tap "Scroll with the home screen" and allow the app in Shizuku's dialog.
4. Swipe between home screen pages. If the wallpaper doesn't move yet, press Home or lock and unlock the phone.
5. Turn USB debugging (Security settings) and wireless debugging off again. Scrolling stays on.

Shizuku is needed only this once. It grants the app `WRITE_SECURE_SETTINGS`, which lasts until the app is uninstalled,
and from then on the app changes the setting itself (`LauncherScrolling`).

**Fix, with a computer.** Do step 1, then grant the same permission with adb, and tap "Scroll with the home screen":

```sh
adb shell pm grant com.cheshire.wallpaperswitcher android.permission.WRITE_SECURE_SETTINGS
```

(The debug build is `com.cheshire.wallpaperswitcher.debug`.) Then turn USB debugging (Security settings) off again.

To change the setting once, without the app keeping it on:

```sh
adb shell settings put secure pref_key_wallpaper_screen_scrolled_span 1
```

**To turn scrolling off,** take the permission away first, or the live wallpaper turns the setting back on. This needs
USB debugging (Security settings) too:

```sh
adb shell pm revoke com.cheshire.wallpaperswitcher android.permission.WRITE_SECURE_SETTINGS
adb shell settings put secure pref_key_wallpaper_screen_scrolled_span 0
```

## HyperOS turns the setting off again

Xiaomi's wallpaper app (`com.miui.miwallpaper`) writes 0 to the setting itself. This comes from reading
[HyperOS3ScrollSetter](https://github.com/BlizzardAn225/HyperOS3ScrollSetter) (December 2026), which makes Xiaomi's own
still wallpapers scroll on HyperOS 3 and 4. We haven't seen it on a phone ourselves. According to that project:

- Without root, it writes the same setting through Shizuku, over and over for 4 seconds while it restarts Xiaomi's
  wallpaper app, and it has to be done again after every restart of the phone.
- With root, it hooks Xiaomi's wallpaper app to block the writes of 0, and to undo HyperOS 4's limit on the size of the
  wallpaper's surface.

We need neither the restart nor the hooks, because our engine draws the wallpaper itself. The live wallpaper is always
running, so it watches the setting and turns it back on (`LauncherScrolling.keepOn`). If the setting goes off
again every time, it gives up after 5 tries, until the setting has stayed on for a minute or the wallpaper restarts.

## Ideas we didn't build

- **Pan by touch.** The engine could follow your finger on the home screen without the launcher. It wouldn't know
  where the pages begin and end, and it isn't known whether HyperOS passes home screen touches to the wallpaper.
- **Another launcher.** Any launcher that reports scrolling, such as Lawnchair or Nova, pans our wallpaper with no
  change to the app. With a launcher other than the phone's own, the home and recents gesture animations look
  plainer.

## Speed

The debug build is several times slower than release on this phone and feels laggy. Judge speed with the
`optimized` build type (see [AGENTS.md](../AGENTS.md)). On the same phone, 99% of frames were drawn within 81 ms
in the debug build, and within 27 ms in the optimized build.
