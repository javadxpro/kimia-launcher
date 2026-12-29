# Performance Notes — KIMIA Launcher

## Measured (this session, sandbox build host)

| Step | Time |
|---|---|
| Full APK pipeline (aapt2 → kotlinc → d8 → package → sign) | ~30 s |
| kotlinc alone (launcher wrapper, warm JVM) | ~7 s |
| `setup-toolchain.sh` cold (fetch + compile stubs) | ~90–120 s |
| `setup-toolchain.sh` warm (cache hits) | ~15 s |
| APK size (debug, app + kotlin-stdlib dexed) | 660 KB |
| classes.dex | 2,110,096 B (~21 K classes incl. stdlib) |
| JVM test suite (compile + run) | ~10 s total |

These are **build** measurements. Runtime numbers require a device (see LIMITATIONS).

## Runtime engineering (by construction)

- **Icon cache**: 24 MB byteCount-weighted `LruCache` → disk PNG cache (per-component,
  per-size) → live drawable rasterization; decode/rasterize on `HandlerThread("kimia-apps")`,
  main thread only receives ready bitmaps. Cache hits are O(1).
- **Drawer laziness**: `LazyGridView` lays out only rows intersecting the viewport
  (row-height arithmetic + key-based view reuse), so a 500-app drawer allocates ~10 row
  views regardless of list length.
- **Search**: linear scan over `AppInfo` labels/packages (case-insensitive contains) —
  no allocations beyond the result list; categories filter on the same snapshot.
- **Workspace**: `WorkspaceCellLayout` positions children by integer cell math; hover
  highlight is one pre-allocated `Paint` + `invalidate()`; no per-frame allocations.
- **Pager**: `Scroller` + `VelocityTracker` fling/snap with spring interpolation;
  pages are kept as plain children (no offscreen destruction churn at typical page counts).
- **Startup**: app list query + icon cache warm-up happen off-main; the UI renders the
  persisted layout immediately (JSON parse of a small document).
- **Low-memory behavior**: bounded caches only; no unbounded maps; `quitSafely` on
  teardown; crash handler does no allocations beyond one file write.

## Profiling gaps (honest)

No on-device profiling was possible (no device/emulator in the sandbox). Specifically
NOT verified at runtime: frame pacing during pager fling, widget host view inflation
cost, badge-listener latency, memory footprint on 3 GB devices (Poco X3 Pro class).
The construction above targets the spec's priorities, but numbers require QA on hardware.
