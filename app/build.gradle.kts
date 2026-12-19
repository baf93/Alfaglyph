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
        versionCode = 3
        versionName = "0.3"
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
    // Also in the bundle: Play keeps uncompressed what noCompress names.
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

// The dictionaries are too big for git: they are assets of a GitHub release, listed with
// their SHA-256 in dictionaries.txt. This downloads into app/dictionaries those missing or
// different before a build; the app itself never goes online (no INTERNET permission).
// Files in app/dictionaries that the list does not name (new ones, not yet released) are used as they are.
val dictionaryDir = file("dictionaries")
val fetchDictionaries by tasks.registering {
    val list = file("dictionaries.txt")
    val dir = dictionaryDir
    inputs.file(list)
    outputs.dir(dir)
    // Always look: a file removed or changed by hand must come back.
    outputs.upToDateWhen { false }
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

// Each language's dictionary becomes a raw resource of that language (res/raw-b+<lang>/words.dict,
// next_words.next and, where there is one, the neural model language_model.lm). In the app bundle, Play splits resources by language and installs only
// those of the phone's languages, adding the others when the user adds a language to the phone:
// no Play library needed. English goes in the base instead (raw/en_words.dict), for every phone. app/.../dict/Dictionaries.kt reads them.
abstract class DictionaryResources : DefaultTask() {
    @get:InputDirectory abstract val source: DirectoryProperty
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun run() {
        val out = output.get().asFile
        out.deleteRecursively()
        // aapt2 drops a resource with no version outside a language: the default is a
        // 4-byte "NONE", which the app reads as "no dictionary for this language".
        for (name in listOf("words.dict", "next_words.next", "language_model.lm", "en_language_model.lm")) File(out, "raw/$name").apply { parentFile.mkdirs(); writeText("NONE") }
        val names = mapOf("dict" to "words.dict", "next" to "next_words.next", "lm" to "language_model.lm")
        for (f in source.get().asFile.listFiles().orEmpty().sortedBy { it.name }) {
            val name = names[f.extension] ?: continue
            val lang = f.nameWithoutExtension
            require(Regex("[a-z]{2,3}").matches(lang)) { "${f.name}: not a language code" }
            // English, a default language for everyone, stays in the base: every phone gets it.
            // Android still matches Hebrew, Indonesian and Yiddish resources by their old codes.
            val folder = mapOf("he" to "iw", "id" to "in", "yi" to "ji")[lang] ?: lang
            f.copyTo(if (lang == "en") File(out, "raw/en_$name") else File(out, "raw-b+$folder/$name"), overwrite = true)
        }
    }
}
val dictionaryResources = tasks.register<DictionaryResources>("dictionaryResources") {
    dependsOn(fetchDictionaries)
    source.set(dictionaryDir)
}
androidComponents {
    onVariants { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(dictionaryResources, DictionaryResources::output)
    }
}

// For the tests on the computer only: nothing of it goes into the app.
dependencies {
    testImplementation("junit:junit:4.13.2")
}
