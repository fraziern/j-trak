#!/usr/bin/env bash
# Builds detecttest.apk without Gradle (aapt2, javac, d8, apksigner from the Android SDK) and optionally
# installs it:  android/spikes/android-detect/build.sh [--install]
# It bundles ONNX Runtime for Android (MIT license, fetched once from Maven Central into build/deps) and
# the app's published model shared/models/ball-416.onnx. Dev-only (SPEC 9.2); nothing here ships.
set -euo pipefail
cd "$(dirname "$0")"
ORT=1.32.0
SDK="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}"
BT="$(ls -d "$SDK"/build-tools/*/ | grep -v rc | sort -V | tail -1)"
JAR="$(ls -d "$SDK"/platforms/android-*/ | sort -V | tail -1)android.jar"
EXE=""; BAT=""; case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) EXE=".exe"; BAT=".bat";; esac
if [ ! -f build/deps/aar/classes.jar ]; then
  mkdir -p build/deps/aar
  curl -sSL -o build/deps/ort.aar "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/$ORT/onnxruntime-android-$ORT.aar"
  (cd build/deps/aar && jar xf ../ort.aar)
fi
rm -rf build/gen build/classes build/apk build/pkg build/assets
mkdir -p build/gen build/classes build/apk build/pkg/lib/arm64-v8a build/assets
cp ../../../shared/models/ball-416.onnx build/assets/
cp build/deps/aar/jni/arm64-v8a/*.so build/pkg/lib/arm64-v8a/
"$BT/aapt2$EXE" link -o build/apk/base.apk -I "$JAR" --manifest AndroidManifest.xml -A build/assets --java build/gen
javac -d build/classes -classpath "$JAR;build/deps/aar/classes.jar" -source 8 -target 8 -Xlint:-options $(find src build/gen -name '*.java')
"$BT/d8$BAT" --lib "$JAR" --output build/apk $(find build/classes -name '*.class') build/deps/aar/classes.jar
jar uf build/apk/base.apk -C build/apk classes.dex -C build/pkg lib
"$BT/zipalign$EXE" -f -p 4 build/apk/base.apk build/apk/aligned.apk
[ -f build/debug.keystore ] || keytool -genkeypair -keystore build/debug.keystore -storepass android -keypass android -alias debug -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=debug" >/dev/null
"$BT/apksigner$BAT" sign --ks build/debug.keystore --ks-pass pass:android --out build/detecttest.apk build/apk/aligned.apk
echo "built android/spikes/android-detect/build/detecttest.apk"
if [ "${1:-}" = "--install" ]; then adb install -r build/detecttest.apk; fi
