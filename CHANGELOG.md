# Changelog

## Unreleased

### Phase 5.1 — 4-Tab Navigation, Viewer Cleanup & Permanent Auto-Rotation
- Rebuilt navigation around a calm **4-tab Material 3 `NavigationBar`**
  (`Library` / `Curate` / `Permanent` / `Settings`) with preserved grid scroll
  position, active target, search, tags, and smart filters across tab switches.
- Streamlined the **Library** tab so the wallpaper grid starts near the top
  (compact top bar with Search, Filters badge & `Live`, slim target selector,
  single decision row, collapsible tag/filter pills inside the filter dialog,
  and 1-line dismissible session-ended / paused-rotation strips).
- Fixed **Sorting viewer** top chrome: reduced to 4 controls (`Back`, `Tags`,
  `Edit`, `⋮` overflow containing `Winner tools`, overlay cycle, and `4×5`/`5×6`
  grid density), fixed `Apply %dim` legibility on bright wallpapers, and
  re-measured dock clearance whenever overlay mode or density changes.
- Added **`CurateTab`** putting Library stats, flat olive/amber/rose progress
  bar, MB savings, **Tournament**, **Duplicates & similar**, and **Safe cleanup**
  one tap away.
- Upgraded **Permanent auto-rotation (`AutoRotationTab` + `RotationRules` +
  `RotationExecutor` + `RotationScheduler` + `RotationJobService`)**:
  - Three modes: `Off`, **`Separate schedule`** (4 independent Home/Lock ×
    Day/Night slots via built-in Android `JobScheduler`, zero extra battery
    service), and **`Live shared`** (follows phone light/dark theme with no
    floating bar).
  - Each slot supports **Single image**, **Tags (`ANY`/`ALL`)**, **Subfolder**
    (including excluded subfolders directly via SAF), or **Follow Home**, with
    DST-safe local-time Day/Night pickers, non-repeating shuffle/sequential
    order, rejection/keep/edit protections, `Switch now`, and `Test Lock now`.
  - Mode-aware top-bar contrast: **Android 12+ `LIVE_SHARED`** reads top-12%
    luminance of the rendered frame for `HINT_SUPPORTS_DARK_TEXT` (subtle top
    shadow on Android 10–11); **`STATIC_SCHEDULE`** offers an honest opt-in
    adaptive top shadow for bright/busy images. Auditioning `Honest` previews
    remain completely untouched.
- Upgraded SQLite schema to **v5** (`rotation_slots`) and offline JSON Backup to
  **v2** (backward-reading v1 seamlessly). Added silent `RECEIVE_BOOT_COMPLETED`
  and internal `RotationJobService` (`exported="false"`) to `AndroidManifest.xml`.
- Added JVM unit tests for `RotationRules` and `TopStripContrastMath`, updated
  `BackupJsonCodecTest` for v1 + v2, and kept EN/AR strings synchronized.
  *(Implemented and unit-tested; pending real-phone verification.)*

### Phase 5 — Safe Cleanup, Tournament, Winner Tools, Day/Night Mode & Backup
- Upgraded SQLite schema to **v4** (`day_night_pairs`) and `AppSettings` with
  `engineMode` (`AUDITION` / `DAY_NIGHT`), opt-in `permanentTopContrast` (**OFF
  by default**), and remembered `favoritesFolderUri`.
- Added **safe batch cleanup (`CleanupScreen` + `SafFileOperations` +
  `CleanupPlanner`)**: Archive to `_WallAudition_Rejected` (auto-excluded from
  scans) as the default safe action, double-confirmed permanent delete with count
  and MB, persisted write-permission check with re-grant prompt, `Best` duplicate
  copy protection, and between-file stop/cancel. Decisions and tags stay preserved.
- Added **side-by-side Tournament mode (`TournamentScreen` + `TournamentEngine`)**
  with shuffle, odd-count automatic Bye, Skip, cross-round Undo, overlay preview
  toggle, and direct Champion actions.
- Added **Winner Tools (`WinnerToolsDialog` + `EditedWallpaperExporter`)**:
  apply winner as static wallpaper (preserving separate Home/Lock edits), save
  standalone edited copy (`540px` blur cap, JPEG 92%, original untouched), copy
  or move to remembered favorites folder (Copy default), native share, and
  assign as Day or Night slot.
- Added **Permanent Day/Night live wallpaper mode** (`DayNightRules` +
  `DayNightSettingsCard` + `WallAuditionWallpaperService`): switches
  automatically with the system light/dark theme without the floating bar, and
  exposes an opt-in top-bar contrast scrim (**OFF by default**, strictly scoped
  to permanent mode, leaving auditioning `Honest` previews untouched).
- Added **offline JSON Backup & Restore** (`BackupJsonCodec` pure Kotlin JSON +
  `BackupManager` + `BackupRestoreCard`) with signature/schema validation,
  pre-import count preview, explicit **Merge** vs double-confirmed **Replace**
  (preserving preset tags), and fingerprint-based Day/Night relinking.
- Added JVM unit tests for `CleanupPlanner`, `TournamentEngine`, `DayNightRules`,
  and `BackupJsonCodec`, plus matching EN/AR strings. *(Implemented and unit-tested;
  pending real-phone verification.)*

### Phase 4 — Large-Library Intelligence (Smart Filters, Duplicates, Contrast & Multi-Folder)
- Upgraded SQLite schema to **v3** (`excluded_subfolders`, `wallpaper_analysis`)
  plus `AppSettings` options for visual similarity sensitivity (`STRICT` / `BALANCED`
  / `FLEXIBLE`) and background analysis toggle.
- Added lightweight 2-worker background **`ImageAnalyzer`** (`<= 64px` single-pass
  decode with EXIF rotation applied before metrics and `dHash`) extracting brightness,
  color family, orientation, top-strip contrast risk, suggested non-destructive dim,
  and resolution/crop quality warnings; pauses automatically while the viewer,
  settings, summary, or live session is active.
- Added **multi-folder SAF management & subfolder exclusions** (`LibraryRepository`
  + `FolderManagerCard`): multiple root folders (auto-migrating legacy single
  folder), nested-folder overlap warning, inaccessible-root handling, image counts
  per subfolder, and automatic exclusion for `_WallAudition_` archive folders.
- Added **Smart Filters dialog + collapsible filename search + active filter bar**
  combining `Decision × Tag × Smart Facets × Search`, plus calm low-quality /
  bright-top indicators on thumbnails and an optional one-tap `Apply dim` button
  inside the viewer (hidden once applied).
- Added read-only **`SummaryDuplicatesScreen`**: decision overview counts,
  union-deduplicated potential MB savings (`REJECT ∪ redundant duplicates`), and
  disjoint Exact then Visually Similar duplicate groups (triple `dHash` guard
  protecting flat AMOLED images, mismatched aspect ratios, and Day/Night pairs)
  with a `Best` badge on the highest-resolution copy.
- Added JVM unit tests covering `ImageMetrics`, `PerceptualHash`,
  `DuplicateFinder`, `SmartFilterRules`, and `LibrarySummaryCalculator`, plus
  matching EN/AR strings.

### Phase 3 — Live Edits, Screen Targets, Slideshow, Mood Tags & Settings
- Upgraded SQLite schema to **v2** (`tags`, `wallpaper_tags` with preset seeding
  for 6 localized mood tags: Calm, Dark / AMOLED, Nature, Geometric, Day, Night)
  plus custom tag create/rename/delete with duplicate prevention and delete confirmation.
- Added unified **`AppSettingsStore`** migrating legacy `live_session` and
  `sorting` preferences automatically and driving a new calm Material 3
  **`SettingsScreen`** (Slideshow interval/pause rules, Live Defaults, Floating
  Bar options & reset position, In-App Viewer defaults, Tags management, Reset Defaults).
- Added **`ScreenTarget` inheritance & scoped undo** (`TargetRules`): pick
  `SHARED` / `HOME` / `LOCK` explicitly before starting a live session (with a
  Home+Lock system picker reminder) or switch target in the library; `HOME`/`LOCK`
  inherit `SHARED` for display while writes and undo stay strictly scoped.
- Added **live non-destructive editing** inside the floating bar (`Edit` drawer:
  Dim, Blur, Zoom, Pan X/Y + Reset) with quantized 20-step off-thread blur cache
  keeping the previous frame visible and pure untouched `WallpaperColors.fromBitmap()`
  for `Honest` mode.
- Added **configurable Slideshow (`▶`/`⏸`)** (default 4s, range 2–10s) with
  battery-friendly pause on screen lock/hidden, touch/drawer/decision pause options,
  and single-item guard.
- Refactored floating bar into modular `FloatingBarDrawers` with a clean 4-button
  top row (`Edit · Play/Pause · Options · Stop`), `SeekBar` touch isolation,
  and deep-link intents from the overlay straight into Settings / New Tag.
- Added JVM unit tests for `TargetRules`, `TagRules`, and `SlideshowLogic`, plus
  matching EN/AR strings.

### Phase 2.2 — Honest Color Default & Floating Bar Customization
- Switched default live-wallpaper color mode from `Fast` to **`Honest`**
  (migrated via `color_mode_v2` while keeping the `Fast` toggle).
- Kept `Honest` mode 100% faithful to native Android behavior by using
  untouched `WallpaperColors.fromBitmap()` (removed the experimental
  top-strip dark-text override so auditioning never misleads users who
  apply a winner manually; deferred optional top-strip tuning to Phase 5
  Day/Night permanent live wallpaper mode).
- Added inline floating bar customization drawer (`⚙`): **Opacity slider
  (30%–100%)**, **Size presets (Compact / Normal / Large)**, **1-row / 2-row
  mode**, **optional haptics**, **3-second Peek**, and persistent bar
  position / collapsed-bubble memory.
- Polished floating bar buttons with visible pill fills and borders,
  uniform single-line `48dp` minimum touch targets, and aligned `Stop`
  height with the rest of the top row.
- Added unit tests for `WallpaperColorsMath`, Honest default, and opacity
  clamping, plus matching EN/AR strings.

### Phase 2.1 — Real-Phone Fixes (Preview, Restricted Settings & Dock Spacing)
- Preloaded and persisted the active filter's wallpaper URI before opening
  the system live wallpaper chooser so the preview and Home screen display
  a real photo immediately instead of a blank dark screen (even if the user
  presses Home directly after applying the wallpaper), with hydration from
  SQLite on process restart and a calm on-canvas fallback message.
- Added an Android 13+ sideloading tip explaining **App info → ⋮ → Allow
  restricted settings** right inside Step 1 with a direct App info button.
- Fixed the `5×6` Dock and `10 / 1143` pill overlap inside the app by
  increasing default bottom reserve (`184dp`) and measuring the actual
  rendered bottom control bar height dynamically (including Undo and font
  scaling) for both Home and Lock overlays.

### Phase 2 — Live Wallpaper & Floating Session Bar
- Added `WallAuditionWallpaperService` rendering candidates strictly at
  surface size (EXIF-aware, preview-safe) with **Fixed** (default) and
  **Scroll** home-page modes plus **Fast** (default) and **Honest**
  (throttled >= 1.1s) system color update modes.
- Added `FloatingSessionService` (`specialUse` foreground service) with a
  calm olive draggable, edge-snapping, collapsible horizontal floating bar
  and a silent persistent lock-screen notification (Prev / Next / Stop).
- Added a unified `LiveSessionController` sharing session state,
  on-demand fingerprinting, SQLite decisions, and undo history, while
  pausing background indexing automatically during live sessions.
- Added `LiveSessionSetupScreen` explaining overlay, notification, and
  live wallpaper setup, optional battery hint, and the Android 14+
  limitation (plus a dismissible post-session reminder card).
- Updated EN/AR strings, `PRIVACY.md`, and added unit tests for session
  wrapping and color update throttling.

### Phase 1.5 — Fast Progressive Scan & Adaptive Overlay Layout
- Split folder scanning into a fast metadata-only pass (showing the grid
  immediately with a live discovered count) plus bounded parallel
  background fingerprinting (4 workers) that pauses automatically while
  the full-screen sorting viewer is open and computes hashes on demand if
  an unindexed image is judged/edited first.
- Fixed the default `5×6` home overlay overflow where the bottom row and
  dock collided with the position pill and decision bar, using responsive
  height budgeting (`OverlayLayoutMath` + `BoxWithConstraints`) for both
  `4×5` and `5×6` grids as well as the lock overlay.
- Added unit tests covering `OverlayLayoutMath` across screen heights.

### Phase 1 — Clean Core & Key Fixes
- Added built-in SQLite storage (zero new runtime dependencies) keyed by
  fast partial file fingerprint (size + head/tail samples, cached via
  size/last-modified), with schema ready for multi-folder exclusions and
  separate home/lock decisions and edits.
- Split the large monolithic library screen into focused UI and pure
  Kotlin logic modules (`SortingPagerScreen`, `EditPanel`, `CommonUi`,
  `CropMath`, `SortingLogic`, `FileFingerprint`, `SoftwareBlur`).
- Fixed filtered viewing to stay inside the active filter snapshot,
  preloaded neighbor edits to stop swipe snapping, clamped pan offsets
  by zoom level to prevent black borders, debounced edit saves, and
  persisted undo history in SQLite off the main thread.
- Added lightweight downscaled software blur preview for Android 10–11
  with an honest inline note; kept native RenderEffect blur on Android 12+.
- Sized grid thumbnails for large libraries, unified decision colors with
  semantic olive theme tokens, enforced 48dp minimum touch targets, and
  added JVM unit tests (JUnit 4, test-only).

### Phase 0 — Cleanup & Direction Reset
- Removed the legacy screenshot-based overlay extraction (`RealOverlay`,
  `RealOverlayWizard`), its overlay modes, and its EN/AR strings.
- Updated onboarding text and project documentation honestly to describe
  the current build (calm default overlay + sorting) and note the planned
  live wallpaper + floating bar direction (not yet implemented).

### Baseline
- Library browsing from a user-picked folder.
- Calm default home/lock overlay (or no overlay) inside the app.
- Keep / maybe / reject sorting with gestures, undo, filters, and resume.
- Per-image crop, dim, and blur preview adjustments.
- English and Arabic, RTL-native. Free, no ads, fully offline.
