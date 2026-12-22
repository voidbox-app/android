<p align="center">
  <img src="docs/icon.svg" width="112" height="112" alt="">
</p>

<h1 align="center">Voidbox</h1>

<p align="center">
  <b>Open-source personal digital vault for Android.</b>
</p>

<p align="center">
  <a href="https://github.com/voidbox-software/voidbox-android/releases/latest"><img src="https://img.shields.io/github/v/release/voidbox-software/voidbox-android?label=release&color=2357C6" alt="Latest release"></a>
  <a href="https://github.com/voidbox-software/voidbox-android/actions/workflows/ci.yml"><img src="https://github.com/voidbox-software/voidbox-android/actions/workflows/ci.yml/badge.svg?branch=master" alt="CI"></a>
  <a href="https://github.com/voidbox-software/voidbox-android/actions/workflows/ci.yml"><img src="https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/voidbox-software/voidbox-android/badges/coverage.json" alt="Test coverage"></a>
  <a href="LICENSE.txt"><img src="https://img.shields.io/github/license/voidbox-software/voidbox-android?color=2357C6" alt="License: GPLv3"></a>
</p>

<p align="center">
  <a href="https://github.com/voidbox-software/voidbox-android/releases/latest"><b>Download for Android</b></a>
  &nbsp;·&nbsp;
  <a href="#features">Features</a>
  &nbsp;·&nbsp;
  <a href="PRIVACY.md">Privacy</a>
</p>

Voidbox is an open-source personal digital vault for Android. It keeps files encrypted, both their contents and their names, and lets you organise them and work with their contents directly inside the app. The encrypted files can be stored on the device or in the cloud.

Voidbox is built on the cryptographic architecture of [Cryptomator](https://github.com/cryptomator). The application is free, distributed under the [GPLv3](LICENSE.txt), requires no registration, contains no ads and does not collect user data.

## Interface

<p align="center">
  <img src="docs/screenshots.png" width="900" alt="Voidbox screens: the vault list, a folder shown as a grid, the same folder shown as a list, and a photo in full screen">
</p>

<p align="center">
  <img src="docs/how-it-works.gif" width="900" alt="Unlocking a vault, browsing files with thumbnails and playing a video from the cloud">
</p>

## Project goal

The goal of Voidbox is to build a personal digital vault that combines the highest achievable level of confidentiality and security with accessibility to everyone.

Modern cloud services have largely solved the problems of data availability and storage, but not the problem of confidentiality. A compromised account, a lost device or unauthorised access to the storage infrastructure can still lead to the disclosure of personal information.

Voidbox focuses not on where data is stored, but on how it is stored and processed. The confidentiality of data should not depend on the chosen storage location or on trust in its provider.

The project is developing towards a self-contained environment in which users can not only store their data in encrypted form but also work with it, while keeping its presence in unencrypted form outside the vault to a minimum.

## Principles

* **Proven cryptography.** Voidbox relies on Cryptomator's cryptographic implementation. The project does not develop encryption mechanisms of its own and remains compatible with the original vault format.
* **Minimisation of unencrypted data.** The project aims to prevent decrypted file contents from being saved to persistent storage and to limit how long they remain in device memory.
* **Control over data.** Decrypted files may leave the application only through explicit user action.
* **Network transparency.** Network communication is limited to the storage services the user has chosen. The app contains no telemetry, no analytics and no automatic crash reporting. See [PRIVACY.md](PRIVACY.md) for details.
* **Provider independence.** Users decide for themselves where their data is stored. The app does not tie vaults to any particular cloud service.
* **Openness.** The source code is available for independent study, verification and audit.
* **Security first.** Security takes precedence over backward compatibility. The minimum required Android version will be raised as the project and the platform's security mechanisms evolve.

## Features

* Creating and managing encrypted vaults.
* Compatibility with the Cryptomator vault format.
* Support for local storage, Nextcloud, WebDAV and S3-compatible services.
* Built-in viewing of images, video, audio and PDF files.
* Built-in text file editor.
* Streaming media playback with in-memory decryption. If the server does not support partial downloads, the whole file is downloaded.
* Offline access, with files kept in encrypted form.
* Vault contents shown as a list or a grid.
* Automatic upload of photos and videos.
* Biometric authentication using Android Keystore.
* Automatic vault locking.

Support for more cloud services is planned. For services without direct integration, third-party clients that synchronise local folders can be used.

## Voidbox and Cryptomator

Voidbox is based on [Cryptomator for Android](https://github.com/cryptomator/android), an open-source project with a long development history and an [independent audit of its cryptographic libraries](https://cryptomator.org/audits/2017-11-27%20crypto%20cure53.pdf) (Cure53, 2017).

Voidbox preserves Cryptomator's original encryption mechanisms and vault format without modifying its cryptographic implementation. File contents are protected using AES-256 encryption, while file and directory names are encrypted using AES-SIV. Further technical details are available in the [Cryptomator security architecture](https://docs.cryptomator.org/security/architecture/).

The main focus of Voidbox development is building functionality around the existing cryptographic architecture: working with vault contents directly inside the app, extending file handling capabilities, and minimising the presence of unencrypted data on the device.

Changes from the original project are integrated selectively and with a delay relative to upstream. Priority is given to security fixes and to changes in the cryptographic components and the vault format. The base Cryptomator version is specified in the [UPSTREAM_TAG](UPSTREAM_TAG) file.

Voidbox is an independent project and is not affiliated with Skymatic GmbH. Cryptomator is a trademark of Skymatic GmbH.

## Installation

Voidbox is available for Android 11 and later.

| Source | Description |
|---|---|
| [GitHub Releases](https://github.com/voidbox-software/voidbox-android/releases/latest) | Signed APKs with SHA-256 checksums |
| [Obtainium](https://obtainium.imranr.dev) | Installation and automatic updates directly from GitHub: [Add to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/voidbox-software/voidbox-android) |
| F-Droid | Publication planned |

## For developers

Building the project requires JDK 21 and the Android SDK. No additional API keys are needed.

Build the app:

```bash
./gradlew :presentation:assembleDebug
```

Run the unit tests and generate a coverage report:

```bash
./gradlew :presentation:koverXmlReportDebug
```

### Verifying release signatures

Official Voidbox builds are signed with a certificate that has the following SHA-256 fingerprint:

```
4ddc28a5aaac5f276996d02205185bc34945a90467d35945ba854165bcbe0ca3
```

To verify an APK signature, use:

```bash
apksigner verify --print-certs voidbox-<version>.apk
```

APK checksums are published with each release.

## Contributing

The project is open to community contributions. Feature proposals, bug fixes, and improvements to the architecture, documentation and test coverage are welcome.

Contribution guidelines are in [CONTRIBUTING.md](CONTRIBUTING.md).

Vulnerabilities should be reported privately, as described in the project's security policy: [SECURITY.md](SECURITY.md).

## License

Voidbox is distributed under the [GNU General Public License v3.0](LICENSE.txt).
