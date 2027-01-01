# Product rules

## Promise

Judge a wallpaper from a large personal library in seconds, under your
real icons/widgets and lock clock, without applying each candidate.
Success: the owner trusts the preview alone and reviews a big batch in
one session without losing place or decisions.

## Fixed decisions

- Publish for others later; owner is first user and test field. Stranger
  onboarding, varied phones/launchers, EN+AR, minimal permissions.
- Name WallAudition (2027-01-01). Identity: calm olive, IBM Plex Sans
  Arabic, phone-with-icon-grid mark.
- Preview direction (see `ROADMAP.md`): calm default home/lock overlay
  inside the app works today as a fast fallback; screenshot extraction has
  been removed. A live wallpaper + floating bar session (with a persistent
  notification for lock-screen switching) is **planned** for Phase 2 and is
  not implemented yet.
- Sorting: clear Keep/Maybe/Reject buttons plus optional gestures, undo,
  progress, filters, resume.
- Basic preview adjustments only: crop by zoom/pan, dim, blur; per image,
  non-destructive, resettable. Live blur preview where the platform
  supports it (Android 12+).
- Fully free, no ads, no account, no cloud, on-device only.

## Out of scope

Wallpaper store/downloads, accounts, cloud sync, pro image editor, iOS.

## Later, maybe

Side-by-side compare, sort by color/darkness, readability warning,
duplicate detection, copy winners to a folder, separate home vs lock
crops.

## Open risks

- Full name-conflict check (stores, trademark) still owed before
  publishing; a web search found no exact-name app on 2027-01-01.
- Android 14+ cannot read the previous static wallpaper back automatically;
  the planned live session must warn users they may need to restore it
  manually after ending a session unless they apply a winner.
- Android hides floating overlays above the lock screen for security;
  lock-screen switching (planned) must use a persistent notification.
- Aggressive OEM battery management may stop the planned floating bar in
  the background.
- Tested on one phone so far. A second phone/launcher test is owed.
