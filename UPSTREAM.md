# Sentry Browser — upstream and compatibility baseline

## Project goal

Sentry Browser is a personal Android browser project. The target is Android 8.1 (API 27). The product goal is a complete, usable browser that prioritizes practical security while preserving ordinary website compatibility and core browsing features. Avoid unrelated features and unnecessary services.

## Upstream

- Official Mozilla Firefox source: https://github.com/mozilla-firefox/firefox
- Firefox for Android (Fenix) application: `mobile/android/fenix`
- GeckoView and Android Components are the principal reusable Android browser technologies in this upstream.

This repository is not yet a vendored copy or fork of Mozilla's source. The upstream is recorded here as the candidate technical base; source import and license review are still required.

## Android 8.1 compatibility gate

Do not claim Android 8.1 support until the exact selected upstream revision has been checked for:
- Fenix app `minSdk` and all transitive Android library minimum SDK requirements;
- GeckoView artifact availability for the selected release;
- supported Android System WebView / platform APIs and native ABI requirements;
- build-tool and JDK requirements.

If current Fenix no longer supports API 27, do not silently lower the target requirement or misrepresent compatibility. Evaluate a maintained GeckoView release compatible with API 27, and document the resulting security and update limitations before choosing it.

## Initial engineering rules

1. Prefer official Mozilla source and release artifacts; record exact upstream commit/tag for every imported baseline.
2. Keep the application offline-capable for local settings and bookmarks where practical; network access is only needed for browsing and updates.
3. Do not add account sync, cloud backend, telemetry, encryption features, or other scope-expanding services unless explicitly requested.
4. Keep security controls understandable and testable; do not promise protection beyond what the selected GeckoView engine and Android 8.1 platform can provide.
5. Every implementation change must be built and tested. A successful documentation commit is not an APK build.

## Status

- Repository integration branch created.
- Mozilla source has not yet been imported.
- Android 8.1 compatibility has not yet been proven.
- No APK has been built from this repository yet.
