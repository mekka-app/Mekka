---
name: pull-request
description: Verify and prepare a Mekka pull request from the current branch, including Android CI, release packaging, reviews, and explicit merge authorization.
argument-hint: "[PR number or URL]"
---

# Mekka pull requests

Use the current branch and the user's branch restrictions. Do not create or
switch branches unless permitted. Check for a clean working tree and existing
pull request with `gh pr list --repo mekka-app/Mekka --head <current-branch>`.
Review the diff, upstream attribution, release notes, and any outstanding
comments or conflicting migrations/version codes. Never send actions to Komikku's
repository on Mekka's behalf.

Run the available checks: `python3 -m unittest discover -s tests -v`,
`./gradlew spotlessCheck`, `./gradlew assembleDebug`,
`./gradlew testDebugUnitTest`, and `./gradlew verifySqlDelightMigration`.
For release changes also run the release-packaging CI job and verify both APK
signatures. Record unavailable device, service, and production-signing tests.

Push only the current branch. Open a PR against `main` describing the change,
checks, artifacts, and known limitations. Inspect GitHub checks and review
threads; resolve genuine failures before merging. Merge only when the user has
explicitly requested it, using the numbered PR and an allowed merge method.
Never enable auto-merge. Report the PR URL, checks, merge SHA, and remaining
issues. Follow higher-priority session rules if they differ from this guide.
