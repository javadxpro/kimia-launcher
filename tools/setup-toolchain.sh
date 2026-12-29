#!/usr/bin/env bash
# KIMIA Launcher — offline toolchain bootstrap (v2).
#
# This sandbox has heavily restricted egress (only github.com / api.github.com /
# codeload.github.com / registry.npmjs.org / pypi.org / files.pythonhosted.org
# are reachable), so the normal toolchain sources (dl.google.com, maven.google.com,
# services.gradle.org, repo.maven.apache.org) are NOT reachable. This script
# instead fetches the exact binaries needed to compile the APK from public
# GitHub repositories and PyPI, then builds the compiler-compatibility stub jars
# from source that lives IN THIS REPO (tools/kotlinc-patch, tools/trove-src).
#
# Artifacts fetched (all verified by size; the stdlib additionally by sha1):
#   JDK (Temurin 25 runtime) ........ jdk4py wheel on PyPI
#   aapt2 (x86_64) .................. voidnullvalue/Icsee-android
#   d8.jar / apksigner.jar .......... kansas1295/optapp (build-tools 34.0.4)
#   android.jar (API 33) ............ kansas1295/optapp
#   kotlin-compiler-2.0.0.jar ....... Cosmic-Ide/kotlinc-android (donor only)
#   kotlin-compiler-embeddable 1.7.20-Beta .. RivanParmar/androlabs (blob 718be615...)
#   stdlib/reflect 1.6.21 / 1.8.10 / 2.0.0, guava, annotations .. 2ne1ugly/fetchlibs{,2}
#   nb-javac (javac for JDK25) ...... PranavPurwar/kotlinc-android
#
# Stub jars built from repo sources (deterministic, no network):
#   kotlin-compiler-desktop-stubs.jar — cli.jvm.config classes, JDOMUtil /
#       DescriptorLoadingContext desktop patches, androidx annotation stubs,
#       PathUtil/KotlinPaths/ServiceLoaderLite, resources (JavaPsiBundle,
#       kotlinManifest, BuiltInsLoader service, compiler.version)
#   trove4j-1.0.20200330.jar — patched gnu.trove (IDENTITY, de-finalized,
#       public instance fields)
#   kotlinc-launcher.jar — exits the JVM properly on modern JDKs
#
# NOTE: KIMIA Launcher is intentionally a zero-dependency app (pure android.* +
# kotlin-stdlib only, no androidx/material). See docs/ARCHITECTURE.md.
# On a normal machine use Android Gradle Plugin instead (see BUILD.md).
set -euo pipefail

ROOT="${KIMIA_TOOLCHAIN_ROOT:-/home/user/android-toolchain}"
KIMIA_REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAVAC_CP=""  # filled after nb-javac download

mkdir -p "$ROOT/bin" "$ROOT/jars" "$ROOT/embeddable" "$ROOT/build" "$ROOT/aapt2-alt"

log() { echo "  [setup] $*"; }

fetch_blob() { # <repo> <git-blob-sha> <out> [chmod+]  (size-verified via blob API)
  local repo="$1" sha="$2" out="$3" mode="${4:-}"
  if [ -s "$out" ]; then
    log "[cached] $(basename "$out")"; return 0
  fi
  local size
  size=$(gh api "repos/$repo/git/blobs/$sha" --jq '.size')
  log "[fetch ] $repo blob $sha -> $(basename "$out") ($size bytes)"
  gh api "repos/$repo/git/blobs/$sha" --jq '.content' | base64 -d > "$out"
  local actual; actual=$(stat -c%s "$out")
  [ "$actual" = "$size" ] || { echo "FATAL: size mismatch for $out ($actual != $size)"; exit 1; }
  [ -n "$mode" ] && chmod +x "$out" || true
}

fetch_contents() { # <repo> <path> <out>  — returns non-zero on failure (caller may skip)
  local repo="$1" path="$2" out="$3"
  if [ -s "$out" ]; then log "[cached] $(basename "$out")"; return 0; fi
  local size sha
  if ! size=$(gh api "repos/$repo/contents/$path" --jq '.size') ; then
    echo "  [fetch ] FAILED metadata: $repo/$path" >&2; return 1
  fi
  if ! sha=$(gh api "repos/$repo/contents/$path" --jq '.sha'); then
    echo "  [fetch ] FAILED metadata: $repo/$path" >&2; return 1
  fi
  log "[fetch ] $repo/$path ($size bytes)"
  local attempt actual
  for attempt in 1 2 3; do
    if gh api "repos/$repo/git/blobs/$sha" --jq '.content' | base64 -d > "$out"; then
      actual=$(stat -c%s "$out")
      if [ "$actual" = "$size" ]; then return 0; fi
      echo "  [fetch ] size mismatch ($actual != $size), retry $attempt" >&2
    else
      echo "  [fetch ] download failed (attempt $attempt)" >&2
    fi
    rm -f "$out"
    sleep 2
  done
  echo "  [fetch ] FAILED after retries: $repo/$path" >&2
  return 1
}

echo "== KIMIA Launcher toolchain setup (v2) =="

echo "-- JVM (jdk4py / Temurin 25) --"
if [ ! -x "$ROOT/jdk/bin/java" ]; then
  mkdir -p "$ROOT/_tmp"
  python3 -m pip download jdk4py==25.0.5.1 --no-deps -d "$ROOT/_tmp" -q
  unzip -oq "$ROOT/_tmp"/jdk4py-*.whl -d "$ROOT/_tmp/jdk4py"
  rm -rf "$ROOT/jdk"
  mv "$ROOT/_tmp/jdk4py/jdk4py/java-runtime" "$ROOT/jdk"
  rm -rf "$ROOT/_tmp"
fi
"$ROOT/jdk/bin/java" -version 2>&1 | sed 's/^/  /'

echo "-- Android build tools + platform --"
# aapt2: x86_64 build from Icsee-android (the kansas1295 one is an ARM ELF).
fetch_blob voidnullvalue/Icsee-android 15975fabd5c1058a42f421efefa0cf8274df8178 "$ROOT/aapt2-alt/aapt2-x86_64" chmod+
# d8 + apksigner from optapp build-tools 34.0.4.
fetch_contents kansas1295/optapp "build-tools/34.0.4/lib/d8.jar"          "$ROOT/jars/d8.jar"
fetch_contents kansas1295/optapp "build-tools/34.0.4/lib/apksigner.jar"  "$ROOT/jars/apksigner.jar"
fetch_contents kansas1295/optapp "platforms/android-33/android.jar"      "$ROOT/jars/android-33.jar"

echo "-- Kotlin compiler + libraries --"
# Donor jar (kotlinManifest.properties template) — OPTIONAL: not needed for the
# build (the manifest template is frozen in tools/kotlinc-patch/resources).
if ! fetch_contents Cosmic-Ide/kotlinc-android "kotlinc/libs/kotlin-compiler-2.0.0.jar" "$ROOT/jars/kotlin-compiler-2.0.0.jar"; then
  log "[warn  ] optional donor jar fetch failed — skipping (not required)"
  rm -f "$ROOT/jars/kotlin-compiler-2.0.0.jar"
fi
# The working compiler: Android-oriented embeddable 1.7.20-Beta from androlabs.
fetch_blob RivanParmar/androlabs 718be61535e9d8b9050b856e59095b638a4cacd5 \
  "$ROOT/embeddable/kotlin-compiler-embeddable-1.7.20-Beta.jar"

fetch_contents 2ne1ugly/fetchlibs2 "repository/org/jetbrains/kotlin/kotlin-stdlib/1.6.21/kotlin-stdlib-1.6.21.jar" "$ROOT/jars/kotlin-stdlib-1.6.21.jar"
fetch_contents 2ne1ugly/fetchlibs2 "repository/org/jetbrains/kotlin/kotlin-reflect/1.6.21/kotlin-reflect-1.6.21.jar" "$ROOT/jars/kotlin-reflect-1.6.21.jar"
fetch_contents 2ne1ugly/fetchlibs2 "repository/org/jetbrains/kotlin/kotlin-stdlib/1.8.10/kotlin-stdlib-1.8.10.jar" "$ROOT/jars/kotlin-stdlib-1.8.10.jar"
fetch_contents 2ne1ugly/fetchlibs2 "repository/org/jetbrains/kotlin/kotlin-reflect/1.8.10/kotlin-reflect-1.8.10.jar" "$ROOT/jars/kotlin-reflect-1.8.10.jar"
fetch_contents 2ne1ugly/fetchlibs  "repository/org/jetbrains/kotlin/kotlin-stdlib/2.0.0/kotlin-stdlib-2.0.0.jar"   "$ROOT/jars/kotlin-stdlib-2.0.0.jar"
fetch_contents 2ne1ugly/fetchlibs  "repository/com/google/guava/guava/31.1-android/guava-31.1-android.jar"          "$ROOT/jars/guava-31.1-android.jar"
fetch_contents 2ne1ugly/fetchlibs  "repository/org/jetbrains/annotations/13.0/annotations-13.0.jar"                 "$ROOT/jars/annotations-13.0.jar"
fetch_contents 2ne1ugly/fetchlibs  "repository/org/jetbrains/kotlin/kotlin-stdlib/2.0.0/kotlin-stdlib-2.0.0.jar.sha1" "$ROOT/jars/kotlin-stdlib-2.0.0.jar.sha1"
# sha1 verification of the 2.0.0 stdlib (known-good Maven Central checksum)
have_sha1=$(sha1sum "$ROOT/jars/kotlin-stdlib-2.0.0.jar" | cut -d' ' -f1)
want_sha1=$(tr -d '[:space:]' < "$ROOT/jars/kotlin-stdlib-2.0.0.jar.sha1")
if [ "$have_sha1" != "$want_sha1" ]; then
  echo "FATAL: kotlin-stdlib-2.0.0 sha1 mismatch: $have_sha1 != $want_sha1"; exit 1
fi
log "[verify] kotlin-stdlib-2.0.0.jar sha1 OK"

fetch_contents PranavPurwar/kotlinc-android "app/libs/nb-javac-jdk-26+35-api.jar"  "$ROOT/jars/nb-javac-jdk-26+35-api.jar"
fetch_contents PranavPurwar/kotlinc-android "app/libs/nb-javac-jdk-26+35-impl.jar" "$ROOT/jars/nb-javac-jdk-26+35-impl.jar"
JAVAC_CP="$ROOT/jars/nb-javac-jdk-26+35-api.jar:$ROOT/jars/nb-javac-jdk-26+35-impl.jar"

echo "-- building trove4j-1.0.20200330.jar from tools/trove-src --"
rm -rf "$ROOT/build/trove-out" && mkdir -p "$ROOT/build/trove-out"
find "$KIMIA_REPO/tools/trove-src/src" -name '*.java' > "$ROOT/build/trove-srcs.txt"
xargs "$ROOT/jdk/bin/java" --enable-native-access=ALL-UNNAMED -cp "$JAVAC_CP" \
  com.sun.tools.javac.Main -source 8 -target 8 -nowarn -d "$ROOT/build/trove-out" \
  < "$ROOT/build/trove-srcs.txt"
python3 "$KIMIA_REPO/tools/package-jar.py" "$ROOT/jars/trove4j-1.0.20200330.jar" "$ROOT/build/trove-out"
log "trove jar: $(find "$ROOT/build/trove-out" -name '*.class' | wc -l) classes"

echo "-- building kotlin-compiler-desktop-stubs.jar --"
rm -rf "$ROOT/build/kpatch-out" && mkdir -p "$ROOT/build/kpatch-out"
KPATCH_CP="$ROOT/embeddable/kotlin-compiler-embeddable-1.7.20-Beta.jar:$ROOT/build/trove-out:$ROOT/jars/annotations-13.0.jar:$ROOT/jars/kotlin-stdlib-1.8.10.jar"
find "$KIMIA_REPO/tools/kotlinc-patch/src" \
     "$KIMIA_REPO/tools/kotlinc-patch/androidx-stubs" \
     "$KIMIA_REPO/tools/kotlinc-patch/stubs" \
     "$KIMIA_REPO/tools/kotlinc-patch/stubs-config" -name '*.java' > "$ROOT/build/kpatch-srcs.txt"
xargs "$ROOT/jdk/bin/java" --enable-native-access=ALL-UNNAMED \
  -cp "$KPATCH_CP:$JAVAC_CP" \
  com.sun.tools.javac.Main -source 8 -target 8 -nowarn -d "$ROOT/build/kpatch-out" \
  < "$ROOT/build/kpatch-srcs.txt"
python3 "$KIMIA_REPO/tools/package-jar.py" "$ROOT/jars/kotlin-compiler-desktop-stubs.jar" \
  "$ROOT/build/kpatch-out" "$KIMIA_REPO/tools/kotlinc-patch/resources"
log "desktop-stubs jar: $(find "$ROOT/build/kpatch-out" -name '*.class' | wc -l) classes + resources"

echo "-- building kotlinc-launcher.jar --"
rm -rf "$ROOT/build/launcher-out" && mkdir -p "$ROOT/build/launcher-out"
"$ROOT/jdk/bin/java" --enable-native-access=ALL-UNNAMED \
  -cp "$ROOT/embeddable/kotlin-compiler-embeddable-1.7.20-Beta.jar:$ROOT/jars/kotlin-compiler-desktop-stubs.jar:$ROOT/jars/kotlin-stdlib-1.8.10.jar:$JAVAC_CP" \
  com.sun.tools.javac.Main -source 8 -target 8 -nowarn \
  -d "$ROOT/build/launcher-out" "$KIMIA_REPO/tools/kotlinc-launcher/KotlincLauncher.java"
python3 "$KIMIA_REPO/tools/package-jar.py" "$ROOT/jars/kotlinc-launcher.jar" "$ROOT/build/launcher-out"

echo "-- stub coverage scan (informational) --"
python3 "$KIMIA_REPO/tools/scan-stub-refs.py" "$ROOT/embeddable/kotlin-compiler-embeddable-1.7.20-Beta.jar" \
  > "$ROOT/build/stub-refs.txt" 2>&1 || true

echo "-- verify tools --"
"$ROOT/aapt2-alt/aapt2-x86_64" version 2>&1 | sed 's/^/  aapt2: /'
"$ROOT/jdk/bin/java" -cp "$ROOT/jars/d8.jar" com.android.tools.r8.D8 --version 2>&1 | grep -v WARNING | sed 's/^/  /'
"$ROOT/jdk/bin/java" -jar "$ROOT/jars/apksigner.jar" version 2>&1 | sed 's/^/  apksigner: /'

echo "-- kotlinc smoke test --"
SMOKE="$ROOT/build/smoke"
rm -rf "$SMOKE" && mkdir -p "$SMOKE/out"
printf 'fun main() {\n    val items = listOf(1, 2, 3).map { it * 2 }\n    println("hello kotlin " + items.joinToString())\n}\n' > "$SMOKE/hello.kt"
KOTLIN_CP="$ROOT/embeddable/kotlin-compiler-embeddable-1.7.20-Beta.jar:$ROOT/jars/kotlin-compiler-desktop-stubs.jar:$ROOT/jars/trove4j-1.0.20200330.jar:$ROOT/jars/annotations-13.0.jar:$ROOT/jars/kotlin-stdlib-1.8.10.jar:$ROOT/jars/kotlin-reflect-1.8.10.jar:$ROOT/jars/kotlinc-launcher.jar"
"$ROOT/jdk/bin/java" --enable-native-access=ALL-UNNAMED -Xmx2g -cp "$KOTLIN_CP" KotlincLauncher \
  -no-stdlib -no-jdk -cp "$ROOT/jars/android-33.jar:$ROOT/jars/kotlin-stdlib-1.8.10.jar" -d "$SMOKE/out" "$SMOKE/hello.kt" 2>&1 \
  | grep -vE "^WARNING|^$" | sed 's/^/  /' || true
[ -f "$SMOKE/out/HelloKt.class" ] || { echo "FATAL: smoke test did not produce HelloKt.class"; exit 1; }
"$ROOT/jdk/bin/java" -cp "$SMOKE/out:$ROOT/jars/kotlin-stdlib-1.8.10.jar" HelloKt
log "kotlinc smoke test PASSED"

echo "== toolchain ready at $ROOT =="
