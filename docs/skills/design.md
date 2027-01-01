# Design rules

From the anti-slop, better-interface, and designers/engineers packs,
adapted to Compose and Material 3. See `README.md` for sources.

## Identity (settled)

- The wallpaper is the hero. Chrome is calm and dark-neutral by default so
  any image color reads true. One accent, calm olive `#8FAE6B` on dark
  (`#4C6B34` on light), reserved for decision actions.
- Font: IBM Plex Sans Arabic (Regular/Medium/SemiBold/Bold), covering
  Arabic and Latin in one family.
- Mark: phone outline with an olive icon grid.
- No generic generated look: every element earns its place by the task
  (judging a wallpaper in seconds). No decorative gradients, glass, or
  frames around the image. Full-screen means full-screen. No floating
  cards or pill rows as filler.

## Color and contrast (better-colors)

- Semantic tokens only (surface, onSurface, primary), never raw hex in
  composables. Palette changes happen in the theme, nowhere else.
- UI text meets WCAG AA contrast on its own surfaces, light and dark.
- Text and icons over a wallpaper must stay readable; the preview shows
  contrast honestly, never a flattering approximation.
- Color is never the only signal: decisions also have labels and position.

## Typography and language (better-typography)

- English-first strings, Arabic in the same phase, same keys.
- RTL-native: start/end alignment, mirrored gestures only where direction
  carries meaning, numbers and filenames stay readable.
- Comfortable sizes, no tiny labels. Decision buttons are large targets.
- Short, plain UI text in both languages. Name actions by outcome
  (Keep / Maybe / Reject), not by mechanism. No marketing copy in the app.
- Copy never claims planned features (such as live wallpaper or floating
  controls) exist until they are actually built and tested.

## Layout and touch (better-layout, better-accessibility)

- Minimum 48dp touch targets; the decision bar is reachable one-handed.
- Edge-to-edge with safe insets; nothing hides under system bars.
- Group by task, align to a consistent spacing scale, adapt to phone
  sizes and aspect ratios. Grid density is the user's choice.
- Screen-reader labels on every action; state (kept/maybe/rejected) is
  announced, not only colored.

## Motion and gestures (better-motion, animate/gestures recipes)

- Motion has a purpose: confirm a decision, show where an image went,
  make undo obvious. Nothing delays the next judgement.
- Buttons are always present; gestures accelerate, never gate. Judgement
  gestures disable while cropping/adjusting.
- Drag follows the finger with a clear threshold and a way back; entering
  and exiting screens keep spatial continuity (where did this come from?).
- Respect reduced-motion settings. Animation must never cost frame rate
  while scrolling the library; if it does, it goes.
