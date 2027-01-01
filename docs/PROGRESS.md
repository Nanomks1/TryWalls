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
   FileProvider share), awaiting owner build/test. ← current
5. **Live day/night** — four-image pair (home/lock × day/night), switches
   with system theme, forced dark/light text via WallpaperColors hints,
   text-color preview, day/night/both tag and filter.
   Acceptance: replaces the owner's current dark-mode wallpaper app.
6. **Polish + publish** — stranger onboarding, full EN/AR, accessibility,
   name-conflict check, privacy policy, store/F-Droid requirements.

## Decisions log
- 2026-12-31: Web prototype validated both overlays and sorting; owner tried
  it and it works. Day/night kept for the native app only, not the prototype.
- 2026-12-31: Public repo. English-first development, Arabic in the same
  phase, RTL from day one. Package az.pdr.trywalls. Signing secrets named
  KEYSTORE_BASE64 / KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD.
- Owner's current setup: two day + two night wallpapers via Dark Mode Live
  Wallpaper v1.9.3 (com.github.cvzi.darkmodewallpaper), valued for forcing
  text color per wallpaper; static setting cannot force launcher/status-bar
  text color, hence the live-wallpaper mode in phase 5.
