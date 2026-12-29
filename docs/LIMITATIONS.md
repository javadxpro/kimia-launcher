# Known Limitations — KIMIA Launcher

Honest accounting, per the delivery spec. "Not implemented" here means exactly that.

## Cannot be verified in this sandbox (no device/emulator)

- Runtime behavior on hardware: wallpaper transparency rendering, blur quality,
  gesture feel, widget rendering, default-launcher selection flow, badge dots,
  high-refresh-rate selection. All use standard framework APIs; compile-verified only.
- Instrumented UI tests (Espresso/UI Automator): no device, no emulator, Robolectric
  unreachable. Only JVM-pure logic is covered by executed tests (14/14).

## Functional limitations in v1.0

1. **Icon packs** (ADW/Nova format) are not parsed. This requires scanning installed
   icon-pack apps' resource tables — implemented at API level but not QA-able here, and
   no icon packs are installable in the sandbox. Provided instead: icon *shape* masks
   (default/circle/squircle). Adding real pack support is a contained follow-up in
   `AppRepository.IconCache`.
2. **Font packs / custom fonts**: label text size is configurable; custom typefaces
   (TTF loading from storage) are not — no local font files exist to test against.
3. **Widget resizing** after placement is not implemented (spanX/spanY fixed at insert
   time). Real launchers add resize handles on long-press of the widget.
4. **Screen lock gesture** requires Device Admin or Accessibility service consent flows;
   it currently reports "not configured" instead of locking.
5. **Work profile apps** are listed through the standard launcher query only;
   `LauncherApps.getMainActivityProfiles` multi-profile surfaces are not merged.
6. **Multi-window/landscape grid** uses the same grid spec for both orientations
   (configChanges keeps state; cells stretch).
7. **Drag from drawer to home** is not enabled (drawer long-press = menu). Home→home
   drag, cross-page moves, and folder creation by drag are fully supported.
8. **Wallpaper blur on API 26–30** uses a downscaled snapshot approximation rather than
   true Gaussian blur (RenderEffect exists only from API 31; the Poco X3 Pro on Android
   13 = API 33 gets the real path).
9. **Release signing** uses the committed debug-grade PKCS12 keystore; replace it for
   real distribution (see BUILDING.md).
10. **The wallpaper's own blur** (some live wallpapers) is honored as-is; per-wallpaper
    transparency settings are out of scope.

## Environmental (sandbox-specific)

- Gradle/AGP builds are impossible (blocked hosts); the repo ships its own pipeline
  (`tools/build-apk.sh`) that reproduces the required steps exactly.
- Toolchain binaries exceed the session snapshot cap and may vanish between turns;
  `tools/setup-toolchain.sh` rebuilds everything in ~2 minutes from repo-frozen sources.
- The compiler runs via `KotlincLauncher` (worker thread + `Runtime.halt`) to avoid the
  intellij runtime's non-daemon-thread exit hang on JDK 19+; this changes nothing about
  the produced bytecode.
