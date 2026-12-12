# Security

Report vulnerabilities privately through GitHub: **Security → Report a vulnerability** on this repository. Do not open public issues for security problems.

Supported: the companion bundled with the latest libreboox release.

## Notes

- The APK carries no secret. libreboox's USB setup passes a single-use enrollment code to a provider only the adb shell (uid 2000) may call.
- Release builds are signed on the owner's machine; the key never reaches CI. libreboox's release pins the APK by SHA-256 and certificate (`companion.lock` in the libreboox repository).
