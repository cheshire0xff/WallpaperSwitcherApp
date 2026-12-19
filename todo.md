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
- [ ] **A listing that comes back empty replaces the saved list.** If the folder's provider returns no rows
  without an error, `refreshCache` saves the empty list over the cache, and the library shows no images. Seen on
  the emulator, whose storage provider listed every folder as empty, saying it was "hidden", until a reboot. An
  error thrown by the query already keeps the cache. An empty listing with no error looks the same as a folder
  that really is empty.
  Fix: when a folder that had images lists none, keep showing the saved list (without saving the empty one) and
  try again on the next open. Only lost access (`folderAccessLost`) or a second empty listing clears it.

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

- [x] **Pick one name for "To Remove".** Decided: "Trash" (plan.md, phase 5). The same list currently has four names:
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

## Architecture

Added 2026-12-19, after phases 1–3. Line numbers are as of `0cb2519`. The goal: switching works without the app's
screen open, so a schedule, a Quick Settings tile or the engine could use it later, and each piece of state has one owner.

- [x] **Images are `Pair<Uri, String>`.** `.first` and `.second` hide what they mean, in 19 places. Image info is kept
  as display strings ("0.23 MB", "4000x1200"), and the viewer splits the dimensions string to get numbers back
  ([EnlargedImageDialog.kt:109](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/EnlargedImageDialog.kt#L109)).
- [x] **The WallpaperManager calls are spread out.** The engine check is a private function in
  [MainAppShell.kt:231](app/src/main/java/com/cheshire/wallpaperswitcher/ui/MainAppShell.kt#L231). The lock screen
  code is in the repository ([WallpaperRepository.kt:367](app/src/main/java/com/cheshire/wallpaperswitcher/data/WallpaperRepository.kt#L367)),
  so the data layer imports the service. The live wallpaper picker intent is built twice
  ([MainAppShell.kt:210](app/src/main/java/com/cheshire/wallpaperswitcher/ui/MainAppShell.kt#L210),
  [EngineEnableCard.kt:46](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/EngineEnableCard.kt#L46)).
- [x] **The ViewModel owns the image list and the lists of names.** It reads them once at startup and keeps its own
  copies ([WallpaperViewModel.kt:156](app/src/main/java/com/cheshire/wallpaperswitcher/ui/viewmodel/WallpaperViewModel.kt#L156)),
  so nothing outside the app's screen can use them, and a change made elsewhere wouldn't show up.
- [x] **The ViewModel owns the queue and switching**
  ([WallpaperViewModel.kt:121](app/src/main/java/com/cheshire/wallpaperswitcher/ui/viewmodel/WallpaperViewModel.kt#L121),
  [:205](app/src/main/java/com/cheshire/wallpaperswitcher/ui/viewmodel/WallpaperViewModel.kt#L205)).
  They exist only while the app's screen is open. Their coroutines are cancelled when it closes, so a Next tapped just
  before leaving the app can stop halfway, with the wallpaper switched but the history not saved.

## Redesign

From a review of every screen on the emulator, 2026-12-19. Nothing here is broken. These make the app show
wider images the way the home screen will, and take fewer steps.

- [ ] **The viewer shows a panorama as a thin strip** across the middle of a black screen (`ContentScale.Fit`,
  [EnlargedImageDialog.kt:174](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/EnlargedImageDialog.kt#L174)),
  so you can't see how it will look before you set it. The home screen shows it at full height, scrolling sideways.
- [x] ~~**Library thumbnails show a sliver of each panorama.**~~ Dropped: most images are phone-shaped, so the tall
  cells fit them. Wide cells were tried in the prototype and rejected.
- [ ] **The grid doesn't show which images are favorites, marked To Remove, or the current wallpaper.** You have to open each one.
- [ ] **Going through images one by one means closing the viewer each time.** There's no swipe to the next image.
- [x] **The grid says "No matching wallpapers" while the folder is still being scanned.** `isCaching` is set but
  nothing shows it ([WallpaperViewModel.kt:47](app/src/main/java/com/cheshire/wallpaperswitcher/ui/viewmodel/WallpaperViewModel.kt#L47)).
  With a big folder, the first scan takes a while.
- [x] **Every empty list says "No matching wallpapers"**
  ([ImageGridScreen.kt:272](app/src/main/java/com/cheshire/wallpaperswitcher/ui/screens/ImageGridScreen.kt#L272)).
  An empty queue means the next tap starts a new round. Empty Favorites means you haven't added any.
- [x] **Settings shows the folder as a content:// URI**
  ([SettingsScreen.kt:68](app/src/main/java/com/cheshire/wallpaperswitcher/ui/screens/SettingsScreen.kt#L68)),
  and six rows of counts worded "5 available (5 total seen)"
  ([SettingsScreen.kt:88](app/src/main/java/com/cheshire/wallpaperswitcher/ui/screens/SettingsScreen.kt#L88)).
  "Reset Seen History" and "Restart Engine" are named after what the code does, not what you get.
- [x] **Two spellings of favorites:** "Favorites" in the Library tab, "Favourites" in Settings
  ([SettingsScreen.kt:103](app/src/main/java/com/cheshire/wallpaperswitcher/ui/screens/SettingsScreen.kt#L103)).
- [ ] **The dashboard image is a fixed 0.7 ratio with buttons on it**
  ([CurrentWallpaperCard.kt:58](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/CurrentWallpaperCard.kt#L58)),
  so on a tall phone there's empty space under it. With the engine off, the dashboard is an empty screen with a card
  and a Next button that only shows a toast
  ([MainAppShell.kt:131](app/src/main/java/com/cheshire/wallpaperswitcher/ui/MainAppShell.kt#L131)).
- [x] **Queue and History are bottom bar destinations,** next to the Library, which already has tabs for the other
  lists. The bar takes about 80 dp from the dashboard image.
- [ ] **Three of the five notch colours look the same:** black, `#1A1A1A` and `#333333`
  ([NotchSettingsScreen.kt:175](app/src/main/java/com/cheshire/wallpaperswitcher/ui/screens/NotchSettingsScreen.kt#L175)).
- [x] **Screen changes don't animate.** The screen swaps at once.
- [ ] **Deprecation warnings** from Material 3 1.5: `ListItem`, `SearchBar` and its `InputField`, and
  `rememberTransformableState`. `ListItem` is done (step 16), `SearchBar` and `InputField` (step 18).
