# Sentry Browser

A security-focused Android browser for Android 8.1 (API 27), based on Mozilla Firefox for Android (Fenix). The goal is ordinary browsing compatibility with stronger practical privacy and security defaults, without unnecessary cloud services or unrelated features.

## Current development base

- Upstream: [Mozilla Firefox](https://github.com/mozilla-firefox/firefox)
- Android app: `mobile/android/fenix`
- Pinned source revision and API 27 notes: [UPSTREAM.md](UPSTREAM.md)
- Initial permissions, services and telemetry audit: [UPSTREAM_AUDIT.md](UPSTREAM_AUDIT.md)

## Get the pinned Mozilla source

From the repository root:

```bash
bash scripts/checkout-firefox.sh
```

The script shallow-clones Mozilla's `release` branch into `upstream/firefox` and verifies the exact pinned commit. It stops if the upstream branch has moved.

## Build the upstream Fenix debug APK

After the source checkout, follow Mozilla's documented bootstrap process and build command:

```bash
cd upstream/firefox
./mach bootstrap
./mach gradle fenix:assembleDebug
```

The debug APK is written under:

```
objdir/gradle/build/mobile/android/fenix/app/outputs/apk/debug/
```

This is the upstream Fenix debug build, not yet a customized Sentry Browser APK. Sentry-specific application identity, branding, privacy defaults and Android 8.1 device validation remain to be implemented.

## Development status

The repository currently contains the pinned-source checkout helper and audit notes. The Mozilla source tree has not yet been downloaded into this repository, and no APK has been built or tested.
