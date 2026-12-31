#!/usr/bin/env bash
# KIMIA Launcher — full APK build pipeline (no Gradle/AGP, offline sandbox).
#
#   1. aapt2 compile + link   -> base APK (manifest, resources, arsc) + R.java
#   2. kotlinc (KotlincLauncher + embeddable compiler) -> .class files
#   3. d8                     -> classes.dex (+ classes2.dex for >64K refs)
#   4. tools/package-apk.py   -> merged, 4-byte-aligned APK (resources.arsc STORED)
#   5. apksigner              -> signed APK (v1+v2 schemes)
#
# Usage: tools/build-apk.sh [release]
set -euo pipefail

KIMIA_REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ROOT="${KIMIA_TOOLCHAIN_ROOT:-/home/user/android-toolchain}"
BUILD_TYPE="${1:-debug}"

AAPT2="$ROOT/aapt2-alt/aapt2-x86_64"
JAVA="$ROOT/jdk/bin/java"
STDLIB="$ROOT/jars/kotlin-stdlib-1.8.10.jar"
REFLECT="$ROOT/jars/kotlin-reflect-1.8.10.jar"
PLATFORM="$ROOT/jars/android-33.jar"

APP="$KIMIA_REPO/app"
BUILD="$KIMIA_REPO/build-apk"
# clean only this variant's intermediates; keep the other variant's APK
rm -rf "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$BUILD/res.zip" "$BUILD/base.apk" \
       "$BUILD/kimia-$BUILD_TYPE-unsigned.apk" "$BUILD/kimia-$BUILD_TYPE.apk"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"

echo "== KIMIA Launcher APK build ($BUILD_TYPE) =="

echo "-- 1. aapt2: compile resources --"
"$AAPT2" compile --dir "$APP/res" -o "$BUILD/res.zip"

echo "-- 1b. aapt2: link --"
"$AAPT2" link \
  -o "$BUILD/base.apk" \
  -I "$PLATFORM" \
  --manifest "$APP/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  --min-sdk-version 26 \
  --target-sdk-version 33 \
  --version-code 6 \
  --version-name "1.5" \
  --auto-add-overlay \
  "$BUILD/res.zip"

echo "-- 2. kotlinc: compile Kotlin sources --"
KOTLIN_CP="$ROOT/embeddable/kotlin-compiler-embeddable-1.7.20-Beta.jar:$ROOT/jars/kotlin-compiler-desktop-stubs.jar:$ROOT/jars/trove4j-1.0.20200330.jar:$ROOT/jars/annotations-13.0.jar:$ROOT/jars/kotlin-stdlib-1.8.10.jar:$ROOT/jars/kotlin-reflect-1.8.10.jar:$ROOT/jars/kotlinc-launcher.jar"

APP_CP="$PLATFORM:$STDLIB:$BUILD/gen"

# Collect R.java + Kotlin sources; compile in two javac-free passes:
# R.java with javac (nb-javac), Kotlin with kotlinc against the R classes.
find "$BUILD/gen" -name '*.java' > "$BUILD/rjava.txt"
if [ -s "$BUILD/rjava.txt" ]; then
  "$JAVA" --enable-native-access=ALL-UNNAMED \
    -cp "$ROOT/jars/nb-javac-jdk-26+35-api.jar:$ROOT/jars/nb-javac-jdk-26+35-impl.jar:$PLATFORM" \
    com.sun.tools.javac.Main -source 8 -target 8 -nowarn -d "$BUILD/classes" \
    $(cat "$BUILD/rjava.txt" | tr '\n' ' ')
fi

mapfile -t KT_SOURCES < <(find "$APP/src" -name '*.kt' | sort)
"$JAVA" --enable-native-access=ALL-UNNAMED -Xmx3g -cp "$KOTLIN_CP" KotlincLauncher \
  -no-stdlib -no-jdk -jvm-target 1.8 \
  -cp "$APP_CP:$BUILD/classes" \
  -d "$BUILD/classes" \
  "${KT_SOURCES[@]}"

echo "-- 3. d8: dex --"
find "$BUILD/classes" -name '*.class' > "$BUILD/classlist.txt"
# dex app classes + kotlin stdlib in one invocation (d8 merges automatically)
"$JAVA" --enable-native-access=ALL-UNNAMED -Xmx3g \
  -cp "$ROOT/jars/d8.jar" com.android.tools.r8.D8 \
  --release --min-api 26 --lib "$PLATFORM" \
  --output "$BUILD/dex" \
  "$STDLIB" \
  $(find "$BUILD/classes" -name '*.class' | tr '\n' ' ') 2>&1 | grep -v "^WARNING" || true

DEX_ARGS=()
for d in "$BUILD"/dex/*.dex; do
  DEX_ARGS+=("$d=$(basename "$d")")
done

echo "-- 4. package + align --"
python3 "$KIMIA_REPO/tools/package-apk.py" \
  "$BUILD/base.apk" "$BUILD/kimia-$BUILD_TYPE-unsigned.apk" \
  "${DEX_ARGS[@]}"

echo "-- 5. apksigner --"
"$JAVA" -jar "$ROOT/jars/apksigner.jar" sign \
  --ks "$KIMIA_REPO/tools/keystore/debug.keystore" \
  --ks-pass pass:android --ks-key-alias kimia --key-pass pass:android \
  --out "$BUILD/kimia-$BUILD_TYPE.apk" \
  "$BUILD/kimia-$BUILD_TYPE-unsigned.apk"

"$JAVA" -jar "$ROOT/jars/apksigner.jar" verify --print-certs "$BUILD/kimia-$BUILD_TYPE.apk" 2>&1 | grep -vE "^WARNING" | head -6

echo "== built: $BUILD/kimia-$BUILD_TYPE.apk =="
ls -la "$BUILD/kimia-$BUILD_TYPE.apk"
