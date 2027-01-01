# Project skills

These files distill the working rules for WallAudition so any assistant or
contributor, in any future session, builds the same app the same way.
They are rules, not suggestions: follow them, and when a rule is wrong,
change the rule in the same commit as the code.

## Sources

Distilled 2026-12-31 / 2027-01-01 from skill packs the owner supplied and
from official guidance. Only the parts that apply to a native Android app
were kept; web, iOS, and React material was dropped.

- **Anti-slop pack** — anti-generic-design core, functional completeness,
  evidence over claims, delivery gate, plain copywriting, accessibility
  patterns. Dropped: HTML/SEO/Core Web Vitals, browser pixel tools.
- **Better-interface pack** — better-colors (palette structure, contrast,
  token naming), better-typography, better-layout (grouping, spacing,
  adaptivity), better-motion (drag, enter/exit, performance),
  better-accessibility (hit areas, screen readers, motion and zoom).
  CSS examples adapted to Compose.
- **Skills for Designers and Engineers** — animation recipes and review
  standards, gesture design, choreography, mobile-native feel, breaking
  and interrupting UI gracefully. Dropped: Expo, Swift, Apple-specific.
- **imagegen-frontend-mobile** — visual concepts only, when showing the
  owner taste options. Never code; generated Arabic text may distort, so
  concepts are judged on layout and color, not lettering.
- **Official Android skills and docs** (android/skills, Android
  Developers) — edge-to-edge, adaptive layouts, Compose performance,
  testing setup, R8 shrinking, Play policy, live wallpaper and
  WallpaperColors, document/folder picker.
- **Material 3** — tokens, components, motion, accessibility defaults.
- **Lessons from this project** — recorded in `code.md` as they are
  learned (build versions, compileSdk minor levels, upload workflow).

## Updating these rules

- A decision the owner makes becomes a rule here in the same phase.
- A bug or build failure teaches a rule; write the lesson, not just the fix.
- Keep each file short enough to read before starting work. If a rule
  needs a page of explanation, it is probably two rules or none.
