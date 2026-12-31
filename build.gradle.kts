// Versions pinned to a proven stable set (same as the owner's other project):
// AGP 8.13.2 + Kotlin 2.2.21 + Compose BOM 2025.12.01, compileSdk/targetSdk 36.
plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.2.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21" apply false
}
