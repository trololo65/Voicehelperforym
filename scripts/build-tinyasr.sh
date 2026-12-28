#!/usr/bin/env bash
# Build tinyasr static libraries for Android ABIs used by the app.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TINYASR_DIR="$ROOT/third_party/tinyasr"
OUT_DIR="$ROOT/app/src/main/cpp/prebuilt"

if [[ ! -f "$TINYASR_DIR/Cargo.toml" ]]; then
  echo "tinyasr sources not found at $TINYASR_DIR" >&2
  exit 1
fi

if [[ -f "$HOME/.cargo/env" ]]; then
  # shellcheck disable=SC1091
  source "$HOME/.cargo/env"
fi

if ! command -v cargo >/dev/null 2>&1; then
  echo "cargo not found. Install Rust (rustup) and retry." >&2
  exit 1
fi

SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$SDK_DIR" && -f "$ROOT/local.properties" ]]; then
  SDK_DIR="$(sed -n 's/^sdk.dir=//p' "$ROOT/local.properties" | tail -n1)"
fi
if [[ -z "$SDK_DIR" ]]; then
  SDK_DIR="$HOME/Library/Android/sdk"
fi

NDK_VERSION="${ANDROID_NDK_VERSION:-27.0.12077973}"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-$SDK_DIR/ndk/$NDK_VERSION}}"
if [[ ! -d "$NDK" ]]; then
  NDK="$(ls -d "$SDK_DIR"/ndk/* 2>/dev/null | sort | tail -n1 || true)"
fi
if [[ -z "${NDK:-}" || ! -d "$NDK" ]]; then
  echo "Android NDK not found. Set ANDROID_NDK_HOME." >&2
  exit 1
fi

HOST_TAG="darwin-x86_64"
if [[ -d "$NDK/toolchains/llvm/prebuilt/darwin-aarch64" ]]; then
  HOST_TAG="darwin-aarch64"
elif [[ -d "$NDK/toolchains/llvm/prebuilt/linux-x86_64" ]]; then
  HOST_TAG="linux-x86_64"
elif [[ -d "$NDK/toolchains/llvm/prebuilt/darwin-x86_64" ]]; then
  HOST_TAG="darwin-x86_64"
fi

TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG"
if [[ ! -d "$TOOLCHAIN" ]]; then
  echo "NDK LLVM toolchain not found under $NDK" >&2
  exit 1
fi

API=24
export PATH="$TOOLCHAIN/bin:$PATH"
export AR="$TOOLCHAIN/bin/llvm-ar"
export RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
# Keep artifacts next to the vendored crate even if the host overrides CARGO_TARGET_DIR.
export CARGO_TARGET_DIR="$TINYASR_DIR/target"

rustup target add aarch64-linux-android x86_64-linux-android >/dev/null

build_one() {
  local rust_target="$1"
  local abi="$2"
  local clang_prefix="$3"
  local linker="$TOOLCHAIN/bin/${clang_prefix}${API}-clang"
  if [[ ! -x "$linker" ]]; then
    echo "Linker not found: $linker" >&2
    exit 1
  fi

  local cargo_linker_var="CARGO_TARGET_$(echo "$rust_target" | tr '[:lower:]-' '[:upper:]_')_LINKER"
  export "$cargo_linker_var=$linker"
  export CC="$linker"
  export CXX="$TOOLCHAIN/bin/${clang_prefix}${API}-clang++"

  echo "Building tinyasr for $abi ($rust_target)"
  (
    cd "$TINYASR_DIR"
    cargo build --release --features c-api --target "$rust_target"
  )

  mkdir -p "$OUT_DIR/$abi"
  cp "$TINYASR_DIR/target/$rust_target/release/libtinyasr.a" "$OUT_DIR/$abi/libtinyasr.a"
  echo "Wrote $OUT_DIR/$abi/libtinyasr.a"
}

build_one "aarch64-linux-android" "arm64-v8a" "aarch64-linux-android"
build_one "x86_64-linux-android" "x86_64" "x86_64-linux-android"

echo "tinyasr Android static libraries are ready."
