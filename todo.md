# TODO

Found during the design review. Line numbers are as of commit `233668c`.

## Bugs

### Wallpaper engine

- [x] **Main-thread decoding: `loadWallpaper` decodes the full-resolution image on the main thread.**
  `BitmapFactory.decodeStream`
  ([ScrollingWallpaperService.kt:212](app/src/main/java/com/cheshire/wallpaperswitcher/service/ScrollingWallpaperService.kt#L212))
  runs from the broadcast receiver's `onReceive` and from a `Dispatchers.Main` scope. The renderer's
  `createBitmap` scaling step
  ([ScrollingWallpaperRenderer.kt:175](app/src/main/java/com/cheshire/wallpaperswitcher/service/ScrollingWallpaperRenderer.kt#L175))
  runs there too. Both block the engine's thread, so it skips frames while switching.
  Fix: decode with `withContext(Dispatchers.IO)` and hand the bitmap to the renderer on Main,
  so the renderer stays single-threaded.
- [x] **A flipped wallpaper comes back unflipped after a reboot or engine restart.**
  On startup the engine calls `loadWallpaper(it)` without the flipped flag
  ([ScrollingWallpaperService.kt:121](app/src/main/java/com/cheshire/wallpaperswitcher/service/ScrollingWallpaperService.kt#L121)).
  Fix: also read `repository.isCurrentWallpaperFlipped().first()`. The DataStore simplification below fixes this too.
- [x] **The broadcast receiver is exported.** It's registered with `RECEIVER_EXPORTED`
  ([ScrollingWallpaperService.kt:114](app/src/main/java/com/cheshire/wallpaperswitcher/service/ScrollingWallpaperService.kt#L114)),
  so any app on the device can send `UPDATE_WALLPAPER` / `UPDATE_NOTCH`.
  Fix: use `RECEIVER_NOT_EXPORTED`. The DataStore simplification below removes the receiver entirely.

### Navigation

- [x] **System back on Settings closes the app.** Only the Notch and grid screens have a `BackHandler`;
  Settings has none ([MainAppShell.kt](app/src/main/java/com/cheshire/wallpaperswitcher/ui/MainAppShell.kt)).
- [x] **Rotating the phone sends you back to Dashboard.** `currentScreen` uses `remember` instead of `rememberSaveable`
  ([MainAppShell.kt:58](app/src/main/java/com/cheshire/wallpaperswitcher/ui/MainAppShell.kt#L58)).

### Library and sorting

- [x] **History's Sort menu does nothing.** The History screen doesn't pass `currentSortOption` / `onSortOptionChange`
  ([MainAppShell.kt:183](app/src/main/java/com/cheshire/wallpaperswitcher/ui/MainAppShell.kt#L183)),
  and `updateHistorySortOption` is never called.
- [x] **"Newest First" / "Oldest First" in All Images isn't sorted by date.** It uses whatever order the
  document provider returned the files in
  ([WallpaperViewModel.kt:91-92](app/src/main/java/com/cheshire/wallpaperswitcher/ui/viewmodel/WallpaperViewModel.kt#L91-L92)),
  and that order isn't guaranteed. (In Favorites, History and To Remove it's the order items were added
  to the list, which does work.) Fix: fetch `COLUMN_LAST_MODIFIED` in `refreshCache` and sort on it.

### Notch settings

- [x] **The sliders save on every drag frame.** Each change writes DataStore and sends a broadcast
  ([NotchSettingsScreen.kt:152](app/src/main/java/com/cheshire/wallpaperswitcher/ui/screens/NotchSettingsScreen.kt#L152),
  [:165](app/src/main/java/com/cheshire/wallpaperswitcher/ui/screens/NotchSettingsScreen.kt#L165)).
  Fix: keep the value locally while dragging and save it in `onValueChangeFinished`.

### Feedback and errors

- [x] **"Next Wallpaper" with the engine off shows a warning and then switches anyway**
  ([MainAppShell.kt:117](app/src/main/java/com/cheshire/wallpaperswitcher/ui/MainAppShell.kt#L117)).
  Pick one: block the switch, or switch without the warning.
- [x] **"Lock screen updated!" shows before the lock screen has actually been set**
  ([EnlargedImageDialog.kt:276](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/EnlargedImageDialog.kt#L276)),
  and failures are only logged
  ([WallpaperRepository.kt:406](app/src/main/java/com/cheshire/wallpaperswitcher/data/WallpaperRepository.kt#L406)).
  Fix: show the toast after `setLockScreen` returns, and report failures.
- [x] **Losing folder access looks like an empty folder.** If the folder is moved or renamed and the saved
  access permission is lost, `refreshCache` logs the error and returns an empty list
  ([WallpaperRepository.kt:273](app/src/main/java/com/cheshire/wallpaperswitcher/data/WallpaperRepository.kt#L273)),
  and the grid just says "No matching wallpapers"
  ([ImageGridScreen.kt:270](app/src/main/java/com/cheshire/wallpaperswitcher/ui/screens/ImageGridScreen.kt#L270)).
  Fix: check `contentResolver.persistedUriPermissions` and ask the user to pick the folder again.

### Data

- [x] **The list files are written in a way a crash can corrupt.** `saveSetToFile` uses `writeText`
  ([WallpaperRepository.kt:169](app/src/main/java/com/cheshire/wallpaperswitcher/data/WallpaperRepository.kt#L169)),
  so a crash or kill mid-write can truncate favourites, history or to-remove.
  Fix: write through `AtomicFile`.

## Simplifications

- [x] **Have the engine watch DataStore instead of listening for broadcasts.** Right now the engine reads
  DataStore once at startup and then gets the same values again through broadcasts the repository sends right after
  each write ([WallpaperRepository.kt:139](app/src/main/java/com/cheshire/wallpaperswitcher/data/WallpaperRepository.kt#L139),
  [:374](app/src/main/java/com/cheshire/wallpaperswitcher/data/WallpaperRepository.kt#L374)).
  The service runs in the app's process and shares the `@Singleton` repository, so it can collect the flows directly.
  The first value covers startup and later values cover updates, so there's only one path.
  - Removes: the receiver, its `IntentFilter`, register/unregister, both `sendBroadcast` blocks, the defaults
    copied into `getIntExtra(...)`, and `@Parcelize` on `SetImageRequest` (plus the `kotlin-parcelize` plugin).
  - Also fixes two bugs above: the flipped-on-restart bug and the exported receiver.
  - Things to get right:
    - Add `distinctUntilChanged()`. DataStore emits on every edit (for example saving the library tab),
      and without it the engine would decode the wallpaper again each time.
    - Read the URI and the flipped flag from one snapshot (a single `map` returning `SetImageRequest?`),
      not with `combine` over two flows. `combine` can briefly emit the new URI with the old flag and decode twice.
    - Give each engine its own `CoroutineScope` and cancel it in `Engine.onDestroy`. The preview and the real
      wallpaper are separate engines. This also lets you remove `serviceScope`.
    - This only works while the service is in the app's process. With `android:process`, plain DataStore
      wouldn't notify it of changes.

## Cleanups

- [ ] **Pick one name for "To Remove".** The same list currently has four names:
  - "To Remove": the Library tab ([LibraryScreen.kt:34](app/src/main/java/com/cheshire/wallpaperswitcher/ui/screens/LibraryScreen.kt#L34))
    and the dashboard card's icon ([CurrentWallpaperCard.kt:122](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/CurrentWallpaperCard.kt#L122))
  - "Trash": the full-screen viewer ([EnlargedImageDialog.kt:287](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/EnlargedImageDialog.kt#L287))
  - "Marked for deletion": Settings ([SettingsScreen.kt:108](app/src/main/java/com/cheshire/wallpaperswitcher/ui/screens/SettingsScreen.kt#L108))
  - "Hide Removed": the grid's filter chip ([ImageGridScreen.kt:240](app/src/main/java/com/cheshire/wallpaperswitcher/ui/screens/ImageGridScreen.kt#L240))
- [x] **Remove unneeded permissions**
  ([AndroidManifest.xml:7-12](app/src/main/AndroidManifest.xml#L7-L12)).
  `READ_MEDIA_IMAGES` is never requested, and the folder picker doesn't need it.
  `READ_EXTERNAL_STORAGE` with `maxSdkVersion="32"` can never apply at minSdk 35.
- [x] **Remove dead code.**
  - [InformationDialog.kt](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/InformationDialog.kt) is never used.
  - The fallback `DarkColorScheme` and `LightColorScheme` in
    [Theme.kt](app/src/main/java/com/cheshire/wallpaperswitcher/ui/theme/Theme.kt#L12) are unreachable.
    `dynamicColor` is never set to false, and dynamic colour is always available at minSdk 35.
    Remove both schemes and the `dynamicColor` parameter.
- [ ] **Pass values and callbacks into the small components instead of the whole ViewModel.**
  [EnlargedImageDialog.kt:70](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/EnlargedImageDialog.kt#L70)
  and [AppBottomBar.kt:19](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/AppBottomBar.kt#L19)
  take `viewModel: WallpaperViewModel` and read from it or call it directly.
  For example, the dialog takes `isFavorite`, `isToRemove`, `onToggleFavorite` and `onToggleToRemove`,
  and `MainAppShell` wires them to the ViewModel.
  - Why: a `@Preview` can't build the ViewModel (it needs the repository, DataStore and a Context),
    and the function signature shows what each component uses.
  - Leave the screens taking the ViewModel. For them the extra wiring costs more than it gives.
    `CurrentWallpaperCard` already works this way.

## Features

- [ ] **Preview the scrolling, not a crop.** The dashboard card fills a 0.7 aspect ratio with `ContentScale.Crop`
  ([CurrentWallpaperCard.kt:58](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/CurrentWallpaperCard.kt#L58),
  [:71](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/CurrentWallpaperCard.kt#L71)),
  so a 7680×2160 panorama shows only its middle 20%. On the phone the engine scrolls across the whole width.
  - Keep the card the same size, but scale the image to the card's height (like the engine does)
    and let a sideways drag pan across it, the way swiping home pages does. Tap still opens the viewer.
  - Optional: a thin strip under the card with the whole panorama and a box showing which part the card shows.
  - Keep the flip (`scaleX = -1`) working while panning.
