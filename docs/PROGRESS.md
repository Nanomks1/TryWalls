# Progress

## Phases
0. **Foundation** — repo, project skeleton, rule files, Actions build+sign.
   Acceptance: owner installs the first signed APK; it opens with the app
   identity in English and Arabic. Build succeeded; latest-versions/size
   update delivered, size drop awaiting owner rebuild confirmation.
1. **Library** — pick wallpaper folder once (system folder picker, no broad
   photo permission), scan ~1000 images, fast grid, full-screen swipe.
   Acceptance: browsing the owner's real library feels smooth. Build after
   the compileSdk 37.1 fix succeeded and the APK is small (owner, 2027-01-01);
   library screen on his phone still to confirm.
2. **Default overlay + sorting** — home/lock/none, 4×5 and 5×6 grids,
   keep/maybe/reject buttons + optional gestures, undo, filters, resume.
   Acceptance: sort a real batch without losing place or decisions.
   Implemented 2027-01-01, awaiting owner build/test.
3. **Real overlay** — solid-color wizard, home+lock screenshots, chroma-key
   extraction with sensitivity slider. Acceptance: clean overlay from the
   owner's screenshots, good enough to judge by. Implemented 2027-01-01
   (green/magenta/cyan key, soft-edge extraction, My home/My lock in the
   overlay cycle), awaiting owner build/test.
4. **Edit + static output** — crop/dim/blur per image, set home/lock/both,
   export edited copy, share. Acceptance: an edited wallpaper set for real.
   Implemented 2027-01-01 (pinch/drag crop, dim/blur sliders, judgement
   gestures off while editing, WallpaperManager set, MediaStore export,
   FileProvider share), awaiting owner build/test.
5. **Live day/night** — four-image pair (home/lock × day/night), switches
   with system theme, forced dark/light text via WallpaperColors hints,
   text-color preview, day/night/both tag and filter.
   Acceptance: replaces the owner's current dark-mode wallpaper app.
   Implemented 2027-01-01 (live-wallpaper engine, per-slot forced text,
   day/night preview, set-live flow; tag/filter deferred to polish),
   awaiting owner build/test. Owner screenshot 2027-01-01 confirms phases
   1-3 work on his phone: real-overlay extraction produced a clean lock
   overlay.
6. **Polish + publish** — stranger onboarding, full EN/AR, accessibility,
   name-conflict check, privacy policy, store/F-Droid requirements.
   Implemented 2027-01-01 (first-launch onboarding EN/AR, day/night tag +
   filter, live blur preview on Android 12+, PRIVACY.md, store-listing
   draft with rename candidates). Name conflict confirmed still live:
   TryWall launched 2026-12-13 on iOS + Google Play. Remaining before
   publishing: owner's final name, accent color, Arabic font, icon,
   screenshots, second-device test. ← current

## Decisions log
- 2026-12-31: Web prototype validated both overlays and sorting; owner tried
  it and it works. Day/night kept for the native app only, not the prototype.
- 2026-12-31: Public repo. English-first development, Arabic in the same
  phase, RTL from day one. Package az.pdr.wallaudition. Signing secrets named
  KEYSTORE_BASE64 / KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD.
- Owner's current setup: two day + two night wallpapers via Dark Mode Live
  Wallpaper v1.9.3 (com.github.cvzi.darkmodewallpaper), valued for forcing
  text color per wallpaper; static setting cannot force launcher/status-bar
  text color, hence the live-wallpaper mode in phase 5.
- 2027-01-01: Owner chose the final name **WallAudition**, replacing the
  working name TryWalls. Display name, README, privacy, and store draft
  renamed; package remains az.pdr.wallaudition pending owner's call.
- 2027-01-01: Owner chose the calm olive accent (#8FAE6B on dark) from
  visual options; icon mark kept as phone + olive icon grid.
- 2027-01-01: Owner chose IBM Plex Sans Arabic (Regular/Medium/SemiBold/
  Bold bundled, OFL 1.1 license in docs/IBM-Plex-OFL.txt) over Baloo
  Bhaijaan 2 and system font. Identity complete: WallAudition, olive,
  Plex Arabic, phone+grid icon.
