# AeroDL Project Rules (`mayankg900/Browser-movie-`)

These rules are **mandatory** for all future edits, pull requests, CI changes, and subagents working on AeroDL so Android updates install cleanly in place without package, signature, or database loss conflicts.

## Rule 1 — Locked Package ID
- `applicationId` is permanently locked to `"com.aistudio.aerodl.vxqmtk"` in `app/build.gradle.kts`.
- **Never** add `applicationIdSuffix`, `versionNameSuffix` that alters package identity, or change `applicationId` in any build type or product flavor.
- Keep `FileProvider` authority dynamic as `"${applicationId}.fileprovider"` (`${context.packageName}.fileprovider`).

## Rule 2 — Versioning
- On every new build or release update, always:
  - Increment `versionCode` by `+1` (currently `5` for `1.2.2`).
  - Bump semantic `versionName` (`MAJOR.MINOR.PATCH`, currently `"1.2.2"`).
- Keep unit test assertions (`AeroParts1To7UnitTest.kt`) in sync with `BuildConfig.VERSION_CODE` and `BuildConfig.VERSION_NAME`.
- GitHub Actions (`.github/workflows/build-apk.yml`) reads `versionName` directly from `app/build.gradle.kts` to tag and publish `v<versionName>` with `AeroDL-v<versionName>.apk`.

## Rule 3 — Persistent Signing
- **Never** delete, regenerate, overwrite, or `.gitignore` the root `debug.keystore`.
- **Never** remove or modify `signingConfigs` (`release` and `debugConfig`) or their `signingConfig = ...` assignments in `app/build.gradle.kts`.
- `debugConfig` must remain bound to `${rootDir}/debug.keystore` (`storePassword = "android"`, `keyPassword = "android"`, `keyAlias = "androiddebugkey"`) so every GitHub Actions run, Antigravity build, and AI Studio build signs with the exact same certificate forever.
- Committed `debug.keystore` certificate fingerprint:
  - `Owner`: `CN=Android Debug, O=Android, C=US`
  - `SHA-256`: `82:3C:19:ED:0A:FE:03:92:AE:7F:CB:BF:C6:1B:78:FC:7A:E1:DA:6D:D0:4C:FE:FF:FF:D2:29:02:36:A3:21:90`
- If Play Store / release signing secrets (`KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`) are configured in GitHub Secrets, keep them persistent and never rotate them casually.

## Rule 4 — Safe Room Migrations
- **Never** use `fallbackToDestructiveMigration()` (or any destructive migration API) in `app/src/main/java/com/example/data/local/AeroDatabase.kt`.
- Always increment the `@Database(version = ...)` integer whenever entities/columns change (currently `version = 3` with `MIGRATION_1_2` and `MIGRATION_2_3`).
- Write explicit, non-destructive `Migration(old, new)` blocks and register them with `.addMigrations(...)` so existing user downloads, bookmarks, and history survive every update.
