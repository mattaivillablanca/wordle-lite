#!/usr/bin/env bash
# Build Wordle Lite: aapt2 + javac + d8 + zipalign + apksigner. No Gradle, no AndroidX.
#
# Works two ways:
#   local — uses the toolchain/ directory created by toolchain/setup.sh
#   CI    — honours JAVA_HOME and ANDROID_HOME/ANDROID_SDK_ROOT from the runner
set -eu

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP="$ROOT/app"
TC="$ROOT/toolchain"
OUT="$ROOT/build"

# ---- toolchain resolution -------------------------------------------------
if [ -z "${JAVA_HOME:-}" ] || [ ! -x "$JAVA_HOME/bin/javac" ]; then
  export JAVA_HOME="$TC/jdk17"
fi
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$TC/sdk}}"

[ -x "$JAVA_HOME/bin/javac" ] || { echo "no JDK at $JAVA_HOME — run toolchain/setup.sh" >&2; exit 1; }
[ -d "$SDK" ]                  || { echo "no Android SDK at $SDK — run toolchain/setup.sh" >&2; exit 1; }

# Pin to the versions this project targets so local and CI builds are identical.
# Fall back to the newest installed only if the pinned one is missing.
BT="$SDK/build-tools/35.0.0"
[ -x "$BT/aapt2" ] || BT="$(ls -d "$SDK"/build-tools/*/ 2>/dev/null | sort -V | tail -1 || true)"
BT="${BT%/}"
AJAR="$SDK/platforms/android-35/android.jar"
[ -f "$AJAR" ] || AJAR="$(ls "$SDK"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -1 || true)"
[ -n "$BT" ] && [ -n "$AJAR" ] || { echo "missing build-tools or platform in $SDK" >&2; exit 1; }

export PATH="$JAVA_HOME/bin:$PATH"
VERSION_CODE="${VERSION_CODE:-5}"
VERSION_NAME="${VERSION_NAME:-1.4}"

rm -rf "$OUT"
mkdir -p "$OUT/flat" "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "==> 1/6 compiling resources"
"$BT/aapt2" compile --dir "$APP/res" -o "$OUT/flat/res.zip"

echo "==> 2/6 linking resources (AAPT2 link)"
"$BT/aapt2" link \
  -o "$OUT/base.apk" \
  -I "$AJAR" \
  --manifest "$APP/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --min-sdk-version 26 \
  --target-sdk-version 35 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  -A "$APP/assets" \
  "$OUT/flat/res.zip"

echo "==> 3/6 compiling java"
javac -source 8 -target 8 -bootclasspath "$AJAR" -encoding UTF-8 -nowarn \
  -d "$OUT/classes" \
  $(find "$APP/src" "$OUT/gen" -name '*.java')

echo "==> 4/6 dexing (d8)"
"$JAVA_HOME/bin/java" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
  --lib "$AJAR" --min-api 26 \
  --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

echo "==> 5/6 packaging + zipalign"
( cd "$OUT/dex" && zip -q -X "$OUT/base.apk" classes.dex )
"$BT/zipalign" -f -p 4 "$OUT/base.apk" "$OUT/aligned.apk"

echo "==> 6/6 signing"
mkdir -p "$ROOT/dist"
# A throwaway key is generated when none exists, so CI can produce a working
# artifact. Sign releases locally with the real keystore.jks (gitignored) so the
# APK can upgrade an installed copy.
if [ ! -f "$ROOT/keystore.jks" ]; then
  echo "    no keystore.jks — generating a throwaway one"
  keytool -genkeypair -keystore "$ROOT/keystore.jks" -alias wordlelite \
    -keyalg RSA -keysize 2048 -validity 10950 \
    -storepass wordlelite -keypass wordlelite \
    -dname "CN=Wordle Lite, OU=Personal, O=Personal, C=US" >/dev/null
fi
"$BT/apksigner" sign --ks "$ROOT/keystore.jks" \
  --ks-pass pass:wordlelite --key-pass pass:wordlelite \
  --out "$ROOT/dist/wordle-lite.apk" "$OUT/aligned.apk"

echo "==> verifying"
"$BT/apksigner" verify --print-certs "$ROOT/dist/wordle-lite.apk" | head -4
"$BT/aapt2" dump badging "$ROOT/dist/wordle-lite.apk" | head -2
ls -lh "$ROOT/dist/wordle-lite.apk"
echo "BUILD OK"
