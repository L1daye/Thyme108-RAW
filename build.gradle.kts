// Thyme108 Compose — root build script (Gradle 9.6.0, Kotlin DSL)
// AGP 9.5.3 has built-in Kotlin: org.jetbrains.kotlin.android is intentionally not applied.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
