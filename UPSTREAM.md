# Sentry Browser — upstream and compatibility baseline

## Project goal

Sentry Browser is a personal Android browser project. The target is Android 8.1 (API 27). The product goal is a complete, usable browser that prioritizes practical security while preserving ordinary website compatibility and core browsing features. Avoid unrelated features and unnecessary services.

## Upstream

- Official Mozilla Firefox source: https://github.com/mozilla-firefox/firefox
- Firefox for Android (Fenix) application: `mobile/android/fenix`
- GeckoView and Android Components are the principal reusable Android browser technologies in this upstream.
- Verified source snapshot: `bf2ea7000c1c2e28e75b0c9935a78f24705d3150`.

This repository is not yet a vendored copy or fork of Mozilla's source. The upstream is recorded here as the candidate technical base; source import and license review are still required.

## Android 8.1 (API 27) compatibility finding

The checked Mozilla source snapshot defines `minSdkVersion: 26` in `mobile/android/android-components/.config.yml`. Fenix's `mobile/android/fenix/app/build.gradle` sets `minSdk config.minSdkVersion`. Therefore API 27 is above the declared minimum SDK in this source snapshot.

This is a positive compatibility signal, not proof that a built APK runs correctly on Android 8.1. We still need to build the exact revision, inspect resolved dependencies and native ABIs, and test installation, startup, TLS/networking, rendering, downloads, and core browsing on an API 27 device/emulator. The same snapshot sets compile SDK 37.2 and target SDK 37; build-tool/JDK requirements must be met by the build environment.

## Official build entry point

Mozilla's Firefox for Android build documentation gives this command from the root of the Firefox source checkout:

```bash
./mach gradle fenix:assembleDebug
```

The documented debug APK output is under `objdir/gradle/build/mobile/android/fenix/app/outputs/apk/debug`. This command has not yet been run in this repository because Mozilla source has not yet been imported.

## Initial engineering rules

1. Prefer official Mozilla source and release artifacts; record exact upstream commit/tag for every imported baseline.
2. Keep the application offline-capable for local settings and bookmarks where practical; network access is only needed for browsing and updates.
3. Do not add account sync, cloud backend, telemetry, encryption features, or other scope-expanding services unless explicitly requested.
4. Audit upstream telemetry, crash reporting, analytics, permissions, and background services before shipping; do not assume upstream defaults match this project's privacy requirements.
5. Keep security controls understandable and testable; do not promise protection beyond what the selected GeckoView engine and Android 8.1 platform can provide.
6. Every implementation change must be built and tested. A successful documentation commit is not an APK build.

## Status

- [x] Repository integration branch created.
- [x] Mozilla source candidate and current minSdk declaration checked.
- [ ] Import/pin the selected Mozilla source revision and complete license/dependency audit.
- [ ] Build debug APK.
- [ ] Test on Android 8.1 (API 27).
