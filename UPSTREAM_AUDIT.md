# Mozilla Fenix upstream audit — initial pass

**Audited revision:** `6adea71a4273defa0fa5ffd899e91a01f730df13`  
**Scope:** Android app manifest and Fenix Gradle build configuration. This is an initial scope audit, not a complete dependency/license/security review.

## Findings

### Android permissions declared by upstream

The Fenix manifest declares the following permissions:

- Core network: `INTERNET`, `ACCESS_NETWORK_STATE`.
- Storage/media: `READ_EXTERNAL_STORAGE` (max SDK 32), `WRITE_EXTERNAL_STORAGE` (max SDK 28), `READ_MEDIA_AUDIO`.
- Location: `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION`.
- Media capture: `CAMERA`, `RECORD_AUDIO`.
- Local network: `ACCESS_LOCAL_NETWORK`.
- User/device integration: `VIBRATE`, `USE_BIOMETRIC`, `INSTALL_SHORTCUT`, `REQUEST_INSTALL_PACKAGES`, `QUERY_ALL_PACKAGES`, `POST_NOTIFICATIONS`, `CREDENTIAL_MANAGER_SET_ORIGIN`, `CREDENTIAL_MANAGER_QUERY_CANDIDATE_CREDENTIALS`, `REQUEST_DELETE_PACKAGES`.
- Vendor/instrumentation-specific: `com.adjust.preinstall.READ_PERMISSION` and an app-specific profiler permission.

For a personal browser build, the network permissions are core. Location, camera and microphone can support website features but must remain user-controlled and permission-gated. Several other declarations are tied to upstream features (package visibility, app installation, notifications, profiler, credential manager, or legacy storage) and need a feature-by-feature keep/remove decision before shipping. Do not remove them blindly before checking the corresponding Fenix code paths.

### Manifest components requiring review

The manifest includes browser services for autofill, media sessions, Custom Tabs and downloads; push messaging via Firebase; private/notification services; profiler service/provider; Adjust preinstall referrer receiver; search widgets; print/save-to-PDF receivers; and AndroidX startup providers.

These are not all necessary for a minimal personal browser. In particular, push, experiments/remote settings, attribution, profiling and widget components need explicit review. Retain browser essentials such as downloads and Custom Tabs only if those capabilities remain in the agreed browser scope.

### Telemetry and crash reporting defaults

In `mobile/android/fenix/app/build.gradle` at the audited revision:
- `defaultConfig` sets `CRASH_REPORTING=true` and `TELEMETRY=true`.
- The `debug` build type overrides both to `false`.
- Sentry and Adjust token fields are also configured in the build script.
- Glean telemetry libraries/configuration are present in the Fenix build.

This means a debug build is configured with crash reporting and telemetry disabled at these BuildConfig switches, but a non-debug build defaults them on. A future distributable Sentry Browser build must explicitly keep unwanted telemetry, crash reporting, attribution and remote configuration disabled, then verify the effective runtime behavior rather than relying only on BuildConfig flags.

### Application identity and branding

The Fenix Gradle configuration currently uses `applicationId "org.mozilla"` and adds variant suffixes. A Sentry Browser build must use its own unique application ID and its own app name, icon and branding. Mozilla's root `LICENSE` explicitly says the source license does not grant Mozilla/Firefox trademarks or logos.

### Android 8.1

The audited Android Components configuration declares `minSdkVersion: 26`; API 27 is above that declared minimum. The manifest also contains newer Android permissions and features. Their behavior and any manifest-merger effects must be checked on API 27 after building; the minSdk declaration alone does not establish full compatibility.

## Audit decisions still outstanding

- [ ] Review the complete license notices for all included components and preserve required notices.
- [ ] Trace each non-core permission to the feature that requires it; remove genuinely unused permissions.
- [ ] Trace Firebase push, Adjust, Nimbus/remote settings, Glean, Sentry/crash reporting and profiler code paths.
- [ ] Review resolved runtime dependencies and native ABIs.
- [ ] Decide which optional browser capabilities remain in Sentry Browser before changing the upstream manifest.
- [ ] Build and verify that the final app sends no unwanted telemetry or attribution traffic.

## Important limitation

No upstream source code has been modified in this repository yet. This audit records findings from the pinned Mozilla source; it does not claim that telemetry has already been removed or that a custom APK has been built.
