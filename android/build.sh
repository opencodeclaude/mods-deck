#!/bin/bash
# Build the deck APK without Gradle: aapt2 -> javac -> d8 -> zip -> zipalign -> apksigner
set -e
cd "$(dirname "$0")"

SDK="$HOME/android-sdk"
BT="$(ls -d $SDK/build-tools/* | sort -V | tail -1)"
PLATFORM="$(ls -d $SDK/platforms/android-* | sort -V | tail -1)"
AJAR="$PLATFORM/android.jar"
OUT=build
rm -rf $OUT
mkdir -p $OUT/classes $OUT/dex

echo "== aapt2 compile res"
"$BT/aapt2" compile --dir res -o $OUT/res.zip

echo "== aapt2 link ($PLATFORM)"
"$BT/aapt2" link \
  -I "$AJAR" \
  --manifest AndroidManifest.xml \
  -A assets \
  --min-sdk-version 24 --target-sdk-version 34 \
  --version-code 4 --version-name 1.3 \
  $OUT/res.zip -o $OUT/base.apk

echo "== javac"
javac -source 11 -target 11 -classpath "$AJAR" \
  -d $OUT/classes $(find src -name '*.java')

echo "== d8"
"$BT/d8" --min-api 24 --lib "$AJAR" --output $OUT/dex $(find $OUT/classes -name '*.class')

echo "== package"
cd $OUT
cp base.apk unsigned.apk
zip -q -j unsigned.apk dex/classes.dex
cd ..

echo "== zipalign"
"$BT/zipalign" -f -p 4 $OUT/unsigned.apk $OUT/aligned.apk

echo "== sign"
KS="${MODSDECK_KEYSTORE:-$HOME/.android/mods-deck.jks}"
KSP="${MODSDECK_KS_PASS:-}"
KYP="${MODSDECK_KEY_PASS:-}"
if [ ! -f "$KS" ]; then
  mkdir -p "$HOME/.android"
  : "${KSP:?set MODSDECK_KS_PASS to a strong keystore password}"
  : "${KYP:=$KSP}"
  keytool -genkeypair -keystore "$KS" -alias modsdeck -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass "$KSP" -keypass "$KYP" \
    -dname "CN=mods-deck, O=mods-deck, C=CA" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass env:MODSDECK_KS_PASS --key-pass env:MODSDECK_KEY_PASS \
  --out build/mods-deck.apk $OUT/aligned.apk

echo "== verify"
"$BT/apksigner" verify --print-certs build/mods-deck.apk | head -4
"$BT/aapt2" dump badging build/mods-deck.apk | head -5
ls -lh build/mods-deck.apk
