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

1. Squash-merge all changes for the release into `develop` through pull requests. Ensure CI passes.
2. Update `VERSION` and `CHANGELOG.md` through a pull request to `develop`. The GitHub release
   description is taken from the corresponding changelog section.
3. Merge `develop` into `master` through a pull request using a merge commit, never a squash merge.

   During beta testing: squash-merge fixes and updates to `VERSION` and `CHANGELOG.md` directly
   into `master`, then merge `master` back into `develop` with a merge commit. Do not merge
   `develop` into `master` between the first beta and the stable release. This process replaces
   steps 1–3.
4. Run **Actions → Release → Run workflow** (or `gh workflow run release.yml`).

   The workflow builds the APK from `master`, signs it with the Voidbox key and publishes
   `v<VERSION>` with `voidbox-<VERSION>.apk` and its `.sha256` checksum. Already published versions
   are skipped.

   The workflow also updates the project board:

   * **To release** — merged issues not yet included in a published build.
   * **Beta** — issues included in a pre-release.
   * **Done** — issues included in a stable release, with the `<VERSION>` milestone.

   Issues not included in the build remain unchanged. Issues fixed directly in `master` are closed
   unless GitHub has already closed them when merging `master` back into `develop` through a
   closing keyword (`Fixes #N`) in the squash commit.

   If the board update fails, re-run the failed job from the same workflow run. The release remains
   published, and a new run would skip both the release and the board update.
5. Install the published APK on a phone and verify that the app starts and opens a vault.

All distribution channels use the same signing key, allowing users to switch between GitHub,
F-Droid and Google Play without reinstalling. The keystore and its password are stored in the
repository secrets `VOIDBOX_KEYSTORE_B64` and `VOIDBOX_KEYSTORE_PASSWORD`. The keystore itself is
never committed.

The board update requires `PROJECT_TOKEN` with write access to the organization's projects. Without
it, the release is published but the board remains unchanged.

## Following Cryptomator

Voidbox is based on [Cryptomator for Android](https://github.com/cryptomator/android) and uses its
cryptographic implementation and vault format without modification. Voidbox does not introduce its
own cryptographic mechanisms.

Voidbox is developed independently. Upstream changes are integrated selectively and with a delay
rather than merging entire Cryptomator releases.

When Cryptomator publishes a new version:

1. **Review.** Decide which changes to integrate, defer or skip. Security fixes and changes to
   cryptographic components and the vault format take priority. Other changes are evaluated against
   Voidbox's development priorities. Changes to removed components are skipped.
2. **Port.** Integrate each change through a separate pull request referencing the original
   Cryptomator pull request or commit. Use `git cherry-pick -x` where possible; otherwise, port the
   change manually.
3. **Verify.** Run unit tests and verify the affected functionality on a device or emulator.

The [`UPSTREAM_TAG`](UPSTREAM_TAG) file records the base Cryptomator version. It is updated only
when the entire codebase moves to a new upstream version, not when individual changes are
integrated.

The `master` branch is never rebased onto Cryptomator.
