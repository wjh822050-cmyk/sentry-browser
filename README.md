# Sentry Browser

A security-focused Android browser built on Mozilla GeckoView, targeting Android 8.1 (API 27).

## Current implementation

- Native Android application shell.
- Mozilla GeckoView engine integration.
- Address entry and DuckDuckGo search.
- HTTPS by default for bare domain input.
- Cleartext HTTP traffic disabled at the Android application policy level.
- Minimum Android version: API 27.

## Build

The GitHub Actions workflow builds the debug APK on pushes and pull requests.

## Compatibility note

The project pins the GeckoView artifact version. Android 8.1 device compatibility must be confirmed by installing and testing the resulting APK on API 27 hardware or an emulator; a successful compile alone does not establish runtime compatibility.
