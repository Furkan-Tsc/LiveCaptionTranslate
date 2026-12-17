# Changelog

## v1.0.3 — 2026-12-17

- **Harden `TranslateBridgeProvider` caller checks:** verify `Binder.getCallingUid()` (allowing only `com.google.android.as`, `com.android.systemui`, own UID, and root/system/shell) and declare `<queries>` in `AndroidManifest.xml`.
- **Offload translation from Binder thread:** run `TranslationEngine.translate(...)` on a bounded daemon worker pool with `Binder.clearCallingIdentity()` and an `8s` timeout.
- **Persistent CI release signing:** configure GitHub Actions signing via GitHub Secrets keystore so future releases support seamless in-place upgrades.

## v1.0.2 — 2026-12-13

- **Fix non-Samsung ROM compatibility (HyperOS, Pixel, AOSP, etc.) (Fixes #1):** match package names across all `String` arguments in `ActivityManagerService.validateAssociationAllowedLocked(String pkg1, int uid1, String pkg2, int uid2)` instead of hardcoded indices `args[2]` / `args[3]` so the universal `system_server` (`android`) `<allow-association>` bypass works on all Android ROMs.
- **Clearer IPC bridge diagnostics:** detect when Samsung's `PluginLockProvider` relay authority is unavailable on non-Samsung ROMs instead of repeating raw `Unknown authority` errors.

## v1.0.1 — 2026-12-05

- **Full English & Turkish localization:** added complete English default resources, Turkish translations, and an in-app language switcher (`System` / `English` / `Türkçe`).
- **Documentation & release badge fixes:** updated README release badge links and bilingual documentation.

## v1.0.0 — 2026-12-05

- **Real-time Google Live Caption translation overlay:** hooks `captions_text` inside `com.google.android.as:captions` (media & calls).
- **Two-tier IPC bypass for Private Compute Core isolation (`<allow-association>`):**
  - **Universal Android 13–16:** hooks `ActivityManagerService.validateAssociationAllowedLocked` in `system_server` (`android`).
  - **Samsung One UI zero-reboot fallback:** relays IPC through `com.android.systemui` (`PluginLockProvider`) using `Binder.clearCallingIdentity()`.
- **Single-flight sentence-coherent pipeline:** replaces overlapping word-by-word requests with serialized, clause-aware translation and sentence caching (never mixes source-language suffixes onto translated text).
- **Pause grace period (`0 / 3 / 5 / 8 / 10s`, default `5s`):** hooks `View.animate()` and `ViewPropertyAnimator.alpha()` to keep captions readable when media pauses and flushes pending translations immediately.
- **In-overlay UX & Settings:** floating toggle pill (`Tap` toggle, `Long-press` settings), `CaptionsSettingsActivity` shortcut button, **Dual-Line** & **Translated-Only** modes, and keep-alive HTTP translation requests.
- **Zero-Gradle build & CI:** portable `build.ps1`, `build.sh`, and GitHub Actions workflow with automatic tag release uploads.
