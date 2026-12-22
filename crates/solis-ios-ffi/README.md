# solis-ios-ffi

UniFFI bridge that exposes `solis-core` to iOS (Swift).

## Features (MVP)

| Area | Status | Notes |
|------|--------|-------|
| init / lifecycle | ✅ | Tokio runtime + SolisCore singleton |
| Source management | ✅ | list / upsert / remove / toggle |
| Import subscription | ✅ | HTTP + local JSON (MacCMS / TVBox) |
| Home feed | 🚧 | Stub for HTTP sources |
| Search | 🚧 | Health info returned, real search TODO |
| Detail / resolve | 🚧 | Placeholder structures |
| History | ✅ | Full |
| Favorites | ✅ | Full |
| Settings | ✅ | Full |
| Backup export/import | ✅ | Pragmatic restore |
| Drive cookies | ✅ | Basic |

## Build for iOS

```bash
# Install targets
rustup target add aarch64-apple-ios aarch64-apple-ios-sim

# Real device
cargo build --release -p solis-ios-ffi --target aarch64-apple-ios

# Simulator (Apple Silicon)
cargo build --release -p solis-ios-ffi --target aarch64-apple-ios-sim
```

Output static library:

```
target/aarch64-apple-ios/release/libsolis_ios.a
target/aarch64-apple-ios-sim/release/libsolis_ios.a
```

## Generate Swift bindings

```bash
cargo run -p solis-ios-ffi --features=uniffi/cli -- \
  --manifest-path crates/solis-ios-ffi/Cargo.toml \
  generate \
  --library target/aarch64-apple-ios/release/libsolis_ios.a \
  --language swift \
  --out-dir apps/ios/Generated
```

Or use the `uniffi-bindgen` binary after installing it.

## Xcode integration (brief)

1. Create an Xcode project under `apps/ios/`.
2. Add the generated `.swift` files.
3. Link `libsolis_ios.a` (or better: build an `.xcframework`).
4. Add required system libraries if the linker asks (`-lc++`, etc.).
5. Call `initCore(storePath:)` as early as possible.

## Design notes

- Complex models (`SourceSite`, `VodDetail`, …) cross the FFI boundary as **JSON strings**.
  This keeps the UDL simple and avoids fragile type mapping while the API stabilizes.
- Spider runtimes (JAR / JS / Python) are **not** fully available on iOS in phase 1.
  Prefer pure HTTP sources (`maccms_v10`, `maccms_xml`, `tvbox_t4`).
- All async work is driven by a process-wide Tokio runtime created on first `init_core`.

## Next steps

1. Wire real `cms` home / search / detail helpers for HTTP sources.
2. Package as `.xcframework` for easier Xcode consumption.
3. Add proper log streaming from `AppLogBuffer`.
4. Evaluate JavaScriptCore for limited JS spider support later.
