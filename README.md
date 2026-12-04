# Live Caption Translate (LSPosed / Vector)

[![Android 13-16](https://img.shields.io/badge/Android-13%20%E2%80%93%2016-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![LSPosed / Vector](https://img.shields.io/badge/LSPosed%20%2F%20Vector-API%2082%2B-blue)](https://github.com/LSPosed)
[![Build APK](https://github.com/Furkan-Tsc/LiveCaptionTranslate/actions/workflows/build.yml/badge.svg)](https://github.com/Furkan-Tsc/LiveCaptionTranslate/actions/workflows/build.yml)
[![Latest Release](https://img.shields.io/github/v/release/Furkan-Tsc/LiveCaptionTranslate?label=Release)](https://github.com/Furkan-Tsc/LiveCaptionTranslate/releases/tag/v1.0.0)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

> 🌍 **Language / Dil:** **English** | [Türkçe (README.tr.md)](README.tr.md) | [Changelog](CHANGELOG.md)

An Xposed / LSPosed / Vector module that adds **real-time caption translation** directly inside Google's **Live Caption** (`com.google.android.as` — Android System Intelligence) overlay — including **Turkish** and 100+ other languages.

---

## Why This Exists

On most non-Pixel Android OEM ROMs (Samsung One UI, Xiaomi HyperOS, OnePlus OxygenOS, etc.), Google ships the `oemfull` build of Android System Intelligence (`com.google.android.as`). In those OEM builds, `TranslateConfig` is bound to `Optional.empty()` and the NMT translation module is stripped out at compile time — so the **Live Translate** option is completely missing from Live Caption settings.

Instead of trying to re-enable dead/stripped OEM code paths, **Live Caption Translate** hooks the live caption `TextView` (`captions_text`) directly in `com.google.android.as:captions` (both media and call captions), translates incoming speech chunks in real time, and renders either the translated text or a dual-line (**Original + Translation**) view right inside the native Live Caption bubble.

---

## Features

- **Real-time translation inside Google Live Caption** for videos, podcasts, voice notes, and calls.
- **Floating quick-toggle chip** (`Çevir: EN` / `Çevir: Kapalı`) inside the caption box:
  - **Tap** to toggle translation on/off immediately.
  - **Long-press** to open module settings without leaving your app.
- **Shortcut button in Live Caption Settings** (`CaptionsSettingsActivity`) to jump directly to translation settings.
- **Two display modes:**
  - **Translated only** (compact)
  - **Original + Translation** (dual-line with styled original text above)
- **Coherent single-flight sentence translation:** completed sentences are cached cleanly and trailing speech is translated as a whole clause instead of stitching raw source words after translated text.
- **Pause grace timer (default 5s):** keeps the caption box and final translated sentence visible for a configurable hold duration (0 / 3 / 5 / 8 / 10 seconds) when media pauses or stops, with an immediate translation flush on pause.
- **100+ languages supported:** automatic source language detection or manual source/target selection (`tr`, `en`, `de`, `fr`, `es`, `ru`, `ja`, `ko`, `ar`, etc.).
- **Zero-Gradle lightweight build:** compiles directly with `javac`, `aapt2`, `d8`, `zipalign`, and `apksigner`.

---

## Compatibility: Only Samsung or All Android Devices?

**It works on any rooted Android 13–16 device that uses Google Live Caption (`com.google.android.as`)** — not just Samsung.

Because Android isolates `com.google.android.as` (Private Compute Core) with `<allow-association>` rules and denies it `INTERNET` permission, `LiveCaptionTranslate` uses a **two-tier IPC architecture** so it works everywhere:

| Environment | How IPC Works | Required LSPosed Scope | Reboot Needed? |
| :--- | :--- | :--- | :--- |
| **Generic Android 13–16**<br>*(Pixel, AOSP, LineageOS, OnePlus, Motorola, Nothing OS, etc. — and Samsung too)* | Hooks `ActivityManagerService.validateAssociationAllowedLocked` in `system_server` to allow `com.google.android.as` to talk directly to this module's `ContentProvider`. | • `com.google.android.as`<br>• `android` *(System Framework)* | **Yes** *(1 reboot for `android`)* |
| **Samsung One UI Mode**<br>*(Zero-reboot alternative, tested on Galaxy S23 Ultra One UI 8.5 / Android 16)* | Automatically falls back to relaying IPC through `com.android.systemui` (`PluginLockProvider`), which is already allowlisted in `/product/etc/sysconfig/google.xml`. | • `com.google.android.as`<br>• `com.android.systemui` | **No** *(just restart SystemUI & ASI)* |

### Requirements

- Android **13+** (`minSdk 33`, `targetSdk 36`)
- **Root** + **LSPosed** (or **Vector LSPosed** / Zygisk-Next)
- **Google Android System Intelligence** (`com.google.android.as`) with Live Caption available
- Internet connection (for online translation; `com.google.android.as` itself remains offline-isolated while the companion `TranslateBridgeProvider` inside this app handles network requests)

> **Note for Xiaomi / MIUI / HyperOS / ColorOS users:** Some OEM ROMs replace Google Live Caption with their own proprietary AI Subtitle service instead of `com.google.android.as`. Make sure `com.google.android.as` is installed and active for Live Caption on your ROM.

---

## Installation

1. **Download & install the APK:**
   - Download the latest APK from [GitHub Releases](https://github.com/Furkan-Tsc/LiveCaptionTranslate/releases/latest) (or from the [GitHub Actions](https://github.com/Furkan-Tsc/LiveCaptionTranslate/actions) artifacts).
   - Standard Android / LSPosed: install `LiveCaptionTranslate.apk` normally.
   - **Vector LSPosed (`vectord`) users:** install with `--no-incremental` so `incfs` does not prevent Vector from reading the APK:
     ```bash
     adb install --no-incremental -r LiveCaptionTranslate.apk
     ```
2. **Enable the module** in LSPosed / Vector Manager and select scope:
   - **Recommended (All Android devices):**
     - `Android System Intelligence` (`com.google.android.as`)
     - `System Framework` (`android`)
     - *(Optional on Samsung for zero-reboot fallback)* `System UI` (`com.android.systemui`)
   - **Samsung zero-reboot option:**
     - `com.google.android.as`
     - `com.android.systemui`
3. **Disable battery optimization** for **Live Caption Translate** (`com.s23u.livecaption.translate`) so background IPC translation requests are not throttled when the caption overlay runs over other apps:
   ```bash
   adb shell dumpsys deviceidle whitelist +com.s23u.livecaption.translate
   ```
4. **Reboot** (if using `System Framework [android]`), or restart `com.google.android.as` and `com.android.systemui`.
5. Open **Canlı Altyazı Çeviri / Live Caption Translate**, choose your **Target Language**, verify with **Test Translation**, and turn on **Live Caption**.

---

## Architecture Overview

```text
┌───────────────────────────────────────┐
│  com.google.android.as:captions       │  (No INTERNET permission, isolated by <allow-association>)
│  HookEntry -> TextView (captions_text)│
└──────────────────┬────────────────────┘
                   │
      ┌────────────┴──────────────────────────────────────┐
      │ Tier 1 (Universal AOSP / Android 13–16)           │ Tier 2 (Samsung One UI Zero-Reboot Fallback)
      │ Hook in system_server (`android`):                │ If AMS returns "association not allowed":
      │ ActivityManagerService                            │ Hooks SystemUI `PluginLockProvider.call`
      │   .validateAssociationAllowedLocked()             │ for method `com.s23u.lct.RELAY` with
      │ Allows `com.google.android.as` <-> module IPC     │ caller verification & clearCallingIdentity()
      └────────────┬──────────────────────────────────────┘
                   ▼
┌───────────────────────────────────────┐
│  com.s23u.livecaption.translate       │
│  TranslateBridgeProvider              │
│   └─> TranslationEngine               │
│       (HTTP keep-alive + LRU cache)   │
└───────────────────────────────────────┘
```

---

## Building from Source

No Gradle or Android Studio sync is required — only **JDK 17+** and the **Android SDK** (platform API 33+ and `build-tools`).

### Windows (PowerShell)
```powershell
.\build.ps1
```
Output: `build\LiveCaptionTranslate.apk`

You can pass a custom release keystore via parameters or environment variables:
```powershell
.\build.ps1 -Keystore "C:\path\to\release.jks" -StorePass "secret" -KeyAlias "myalias" -KeyPass "secret"
```

### Linux / macOS
```bash
chmod +x build.sh
./build.sh
```
Output: `build/LiveCaptionTranslate.apk`

Environment variables supported by both scripts: `KEYSTORE_PATH`, `KEYSTORE_PASS`, `KEY_ALIAS`, `KEY_PASS`. When omitted, a local `build/debug.keystore` is generated automatically (and ignored by Git).

---

## Troubleshooting

- **Module doesn't load in Vector LSPosed (`apk_path=""`):** Reinstall without incremental streaming (`adb install --no-incremental -r LiveCaptionTranslate.apk`).
- **`SystemUI relay inactive` / Target language stays at default:** Make sure `System Framework (android)` is enabled in LSPosed/Vector scope and you **rebooted once**, OR on Samsung One UI enable `com.android.systemui` in scope and restart both SystemUI and `com.google.android.as`.
- **Translations stop when screen is idle or switching apps:** Disable battery optimization for `com.s23u.livecaption.translate` (`Unrestricted`) or run `adb shell dumpsys deviceidle whitelist +com.s23u.livecaption.translate`.

---

## Repository Structure

```text
LiveCaptionTranslate/
├── .github/
│   ├── ISSUE_TEMPLATE/             # Bug & feature request templates
│   └── workflows/build.yml         # CI APK build + automatic tag release upload
├── assets/xposed_init              # Xposed entry point declaration
├── res/                            # Strings, launcher icon, default LSPosed scopes
├── src/com/s23u/livecaption/translate/
│   ├── HookEntry.java              # ASI caption hook, hide grace, AMS & SystemUI IPC
│   ├── MainActivity.java           # Module settings & live translation tester UI
│   ├── PrefsStore.java             # SharedPreferences & config bundle helpers
│   ├── TranslateBridgeProvider.java# Exported ContentProvider bridging network requests
│   └── TranslationEngine.java      # HTTP keep-alive translator & LRU cache
├── xposed-stubs/                   # Minimal compile-time Xposed API stubs
├── AndroidManifest.xml
├── build.ps1                       # Portable Windows build script
├── build.sh                        # Portable Linux/macOS/CI build script
├── CHANGELOG.md
├── LICENSE
├── README.md
└── README.tr.md
```

---

## Privacy & Disclaimer

- By default, active captions are sent to `https://translate.googleapis.com/translate_a/single` only while the translation toggle is **enabled** inside this module, because Google's `oemfull` OEM build removes the on-device NMT engine (`Optional.empty()`).
- Use the floating **chip tap** (`Çevir: Kapalı`) whenever you want to pause external translation requests immediately.
- This project is provided under the [MIT License](LICENSE) for educational and personal accessibility use.
