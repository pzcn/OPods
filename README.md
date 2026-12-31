<p align="center">
  <img src="docs/images/opods.svg" width="104" alt="">
</p>
<h1 align="center">OPods</h1>
<p align="center">An open-source Android app for OPPO and OnePlus earbuds.</p>
<p align="center">
  <strong>English</strong> · <a href="README.zh-CN.md">简体中文</a>
</p>

<p align="center">
  <a href="https://github.com/pzcn/OPods/actions/workflows/android.yml"><img src="https://github.com/pzcn/OPods/actions/workflows/android.yml/badge.svg?branch=main" alt="Android Build"></a>
  <a href="https://github.com/pzcn/OPods/actions/workflows/tests.yml"><img src="https://github.com/pzcn/OPods/actions/workflows/tests.yml/badge.svg?branch=main" alt="Tests"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--only-2563eb" alt="GPL-3.0-only"></a>
</p>

OPods lets you switch noise control modes, tune the sound and manage multipoint connections from your phone. It talks directly to your earbuds over Bluetooth. Everyday earbud controls require no vendor account, root access or Shizuku.

<p align="center">
  <img src="docs/images/compose-x3-en.png" width="31%" alt="Enco X3 dashboard with noise control and multipoint">
  <img src="docs/images/compose-controls-en.png" width="31%" alt="Controls available on the Enco X3">
  <img src="docs/images/compose-clip2-en.png" width="31%" alt="Enco Clip2 dashboard in dark mode">
</p>
<p align="center"><sub>OPods running with simulated Enco X3 and Clip2 data and custom dashboard layouts.</sub></p>

## Get started

**Android 8.0 or later · ARM64**. Available in English and Simplified Chinese.

1. Open the [latest stable release](https://github.com/pzcn/OPods/releases/latest) and install the ARM64 APK under **Assets**. [Pre-releases](https://github.com/pzcn/OPods/releases) are available for testing.
2. Pair and connect your earbuds in Android's Bluetooth settings.
3. Open **My earbuds** in OPods, tap **Add earbuds** and select the paired device. Allow **Nearby devices** if prompted.

Release candidates such as `1.0.0-rc1` use the same app ID and signing certificate as stable builds. Back up your data before upgrading. [Development builds](https://github.com/pzcn/OPods/actions/workflows/android.yml?query=branch%3Amain) include a commit ID in the filename. Packages starting with `OPods-preview-` install as a separate app.

The [device catalog](docs/DEVICES.md) lists 92 candidate product IDs. Controls depend on the model, firmware and responses from your earbuds. Hardware testing focuses on the Enco X3 and Enco Clip2.

## Features

- **Dashboard** · The **Listening & battery** card shows today’s listening time and 24-hour battery history for each earbud and the case. Tap either section for details. Each pair has its own layout.
- **Sound and controls** · Adjust noise cancellation, transparency, EQ, spatial audio and gestures where supported.
- **Bluetooth audio** · On Android 13 and later, view the negotiated A2DP codec and save per-device settings where available. OPods checks authorized Shizuku access first, then companion access. Reapplying settings on reconnect is optional.
- **Android integration** · Use Quick Settings tiles, widgets and notification actions. With Shizuku 13+, Android 13 and later can display earbud and case battery levels. Compatible Android 16+ systems can also show native controls in Bluetooth device details.
- **Listening and posture** · Review listening history, play white noise with a timer and track posture on supported models.
- **Appearance** · Choose Material 3 Expressive or Miuix, with light and dark themes, custom colors and app icons.

## Data and backups

OPods keeps device settings and history on your phone. It can download device catalogs, artwork and sounds. A local `.opods` backup is **unencrypted**. Optional WebDAV backups are encrypted on the phone and uploaded only when you request a backup. Neither format includes Android Bluetooth pairing keys.

## Development

The Android app uses Kotlin and Jetpack Compose. A Rust library handles the earbud protocol through JNI. See the [build guide](docs/BUILD.md) for the toolchain, tests and APK signing.

```sh
rustup target add aarch64-linux-android
cargo test --workspace --locked
bash android/gradlew -p android :app:assembleDebug
```

Further reading in Chinese · [User guide](docs/GUIDE.zh-CN.md) · [Architecture](docs/ARCHITECTURE.md) · [Protocol](native/README.md) · [Project status](docs/STATUS.md) · [Roadmap](docs/ROADMAP.md) · [Backlog](docs/TODO.md)

When [reporting a problem](https://github.com/pzcn/OPods/issues), include your earbud model, firmware, phone, Android version and steps to reproduce. Remove Bluetooth addresses and other identifying details from logs.

## License and credits

© PedroZ · [GPL-3.0-only](LICENSE). [Android](licenses/android.txt), [Rust](licenses/rust.txt) and [Filament](licenses/filament.txt) dependencies retain their respective licenses.

Thanks to [HeyMelody for Windows](https://github.com/swift-lee/heymelody-windows), [Miuix](https://github.com/compose-miuix-ui/miuix), [PrismUI](https://github.com/chen08209/prism_ui) and its [Compose port](https://github.com/xiaomianguan/prismui-compose). OPods is an independent project unaffiliated with OPPO or OnePlus. Trademarks and product imagery belong to their respective owners.
