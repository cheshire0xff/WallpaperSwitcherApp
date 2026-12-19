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
the image in the Gallery's set-wallpaper preview. HyperOS 3 has no menu for it any more, so once it's off you can't
turn it back on from the phone.

**How to tell.** Swipe between home screen pages while you watch what the launcher reports:

```sh
adb shell dumpsys window windows | grep -o "mWallpaperX=[^ ]*\|mWallpaperXStep=[^ ]*"
```

If `mWallpaperX` stays the same on every page, the launcher isn't reporting scrolling, and the engine isn't at fault.

**Fix.**

1. In Developer options, turn on **USB debugging (Security settings)**, next to the normal USB debugging switch.
   Without it, adb isn't allowed to change secure settings and fails with
   `Permission denial, must have one of: [android.permission.WRITE_SECURE_SETTINGS]`.
   Xiaomi asks you to sign in to a Xiaomi account first, and sometimes to have a SIM card in the phone.
2. Run:

   ```sh
   adb shell settings put secure pref_key_wallpaper_screen_scrolled_span 1
   ```

3. Swipe between home screen pages. If the wallpaper doesn't move yet, press Home or lock and unlock the phone.
4. Turn USB debugging (Security settings) off again. The setting stays at 1.

Choosing a wallpaper in Xiaomi's own settings or theme app may set it back to 0. That hasn't been seen yet, but if
panning stops again, check the setting first.

## Ideas we didn't build

- **Change the setting from the app.** An app can only do that with `WRITE_SECURE_SETTINGS`, which Android never
  gives an app on its own. Granting it takes a computer once:
  `adb shell pm grant com.cheshire.wallpaperswitcher android.permission.WRITE_SECURE_SETTINGS`, which on Xiaomi
  also needs USB debugging (Security settings). After that, a button in the app could fix the setting. That's worth
  building only if the setting keeps going back to 0.
- **Pan by touch.** The engine could follow your finger on the home screen without the launcher. It wouldn't know
  where the pages begin and end, and it isn't known whether HyperOS passes home screen touches to the wallpaper.
- **Tell the user that panning has stopped.** Since Android 12, ordinary apps can't read settings that aren't
  public, so the app probably can't read this one.
- **Another launcher.** Any launcher that reports scrolling, such as Lawnchair or Nova, pans our wallpaper with no
  change to the app. With a launcher other than the phone's own, the home and recents gesture animations look
  plainer.

## Speed

The debug build is several times slower than release on this phone and feels laggy. Judge speed with the
`optimized` build type (see [AGENTS.md](../AGENTS.md)). On the same phone, 99% of frames were drawn within 81 ms
in the debug build, and within 27 ms in the optimized build.
