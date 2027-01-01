# WallAudition

Try a wallpaper under your real home-screen icons, widgets and lock-screen
clock before you set it — so a picture that looks great alone does not clash
once it is applied.

- Judge candidates from a large personal library in seconds, without applying
  each one.
- Two overlays, your choice: an editable default (icon grid, widget, dock,
  lock clock) or your real screens extracted from screenshots.
- Sort fast: keep / maybe / reject, with gestures, undo, filters and resume.
- Basic per-image edits (crop, dim, blur) that never touch the original.
- Day/night pairs as a live wallpaper that switches with the system theme and
  can force dark or light text, so launcher and status-bar colors stay readable.
- Free, no ads, no account, no cloud. Everything stays on the device.
- English and Arabic, RTL-native.

Status: early development, built in small phases. See `docs/PROGRESS.md`.

## Build

GitHub Actions builds and signs the APK on every push to `main`
(`.github/workflows/build-apk.yml`). Signing uses repository secrets:
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

Package: `az.pdr.wallaudition` · Android 10+ · Kotlin + Jetpack Compose

---

# WallAudition بالعربية

جرّب الخلفية تحت أيقوناتك وويدجتك الحقيقية وساعة قفل شاشتك قبل تعيينها،
حتى لا تتصادم صورة جميلة وحدها مع ما فوقها بعد التطبيق.

فرز سريع (تبقى / ربما / تُرفض)، تعديلات أساسية لا تمسّ الأصل، وأزواج
نهارية/ليلية كخلفية حية تبدّل مع وضع النظام وتفرض لون النص عند الحاجة.
مجاني بلا إعلانات، وكل شيء يبقى على الجهاز. بالعربية والإنجليزية.
