# AGENTS.md

Android SMS client. Kotlin + Jetpack Compose, single `:app` module, no backend.

## Commands

```bash
export JAVA_HOME=/home/linuxbrew/.linuxbrew/Cellar/openjdk@21/21.0.13.1/libexec
./gradlew :app:assembleDebug          # build debug APK
./gradlew :app:testDebugUnitTest      # run the unit test suite
./gradlew :app:lintDebug              # Android lint
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

**Always export `JAVA_HOME` first.** This project's toolchain is JDK 21; `~/.zshrc` may point Java elsewhere, so export Linuxbrew's `openjdk@21` before any Gradle invocation. The SDK path comes from `local.properties` (`sdk.dir`, gitignored).

Debug installs as `com.anttech.smsapp.debug` alongside a release build.

**Never uninstall or clear app data on a device, only update in place.** The install on the connected device is the user's daily driver: `adb uninstall`, `pm clear`, `pm uninstall`, `installDebug` preceded by any of them, or `-r` replaced by a clean install destroys the local Room store and the SMS role, which the user does not want to set up again. Use `./gradlew :app:installDebug` or `adb install -r` only, and treat a downgrade or signature conflict as a reason to stop and ask rather than to wipe.

Toolchain: AGP 9.5.3, AGP built-in Kotlin 2.4.21 (no `org.jetbrains.kotlin.android`), KSP 2.3.14, Gradle 9.9.3 wrapper, `minSdk 30` / `compileSdk 37` + `compileSdkMinor 2` / `targetSdk 37`, Java 21. Versions live in `gradle/libs.versions.toml` — add new dependencies there, never inline coordinates in `app/build.gradle.kts`. KSP registers generated sources via the (now-opted-back-in) `kotlin.sourceSets`, so keep `android.disallowKotlinSourceSets=false` in `gradle.properties`.

## Architecture

- **`data/DataGraph.kt`** — process-wide singleton entry point for all stores (`messageRepository`, `telephonyDataSource`, `roleManager`, `providerImport`). Nothing constructs a store directly; tests swap one in with `DataGraph.overrideForTest(context, repository)`.
- **Two stores, deliberately independent.** Room (`data/local`) is the app's own record, always readable. The Telephony provider (`data/telephony`) is readable only while the app holds `ROLE_SMS` and returns an empty list rather than throwing when it does not. Conversations key on a normalized `address_key`, not the provider's `thread_id`. `dedupe_key` is uniquely indexed: inbound rows dedupe on it, outgoing rows carry a nonce because the same text twice is two real messages.
- **`sms/`** — `receive/` (deliver receivers, multipart reassembly, dedupe key), `send/` (multi-part result aggregation, SIM selection), `block/`, `role/`, `respond/`. `receive/WapPushDeliverReceiver.kt` is a deliberate no-op: the manifest must declare a `WAP_PUSH_DELIVER` receiver for `ROLE_SMS`, but the app processes SMS only.
- **`sms/send/SmsTransport.kt`** — interface over `SmsManager` so send orchestration is testable off-device. Platform-only code sits behind such seams; keep it that way.
- **`sync/`** — optional Google Drive backup, off unless the user sets up a Cloud project and switches it on. Reads and writes Room only, never the provider. `DriveClient` is the seam: the merge/naming/cursor logic is tested against a fake, while `GoogleDriveAuth` and `HttpDriveClient` are hand-tested only. One file per device in the account's hidden Drive `appDataFolder`; messages merge as an insert-ignore union on the existing unique `dedupe_key`, so it is idempotent. Append-only for messages: deletes and edits are not propagated. Each snapshot also carries one filing record per conversation that is in spam or the archive or holds drafts. A filing fills a thread only when this phone has not filed it (inbox, no draft) and only once per folder, tracked in `SyncSettings` — so a move or a draft made here always wins over the backup, and a later peer upload cannot undo it. Pin, mute and unread counts stay local. `SyncRepository` holds a `Mutex` because the periodic worker and the "Sync now" button can otherwise overlap.
- **`ui/`** — one package per screen, each with `*Screen.kt` (Composables) + `*ViewModel.kt`. ViewModels expose `companion object fun factory(...) : ViewModelProvider.Factory`; the NavHost in `ui/SmsApp.kt` wires them. No DI framework — construction is explicit at the call site.
- **Role is the sharp edge.** `ROLE_SMS` can be revoked mid-session, which flips both stores' availability at once. UI must degrade to read-only, never crash; `ui/components/ReadOnlyBanner.kt` exists for this. Re-read permissions on every resume instead of caching a "granted" flag.

## Conventions

- Comments explain *why*, not *what*; they are dense and long by design. Match that style rather than narrating code.
- Room schema exports to `app/schemas`, wired into the debug variant's assets only (release ships none). Bumping `SmsDatabase` version requires a `MIGRATION_n_n` in `SmsDatabase.kt`, a new exported schema, and the migration test covers it automatically.
- `ALTER TABLE ... DROP COLUMN` is unavailable (SQLite 3.32 on API 30) — use the table-recreate recipe and toggle `PRAGMA foreign_keys`, as in `MIGRATION_12_13`.
- Strings go in `res/values/strings.xml`; `values-tr` is the Turkish translation and `TurkishTranslationTest` fails if it drifts.

## Tests

`./gradlew :app:testDebugUnitTest` — JUnit 4, all JVM, no device needed.

- Pure logic (reassembly, dedupe keys, send-result aggregation, address normalization) is plain JVM.
- Room tests use `testing/inlineInMemoryDatabase.kt` — inline executors so a `Flow` write/read is synchronous with Turbine. Do not use `Room.inMemoryDatabaseBuilder` directly when observing a DAO flow.
- ViewModels use `testing/MainDispatcherRule` and must pass its `testDispatcher` into `runTest`, so Main and the test share one scheduler.
- `MessageRepositoryTest` is Robolectric at SDK 30 (real Room schema + unique index). Default Robolectric SDK is 33 (`app/src/test/resources/robolectric.properties`) because it cannot run 36 yet; override per test with `@Config(sdk = [...])`.
- `SmsDatabaseMigrationTest` migrates every schema in `app/schemas` up through Room's own machinery and validates against the current export.
- `SyncPayloadTest` is Robolectric because the wire format is Android's `org.json`, a stub off-device. The Drive transport is faked (`SyncRepositoryTest` implements `DriveClient` in memory) rather than mocked.
- Not covered: anything touching `SmsManager`, the Telephony provider, Play services or the Drive HTTP endpoints — those need a device on a real carrier and a configured Cloud project.

## Repo

Not a git repo until initialized. `.gitignore` covers `build/`, `.gradle/`, `local.properties`, keystores. Release signing is inert without `-PSMS_STORE_FILE=...` Gradle properties; never commit a keystore or its passwords.
