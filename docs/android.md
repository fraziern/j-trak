# Android app: development setup

Contributor notes for the native app in `android/` (plan: [android/SPEC.md](../android/SPEC.md)). The web app does not depend on any of it.

## Requirements

- JDK 21 (`JAVA_HOME` must point at it; the Gradle toolchain is 21).
- The Android SDK with platform 36. Put its path in `android/local.properties` (uncommitted): `sdk.dir=C:/Users/<you>/AppData/Local/Android/Sdk`. Android Studio writes this file itself.
- The Gradle wrapper pins Gradle 8.13; no separate install.

## Commands (from `android/`)

```bash
./gradlew :core:test            # JVM unit tests of the pure logic
./gradlew :core:detekt          # static analysis on core (no unsafe casts, no !!)
./gradlew ktlintCheck           # style, both modules (ktlintFormat fixes)
./gradlew :app:assembleDebug    # app/build/outputs/apk/debug/app-debug.apk
```

`assembleDebug` first copies `public/models/ball-320|416.*` and `public/sounds/*.wav` into the build (task `copyWebAssets`); they are never duplicated in git.

## Install on the phone

USB debugging on, then `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

## Notes

- The application ID (`dev.jtrack.app`) and name are placeholders (SPEC section 10).
- The app declares no `INTERNET` permission, by design.
- ESLint and Prettier do not touch the Kotlin sources; Prettier still checks this folder's Markdown.
