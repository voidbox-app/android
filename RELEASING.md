# Releasing Voidbox

## Versions

Voidbox has its own [semantic version](https://semver.org) in the `VERSION` file; the build derives
`versionCode` from it. The number says what changed:

- **patch** (1.1.0 → 1.1.1): fixes only;
- **minor** (1.1.0 → 1.2.0): new features, everything that worked keeps working;
- **major** (1.2.0 → 2.0.0): changes that are not compatible, such as a data migration or a
  dropped Android version.

A build meant for testing before a release gets a suffix, `1.2.0-beta.1`, and is published as a
GitHub pre-release.

## Making a release

1. Every change for the release is squash-merged into `master` through a pull request, and CI
   is green.
2. A pull request bumps `VERSION` and adds the release notes to `CHANGELOG.md`; merge it. The
   release description on GitHub is taken from this version's section in `CHANGELOG.md`.
3. Run **Actions → Release → Run workflow** (or `gh workflow run release.yml`). It builds the
   release APK from `master`, signs it with the Voidbox key and publishes the release
   `v<VERSION>` with `voidbox-<VERSION>.apk` and its `.sha256` checksum. A version that already has
   a release is not rebuilt.

   A regular release (not a pre-release) also updates the project board: every issue in its
   **Release** column gets the milestone `<VERSION>` and moves to **Done**.
4. Install the published APK on a phone and check that it starts and opens a vault.

The APK is signed with one key for every channel, so users can move between GitHub, F-Droid and
Google Play without reinstalling. The repository secrets `VOIDBOX_KEYSTORE_B64` and
`VOIDBOX_KEYSTORE_PASSWORD` hold it; the keystore itself is never committed.

The board is updated with the repository secret `PROJECT_TOKEN`, a token that can write to the
organization's projects. Without it the release is published and the board is left as it is.

## Following Cryptomator

Voidbox is based on [Cryptomator for Android](https://github.com/cryptomator/android) and
uses its cryptographic implementation and vault format without modification. Voidbox does
not introduce its own cryptographic mechanisms.

Voidbox is developed as an independent project. Cryptomator releases are not merged in full;
upstream changes are integrated selectively and with a delay.

When Cryptomator publishes a new version:

1. **Review and prioritise.** Review the changes and decide which to integrate, defer or skip.
   Priority is given to security fixes and changes to cryptographic components and the vault
   format. Other changes are considered according to the project's development priorities.
   Changes to components removed from Voidbox are skipped.
2. **Port.** Integrate each change through a separate pull request referencing the original
   Cryptomator pull request or commit. Use `git cherry-pick -x` where the code matches upstream;
   otherwise, port the change manually.
3. **Verify.** Apply the standard testing requirements: run the unit tests and verify the
   affected functionality on a device or emulator.

The [`UPSTREAM_TAG`](UPSTREAM_TAG) file records the base Cryptomator version. It is updated
only when the codebase moves in full to a new Cryptomator base version, not when individual
changes are integrated.

The `master` branch is never rebased onto Cryptomator.
