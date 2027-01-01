# AGENTS.md — WallAudition

How any assistant works on this project. The owner (Az) is product owner and
taste; he does not read or write code. Present decisions as visual or
functional choices he can judge, in his language (Arabic or English, mirroring
him). Project files and this repo are the project's memory, not chat history.

## Constants
- Name WallAudition (chosen 2027-01-01, replacing TryWalls which was too
  close to the TryWall app launched 2026-12-13; full conflict check still
  owed before publishing).
- Package `az.pdr.wallaudition`, Android 10+ (minSdk 29), Kotlin + Compose + M3.
- Public repo, GitHub Actions builds/signs. Secrets: `KEYSTORE_BASE64`,
  `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` — values are added by the
  owner in repo settings, never sent in chat, never committed.
- Free, no ads, no account, no cloud, no internet in v1, minimal permissions,
  originals never modified.
- English-first development; Arabic strings land in the same phase as their
  English ones, and RTL is designed in from day one (start/end, never
  left/right assumptions), never retrofitted.

## Working method
- Small phases (see docs/PROGRESS.md). Each phase ends in a signed APK the
  owner installs, tries, and approves before the next phase starts.
- Read `docs/skills/design.md`, `code.md`, `product.md` before changing UI,
  code structure, or scope. They distill the owner's skill packs; do not dump
  the packs into the repo.
- Evidence over claims: a phase is done when its acceptance check passes on
  the owner's phone, not when it compiles.
- Keep docs/PROGRESS.md current at every phase boundary.
