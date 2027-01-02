plugins {
    // AGP 9.6 supplies Kotlin Gradle Plugin 2.5.0 by default; keep the Compose
    // compiler plugin on the same Kotlin release to read current dependency metadata.
    id("com.android.application") version "9.6.0-rc01" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
}
