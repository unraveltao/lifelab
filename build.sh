#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_JAR:?Set ANDROID_JAR to Android API 35 android.jar}"
: "${BUILD_TOOLS:?Set BUILD_TOOLS to Android build-tools directory}"
: "${ECJ_JAR:?Set ECJ_JAR to Eclipse compiler jar}"
out="${1:-build/LifeLab-v0.2.0-android.apk}"
mkdir -p build/classes build/dex "$(dirname "$out")"
rm -rf build/classes build/dex
mkdir -p build/classes build/dex
"$BUILD_TOOLS/aapt2" compile --dir app/src/main/res -o build/res.zip
"$BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" --manifest app/src/main/AndroidManifest.xml -A app/src/main/assets -o build/base.apk build/res.zip
java -jar "$ECJ_JAR" -source 8 -target 8 -bootclasspath "$ANDROID_JAR:$BUILD_TOOLS/core-lambda-stubs.jar" -classpath "$ANDROID_JAR" -d build/classes $(find app/src/main/java -name '*.java')
"$BUILD_TOOLS/d8" --lib "$ANDROID_JAR" --min-api 26 --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -q ../base.apk classes.dex)
"$BUILD_TOOLS/zipalign" -p -f 4 build/base.apk build/aligned.apk
keydir="$(mktemp -d build/lifelab-sign.XXXXXX)"
trap 'rm -f -- "$keydir/test.p12"; rmdir -- "$keydir"' EXIT
keystore="$keydir/test.p12"
LIFELAB_TEST_KEY_PASSWORD="$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')"
export LIFELAB_TEST_KEY_PASSWORD
keytool -genkeypair -keystore "$keystore" -storetype PKCS12 -storepass:env LIFELAB_TEST_KEY_PASSWORD -alias lifelabtest -keyalg RSA -keysize 2048 -validity 3650 -dname 'CN=LifeLab Ephemeral Local Test'
"$BUILD_TOOLS/apksigner" sign --ks "$keystore" --ks-key-alias lifelabtest --ks-pass env:LIFELAB_TEST_KEY_PASSWORD --out "$out" build/aligned.apk
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs "$out"
"$BUILD_TOOLS/aapt2" dump badging "$out"
"$BUILD_TOOLS/aapt2" dump permissions "$out"
