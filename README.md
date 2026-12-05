# sms-app

Android SMS app. Kotlin + Jetpack Compose, `minSdk 30` (Android 11), `compileSdk`/`targetSdk` 37.

Sideloaded, not distributed through Play. SMS with dual-SIM send choice, conversation search, archive and spam, a block list, drafts, and settings. No backend; optional cross-device backup through the user's own Google Drive, which is off until it is set up and switched on.

## Build

```bash
export JAVA_HOME=/home/linuxbrew/.linuxbrew/Cellar/openjdk@21/21.0.13.1/libexec
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Debug builds install as `com.anttech.smsapp.debug` so they can sit alongside a release build.

## Toolchain

JDK 21 is required. Export it before any Gradle invocation (this machine's path shown below); `~/.zshrc` may point Java elsewhere. `local.properties` points at the Android SDK (`sdk.dir`) and is not committed.

```bash
export JAVA_HOME=/home/linuxbrew/.linuxbrew/Cellar/openjdk@21/21.0.13.1/libexec
```

AGP 9.5.3, Gradle 9.9.3, KSP 2.3.14, `minSdk 30`, `compileSdk 37` (`compileSdkMinor 2`), `targetSdk 37`, Java 21. Versions live in `gradle/libs.versions.toml`.

## Default SMS app

Android grants `ROLE_SMS` only to an app that declares the full eligible component set, so the manifest carries all three even though only one is functionally used:

| Component | Purpose |
| --- | --- |
| `SmsDeliverReceiver` | Receives `SMS_DELIVER`, delivered only to the default SMS app |
| `WapPushDeliverReceiver` | Deliberate no-op, declared only to qualify for `ROLE_SMS`; the app processes SMS only |
| `RespondViaMessageService` | Required for role qualification; handles reply-with-message |

Requesting the role goes through `RoleManager.ROLE_SMS`. Losing the role mid-session revokes SMS permissions immediately, so the UI must degrade to read-only rather than crash.

## Release signing

Release signing is configured but inert until credentials are supplied. Create a keystore outside the repo, then pass the values as Gradle properties:

```bash
./gradlew :app:assembleRelease \
  -PSMS_STORE_FILE=/path/outside/repo/release.jks \
  -PSMS_STORE_PASSWORD=... \
  -PSMS_KEY_ALIAS=... \
  -PSMS_KEY_PASSWORD=...
```

Without those properties the release variant builds unsigned. Keep one keystore forever: a new key means Android refuses to install over the existing app, which is unrecoverable without uninstalling and losing local data.

## Google Drive backup

Optional, off by default, and inert until a Google Cloud project is set up: the
settings switch reports that sign-in is needed rather than failing. Setup is a
one-time console step — there is no client ID in the source, because Play
services identifies the app by its package name and signing certificate. See
[docs/drive-backup-setup.md](docs/drive-backup-setup.md).

Each device publishes one gzipped file of its own to the account's hidden Drive
app-data folder and merges in every other device's file. Merging is a union
keyed on the already-unique `dedupe_key`, so it is idempotent and a wiped phone
merges rather than duplicates. Deletes, edits, conversation flags and drafts are
not propagated. The file is not encrypted.

## Layout

```
app/src/main/java/com/anttech/smsapp/
  MainActivity.kt          Compose entry point, role request flow
  SmsApp.kt                Application class
  contacts/                Contact name lookups
  notify/                  Notification channels, actions and their preferences
  permission/              Runtime permission state
  data/
    DataGraph.kt           Construction of the stores
    ConversationRepository.kt  Conversation list, archive/spam, drafts
    MessageRepository.kt   Local device-only message store
    ProviderImportRepository.kt  One-time backfill from the provider's history
    local/                 Room entities, DAOs, database, address normalization
    telephony/             Telephony provider reads
  sms/
    receive/               Incoming SMS: receiver, worker, reassembly, dedupe key
    block/                 Persisted block list applied on arrival
    respond/               Respond-via-message service
    role/                  ROLE_SMS wrapper
    send/                  SMS routing, multi-part send-result aggregation, SIM pick
  sync/                    Optional Drive backup: auth, REST client, payload, merge
  ui/                      Navigation (`SmsApp.kt`, `SmsNavigation.kt`) and one package per screen
```

## Data

Two independent stores, because they answer different questions.

**Room (`data/local`)** is the app's own record and is always readable, whether or not the app holds the default SMS role. Conversations are keyed by a normalized address rather than the Telephony provider's `thread_id`, which gets renumbered across devices and resets. `dedupe_key` is uniquely indexed so the duplicate delivery that a default SMS app sees does not land twice in a thread. Outgoing rows carry a nonce in that key instead, because sending the same text twice is two real messages.

**Telephony provider (`data/telephony`)** is readable only while the app holds `ROLE_SMS`, and returns an empty list rather than throwing when it does not. Column reads are guarded per column because OEM providers omit columns.

**Role transition** is the sharp edge: both stores are live at once, so losing the role mid-session means the UI's source of truth changes underneath it. Nothing reconciles the two. The UI must degrade to read-only rather than crash.

**Backup (`sync/`)** is not a third store: it only ever reads and writes Room, never the provider. It exports messages and merges peers' exports back through the same unique `dedupe_key`, so the merge and the live path cannot diverge on what counts as a duplicate.

## Tests

```bash
./gradlew :app:testDebugUnitTest
```

Pure logic (multipart reassembly, dedupe keys, send-result aggregation, address normalization) runs as plain JVM tests. `MessageRepositoryTest` uses Robolectric at SDK 30 to exercise the real Room schema, including the unique-index behavior the dedupe design depends on. `SmsDatabaseMigrationTest` migrates every exported schema in `app/schemas` up to the current version through Room's own migration machinery, validating each result against the current export, and asserts that existing conversation and message rows survive the trip. Room exports its schema to `app/schemas` for migration review; that directory is also wired into the debug variant's assets so Robolectric can feed it to `MigrationTestHelper` (debug-only, the release APK ships no schemas).

Not covered by unit tests: anything touching `SmsManager` or the Telephony provider. Those need a device on a real carrier. The same applies to the Drive backup's network and Play services layers — `DriveClient` is an interface so the sync's orchestration is tested against a fake, and `GoogleDriveAuth`/`HttpDriveClient` are exercised only by hand.

## License

![MIT License](https://img.shields.io/badge/license-MIT-blue.svg)

MIT — see [LICENSE](LICENSE). © 2026 Muhammet Andiç

## Privacy

See [PRIVACY_POLICY.md](PRIVACY_POLICY.md) for the app's data access, local storage, and optional Google Drive backup practices.
