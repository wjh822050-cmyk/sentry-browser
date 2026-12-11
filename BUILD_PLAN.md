# Sentry Browser — reproducible Android build path

## Decision: use Mozilla Artifact Mode first

Sentry Browser's initial customization is expected to be in the Fenix Android frontend, application identity, permissions and privacy configuration. We are not planning to modify Gecko's C++ engine at this stage.

Mozilla's current Firefox for Android setup guide distinguishes two bootstrap choices:

- **Option 3 — GeckoView/Firefox for Android Artifact Mode:** downloads prebuilt native/C++ artifacts; faster and uses more bandwidth.
- **Option 4 — GeckoView/Firefox for Android:** builds GeckoView from source; slower and required when changing or debugging C++.

For the current scope, choose **option 3 (Artifact Mode)** during the interactive bootstrap. Do not select the full native build unless later work actually requires Gecko/C++ changes.

## Verified setup sequence

Run from the root of the pinned Firefox source checkout.

The exact pinned source revision has now been inspected in `python/mozboot/mozboot/bootstrap.py` and `python/mozboot/mozboot/mach_commands.py`. The safe non-interactive command is:

```bash
./mach --no-interactive bootstrap --application-choice="GeckoView/Firefox for Android Artifact Mode" --no-agentic-tools
```

**Important:** use the full application-choice label ending in `Artifact Mode`. In the pinned source, that exact choice maps to `mobile_android_artifact_mode`; bootstrap sets `artifact_mode = True` and the Android mozconfig generator emits `--enable-project=mobile/android`, `--enable-artifact-builds`, and `MOZ_OBJDIR=./objdir-frontend`. The plain choice `GeckoView/Firefox for Android` maps to the full native build and is not correct for this project.

The `--no-agentic-tools` flag avoids installing optional tools intended for agentic coding. Keep the bootstrap-generated `mozconfig`; do not replace it with a generic artifact-mode snippet.
Then build the Fenix debug APK:

```bash
./mach gradle fenix:assembleDebug
```

Mozilla's documented APK output directory is:

```
objdir/gradle/build/mobile/android/fenix/app/outputs/apk/debug/
```

Before building, Mozilla's Fenix guide says to configure `JAVA_HOME` and `ANDROID_HOME` to the JDK and Android SDK installed by bootstrap. The exact installed directory names are host-OS dependent; do not hard-code a JDK version or SDK path.

## Host requirements and practical limits

Mozilla's mobile build guide recommends:
- a 64-bit operating system for almost all product builds;
- at least 8 GB RAM (more is better);
- SSD storage, because compilation is CPU- and I/O-intensive;
- fast broadband, because the repository and development environment are large.

Current GitHub-hosted standard Linux runner specifications list 4 CPUs, 16 GB RAM and 14 GB SSD for public repositories (private-repository standard runners list 2 CPUs, 8 GB RAM and 14 GB SSD). The 14 GB disk limit is a serious constraint for a Firefox source checkout plus bootstrap dependencies and downloaded artifacts. A GitHub-hosted runner should not be treated as a dependable full-build host without a measured disk-space trial. First establish a successful build on a machine with adequate SSD capacity; then evaluate CI or a self-hosted runner.

## Android 8.1 device target

Mozilla's GeckoView project page lists Android 8.0 (API 26) or later as the minimum system requirement, so Android 8.1 (API 27) is within the stated platform floor. Supported CPU architectures listed there are ARMv7-A, ARM64, x86 and x86_64.

This does not replace testing the actual Sentry Browser APK on the target device. Validate ABI, install, startup, web rendering, TLS, downloads, file upload and permission prompts on API 27.

## Build acceptance checklist

- [ ] Checkout script obtains the exact pinned Mozilla revision.
- [ ] Interactive bootstrap completes using Artifact Mode.
- [ ] Fenix debug APK builds successfully.
- [ ] APK package ID and app branding are changed to Sentry Browser.
- [ ] Unwanted telemetry, attribution, push/remote configuration and crash reporting are disabled and runtime-verified.
- [ ] APK installs and launches on Android 8.1 (API 27).
- [ ] Core browsing and common website compatibility tests pass.

## Sources

- Mozilla: [Firefox for Android setup and bootstrap](https://firefox-source-docs.mozilla.org/mobile/android/index.html)
- Mozilla: [Building Firefox for Android](https://firefox-source-docs.mozilla.org/mobile/android/fenix.html)
- Mozilla: [Firefox for Mobile Devices — build requirements](https://firefox-source-docs.mozilla.org/contributing/build/building_mobile_firefox.html)
- Mozilla: [Understanding Artifact Builds](https://firefox-source-docs.mozilla.org/contributing/build/artifact_builds.html)
- GitHub: [GitHub-hosted runners reference](https://docs.github.com/en/actions/reference/runners/github-hosted-runners)
- Mozilla: [GeckoView minimum system requirements](https://wiki.mozilla.org/Mobile/GeckoView)

## Current limitation

This repository does not yet contain a downloaded Firefox source tree or a built APK. This plan records the verified build route; it is not evidence that bootstrap or compilation has already succeeded.
