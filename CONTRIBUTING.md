# Contributing to NexFusion Extras

Thank you for your interest in contributing to NexFusion Extras!

## Reporting Issues

- Check existing issues before opening a new one.
- Include the target app name, installed version, Android version, LSPosed version, and NexFusion logs.

## Adding or Updating Patches

1. Fork the repository and create a topic branch from `main`.
2. Place app-specific patches under `bundles/extras/src/main/java/io/github/a092devs/nexfusion/extras/<app>/` and register them in `ExtrasPatches.kt`.
3. Prefer dynamic DexKit fingerprints over hardcoded obfuscated names wherever possible.
4. Build the bundle with `./gradlew :bundles:extras:assembleBundle` and test it on a device before opening a PR.
5. Update `README.md` if you add a new supported app.
6. Never commit signing keystores, credentials, or local configuration files.

## Community Standards

All contributors are expected to follow our [Code of Conduct](CODE_OF_CONDUCT.md).
