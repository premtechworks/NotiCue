# NotiCue

**Your notifications, on your cue.**

NotiCue is an open-source, privacy-first Android notification manager built with Kotlin, Jetpack Compose, and Material 3. It captures, organizes, filters, and searches your notification history completely offline—using hardware-backed encryption and zero network permissions.

---

## Features

- **Unified Inbox & Per-App History** — Stores incoming notifications in an on-device encrypted Room database with Active/Dismissed tabs, group filtering, swipe-to-dismiss/delete with undo, and a per-app history sheet.
- **Instant Offline Full-Text Search** — Multi-word AND search across titles, message bodies, and app names with match highlighting, status/category/smart-type filters, and quick filter shortcuts (One-time codes, Payments, Promotions).
- **Feeds** — Dedicated reading stream for content notifications (News, Audio, Video, Images) with list and grid layouts.
- **App Management & Deterministic Rules** — Per-app suppression rules paired with direct links to Android's native notification settings and channels, plus transparent local rules for group chats, promotions, and content. No black-box ML models and no cloud calls.
- **Persistent Notification Handling** — Supports hiding noisy ongoing notifications from suppressed apps via Android's snooze/cancel APIs while safeguarding critical OS alerts and interactive custom-view shortcut widgets, and automatically releasing snoozed alerts when apps are re-allowed or capture is paused.
- **Assistant & OTP Helpers** — Detects one-time codes and payment alerts locally, masks OTPs in list previews, excludes extracted codes from full-text search, and offers optional one-tap reveal/copy or opt-in auto-copy.
- **Reminders & Periodic Summaries** — Schedule individual notification re-alerts or periodic summaries of waiting suppressed notifications on flexible intervals (hourly, 6-hourly, daily, weekly, or custom).
- **Local Insights** — Privacy-safe notification counts aggregated by app over Today, 7 days, and 30 days directly in SQLite without decrypting message content.
- **Encrypted Export & Restore** — Portable `.ncbak` backups encrypted locally with PBKDF2-HMAC-SHA256 + AES-256-GCM using Android Scoped Storage (no broad storage permissions required).
- **Storage, Retention & App Lock** — Configurable auto-dismiss, 24-hour WorkManager auto-delete sweeps, history caps, bulk cleanup actions, biometric/PIN App Lock with `FLAG_SECURE`, and full one-tap data + encryption key wipe.
- **Material 3 & Pure Black (AMOLED) Mode** — Dynamic Color (Android 12+), Light/Dark/System theme modes, true `#000000` AMOLED dark mode, 4 WCAG AA fallback palettes, edge-to-edge layout, predictive back, adaptive phone/tablet navigation, TalkBack semantics, and 200% font-scale support.

---

## Privacy & Security Architecture

NotiCue is strictly **client-side and offline**. It has no backend server, no cloud sync, no accounts, no analytics, and no advertising SDKs.

- **Zero network capability:** `android.permission.INTERNET` is never declared (verified by `ManifestPrivacyTest`), making outbound network calls impossible at the OS level.
- **On-device encryption at rest:** Stored notification titles, bodies, OTP codes, and custom reminder notes are encrypted with **AES-256-GCM** using a random 96-bit IV per field and a non-exportable 256-bit key stored in **AndroidKeyStore** (envelope encryption with a random DEK wrapped by AndroidKeyStore).
- **Threat-model transparency:** The Keystore master key uses `setUserAuthenticationRequired(false)` so `NotiCueListenerService` can continue capturing and encrypting notifications while the device screen is locked. Encryption protects the local SQLite files at rest; **App Lock** (`BiometricPrompt` + `FLAG_SECURE` screenshot/recents protection) secures the UI when someone else holds your unlocked phone.
- **No cloud backup or device transfer:** `android:allowBackup="false"` along with `dataExtractionRules` and `fullBackupContent` exclude all local databases and preferences from Google Drive backup and device-to-device transfer.
- **OTP protection:** Extracted 4–8 digit verification codes are masked (`••••••`) in list cards and stripped from searchable text so search queries cannot confirm guessed codes.
- **Zero content logging:** Notification titles, bodies, OTPs, and search queries are never written to Logcat or persisted as search history.
- **Complete local wipe:** **Settings → Storage & retention → Delete everything & reset** cancels scheduled workers, closes Room, deletes SQLite files (`noticue_notifications.db`, `-wal`, `-shm`), deletes the AndroidKeyStore key, clears DataStore preferences, and resets to onboarding.

---

## Permissions

### Permissions Declared

| Permission | Required? | Purpose |
|---|---|---|
| `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE` | Core (granted in Android Settings) | Lets `NotiCueListenerService` receive posted/removed notifications and hide alerts matched by your rules. On Android 13+, sideloaded installs may require enabling **"Allow restricted settings"** in App Info first. |
| `android.permission.POST_NOTIFICATIONS` | Optional (runtime on Android 13+) | Delivers user-configured reminders and periodic summary notifications (plus debug test alerts in debug builds). |
| `android.permission.USE_BIOMETRIC` (`USE_FINGERPRINT` on API ≤ 27) | Optional | Powers the optional biometric / device-PIN **App lock** gate (`BiometricPrompt`). |

*Note:* `androidx.work:work-runtime-ktx` merges standard internal scheduling permissions (`WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`) so local retention sweeps and reminders survive reboots. NotiCue makes zero network connections.

### Permissions Deliberately Omitted

- `android.permission.INTERNET`
- `android.permission.QUERY_ALL_PACKAGES` (uses only a narrow Android 11+ `<queries>` filter for `ACTION_MAIN` / `CATEGORY_LAUNCHER` apps)
- `android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (links directly to Android's system battery settings instead)
- Broad storage (`READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE` / `MANAGE_EXTERNAL_STORAGE`), Contacts, Location, Camera, Microphone, SMS, and Accessibility Service permissions.

---

## Notification Suppression & Android Limits

NotiCue persists every matching notification locally before suppressing it from the system shade, keeping the record **Active** and marked **Hidden** inside NotiCue.

**Rule precedence:** Per-app suppression → Hide group chats → Hide promotions → Hide content.

Platform behaviors to keep in mind:
- **Protected OS alerts & custom-view widgets:** Critical system alerts (`android`, `com.android.systemui`, ongoing phone calls) and persistent blank-text custom-view widgets are protected from suppression.
- **Persistent third-party alerts:** Suppressed ongoing notifications from third-party apps use Android's `snoozeNotification()` API (with automatic fallback for OEM ROM limits) and are automatically released if you allow the app again or pause capture.
- **Pre-posting timing:** Android delivers notifications to listeners immediately after posting, so a brief heads-up popup, sound, or vibration may still occur depending on the source app's notification channel.

---

## Tech Stack

| Layer | Implementation |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose (single Activity, single module) |
| Design System | Material 3 (Dynamic Color, Light/Dark/AMOLED themes) |
| Persistence | Room SQLite + AndroidKeyStore AES-256-GCM envelope encryption + DataStore Preferences |
| Background Work | WorkManager (retention sweeps, reminders, periodic summaries) |
| Security | AndroidX Biometric (`BiometricPrompt`) + `FLAG_SECURE` + PBKDF2/AES-GCM `.ncbak` backups |
| Architecture | MVVM with unidirectional `StateFlow` & lightweight constructor DI |
| Build | Gradle Kotlin DSL with Version Catalogs (`gradle/libs.versions.toml`) |

---

## Building & Testing

### Requirements
- Android Studio Ladybug / Meerkat or newer (JDK 17)
- Android SDK 36 (`minSdk = 26`, `targetSdk = 36`)

### Build Debug APK
```bash
./gradlew :app:assembleDebug
```

### Run Local Unit Tests
```bash
./gradlew :app:testDebugUnitTest
```

Unit tests cover the rule engine (`res/raw/rules_en.txt`), AES-256-GCM field & backup encryption, `.ncbak` schema validation, retention policy math, full-text search & OTP masking, Inbox consolidation, persistent suppression & snooze release, reminders & periodic digests, Insights aggregation, App Management installed-package merging, AMOLED color tokens, and static manifest privacy assertions.

---

## Documentation

- [SPEC.md](SPEC.md) — Functional requirements, privacy invariants, and permission policy
- [DESIGN.md](DESIGN.md) — UI specifications, architecture, data schema, and security design
- [PROGRESS.md](PROGRESS.md) — Milestone history and verification guide

---

## License

See [LICENSE](LICENSE) for licensing details.
