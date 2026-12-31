# Design rules

Distilled from the owner's skill packs (anti-slop, better-interface, Skills
for Designers and Engineers) and Material 3. Web/iOS/React parts dropped.

## Identity
- The wallpaper is the hero. Chrome is calm, dark-neutral by default, so any
  image color reads true. One accent color, reserved for decision actions.
- No generic generated look: every element must earn its place by the task
  (judging a wallpaper in seconds). No decorative gradients, glass, or
  frames around the image. Full-screen means full-screen.
- Final accent and Arabic font are the owner's taste call, shown as visual
  options, never assumed.

## Color and contrast
- Text and icons over a wallpaper must stay readable in both forced modes
  (dark text / light text); preview shows the forced mode honestly.
- UI text meets WCAG contrast on its own surfaces in light and dark theme.
- Color tokens are semantic (surface, onSurface, accent), never raw hex in
  composables.

## Typography and language
- English-first strings, Arabic in the same phase. Arabic is RTL-native:
  start/end alignment, mirrored gestures where direction means something,
  numbers and filenames stay readable.
- Comfortable sizes, no tiny labels; decision buttons are large targets.

## Layout and touch
- Minimum 48dp touch targets; decision bar reachable one-handed.
- Edge-to-edge with safe insets; nothing hides under system bars.
- Works across phone sizes and aspect ratios; grid density is the user's.

## Motion and gestures
- Motion has a purpose: confirm a decision, show where an image went, undo.
  No animation that delays the next judgement.
- Buttons always present; gestures are an accelerator, never the only path.
  Judgement gestures disable while cropping/adjusting.
- Respect reduced-motion settings.

## Writing
- Short, plain UI text in both languages. Name actions by outcome
  (Keep / Maybe / Reject), not by mechanism.
