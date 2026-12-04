# Changelog

## v1.0.0 — 2026-12-05

- **Real-time Google Live Caption translation overlay:** hooks `captions_text` inside `com.google.android.as:captions` (media & calls).
- **Two-tier IPC bypass for Private Compute Core isolation (`<allow-association>`):**
  - **Universal Android 13–16:** hooks `ActivityManagerService.validateAssociationAllowedLocked` in `system_server` (`android`).
  - **Samsung One UI zero-reboot fallback:** relays IPC through `com.android.systemui` (`PluginLockProvider`) using `Binder.clearCallingIdentity()`.
- **Single-flight sentence-coherent pipeline:** replaces overlapping word-by-word requests with serialized, clause-aware translation and sentence caching (never mixes source-language suffixes onto translated text).
- **Pause grace period (`0 / 3 / 5 / 8 / 10s`, default `5s`):** hooks `View.animate()` and `ViewPropertyAnimator.alpha()` to keep captions readable when media pauses and flushes pending translations immediately.
- **In-overlay UX & Settings:** floating toggle pill (`Tap` toggle, `Long-press` settings), `CaptionsSettingsActivity` shortcut button, **Dual-Line** & **Translated-Only** modes, and keep-alive HTTP translation requests.
- **Zero-Gradle build & CI:** portable `build.ps1`, `build.sh`, and GitHub Actions workflow with automatic tag release uploads.
