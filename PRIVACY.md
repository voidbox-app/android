# Privacy policy

Voidbox does not collect user data. It contains no analytics, advertising or automatic crash reporting and does not require a Voidbox account. No data is automatically sent to the developers. The app does not check for updates.

## Network

Voidbox connects only to storage services configured by the user: Nextcloud, WebDAV and S3-compatible services. Vaults can also be stored in a local folder on the device.

For Nextcloud authentication, Voidbox opens the server's sign-in page in the user's browser.

Files are encrypted on the device before upload and decrypted on the device after download. The storage provider can see the encrypted files, their sizes and the timing of read and write operations. During media playback and video thumbnail generation, the provider can also see which parts of a file are read.

## Data on the device

Voidbox stores the following data in its private application storage:

- The list of vaults and storage connections. Credentials and access keys for storage services are encrypted using a key stored in Android Keystore.
- Vault passwords, only when biometric unlock is enabled. They are encrypted using a Keystore key that requires fingerprint or facial authentication.
- Thumbnails, encrypted using the same encryption mechanisms as the files in their respective vaults.
- Files selected for offline access, stored in their encrypted form as received from the storage provider.
- Downloaded files cached in encrypted form. The download cache can be cleared using **Clear cache** in the app settings.

When a file is opened in a viewer that requires a file on disk, a temporary decrypted copy is stored in the app's private cache. These copies are deleted when all vaults are locked. On app startup, decrypted copies older than five hours are also deleted.

During streaming playback, video and audio are decrypted in memory without creating a decrypted copy on disk.

Android backups of the app are disabled.

## Sharing and exporting files

A decrypted copy is made available to another app only through explicit user action: sharing a file, exporting it or opening a file type that Voidbox does not support internally.

The **Workaround opening Microsoft files** option in the app settings is disabled by default. When enabled, files in Microsoft formats are opened using a decrypted copy in a publicly accessible media folder on the device; the copy is deleted when the user returns to Voidbox.

## Logs

By default, Voidbox keeps no log. A log file is written to the app's private storage only while **Debug mode** is on. Debug mode is off until the user turns it on in the app settings and confirms a warning.

While debug mode is on, the log records server addresses and user names, the path of each vault's folder on the server, names and paths of files and folders, including those inside vaults, error texts, and when each screen was opened. Passwords and file contents are not recorded.

The log is not sent automatically. It can be shared manually using **Send log file**, which is available only while debug mode is on. Turning debug mode off deletes the log, including the copy prepared for sending.

## Permissions

- **Internet access and network state:** to connect to configured storage services and support the Wi-Fi-only setting.
- **Local network (Android 17 and later):** to connect to servers on the local network.
- **Photos and videos:** only for automatic photo upload, when enabled.
- **Notifications and foreground service:** to keep vaults unlocked and complete uploads in the background.
- **Biometrics:** for biometric unlock.
- **Start at boot:** to resume automatic photo upload after a device restart.
- **Install packages:** only to open an APK stored in a vault using the system package installer.

## Contact

hi@voidbox.software
