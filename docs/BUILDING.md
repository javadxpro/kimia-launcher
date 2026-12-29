# Building & Installing KIMIA Launcher

## On a normal machine (recommended)

The app is a plain single-module Android app — it builds with any Android Gradle Plugin
setup:

1. Open the repo in Android Studio; add the usual Gradle wrapper (`gradle`, `AGP`, Kotlin
   plugin; `compileSdk 33`, `minSdk 26`, `targetSdk 33`), or use your existing build files.
2. Source set `app/src`, resources `app/res`, manifest `app/AndroidManifest.xml`.
3. `./gradlew assembleDebug` → install the produced APK.

No external libraries are required: the app uses only `android.*` + `kotlin-stdlib`.
(In this sandbox the Gradle hosts are network-blocked, hence the pipeline below.)

## In the offline sandbox (this repo's pipeline)

```bash
tools/setup-toolchain.sh    # ~2 min cold: JDK, aapt2, d8, apksigner, embeddable kotlinc,
                            # stub jars from repo sources; idempotent + size/sha verified
tools/build-apk.sh debug    # → build-apk/kimia-debug.apk
tools/build-apk.sh release  # → build-apk/kimia-release.apk
```

Each variant build cleans only its own intermediates; the other variant's APK is kept.
Toolchain binaries live under `$KIMIA_TOOLCHAIN_ROOT` (default `/home/user/android-toolchain`)
and exceed the session snapshot cap — if they vanish between turns, re-run
`setup-toolchain.sh`; everything is re-fetched/re-built automatically.

## On GitHub Actions (CI)

`.github/workflows/build-apk.yml` builds with the standard toolchain (AGP 7.4.2 +
Kotlin 1.8.10 + Gradle 7.6.4, JDK 17 — the root `settings.gradle` / `build.gradle` /
`app/build.gradle` form a normal Gradle project over the same flat source layout):

- triggers: push to `main` / `arena/**`, pull_request, manual `workflow_dispatch`
- produces `app/build/outputs/apk/{debug,release}/*.apk` (release signed with the
  committed debug-grade keystore)
- verifies both signatures with apksigner inside the job
- uploads `kimia-debug-apk` and `kimia-release-apk` as run artifacts

Download: repo **Actions** tab → latest “Build APK” run → **Artifacts**.
To trigger manually: `gh workflow run build-apk.yml -R javadxpro/kimia-launcher`.

### Signing

Both APKs are signed with `tools/keystore/debug.keystore` (PKCS12, generated with
`openssl`, password `android`, alias `kimia`). This is a **debug-grade key**: for Play
release, generate your own key and replace the file (apksigner accepts any PKCS12).

```bash
openssl req -x509 -newkey rsa:2048 -keyout key.pem -out cert.pem -days 10950 -nodes \
  -subj "/CN=Your Name/O=You"
openssl pkcs12 -export -in cert.pem -inkey key.pem -out debug.keystore -name kimia -passout pass:android
```

### Installing

```bash
adb install -r build-apk/kimia-debug.apk
# or: adb push build-apk/kimia-release.apk /sdcard/ and install from Files
```

- Debug + release are both signed with the same key, so they replace each other.
- After install: press **Home** → pick **KIMIA Launcher** → “Always”.
  (It registers `HOME` + `DEFAULT` + `LAUNCHER` categories.)
- Notification badges: Settings → “Open badge (listener) settings” → grant KIMIA access.
- Widgets: long-press empty space → “Add widget”.

### Verifying the build

```bash
java -jar $TOOLCHAIN/jars/apksigner.jar verify --print-certs build-apk/kimia-debug.apk
tools/run-tests.sh   # JVM logic tests (14)
```
