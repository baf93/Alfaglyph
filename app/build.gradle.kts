import java.net.URI
import java.security.MessageDigest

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

    // The Play upload key is never on disk: signing/release.sh derives it from a password and passes it here.
    val uploadKey = System.getenv("ALFAGLYPH_KEYSTORE")?.let { file(it) }
    signingConfigs {
        if (uploadKey != null) create("upload") {
            storeFile = uploadKey
            storePassword = System.getenv("ALFAGLYPH_STORE_PASSWORD")
            keyAlias = "upload"
            keyPassword = System.getenv("ALFAGLYPH_STORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            if (uploadKey != null) signingConfig = signingConfigs.getByName("upload")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        // Test builds sit beside the one from Play, each with its own data.
        debug {
            applicationIdSuffix = ".debug"
        }
        // Like the Play build (R8, optimised) but with the debug key, in place of the debug app:
        // to try what Play will ship, and feel its real speed.
        create("fast") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    // Dictionaries are read straight from the APK (memory-mapped): they must not be compressed.
    androidResources {
        noCompress += listOf("dict", "next")
    }

    // Tests on the computer (./gradlew testDebugUnitTest): Android classes they touch return defaults.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The dictionaries (assets/dict) are too big for git: they are assets of a GitHub release,
// listed with their SHA-256 in dictionaries.txt. This downloads those missing or different
// before a build; the app itself never goes online (no INTERNET permission).
val fetchDictionaries by tasks.registering {
    val list = file("dictionaries.txt")
    val dir = file("src/main/assets/dict")
    inputs.file(list)
    outputs.dir(dir)
    doLast {
        fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
        val lines = list.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        val base = lines.first { it.startsWith("url ") }.removePrefix("url ").trim()
        dir.mkdirs()
        for (line in lines.filter { !it.startsWith("url ") }) {
            val (name, sum) = line.split(Regex("\\s+"))
            val f = File(dir, name)
            if (f.isFile && sha256(f) == sum) continue
            logger.lifecycle("Downloading dictionary $name")
            val part = File(dir, "$name.part")
            URI("$base/$name").toURL().openStream().use { i -> part.outputStream().use { i.copyTo(it) } }
            check(sha256(part) == sum) { "$name: the download does not match dictionaries.txt" }
            f.delete()
            check(part.renameTo(f)) { "$name: cannot write it" }
        }
    }
}
tasks.named("preBuild") { dependsOn(fetchDictionaries) }

// For the tests on the computer only: nothing of it goes into the app.
dependencies {
    testImplementation("junit:junit:4.13.2")
}
