# Mekuri Changelog

Mekuri's release notes use Komikku's New / Improve / Fix format. For the imported
upstream history, see [Komikku's changelog](.github/UPSTREAM_CHANGELOG.md).

## [r3] - Unreleased

### Experimental
- Sandbox mode is selected by default but is not yet usable; switch it off and restart to use the previous extension method. Legacy extensions run with Mekuri's permissions.

### Improve
- Adopt the Mekuri name and new user-provided app icon.
- Set extension search priority from the Extensions screen.
- Search logged-in tracking sites, inspect results, and look for their titles in enabled sources.

## [r2] - 2026-12-11

### Improve
- Reduce the maximum splash-screen wait so a loading screen can appear sooner.
- Skip unused startup diagnostics and avoid loading extensions solely for debug information.
- Read each private extension package once during startup instead of repeatedly scanning its APK.

### Fix
- Run deferred startup tasks after the first frame instead of leaving them queued forever.

## [r1] - 2026-12-11

### New
- Import Komikku's reader, library, sources, translations, and upstream history.
- Introduce Mekka's own app identity, launcher, and release builds for arm64 and universal devices.

### Improve
- Add Android CI, release signing verification, and independent Mekka release notes.
- Preserve Komikku's original documentation, attribution, and automation for reference.

### Fix
- Prevent the fork's normal builds from using Komikku's updater and telemetry configuration.
