plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

java {
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    // Reads and writes the web app's JSON (settings, history, track logs); Apache-2.0. Not part of the public API.
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    // Findings from before CI ran check (2026-12-23), so only new ones fail; shrink these files, do not add to them.
    baseline = rootProject.file("config/detekt/baseline.xml")
}

// UnsafeCast and UnsafeCallOnNullableType need type resolution, which only detektMain and detektTest have.
tasks.named("check") {
    dependsOn("detektMain", "detektTest")
}

// The replay test (`ReplayLogTest`) runs only when JTRACK_REPLAY_LOG names a recorded track log; then it always runs,
// since the log file is not a task input.
tasks.test {
    outputs.upToDateWhen { providers.environmentVariable("JTRACK_REPLAY_LOG").orNull == null }
}
