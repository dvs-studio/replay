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
    implementation("androidx.documentfile:documentfile:1.0.1")
}
