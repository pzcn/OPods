# Building OPods

[English](../README.md) · [中文首页](../README.zh-CN.md) · [Architecture](ARCHITECTURE.md) · [Android workflow](../.github/workflows/android.yml) · [Test workflow](../.github/workflows/tests.yml)

## Requirements

Run commands from the repository root. The Gradle wrapper is included. For versioned builds, clone the full Git history and tags.

| Tool | Version or component |
| --- | --- |
| JDK | 21, with `JAVA_HOME` set |
| Android SDK | `platforms;android-37.2` and `build-tools;37.0.0`, with `ANDROID_HOME` set |
| Android NDK | `ndk;30.0.16248370` |
| Rust | Stable with Cargo, Clippy and the `aarch64-linux-android` target |
| Python | Python 3 for versioning and its tests |

The [CI setup](../.github/actions/setup-android/action.yml) and [app build script](../android/app/build.gradle.kts) define the current tool versions. The first build downloads dependencies and the first Robolectric run downloads its Android runtime.

## Build and test

```sh
rustup target add aarch64-linux-android
rustup component add clippy
cargo test --workspace --locked
cargo clippy --workspace --all-targets --locked -- -D warnings
python3 -m unittest discover -s scripts -p test_android_version.py
bash android/gradlew -p android :app:testDebugUnitTest :app:assembleDebug
```

On Windows, use `python` and replace `bash android/gradlew` with `.\android\gradlew.bat`. Gradle builds the ARM64 Rust library before packaging the APK. For UI tests it also runs the host-side [snapshot generator](../native/engine/examples/ui_snapshot.rs).

The debug APK is at `android/app/build/outputs/apk/debug/app-debug.apk`. It uses the **same application ID as the official app** with a local debug certificate. Use the isolated preview build below if the official app is installed.

## Install a separate preview

```sh
OBUDS_PREVIEW=true bash android/gradlew -p android :app:assembleRelease
```

In PowerShell, set the variable for the duration of the build.

```powershell
$previous = $env:OBUDS_PREVIEW
try {
    $env:OBUDS_PREVIEW = 'true'
    .\android\gradlew.bat -p android :app:assembleRelease
} finally {
    $env:OBUDS_PREVIEW = $previous
}
```

Install `android/app/build/outputs/apk/release/app-release.apk`. Its application ID is `dev.pedroz.opods.preview`. It uses the local debug key and has separate settings, devices and history. Independently built preview packages may have different certificates.

## Reproduce the screenshots

[ReadmeScreenTest](../android/app/src/test/kotlin/dev/pedroz/opods/ReadmeScreenTest.kt) renders the actual Compose screens with simulated device data. It checks both languages without requiring an emulator or a Bluetooth connection.

```sh
OPODS_CAPTURE_DIR="$PWD/build/readme" bash android/gradlew -p android \
  :app:testDebugUnitTest --rerun --tests '*ReadmeScreenTest'
```

Use an absolute output directory. Review the six PNGs before copying them into [docs/images](images/). The emulator-free tests use custom layouts to show different controls. They do not verify device compatibility or live sensor readings.

## CI, signing and versions

- [Android Build](https://github.com/pzcn/OPods/actions/workflows/android.yml) produces an ARM64 artifact and checks the package identity, native library and signing certificate. Sign in to GitHub to [download a workflow artifact](https://docs.github.com/en/actions/managing-workflow-runs-and-deployments/managing-workflow-runs/downloading-workflow-artifacts). Artifacts can expire.
- [Tests](https://github.com/pzcn/OPods/actions/workflows/tests.yml) runs separately. Check both workflow results for the commit you intend to install.
- Without preview mode, a local release build produces `app-release-unsigned.apk` for `dev.pedroz.opods`. Only trusted builds on `main` can use the configured signing key. Pull requests build isolated previews.
- Maintainers use `OBUDS_KEYSTORE`, `OBUDS_STORE_PASSWORD`, `OBUDS_KEY_ALIAS` and `OBUDS_KEY_PASSWORD` as Actions secrets, plus the certificate fingerprint in `OBUDS_CERT_SHA256`. [Signing setup](../scripts/setup_signing.py) is for the initial repository setup only. Keep private keys, credentials and backups outside the repository and build artifacts.

[android_version.py](../scripts/android_version.py) reads [VERSION](../VERSION), first-parent history and release tags. A development filename includes the short commit ID, for example `OPods-0.16.1-d6d86f2-arm64.apk`. The preview prefix is `OPods-preview-`. Version codes keep increasing across tags, with odd codes for development builds and even codes for signed candidates and stable builds.

To build a signed APK, run **Android Build** on `main` with a `release_version` such as `1.0.0-rc1` or `1.0.0`. Use a new commit for each candidate and the stable release so the Android version code increases. Check the workflow revision, tests, package and signing certificate before tagging that commit. The workflow does not create a tag or publish a GitHub Release. Mark candidates as pre-releases when publishing.
