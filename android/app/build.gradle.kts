plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ktlint)
}

android {
    namespace = "dev.jtrack.app"
    compileSdk = 36

    defaultConfig {
        // Placeholder: the application ID and name are an open question (SPEC section 10, N10).
        applicationId = "dev.jtrack.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false // R8 with the ONNX Runtime JNI kept comes in N10
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/webAssets"))
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// The models and sounds are the web app's single copy under ../public; they are copied into the
// build, never duplicated in git (SPEC A-D6, section 4).
val copyWebAssets by tasks.registering(Copy::class) {
    val publicDir = rootProject.layout.projectDirectory.dir("../public")
    from(publicDir.dir("models")) {
        include("ball-320.*", "ball-416.*")
        into("models")
    }
    from(publicDir.dir("sounds")) {
        include("*.wav")
        into("sounds")
    }
    into(layout.buildDirectory.dir("generated/webAssets"))
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach {
    dependsOn(copyWebAssets)
}
tasks.matching { it.name.startsWith("lintVital") || it.name.startsWith("lintAnalyze") }.configureEach {
    dependsOn(copyWebAssets)
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
