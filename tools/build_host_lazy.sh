#!/bin/sh
# Linux x86-64 host Clean-Room Lazy JIT build (ZERO gen/ lifted code):
# builds runtime + MonoBleedingEdge (unity-2020.3-mbe) + DXVK + host/main.c + jit/target/release/libtfjit.a -> build/host-lazy/rustlerhost
set -e
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"
[ -f jit/target/release/libtfjit.a ] || { echo "Missing jit/target/release/libtfjit.a (build jit/ with cargo build --release)"; exit 1; }
mkdir -p build/host-lazy/rt
RT="-DW64_LAZY_JIT=1 -O1 -g -Wall -Wno-unused-function -Wno-unused-variable -fwrapv -fno-strict-aliasing -ffp-contract=off -Iruntime/include -Iruntime/src -Ithird_party/mono -Ibuild/mono-host -Ithird_party/mono/mono/eglib -Ibuild/mono-host/mono/eglib"
for f in runtime/src/*.c runtime/include/eh64.c host/main.c; do
  o=build/host-lazy/rt/$(basename $f .c).o
  if [ ! -f $o ] || [ $f -nt $o ] || [ runtime/src/w64.h -nt $o ] || [ runtime/include/cpu64.h -nt $o ]; then
    clang $RT -c $f -o $o
  fi
done
if [ ! -f build/host-lazy/rt/mono_tramp.o ] || [ runtime/src/mono_tramp.S -nt build/host-lazy/rt/mono_tramp.o ]; then
  clang -O1 -g -c runtime/src/mono_tramp.S -o build/host-lazy/rt/mono_tramp.o
fi
D=build/dxvk-src
DX="-DDXVK_NATIVE -DDXVK_PLATFORM_LINUX -DNOMINMAX -I$D -I$D/include -I$D/src/util -I$D/include/native -I$D/include/native/windows -I$D/include/native/directx -I$D/generated"
o=build/host-lazy/rt/hp_d3d11.o
if [ ! -f $o ] || [ gfx/hp_d3d11.cpp -nt $o ]; then
  clang++ -std=c++17 -O1 -g -w $DX -c gfx/hp_d3d11.cpp -o $o
fi
MH=build/mono-host
MONO_LIBS="$MH/mono/mini/.libs/libmonobdwgc-2.0.a"
clang++ -o build/host-lazy/rustlerhost build/host-lazy/rt/*.o jit/target/release/libtfjit.a build/dxvk-host/libhp_dxvk.a $MONO_LIBS -lvulkan -lX11 -lpthread -ldl -lm -lrt -lz
ls -lh build/host-lazy/rustlerhost
