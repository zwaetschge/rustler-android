#!/bin/sh
# One-shot Dual-Mode build for Rustler Android:
#   Clean-Room Lazy JIT APK (no PC game copy needed at build time):
#     tools/build.sh --lazy                       -> out/Rustler-Android-<version>-lazy.apk
#   Self-Build AOT APK (static recompilation from your own PC copy of Rustler):
#     tools/build.sh "/path/to/Rustler"           -> out/Rustler-Android-<version>-aot.apk
#
# Run inside the build image (docker/Dockerfile), or on a Linux host with Rust + aarch64-linux-android,
# clang, python3, autotools, and ANDROID_SDK pointing at an SDK with NDK 27.3.13750724 and CMake 3.31.6.
# Optional signing env vars: RL_KEYSTORE, RL_KEYSTORE_PASSWORD, RL_KEY_ALIAS, RL_KEY_PASSWORD
# (otherwise a persistent release keystore in work/release.keystore is generated and reused).
set -e
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"

LAZY=0
if [ "$1" = "--lazy" ]; then
  LAZY=1
else
  IN=${1:?usage: tools/build.sh --lazy | </path/to/Rustler>}
  [ -f "$IN/UnityPlayer.dll" ] || { echo "UnityPlayer.dll not found in: $IN"; exit 1; }
  [ -f "$IN/Rustler_Data/Plugins/x86_64/fmodstudio.dll" ] || { echo "Rustler_Data/Plugins/x86_64/fmodstudio.dll not found in: $IN"; exit 1; }
fi

SDK=${ANDROID_SDK:-/sdk}
[ -d "$SDK/ndk/27.3.13750724" ] || { echo "ANDROID_SDK ($SDK) has no ndk/27.3.13750724"; exit 1; }

echo "== 1/7 third-party sources"
[ -d third_party/mono/mono ] || sh tools/fetch_deps.sh

if [ "$LAZY" = "1" ]; then
  echo "== 2/7 build clean-room Cranelift ARM64 JIT (libtfjit.a)"
  if [ ! -f jit/target/aarch64-linux-android/release/libtfjit.a ] || [ -n "$FORCE" ]; then
    NDK=$SDK/ndk/27.3.13750724
    export CC_aarch64_linux_android="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang"
    export AR_aarch64_linux_android="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-ar"
    export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$CC_aarch64_linux_android"
    (cd jit && cargo build --release --target aarch64-linux-android)
  fi
  echo "== 3/7 skipped (clean-room Lazy JIT compiles guest functions on-device)"
else
  echo "== 2/7 rebase & stage the 3 Win64 PE modules"
  mkdir -p ref/lift work/stage work/cat gen
  cp "$IN/UnityPlayer.dll" work/stage/UnityPlayer.dll
  cp "$IN/Rustler_Data/Plugins/x86_64/fmodstudio.dll" work/stage/fmodstudio.dll
  cp "$IN/Rustler_Data/Plugins/x86_64/abci.dll" work/stage/abci.dll
  python3 tools/rebase.py work/stage ref/lift \
    UnityPlayer.dll=0x180000000 \
    fmodstudio.dll=0x182000000 \
    abci.dll=0x183000000
  cat > ref/lift/layout.json <<'EOF'
{
  "UnityPlayer.dll": "0x180000000",
  "Rustler_Data/Plugins/x86_64/fmodstudio.dll": "0x182000000",
  "Rustler_Data/Plugins/x86_64/abci.dll": "0x183000000"
}
EOF

  echo "== 3/7 function catalogs & x86-64 -> C lift (a few minutes)"
  for M in UnityPlayer fmodstudio abci; do
    PE="ref/lift/$M.dll"
    python3 tools/pdata_catalog.py "$PE" "work/cat/$M.txt"
    sh tools/lift_module.sh "$M"
  done
  python3 tools/patch_gen.py
fi

echo "== 4/7 prepare DXVK Native D3D11 & compile built-in Vulkan shaders"
SRC=build/dxvk-src
if [ ! -f "$SRC/PREPARE_SHA256" ] || [ "$(cat "$SRC/PREPARE_SHA256")" != "$(sha256sum gfx/dxvk/prepare.py | cut -d' ' -f1)" ]; then
  git config --global --add safe.directory '*' 2>/dev/null || true
  python3 gfx/dxvk/prepare.py third_party/dxvk-native "$SRC"
  python3 gfx/dxvk/shaders.py "$SRC"
fi

echo "== 5/7 cross-compile Unity MonoBleedingEdge (Boehm GC) for Android arm64-v8a"
if [ ! -f third_party/mono/configure ]; then
  (cd third_party/mono && NOCONFIGURE=1 ./autogen.sh)
fi
sh tools/build_mono_android.sh

echo "== 6/7 compile native Android libraries (arm64-v8a, ARMv8.0-A, 16-KiB aligned)"
W64_LAZY_JIT=$LAZY sh tools/build_android_so.sh

echo "== 7/7 build, 16-KiB align & sign APK (v2+v3)"
if [ -z "$RL_KEYSTORE" ] && [ -z "$HP_KEYSTORE" ]; then
  KS="$ROOT/work/release.keystore"
  if [ ! -f "$KS" ]; then
    mkdir -p "$ROOT/work"
    keytool -genkeypair -v -keystore "$KS" -storepass android -keypass android \
      -alias rustler -keyalg RSA -keysize 2048 -validity 10000 \
      -dname "CN=Plum Productions, O=Rustler Android, C=CH" >/dev/null 2>&1
  fi
  export RL_KEYSTORE="$KS" RL_KEYSTORE_PASSWORD=android RL_KEY_ALIAS=rustler RL_KEY_PASSWORD=android
fi
export W64_LAZY_JIT=$LAZY
echo "sdk.dir=$SDK" > android/local.properties
(cd android && sh ./gradlew -q --no-daemon assembleRelease)
VER=$(grep -o 'versionName = "[^"]*"' android/app/build.gradle.kts | cut -d'"' -f2)
mkdir -p out
if [ "$LAZY" = "1" ]; then
  OUT="out/Rustler-Android-$VER-lazy.apk"
else
  OUT="out/Rustler-Android-$VER-aot.apk"
fi
BT="$SDK/build-tools/35.0.0"
"$BT/zipalign" -f -P 16 4 android/app/build/outputs/apk/release/app-release.apk "$OUT"
"$BT/apksigner" sign \
  --ks "${RL_KEYSTORE:-$HP_KEYSTORE}" \
  --ks-key-alias "${RL_KEY_ALIAS:-$HP_KEY_ALIAS}" \
  --ks-pass "pass:${RL_KEYSTORE_PASSWORD:-$HP_KEYSTORE_PASSWORD}" \
  --key-pass "pass:${RL_KEY_PASSWORD:-$HP_KEY_PASSWORD}" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false \
  "$OUT"
ls -lh "$OUT"
sha256sum "$OUT"
echo "done. Install with: adb install -r $OUT"
