# Plan

How to work through [todo.md](todo.md), in order. Each step is one commit. Tick its box in todo.md in the
same commit. Line numbers are as of `233668c` and shift as you go, so search for the code rather than the line.

Before every commit, run what CI runs:

```sh
./gradlew spotlessApply spotlessCheck assembleDebug testDebugUnitTest
```

Steps marked **Device** also need a check on a phone, since the engine and UI flows have no automated tests.

Two steps need a decision from you first: step 3 (what "Next" does with the engine off) and step 12 (the name for "To Remove").

| Phase | Steps | Size |
| --- | --- | --- |
| 1. Quick fixes | 1–5 | A few lines each, independent of each other |
| 2. Engine | 6–7 | The biggest change. Do 6 before 7 |
| 3. Data and errors | 8–11 | Mostly the repository. Do 8 before 9 |
| 4. UI | 12–14 | Naming, component refactor, scroll preview |

---

## Phase 1: Quick fixes

### 1. Back button and rotation

Fixes: "System back on Settings closes the app", "Rotating the phone sends you back to Dashboard".

In [MainAppShell.kt](app/src/main/java/com/cheshire/wallpaperswitcher/ui/MainAppShell.kt):
- Add `Screen.parent()`: `Notch` → `Settings`, `Dashboard` → `null`, everything else → `Dashboard`.
  Use it in `AppTopBar`'s `onBack`, which has the same logic inline today.
- Add one `BackHandler(enabled = currentScreen != Screen.Dashboard)` at the top of `MainAppShell` that goes to
  `currentScreen.parent()`. It's composed before the screens, so the grid's own `BackHandler`
  (which closes search first) still wins.
- Remove the now redundant `BackHandler` in `NotchSettingsScreen`.
- Change `remember { mutableStateOf(Screen.Dashboard) }` to `rememberSaveable`. Enums are saveable as they are.

Device: Back on Settings → Dashboard. Back on Notch → Settings. Back on Dashboard → app closes.
Rotate on Library → stays on Library.

### 2. History sort

Fixes: "History's Sort menu does nothing".

In `NavigationHost`'s `Screen.History` branch, pass `currentSortOption = viewModel.historySortOption` and
`onSortOptionChange = viewModel::updateHistorySortOption`, the same way `LibraryScreen` does for its tabs.

Device: History → Sort → Name (A-Z) reorders the grid.

### 3. "Next Wallpaper" with the engine off

Fixes: "Next Wallpaper with the engine off shows a warning and then switches anyway".

**Decision needed.** I recommend blocking: the toast already says "Please enable the engine first", and
switching while it's off silently uses up an image from the queue. That's an `if/else` around
`viewModel.nextWallpaper()` at [MainAppShell.kt:117](app/src/main/java/com/cheshire/wallpaperswitcher/ui/MainAppShell.kt#L117).
The other option is to delete the toast.

### 4. Notch sliders save on release

Fixes: "The sliders save on every drag frame".

In [NotchSettingsScreen.kt](app/src/main/java/com/cheshire/wallpaperswitcher/ui/screens/NotchSettingsScreen.kt):
- Replace `val settings = viewModel.notchSettings` with a local draft:
  `var settings by remember(viewModel.notchSettings) { mutableStateOf(viewModel.notchSettings) }`.
  The in-app preview and the "Height: …px" labels already read `settings`, so they follow the drag.
- Sliders: `onValueChange` only updates the draft, and `onValueChangeFinished = { viewModel.updateNotchSettings(settings) }`.
- The switch and colour choices keep saving right away.

Device: dragging is smooth, and the live wallpaper picks up the new height when you let go.

### 5. Permissions and dead code

Fixes: "Remove unneeded permissions", "Remove dead code".

- [AndroidManifest.xml](app/src/main/AndroidManifest.xml): delete the `READ_MEDIA_IMAGES` and
  `READ_EXTERNAL_STORAGE` entries. That was the only `tools:` use, so delete `xmlns:tools` too.
- Delete [InformationDialog.kt](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/InformationDialog.kt).
- [Theme.kt](app/src/main/java/com/cheshire/wallpaperswitcher/ui/theme/Theme.kt): delete `DarkColorScheme`,
  `LightColorScheme` and the `dynamicColor` parameter, so the `when` becomes a plain `if (darkTheme)`.
  Their colours in [Color.kt](app/src/main/java/com/cheshire/wallpaperswitcher/ui/theme/Color.kt) are then unused.
  Delete them, and the file if nothing else is left.

Device: picking the folder on a fresh install still works with no permission prompt.

---

## Phase 2: Engine

### 6. The engine watches DataStore

Fixes the simplification, plus "A flipped wallpaper comes back unflipped" and "The broadcast receiver is exported".

[WallpaperRepository.kt](app/src/main/java/com/cheshire/wallpaperswitcher/data/WallpaperRepository.kt):
- Add `getCurrentWallpaper(): Flow<SetImageRequest?>`. It's one `dataStore.data.map { }` that builds the request
  from the URI and the flipped flag in the same snapshot. Don't `combine` two flows, because that can briefly
  pair the new URI with the old flag.
- Delete both `sendBroadcast` blocks, in `updateNotchSettings` and `updateCurrentWallpaper`.

[ScrollingWallpaperService.kt](app/src/main/java/com/cheshire/wallpaperswitcher/service/ScrollingWallpaperService.kt):
- Delete the receiver, the `IntentFilter`, `registerReceiver` / `unregisterReceiver` and `serviceScope`.
- Give each engine `private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)`.
  The preview and the real wallpaper are separate engines, so each needs its own.
- In `Engine.onCreate`, launch two collectors:
  - `repository.getCurrentWallpaper().distinctUntilChanged().collectLatest { req -> req?.let { loadWallpaper(it.uri, it.isFlipped) } }`
  - `repository.getNotchSettings().distinctUntilChanged().collect { renderer.updateNotchSettings(it); scheduleDraw() }`

  The first value covers startup, and later values cover changes.
  `distinctUntilChanged` matters: DataStore emits on every edit, including saving the library tab.
- In `Engine.onDestroy`, cancel `engineScope` **before** `renderer.recycle()`, so a load in progress can't
  hand a bitmap to a recycled renderer.

[SetImageRequest.kt](app/src/main/java/com/cheshire/wallpaperswitcher/data/SetImageRequest.kt): drop `@Parcelize`
and `Parcelable`, and remove `id("kotlin-parcelize")` from [app/build.gradle.kts](app/build.gradle.kts).

Tests: a repository test that `getCurrentWallpaper()` emits `null` first, then the request with the right flag
after `updateCurrentWallpaper(uri, name, isFlipped = true)`.

Device:
- Next → the home screen changes.
- Flip an image → Settings → Restart engine → it's still flipped.
- Open the system wallpaper picker preview, then switch from the app → both engines update.
- Change the notch → the live wallpaper updates.

Update the engine section in [AGENTS.md](AGENTS.md).

### 7. Decode off the main thread

Fixes: "Main-thread decoding".

The renderer stays single-threaded. Only the heavy work moves to IO, and the renderer just swaps references on Main.

- [ScrollingWallpaperRenderer.kt](app/src/main/java/com/cheshire/wallpaperswitcher/service/ScrollingWallpaperRenderer.kt):
  - Pull the `createBitmap` scaling in `prepareCachedBitmap` out into a pure function, for example
    `scaleToHeight(original, viewHeight, flipped): Bitmap`, that doesn't touch renderer state.
  - Add `setBitmaps(original, scaled, flipped)`, which recycles the old pair, stores the new one and calls `recalculate()`.
  - Expose the current viewport height.
  - `updateViewport` keeps rescaling on Main. That only happens when the surface changes size, which is rare.
- `loadWallpaper` becomes `suspend`:
  1. Read the viewport height on Main.
  2. `withContext(Dispatchers.IO)`: decode, then `scaleToHeight` if the height is known.
  3. Back on Main: `renderer.setBitmaps(...)`, then `scheduleDraw()`.
- `collectLatest` cancels a load that's still running when a newer wallpaper arrives. Recycle the bitmaps from a
  cancelled load (`try/finally`, or `invokeOnCompletion`) so tapping Next quickly doesn't leak memory.

Device: tap Next quickly 5–10 times with the home screen visible. Logcat shows no
`Choreographer: Skipped … frames` from the app, and the last image wins. Rotate while switching, and the image
still fits.

---

## Phase 3: Data and errors

### 8. Atomic file writes

Fixes: "The list files are written in a way a crash can corrupt".

In the repository, wrap every file in `android.util.AtomicFile`. core-ktx adds `writeText`, `readText` and `tryWrite` for it.
- `saveSetToFile` → `atomicFile(name).writeText(...)`.
- `readSetFromFile` → `atomicFile(name).readText()`, treating a missing file as empty.
- `saveCacheToFile` → `startWrite()` / `finishWrite()` / `failWrite()`. The cache can be rebuilt, but the
  same helper costs nothing. `loadCache` → `openRead()`.

Tests: the existing repository tests cover save and read. They must still pass unchanged.

### 9. Sort All Images by date

Fixes: "Newest First / Oldest First in All Images isn't sorted by date".

The smallest fix leaves `applySort` alone and makes the stored list date-ordered:
- `refreshCache`: also query `COLUMN_LAST_MODIFIED`, and sort the list oldest → newest before saving.
  `TIME_ADDED_ASC` (list order) and `TIME_ADDED_DESC` (reversed) are then correct.
- Old cache files are still in provider order and still count as valid. Rename `CACHE_FILE_NAME` to
  `image_cache_v2.txt` and delete `image_cache.txt` once, so every install rebuilds.

Tests: in `WallpaperViewModelTest`, put three files into the mock children cursor with
`COLUMN_LAST_MODIFIED` out of order, and assert `allImagesSorted` is newest first.

### 10. Say when folder access is lost

Fixes: "Losing folder access looks like an empty folder".

- Repository: `hasFolderAccess(uri)` =
  `contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }`.
- ViewModel: `folderAccessLost` state, set at the start of `refreshCache` and cleared in `updateFolderUri`.
  Leave the loading as it is. The flag only explains the empty result.
- UI:
  - Dashboard: a card saying "Can't open the wallpaper folder. It may have been moved or renamed." with a
    "Choose folder" button (`onSelectFolder`).
  - Grid: the same text in place of "No matching wallpapers".

Tests: if Robolectric doesn't track persisted permissions, the existing VM tests will see the flag as true.
That's harmless because nothing asserts it. Add one test for the lost case.

Also fix in this step (found by code review after step 7): when the engine fails to load the current image, nothing
retries it. Choosing the same image again doesn't help, because DataStore doesn't emit when a write leaves the value
unchanged, so the engine gets nothing. In
[ScrollingWallpaperService.kt](app/src/main/java/com/cheshire/wallpaperswitcher/service/ScrollingWallpaperService.kt):
- When `loadWallpaper` fails, keep the request as the engine's failed request. Clear it after a successful load.
- In `onVisibilityChanged(true)`, retry a failed request. Route the retry through the same collector (for example
  `combine` the wallpaper flow with a retry counter), so a retry can't race a newer wallpaper.

Device: pick a folder, rename it in Files, reopen the app → the card shows, and choosing the folder again fixes it.
Then go to the home screen → the wallpaper loads without choosing an image again.

### 11. Lock screen result

Fixes: "Lock screen updated! shows before the lock screen has actually been set".

- `repository.setLockScreen` returns `Boolean`: `true` after `setBitmap`/`setStream`, and `false` from the
  `catch` or when `openInputStream` returns null.
- `viewModel.setLockScreenOnly(request, onDone: (Boolean) -> Unit)`.
- [EnlargedImageDialog.kt](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/EnlargedImageDialog.kt)
  shows "Lock screen updated" or "Couldn't set the lock screen" from `onDone`.

Device: set a large flipped image as the lock screen. The toast appears after a short delay, not instantly.

---

## Phase 4: UI

### 12. One name for "To Remove"

**Decision needed.** I recommend "To Remove" everywhere. It's the Library tab name, so it's the one you
see most:
- the viewer's "Trash" button → "To Remove"
- the Settings row "Marked for deletion" → "To Remove"
- the grid chip "Hide Removed" → "Hide To Remove"

The files and lines are in todo.md.

### 13. Components take values, not the ViewModel

Fixes: "Pass values and callbacks into the small components".

- `EnlargedImageDialog` takes:
  - `isFavorite` and `isToRemove`
  - `loadMetadata: suspend (Uri) -> WallpaperMetadata`
  - `onToggleFavorite` and `onToggleToRemove`
  - `onSetLockScreen: (SetImageRequest, (Boolean) -> Unit) -> Unit` (from step 11)

  Its two callers, Dashboard and the grid, wire these to the ViewModel.
- `AppBottomBar` takes `hasFolder`, `hasImages` and `hasHistory`.
- Add a `@Preview` for each. `ui-tooling-preview` and the debug `ui-tooling` are already dependencies.

Check: the previews render in Android Studio, and the app behaves as before.

### 14. Preview the scrolling on the dashboard card

Fixes: "Preview the scrolling, not a crop".

In [CurrentWallpaperCard.kt](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/CurrentWallpaperCard.kt):
- Get the image's aspect ratio from Coil (`rememberAsyncImagePainter`, and read the intrinsic size once it has
  loaded). Until then, show it cropped as today.
- Inside the clipped card, draw the image at `requiredWidth(cardHeight * aspect)` with `ContentScale.FillHeight`,
  shifted by `Modifier.offset { IntOffset(offsetX, 0) }`. Start centred, like the engine's default `xOffset = 0.5`.
- `Modifier.draggable(Orientation.Horizontal)` changes `offsetX`, clamped so the image edges never come inside
  the card. If the image is narrower than the card, centre it and don't drag, which is what the engine does.
  The dashboard scrolls vertically, so the two gestures don't clash. Tap still opens the viewer.
- Keep `graphicsLayer(scaleX = -1f)` on the image itself, so flipped images pan correctly.
- Optional: a thin full-width strip under the card showing the whole panorama (`ContentScale.Fit`), with an
  outlined box showing the part the card shows. Dragging the strip moves the box.

Device: a wide panorama pans edge to edge, a flipped one pans the same way, and a narrow image stays centred and still.
