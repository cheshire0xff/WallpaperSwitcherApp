# AGENTS.md

Wallpaper Switcher is an Android live wallpaper app. You pick a folder of images (mostly in a phone's aspect ratio, some
wider), and the app shows one at a time as a live wallpaper. A wider image scrolls sideways as you swipe between home
screen pages.
You switch images by hand inside the app ("Next Wallpaper", or "Use as" in the viewer). The app keeps a shuffled
queue, a history of seen images, favourites, and a "To Remove" list.

## Build and test

CI ([.github/workflows/ci.yml](.github/workflows/ci.yml), JDK 21) runs:

```sh
./gradlew spotlessCheck assembleDebug testDebugUnitTest
```

- Run `./gradlew spotlessApply` before committing. Formatting is ktlint via Spotless, and
  [.editorconfig](.editorconfig) exempts `@Composable` functions from the function naming rule.
- Run one test class: `./gradlew testDebugUnitTest --tests '*WallpaperRepositoryTest'`.
- Unit tests are Robolectric tests in [app/src/test](app/src/test). `WallpaperViewModelTest` fakes the folder
  with a `TestContentProvider` that returns mock cursors. `app/src/androidTest` is empty.
- The live wallpaper engine has no tests. Check engine changes on a device.

## Stack

Kotlin, Jetpack Compose, Material 3 (dynamic colour), Hilt, DataStore Preferences, Coil 2, and the Storage Access
Framework (`OpenDocumentTree` + `DocumentsContract`). minSdk 35, targetSdk 36, so no SDK version checks are needed.
Versions are in [gradle/libs.versions.toml](gradle/libs.versions.toml).

## Layout

All code is under `app/src/main/java/com/cheshire/wallpaperswitcher/`.

| Path | What it is |
| --- | --- |
| `data/WallpaperRepository.kt` | `@Singleton`. DataStore for settings and the current wallpaper, plain text files in `baseDir` for history, favourites, "To Remove" and the folder listing cache. SAF folder queries. Lock screen setting. |
| `ui/viewmodel/WallpaperViewModel.kt` | The single `@HiltViewModel`. Compose state (`mutableStateOf` with `private set`, `derivedStateOf` for sorted lists) and the shuffle queue (`WallpaperPlaylist`). |
| `ui/MainAppShell.kt` | Navigation: a `Screen` enum and a `when`. No navigation library. |
| `ui/screens/`, `ui/components/` | Compose screens and pieces. Most take the whole `WallpaperViewModel`. |
| `service/ScrollingWallpaperService.kt` | The `WallpaperService`. One `ScrollingEngine` per surface (the real wallpaper and the system picker's preview are separate engines), drawn with `Choreographer`. |
| `service/ScrollingWallpaperRenderer.kt` | Scales the image to the screen height once and caches it, so each frame only translates the cached bitmap by the launcher's `xOffset`. Draws the optional notch bar. |
| `util/NotchPathUtil.kt` | The notch bar's shape, shared by the engine and the in-app notch preview. |
| `util/DLog.kt` | Debug-only logging. |

### How a wallpaper change reaches the engine

The ViewModel calls `repository.updateCurrentWallpaper(...)`, which writes the URI, name and flip to DataStore.
Each engine collects `repository.getCurrentWallpaper()` and `repository.getNotchSettings()` in its own
`engineScope`, with `distinctUntilChanged`, so the first value loads the wallpaper at startup and later values
apply changes. Anything that writes DataStore changes the wallpaper. There are no broadcasts.
If a load fails (for example, folder access was lost), the engine retries it the next time it becomes visible.

## Decisions to keep

These look like things to fix, but they're deliberate:

- **The playlist lives in the ViewModel.** The owner only switches wallpapers from inside the app. Don't move it to
  a singleton, and don't add background rotation, a Quick Settings tile or shortcuts unless asked.
- **The renderer keeps a pre-scaled copy of the bitmap.** That's a performance fix (commit `27f39c8`), so frames
  only translate. Don't go back to scaling per frame.
- **The dashboard is about the current image.** It should take most of the screen. Don't add rows or cards that
  take space from it.
- **The grid's search drop-down stays,** even though the grid also filters as you type. It shows the file names.

## Conventions

- Logging: `DLog.d/i/v` for debug output (logs only in debug builds), `Log.e` for errors.
- UI strings are hardcoded in Kotlin, not in `strings.xml`. Match that.
- Commit messages: one short sentence, sentence case, ending with a period, for example
  "Hide notch bar can be rounded.".
- The debug build has the `.debug` application ID suffix and is called "Wallpapers (Debug)", so it installs
  next to the release build. To make it the live wallpaper, use Settings → Restart Engine, which opens the system
  live wallpaper picker.
- Version: `versionCode` / `versionName` in [app/build.gradle.kts](app/build.gradle.kts). Only bump them for a release.

## Don't touch

- `wallpapers/`: a local, gitignored folder of the owner's images. Don't read, move or commit it.
- `local.properties`: release signing paths and passwords. Never print or commit it.

## Work in progress

- [todo.md](todo.md): bugs, simplifications, cleanups and features found in a design review.
- [plan.md](plan.md): the order to do them in, one commit per step. Tick the todo.md box in the same commit.
