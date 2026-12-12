# Isolated extensions: r3 design investigation

Status: **not implemented**. A debug-only isolated-process probe and Android
instrumentation test load a controlled fixture from the instrumentation APK into the
isolated process; they do not expose an extension API or change the release installer. Existing private extensions are stored in Mekuri's
private directory but are loaded into the app process and have the app's
permissions. They must not be described as isolated or automatically migrated
into an unverified sandbox. The release workflow deliberately blocks r3 and later
until the required implementation and end-to-end verification are complete.

## Why this is a compatibility change

The current `ExtensionLoader` creates a `ChildFirstPathClassLoader` in the host
and instantiates extension `Source` and `SourceFactory` objects directly. These
objects can access Android and host classes and commonly make network requests
through the existing source library. A separate Android `isolatedProcess` has a
different UID and no app permissions, so merely changing where the file lives or
moving that class loader to a service will not preserve that API. The old
extension repositories currently distribute APK-format packages; the requested
non-APK format and a migration/compatibility strategy need an ecosystem and
must not be silently equated with those packages.

## Requirements for a safe implementation

- A versioned extension package and SDK, with authenticated repository indexes,
  signature verification, explicit trust, bounded downloads and atomic updates.
  A package update must not change signer, identity, or request a downgrade.
- An unexported isolated service, no app permissions or shared UID, per-extension
  process/lifecycle isolation where feasible, and no private host files exposed
  by path. Validate Android 8 through current versions on devices.
- A narrow versioned IPC protocol for source discovery, search, filters, manga,
  chapters, pages and image requests. Use bounded data-only messages, timeouts,
  cancellation, binder-death recovery and resource limits; do not deserialize
  arbitrary extension classes in the host.
- An explicit network broker that cannot be used to access localhost, private
  networks, other app credentials, arbitrary files or Android services. Validate
  every redirect and resolved address, guard against DNS rebinding, constrain
  request/response size and rate, and make domain and credential access visible
  and revocable. Account for source logins, cookies, headers and media hosts.
- An extension-specific storage broker with quotas and path validation; isolate
  data and secrets across extensions. Never pass host-wide preferences or
  authentication material to extension code.
- A compatible story for CAPTCHA, WebView, downloads, source-specific settings,
  native libraries, saved source IDs and user consent. These features cannot be
  assumed to work in an isolated process. Unsupported features must fail closed.
- Adversarial and device integration tests: verify the isolated UID cannot read
  the host database, preferences or other extensions; deny unauthorized network
  destinations and broker calls; test crashes, oversized responses, update
  rollback, process death, Android-version behavior and upgrades of real users.
- No destructive migration: preserve old packages, source IDs, library and
  downloaded content, and disclose any loss of source compatibility. Do not
  turn off the existing installer until a tested replacement is available.

## Tracker discovery

Tracker results represent metadata rather than readable copies. The proposed
shortcut lets a user inspect a result or use its title to start a normal source
search. A title match is not a guaranteed identity match, and trackers may need
separate logins, API credentials or external service availability.
