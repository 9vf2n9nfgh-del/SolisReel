#!/usr/bin/env bash
set -euo pipefail

# SolisReel iOS FFI build script
# Run from repository root on macOS with Xcode + Rust toolchain.

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT"

echo "==> Repository root: $ROOT"

# Targets
TARGETS=("aarch64-apple-ios" "aarch64-apple-ios-sim")

for t in "${TARGETS[@]}"; do
  if ! rustup target list --installed | grep -q "^${t}$"; then
    echo "==> Installing target $t"
    rustup target add "$t"
  fi
done

echo "==> Building solis-ios-ffi (device)"
cargo build --release -p solis-ios-ffi --target aarch64-apple-ios

echo "==> Building solis-ios-ffi (simulator)"
cargo build --release -p solis-ios-ffi --target aarch64-apple-ios-sim

OUT_DIR="$ROOT/target/ios"
mkdir -p "$OUT_DIR"

DEVICE_LIB="$ROOT/target/aarch64-apple-ios/release/libsolis_ios.a"
SIM_LIB="$ROOT/target/aarch64-apple-ios-sim/release/libsolis_ios.a"

if [[ ! -f "$DEVICE_LIB" ]]; then
  echo "ERROR: device library not found: $DEVICE_LIB"
  exit 1
fi

echo "==> Creating XCFramework"
rm -rf "$OUT_DIR/SolisCore.xcframework"

xcodebuild -create-xcframework \
  -library "$DEVICE_LIB" \
  -library "$SIM_LIB" \
  -output "$OUT_DIR/SolisCore.xcframework"

echo "==> Done"
echo "XCFramework: $OUT_DIR/SolisCore.xcframework"
echo ""
echo "Next steps:"
echo "1. Generate Swift bindings with uniffi-bindgen"
echo "2. Drag SolisCore.xcframework into Xcode"
echo "3. Add generated .swift files to the project"
