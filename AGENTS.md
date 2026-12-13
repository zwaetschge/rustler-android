# Project: rustler-android

Android (`arm64-v8a`) port of **Rustler** (Jutsu Games, PC Win64 Unity 2019.4.11f1 + MonoBleedingEdge).
Supports **Dual-Mode**:
- **Clean-Room Lazy JIT (`--lazy`, prebuilt APK)**: On-device Cranelift x86-64 → ARM64 JIT (`jit/` + `libtfjit.a`) with persistent ASLR-safe disk cache (`rljit-v2`), zero lifted game symbols or copyrighted assets in the repo or APK.
- **Self-Build AOT (`./build.sh "/path/to/Rustler"`)**: Optional static recompilation via `pcrecomp` from the user's own PC copy, with Lazy-JIT fallback.

Native ARM64 `Unity-Technologies/mono` (`unity-2020.3-mbe`, Boehm GC) executes all managed C# assemblies (`Rustler_Data/Managed/`) natively via the bidirectional bridge (`runtime/src/mono_bridge.c` + `mono_tramp.S`), Direct3D 11 → DXVK Native 1.9.2b → Vulkan (with on-demand `Droid-Deck/Drivers` `DD-Turnip-Emu` + `.sha256` verification + custom SAF driver import via `libadrenotools`), WASAPI → SDL3/AAudio, and XInput/RawInput → physical gamepads & on-screen `PadView`.

## Source & Legal Boundary
- Bring your own PC copy of **Rustler** (Steam or GOG; boots `UnityPlayer.dll!UnityMain` directly, no executable unpacking required).
- Never commit or publish game files, generated C (`gen/`), `build/`, `work/`, `ref/`, `out/`, `third_party/`, `.so`, `.apk`, or keystores.
- Run `python3 scripts/audit-clean-tree.py` before committing or pushing (`AUDIT PASS` required).

## Build
- Clean-Room Lazy JIT APK: `./build.sh --lazy` → `out/Rustler-Android-<ver>-lazy.apk`
- Self-Build AOT APK: `./build.sh "/path/to/Rustler"` → `out/Rustler-Android-<ver>-aot.apk`
- Linux x86-64 host debug binary (Lazy JIT): `sh tools/build_host_lazy.sh` → `build/host-lazy/rustlerhost`
- Android native `.so` (Lazy JIT): `W64_LAZY_JIT=1 sh tools/build_android_so.sh`

## Architecture Notes
- Modules loaded directly from user's PC install: `UnityPlayer.dll` (`0x180000000`), `Rustler_Data/Plugins/x86_64/fmodstudio.dll` (`0x182000000`), `Rustler_Data/Plugins/x86_64/abci.dll` (`0x183000000`).
- `jit/src/mmx.rs`: full 64-bit MMX instruction support for Unity 2019.4's embedded VP8/libvpx video decoder.
- `android/native/vk_driver.cpp`: Adreno 6xx/7xx/8xx Auto-Turnip preferring on-demand `DD-Turnip-Emu`, Mali/Immortalis/Xclipse on System Vulkan, pre-flight `vendorID == 0x5143`, `SDK_INT >= meta.minApi`, ELF `PT_LOAD p_align >= sysconf(_SC_PAGESIZE)`, and `.vk_boot_pending` crash guard.
- Package ID: `ch.plum.rustler`, ARMv8.0-A (`-march=armv8-a -moutline-atomics`), 16-KiB page aligned (`-Wl,-z,max-page-size=16384`, `zipalign -P 16 4`), v2+v3 signed (`--v4-signing-enabled false`).
