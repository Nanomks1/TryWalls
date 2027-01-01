# WallAudition

Try a wallpaper from your personal library before you commit to it.
WallAudition lets you preview candidates behind your real icons, widgets,
and clock using a temporary **Live Wallpaper + Floating Bar** session, or
browse inside the app with a calm default home/lock overlay and fast sorting.

> **Status: Alpha (Phase 2 implemented — pending real-phone test).**
> WallAudition is under active development and not yet feature-complete.

## Features (Available Now)

- Browse a user-picked wallpaper folder with fast progressive loading and
  background indexing without modifying originals.
- **Live session** (live wallpaper service + draggable, collapsible
  horizontal floating bar) to audition candidates behind your real home
  icons, widgets, and clock, with centered/scrolling modes and fast/honest
  system color-update modes.
- Persistent silent lock-screen notification (Previous / Next / Stop) while
  a live session is active.
- Calm default home/lock overlay (4×5 and 5×6 adaptive grids) or no overlay
  inside the app.
- Sort fast: keep / maybe / reject, with gestures, undo, filters, and
  resume where you stopped, stored in built-in local SQLite.
- Basic per-image preview adjustments (crop, dim, blur including software
  blur on Android 10–11) that never touch the original.
- Free, no ads, no account, no cloud, no internet permission. Everything
  stays on the device.
- English and Arabic, RTL-native. Android 10+.

## Permissions Used

- **Folder access (SAF):** Read-only access to the folder you pick.
- **Display over other apps (`SYSTEM_ALERT_WINDOW`):** Shows the floating
  sorting bar over your real launcher during an active live session.
- **Foreground service (`FOREGROUND_SERVICE_SPECIAL_USE`):** Keeps the
  active live audition session responsive until you tap Stop.
- **Notifications (`POST_NOTIFICATIONS`, Android 13+):** Optional controls
  for Previous / Next / Stop on the lock screen during a live session.
- **Android 14+ note:** Android prevents reading back the previous static
  wallpaper automatically, so ending a live session shows a reminder to
  restore it manually from your system wallpaper picker.

## Planned (Not Added Yet)

- Applying winners, day/night automatic pairs, smart filters, duplicate
  detection, and side-by-side compare (see [ROADMAP.md](ROADMAP.md)).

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
يتيح لك WallAudition تجربة الخلفيات مباشرةً خلف أيقوناتك وودجتاتك وساعتك
الحقيقية عبر جلسة **خلفية حية + شريط عائم** مؤقتة، أو التصفح داخل التطبيق
بشاشة رئيسية/قفل افتراضية هادئة مع فرز سريع.

> **الحالة: ألفا (نُفّذت المرحلة 2 — بانتظار الاختبار على هاتف حقيقي).**
> التطبيق قيد التطوير النشط.

### المتاح حالياً
- تصفح مجلد تختاره بتحميل تدريجي سريع وفهرسة خلفية دون المساس بالأصول.
- **جلسة حية** (خلفية حية + شريط أفقي عائم قابل للسحب والطي لفقاعة)
  لتجربة الخلفيات خلف أيقوناتك وودجتاتك وساعتك الحقيقية، مع وضع ثابت أو
  تمرير جانبي ووضع تحديث ألوان سريع أو صادق.
- إشعار صامت على شاشة القفل (السابق / التالي / إيقاف) أثناء الجلسة الحية.
- طبقة رئيسية/قفل افتراضية هادئة ومتجاوبة (4×5 و5×6) أو بلا طبقة داخل
  التطبيق.
- فرز سريع (تبقى / ربما / تُرفض) مع تراجع وفلاتر واستئناف وتخزين SQLite
  محلي، وتعديلات قصّ وتعتيم وتمويه للمعاينة فقط (تشمل تمويهاً برمجياً
  لأندرويد 10 و11).
- مجاني بلا إعلانات ولا حساب ولا إنترنت. بالعربية والإنجليزية، أندرويد 10+.

### الصلاحيات المستخدمة
- **الوصول للمجلد (SAF):** قراءة فقط للمجلد الذي تختاره.
- **العرض فوق التطبيقات:** لإظهار الشريط العائم فوق شاشة الهاتف أثناء
  الجلسة الحية فقط.
- **خدمة في الواجهة (Special Use):** لإبقاء الجلسة الحية نشطة حتى تضغط
  إيقاف.
- **الإشعارات (أندرويد 13+):** اختيارية للتحكم بالتبديل والإيقاف من شاشة
  القفل أثناء الجلسة الحية.
- **ملاحظة أندرويد 14+:** لا يسمح أندرويد بقراءة الخلفية الثابتة السابقة
  تلقائياً لإعادتها، لذا يظهر لك تذكير عند إنهاء الجلسة لإعادتها يدوياً.

### مخطط له لاحقاً (لم يُضف بعد)
- تثبيت الخلفية الفائزة، أزواج النهار/الليل، الفلاتر الذكية، كشف
  المكرر، والمقارنة جنباً إلى جنب. التفاصيل في [ROADMAP.md](ROADMAP.md).

بُني بمساعدة الذكاء الاصطناعي، وكل بناء يُختبر على هاتف حقيقي.
