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

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
