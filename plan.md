# Plan

How to work through [todo.md](todo.md), in order. Each step is one commit. Tick its box in todo.md in the
same commit. Line numbers are as of `0cb2519` and shift as you go, so search for the code rather than the line.

Phases 1–3 (quick fixes, engine, data and errors, steps 1–11) are done: commits `f574c1c..0cb2519` on
`fix/quick-fixes`. Their notes are in git history: `git show 0cb2519:plan.md`. The old phase 4 (steps 12–14) is
folded into phase 5 below.

Before every commit, run what CI runs:

```sh
./gradlew spotlessApply spotlessCheck assembleDebug testDebugUnitTest
```

Steps marked **Device** also need a check on the test emulator. Anything about scrolling the home screen also needs
a phone, because the emulator's launcher has one page.

| Phase | Steps | What you'll notice |
| --- | --- | --- |
| 4. Architecture | 12–15 | Nothing on screen. Switching no longer needs the app's screen open. |
| 5. Redesign | 16–23 | Panoramas shown the way the home screen shows them, fewer steps, newer Material look. |
| 6. UI tests | 24 | Nothing on screen. CI catches regressions in the screens that the emulator checks found. |

Phase 5's decisions are made (see "Decisions" there), from a prototype on the `prototype/redesign` branch.

---

## Phase 4: Architecture

Nothing changes on screen. When it's done:
- the queue, Next and the history work without the app's screen, so a schedule, a Quick Settings tile, a shortcut or
  the engine itself can call them later (building those still waits until asked);
- each piece of state has one owner, and the ViewModel only shows it;
- the ViewModel keeps only screen state (sort options, the library tab) and passes actions on.

| Path | What it will be |
| --- | --- |
| `data/Wallpaper.kt` | `Wallpaper(uri, name)` and `ImageInfo(sizeBytes, width, height)`. |
| `data/WallpaperRepository.kt` | Storage only: DataStore, the list files, the folder listing and its cache, image info. |
| `data/SystemWallpaper.kt` | WallpaperManager: is the engine on, does it cover the lock screen, set the lock screen, the picker intent. |
| `domain/WallpaperLibrary.kt` | `@Singleton`. The folder's images, and the seen, favorite and to-remove names, as `StateFlow`s. |
| `domain/WallpaperSwitcher.kt` | `@Singleton`. The shuffled queue, Next, showing a chosen image, starting a new round. |
| `ui/viewmodel/WallpaperViewModel.kt` | Copies of those as Compose state for the screens, plus screen state. |

The engine doesn't change. It still follows the current wallpaper in DataStore.

### 12. A `Wallpaper` type, and image info as numbers

Fixes: "Images are `Pair<Uri, String>`".

- Add `data class Wallpaper(val uri: Uri, val name: String)` in `data/Wallpaper.kt`. Use it for all 19
  `Pair<Uri, String>` (repository, ViewModel, grid, library screen and the tests): `.first` → `.uri`, `.second` → `.name`.
  The cache file format doesn't change.
- Replace `WallpaperMetadata(fileSizeMb: String, dimensions: String)` with
  `ImageInfo(sizeBytes: Long?, width: Int?, height: Int?)`, null when unknown. One repository call, `getImageInfo(uri)`,
  replaces `getImageResolution` and `getImageSize`.
- Format in the UI ("0.23 MB", "4000×1200"). Leave out an unknown value instead of showing "0.0 MB" or "Unknown".
- The viewer's zoom bounds read `width` and `height` instead of splitting the string.

Tests: the existing tests, with the new type.

### 13. `SystemWallpaper` for the WallpaperManager calls

Fixes: "The WallpaperManager calls are spread out".

New `@Singleton class SystemWallpaper @Inject constructor(@ApplicationContext context)` in `data/`, with:
- `isEngineActive()`, moved from `isWallpaperEngineActive` in `MainAppShell`
- `managesLockScreen()`, moved from `repository.isManagingLockScreen`
- `setLockScreen(request): Boolean`, moved from the repository
- `livePickerIntent()`, replacing the two copies in `EngineEnableCard` and in `NavigationHost`'s Restart Engine

The repository then no longer imports `ScrollingWallpaperService`. The ViewModel holds `isEngineEnabled` next to
`managesLockScreen` (today `MainAppShell` keeps it as local state), and one `refreshSystemStatus()` on resume updates both.

### 14. `WallpaperLibrary` owns the images and the lists

Fixes: "The ViewModel owns the image list and the lists of names".

- Add an `@ApplicationScope CoroutineScope` (`SupervisorJob() + Dispatchers.Default`) to `di/AppModule.kt`.
- New `@Singleton class WallpaperLibrary` in `domain/`, injected with the repository and that scope. It exposes
  `StateFlow`s: `folderUri`, `images`, `isScanning`, `folderAccessLost`, and the name sets `seen`, `favorites` and `toRemove`.
- It takes over from the ViewModel:
  - `load()` reads the lists and the cache once, and later calls return at once. The ViewModel calls it now, and a
    background trigger can call it later.
  - `refresh()` is the ViewModel's `refreshCache`, with the cache-validity check and `folderAccessLost`.
  - `setFolder(uri)`, `toggleFavorite(name)`, `toggleToRemove(name)`, `markSeen(name)` and `clearSeen()`. Each list
    change updates its `StateFlow` and saves under one `Mutex` per list, so two callers can't lose each other's change.
    Today that's only safe because everything runs on the main thread.
- The ViewModel's `init` collects each `StateFlow` into its existing `mutableStateOf` properties (still `private set`).
  They're read-only copies, so the screens don't change in this phase.

Tests: move the tests about the folder, the cache, sorting by date, `folderAccessLost` and the toggles into a new
`WallpaperLibraryTest`. Keep one ViewModel test that a library change shows up in the ViewModel.

### 15. `WallpaperSwitcher` owns the queue and switching

Fixes: "The ViewModel owns the queue and switching".

- New `@Singleton class WallpaperSwitcher` in `domain/`, injected with the library, the repository and the app scope.
  Move into it:
  - `WallpaperPlaylist`, as it is
  - `nextWallpaper`, `setWallpaper`, `setInitialWallpaper` and `resetSeen`/`clearSeen`. Keep the order of saves that
    commit `5db1342` fixed, so a new round keeps its first image in the history.
  - keeping the queue in step with the lists. Today `refreshCache` calls `playlist.updateData` and `toggleToRemove`
    calls `updateToRemoveNames`. The switcher collects `library.images` and `library.toRemove` instead.
- It exposes `queue: StateFlow<List<Wallpaper>>`, and `current` (URI, name, flip) read from DataStore, so it also
  shows a switch made somewhere else.
- `next()`, `show(wallpaper, flipped)` and `startNewRound()` are `suspend` and run under one `Mutex`, so a tap and a
  background switch can't take the same image. Each runs its body in the app scope (`scope.async { … }.await()`), so
  a switch finishes even if the screen that started it closes.
- The ViewModel's `nextWallpaper()` and the others launch these, and `currentWallpaper*` and `shuffledQueue` become
  copies as in step 14. What stays in the ViewModel: the copies, the sorted lists, the four sort options, the library
  tab, the notch settings, the dashboard's image info and the system status.
- [AGENTS.md](AGENTS.md):
  - Replace the decision "The playlist lives in the ViewModel" with: switching lives in `WallpaperSwitcher` so a
    background trigger can use it, and triggers (a schedule, a Quick Settings tile, shortcuts) wait until asked.
  - Update the Layout table, and the line about the ViewModel holding the shuffle queue.

Tests: move the queue tests into `WallpaperSwitcherTest`: images marked To Remove stay out, a new round keeps its
first image, reset. Add one: two `next()` calls started together give two different images.

Device, for the whole phase: Next; Use as, both wallpaper and lock screen; ♥ and To Remove; a new round when the
queue runs out; Reset Seen History; choosing another folder. Then kill the app's process: the engine shows the
same image, still flipped if it was.

---

## Phase 5: Redesign

Nothing here fixes a bug. Most images in the owner's folder are in a phone's aspect ratio, some are wider. Today
the dashboard and the viewer show a wider image as a crop or a thin strip, while the home screen shows the whole
height and scrolls sideways.

The `prototype/redesign` branch has a working version of steps 16–22, with switches to compare against the old
layout. It's for reference: build each step here properly, and copy from it where it fits. Leave out its
prototype-only parts (`Prototype.kt`, the Settings "Prototype" section, the old-layout branches).

The look moves to Material 3 Expressive, the newer Material style, which is stable in material3 1.5.0
(`MaterialExpressiveTheme`, floating toolbars). Dynamic colour stays.

### Decisions

Made on 2026-12-19, after trying the prototype on the phone.

1. **Navigation: Library tabs, no bottom bar.** Four tabs: All, Favorites, Trash, Queue. Queue has an "Up next" /
   "History" switch at the top of its list, and remembers the last one. Five tabs didn't fit: Up Next was hidden
   until you swiped the tab row. Home's top bar has Library and Settings buttons.
2. **Thumbnails: keep the tall cells,** three per row. Wide cells were tried and rejected, because most images are
   phone-shaped. The thumbnails gain small badges.
3. **The name: "Trash"** everywhere, as in Files and Photos, where Trash doesn't delete either.
4. **Actions: one bar** across the width, below the image (the prototype's `ActionBar` in `ImageActions.kt`): a
   pill-shaped `primaryContainer` surface, with Trash at the start, the other toggles in the middle, and the main
   action as a labelled filled button at the end. Toggles are icon-only, change shape when on, and show their name
   on long-press. Four other styles were tried and rejected: a wide "Next wallpaper" button with labelled marks,
   a connected button group, marks floating on the photo, and three round buttons with labels.

### 16. Theme, names and Settings

Fixes: "Pick one name for To Remove" (decision 3: "Trash"), "Two spellings of favorites", "Settings shows the folder as a content:// URI",
and the `ListItem` deprecation warnings.

- [Theme.kt](app/src/main/java/com/cheshire/wallpaperswitcher/ui/theme/Theme.kt): `MaterialExpressiveTheme` instead
  of `MaterialTheme`. Components get the springier motion and the newer shapes.
- Names (decision 3): "Trash" on the Library tab (today "To Remove"), in Settings (today "Marked for deletion") and on
  the grid chip ("Hide Removed" → "Hide Trash"), with the trash can icon (`Icons.Filled.Delete`, outlined when off)
  instead of `DeleteSweep`. "Favorites" in Settings (today "Favourites").
  Rename the code to match (`toRemoveNames` → `trashNames` and so on), but keep the file name `to_remove.txt`, so
  the owner's list survives.
- [SettingsScreen.kt](app/src/main/java/com/cheshire/wallpaperswitcher/ui/screens/SettingsScreen.kt):
  - The folder shows as a path such as "Pictures/Panoramas", from `DocumentsContract.getTreeDocumentId`
    ("primary:Pictures/Panoramas"). For other providers, show the folder's display name.
  - The six Stats rows become one line under the folder: "1,234 images · 210 not shown yet · 56 favorites · 7 in Trash".
  - "Reset Seen History / Destructive action - start over" → "Start a new round / Every image counts as not shown again".
  - "Restart Engine / Service refresh" → "Live wallpaper picker / Set or restart the live wallpaper".
    Update the line in AGENTS.md that mentions Settings → Restart Engine.
- `ListItem`: use the overload where the headline is the trailing `content` lambda.

Device: every Settings row works, and the names match on every screen.

### 17. Navigation: Home and Library (decision 1)

Fixes: "Queue and History are bottom bar destinations", "Screen changes don't animate".

- Library tabs: All, Favorites, Trash, Queue. Queue shows a `SingleChoiceSegmentedButtonRow` with "Up next" and
  "History" where the other lists have the Hide Trash chip, and remembers the last one. History keeps its sort. Up
  Next keeps queue order and has no sort. The saved tab index stays valid, because tabs 0–2 don't move.
- The four labels differ in width, so equal-width tabs leave uneven gaps. The prototype's `EvenTabRow` measures the
  labels and pads each tab so the gaps match.
- No bottom bar. Home's top bar has Library and Settings buttons. `Screen` keeps Dashboard, Library, Settings and Notch.
- `AnimatedContent` keyed on the screen animates the change. The grid's `BackHandler` still closes the search first.
- Delete `AppBottomBar`.

Device: every tab, Back from every screen, and rotating on each tab.

### 18. Search in the top bar, and loading and empty states

Fixes: "The grid says No matching wallpapers while the folder is still being scanned", "Every empty list says No
matching wallpapers", and the `SearchBar` and `InputField` deprecation warnings.

- The Library's top bar is the search bar: `AppBarWithSearch` with `rememberSearchBarState()` and a `TextFieldState`.
  The drop-down of names stays, as `ExpandedFullScreenSearchBar` with today's list (names with small thumbnails).
  The bar scrolls away as you scroll down the grid and comes back when you scroll up.
- While `isScanning` (today `isCaching`, which nothing shows), the grid shows a progress indicator and "Scanning the folder…".
- An empty text for each list:
  - Up Next: "Every image has been shown. Next starts a new round."
  - Favorites: "No favorites yet. Tap ♥ on an image to add it."
  - Trash: "Trash is empty."
  - History: "Nothing shown yet."
  - A search with no results: "No names match "…"."
  - Lost folder access keeps its text from step 10.

Device: search, pick a name from the drop-down, Back closes the search first. On a fresh install with a big folder,
the progress indicator shows until the grid fills.

### 19. Thumbnail badges (decision 2)

Fixes: "The grid doesn't show which images are favorites, marked To Remove, or the current wallpaper".
"Library thumbnails show a sliver of each panorama" is dropped: the cells stay tall (0.6, 120 dp, `size(300, 500)`).

- Small badges in a corner of each thumbnail: ♥ for favorites, the trash can, and "Now" on the current wallpaper.
- The fast scrollbar assumes rows of equal height, which stays true.

Device: generate a few thousand test images, and check that fast scrolling stays smooth and the scrollbar thumb
tracks the position.

### 20. Dashboard: a bigger image you can pan, and the action bar

Fixes: "Preview the scrolling, not a crop" (old step 14), "The dashboard image is a fixed 0.7 ratio with buttons on it".

- The image takes the height left after the top bar, the name line and the toolbar, instead of a 0.7 ratio. The
  dashboard stops scrolling vertically ([DashboardScreen.kt:61](app/src/main/java/com/cheshire/wallpaperswitcher/ui/screens/DashboardScreen.kt#L61)),
  since it fits.
- Pan, as the old step 14 planned in
  [CurrentWallpaperCard.kt](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/CurrentWallpaperCard.kt):
  - Get the image's aspect ratio from Coil's intrinsic size, and show it cropped until it's known.
  - Draw it at `requiredWidth(cardHeight * aspect)` with `ContentScale.FillHeight`, moved by `Modifier.offset`.
    It starts centred, like the engine's default `xOffset = 0.5`.
  - `Modifier.draggable(Orientation.Horizontal)` moves it, clamped so its edges never come inside the card.
  - An image narrower than the card is centred and doesn't move, which is what the engine does.
  - `graphicsLayer(scaleX = -1f)` stays on the image itself, so a flipped image pans the right way.
  - Tap still opens the viewer.
- ♥ and Trash move off the image into the action bar (decision 4), under the name line: Trash, ♥, then "Next".
- The image crossfades when it changes. Next, ♥ and Trash give haptic feedback (`ToggleOn`/`ToggleOff`, `Confirm`).
- With the engine off, the current image shows dimmed, with the "Enable" card over it. Next is disabled until the
  engine is on, and the "Please enable the engine first" toast goes.

Device: a wide panorama pans edge to edge, a flipped one pans the same way, a narrow image stays centred and still.
Turn the engine off and on again from the card.

### 21. Viewer: see it as the wallpaper

Fixes: "The viewer shows a panorama as a thin strip", "Pass values and callbacks into the small components" (old step 13),
and the `rememberTransformableState` deprecation warning.

[EnlargedImageDialog.kt](app/src/main/java/com/cheshire/wallpaperswitcher/ui/components/EnlargedImageDialog.kt):
- It opens in "as wallpaper" mode: the image at screen height, dragged sideways, starting centred, which is what the
  home screen will show. The notch bar is drawn on top when it's on, with `NotchPathUtil` as the notch screen does.
  Flip mirrors it.
- A "Whole image" toggle switches to today's fit, with pinch and double-tap zoom.
- The name and info sit on a shade that darkens toward the bottom, above the action bar (decision 4): Trash, then
  Flip, Whole image and ♥ (48 dp, so five fit), then "Use as", which opens a Wallpaper / Lock screen menu.
- The dialog takes values and callbacks instead of the ViewModel: `isFavorite`, `isInTrash`, `notchSettings`,
  `loadInfo: suspend (Uri) -> ImageInfo`, `onToggleFavorite`, `onToggleTrash`, `onSetWallpaper` and
  `onSetLockScreen`. The dashboard and the grid wire them up. Add a `@Preview`, as for every component this phase rebuilds.

Device: open a wide image, pan it, flip it, switch to whole image and zoom, then set it as the wallpaper and as the
lock screen.

### 22. Viewer: swipe to the next image

Fixes: "Going through images one by one means closing the viewer each time".

- The viewer takes the list it was opened from and the position in it, and pages through it with `HorizontalPager`.
- In "as wallpaper" mode a drag pans the image. At the image's edge the same drag carries on to the next image,
  because the pan is a scrollable inside the pager, and the pager takes what the pan can't use. When zoomed in, a
  drag only pans.
- The viewer keeps its own copy of the list while it's open. Otherwise moving an image to Trash in a tab that hides
  them would pull the page out from under you.

Device: swipe through all the test images in both modes, pan to an edge and keep going, and move one to Trash in
All Images, then swipe on.

### 23. Notch colours

Fixes: "Three of the five notch colours look the same".

- Offer black, a dark grey that's visibly lighter, and the accent colour, instead of the five swatches.
- Optional, as a separate commit: "Match the wallpaper". The engine samples the top rows of the current image, so the
  bar blends into it. That's an engine change, and it needs a check on the phone.

---

## Phase 6: UI tests

The emulator checks in phase 5 found bugs that a test could have caught. These tests run in `testDebugUnitTest` on
Robolectric, so CI runs them with no emulator.

### 24. Compose tests for the viewer, the Library and the dashboard

- Add `ui-test-junit4` to the unit tests, and a test helper that builds a real ViewModel on the fake folder, shared
  with `WallpaperViewModelTest`.
- Viewer: opens on the image it was given, a swipe turns the page, a wide image pans before it turns, the flip
  stays with its page, Trash and "Use as" act on the page shown, and a drag only pans while zoomed in.
- `PanoramaView`: a swipe on a narrow image isn't a tap.
- Library: each list's empty text, the Queue tab keeps History after the screen is recreated, badges, and the count.
- Dashboard: with the engine off, Next is greyed out and the card offers to enable it.

Not covered, and still checked by hand: the engine, the system pickers, scrolling speed, and anything that depends
on window insets (Robolectric has none). Screenshot tests (Roborazzi) would add layout checks, but without insets
they wouldn't have caught the tabs under the status bar, so they're left out for now.

---

## Ideas for later

Not planned. Say if you want any of them.

- Auto-switching, which phase 4 makes possible: every few hours, on unlock, on a double tap on the home screen, from a
  Quick Settings tile, or from "Next wallpaper" when you long-press the app icon.
- Select several images in the grid and mark them all at once.
- Delete the files in Trash from the folder, after asking. The app would need write access to the folder, which it
  doesn't ask for today.
- Show which names in the lists match no file (Settings counts them, under the folder). Don't drop such names on
  their own: after a rename that hasn't synced yet, or with the wrong folder picked, that would lose the favorites.
