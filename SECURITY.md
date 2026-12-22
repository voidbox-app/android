# Security policy

## Reporting a vulnerability

Report vulnerabilities privately through [GitHub's private vulnerability reporting](https://github.com/voidbox-software/voidbox-android/security/advisories/new) or by email to security@voidbox.software. Do not open a public issue.

Include the affected version, what an attacker can achieve and how to reproduce the vulnerability. Reports receive a response within a week. Fixes are released as soon as they are ready. Credit is given to the reporter unless requested otherwise.

## Scope

Voidbox uses Cryptomator's cryptographic implementation and vault format without modification and does not introduce its own cryptographic mechanisms. Vulnerabilities in the vault format or encryption library fall within the scope of Cryptomator and should also be reported to [Skymatic](https://github.com/cryptomator/cryptolib/security).

The scope of Voidbox covers its own code and build, including on-device file and key handling, credential storage, network connections and the user interface.

## Supported versions

Voidbox requires Android 11 (API 30) or later. Only the latest release receives security fixes. With the release of version 2.0.0, security support for versions 1.x ends.

## Verifying release signatures

Voidbox releases are signed with the same signing certificate. The SHA-256 certificate fingerprint and verification instructions are documented in [Verifying release signatures](README.md#verifying-release-signatures).
