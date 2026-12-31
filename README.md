# KIMIA Launcher

A production-oriented Android home launcher: **transparent wallpaper-backed UI**, real widgets,
folders, app drawer with search/categories, gestures, full customization — built entirely with
framework `android.*` Views + Kotlin, **zero external dependencies** (no androidx, no Compose).

Built for the **Poco X3 Pro / Android 13+**, but runs on any Android 8.0+ device (minSdk 26).
Root is **not** required. The app itself is fully offline: no internet permission, all state local.

```
status: source complete · pipeline builds · APKs signed & verified · 14/14 JVM tests passing
```

[![Build APK](https://github.com/javadxpro/kimia-launcher/actions/workflows/build-apk.yml/badge.svg)](https://github.com/javadxpro/kimia-launcher/actions/workflows/build-apk.yml)
[![Download APK](https://img.shields.io/badge/%D8%AF%D8%A7%D9%86%D9%84%D9%88%D8%AF-APK%20%D8%A2%D8%AE%D8%B1%DB%8C%D9%86-2EA043?style=for-the-badge&logo=android)](https://github.com/javadxpro/kimia-launcher/releases/download/v1.5/app-release.apk)

CI: هر push یا اجرای دستی (workflow_dispatch) هر دو APK را با Gradle/AGP روی GitHub Actions می‌سازد، امضا را با apksigner تأیید می‌کند و APKها را به‌عنوان artifact آپلود می‌کند (تب **Actions** ← آخرین run ← Artifacts). APKهای امضاشده همیشه از لینک ثابت زیر قابل دانلودند:

**📥 لینک ثابت APK (هر push خودش را به‌روز می‌کند):**
```
https://github.com/javadxpro/kimia-launcher/releases/download/v1.5/app-release.apk
```

| Deliverable | Path |
|---|---|
| Debug APK (signed) | `build-apk/kimia-debug.apk` |
| Release APK (signed) | `build-apk/kimia-release.apk` |
| App source | `app/src/com/kimia/launcher/` |
| Build pipeline (no Gradle needed) | `tools/build-apk.sh` |
| Offline toolchain bootstrap | `tools/setup-toolchain.sh` |
| JVM logic tests | `tools/run-tests.sh` · `app/src-test/` |
| Architecture report | `docs/ARCHITECTURE.md` |
| Build & install guide | `docs/BUILDING.md` |
| Test report | `docs/TESTS.md` |
| Performance notes | `docs/PERFORMANCE.md` |
| Known limitations | `docs/LIMITATIONS.md` |

## Feature map

- **Home screen** — swipeable pages, configurable grid (3×3 … 8×9), icons, folders
  (drag one icon onto another), real `AppWidgetHost` widgets, TextClock, long-press
  workspace menu (widgets / wallpaper / settings), drag & drop with hover-highlighted
  cells, folders, nearest-free placement, cross-page moves, persisted layout.
- **Transparent wallpaper UI** — the window background *is* the live system wallpaper
  (`android:windowShowWallpaper`). Panels are glassmorphism: blur (RenderEffect on
  API 31+, downscaled-snapshot approximation below), configurable opacity, wallpaper
  change detection via `WallpaperManager.OnColorsChangedListener`, automatic accent
  color extracted from `WallpaperColors`.
- **App drawer** — swipe-up, search (case-insensitive label/package), A–Z sections with
  locale-aware collation (Persian friendly), recents row (internally tracked launches),
  category chips (games/social/…), hide/unhide, long-press: app info, hide, deep shortcuts.
- **Design system** — accent palette + wallpaper-derived accent, light/dark/follow-system,
  icon shapes (default/circle/squircle), label size, spring-physics animations with an
  intensity setting, haptic feedback, native RTL (`values-fa` strings, RTL-aware layouts).
- **Android integration** — `HOME`/`DEFAULT` intent (selectable as default launcher),
  deep shortcuts via `LauncherApps`, notification badges via a real
  `NotificationListenerService` (user-granted), `AppWidgetHost` widgets, high-refresh-rate
  selection, edge-to-edge + cutout handling.
- **Settings** — grid, icon size, labels, clock, label text size, icon shape, blur +
  intensity, panel opacity, motion intensity, accent picker, dark mode, gesture mapping
  (swipe-up / double-tap: drawer, notifications, settings, search, none), drawer columns +
  ordering, folder style, backup & restore (system document picker, validated atomically),
  layout reset. **Everything persists** (versioned JSON in SharedPreferences).
- **Reliability** — crash handler writes `files/diagnostics/last_crash.txt`; corrupted
  workspace or backup data never crashes startup (validated + reset with defaults);
  versioned schema with safe migration.

## Quick start (this sandbox)

```bash
tools/setup-toolchain.sh   # fetch + build the offline toolchain (~2 min cold, seconds warm)
tools/build-apk.sh debug   # ~30 s: aapt2 → kotlinc → d8 → zipalign → apksigner
tools/run-tests.sh         # 14 JVM logic tests, prints PASS/FAIL
adb install build-apk/kimia-debug.apk
```

Then: press Home → choose **KIMIA Launcher** (checkbox “Always”).

## Verification snapshot (executed in this session)

- `kotlinc` smoke test: `hello.kt` → `HelloKt.class` → runs (exit 0)
- APK pipeline: aapt2 link OK, dex built (app + kotlin-stdlib, 2.1 MB), `resources.arsc`
  stored + 4-byte aligned (Android 11+ requirement), **apksigner verify exit 0** (v1+v2)
- JVM tests: **passed=14 failed=0**
- Build time: ~30 s full pipeline, ~7 s kotlinc alone
- APK size: 660 KB (debug & release)

Details: `docs/TESTS.md`, `docs/PERFORMANCE.md`.
