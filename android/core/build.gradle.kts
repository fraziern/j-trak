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
    testImplementation(libs.junit)

    // Reads recorded track logs in the replay test (test scope only; Apache-2.0).
    testImplementation(libs.kotlinx.serialization.json)
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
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
