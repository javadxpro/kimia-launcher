# KIMIA Launcher — Architecture

## 1. Overview

KIMIA Launcher is a single-process Android application built **without Gradle/AGP** in an
offline sandbox. Its architecture is deliberately dependency-free:

```
┌──────────────────────────────────────────────────────────────┐
│ MainActivity (HOME activity, singleTask)                     │
│                                                              │
│  ┌────────────────────────────────────────────────────────┐  │
│  │ root FrameLayout                                       │  │
│  │  ┌──────────────────────────────────────────────────┐  │  │
│  │  │ HomePager (custom ViewGroup, Scroller-based)     │  │  │
│  │  │   └─ WorkspaceCellLayout per page (grid)         │  │  │
│  │  │       ├─ AppIconView (icon + label + badge dot)  │  │  │
│  │  │       ├─ Folder preview cells                    │  │  │
│  │  │       ├─ TextClock cell                          │  │  │
│  │  │       └─ AppWidgetHostView (real widgets)        │  │  │
│  │  └──────────────────────────────────────────────────┘  │  │
│  │  ┌──────────────────────────────────────────────────┐  │  │
│  │  │ AppDrawerView (glass panel, GONE when closed)    │  │  │
│  │  │   search + category chips + recents + LazyGrid   │  │  │
│  │  └──────────────────────────────────────────────────┘  │  │
│  │  DragController floating drag view                     │  │
│  └────────────────────────────────────────────────────────┘  │
│                                                              │
│  Data: LauncherPrefs (JSON/SP) · AppRepository · IconCache   │
│  System: WallpaperManager · LauncherApps · AppWidgetHost     │
│          NotificationListenerService · PackageManager        │
└──────────────────────────────────────────────────────────────┘
```

## 2. The transparent wallpaper requirement (core)

The **actual** wallpaper backs the UI — this is not an image simulation:

1. The theme sets `android:windowShowWallpaper=true`. The window's background then
   *is* the live `WallpaperManager` drawable the system renders. Transparent areas of
   the layout show it directly; there is no white/opaque layer behind them.
2. Glass panels request blur: on API 31+ `RenderEffect.createBlurEffect` is applied to
   the panel view, which blurs whatever is rendered behind it (i.e., the wallpaper).
   On API 26–30 a downscaled wallpaper snapshot (`Glass.downscaledBitmap`) is sampled
   region-wise behind the panel as a cheap approximation.
3. Wallpaper changes are detected via `WallpaperManager.addOnColorsChangedListener`
   (FLAG_SYSTEM); the snapshot is re-rendered and accents re-derived from
   `WallpaperColors.primaryColor`.

## 3. Module map (`app/src/com/kimia/launcher/`)

| File | Responsibility |
|---|---|
| `KimiaApp.kt` | Application: crash handler → `files/diagnostics/last_crash.txt` |
| `MainActivity.kt` | Composition root; wallpaper/accent pipeline; gestures; drag/drop wiring; folders; widget picker; persistence |
| `data/Models.kt` | `GridSpec`, `WorkspaceItem`, `GridModel` (pure occupancy math), `WorkspaceCodec` (versioned JSON), `AppInfo` |
| `data/LauncherPrefs.kt` | All settings + workspace + hidden apps + launch history; atomic validated backup/restore |
| `data/Pure.kt` | `DrawerFilter`, `DrawerSections`, `BackupCodec` — JVM-testable logic |
| `data/AppRepository.kt` | App discovery (MAIN/LAUNCHER query), PACKAGE_* broadcast refresh, `IconCache` (LruCache + disk PNG cache), bg-thread icon rasterization |
| `ui/Visuals.kt` | `SpringInterpolator` (underdamped harmonic), `Glass` blur helpers, `Design` accents |
| `ui/Workspace.kt` | `WorkspaceCellLayout` (grid layout + hover highlight + hit-testing), `HomePager` (horizontal paging + vertical swipe-up gesture), `AppIconView` |
| `ui/AppDrawerView.kt` | Drawer panel: search, category chips, recents, lazy recycling grid, glass styling |
| `ui/DragController.kt` | In-window drag layer: lift/move/drop/spring-back, `DragGestureHelper` long-press lift |
| `widget/WidgetHostController.kt` | `AppWidgetHost(10100)`: allocate/bind/create/update options |
| `settings/SettingsActivity.kt` | Every preference UI (programmatic Views), backup via SAF document picker |
| `notifications/BadgeListener.kt` | `NotificationListenerService` → per-package badge counts |

## 4. Persistence design

- One SharedPreferences file `kimia_launcher`.
- Workspace = versioned JSON (`WorkspaceCodec.VERSION`): `pages[] → items[]`
  with id/type/screen/x/y/sx/sy/pkg/cmp/title/widgetId/folder[].
- Load path is defensive: any structural deviation → the whole document is dropped and
  defaults are used (never a crash, never a partial layout).
- Backup/restore validates the **entire** document before committing (`commit()`), so a
  corrupt file can never leave a half-restored state.
- Launch recents are tracked internally (no `PACKAGE_USAGE_STATS` special access needed).

## 5. Build pipeline (why not Gradle)

The sandbox only reaches `github.com`/`api.github.com`/`pypi.org`/`registry.npmjs.org`;
dl.google.com, Maven Central and services.gradle.org are unreachable, so Gradle/AGP
cannot be fetched. The equivalent pipeline is scripted (`tools/build-apk.sh`):

```
aapt2 compile+link  →  base.apk + R.java      (aapt2 2.20-15009934 x86_64)
javac (nb-javac)    →  R classes
kotlinc             →  .class files           (embeddable 1.7.20-Beta via KotlincLauncher)
d8                  →  classes.dex            (app + kotlin-stdlib merged, --min-api 26)
package-apk.py      →  merged + zipaligned    (resources.arsc STORED & 4-byte aligned)
apksigner           →  v1+v2 signed APK       (PKCS12 keystore via openssl)
```

The compiler runs through `KotlincLauncher` because the intellij runtime inside
`kotlin-compiler-embeddable` spawns a non-daemon pooled thread that hangs JVM exit on
JDK 19+; the launcher runs the compiler on a worker thread and `Runtime.halt()`s with
the real `ExitCode`.

Missing pieces of the Android-oriented embeddable jar (`cli.jvm.config`,
`PathUtil`, `ServiceLoaderLite`, patched `JDOMUtil`/`DescriptorLoadingContext`,
trove `IDENTITY`/de-finalized/public fields) are provided by
`tools/kotlinc-patch/` + `tools/trove-src/` — all sources are frozen **in this
repository** and rebuilt by `tools/setup-toolchain.sh`, so the toolchain is
fully reproducible from the repo.

## 6. Performance engineering

- Icon pipeline: memory `LruCache` (24 MB budget, byteCount-weighted) → disk PNG cache →
  live drawable rasterization, all on a `HandlerThread`; the main thread only sets bitmaps.
- Drawer: `LazyGridView` renders only rows intersecting the viewport and recycles cell
  views per row key; search re-filters in-place.
- No allocations in scroll/draw paths (hover highlight is a single `Paint`; pager uses
  `postInvalidateOnAnimation` + `Scroller`).
- Widget/app queries run off-main; `QUERY_ALL_PACKAGES` covers Android 11+ visibility.

## 7. Testing strategy

Pure logic (grid math, codec round-trips, corruption, backup validation, search filter,
sectioning) is extracted into `data/Models.kt` + `data/Pure.kt` and tested on the host JVM
(`tools/run-tests.sh`, 14 tests) with a real org.json (JSON-java, MIT) and a test-only
`ComponentName` shim. Instrumented UI tests are **not** executable in this sandbox (no
device/emulator) — see `docs/LIMITATIONS.md`.
