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
2. A pull request bumps `VERSION` and adds the release notes to `CHANGELOG.md`; merge it.
3. Run **Actions → Release → Run workflow** (or `gh workflow run release.yml`). It builds the
   lite release APK from `master`, signs it with the Voidbox key and publishes the release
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

Voidbox is based on [cryptomator/android](https://github.com/cryptomator/android); the Cryptomator
version it is built on is recorded in `UPSTREAM_TAG`. Voidbox changes a large part of the app, so
a Cryptomator update can conflict with it or merge cleanly and still break it. Updates are
never taken over automatically; Voidbox follows Cryptomator with a delay.

When Cryptomator publishes a new version:

1. **Decide.** Read its release notes. Security fixes are always taken over; features only if
   Voidbox wants them; changes to parts Voidbox has removed are skipped.
2. **Merge on a branch.** From `master`, on a branch `upstream/<tag>`:

   ```bash
   git fetch upstream tag <tag> --no-tags
   git merge --no-ff <tag> -m "Merge Cryptomator <tag>"
   ```

   Resolve conflicts in favour of Voidbox's behaviour, then write the tag into `UPSTREAM_TAG`.
3. **Check.** Run the unit tests, then use the app on a phone or an emulator: unlock a vault,
   browse, upload, download, open images, video, audio and PDF, thumbnails, offline copies,
   Nextcloud sign-in.
4. **Pull request** listing what came in and what was checked, with screenshots. Merge it with
   a merge commit, never squash: squashing drops Cryptomator's history and makes every later
   update conflict.
5. **Release** as `-beta.N` first; after a check on a real device, as a regular release.

`master` is never rebased onto Cryptomator. When a full merge stops being practical, individual
fixes are ported with `git cherry-pick -x <commit>`, which records the Cryptomator commit they
come from.
