# WallAudition

Try a wallpaper from your personal library before you commit to it.
In the current build, WallAudition offers a calm default home/lock overlay
inside the app and fast sorting. It is being rebuilt around a **planned**
live wallpaper + floating bar session (not implemented yet) so you can judge
candidates directly behind your real icons, widgets, and clock.

> **Status: Alpha (Phase 0 cleanup complete).** WallAudition is under
> active development and not yet feature-complete.

## Features (Available Now)

- Browse a user-picked wallpaper folder without modifying originals.
- Calm default home/lock overlay (or no overlay) inside the app.
- Sort fast: keep / maybe / reject, with gestures, undo, filters, and
  resume where you stopped.
- Basic per-image preview adjustments (crop, dim, blur) that never touch
  the original.
- Free, no ads, no account, no cloud. Everything stays on the device.
- English and Arabic, RTL-native. Android 10+.

## Planned (Not Added Yet)

- **Live wallpaper + floating bar session** (Phase 2) to audition
  candidates behind your real launcher icons, widgets, and clock, plus a
  persistent notification for lock-screen switching.
- Planned permissions for Phase 2 only: floating overlay
  (`SYSTEM_ALERT_WINDOW`), foreground session service, and notifications.
  None of these are requested in the current build.
- **Android 14+ note:** Android prevents reading back the previous static
  wallpaper automatically, so ending a planned live session will ask users
  to restore it manually unless they apply a winner.
- Day/night automatic pairs, smart filters, duplicate detection, and
  side-by-side compare (see [ROADMAP.md](ROADMAP.md)).

## Building

Open the project in Android Studio, or build from the command line with
Gradle (`assembleRelease`). Release builds are produced by GitHub Actions.

## License

Apache-2.0, see [LICENSE](LICENSE). IBM Plex Sans Arabic is bundled under
the SIL Open Font License 1.1, see `docs/IBM-Plex-OFL.txt`.

Built with AI assistance; every build is tested on a real phone.

---

# WallAudition بالعربية

عاين خلفياتك وافرزها من مجلدك الشخصي قبل أن تستقر على واحدة.
يوفّر WallAudition في النسخة الحالية طبقة رئيسية/قفل افتراضية هادئة داخل
التطبيق مع فرز سريع. ويجري التحضير لبناء محرك **مخطط له** (لم يُضف بعد)
يعتمد على **الخلفية الحية + الشريط العائم** لتجربة الخلفيات مباشرةً خلف
أيقوناتك وودجتاتك وساعتك الحقيقية.

> **الحالة: ألفا (اكتمل تنظيف المرحلة 0).** التطبيق قيد التطوير النشط.

### المتاح حالياً
- تصفح مجلد تختاره دون المساس بالملفات الأصلية.
- طبقة رئيسية/قفل افتراضية هادئة داخل التطبيق (أو بلا طبقة).
- فرز سريع (تبقى / ربما / تُرفض) مع تراجع وفلاتر واستئناف، وتعديلات قصّ
  وتعتيم وتمويه للمعاينة فقط.
- مجاني بلا إعلانات ولا حساب ولا إنترنت. بالعربية والإنجليزية، أندرويد 10+.

### مخطط له لاحقاً (لم يُضف بعد)
- جلسة **الخلفية الحية + الشريط العائم** (المرحلة 2) مع إشعار دائم للتبديل
  على شاشة القفل.
- الصلاحيات المخطط لها للمرحلة 2 فقط (ليست مطلوبة حالياً): العرض فوق
  التطبيقات، خدمة الجلسة في الواجهة، والإشعارات.
- **ملاحظة أندرويد 14+:** لا يسمح أندرويد بقراءة الخلفية الثابتة السابقة
  تلقائياً لإعادتها، لذا سيُنبَّه المستخدم لإعادتها يدوياً عند إنهاء الجلسة
  المستقبلية ما لم يثبّت فائزة.
- التفاصيل الكاملة في [ROADMAP.md](ROADMAP.md).

بُني بمساعدة الذكاء الاصطناعي، وكل بناء يُختبر على هاتف حقيقي.
