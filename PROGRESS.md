# Progress

## Status: v1 complete (all core features, UI/UX polish, and open-source cleanup complete)

## Last updated: 2026-12-15 06:26 PST (-0800)

## Completed Milestones
- **Foundation & Onboarding (`F-04`, `F-35`, `F-38`, `F-39`, `F-40`, `F-41`, `F-42`, `F-43`):**
  - Adaptive 4-destination Material 3 navigation shell (`NavigationBar` on Compact, `NavigationRail` on Medium/Expanded), edge-to-edge insets, predictive back, 3-step privacy-first onboarding, bundled offline Privacy Policy, and strict zero-network manifest configuration.
- **Encrypted Listener Engine (`F-01`, `F-02`, `F-03`, `F-05`, `F-06`, `F-23`, `F-44`, `PR-02`, `PR-03`, `PR-09`, `PR-10`, `PR-11`, `PR-13`):**
  - `NotiCueListenerService` decoupled from `CapturePipeline` (bounded channel), Room database with AndroidKeyStore-backed AES-256-GCM envelope encryption (`FieldCipher`), hot `StateFlow` repository streams with incremental `DecryptedRecordCache`, and a debug-only Notification Engine Tester (`DebugNotificationPoster` + `DebugTesterScreen`).
- **Inbox, Per-App History & Offline Search (`F-11`–`F-18`, `F-25`, `F-26`, `PR-05`):**
  - Per-app consolidated Inbox (`InboxConsolidator`) with Active/Dismissed tabs, top-right anchored count badges, inline body expand/collapse chevrons, scroll-aware floating filter FAB, swipe-to-dismiss/delete with Undo, dismiss-all with Undo, Per-App History bottom sheet with deep-link launching (`NotificationIntentCache` + `NotificationLauncher`), and debounced instant offline search with a single filter bar, Filters modal sheet, quick filters, match highlighting, and OTP masking/exclusion.
- **Deterministic Rules, App Management & Persistent Suppression (`F-07`, `F-19`, `F-20`, `F-21`, `F-34`):**
  - Resource-driven rule engine (`res/raw/rules_en.txt`), unified **App Management** screen with installed-app filtering (`InstalledAppsProvider`), summary stat cards, segmented filter, bulk Suppress/Allow actions with Undo, unified **App Detail** screen pairing live **Bypass suppression** with native Android system notification/channel shortcuts, multi-step persistent/ongoing alert suppression (`24h snooze -> 2h snooze -> cancel`), protection for blank-text custom-view widgets, and automatic OS snooze release (`getSnoozedNotifications()`) on reconnect, allow, or capture pause.
- **App Groups & Feeds (`F-22`, `F-23`, `F-24`):**
  - `ApplicationInfo.category` auto-derivation with user-editable custom groups (`MIGRATION_1_2`) and ungrouped chronological **Feeds** (`All`, `News`, `Audio`, `Video`, `Images`) with List/Grid layouts.
- **Assistant & OTP Helpers (`F-27`, `F-28`, `F-29`, `PR-05`, `PR-12`):**
  - Local 24-hour OTP & payment digest, per-record OTP reveal/re-mask/copy, shared `TagResultsBottomSheet`, and opt-in OTP auto-copy guarded by explicit confirmation.
- **Insights (`F-32`, `F-33`, `PR-10`):**
  - Count-only SQLite `GROUP BY` aggregation (zero content decryption) across Today / 7 days / 30 days with accessible horizontal bars, expandable `"Other"` bucket, and high-font-scale list fallback.
- **Reminders & Periodic Summaries (`F-30`, `F-31`):**
  - Split 2-screen architecture (`RemindersScreen` + `PeriodicSummarySettingsScreen`) supporting individual notification re-alerts (`MIGRATION_2_3`, WorkManager `OneTimeWorkRequest`, `ON_RESUME` reconciliation) and periodic summaries of waiting suppressed notifications (`PeriodicWorkRequest` for 1h / 6h / Daily / Weekly / Custom intervals with encrypted custom notes).
- **Storage, Retention, App Lock & Full Reset (`F-08`, `F-09`, `F-10`, `F-36`, `PR-07`, `PR-08`):**
  - Auto-dismiss, 24-hour WorkManager retention sweeps, history caps, 6 manual bulk cleanup actions, biometric/PIN App Lock (`BiometricPrompt` + `FLAG_SECURE` + 60 s timeout), and complete local data + Keystore key wipe.
- **Encrypted Export & Restore (`F-37`, `PR-03`, `PR-06`):**
  - Portable `.ncbak` binary envelope (`NCE1` magic, PBKDF2-HMAC-SHA256 210,000 iterations, AES-256-GCM with 37-byte header AAD, `"noticue-export"` JSON payload), permissionless Scoped Storage (SAF primary + MediaStore.Downloads / app-external fallback), and transactional restore.
- **Appearance & Pure Black (AMOLED) Mode (`F-35`, `F-40`):**
  - Material 3 Dynamic Color, System/Light/Dark modes, 4 WCAG AA fallback palettes (`Default`, `Slate`, `Moss`, `Clay`), and true `#000000` AMOLED dark mode with layered near-black surfaces, subtle hairline borders, and top-only rounded bottom-sheet borders.
- **Open-Source Repository Cleanup:**
  - Removed obsolete development scripts, temporary analysis files, and dead placeholder strings; updated `.ncbak` format identifiers to NotiCue-native `"NCE1"` / `"noticue-export"`; refreshed `README.md`, `SPEC.md`, `DESIGN.md`, `AGENTS.md`, `PROGRESS.md`, and `.gitignore` for open-source publication.

## Verification
- **Local JVM unit tests:** Run `./gradlew :app:testDebugUnitTest` — 111 unit tests across 19 test classes (covering `RuleEngine`, `AesGcmFieldCipher`, `BackupEnvelopeCrypto`, `ExportPayloadCodec`, `RetentionPolicy`, `SearchEngine`, `RelativeTimeFormatter`, `InboxConsolidator`, `AppRulesMerge`, `PersistentSuppressionFallback`, `DigestReminderLogic`, `ReminderLogic`, `InsightsCalculator`, `AssistantDigestCalculator`, `AppsDirectoryLogic`, `AmoledColorScheme`, and `ManifestPrivacyTest`).
- **Build check:** Run `./gradlew :app:assembleDebug` to produce the debug APK.

## Next Step
Ready for open-source release review or next feature request.