import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.ksp)
}

ksp {
    // The schema is kept in git so a later change can be migrated and tested
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Where the release key and its password are, outside the repo (DEPLOYMENT.md section 3). Without the file a release
// APK is built unsigned, which no phone installs.
val signingFile =
    providers.environmentVariable("JTRAK_SIGNING_PROPERTIES").orNull?.let { named ->
        file(named).also { check(it.isFile) { "JTRAK_SIGNING_PROPERTIES names a file that is not there: $it" } }
    } ?: file("${System.getProperty("user.home")}/.jtrak/signing.properties")

/** What git answers, or "" without git or a repository (a source archive). */
fun git(vararg args: String): String =
    runCatching {
        providers
            .exec {
                commandLine("git", *args)
                isIgnoreExitValue = true
            }.standardOutput.asText
            .get()
            .trim()
    }.getOrDefault("")

android {
    namespace = "dev.jtrack.app"
    compileSdk = 36

    defaultConfig {
        // Permanent once released (SPEC section 10). The Kotlin package and namespace keep the old name on purpose.
        applicationId = "net.nickfrazier.jtrak"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.9.0"
        // arm64 only: the ONNX Runtime library is large and the target phones are arm64 (SPEC N10)
        ndk { abiFilters += "arm64-v8a" }
        // For the instrumented tests on an x86_64 emulator only: -PjtrakEmulatorAbi=x86_64 (docs/android.md)
        providers.gradleProperty("jtrakEmulatorAbi").orNull?.let { ndk.abiFilters += it }
        manifestPlaceholders["appLabel"] = "@string/app_name"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The About screen links the source at the commit the APK was built from (AGPL, DEPLOYMENT.md section 8).
        buildConfigField("String", "GIT_COMMIT", "\"${git("rev-parse", "HEAD")}\"")
        // New files count too, as they are built in; other folders (docs, clips) do not change the app.
        val changes = git("status", "--porcelain", "--", ":/android", ":/public", ":/LICENSE")
        buildConfigField("boolean", "GIT_CHANGED", changes.isNotEmpty().toString())
        buildConfigField("boolean", "DEMO", "false")
    }

    signingConfigs {
        if (signingFile.isFile) {
            val signing = Properties().apply { signingFile.inputStream().use { load(it) } }

            fun value(name: String) = requireNotNull(signing.getProperty(name)) { "$signingFile has no $name" }
            create("release") {
                storeFile = file(value("storeFile"))
                storePassword = value("storePassword")
                keyAlias = value("keyAlias")
                keyPassword = value("storePassword") // a PKCS12 keystore has one password for both
            }
        }
    }

    buildTypes {
        debug {
            // A test build beside the installed app, which keeps its history: -PjtrakIdSuffix=.contribute (docs/android.md)
            val suffix = providers.gradleProperty("jtrakIdSuffix").orNull
            applicationIdSuffix = suffix
            // Its own name too, "Contribute J-Trak": the word that differs is first, as launchers cut off the end.
            if (suffix != null) {
                val word = suffix.removePrefix(".").replaceFirstChar { it.uppercase() }
                manifestPlaceholders["appLabel"] = "$word J-Trak"
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // For measuring on your own phone only: -PjtrakLocalRelease installs over a debug build (docs/android.md)
            val local = providers.gradleProperty("jtrakLocalRelease").isPresent
            signingConfig = signingConfigs.findByName(if (local) "debug" else "release")
        }
        // The release build under its own application ID, for :benchmark to install, clear and remove: the app you play
        // with keeps its setup and history. -PjtrakProfile keeps the names, to make a Baseline Profile from.
        create("benchmark") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".benchmark"
            signingConfig = signingConfigs.getByName("debug")
            val profiling = providers.gradleProperty("jtrakProfile").isPresent
            isMinifyEnabled = !profiling
            isShrinkResources = !profiling
        }
        // The release build playing a recorded clip in place of the camera, as an app of its own next to the real one:
        // for screen recordings and trying the UI (docs/android.md). Never released.
        create("demo") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".demo"
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("boolean", "DEMO", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets {
        // The web app's own export file, for the history import test
        getByName("androidTest").assets.srcDir("../golden")
    }

    testOptions {
        // The window library's classes use android.graphics.Rect; its stubs return defaults in JVM tests.
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true // for Robolectric, which draws the settings tray in a JVM test
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// The models and sounds are the web app's single copy under ../public; they are copied into the
// build, never duplicated in git (SPEC A-D6, section 4).
abstract class CopyWebAssets : DefaultTask() {
    @get:InputDirectory
    abstract val publicDir: DirectoryProperty

    @get:InputFile
    abstract val license: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val src = publicDir.get().asFile
        val model = src.resolve("models/ball-416.onnx")
        check(model.exists()) { "Missing $model: the web app's models are the single copy (SPEC A-D6)" }
        val out = outputDir.get().asFile
        out.deleteRecursively()
        for (name in listOf("ball-320", "ball-416")) {
            for (ext in listOf("onnx", "json")) {
                src.resolve("models/$name.$ext").copyTo(out.resolve("models/$name.$ext"), overwrite = true)
            }
        }
        src.resolve("sounds").listFiles { f -> f.extension == "wav" }.orEmpty().forEach {
            it.copyTo(out.resolve("sounds/${it.name}"), overwrite = true)
        }
        license.get().asFile.copyTo(out.resolve("licenses/agpl-3.0.txt"), overwrite = true) // for the About screen
    }
}

abstract class CheckNoNetwork : DefaultTask() {
    @get:InputFile
    abstract val manifest: RegularFileProperty

    @TaskAction
    fun check() {
        val text = manifest.get().asFile.readText()
        for (banned in listOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "ai.onnxruntime.TelemetryInitializer",
        )) {
            check("\"$banned\"" !in text) {
                "The merged manifest has $banned: a library added it. Remove it in AndroidManifest.xml (SPEC A-D7)."
            }
        }
    }
}

val copyWebAssets by tasks.registering(CopyWebAssets::class) {
    publicDir.set(rootProject.layout.projectDirectory.dir("../public"))
    license.set(rootProject.layout.projectDirectory.file("../LICENSE"))
}

// Registered through the variant API so every task that reads the assets (merge, lint) depends on the copy.
androidComponents {
    beforeVariants(selector().withBuildType("demo")) { (it as com.android.build.api.variant.HasUnitTestBuilder).enableUnitTest = false }
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyWebAssets, CopyWebAssets::outputDir)

        // The app has no network access (SPEC A-D7), whatever the manifests of its libraries ask for.
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val checkNoNetwork =
            tasks.register<CheckNoNetwork>("checkNoNetwork$name") {
                manifest.set(variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST))
            }
        val guarded = setOf("package$name", "package${name}Bundle", "assemble$name", "check") // install and bundle need package
        tasks.matching { it.name in guarded }.configureEach { dependsOn(checkNoNetwork) }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.onnxruntime.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.window)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest) // the activity createComposeRule starts
    testImplementation(libs.junit)
    testDebugImplementation(platform(libs.androidx.compose.bom)) // debug only: it has the activity createComposeRule starts
    testDebugImplementation(libs.androidx.compose.ui.test.junit4)
    testDebugImplementation(libs.robolectric)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.junit)
    // Compose's test library asks for an older Espresso, which fails on Android 16
    androidTestImplementation(libs.androidx.test.espresso.core)
}
