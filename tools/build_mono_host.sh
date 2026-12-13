#!/bin/sh
# Build Unity-Technologies/mono (unity-2020.3-mbe, Boehm GC) static runtime for Linux x86-64 host.
set -e
ROOT=$(cd "$(dirname "$0")/.." && pwd)
BD=$ROOT/build/mono-host
SRC=$ROOT/third_party/mono

if [ ! -f "$SRC/configure" ]; then
  echo "== running autogen.sh in $SRC"
  (cd "$SRC" && NOCONFIGURE=1 ./autogen.sh)
fi

mkdir -p "$BD"
cd "$BD"

export CC=clang
export CXX=clang++
export CFLAGS="-O2 -fPIC -fno-strict-aliasing -fwrapv -Wno-error -Wno-implicit-function-declaration -Wno-int-conversion -Wno-incompatible-function-pointer-types"
export CXXFLAGS="$CFLAGS"

if [ ! -f "$BD/Makefile" ]; then
  "$SRC/configure" \
    --with-gc=boehm \
    --with-sgen=no \
    --enable-btls=no \
    --disable-nls \
    --disable-mcs-build \
    --without-ikvm-native \
    --with-sigaltstack=no \
    --enable-static \
    --disable-shared \
    --disable-boehm-debug
fi

J=${JOBS:-12}
make -C mono/eglib -j$J
make -C external/bdwgc -j$J
make -C mono/utils -j$J
make -C mono/metadata -j$J libmonoruntimebdwgc.la libmonoruntimebdwgc-static.la libmonoruntime-config.la
mkdir -p /tmp/shbin && ln -sf "$(command -v python3)" /tmp/shbin/python
export PATH="/tmp/shbin:$PATH"
git config --global --add safe.directory '*' 2>/dev/null || true
make -C mono/arch -j$J
make -C mono/mini version.h cpu-amd64.h
make -C mono/mini -j$J libmonobdwgc-2.0.la

ls -lh "$BD/mono/mini/.libs/libmonobdwgc-2.0.a"
