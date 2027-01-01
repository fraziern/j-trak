#!/usr/bin/env bash
# Builds fpstest.apk (no Gradle: aapt2, javac, d8, apksigner from the Android SDK) and optionally installs it.
#   android/spikes/android-fps/build.sh [--install]
# Needs the Android SDK (build-tools, one platform) and a JDK; set ANDROID_HOME if the SDK is not in
# %LOCALAPPDATA%/Android/Sdk. The debug key is made once in build/debug.keystore (never committed).
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}"
BT="$(ls -d "$SDK"/build-tools/*/ | grep -v rc | sort -V | tail -1)"
JAR="$(ls -d "$SDK"/platforms/android-*/ | sort -V | tail -1)android.jar"
EXE=""; case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) EXE=".exe"; BAT=".bat";; *) BAT="";; esac
rm -rf build/gen build/classes build/apk; mkdir -p build/gen build/classes build/apk
"$BT/aapt2$EXE" link -o build/apk/base.apk -I "$JAR" --manifest AndroidManifest.xml --java build/gen
javac -d build/classes -classpath "$JAR" -source 8 -target 8 -Xlint:-options $(find src build/gen -name '*.java')
"$BT/d8$BAT" --lib "$JAR" --output build/apk $(find build/classes -name '*.class')
(cd build/apk && jar uf base.apk classes.dex)
"$BT/zipalign$EXE" -f 4 build/apk/base.apk build/apk/aligned.apk
[ -f build/debug.keystore ] || keytool -genkeypair -keystore build/debug.keystore -storepass android -keypass android -alias debug -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=debug" >/dev/null
"$BT/apksigner$BAT" sign --ks build/debug.keystore --ks-pass pass:android --out build/fpstest.apk build/apk/aligned.apk
echo "built android/spikes/android-fps/build/fpstest.apk"
if [ "${1:-}" = "--install" ]; then adb install -r build/fpstest.apk; fi
