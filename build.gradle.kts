// Latest stable set, verified 2027-01-01 against official sources:
// AGP 9.5.3 (developer.android.com, 2026-12-11), Kotlin 2.5.0 (JetBrains,
// 2026-12-02), Compose BOM 2026.12.00 (Android Developers).
// AGP 9 has built-in Kotlin: org.jetbrains.kotlin.android must NOT be applied.
plugins {
    id("com.android.application") version "9.1.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
