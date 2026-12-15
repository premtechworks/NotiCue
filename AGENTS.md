# AGENTS.md — NotiCue

NotiCue is an open-source, privacy-first Android notification manager built with Kotlin, Jetpack Compose, Material 3, Room, AndroidKeyStore AES-256-GCM encryption, DataStore, and WorkManager.

## Project Layout

```
README.md          Project overview, privacy architecture, build & test instructions
SPEC.md            Product specification, functional requirements (F-01..F-44), privacy rules (PR-01..PR-14)
DESIGN.md          Screen specifications (D-01..D-23), data schema, security & domain architecture
PROGRESS.md        Implementation status, milestone log, and verification checklist
AGENTS.md          Developer & contributor guidelines
LICENSE            Project license
app/               Single-module Android application (dev.premtechworks.noticue)
gradle/            Gradle wrapper and Version Catalog (libs.versions.toml)
```

## Core Engineering Rules

1. **Client-side & offline only:** Never add `android.permission.INTERNET`, analytics, ads, crash reporting, cloud sync, or third-party network SDKs. `ManifestPrivacyTest` enforces zero network/broad-storage/package-enumeration permissions.
2. **Privacy by default:**
   - Encrypt stored notification titles, bodies, OTP codes, and custom reminder notes at rest with AndroidKeyStore-backed AES-256-GCM (`FieldCipher`).
   - Never log notification text, titles, OTPs, or search queries to Logcat.
   - Never hardcode secrets or keys.
3. **Platform & architecture:**
   - Kotlin and Jetpack Compose exclusively (single Activity, single module; no Java, no XML UI layouts, no NDK).
   - MVVM with `ViewModel` + `StateFlow` / `collectAsStateWithLifecycle`, lightweight constructor injection via `AppContainer`, and type-safe Navigation Compose routes.
   - Use only published Android SDK and stable Jetpack APIs (no hidden APIs or reflection).
4. **UI & accessibility:**
   - Material 3 with Dynamic Color, Light/Dark/AMOLED themes, edge-to-edge insets, and predictive back.
   - Support adaptive `Compact` / `Medium` / `Expanded` layouts, `48.dp` minimum touch targets, TalkBack semantics, and 200% font scaling.
5. **Dependencies:**
   - Manage all dependencies through `gradle/libs.versions.toml`.
   - Use stable releases only; keep unused dependencies removed.

## Build & Verification Commands

```bash
# Build debug APK
./gradlew :app:assembleDebug

# Run local JVM unit tests
./gradlew :app:testDebugUnitTest
```

## Workflow Conventions

- Read `PROGRESS.md`, `SPEC.md`, and `DESIGN.md` before implementing or modifying features.
- Keep commits concise using conventional prefixes (`feat:`, `fix:`, `refactor:`, `test:`, `docs:`, `chore:`).
- Update `PROGRESS.md` after completing notable changes or fixes.
