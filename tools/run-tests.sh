#!/usr/bin/env bash
# KIMIA Launcher — JVM logic tests.
#
# Compiles the pure (android-free) app sources + the test suite against a real
# org.json implementation (JSON-java, MIT) and a test-only ComponentName shim,
# then RUNS them on the host JDK and prints PASS/FAIL per test.
set -euo pipefail

KIMIA_REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ROOT="${KIMIA_TOOLCHAIN_ROOT:-/home/user/android-toolchain}"
OUT="$KIMIA_REPO/build-tests"
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/kotlin"

JAVA="$ROOT/jdk/bin/java"

echo "== KIMIA Launcher JVM tests =="

echo "-- 1. compile test classpath (org.json + ComponentName shim) --"
"$JAVA" --enable-native-access=ALL-UNNAMED \
  -cp "$ROOT/jars/nb-javac-jdk-26+35-api.jar:$ROOT/jars/nb-javac-jdk-26+35-impl.jar" \
  com.sun.tools.javac.Main -source 8 -target 8 -nowarn \
  -d "$OUT/classes" \
  $(find "$KIMIA_REPO/tools/test-deps/orgjson" -name '*.java') \
  $(find "$KIMIA_REPO/tools/test-shim" -name '*.java')

echo "-- 2. compile pure app sources + tests (kotlinc) --"
KOTLIN_CP="$ROOT/embeddable/kotlin-compiler-embeddable-1.7.20-Beta.jar:$ROOT/jars/kotlin-compiler-desktop-stubs.jar:$ROOT/jars/trove4j-1.0.20200330.jar:$ROOT/jars/annotations-13.0.jar:$ROOT/jars/kotlin-stdlib-1.8.10.jar:$ROOT/jars/kotlin-reflect-1.8.10.jar:$ROOT/jars/kotlinc-launcher.jar"
"$JAVA" --enable-native-access=ALL-UNNAMED -Xmx2g -cp "$KOTLIN_CP" KotlincLauncher \
  -no-stdlib \
  -cp "$OUT/classes:$ROOT/jars/android-33.jar:$ROOT/jars/kotlin-stdlib-1.8.10.jar" \
  -d "$OUT/kotlin" \
  "$KIMIA_REPO/app/src/com/kimia/launcher/data/Models.kt" \
  "$KIMIA_REPO/app/src/com/kimia/launcher/data/Pure.kt" \
  "$KIMIA_REPO/app/src-test/Tests.kt" 2>&1 | grep -vE "^WARNING|^$" || true

echo "-- 3. run tests --"
"$JAVA" --enable-native-access=ALL-UNNAMED \
  -cp "$OUT/classes:$OUT/kotlin:$ROOT/jars/kotlin-stdlib-1.8.10.jar" \
  com.kimia.launcher.test.TestsKt
