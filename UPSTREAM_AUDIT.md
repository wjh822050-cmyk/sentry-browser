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


## License and dependency audit — source-level findings

**Rechecked against the pinned Mozilla revision:** `6adea71a4273defa0fa5ffd899e91a01f730df13`.

### Where Mozilla's license notices actually live

The root `LICENSE` points to `toolkit/content/license.html`, but that path is a generated build output, not a checked-in source file. The source template is `toolkit/content/license.html.mako`; `toolkit/content/moz.build` generates `license.html` from the collected `licenses.json` data. Therefore the earlier 404 for `toolkit/content/license.html` was not evidence that the license notices were missing.

Shared notice texts and declarations are in `toolkit/content/licenses/`, especially `moz.build` and the referenced notice text files. Mozilla's build metadata also declares notices near the code they cover using `LICENSES` and `LICENSED_UNDER`. These declarations feed the user-visible `about:license` page and the CycloneDX SBOM generated by `./mach sbom`. The source tree includes multiple license families; it is incorrect to assume every component is MPL-2.0.

Official documentation:
- https://firefox-source-docs.mozilla.org/mozbuild/vendor/licensing.html
- https://firefox-source-docs.mozilla.org/build/buildsystem/mozbuild-symbols.html

### Fenix Android-specific license handling

At the pinned revision, `mobile/android/fenix/app/build.gradle` applies Google's OSS Licenses Gradle plugin only when `MOZILLA_OFFICIAL` is enabled and the `android-lint` property is absent. This is a shipping-build path, not proof that every local Artifact Mode debug APK will contain the complete generated notice screen. Fenix's Gradle version catalog is centralized at the repository root in `gradle/libs.versions.toml`, imported by `mobile/android/fenix/settings.gradle`.

The Fenix source-level notice inventory and the Android resolved Gradle dependency graph are separate audit inputs. Once the source checkout/build environment exists, inspect the actual app configurations with Gradle's dependency reports and use `dependencyInsight` for dependencies that need tracing. Do not treat the version catalog alone as the final list of packaged runtime libraries.

Official Gradle reference: https://docs.gradle.org/current/userguide/viewing_debugging_dependencies.html

### GeckoView Artifact Mode caveat

Artifact Mode downloads prebuilt GeckoView/native artifacts. The source-tree `about:license` declarations and `./mach sbom` are important inputs, but they must not be assumed to fully describe every separately downloaded Android binary artifact or every Maven/AAR dependency shipped in the APK. Before distribution, collect and preserve the license/notice material associated with the exact GeckoView artifact revision and the resolved Android runtime dependencies, then verify the resulting APK's user-visible notices.

### Audit status

- [x] Locate the actual checked-in license template and explain the generated `toolkit/content/license.html` path.
- [x] Identify Mozilla's `LICENSES` / `LICENSED_UNDER` notice declarations and `./mach sbom` workflow.
- [x] Identify Fenix's conditional Google OSS Licenses plugin and central Gradle version catalog.
- [ ] Inspect the complete resolved runtime dependency graph after source checkout and Gradle configuration.
- [ ] Verify license notices for the exact GeckoView Artifact Mode binaries and other packaged AAR/JAR/native components.
- [ ] Verify the final APK exposes all required notices.

This is a source-level audit update, not a legal opinion and not a claim that the final APK's license obligations have already been fully verified.
