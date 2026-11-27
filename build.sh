#!/bin/bash
# Doppelganger — manual Android build. No Gradle, no Maven, no network.
# Tools used (already on disk): aapt2, javac (JDK 17), d8, zipalign, apksigner.
set -e
cd "$(dirname "$0")"

SDK="$HOME/Android/sdk"
AAPT2="$SDK/build-tools/34.0.0/aapt2"
D8="$SDK/build-tools/34.0.0/d8"
ZIPALIGN="$SDK/build-tools/34.0.0/zipalign"
APKSIGNER="$SDK/build-tools/34.0.0/apksigner"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
JAVA_HOME="$HOME/workspace/doppelganger/tools/jdk-17.0.21.1+2"
export PATH="$JAVA_HOME/bin:$PATH"

for tool in "$AAPT2" "$D8" "$ZIPALIGN" "$APKSIGNER" "$ANDROID_JAR"; do
  [ -e "$tool" ] || { echo "MISSING: $tool"; exit 1; }
done

rm -rf build/gen build/obj build/dex
mkdir -p build/gen build/obj build/dex

echo "== 1. aapt2 compile =="
"$AAPT2" compile --dir res -o build/compiled.zip

echo "== 2. aapt2 link (generates R.java) =="
"$AAPT2" link -o build/app-unsigned.apk \
  --manifest AndroidManifest.xml \
  -I "$ANDROID_JAR" \
  --java build/gen \
  --auto-add-overlay \
  build/compiled.zip

echo "== 3. javac =="
find src build/gen -name "*.java" > build/sources.txt
javac -encoding UTF-8 -source 17 -target 17 -cp "$ANDROID_JAR" -d build/obj @build/sources.txt

echo "== 4. d8 (classes -> dex) =="
"$D8" --lib "$ANDROID_JAR" --output build/dex $(find build/obj -name "*.class")

echo "== 5. add dex to APK =="
cp build/app-unsigned.apk build/app.apk
cd build && zip -j app.apk dex/classes.dex && cd ..

echo "== 6. zipalign =="
"$ZIPALIGN" -f 4 build/app.apk build/app-aligned.apk

echo "== 7. sign =="
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -alias debug -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass android -keypass android \
    -dname "CN=Debug, OU=Debug, O=Debug, L=Debug, ST=Debug, C=US" -noprompt
fi
"$APKSIGNER" sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
  --out doppelganger-debug.apk build/app-aligned.apk

echo "== 8. verify =="
"$APKSIGNER" verify doppelganger-debug.apk
cp doppelganger-debug.apk "$HOME/workspace/doppelganger/doppelganger-debug.apk"
ls -lh doppelganger-debug.apk
"$AAPT2" dump badging doppelganger-debug.apk
echo "BUILD OK: doppelganger-debug.apk"
