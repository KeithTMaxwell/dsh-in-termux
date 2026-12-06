#!/bin/bash
# A small, dependency-free Java Android app; Android SDK tools do the packaging.
set -euo pipefail
project=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
: "${JAVA_HOME:?Set JAVA_HOME to a JDK 17 or newer installation}"
: "${ANDROID_JAR:?Set ANDROID_JAR to SDK platforms/android-36/android.jar}"
: "${ANDROID_BUILD_TOOLS:?Set ANDROID_BUILD_TOOLS to SDK build-tools/36.0.0}"
export PATH="$JAVA_HOME/bin:$PATH"
mkdir -p "$project/build" "$project/signing"
build=$(mktemp -d "$project/build/run.XXXXXX")
mkdir "$build/classes" "$build/dex"
src="$project/app/src/main"
"$ANDROID_BUILD_TOOLS/aapt2" compile --dir "$src/res" -o "$build/resources.zip"
"$ANDROID_BUILD_TOOLS/aapt2" link -o "$build/unsigned.apk" \
    --manifest "$src/AndroidManifest.xml" -I "$ANDROID_JAR" "$build/resources.zip"
find "$src/java" -name '*.java' -print > "$build/sources.txt"
javac --release 17 -encoding UTF-8 -classpath "$ANDROID_JAR" -d "$build/classes" @"$build/sources.txt"
jar --create --file "$build/classes.jar" -C "$build/classes" .
"$ANDROID_BUILD_TOOLS/d8" --min-api 26 --lib "$ANDROID_JAR" \
    --output "$build/dex" "$build/classes.jar"
jar --update --file "$build/unsigned.apk" -C "$build/dex" classes.dex
"$ANDROID_BUILD_TOOLS/zipalign" -f -p 4 "$build/unsigned.apk" "$build/aligned.apk"
key=${DSH_SIGNING_KEY:-"$project/signing/local-test.jks"}
if [[ ! -f "$key" ]]; then
    if [[ -n "${DSH_SIGNING_KEY:-}" ]]; then
        echo 'Requested signing key does not exist; refusing to create a replacement.' >&2
        exit 1
    fi
    keytool -genkeypair -keystore "$key" -storepass android -keypass android \
        -alias dsh-local -keyalg RSA -keysize 3072 -validity 10000 \
        -dname 'CN=DeepSeek Harness Local Test' -noprompt
    chmod 600 "$key"
fi
"$ANDROID_BUILD_TOOLS/apksigner" sign --ks "$key" --ks-key-alias dsh-local \
    --ks-pass pass:android --key-pass pass:android \
    --out "$project/build/DeepSeek-Harness.apk" "$build/aligned.apk"
"$ANDROID_BUILD_TOOLS/apksigner" verify --verbose "$project/build/DeepSeek-Harness.apk"
printf 'APK: %s\n' "$project/build/DeepSeek-Harness.apk"
