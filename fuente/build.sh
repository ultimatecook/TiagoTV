#!/usr/bin/env bash
# Builds TiagoTV-Inicio.apk without Gradle: aapt2 -> javac (against Android 6) -> d8 -> zipalign -> apksigner.
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$(cd .. && pwd)/android-sdk}"
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-23/android.jar"

rm -rf out && mkdir -p out/gen out/classes out/dex
"$BT/aapt2" compile --dir res -o out/res.zip
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml -A assets --java out/gen -o out/base.apk out/res.zip \
    --min-sdk-version 23 --target-sdk-version 23 --version-code 2 --version-name 1.1
# Compiling against the Android 6 jar means any newer API fails here, not on the projector.
javac -nowarn -Xlint:-options -source 8 -target 8 -encoding UTF-8 -bootclasspath "$JAR" -classpath "$BT/core-lambda-stubs.jar" \
    -d out/classes $(find src out/gen -name '*.java')
"$BT/d8" --release --min-api 23 --lib "$JAR" --output out/dex $(find out/classes -name '*.class')
cp out/base.apk out/unsigned.apk
(cd out/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 out/unsigned.apk out/aligned.apk
if [ ! -f inicio-lite.keystore ]; then
    keytool -genkeypair -keystore inicio-lite.keystore -alias inicio -storepass inicio-lite -keypass inicio-lite \
        -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Inicio Lite" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks inicio-lite.keystore --ks-key-alias inicio --ks-pass pass:inicio-lite \
    --out TiagoTV-Inicio.apk out/aligned.apk
"$BT/apksigner" verify --min-sdk-version 23 TiagoTV-Inicio.apk
echo "Built TiagoTV-Inicio.apk ($(du -k TiagoTV-Inicio.apk | cut -f1) KB)"
