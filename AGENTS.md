# AGENTS.md — WallAudition

Instructions for any AI assistant (or new contributor) working on this
project, in this chat or a future one. Read this file first, then the
relevant rule file in `docs/skills/` before changing UI, code, or scope.
Project files are the project's memory, not chat history.

## How we work

- The owner is product owner and taste; he does not read or write code.
  Present decisions as visual or functional choices he can judge, in his
  language (Arabic or English, mirroring him). Never ask him to read code.
- Small phases. Each phase ends in an installable build the owner tries on
  a real phone and approves before the next phase starts.
- Evidence over claims: a phase is done when its acceptance check passes
  on a real phone, not when it compiles. Say plainly what is unverified.
- Deliver changes as a zip of changed files with repository paths preserved
  (the owner uploads from his phone). One upload should be enough.
- Keep the public repository professional: no internal notes, no signing
  details, no personal data in committed files. Signing is configured in
  repository settings and never discussed in files or chat.
- Check for the latest stable versions before adding or updating any
  dependency or build tool; do not copy versions from older projects.

## Constants

- Name: WallAudition. Android 10+ (minSdk 29), Kotlin + Jetpack Compose,
  Material 3.
- Free, no ads, no account, no cloud, no internet permission, minimal
  permissions, originals never modified.
- Direction (see `ROADMAP.md`): rebuilding around a **planned** live
  wallpaper + floating bar session so wallpapers are judged behind real
  icons/widgets/clock. In the current build (after Phase 0), only the calm
  default overlay and sorting are active; no extra permissions are added yet.
- English-first development; Arabic strings land in the same phase as
  their English ones. RTL is designed in from day one (start/end, never
  left/right assumptions), never retrofitted.
- Identity (settled 2027-01-01): calm olive accent on dark-neutral chrome,
  IBM Plex Sans Arabic, phone-with-icon-grid mark.

## Rule files

- `docs/skills/design.md` — visual identity, color, typography, layout,
  motion, gestures, writing.
- `docs/skills/code.md` — architecture, performance, platform honesty,
  quality gates, build lessons.
- `docs/skills/product.md` — promise, fixed decisions, scope, risks.
- `docs/skills/README.md` — where these rules came from and how to update
  them.
