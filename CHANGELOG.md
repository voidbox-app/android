# Changelog

All notable changes to Voidbox. Versions follow [semantic versioning](https://semver.org).

## 2.1.1 – 2026-12-24

### Security

- Password fields no longer expose hidden text through accessibility services or accessibility
  text searches. Previously, accessibility services could read vault passwords during entry, as
  well as stored WebDAV passwords and S3 keys when editing a connection.

### Changed

- Screen readers no longer read hidden passwords, including stored WebDAV passwords and S3 keys.

## 2.1.0 – 2026-12-23

### Security

- A log file is kept only while debug mode is on. Turning debug mode off deletes the log; logs
  of earlier versions are deleted on the first start after the update.
- "Send log file" is available only while debug mode is on.
- Debug mode and turning off "Block screenshots" or "Block app when obscured" take effect only
  after a warning is confirmed.

### Added

- A "Danger zone" section in Settings with "Block screenshots", "Block app when obscured" and
  "Debug mode".
- While debug mode is on, every screen shows a warning that actions are being recorded.
- A summary after a multi-file upload: the files that were not uploaded and the reason for each.
- A progress indicator while a vault is prepared for unlocking.

### Improved

- A multi-file upload continues after a file that fails.
- WebDAV and S3 requests interrupted by a loss of network are repeated when the network returns.
- Auto upload with "Only on Wi-Fi" checks the connection before each file.
- The share screen, the auto upload vault chooser and biometric settings keep their state on
  rotation.

### Changed

- Website, support and license links in Settings now point to the new project repository:
  github.com/voidbox-software/android.
- Updated contact addresses: security@voidbox.software for vulnerability reports and
  hi@voidbox.software for general enquiries.

### Fixed

- The app appearing frozen between a tap on a vault and the unlock prompt.
- Uploaded files not showing in the folder after another file of the same upload failed.
- Excessive progress logging during uploads and downloads in debug mode, which displaced useful
  diagnostic entries.

## 2.0.1 – 2026-12-15

### Fixed

- An APK packaging issue that caused Google Play Protect to block installation.
- The APK size has been reduced from 44.8 MB to 22.6 MB by compressing DEX files.

## 2.0.0 – 2026-12-15

### Compatibility

- The minimum supported Android version has been raised to Android 11 (API 30).
- The offline storage mechanism has been changed. After updating from version 1.1.x, files for
  offline access must be selected again.
- Support for Cryptomator Hub has been discontinued. Password-protected vaults remain compatible.
- WebDAV authentication across different hosts is no longer supported. For servers that redirect
  authentication to another host, the connection must be configured with the destination URL.

### Security

- Thumbnails use the vault's cryptographic mechanisms and are available only after the vault is
  unlocked. Thumbnails from previous versions are automatically deleted and regenerated.
- Protection of credentials during authentication and redirect handling for Nextcloud and WebDAV
  has been strengthened.
- A warning about the use of an unencrypted HTTP connection has been added to the WebDAV setup.
- File viewers and editors close automatically when the vault is locked.
- The text editor's temporary files are deleted as soon as saving is complete.
- Inconsistencies in applying the screenshot and overlay protection settings have been resolved.

### Added

- Grid view mode for files.
- Support for animated GIF and WebP.
- Support for Ultra HDR on compatible devices running Android 14 and later, except for images whose
  metadata specifies a rotation.
- Support for the Display P3 wide colour gamut.
- Choice of how to view images that exceed the size permitted for standard viewing.
- Support for local network access permissions on Android 17.

### Improved

- Management of offline copies when files are edited, renamed, moved or deleted.
- Nextcloud connection management and handling of re-authentication.
- Application of changed connection settings without restarting the app.
- Navigation when choosing folders and moving files.
- Zooming of images and PDF documents.
- Colour reproduction quality when viewing images.
- Diagnostics of WebDAV connection errors.
- Descriptions of the security settings.
- Licence information for third-party libraries.

### Fixed

- Errors when creating, adding and unlocking Nextcloud vaults.
- Handling of cancelled authentication and repeated sign-in to Nextcloud.
- Validation of WebDAV and S3 connection settings.
- Updating of trusted self-signed WebDAV certificates.
- Resumption of automatic photo upload after re-authentication.
- Stability and correctness of image loading when browsing large folders.
- Thumbnail display while scrolling.
- Handling of image deletion errors.
- Behaviour of the interface and file operations when the screen orientation changes.

### Removed

- Handling of `cryptomator://` URIs and of links to the Cryptomator licences page.
- Request for a separate system font for emoji.
- Support for Cryptomator Hub.

## 1.1.1 – 2026-10-09

### Changed

- Releases are signed with a new Voidbox key. If you installed 1.1.0, uninstall it before
  installing 1.1.1 and add your vaults again; later versions update in place.

### Fixed

- The status bar and notifications show the Voidbox lock instead of the old robot icon.
- Opening a folder shows the loading indicator only when the listing is slow, in the middle of
  the screen.

## 1.1.0 – 2026-10-07

### Changed

- Latch is now called Voidbox and installs as a new app (`com.vesmirov.voidbox`); add your vaults
  again once after installing it.
- New icon with a keyhole.

### Added

- Video and audio in a vault play straight from the cloud, decrypted in memory, without a download
  first (setting *Play without downloading*).
- Video thumbnails from a frame about 12 % into the video, skipping blank frames (setting *Video
  thumbnails*, off by default); thumbnails pause while a video plays.
- *Keep offline* keeps a vault file on the device, encrypted, and opens it without a connection.
- Back arrow and the parent path in the toolbar of vault folders.

### Fixed

- Folder transitions slide instead of showing both lists on top of each other.
- On Android 16, Back ends selection mode instead of closing the vault and goes one folder up when
  choosing a folder.
- On Android 16, the text editor asks about unsaved changes on Back again.
- On Android 16, closing the unlock prompt with Back no longer leaves the app unresponsive.
- WebDAV uploads no longer fail when the server has closed an idle connection.
- The file name in the image viewer is readable in the light theme.
- The dark theme shows the same icons as the light theme.

## 1.0.4 – 2026-10-06

### Changed

- The vault list, file browser and settings keep their state across screen rotation.
- A vault folder shows its last listing at once while it reloads.
- Cancelling a WebDAV upload stops it at once; the app waits up to ten minutes for the server to
  store a large file.

## 1.0.3 – 2026-10-05

### Changed

- Links in the settings point to the project's repository.

## 1.0.2 – 2026-10-05

### Changed

- Player: a tap toggles the controls, a fullscreen button, no previous and next buttons.

## 1.0.1 – 2026-10-05

First release, then called Latch, based on Cryptomator for Android 2.0.1.

### Added

- Material 3 design, Latch name and icon.
- Nextcloud with sign-in through the browser.
- Built-in viewers for video, audio and PDF; image thumbnails stored encrypted.
- No license check: all features are available.

Builds before 1.0.1 were personal test builds.
