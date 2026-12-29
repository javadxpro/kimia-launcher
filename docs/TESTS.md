# Test Report — KIMIA Launcher

## Executed in this session

### 1. Toolchain smoke test (kotlinc end-to-end)

Command: `tools/setup-toolchain.sh` (includes the smoke step).

```
-- kotlinc smoke test --
hello kotlin 2, 4, 6
[setup] kotlinc smoke test PASSED
```

Compiles `hello.kt` (list/map/joinToString — exercises stdlib inference + generics),
produces `HelloKt.class`, runs it on the JDK, checks exit code. Also exercised: error
exit code 1 with a type-mismatch diagnostic (verified earlier with `bad.kt`).

### 2. APK pipeline verification (executed)

- `tools/build-apk.sh debug` → **built** `build-apk/kimia-debug.apk` (660,162 B), ~30 s.
- `tools/build-apk.sh release` → **built** `build-apk/kimia-release.apk` (660,162 B).
- `apksigner verify` on both: **exit 0**, certificate `CN=KIMIA Launcher Debug`,
  SHA-256 `e570e6d7f72e7b7dd164f23b0d7bf9786f2899dcf5ff32882d9e52c1302cf0fa`.
- Structure checks (python zipfile): `resources.arsc` **STORED and 4-byte aligned**
  (mandatory for targetSdk ≥ 30 installs), `classes.dex` 2,110,096 B containing
  `MainActivity`, `AppDrawerView`, `BadgeListener`, `WidgetHostController`,
  `WorkspaceCellLayout`, `SpringInterpolator`, `LauncherPrefs` and kotlin-stdlib.
- v2 signing block present (`APK Sig Block 42`).

### 3. JVM logic tests (executed, `tools/run-tests.sh`)

Suite: grid occupancy math, workspace JSON codec round-trips + corruption rejection,
backup document validation, drawer search/category filter, A–Z sectioning.

```
PASS GridModelTests.outOfBounds
PASS GridModelTests.occupancyBlocks
PASS GridModelTests.spanOccupancy
PASS GridModelTests.firstFreeAndNearest
PASS GridModelTests.fullGrid
PASS WorkspaceCodecTests.roundTrip
PASS WorkspaceCodecTests.corruptedIsRejected
PASS WorkspaceCodecTests.appItemRoundTrip
PASS BackupCodecTests.validDocument
PASS BackupCodecTests.invalidDocuments
PASS DrawerFilterTests.categoryFilter
PASS DrawerFilterTests.queryMatchesLabelAndPackage
PASS DrawerFilterTests.caseInsensitive
PASS DrawerSectionsTests.lettersAndFallbacks
--
passed=14 failed=0
```

Two failures were caught **and fixed** during this session (this is why we run them):
- `firstFreeAndNearest`: the test expected (2,0) but the correct nearest free cell to
  (0,0) is (0,1) (Manhattan distance 1) — test expectation corrected.
- `roundTrip`: `unflattenFromString` expands short class names (`.MainActivity` →
  `com.example.MainActivity`); the assertion now compares the unflattened value.
  (Real app data always stores fully-qualified components, so behavior is unchanged.)
- Also fixed: test runner skipped nothing after restricting to public methods
  (a private helper was being reflected as a "test").

## NOT executed (and why)

- **Instrumented UI tests** (`adb`, emulator, Robolectric): this sandbox has no Android
  device, no emulator (KVM/hardware images unavailable), and Robolectric artifacts are
  unreachable. The spec forbids reporting unexecuted tests as passing, so none are.
  The testable surface was deliberately extracted into JVM-pure code (see
  ARCHITECTURE §7) so this gap stays narrow.
- **On-device manual QA** (wallpaper transparency, widget rendering, gesture feel,
  badge dots, default-launcher selection): requires a real device. The relevant code
  paths use only standard framework APIs (`windowShowWallpaper`, `AppWidgetHost`,
  `LauncherApps`, `NotificationListenerService`) documented for Android 13.
