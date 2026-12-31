# Code rules

Kotlin + Jetpack Compose, Material 3. Grounded in the official Android
skills (android/skills: edge-to-edge, adaptive, Compose performance,
testing) and the owner's adapted code rules.

## Structure
- One app module first; packages by feature (library, preview, sorting,
  overlay, editor, apply, livewallpaper, settings). Split modules only when
  build time or boundaries demand it.
- Unidirectional state: UI renders state, events go up, one owner per state.
- No business logic in composables; extraction, decisions, and pairing are
  plain Kotlin with unit tests.

## Performance with a big library
- Never decode full-size bitmaps for grid or preview; decode to display size
  (Coil), cache thumbnails, page the scan of ~1000 images.
- Sorting must feel instant: prefetch neighbors, keep the decision path free
  of disk waits, persist decisions asynchronously.

## Platform honesty
- Folder access via the system picker with persisted permission; no broad
  photo permission, no internet permission in v1.
- Static wallpaper setting cannot force text color; only the live-wallpaper
  engine reports WallpaperColors hints. Never promise what the platform
  will not do; OEM lock-screen behavior varies and is stated as such.
- Originals are read-only. Edits are parameters, rendered on export/apply.

## Quality gates
- Unit tests for logic (extraction thresholds, decision store, pairing).
- Screenshot tests for core screens in EN/AR, light/dark.
- A phase is done when its acceptance check passes on the owner's phone.
- Comments explain why, not what. No decorative separators, no restating code.
