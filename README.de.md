# Rustler — Android-Port (`arm64-v8a`)

Nativer Android-Port (`arm64-v8a`) von **Rustler** (Jutsu Games, PC Win64 / Unity `2019.4.11f1` + MonoBleedingEdge).  
**Kein Wine, kein Box64, kein x86-Emulator** — natives ARM64-Mono führt den gesamten C#-Spielcode direkt aus, kombiniert mit einem Clean-Room-Cranelift-x86-64→ARM64-Lazy-JIT (oder optionaler Self-Build-AOT-Statikrekompilierung), Direct3D 11 → DXVK Native 1.9.2b → Vulkan und WASAPI → SDL3/AAudio.

> **Rechtlicher Hinweis:** Dieses Repository und alle vorgebauten Lazy-JIT-APKs enthalten **keinerlei urheberrechtlich geschützte Spieldateien, Assets oder gelifteten Spielcode**. Du benötigst deine eigene, legal erworbene PC-Kopie von **Rustler** (Steam oder GOG).

## Auf echter Hardware verifiziert (Samsung Galaxy Tab S8 Ultra · Adreno 730 · DD-Turnip-Emu v1.5.0)

| Launcher (DE/EN + Plum Productions + DD-Turnip) | Hauptmenü (51–58 FPS) |
|---|---|
| ![Launcher](docs/images/launcher.jpg) | ![Hauptmenü](docs/images/menu.jpg) |

| Echtes 3D-Gameplay (Open World + HUD + Virtual Gamepad) | 3D-Dorf & Dialog |
|---|---|
| ![Gameplay](docs/images/gameplay.jpg) | ![Dialog](docs/images/gameplay-dialogue.jpg) |

> **Hardware-Status (`v0.1.0-lazy`):** Verifiziert auf **Samsung Galaxy Tab S8 Ultra** (Snapdragon 8 Gen 1 / Adreno 730, Android 16) mit On-Demand **`DD-Turnip-Emu v1.5.0`** (`Mesa 27.0.0-devel git-34f66dd5a0`). Intro-Video läuft mit **47–49 FPS**, Hauptmenü mit **51–58 FPS**, echte 3D-Open-World rendert sauber inkl. Schatten, HUD, Minimap, virtuellem XInput-Gamepad und FMOD-Studio-/AAudio-Sound ohne Aussetzer (`empty=0`). Im Lazy-JIT-Modus läuft die 3D-Open-World bei 720p Mittel mit ~10–12 FPS — für höhere Framerates empfiehlt sich **540p / Niedrig** oder der **Self-Build-AOT-Modus** (`./build.sh "/pfad/zu/Rustler"`). Details in [port/RECOMP_STATUS.md](port/RECOMP_STATUS.md).

---

## Funktionen

- **Dual-Mode (Clean-Room Lazy JIT + Self-Build AOT)**
  - **Vorgebaute Clean-Room-Lazy-JIT-APK (~6 MB):** Direkt installierbar auf Android 10+ (`arm64-v8a`). Kompiliert `UnityPlayer.dll`, `fmodstudio.dll` und `abci.dll` direkt auf dem Gerät in einen persistenten, ASLR-sicheren Code-Cache (`rljit-v2`).
  - **Self-Build AOT (`./build.sh "/pfad/zu/Rustler"`):** Optionale statische Rekompilierung per Docker aus deiner eigenen PC-Kopie für maximale CPU-Leistung (mit Lazy-JIT-Fallback).
- **Steam & GOG kompatibel:** Startet `UnityPlayer.dll!UnityMain` direkt, ohne Spieldateien zu verändern.
- **On-Demand `Droid-Deck/Drivers` (`DD-Turnip-Emu`) + Eigene Vulkan-Treiber**
  - **Kein veralteter Bundled-Turnip** in der APK (~6 MB APK, 16-KiB-Page-kompatibel unter Android 15/16).
  - **1-Tap-Downloader/Updater** im Launcher lädt das aktuelle `DD-Turnip-Emu` von [`Droid-Deck/Drivers`](https://github.com/Droid-Deck/Drivers) inkl. verpflichtender **SHA-256-Prüfung**.
  - **Auto-Turnip** auf Qualcomm Adreno 6xx/7xx/8xx, **System-Vulkan** auf Mali / Immortalis / Dimensity / Xclipse / PowerVR, sowie **Custom-Treiber-Import** (`.zip` / `.so` per SAF).
  - **Pre-Flight-Checks** (`vendorID == 0x5143`, `SDK_INT >= meta.minApi`, ELF `PT_LOAD p_align >= Seitengröße`) und **Boot-Crash-Guard** (`.vk_boot_pending` fällt bei Startabsturz automatisch auf System-Vulkan zurück).
- **Vollständiger Launcher (Deutsch & Englisch)**
  - Ordner-, ZIP/ZIP64- und microSD-Import (`getExternalFilesDirs`) mit Fail-Fast-Prüfung.
  - Auflösung (`Nativ | 900p | 720p | 540p`), Grafik-Preset (`Hoch | Mittel | Niedrig`), FPS-Limit (`60 | 30`), JIT-Cache leeren.
  - **Spielstände exportieren / importieren (ZIP per SAF)** für einfache Backups & PC-Transfer.
  - **Log kopieren (100 Zeilen)** + **Log exportieren (GitHub)** mit 6-zeiligem Diagnose-Header.
- **Steuerung & Audio**
  - Physische Xbox-/PlayStation-/Bluetooth-/USB- und Handheld-Controller direkt über XInput + Rewired.
  - Durchlässiges On-Screen-`PadView` (blendet sich bei physischem Controller automatisch aus).
  - FMOD Studio + WASAPI-Audio über SDL3 / AAudio.

---

## Schnellstart (Vorgebaute Clean-Room-Lazy-JIT-APK)

1. `Rustler-Android-0.1.0-lazy.apk` aus den [GitHub Releases](https://github.com/zwaetschge/rustler-android/releases) laden und installieren.
2. **Rustler** öffnen und deinen eigenen PC-Installationsordner (mit `UnityPlayer.dll` und `Rustler_Data/`, ca. 4,6 GB) über **Ordner wählen** oder **Datenpaket (ZIP) wählen** importieren — oder per USB / microSD kopieren nach:
   - Intern: `/sdcard/Android/data/ch.plum.rustler/files/game/`
   - microSD: `/storage/<SD-ID>/Android/data/ch.plum.rustler/files/game/`
3. *(Optional, Adreno 6xx/7xx/8xx)* **DD-Turnip-Emu herunterladen** tippen für aktuellen Mesa-Turnip-Treiber.
4. **Spielen** tippen. (Der erste Start füllt den `rljit-v2`-JIT- und DXVK-Shader-Cache; danach startet das Spiel deutlich schneller.)

---

## Selbst bauen (Docker)

```sh
# Clean-Room Lazy JIT APK (keine PC-Spieldateien nötig)
./build.sh --lazy

# Self-Build AOT APK (mit deiner eigenen PC-Kopie von Rustler)
./build.sh "/pfad/zu/Rustler"
```

English documentation: [README.md](README.md)
