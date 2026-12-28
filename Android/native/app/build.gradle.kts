plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.dvstudio.replay"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.dvstudio.replay.android"
        minSdk = 24
        targetSdk = 35
        versionCode = 4
        versionName = "1.4.0"
    }
    sourceSets { getByName("main") { assets.srcDirs("../../site") } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildTypes { release { isMinifyEnabled = false } }
}
dependencies {
    implementation("androidx.webkit:webkit:1.12.1")
    // Supplies the stable Theme.MaterialComponents XML theme and BottomSheet overlay
    // used by styles.xml (kept compatible with compileSdk 35).
    implementation("com.google.android.material:material:1.13.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    // NativeMediaActivity uses Media3 ExoPlayer and its Android View-based PlayerView.
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-ui:1.11.2")
}
