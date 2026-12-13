# Rustler — Android Port (`arm64-v8a`)

Native Android (`arm64-v8a`) port of **Rustler** (Jutsu Games, PC Win64 / Unity `2019.4.11f1` + MonoBleedingEdge).  
**No Wine, no Box64, no x86 emulator** — native ARM64 Mono executes all C# game scripts directly, paired with a clean-room Cranelift x86-64 → ARM64 Lazy JIT (or optional Self-Build AOT static recompilation), Direct3D 11 → DXVK Native 1.9.2b → Vulkan, and WASAPI → SDL3/AAudio.

> **Legal Notice:** This repository and all prebuilt Lazy-JIT APKs contain **zero copyrighted game files, assets, or lifted game code**. You must supply your own legally owned PC copy of **Rustler** (Steam or GOG).

## Hardware-Verified Screenshots (Samsung Galaxy Tab S8 Ultra · Adreno 730 · DD-Turnip-Emu v1.5.0)

| Launcher (DE/EN + Plum Productions + DD-Turnip) | Main Menu (51–58 FPS) |
|---|---|
| ![Launcher](docs/images/launcher.jpg) | ![Main Menu](docs/images/menu.jpg) |

| Real 3D Gameplay (Open World + HUD + Virtual Gamepad) | Real 3D Village & Dialogue |
|---|---|
| ![Gameplay](docs/images/gameplay.jpg) | ![Dialogue](docs/images/gameplay-dialogue.jpg) |

> **Verified Hardware Status (`v0.1.0-lazy`):** Tested on **Samsung Galaxy Tab S8 Ultra** (Snapdragon 8 Gen 1 / Adreno 730, Android 16) with on-demand **`DD-Turnip-Emu v1.5.0`** (`Mesa 27.0.0-devel git-34f66dd5a0`). Intro video plays at **47–49 FPS**, menus at **51–58 FPS**, and full 3D open-world gameplay renders cleanly with dynamic shadows, HUD, minimap, virtual XInput gamepad, and FMOD Studio + AAudio sound with **0 underruns**. Open-world 3D runs at ~10–12 FPS in Lazy-JIT mode at 720p Medium (first-gen release; use **540p / Low** or **Self-Build AOT** `./build.sh "/path/to/Rustler"` for higher CPU throughput). See [port/RECOMP_STATUS.md](port/RECOMP_STATUS.md) for details.

---

## Features

- **Dual-Mode (Clean-Room Lazy JIT + Self-Build AOT)**
  - **Prebuilt Clean-Room Lazy-JIT APK (~6 MB):** Ready to install on any Android 10+ `arm64-v8a` device. Compiles `UnityPlayer.dll`, `fmodstudio.dll`, and `abci.dll` on-device into a persistent ASLR-safe code cache (`rljit-v2`).
  - **Self-Build AOT (`./build.sh "/path/to/Rustler"`):** Optional Docker-based static recompilation from your own PC copy for maximum CPU throughput, with automatic Lazy-JIT fallback.
- **Steam & GOG Ready:** Boots `UnityPlayer.dll!UnityMain` directly without modifying original executables.
- **On-Demand `Droid-Deck/Drivers` (`DD-Turnip-Emu`) + Custom Vulkan Driver Support**
  - **No frozen bundled Turnip** inside the APK (keeps APK ~6 MB and Android 15/16 16-KiB-page compliant).
  - **1-Tap Downloader/Updater** inside the launcher fetches the latest `DD-Turnip-Emu` from [`Droid-Deck/Drivers`](https://github.com/Droid-Deck/Drivers) with mandatory **SHA-256 verification** (`DD-Turnip-Emu-*.zip.sha256`).
  - **Auto-Turnip** on Qualcomm Adreno 6xx/7xx/8xx (preferring installed `DD-Turnip-Emu`), **System Vulkan** on Mali / Immortalis / Dimensity / Xclipse / PowerVR, plus **Custom Driver Import** (`.zip` Adrenotools packages or standalone `arm64-v8a` `.so` via SAF).
  - Built-in **pre-flight guards** (`vendorID == 0x5143`, `SDK_INT >= meta.minApi`, ELF `PT_LOAD p_align >= page_size`) and **boot crash-guard** (`.vk_boot_pending` automatically falls back to System Vulkan if a driver crashes before the first presented frame).
- **Full Launcher (English & German)**
  - SAF Folder + ZIP/ZIP64 + microSD (`getExternalFilesDirs`) game import with fail-fast validation.
  - Resolution (`Native | 900p | 720p | 540p`), Graphics Preset (`High | Medium | Low`), FPS Limit (`60 | 30`), Clear JIT Cache.
  - **Save Export / Import (ZIP via SAF)** for easy backup & PC save transfers.
  - **1-Tap Copy Log (100 lines)** + **Export Log (GitHub)** via SAF with 6-line diagnostic header (device, GPU, active Vulkan driver & Mesa version, settings, runtime/Unity logs).
- **Controls & Audio**
  - Physical Xbox / PlayStation / Bluetooth / USB & handheld controllers mapped directly to XInput + Rewired.
  - Pass-through on-screen `PadView` (auto-hides on physical controller input; never swallows menu taps).
  - FMOD Studio + WASAPI audio mixed natively via SDL3 / AAudio.

---

## Quick Start (Prebuilt Clean-Room Lazy JIT APK)

1. Download `Rustler-Android-0.1.0-lazy.apk` from [GitHub Releases](https://github.com/zwaetschge/rustler-android/releases) and install it on your Android 10+ (`arm64-v8a`) device.
2. Open **Rustler** and import your own PC installation folder (containing `UnityPlayer.dll` and `Rustler_Data/`, ~4.6 GB) via **Choose Folder** or **Choose Data Pack (ZIP)** — or copy it via USB / microSD to:
   - Internal: `/sdcard/Android/data/ch.plum.rustler/files/game/`
   - microSD: `/storage/<SD-ID>/Android/data/ch.plum.rustler/files/game/`
3. *(Optional, Adreno 6xx/7xx/8xx)* Tap **Download DD-Turnip-Emu** for up-to-date Mesa Turnip Vulkan performance.
4. Tap **Play**. (The first launch warms up the `rljit-v2` JIT cache and DXVK shader cache; subsequent launches start much faster.)

---

## Building From Source

### Clean-Room Lazy JIT APK (no PC files needed)
```sh
./build.sh --lazy
# -> out/Rustler-Android-0.1.0-lazy.apk
```

### Self-Build AOT APK (requires your own PC copy of Rustler)
```sh
./build.sh "/path/to/Rustler"
# -> out/Rustler-Android-0.1.0-aot.apk
```

### Clean-Tree Audit
```sh
python3 scripts/audit-clean-tree.py
```

---

## License & Credits

- Own runtime, JIT, launcher, and patches: MIT (see repository files).
- Third-party components fetched at build time (never vendored): `Unity-Technologies/mono` (`unity-2020.3-mbe`), `dxvk-native` (`1.9.2b`), `SDL 3.2.12`, `libadrenotools` (BSD-2-Clause), `pcrecomp` (MIT), Cranelift (`cranelift-codegen`).
- Deutsche Anleitung: [README.de.md](README.de.md)
