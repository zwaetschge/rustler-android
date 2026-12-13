# Rustler Android Port — Verification & Status Ledger

## Device-Verified (`v0.1.0-lazy`, 2026-12-13)

- **Device:** Samsung Galaxy Tab S8 Ultra (`SM-X900`, Snapdragon 8 Gen 1, Adreno 730, Android 16 / SDK 36)
- **APK:** `out/Rustler-Android-0.1.0-lazy.apk` (`6.1 MB`, `versionCode=1`, `versionName=0.1.0`, ARMv8.0-A, 16-KiB ELF & `zipalign -P 16 4`, v2+v3 signed, `--v4-signing-enabled false`, 0 bundled Turnip, 0 lifted symbols)
- **Active Vulkan Driver:** `DD-Turnip-Emu v1.5.0 (Mesa 27.0.0-devel (git-34f66dd5a0)) [auto, gpu=Turnip Adreno (TM) 730, loader=libadrenotools]`
  - Downloaded live via Launcher 1-Tap `DD-Turnip-Emu` downloader with mandatory `.sha256` verification.
  - Pre-flight guards (`vendorID == 0x5143`, `SDK_INT >= meta.minApi`, ELF `PT_LOAD p_align >= page_size`) passed; `.vk_boot_pending` crash-guard cleared on first `Present()`.
- **Game Data Location:** microSD card auto-detected via `getExternalFilesDirs` (`/storage/<SD-ID>/Android/data/ch.plum.rustler/files/game/`, 4.6 GB).
- **Verified Runtime & Gameplay Milestones:**
  1. **Launcher UI** (`docs/images/launcher.jpg`): Transparent Plum Productions logo, EN+DE localization, SD-card auto-detection, 1-Tap `DD-Turnip-Emu` downloader/updater, Custom driver import, Save Export/Import, Copy/Export Log.
  2. **Intro Video** (libvpx/VP8 via Cranelift 64-bit MMX support in `rljit-v2`): **47–49 FPS**, smooth color video & audio, skippable via 3s touch hold.
  3. **Main Menu & New Game Flow** (`docs/images/menu.jpg`): **51–58 FPS**, `FMOD Studio` + `WASAPI` -> `AAudio` 48 kHz 2ch (`empty=0`, `q=61..85 ms`), touch pass-through clicks work natively (`New Game -> Medium -> Screen-oriented`).
  4. **Real 3D Open-World Gameplay** (`docs/images/gameplay.jpg`, `docs/images/gameplay-dialogue.jpg`): Loaded full 467,853-object open world (`CharacterData0.json` & `Settings.json` saved cleanly), rendered village, barns, cows, horse carriage, dynamic shadows, lighting, HUD, minimap, dialogue portraits, and active player movement via virtual XInput left stick (`Horsin' Around` quest progressed from walking to `"Pick up the bottle."`). Steady-state Lazy-JIT 3D FPS at 720p Medium: **~10–12 FPS** (recommend 540p / Low or Self-Build AOT for higher 3D FPS).
  5. **Audio:** FMOD Studio 32-bit float mixing (`c1:32f`, `mix=0.147..0.546`) with **zero underruns** (`empty=0 low=0`).
  6. **Clean Lifecycle:** Clean return to Launcher without Force Stop.

## Host-Verified (`build/host-lazy/rustlerhost`, Linux x86-64 + Xvfb + lavapipe)

- Verified `Unity 2019.4.11f1` + `MonoBleedingEdge` boot, MMX VP8 decoding, DXVK 1.9.2b D3D11 rendering (1,000+ presents at 38–42 FPS), and WASAPI audio mixing.

## Key Port Engineering Fixes Landed in `v0.1.0`

- Full 64-bit MMX support (`jit/src/mmx.rs`, cache `RLJIT002` / `rljit-v2`) for Unity 2019.4 embedded libvpx/VP8 video decoding.
- Guest thread stack + `CPU` struct recycling (`MADV_DONTNEED` pool in `runtime/src/core.c`) eliminating Boehm incremental GC (`GC_mark_from`) SIGSEGV on detached guest threads.
- Surgical `Environment.OSVersion` (`Win32NT`) vs `Environment.Platform` (`Unix`) split in `runtime/src/mono_bridge.c` so `System.Windows.Forms.XplatUIWin32` (`SystemCursor` / `SettingsPopup`) works natively without breaking `System.IO.Directory.CreateDirectoriesInternal`.
- Safe `dl_fb_sym` guard + `api-ms-win-core-*` -> `kernel32.dll` mapping + offline `GalaxyCSharpGlue.dll` P/Invoke stub in `runtime/src/mono_bridge.c`.
- `LocalFree` interior-pointer validation (`k32_sync.c`) for Unity 2019.4 `ParseBootConfig`, synthetic EXE handle (`0x140000000`) for `GetModuleHandle(NULL)` / `GetModuleFileNameW`, and `OpenInputDesktop`/`CloseDesktop` + `RegisterClipboardFormat` + HID/SetupAPI stubs (`tf_compat.c`).
