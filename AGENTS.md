# AGENTS.md

Wallpaper Switcher is an Android live wallpaper app. You pick a folder of images (mostly in a phone's aspect ratio, some
wider), and the app shows one at a time as a live wallpaper. A wider image scrolls sideways as you swipe between home
screen pages.
You switch images by hand inside the app ("Next Wallpaper", or "Use as" in the viewer). The app keeps a shuffled
queue, a history of seen images, favorites, and a Trash (images to delete later, kept in `to_remove.txt`).

## Build and test

CI ([.github/workflows/ci.yml](.github/workflows/ci.yml), JDK 21) runs:

```sh
./gradlew spotlessCheck assembleDebug testDebugUnitTest
```

- Run `./gradlew spotlessApply` before committing. Formatting is ktlint via Spotless, and
  [.editorconfig](.editorconfig) exempts `@Composable` functions from the function naming rule.
- Run one test class: `./gradlew testDebugUnitTest --tests '*WallpaperRepositoryTest'`.
- Unit tests are Robolectric tests in [app/src/test](app/src/test). They fake the folder with
  `testutil/TestFolder.kt`, a `TestContentProvider` that returns mock cursors. `app/src/androidTest` is empty.
- The screens have Compose tests there too (`ui/components/*Test.kt`, `ui/screens/*Test.kt`), with the `v2`
  compose rules. `testutil/ViewModelFixture.kt` builds a real ViewModel on the fake folder; pass
  `replaceMain = false` in Compose tests, so Coil's main-thread work stays on the main thread. Window insets are
  zero under Robolectric, so layout around the system bars still needs the emulator.
- The live wallpaper engine has no tests. Check engine changes on a device. On Xiaomi phones, read
  [docs/xiaomi.md](docs/xiaomi.md) first: the launcher there can stop reporting scrolling.

## Stack

Kotlin, Jetpack Compose, Material 3 (dynamic colour), Hilt, DataStore Preferences, Coil 2, and the Storage Access
Framework (`OpenDocumentTree` + `DocumentsContract`). minSdk 35, targetSdk 36, so no SDK version checks are needed.
Versions are in [gradle/libs.versions.toml](gradle/libs.versions.toml).

## Layout

All code is under `app/src/main/java/com/cheshire/wallpaperswitcher/`.

| Path | What it is |
| --- | --- |
| `data/Wallpaper.kt` | `Wallpaper(uri, name)`, `ImageInfo` (file and pixel size) and `CurrentWallpaper` (a wallpaper and its flip). |
| `data/WallpaperRepository.kt` | `@Singleton`. Storage only: DataStore for settings and the current wallpaper, plain text files in `baseDir` for history, favorites, Trash and the folder listing cache. SAF folder queries, the folder's name, image info. |
| `data/SystemWallpaper.kt` | `@Singleton`. The `WallpaperManager` calls: is our engine on, does it cover the lock screen, set the lock screen, the live wallpaper picker's intent. |
| `data/LauncherScrolling.kt` | `@Singleton`. The secure setting that makes Xiaomi's launcher report scrolling: read it, turn it on, and keep it on while the engine runs. `ShizukuGrant.kt` gets the permission for it. See [docs/xiaomi.md](docs/xiaomi.md). |
| `domain/WallpaperLibrary.kt` | `@Singleton`. Owns the folder, its images and the lists of names (seen, favorites, trash) as `StateFlow`s. Each list changes under its own `Mutex`. |
| `domain/WallpaperSwitcher.kt` | `@Singleton`. Owns the shuffle queue (`WallpaperPlaylist`) and switching: Next, showing a chosen image, a new round. One switch at a time, under a `Mutex`. |
| `di/AppModule.kt` | Hilt bindings, and `@ApplicationScope`: a scope for work that must finish even if its screen closes. |
| `ui/viewmodel/WallpaperViewModel.kt` | The single `@HiltViewModel`. Compose copies of the library's and switcher's state (`mutableStateOf` with `private set`), sorted lists (`derivedStateOf`), and screen state: sort options, the library tab, the notch settings, the system status. Actions go to the library and switcher. |
| `ui/MainAppShell.kt` | Navigation: a `Screen` enum and a `when`. No navigation library. |
| `ui/screens/`, `ui/components/` | Compose screens and pieces. Most take the whole `WallpaperViewModel`. |
| `service/ScrollingWallpaperService.kt` | The `WallpaperService`. One `ScrollingEngine` per surface (the real wallpaper and the system picker's preview are separate engines), drawn with `Choreographer`. |
| `service/ScrollingWallpaperRenderer.kt` | Scales the image to the screen height once and caches it, so each frame only translates the cached bitmap by the launcher's `xOffset`. Draws the optional notch bar. |
| `util/NotchPathUtil.kt` | The notch bar's shape, shared by the engine and the in-app notch preview. |
| `util/DLog.kt` | Debug-only logging. |

### How a wallpaper change reaches the engine

`WallpaperSwitcher` calls `repository.updateCurrentWallpaper(...)`, which writes the URI, name and flip to DataStore.
Each engine collects `repository.getCurrentWallpaper()` and `repository.getNotchSettings()` in its own
`engineScope`, with `distinctUntilChanged`, so the first value loads the wallpaper at startup and later values
apply changes. Anything that writes DataStore changes the wallpaper. There are no broadcasts.
If a load fails (for example, folder access was lost), the engine retries it the next time it becomes visible.

## Decisions to keep

These look like things to fix, but they're deliberate:

- **Switching lives in `WallpaperSwitcher`, not in a screen,** so a background trigger can use it later. The owner
  switches wallpapers by hand inside the app today: don't add triggers (a schedule, a Quick Settings tile,
  shortcuts) unless asked (issue #5).
- **The renderer keeps a pre-scaled copy of the bitmap.** That's a performance fix (commit `27f39c8`), so frames
  only translate. Don't go back to scaling per frame.
- **The dashboard is about the current image.** It should take most of the screen. Don't add rows or cards that
  take space from it.
- **The grid's search drop-down stays,** even though the grid also filters as you type. It shows the file names.
- **The Library has four tabs and there's no bottom bar:** All, Favorites, Trash and Queue. Queue has an "Up next" /
  "History" switch and remembers the last one. Five tabs didn't fit: the last was hidden until you swiped the tab row.
- **Thumbnails stay tall,** three per row. Most images are phone-shaped, so wide cells were tried and rejected.
- **"Trash" is the name everywhere,** as in Files and Photos, where Trash doesn't delete either. The file is still
  `to_remove.txt`.
- **Actions sit in one bar** below the image (`ActionBar` in `ImageActions.kt`): Trash at the start, icon-only
  toggles in the middle that change shape when on, and the main action as a labelled button at the end. Four other
  styles were tried on the phone and rejected. A toggle that's on is a darker shade of the bar, not a colour of its
  own: red, tertiary and white were tried and looked out of place.
- **Saved names that match no image are kept,** and only counted in Settings. After a rename that hasn't synced, or
  with the wrong folder picked, dropping them would lose the favorites.

## Conventions

- Logging: `DLog.d/i/v` for debug output (logs only in debug builds), `Log.e` for errors.
- UI strings are hardcoded in Kotlin, not in `strings.xml`. Match that.
- Commit messages: one short sentence, sentence case, ending with a period, for example
  "Hide notch bar can be rounded.".
- The debug build has the `.debug` application ID suffix and is called "Wallpapers (Debug)", so it installs
  next to the release build. To make it the live wallpaper, use Settings → Live wallpaper picker, which opens the system
  live wallpaper picker.
- `./gradlew assembleOptimized` builds like release (R8, not debuggable, no debug logs) but with the debug key and
  the `.debug` ID, so it installs over the debug build and keeps its data. Judge speed with it: the debug build is
  several times slower. After `adb install`, open the app once, then
  `adb shell cmd package compile -m speed-profile -f com.cheshire.wallpaperswitcher.debug` compiles it as a Play
  install would.
- Version: `versionCode` / `versionName` in [app/build.gradle.kts](app/build.gradle.kts). Only bump them for a release.

## Don't touch

- `wallpapers/`: a local, gitignored folder of the owner's images. Don't read, move or commit it.
- `local.properties`: release signing paths and passwords. Never print or commit it.

## Work in progress

Bugs and ideas are GitHub issues. The design review and its plan (todo.md and plan.md) are done and deleted; their
steps are in the git history, one commit each.
