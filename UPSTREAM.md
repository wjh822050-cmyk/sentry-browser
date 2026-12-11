# Sentry Browser — upstream and compatibility baseline

## Project goal
Sentry Browser is a personal Android browser project targeting Android 8.1 (API 27). The goal is a complete, usable browser that prioritizes practical security while preserving ordinary website compatibility and core browsing features. Avoid unrelated features and unnecessary services.

## Pinned upstream source
- Upstream repository: https://github.com/mozilla-firefox/firefox
- Android browser application (Fenix): `mobile/android/fenix`
- Android browser engine/components: GeckoView and Android Components.
- Tracked upstream branch: `release`
- Pinned upstream commit: `6adea71a4273defa0fa5ffd899e91a01f730df13`
- Local checkout path: `upstream/firefox`

Run the checked-in checkout script from the root of this repository:

```bash
bash scripts/checkout-firefox.sh
```

The script performs a shallow clone of Mozilla's `release` branch and verifies that its HEAD exactly matches the pinned commit. If Mozilla advances the branch, the script stops rather than silently switching the project to unreviewed source. The upstream source is downloaded locally and is not copied into this repository.

## Android 8.1 compatibility finding
At the pinned revision, `mobile/android/android-components/.config.yml` declares:
- `minSdkVersion: 26`
- `compileSdkMajorVersion: 37`
- `compileSdkMinorVersion: 2`
- `targetSdkVersion: 37`

Fenix's `mobile/android/fenix/app/build.gradle` uses `minSdk config.minSdkVersion`. Android 8.1 is API 27, one API level above the declared minimum. This is a positive compatibility signal only, not proof of runtime compatibility. The exact revision still needs to be built and tested on API 27, including native ABI availability, installation, startup, TLS/networking, rendering, downloads, and core browsing.

## Official Android build entry point
From the root of the Mozilla source checkout:

```bash
./mach bootstrap
./mach gradle fenix:assembleDebug
```

Mozilla documents the debug APK output under:
`objdir/gradle/build/mobile/android/fenix/app/outputs/apk/debug`.

The build has not yet been run in this project. A source pin or successful Git commit is not an APK build.

## Licensing and branding
Mozilla's root `LICENSE` directs readers to `toolkit/content/license.html` for the applicable licensing terms. Mozilla also explicitly states that its trademarks, including the Firefox name and logo, are not granted by the source license. Before distributing a derived build, review the complete license notices for included components, preserve required notices, and use Sentry Browser branding rather than Mozilla/Firefox trademarks or logos.

## Engineering constraints
1. Keep the upstream revision pinned and update it only through a deliberate reviewed change.
2. Keep local settings and bookmarks usable offline where practical; network access is for browsing and updates.
3. Do not add account sync, cloud backend, telemetry, encryption features, or unrelated services unless explicitly requested.
4. Audit telemetry, crash reporting, analytics, permissions, and background services before shipping; upstream defaults are not assumed to meet this project's privacy requirements.
5. Keep security controls testable and do not promise protection beyond GeckoView and the Android 8.1 platform.
6. Build and test every implementation change.

## Status
- [x] Integration branch created.
- [x] Mozilla Firefox for Android/Fenix selected as the standard-browser upstream.
- [x] Exact Mozilla `release` source revision pinned with a reproducible shallow-checkout script.
- [x] Pinned revision's Android SDK declarations and Fenix build entry point checked.
- [ ] Complete source/license/dependency audit.
- [ ] Bootstrap build environment and compile debug APK.
- [ ] Install and test on Android 8.1 (API 27).
