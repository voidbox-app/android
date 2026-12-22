# Contributing to Voidbox

Please follow the [Code of Conduct](.github/CODE_OF_CONDUCT.md).

## Reporting a bug or asking for a feature

Open an [issue](https://github.com/voidbox-software/android/issues/new/choose) with the matching template. For a bug, include the Voidbox and Android versions, the cloud you use and the steps to reproduce. Security issues go through [SECURITY.md](SECURITY.md), not public issues.

An issue found while reviewing the code: what happens in one paragraph, numbered steps, then `Cause:` and `Expected:`, each one sentence or a short paragraph. Measurements, logs and code walkthroughs go into a comment, not the description.

## Pull requests

1. Open an issue first for anything bigger than a small fix, so the change can be agreed on.
2. Branch from `develop` as `<type>/<issue>-<topic>`, where the type is `feat`, `fix`, `docs`, `chore` or `ci`: `fix/42-folder-spinner`. Without an issue, put `ni` in place of the number: `fix/ni-folder-spinner`. Release branches use `release/<version>`. A fix for something found in a beta branches from `master` and goes into `master`, which is then merged back into `develop`.
3. Use one branch and one pull request per task. Keep distinct changes within the same task in separate commits.
4. Keep CI green: it runs the unit tests and builds the APK. Follow the testing requirements below.
5. For anything visible, attach screenshots and identify the device or emulator used for verification.
6. Pull requests are squash-merged into `develop` by default: the title and description become the commit message. Write the title in the imperative. If a pull request contains several independent changes in separate commits, a maintainer may use a merge commit to preserve them individually in the history. `develop` and `master` are always merged into each other with a merge commit, never a squash: a squash makes the two histories diverge.
7. Follow the pull request description template: `Why`, `What`, a `Test:` line, `Fixes #N`, and `Not here:` for what is left out on purpose.

Cryptomator releases are not merged in full, and `upstream/<tag>` branches are no longer used. Port individual upstream changes through standard pull requests, referencing the original Cryptomator pull request or commit in the description. See [RELEASING.md](RELEASING.md).

## Code

- Architecture and coding conventions: [CONVENTIONS.md](CONVENTIONS.md).
- Follow the style of the surrounding code; reformat with Android Studio using the project code style in `.idea/codeStyles`.
- Comment only what the code cannot say: a non-obvious reason, constraint or trap. Describe behaviour without referencing specific Android versions in comments.
- Do not introduce custom cryptographic mechanisms, including keys, key derivation methods, ciphers or vault formats. Use Cryptomator's cryptographic implementation as it is used in Cryptomator. Changes in this area require prior discussion in an issue before they can be accepted.
- Add or update all user-facing strings in all seven interface languages: English (`values/strings.xml`), Russian (`values-ru-rRU`), Ukrainian (`values-uk-rUA`), German (`values-de-rDE`), French (`values-fr-rFR`), Spanish (`values-es-rES`) and Simplified Chinese (`values-zh-rCN`).
- Voidbox supports Android 11 (API 30) and later. Code required solely for older Android versions is not accepted.

## Building and testing

JDK 21 and the Android SDK are required.

Test key behaviour: failures that are visible to users or affect data or security, including encryption, credential handling, vault locking, loss or substitution of file contents, and crashes. Tests that merely assert string wording, line breaks, constants copied from the implementation, getters or call order are not accepted.

```bash
./gradlew :presentation:assembleDebug            # debug APK
./gradlew :presentation:koverXmlReportDebug      # unit tests of all modules with coverage
```

The APK lands in `presentation/build/outputs/apk/debug/`.

## Releases

Releases are published as described in [RELEASING.md](RELEASING.md).
