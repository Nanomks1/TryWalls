# Code rules

Kotlin + Jetpack Compose, Material 3. Grounded in the official Android
skills/docs and lessons learned building this app.

## Structure

- One app module first; packages by feature (library, sorting, overlay,
  editor, ui). Split modules only when build time or boundaries demand it.
- Unidirectional state: UI renders state, events go up, one owner per
  state. No business logic in composables; extraction, decisions, and
  preview adjustments are plain Kotlin.
- Persist small state simply (SharedPreferences/DataStore) until a real
  query need justifies Room. Do not add architecture for its own sake.

## Performance with a big library

- Never decode full-size bitmaps for grid or preview; decode to display
  size (Coil), cache thumbnails, scan folders off the main thread.
- Sorting feels instant: prefetch neighbors, keep the decision path free
  of disk waits, persist decisions asynchronously.
- Release builds are minified and resource-shrunk (R8). An empty app must
  never ship at tens of megabytes; check APK size every phase.

## Platform honesty

- Folder access via the system picker with persisted permission; no broad
  photo permission, no internet permission.
- The app never changes the wallpaper (owner decision 2027-01-01);
  judging and sorting only. Never promise what the platform will not do.
- Originals are read-only. Adjustments are preview parameters only.
- Learn from other open-source apps' behavior; do not copy their code
  without a deliberate license decision.

## Versions and build (lessons learned)

- Always check the latest stable AGP, Kotlin, Compose BOM, and library
  versions before use; never copy versions from an older project.
- Compose may require a compileSdk *minor* level (e.g. 37.1). With AGP 9
  that is `compileSdk { version = release(37) { minorApiLevel = 1 } }`;
  plain `compileSdk = 37` means 37.0 and fails AAR metadata checks.
- AGP 9 has built-in Kotlin: do not apply the `org.jetbrains.kotlin.android`
  plugin; keep only the Compose compiler plugin.
- Limit packaged resources to the app's languages (`en`, `ar`).
- Dependabot watches Gradle and Actions weekly; review, do not auto-merge
  blindly.

## Quality gates

- Unit tests for logic (extraction thresholds, decision store).
- Screenshot tests for core screens in EN/AR, light/dark, when the UI
  stabilizes.
- A phase is done when its acceptance check passes on the owner's phone.
- Comments explain why, not what. No decorative separators, no restating
  code, no leftover placeholder text in shipped strings.
