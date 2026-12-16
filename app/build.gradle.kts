plugins {
    id("com.android.application")
}

android {
    namespace = "app.alfaglyph"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.alfaglyph"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
    }

    // Dictionaries are read straight from the APK (memory-mapped): they must not be compressed.
    androidResources {
        noCompress += listOf("dict", "next")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
