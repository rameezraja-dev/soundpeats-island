#!/bin/sh
# Builds the Swift Bluetooth helper (native/mac/Bridge.swift) for this Mac's
# chip into build/. Tauri bundles it as a sidecar and expects the Rust target
# triple in its name: build/soundpeats-bridge-<triple>.
set -eu

cd "$(dirname "$0")/.."
mkdir -p build

case "$(uname -m)" in
  arm64) swift_arch=arm64 rust_arch=aarch64 ;;
  *) swift_arch=x86_64 rust_arch=x86_64 ;;
esac

# The Info.plist (Bluetooth usage text) is embedded in the binary.
swiftc -O -parse-as-library -target "$swift_arch-apple-macos13" -framework IOBluetooth \
  -Xlinker -sectcreate -Xlinker __TEXT -Xlinker __info_plist -Xlinker native/mac/Info.plist \
  native/mac/Bridge.swift -o "build/soundpeats-bridge-$rust_arch-apple-darwin"
echo "Built the Bluetooth helper for $swift_arch"
