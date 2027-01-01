# Deploying J-Trak for Android

How to build and distribute the native Android app. The web app is deployed separately: see [../web/DEPLOYMENT.md](../web/DEPLOYMENT.md), which is **unaffected** by anything here. The app's design and milestones are in [SPEC.md](SPEC.md).

> **Status (2027-01-01): version 0.9.0 is released** as a signed APK on [GitHub](https://github.com/fraziern/j-trak/releases/tag/v0.9.0), built from the commit tagged `v0.9.0`. Parts marked **Planned** are decisions, not working instructions. This file is updated whenever a step changes how the app is built, signed or distributed.

## 1. What ships

**Built (N10).** One signed APK, about 56 MB, containing:

- the app code (Kotlin, Compose) and its dependencies;
- the ONNX Runtime for Android native libraries for `arm64-v8a` (the library is about 36 MB; other ABIs are left out);
- the detector models `ball-416.onnx` (the default) and `ball-320.onnx` (the fast fallback), about 10 MB each, copied from `shared/models/` at build time, so the web app and the Android app share one copy;
- the arcade sound effects, copied from `shared/sounds/` at build time.

Nothing is downloaded at run time. An Android App Bundle would only be needed for Google Play.

## 2. Building

### The measurement spikes (debug builds, no Gradle)

Prerequisites: the Android SDK (Android Studio installs it; build-tools and one platform), JDK 21, `adb` on the PATH, a phone with USB debugging on.

```bash
android/spikes/android-fps/build.sh --install      # Camera2 frame-rate measurement
android/spikes/android-detect/build.sh --install   # Camera2 into the ball-416 model with ONNX Runtime
```

Both write their APK and a debug signing key under `android/spikes/<name>/build/` (git-ignored; never commit the key). `android/spikes/android-detect/build.sh` downloads the ONNX Runtime AAR (MIT license) from Maven Central once, into `android/spikes/android-detect/build/deps/`, and bundles `shared/models/ball-416.onnx`. These apps are for measuring (web SPEC 9.2); they are not the product and are never distributed.

### The app

Prerequisites as above, plus `android/local.properties` (see [../docs/android.md](../docs/android.md)). From `android/`:

```bash
./gradlew :core:test                 # the pure logic, on the PC, no device
./gradlew :app:assembleDebug         # a debug APK
./gradlew :app:assembleRelease       # a release APK, signed if the key is set up (section 3)
```

`docs/android.md` has the contributor setup, including how to use `adb reverse` and a device.

## 3. Signing

**Built (N10, 2026-12-25).** The release key lives outside the repository, in `.jtrak/` in the home folder of the PC that makes releases, so every worktree finds it:

- `jtrak-release.jks`: the keystore (PKCS12, one RSA 4096 key, alias `jtrak`, valid until 2076, owner `CN=J-Trak`).
- `signing.properties`: `storeFile` (its full path, with forward slashes on Windows too: a backslash is an escape in this file), `storePassword` and `keyAlias`.

`./gradlew :app:assembleRelease` reads them and writes `app/build/outputs/apk/release/app-release.apk`. To keep the properties file elsewhere, name it in the environment variable `JTRAK_SIGNING_PROPERTIES` (the build fails if that file is missing). Without either the build still works but makes `app-release-unsigned.apk`, which no phone installs. `-PjtrakLocalRelease` signs with the debug key instead, for measuring only; never distribute that one.

Check an APK before publishing it: `apksigner verify --print-certs app-release.apk` (in the SDK's build-tools) must print this SHA-256 certificate digest, which is public:

```
9d5fc48ed6ac3d0f07d9b04f50eac1aa7e278985fce969c8bfc29308a9c60117
```

**Back up both files, together, in two places that are not this PC** (for example a password manager and an encrypted USB stick). Android installs an update only if it has the same key: if the key or its password is lost, users have to uninstall the app, losing their history, to get a new version. If somebody else gets both files they can sign an app that phones accept as an update to ours. Never commit them, paste the password into a chat or an issue, or make a second key for the same application ID.

Someone who builds the app from source makes their own key and properties file:

```bash
keytool -genkeypair -keystore my.jks -storetype PKCS12 -alias jtrak -keyalg RSA -keysize 4096 -validity 18250
```

Debug builds use the SDK's auto-generated debug key.

## 4. Install and distribution

- **Sideload:** `adb install -r app-release.apk`, or copy the APK to the phone, open it and allow "install unknown apps". Android does not install it over a debug build, which has another key: export the history (**History** on the main screen), uninstall the debug build (this deletes its history), install, then import.
- **GitHub release (the only channel for now, user, 2027-01-01):** the first is version 0.9.0 (`versionCode` 1). The signed APK, named `j-trak-<version>.apk`, is attached to a release of the repository with the tag `v<version>`. Build it from a clean checkout of a pushed commit (section 8), check the certificate (section 3), raise `versionCode` and `versionName` in `android/app/build.gradle.kts` for every release after the first, and put the certificate digest and the APK's SHA-256 in the release notes. Keep that build's `android/app/build/outputs/mapping/release/mapping.txt` outside the repo, one per version, before deleting the build folder: release builds are shrunk, and without this file a crash report cannot be turned back into readable class and method names.
- **Developer verification.** Google is bringing in a rule that apps on certified Android phones come from registered developers. It started on September 30, 2026 in Brazil, Indonesia, Singapore and Thailand, only for installs from the app stores Google lists, and goes global for all apps in 2027, with no month given ([guide](https://developer.android.com/developer-verification/guides), [FAQ](https://developer.android.com/developer-verification/guides/faq), read 2026-12-25).

  **A download from GitHub needs no account yet:** the FAQ says that for apps users sideload directly, the requirements "won't apply to your app yet". Once they do, an app without a registered developer can still be installed with `adb`, or by users who have turned on Android's "advanced flow" (developer mode, a restart, a one-day wait, then a warning at each install); its updates fail for everyone else. So an account is needed before the 2027 rollout if the app is to stay easy to install. The choices:

  |               | Limited distribution account                   | Full distribution account |
  | ------------- | ---------------------------------------------- | ------------------------- |
  | Reach         | up to 50 devices, each accepting an invitation | any number, any channel   |
  | Government ID | no                                             | yes                       |
  | Fee           | none                                           | $25                       |

  A limited account can be moved to a full one, not back. Google's pages do not say whether the registered application ID and signing key move with it: ask before registering, and keep the same key in any case. For Google Play, use a Play Console account, which also covers apps distributed outside Play. Someone who builds and signs the app from source has their own key, so their build is not covered by our registration.

- **A store:** not for now (SPEC section 10). A store listing would also need a privacy policy; the answer there is short, because the app has no network permission.

## 5. Hosting requirements

None. There is no server, no HTTPS requirement and no special headers: the web app's HTTPS, WebGPU and WASM notes do not apply to the Android app. The camera needs a runtime permission, which the app asks for on first use.

## 6. Models and sounds

**Built (N1).** The `copySharedAssets` Gradle task copies `shared/models/ball-320|416.*` (and their `.json` class names) and `shared/sounds/` into the app's assets at build time. To ship a retrained model, replace the files in `shared/models/` as described in [../web/DEPLOYMENT.md](../web/DEPLOYMENT.md) and rebuild both apps; there is no second copy to update. The model's color check on the phone's camera path (N2) is recorded in SPEC.md.

## 7. Privacy

ONNX Runtime's library asks for network access and carries a usage-reporting component; the app's manifest removes both and the build fails if they come back. The app declares no `INTERNET` permission, so Android itself prevents any network use: no video, frames, logs or history leave the device. It asks for the camera and uses the vibrator. Settings and round logs (and, from N7, the round history) stay in the app's own storage, and Export (N7) will write a file only where the user chooses.

**Help improve tracking** (SPEC A-D11) saves a recorded round as a zip where the player chooses. The app does not send it: the player uploads it in their browser. Before a release offers it:

1. **Have a submission page.** This project's is https://submit.jtrak.app. Its code and setup are in a private repository, not here. A page must take files of a few hundred MB (a minute of video is about 120 MB) and say who receives the video, what it is used for (the same terms as `CONSENT_TERMS`), how long it is kept, and how to have it deleted by its ID. Uploads must be visible to the project's maintainers only. When `CONSENT_TERMS` changes, change the page too.
2. **Put its https address in `SUBMISSION_PAGE`** (`Contributions.kt`). While that is empty, only debug builds show the screen. Someone who distributes their own build must use their own page or leave it empty: this project's page is for this project's app.
3. **A store listing's privacy policy** must then cover the videos people send.

How to take in what arrives: [docs/recording-fixtures.md](../docs/recording-fixtures.md#8-clips-sent-in-by-players).

## 8. AGPL-3.0 obligations for a distributed APK

The project is AGPL-3.0, and the detector weights (Ultralytics YOLO) are AGPL-3.0 too. Whoever distributes the APK must let its users get the corresponding source:

- **Built (N10, 2026-12-25):** the About screen (Settings, **About and licenses**) shows the version and links the source repository at the exact commit the APK was built from. **Build a release from a clean checkout of a commit that is pushed**: otherwise the link leads nowhere, or the screen says "with local changes" because the linked source is not what was built.
- The About screen also has the full license and notice texts, readable offline. They are in `android/app/src/main/assets/licenses/`; the AGPL text is copied from `LICENSE` at build time.
- **After adding or updating a dependency**, list what ships with `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` and update `NOTICES` in `AboutScreen.kt`. For ONNX Runtime, replace `onnxruntime-third-party.txt` with `ThirdPartyNotices.txt` from the new version's tag in its repository: the library does not contain it. Protocol Buffers (BSD-3-Clause) ships inside DataStore.
- **kotlinx-serialization-json** (Apache-2.0) is a dependency of `core` (it reads and writes the web app's settings, history and track-log JSON); its types are not part of the module's public API.
- **ONNX Runtime** is MIT-licensed. **Kotlin, AndroidX, Compose, Room, DataStore** are Apache-2.0, which is compatible with AGPL-3.0. Any other dependency is checked against CLAUDE.md before it is added.
- The fine-tuned weights ship with the app and are covered by the AGPL; the private training footage stays private (web SPEC D12).

## 9. Never ship

- `fixtures-private/`, recorded clips, labels or logs (git-ignored; the Android build must not include them).
- `training/weights/` (`.pt` files) and the pretrained `yolo*` models.
- Any keystore, `signing.properties`, `CLAUDE.local.md` or `.env*` files.
- The debug-only spike apps (`android/spikes/android-fps`, `android/spikes/android-detect`).
