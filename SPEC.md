# SPEC.md — NotiCue v1

| Field | Value |
|---|---|
| Document | Product + functional specification (normative) |
| Version | 1.0 |
| Status | Implemented and active |
| Scope | Feature set, privacy model, permissions, scope boundaries, design decisions |
| Companion | `DESIGN.md` (design brief, screen specs, data model, architecture) |

---

## 0. How to read this document

**Normative keywords.** MUST, MUST NOT, SHOULD, SHOULD NOT, MAY are used per RFC 2119.

**Requirement IDs.** `F-nn` = functional requirement. `PR-nn` = privacy invariant (binding on every feature that touches notification data). `AC-nn.m` = acceptance criterion *m* of requirement *nn*.

**Acceptance criteria are observable.** Every AC describes something a reviewer can verify on a device or in an automated test.

---

## 1. Product definition

### 1.1 What v1 is

An on-device notification history and filtering app. It listens for posted notifications through the Android notification-listener API, stores a searchable local history, lets the user suppress chosen notifications from the status bar by app and by rule, and gives them tools to search, group, review, export, and delete that history. Everything lives in an encrypted database on the phone; the app holds no network permission at all.

### 1.2 What v1 is not

- No account, no sign-in, no cloud sync, no server component.
- No machine-learning classifier. All classification is deterministic and rule-based, and every rule's outcome is explainable in the UI.
- No ads, no analytics, no crash reporting, no remote config, no attribution SDK.
- No access to other apps' private message stores. The app only sees notifications the system hands to a notification listener.
- No attempt to block a notification's sound, vibration, or heads-up display. Suppression happens after posting, by cancelling or snoozing the shade entry (see F-20 and its stated limits).

### 1.3 Identity, naming, licensing

| Item | v1 decision |
|---|---|
| App name | **NotiCue** |
| Application ID | `dev.premtechworks.noticue` |
| License | Open-source (see `LICENSE`) |
| Icon / artwork | Custom adaptive launcher icon + Material Symbols |
| Strings | Maintained in `res/values/strings.xml` |

### 1.4 Supported devices and locales

- Form factors: phones, foldables, tablets; portrait and landscape; split-screen and multi-window MUST work (`F-40`).
- `minSdk 26` (Android 8.0), `targetSdk`/`compileSdk` = **API 36**.
- English first; all user-visible text MUST come from resources so additional locales can be added. Layouts MUST survive pseudo-locale and RTL.
- Dark theme (including Pure Black AMOLED mode) is first class: every screen MUST be reviewed in both light and dark.

### 1.5 Success criteria for v1

1. Every screen in `DESIGN.md` delivers its complete user-visible workflow cleanly across phones, foldables, and tablets.
2. A reviewer can verify `F-01`…`F-44` via the automated test suite and the manual acceptance walkthrough (`DESIGN.md` §13).
3. Manifest inspection shows exactly the permissions in §5 and nothing more.
4. The app functions fully in airplane mode, and with no network permission present.

---

## 2. Platform baseline and technology constraints

| Area | v1 requirement |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose, Material 3 (Material You), Compose BOM pinned in the version catalog |
| Build | Gradle Kotlin DSL + **version catalog** (`gradle/libs.versions.toml`); no hard-coded versions in module files |
| DI | Lightweight constructor injection via `AppContainer` |
| Persistence | Room SQLite + AndroidKeyStore-backed **AES-256-GCM** envelope field encryption (`FieldCipher`); KSP for Room |
| Preferences | DataStore (Preferences) for settings; Room for history |
| Scheduling | WorkManager for retention sweeps, individual reminders, and periodic summaries |
| Navigation | Navigation Compose with type-safe `@Serializable` routes; predictive back enabled |
| Async | Kotlin coroutines + Flow end-to-end; no blocking calls on the main thread |
| SDK policy | Published APIs only. No reflection or hidden SDK methods |
| Packaging | Single `:app` module with clear package boundaries (`core/`, `data/`, `domain/`, `feature/<name>/`, `navigation/`, `service/`, `worker/`) |
| Minification | R8 enabled for release |

**Hard constraints**

1. **C-1 No `INTERNET` permission.** Enforced by `F-41` and `ManifestPrivacyTest`.
2. **C-2 No `QUERY_ALL_PACKAGES`.** Package visibility is obtained narrowly (§5).
3. **C-3 No analytics, ads, or crash-reporting dependency** in any build variant, including debug.
4. **C-4 No notification text, app name, or OTP in logcat** (`PR-11`).

---

## 3. Privacy model

These invariants are normative and are cited from individual requirements as `Privacy:` lines. A feature may not ship if it violates an invariant, even if its own ACs pass.

| ID | Invariant | How it is enforced | How it is verified |
|---|---|---|---|
| PR-01 | Notification content never leaves the device. | No `INTERNET` permission; no socket-opening dependency. | Manifest assertion test; airplane-mode walkthrough |
| PR-02 | History is stored only on device, with sensitive fields encrypted at rest. | Room database in app-private storage; title, body, OTP, and custom reminder notes encrypted with AES-256-GCM via AndroidKeyStore-wrapped DEK. | Unit crypto tests; file inspection shows no plaintext content |
| PR-03 | Encryption keys are generated on device inside AndroidKeyStore and never exported, logged, or included in backups. | AndroidKeyStore master KEK wraps a random DEK; export path excludes device keys by construction. | Export file inspection; source review |
| PR-04 | No user or device identifier is collected, generated, or persisted. | No analytics SDK; no advertising ID access; no installation UUID. | Dependency audit of the merged manifest and dependency tree |
| PR-05 | One-time codes and similar secrets are masked in list surfaces by default and revealed only on explicit per-record action. | UI-level masking driven by the record's tag set and extracted code. | Unit & UI tests: OTP record shows `••••••` until revealed |
| PR-06 | Exports are always encrypted and always user-initiated. No automatic background export in v1. | AES-256-GCM with a passphrase-derived PBKDF2-HMAC-SHA256 key; no scheduled export path. | Export round-trip test; absence of periodic export worker |
| PR-07 | Deletion is complete: retention purges, manual deletes, and "delete everything" remove rows and (for wipe) the database files plus Keystore key. | Single delete path through repository; full wipe deletes DB files (`-wal`, `-shm`) and Keystore alias. | Unit & manual reset tests |
| PR-08 | When app lock is enabled, notification content does not appear in the recent-apps thumbnail or in screenshots. | `FLAG_SECURE` on the main window while the lock is on. | Manual: recents preview shows no content |
| PR-09 | Images, attachments, and media referenced by notifications are never stored. | Capture pipeline extracts text metadata fields only. | Schema review; capture test with image-bearing notification |
| PR-10 | Per-record data is minimal: app label, package, timestamps, title, body text (truncated), category tags, and flags. No contact lists, no avatars, no message-history objects. | Field allowlist in the capture mapper. | Capture test asserts only allowlisted columns are populated |
| PR-11 | Notification text is never written to logcat, crash reports, or error messages in release builds. | Logging wrapper redacts content by default. | Grep review; logcat check during OTP delivery |
| PR-12 | Clipboard use is opt-in (`F-28`), never automatic for other content, and never logged. | Single clipboard helper behind the setting and explicit confirmation dialog. | Unit & UI tests with toggle off assert clipboard unchanged |
| PR-13 | The app maintains no blanket inventory of installed apps: labels and icons are resolved lazily, and App Management uses only the narrow launcher-activity `<queries>` filter. | Scoped `PackageManager` queries without `QUERY_ALL_PACKAGES`. | `ManifestPrivacyTest`; code review |
| PR-14 | No notification data is used for advertising, profiling, or ranking of any kind. | No such feature exists. | Spec & code review |

---

## 4. Functional requirements

Screen names, layouts, and component details live in `DESIGN.md`.

### A. Capture and lifecycle

#### F-01 — Capture notifications through a notification listener
**Requirement.** The app MUST implement a notification-listener service that receives posted, updated, and removed notifications and persists each one locally. Capture MUST begin only after the service reports it is connected to the system, and MUST NOT be attempted before that.

**Acceptance criteria**
- AC-01.1 With notification access granted and the master switch on, when another app posts a notification, then within 2 s a new record appears at the top of the Inbox showing the app label, the title, the body text, and a relative timestamp.
- AC-01.2 When the same notification is updated (same system key), then the existing record is updated in place and moves to the top; no duplicate row is created.
- AC-01.3 When the device reboots, then capture resumes without the user re-granting access and without any visible prompt.
- AC-01.4 When notification access is revoked while the app is running, then the app's status surface reports "access missing" within one screen visit and capture stops cleanly.

**Privacy.** `PR-02`, `PR-09`, `PR-10` — only the allowlisted text fields are stored, in the encrypted database; nothing is retained from the notification's media or person objects.

**Reference.** https://developer.android.com/reference/android/service/notification/NotificationListenerService

#### F-02 — Capture exclusions
**Requirement.** The app MUST NOT capture its own notifications, and MUST NOT create records for notifications that carry no user-visible text (no title, no body, no message list). Work-profile notifications that the system does not deliver to the listener are simply absent; the app MUST NOT attempt to work around that.

**Acceptance criteria**
- AC-02.1 When the app posts its own reminder notification, then no record for it appears in history.
- AC-02.2 When a notification has no title and no body, then no record is created and no error is shown.
- AC-02.3 When a device has a work profile, then the app does not crash and does not display empty app entries for work-profile packages.

**Privacy.** `PR-10` — exclusion list also keeps the app's own operational notifications out of the user's history.

**Reference.** https://developer.android.com/reference/android/service/notification/NotificationListenerService

#### F-03 — Master switch
**Requirement.** A single setting MUST control whether the app captures and suppresses notifications. When off, the app MUST keep its existing history readable and searchable but MUST NOT record new notifications and MUST NOT cancel anything from the shade.

**Acceptance criteria**
- AC-03.1 When the switch is turned off, then a notification posted afterwards does not create a record.
- AC-03.2 When the switch is off and a rule would have hidden a notification, then that notification stays in the shade.
- AC-03.3 When the switch is turned back on, then capture resumes immediately without an app restart.
- AC-03.4 The switch's current state is visible on the settings screen without scrolling and survives process death and reboot.

**Privacy.** `PR-02` — the switch never deletes history; it only stops new collection. Turning it off is not a data-deletion action, and the UI MUST say so.

#### F-04 — Access status and re-request
**Requirement.** The app MUST detect whether notification access is granted and MUST provide one tap that opens the system's notification-access screen for this app. The app MUST NOT claim access is granted unless the system reports it as granted.

**Acceptance criteria**
- AC-04.1 When access is not granted, then the Inbox shows an explanatory panel with one primary action that opens the system notification-access settings.
- AC-04.2 When access is granted while the app is in the background, then returning to the app clears the panel without a restart.
- AC-04.3 The access screen shows the current state as one of: granted, missing, or unknown-until-checked, and never shows "granted" on a guess.

**Privacy.** `PR-01`, `PR-04` — the access check is local and produces no identifier or telemetry.

**Reference.** https://developer.android.com/reference/android/provider/Settings#ACTION_NOTIFICATION_LISTENER_SETTINGS

#### F-05 — Listener resilience
**Requirement.** If the system disconnects the listener, the app MUST recover on its own when the system rebinds it, and MUST NOT show duplicate or lost records as a result. Records that arrive while a database write is in progress MUST be queued, not dropped.

**Acceptance criteria**
- AC-05.1 After the system kills and rebinds the listener, notifications posted afterwards are captured normally.
- AC-05.2 Posting 100 notifications in quick succession results in exactly 100 records (or the correct deduplicated count for updates), with no gaps and no duplicates.
- AC-05.3 A database failure during capture is surfaced as a non-blocking banner with a retry action; it never crashes the listener.

**Privacy.** `PR-02` — the retry queue is in memory only and is cleared when the process dies.

**Reference.** https://developer.android.com/reference/android/service/notification/NotificationListenerService

### B. History and retention

#### F-06 — Active and Dismissed states
**Requirement.** Each record MUST be in exactly one state: **Active** (still considered present) or **Dismissed** (removed from the shade by the user, by the posting app, or by the system). A notification the app itself cancels under a suppression rule MUST remain **Active** and additionally be marked **hidden** (F-07). The state transition MUST be driven by the system's reported removal reason, not by guessing.

**Acceptance criteria**
- AC-06.1 When the user swipes a notification away in the system shade, then its record moves from Active to Dismissed on the next screen refresh, without any user action in our app.
- AC-06.2 When our app cancels a notification under a rule, then the record stays Active and shows the "hidden" marker; it does not appear under Dismissed.
- AC-06.3 When the posting app cancels its own notification, then the record moves to Dismissed.
- AC-06.4 The two tabs' counts always equal the number of records in each state for the current category filter.
- AC-06.5 Records in Dismissed never return to Active, including after an update of the same system key; an update after dismissal creates a new Active record.

**Privacy.** `PR-02` — state is stored locally; the removal reason is stored as a small enum, not as free text.

**Reference.** https://developer.android.com/reference/android/service/notification/NotificationListenerService#onNotificationRemoved(android.service.notification.StatusBarNotification,android.service.notification.NotificationListenerService.RankingMap,int

#### F-07 — Hidden marker and hidden count
**Requirement.** A record MUST carry a boolean "hidden from the shade" flag and a count of how many times the app suppressed a notification for that app/key. The marker MUST be visible on the card and filterable.

**Acceptance criteria**
- AC-07.1 A suppressed notification shows a visible marker and short explanation naming the rule that suppressed it (e.g. "hidden: app rule").
- AC-07.2 The hidden flag and its reason are shown on the per-app sheet (F-17) and counted in Insights (F-33).
- AC-07.3 Filtering by "hidden" shows only records with the flag set; clearing the filter restores the full list.
- AC-07.4 A record suppressed twice for the same key counts two suppression events, and the most recent reason is displayed.

**Privacy.** `PR-10` — reasons are enum values, not captured text.

#### F-08 — Retention settings
**Requirement.** The app MUST offer, and apply, these retention controls with the stated defaults:

| Control | Default | Behaviour when on |
|---|---|---|
| Auto-dismiss after N days | on, 7 days | Records in Active older than N days move to Dismissed |
| Auto-delete | on | A daily sweep deletes records past the retention window |
| Auto-delete frequency | 14 days | The retention window used by the sweep |
| Limit history size | on, 2000 records | Oldest records beyond the limit are deleted after each capture batch |

**Acceptance criteria**
- AC-08.1 Changing the frequency to 7 days and running the sweep deletes records older than 7 days, and the counts in Insights and Inbox drop accordingly on refresh.
- AC-08.2 With the limit set to 2000, importing or capturing 2001 records leaves exactly 2000, and the deleted one is the oldest.
- AC-08.3 Turning auto-delete off stops deletions; the sweep runs but removes nothing.
- AC-08.4 The sweep runs at most once per 24 h and does not block the UI; a progress indicator is not required for it.
- AC-08.5 All four controls persist across reboot.

**Privacy.** `PR-07` — the sweep is the only automatic deletion path and uses the single repository delete method so FTS rows go with the records.

#### F-09 — Manual deletion actions
**Requirement.** The app MUST offer these deletions, each behind a confirmation that states how many records will be removed, and each showing a result confirmation afterwards:

1. Delete all records.
2. Delete records older than the retention window.
3. Delete all Dismissed records.
4. Delete all records the app suppressed (hidden).
5. Delete records from OS-owned packages (see Q-06 for the package set).
6. Delete records by selected app groups.

**Acceptance criteria**
- AC-09.1 Each action shows a confirmation naming the affected records count before deleting; cancelling changes nothing.
- AC-09.2 After a confirmed deletion, the list, tab counts, and Insights reflect the new totals without a restart.
- AC-09.3 "Delete all" also clears search results and resets the size shown on the export screen to its empty value.
- AC-09.4 Delete-by-group with several groups selected deletes the union of that selection.
- AC-09.5 Deletions are irreversible and the confirmation says so; no undo is offered for bulk deletion.

**Privacy.** `PR-07` — bulk deletion also purges FTS entries in the same transaction.

#### F-10 — Delete everything and reset
**Requirement.** In addition to F-09, the app MUST provide a "delete all data and reset" action that removes the database, search index, settings, group assignments, reminders, and the stored database key, returning the app to first-run state.

**Acceptance criteria**
- AC-10.1 After the reset, the app shows the first-run screen and the history is empty.
- AC-10.2 After the reset, the previously exported settings (if any) are not automatically restored.
- AC-10.3 The reset requires an explicit typed or double confirmation and states that it cannot be undone.
- AC-10.4 The database file no longer exists on disk after the reset completes.

**Privacy.** `PR-07`, `PR-03`.

### C. Inbox

#### F-11 — Inbox list and notification card
**Requirement.** The Inbox MUST show records newest first in a single scrolling list. Each card MUST show: the source app's icon, the app label, the relative timestamp, the title, the body text (collapsed to at most 4 lines unless expanded), and — where present — the stack-count badge (F-12) and the hidden marker (F-07).

**Acceptance criteria**
- AC-11.1 Cards are ordered by most recent activity; an updated notification moves to the top.
- AC-11.2 A card with a long body truncates at 4 lines and offers an expand affordance that reveals the full stored text (which is itself truncated at the capture limit in F-01).
- AC-11.3 The app icon is displayed at 40 dp with a rounded shape; when the icon cannot be resolved, a neutral placeholder derived from the app label's first letter is shown instead.
- AC-11.4 The app label is resolved from the package on first display and cached; it survives app updates that change the label only after the cache entry is invalidated on the next capture.
- AC-11.5 VoiceOver/TalkBack announces a card as one item: app label, time, title, then body.

**Privacy.** `PR-05` (masked values), `PR-09` (no images from the notification), `PR-11`.

#### F-12 — Stack-count badge
**Requirement.** When the underlying notification reports a stack count (the platform's numeric "number" field) greater than zero, the card MUST show that number as a badge. If the field is absent but the notification is a group summary, the badge MUST show the number of Active records the app holds for that group, and only when that number is greater than one. If neither applies, no badge is shown.

**Acceptance criteria**
- AC-12.1 A notification posted with a numeric count of 8 shows a badge reading 8.
- AC-12.2 A group summary with three active children shows 3.
- AC-12.3 An ordinary notification shows no badge and no empty space where a badge would be.
- AC-12.4 Badge values are never negative, never zero-visible, and never exceed the value the system reported.

**Privacy.** `PR-10` — the badge is derived from platform metadata; no additional content is read.

**Reference.** https://developer.android.com/reference/android/app/Notification

#### F-13 — Relative timestamps
**Requirement.** Timestamps MUST be relative for recent records and absolute for old ones, using locale-aware formatting: under 60 s → a single "a moment ago" style phrase; under 60 min → minutes; under 24 h → hours; under 7 days → days; otherwise a short date. Text MUST come from resources with quantity plurals.

**Acceptance criteria**
- AC-13.1 A record captured 30 s ago shows the just-now phrase; after 61 s it shows the one-minute phrase with the correct plural.
- AC-13.2 A record older than 7 days shows a date, not "8 days ago".
- AC-13.3 Timestamps update while the screen is open at least once a minute without scrolling.
- AC-13.4 In a right-to-left locale the timestamp order and the layout mirror correctly.

**Privacy.** `PR-10`.

#### F-14 — State tabs and category filter
**Requirement.** The Inbox MUST provide Active/Dismissed tabs and a category filter that opens as a bottom sheet listing "All" plus the user's app groups (F-22) with a count per group. Only one group is active at a time. The current group's name MUST be visible on the collapsed filter control.

**Acceptance criteria**
- AC-14.1 Selecting a group filters both tabs and updates the tab counts to the filtered set.
- AC-14.2 Selecting "All" restores the full list; the filter control shows "All".
- AC-14.3 The filter sheet closes on selection and on back, and pressing back inside the sheet does not navigate the app backwards.
- AC-14.4 The filter selection survives rotation and process death within the same session; it MAY reset on cold start (documented in `DESIGN.md`).
- AC-14.5 Groups with zero matching records still appear, with a zero count, and selecting one shows the empty state.

**Privacy.** `PR-13` — a group is a local label set; no external category lookup is sent anywhere.

#### F-15 — Dismiss all in the current view
**Requirement.** A top-bar action MUST move every Active record in the current view to Dismissed. It MUST NOT cancel notifications in the system shade and MUST NOT delete records. It MUST be undoable for the length of the snackbar.

**Acceptance criteria**
- AC-15.1 With 12 Active records visible, tapping the action moves all 12 to Dismissed and the Active tab shows the empty state.
- AC-15.2 Notifications remain visible in the system shade after the action (our app does not touch them).
- AC-15.3 The snackbar offers undo; undoing restores all 12 to Active with their previous timestamps and order.
- AC-15.4 On the Dismissed tab the action is disabled or hidden.

**Privacy.** `PR-02` — it is a local state change, reversible, with no effect outside the app.

#### F-16 — Swipe actions and undo
**Requirement.** Swiping a card MUST offer two actions: dismiss (moves to Dismissed) and delete (removes the record). Both MUST be undoable while the snackbar is visible. Swipes MUST be discoverable by screen readers through explicit custom actions.

**Acceptance criteria**
- AC-16.1 Swiping in one direction dismisses and shows a snackbar with undo; undoing restores the record to its exact previous position and state.
- AC-16.2 Swiping in the other direction deletes and shows a snackbar with undo; undoing restores the record with identical values.
- AC-16.3 The direction-to-action mapping is identical on every list that supports swiping and is documented in the app's help text.
- AC-16.4 TalkBack users can perform both actions from the accessibility actions menu without swiping.
- AC-16.5 A fast sequence of swipes does not lose records or leave the list in an inconsistent state.

**Privacy.** `PR-07` — delete goes through the single repository path so search index entries go too.

#### F-17 — Per-app history sheet
**Requirement.** Tapping a card MUST open a sheet showing that app's history: app icon, app label, total count, Active/Dismissed tabs, and that app's records with expandable bodies. The sheet MUST offer dismiss-all and delete-all scoped to that app.

**Acceptance criteria**
- AC-17.1 The sheet's header shows the correct app label and total record count for that app within the current category filter (or globally if the sheet states "all").
- AC-17.2 Tabs inside the sheet filter only that app's records.
- AC-17.3 The scoped delete removes only that app's records and returns to the Inbox with updated counts.
- AC-17.4 Dismissing the sheet with back or scrim returns to the Inbox with the same scroll position and filter.
- AC-17.5 The sheet is presented as a Material 3 modal bottom sheet, expands to full height on small screens, and is usable one-handed.

**Privacy.** `PR-05`, `PR-02`.

#### F-18 — Empty, loading, and error states
**Requirement.** Every list surface MUST define four states: **empty** (no records for the current filter), **loading** (initial read in progress), **error** (read failed), and **populated**. Empty states MUST include the privacy reassurance line; errors MUST include a retry action and MUST NOT expose stack traces.

**Acceptance criteria**
- AC-18.1 A fresh install shows the empty state with one line of explanatory text and the privacy reassurance, plus a shortcut to the access screen if access is missing.
- AC-18.2 The loading state appears only if the first read takes longer than 300 ms, and never flashes on fast reads.
- AC-18.3 A forced database error shows an error state with a retry action that succeeds once the cause is cleared.
- AC-18.4 The empty state does not appear while data is still loading (no empty-then-populate flash).
- AC-18.5 The privacy reassurance line is the same string resource everywhere it appears.

**Privacy.** `PR-01` — the reassurance line must be true of the build: it may only claim on-device storage and no network, which §5 guarantees.

### D. Classification and suppression

#### F-19 — Rule-based tagging
**Requirement.** Each captured record MUST be tagged by deterministic local rules at capture time, with the matched rule recorded so the UI can explain it. Tags: **OTP**, **Transaction**, **Promotional**, **Group chat**, **Content**. Rules MUST use, in this order of preference: platform-provided notification category and flags; then a resource-based keyword list; then the app's derived group (F-23). Rules MUST be data-driven (keyword lists in resources, one file per language) so they can be reviewed and extended without touching logic.

**Acceptance criteria**
- AC-19.1 A notification flagged by the platform as a promotion is tagged Promotional even if its text matches no keyword.
- AC-19.2 A message-style notification from a group conversation is tagged Group chat; the same app's one-to-one message is not.
- AC-19.3 A notification containing a 4–8 digit code in an OTP context is tagged OTP and stores the code in a dedicated field, masked in the UI.
- AC-19.4 A bank debit alert with a currency amount and a debit keyword is tagged Transaction.
- AC-19.5 The record detail shows which rule produced each tag, in plain language.
- AC-19.6 Tagging a notification never modifies the notification itself and never throws; an unmatched notification is untagged, not an error.
- AC-19.7 Tagging completes within 50 ms per notification on a mid-range device and never blocks the listener callback.

**Privacy.** `PR-05` (OTP field is masked by default), `PR-10` (tags are enums), `PR-02` (rules run locally).

**Reference.** https://developer.android.com/reference/android/app/Notification

#### F-20 — Suppression of notifications by rule
**Requirement.** When a suppression rule matches a posted notification, the app MUST cancel that notification from the shade using the listener's cancel operation, mark the record hidden with the rule's reason, and keep the record Active. Suppression MUST NOT be attempted for notifications the system reports as non-clearable or ongoing. The app MUST state the limits of this technique in the app and in the repo docs: cancellation happens after posting, so a brief heads-up display, sound, or vibration may already have occurred; ongoing notifications cannot be removed.

**Acceptance criteria**
- AC-20.1 With "hide promotions" on, a promotion posted afterwards disappears from the shade within 2 s and appears in history marked hidden with the promotion reason.
- AC-20.2 With the same rule on, a non-promotional notification is unaffected and stays in the shade.
- AC-20.3 A music-player ongoing notification is never cancelled, even if it matches a keyword rule; it is recorded with a visible note that it could not be hidden.
- AC-20.4 Turning the rule off restores normal behaviour immediately for subsequent notifications.
- AC-20.5 The app's explanation of hiding is reachable from the rule's screen in one tap.

**Privacy.** `PR-02` — suppression decisions and outcomes stay local; the app stores only the enum reason.

**Reference.** https://developer.android.com/reference/android/service/notification/NotificationListenerService#cancelNotification(java.lang.String

#### F-21 — Per-app rules
**Requirement.** The app MUST provide a per-app switch list with two tabs (allowed / suppressed) and a search box. Default is allowed for every app. Toggling an app to suppressed MUST hide its notifications from the shade from then on. The tab grammar MUST show which state the list represents in plain language, and each row MUST state the app's current effect in words.

**Acceptance criteria**
- AC-21.1 Toggling an app to suppressed moves it to the suppressed tab and hides its next notification from the shade.
- AC-21.2 Each tab lists only apps in that state, sorted by label, with counts per tab.
- AC-21.3 Searching filters both tabs by app label substring, case-insensitive, without a network call and without a noticeable delay for 200 apps.
- AC-21.4 The explanation line at the top of each tab describes what that state does to notifications.
- AC-21.5 Rule changes apply to notifications posted after the change and do not retroactively alter already-stored records.

**Privacy.** `PR-13` — labels are resolved only for apps that appear in the list; the list is built from apps with history plus apps the user has explicitly configured.

#### F-22 — App groups
**Requirement.** The app MUST support user-defined app groups used for filtering (F-14), bulk deletion (F-09), and the Feeds view (F-24). A group has a name and zero or more member apps. One seeded group ("All") MUST always exist, MUST contain every app implicitly, and MUST NOT be editable or deletable. Users MUST be able to create, rename, delete groups and add or remove member apps; a group's row MUST show its member count and offer delete-notifications, edit, and delete actions.

**Acceptance criteria**
- AC-22.1 Creating a group with a duplicate name is rejected with an inline message.
- AC-22.2 Deleting a group asks for confirmation, removes the group only, and leaves its member apps and their records untouched.
- AC-22.3 A group's member count updates immediately after an assign/unassign without leaving the screen.
- AC-22.4 "Delete notifications" on a group row removes the group's records after confirmation, then leaves the group itself intact.
- AC-22.5 An app may belong to more than one group; removing it from one group does not affect the others.
- AC-22.6 The All group cannot be renamed or deleted and its row exposes no edit actions.

**Privacy.** `PR-13` — group membership is local metadata; no app inventory is uploaded or exported by default (exports include groups only with the user's explicit selection, F-38).

#### F-23 — Derived categories
**Requirement.** On first sight of an app, the app MUST derive a category from the platform's declared application category and seed the app's group membership from it. The mapping MUST be documented in `DESIGN.md` and MUST be user-overridable. Where the platform reports no category, the app MUST use an "Other" bucket.

**Acceptance criteria**
- AC-23.1 A newly seen social app lands in the Social group without user action.
- AC-23.2 An app with no declared category lands in "Other".
- AC-23.3 A user override survives app updates of the source app and future captures.
- AC-23.4 The mapping table in `DESIGN.md` lists every platform category constant used, with its target group.
- AC-23.5 Derivation never requires a network lookup or a bundled database of package names.

**Privacy.** `PR-13`, `PR-01` — derivation reads only the installed app's own declared metadata.

**Reference.** https://developer.android.com/reference/android/content/pm/ApplicationInfo#category

#### F-24 — Feeds view
**Requirement.** A dedicated "Feeds" destination MUST show notifications from content-type apps only, with a horizontally scrollable chip row (seeded from the content groups: News, Audio, Video, Images, plus "All"), Active/Dismissed tabs, and a list/grid presentation toggle that persists per session.

**Acceptance criteria**
- AC-24.1 Feeds shows only records from apps whose category is one of the content categories, or that the user has explicitly marked as content.
- AC-24.2 Selecting a chip filters the feed; "All" shows every content category.
- AC-24.3 The grid presentation shows the same records in a 2-column grid on phones and adapts to more columns on wider windows; the toggle state is reflected in the icon and its accessibility label.
- AC-24.4 Switching tabs preserves the selected chip and presentation.
- AC-24.5 With no content records, the empty state explains which app categories feed this view and offers a link to group management.

**Privacy.** `PR-10`.

### E. Search

#### F-25 — Full-text search
**Requirement.** Search MUST query stored history by title, body, and app label. Results MUST be ranked by recency and MUST highlight matched substrings. Queries MUST be debounced, MUST execute off the main thread, and MUST work with no network access.

**Acceptance criteria**
- AC-25.1 A query matching a word in a body returns that record within 200 ms for a 2000-record database on a mid-range device.
- AC-25.2 Multiple words are ANDed: a record must match all terms.
- AC-25.3 Matching is case-insensitive and prefix-aware, so a partial word matches.
- AC-25.4 Results show the same card anatomy as the Inbox, plus a highlighted match.
- AC-25.5 An empty query shows the discovery state (F-26), not an empty result list.
- AC-25.6 Search respects the current Active/Dismissed filter when one is applied, and states which scope it used.

**Privacy.** `PR-02`, `PR-05` — OTP digits are excluded from the search index while masking is on, so searching cannot confirm a guessed code.

**Reference.** https://developer.android.com/reference/androidx/room/Fts4

#### F-26 — Search shortcuts and quick filters
**Requirement.** The search screen MUST show a shortcut row with cards for OTP, Promotional, and Transaction, each showing how many matching records exist, plus a category carousel for the user's groups. Tapping a card MUST open a results sheet scoped to that tag.

**Acceptance criteria**
- AC-26.1 Each card's count equals the number of records carrying that tag in the current scope.
- AC-26.2 A card with zero matches is disabled and shows zero rather than navigating to an empty sheet.
- AC-26.3 The results sheet reuses the per-app sheet anatomy (app header, tabs, expandable rows) with the tag as its title.
- AC-26.4 The shortcut row scrolls horizontally without clipping and is fully reachable by keyboard and screen reader.

**Privacy.** `PR-05` — OTP card counts records, never displays codes.

### F. Assistant

#### F-27 — One-time code reveal and copy
**Requirement.** For an OTP-tagged record the app MUST mask the code in all list surfaces and offer an explicit reveal plus a copy action. Copying MUST give visible confirmation (and MUST respect the platform's own clipboard confirmation on Android 13+).

**Acceptance criteria**
- AC-27.1 A masked code appears as a fixed-width mask, and revealing it requires a tap on the reveal control.
- AC-27.2 Copy places only the digits on the clipboard, not the whole message.
- AC-27.3 Confirmation appears after copying and does not duplicate the system's clipboard toast on Android 13+.
- AC-27.4 After leaving and re-entering the screen, the code is masked again.
- AC-27.5 If no code can be extracted from a tagged record, the copy action is not shown.

**Privacy.** `PR-05`, `PR-12`, `PR-11` (never logged).

**Reference.** https://developer.android.com/develop/ui/views/touch-and-input/copy-paste

#### F-28 — Automatic copy of one-time codes (opt-in)
**Requirement.** An off-by-default setting MUST allow the app to copy a detected one-time code to the clipboard automatically when such a notification arrives. When off, the app MUST NOT touch the clipboard.

**Acceptance criteria**
- AC-28.1 With the setting off, an OTP notification leaves the clipboard unchanged.
- AC-28.2 With the setting on, the clipboard contains exactly the code after the notification arrives.
- AC-28.3 The setting's help text states that clipboard contents may be visible to other apps and to the system clipboard UI.
- AC-28.4 Turning the setting on requires an inline confirmation that mentions the clipboard risk.

**Privacy.** `PR-12`.

#### F-29 — Assistant digest
**Requirement.** An assistant screen MUST summarise recent tagged activity locally: counts of one-time codes, transactions, and promotions in the last 24 hours, with a shortcut into filtered history for each. Summaries MUST be generated from stored records only; no external model, service, or network call is involved.

**Acceptance criteria**
- AC-29.1 The digest's counts reconcile exactly with the counts produced by the corresponding search shortcuts.
- AC-29.2 Each digest row opens the matching filtered list.
- AC-29.3 With no tagged records the screen shows an explanatory empty state and keeps both toggles usable.
- AC-29.4 Nothing on this screen displays a full one-time code.

**Privacy.** `PR-05`, `PR-01`.

### F. Reminders

#### F-30 — Reminder list and editing
**Requirement.** The app MUST support user-created reminders: a title, an optional note, and a date-time. A reminder is a **re-alert**: it picks one notification already captured by the app (by its stored title and body) and schedules the app to re-post that notification at the chosen date-time so the user notices it again. Users MUST be able to create, edit, and delete reminders; the list MUST show upcoming reminders first, and a past reminder MUST be visually distinguished. An empty list MUST show an explanation and a create action.

**Acceptance criteria**
- AC-30.1 Creating a reminder with a title, note, and future time adds it to the list immediately.
- AC-30.2 A reminder with a past time is rejected at save with an inline message.
- AC-30.3 Editing a reminder reschedules its delivery; deleting one cancels its delivery.
- AC-30.4 An empty list shows the explanation and a working create action.
- AC-30.5 The list survives reboot with correct times in the device's current time zone; changing the time zone re-evaluates pending reminders.
- AC-30.6 A reminder is linked to one existing record: creating it requires picking a captured notification, and the reminder card shows that notification's title, body preview, and app label.
- AC-30.7 Deleting the original notification record cancels any pending reminder linked to it.

**Privacy.** `PR-02` — reminder text is stored in the same encrypted database.

#### F-31 — Reminder delivery
**Requirement.** A reminder MUST post a local notification at its time, with an accuracy target of ±15 minutes (inexact scheduling; the app MUST NOT request exact-alarm permission). The reminder notification re-posts the linked captured notification's title and body under the app's own identity (not the original app's), with an action that opens the reminder list when tapped. If notification posting permission is missing at delivery time, the reminder MUST remain in the list as missed, and the app MUST surface the permission gap when the reminder is created and when it fires.

**Acceptance criteria**
- AC-31.1 A reminder due in 2 minutes fires within 15 minutes of its time on a device in normal use.
- AC-31.2 The reminder notification re-posts the linked record's title and body text, and tapping it opens the reminder list.
- AC-31.3 With posting permission denied, creating a reminder shows the permission explanation, and after the time passes the reminder is marked missed.
- AC-31.4 Reminders continue to fire after reboot without the app being opened.
- AC-31.5 Only one reminder notification exists per reminder; re-firing an edited reminder replaces the previous notification.

**Privacy.** `PR-02`, `PR-04` — reminder notifications contain only the user's own text.

**Reference.** https://developer.android.com/topic/libraries/architecture/workmanager · https://developer.android.com/develop/ui/views/notifications/notification-permission

### G. Insights

#### F-32 — Insights aggregation
**Requirement.** An insights screen MUST show, for Today, the last 7 days, and the last 30 days: total record count, a per-app breakdown of count and number of times the app suppressed that app's notifications, and the app's share of the total. Aggregation MUST run in the database, not in memory over all records.

**Acceptance criteria**
- AC-32.1 Totals for each range equal the number of records whose capture time falls in that range, in the device's local day boundaries.
- AC-32.2 Per-app rows show count and suppression count, and rows sum to the total.
- AC-32.3 Switching ranges updates the chart and list without leaving the screen and without a visible recomputation pause beyond 300 ms for 2000 records.
- AC-32.4 Records deleted or purged disappear from insights on the next refresh.
- AC-32.5 The screen never displays notification body text, only counts, labels, and icons.

**Privacy.** `PR-10` — aggregation exposes counts, not content.

#### F-33 — Insights presentation
**Requirement.** The insights screen MUST present a bar chart of the top apps (up to 8, with the remainder grouped as "Other") plus a full ranked list below it, in a single scrollable column. The chart MUST be accessible as text to screen readers.

**Acceptance criteria**
- AC-33.1 The chart's bars are ordered by count and match the ranked list order.
- AC-33.2 With more than 8 apps, an "Other" bar aggregates the rest and its row expands to the full list.
- AC-33.3 TalkBack reads the chart as a list of app and count pairs.
- AC-33.4 An empty range shows a zero-total empty state, never a broken or blank chart.
- AC-33.5 No pinch-to-zoom gesture is required to read any value.

**Privacy.** `PR-10`.

### H. Settings, presentation, and safety

#### F-34 — Apps screen
**Requirement.** An apps screen MUST list every app that has produced at least one notification, showing icon, label, package name, and a count, sorted by label, with the total at the top. Each row MUST offer one action that opens that app's system notification settings.

**Acceptance criteria**
- AC-34.1 The list contains exactly the apps with stored history; the total matches the list length.
- AC-34.2 Rows are sorted by label using locale collation.
- AC-34.3 The row action opens the system settings screen for that package, and back returns to our app.
- AC-34.4 If the system settings screen cannot be opened for a package, the app shows a message instead of crashing.
- AC-34.5 The package name is shown in a monospace treatment and is selectable/copyable.

**Privacy.** `PR-13` — the list is derived from history, so no full install inventory is needed.

**Reference.** https://developer.android.com/reference/android/provider/Settings#ACTION_APP_NOTIFICATION_SETTINGS

#### F-35 — Appearance
**Requirement.** The app MUST support theme mode system/light/dark, Pure Black (AMOLED) dark mode, dynamic color (on by default where the platform supports it), and a small set of built-in fallback palettes for devices without dynamic color. Theme changes MUST apply without restart.

**Acceptance criteria**
- AC-35.1 On Android 12+, changing the wallpaper-based colour source changes the app's accent colours after returning to the app.
- AC-35.2 On devices without dynamic color, the fallback palette is applied and the dynamic-colour setting is hidden or explained.
- AC-35.3 Selecting dark mode while the system is light makes every screen dark immediately, with no restart and no flash of the wrong theme.
- AC-35.4 Text contrast meets WCAG AA in every palette in both modes; the audit list is recorded in `DESIGN.md`.
- AC-35.5 The selected mode and palette survive process death.

**Privacy.** None beyond `PR-02` (setting stored locally).

**Reference.** https://developer.android.com/develop/ui/compose/designsystems/material3

#### F-36 — App lock
**Requirement.** An optional app lock MUST gate access to the app's UI using the platform biometric prompt, falling back to device credential. When enabled, the lock MUST engage on cold start and after the app has been in the background for 60 s. A failed or cancelled authentication MUST leave the app locked.

**Acceptance criteria**
- AC-36.1 With the lock on, cold start shows a lock screen, not history.
- AC-36.2 Authenticating successfully shows the Inbox.
- AC-36.3 Cancelling the prompt leaves the app locked and offers a retry.
- AC-36.4 On a device with no enrolled biometric, enabling the lock explains the requirement and offers device-credential-only mode.
- AC-36.5 While locked, the recent-apps preview shows no notification content (see `PR-08`).
- AC-36.6 Turning the lock off requires a successful authentication first.

**Privacy.** `PR-08`.

**Reference.** https://developer.android.com/identity/sign-in/biometric-auth

#### F-37 — Encrypted export and restore
**Requirement.** The app MUST export selected data to a user-chosen file and import it back using permissionless Scoped Storage: Android's Storage Access Framework (`ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT` with `CATEGORY_OPENABLE` and broad `*/*` MIME matching, launched directly without `resolveActivity()` gating) as the primary flow, with a zero-permission fallback (`MediaStore.Downloads` on API 29+ or app-external files on API 26–28) if a device lacks a system document picker (`ActivityNotFoundException`). Exports MUST be encrypted with a user-supplied passphrase (AES-256-GCM, passphrase-derived key) and MUST contain a versioned header so future formats can be recognised. The user MUST be able to choose whether notification records are included, separately from settings, rules, and groups.

**Acceptance criteria**
- AC-37.1 Exporting with "include notifications" off produces a file that restores rules, groups, and settings but no records.
- AC-37.2 Importing a file produced by the same version restores exactly the exported rows and reports counts for each restored category.
- AC-37.3 Importing with a wrong passphrase fails with a clear message and changes nothing.
- AC-37.4 Importing a newer format version fails with a message naming the version, without partial writes (transactional import).
- AC-37.5 The export screen shows the file's size and the time of the last successful export.
- AC-37.6 No file is written unless the user completes the system file-creation flow; cancelling writes nothing. On devices without a system document picker (`ActivityNotFoundException`), the zero-permission `MediaStore.Downloads` (API 29+) / app-external fallback writes only after passphrase confirmation and displays the exact saved path.

**Privacy.** `PR-06`, `PR-03`.

#### F-38 — About, licences, and policy
**Requirement.** An about screen MUST show the app version and build number, a changelog entry point, the app's own privacy policy text (bundled, readable offline, describing exactly what §3 and §5 permit), an open-source licence list that includes every third-party dependency, and a contact route that does not send data. The screen MUST NOT link to social networks, a beta programme, or a store rating flow in v1.

**Acceptance criteria**
- AC-38.1 The displayed version matches the installed package's version name and code.
- AC-38.2 The licence list includes every dependency present in the release build, generated from the build rather than hand-maintained.
- AC-38.3 The privacy policy page states that the app holds no network permission and stores data only on device, and both statements are true of the build.
- AC-38.4 All informational pages open offline and render in dark mode.
- AC-38.5 No link on the screen opens an external browser.

**Privacy.** `PR-01`, `PR-04`.

#### F-39 — Access and battery screens
**Requirement.** An access screen MUST show notification-access state with a one-tap route to the system setting, a permission-reset route (revoke and re-request), and a battery-optimisation row that opens the system battery-optimisation settings for this app. The app MUST NOT request exemption from battery optimisation programmatically.

**Acceptance criteria**
- AC-39.1 The notification-access row reflects the real grant state and opens the system screen.
- AC-39.2 The reset action re-checks state after returning and reports the new state.
- AC-39.3 The battery row opens system settings; no exemption dialog is triggered by our app.
- AC-39.4 Each row has a one-line explanation of why it matters, in our own words.

**Privacy.** `PR-04`.

**Reference.** https://developer.android.com/training/permissions/overview

### I. Platform behaviour and quality

#### F-40 — Navigation shell and system UI
**Requirement.** The app MUST use a four-destination bottom navigation (Inbox, Search, Feeds, Settings), MUST draw edge to edge with correct inset handling, MUST support predictive back, and MUST keep state per destination.

**Acceptance criteria**
- AC-40.1 Switching destinations preserves each destination's scroll position and filter for the session.
- AC-40.2 Content is never obscured by the status or navigation bars, in gesture and 3-button navigation, in portrait, landscape, split-screen, and on a tablet.
- AC-40.3 The back gesture shows a predictive preview of the destination it will reveal, and completes without a visual jump.
- AC-40.4 Re-selecting the current destination scrolls its list to the top.
- AC-40.5 Back from a nested screen returns to the destination with its previous scroll position.

**Privacy.** None.

**Reference.** https://developer.android.com/develop/ui/compose/system/insets · https://developer.android.com/guide/navigation/custom-back/predictive-back-gesture

#### F-41 — No network capability
**Requirement.** The release and debug merged manifests MUST NOT contain `android.permission.INTERNET`, and no dependency may obtain network access by other means.

**Acceptance criteria**
- AC-41.1 A unit test asserting the merged manifest's permission list fails if `INTERNET` or `QUERY_ALL_PACKAGES` appears.
- AC-41.2 The app performs no DNS, socket, or HTTP call: with the device in airplane mode, every feature behaves identically.
- AC-41.3 The permission list on the access screen matches §5 exactly.

**Privacy.** `PR-01`, `PR-04`.

**Reference.** https://developer.android.com/reference/android/Manifest.permission#INTERNET

#### F-42 — First run
**Requirement.** On first launch the app MUST explain, in three short steps, what it does, what it stores, and how to grant notification access, then hand over to the Inbox. Skipping MUST be possible; the Inbox then shows the access panel (F-04).

**Acceptance criteria**
- AC-42.1 A fresh install shows the introduction and never shows an empty inbox without the access explanation.
- AC-42.2 The introduction's permission step opens the system notification-access screen and reflects the result on return.
- AC-42.3 Skipping lands on the Inbox with the access panel visible.
- AC-42.4 The introduction is not shown again after completion, but is reachable from the access screen.

**Privacy.** `PR-01` — the introduction states the on-device-only design and links to the policy page.

**Reference.** https://developer.android.com/training/permissions/requesting

#### F-43 — Accessibility and input
**Requirement.** Every interactive element MUST expose a label, MUST meet 48 dp touch targets, MUST be operable with a keyboard and a switch device, and MUST honour the system font scale up to 200% without clipping. Colour MUST never be the only carrier of meaning.

**Acceptance criteria**
- AC-43.1 A TalkBack pass over every screen reaches every action and reads sensible labels; no unlabelled icon buttons exist.
- AC-43.2 At 200% font scale, no text is clipped or overlapped on any screen, including the settings rows and the insights chart.
- AC-43.3 State (active/dismissed/hidden, on/off) is conveyed by text or shape as well as colour.
- AC-43.4 Keyboard traversal reaches the bottom navigation, filter sheet, and card actions in a logical order.
- AC-43.5 All animations respect the system "remove animations" setting.

**Privacy.** None.

**Reference.** https://developer.android.com/guide/topics/ui/accessibility

#### F-44 — Failure surfacing
**Requirement.** Failures MUST be surfaced in the UI at the point of failure, in plain language, with a next action. The app MUST NOT fail silently, MUST NOT show raw exception text, and MUST NOT block the notification listener because a UI or database operation failed.

**Acceptance criteria**
- AC-44.1 A database write failure shows a retryable banner and keeps previously captured records intact.
- AC-44.2 A failed import or export reports which step failed and leaves data unchanged.
- AC-44.3 Every error string is a resource and contains no exception class names, file paths, or package internals.
- AC-44.4 No failure produces a crash dialog during normal operation of the test script in `DESIGN.md` §13.

**Privacy.** `PR-11`.

**Reference.** https://developer.android.com/topic/architecture/recommendations

---

## 5. Permissions

### 5.1 Permissions requested

| Permission | Kind | Applies to | Why it is needed | What it does **not** grant |
|---|---|---|---|---|
| `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE` | Service-level binding permission, declared on the listener service; granted by the user through the system notification-access toggle | All supported versions (API 26+) | The only supported way to receive posted/removed notifications. Without it the app cannot see any notification. | No access to notification content of apps the user has not enabled for this listener; no access to media, contacts, or message databases. |
| `android.permission.POST_NOTIFICATIONS` | Runtime permission | **Android 13 (API 33) and higher** | Needed to post the app's own reminders and, if ever added, a foreground notice. Not needed to *read* notifications. | No ability to post on other apps' behalf. |
| `android.permission.USE_BIOMETRIC` | Normal permission (no runtime prompt) | Android 9 (API 28) and higher | Required by the biometric prompt used for the optional app lock. | No access to biometric data; the app only receives pass/fail. |
| `android.permission.USE_FINGERPRINT` | Normal permission, `maxSdkVersion="27"` | Android 8.0–8.1 (API 26–27) | Backwards compatibility for the same lock on older devices. | Same as above. |

### 5.2 Permissions deliberately **not** requested

| Permission | Why not |
|---|---|
| `android.permission.INTERNET` / `ACCESS_NETWORK_STATE` | The product has no network feature. Absence is a verifiable privacy guarantee (`F-41`, `PR-01`). |
| `android.permission.QUERY_ALL_PACKAGES` | Not needed: app labels and icons are resolved only for packages that produced notifications, and the app-picker uses a narrow `<queries>` declaration for launcher apps (documented pattern), not a blanket inventory (`PR-13`). |
| `android.permission.RECEIVE_BOOT_COMPLETED` | Nothing needs to run at boot: the system rebinds the listener, and WorkManager reschedules its own work. |
| `android.permission.FOREGROUND_SERVICE` (any type) | No long-running work exists. The listener is a bound service, retention sweeps and reminders are short WorkManager jobs. |
| `android.permission.SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM` | Reminders are inexact by design (`F-31`); avoids a restricted permission and its store-policy burden. |
| `android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | The app never asks for an exemption; it only deep-links to the settings screen (`F-39`). |
| `READ_/WRITE_EXTERNAL_STORAGE`, `READ_MEDIA_*`, `MANAGE_EXTERNAL_STORAGE` | Export/import uses permissionless Scoped Storage: Android's Storage Access Framework (`ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT`) with a zero-permission `MediaStore.Downloads` (API 29+) / app-external fallback when a device lacks a document picker. No storage permissions are requested. |
| `VIBRATE`, `USE_FULL_SCREEN_INTENT`, `SYSTEM_ALERT_WINDOW`, accessibility service, device admin | No feature requires them. |
| Any advertising-ID or install-referrer permission | No ads, no attribution (`PR-04`). |

### 5.3 Permission behaviour requirements

- The app MUST NOT block first launch on `POST_NOTIFICATIONS`; it MUST request it at the first moment the user creates a reminder (`F-31`), and explain the consequence of denial.
- Denial MUST NOT disable notification capture, search, rules, or export.
- Notification access is requested through the system settings screen, never simulated: the app must remain usable (read-only history) while access is missing.
- Every permission denial path MUST be re-testable: the access screen offers a reset route (`F-39`).

**Reference.** https://developer.android.com/guide/topics/permissions/overview · https://developer.android.com/develop/ui/views/notifications/notification-permission

---

## 6. Out of scope for v1

These capabilities are intentionally excluded from v1 to preserve NotiCue's strict offline and privacy guarantees.

| # | Excluded capability | Rationale | Revisit |
|---|---|---|---|
| X-01 | **On-device ML classifier** | v1 prioritizes transparent, auditable, rule-based tagging (`F-19`) so every decision is explainable in plain language. | Future release only with an open, auditable model |
| X-02 | **Deleted-chat / deleted-message recovery** | Reading other apps' private message stores violates app sandboxing, user privacy, and store policy. NotiCue operates strictly on system-delivered notifications. | Never |
| X-03 | **Ads, analytics, crash reporting, remote config, attribution** | Directly contradicts `PR-01` and `PR-04`; the privacy guarantee requires zero network permissions. | Never |
| X-04 | **Telemetry / format upload ("Help us improve")** | Shipping notification text or formats off-device violates `PR-01`. Rule transparency is handled locally in the UI. | Never |
| X-05 | **Cloud / automatic background backup** | v1 exports an encrypted local `.ncbak` file (`F-37`) via user-initiated Scoped Storage only. | Future release with user-chosen local destinations |
| X-06 | **In-app store rating prompts & social tracking links** | Avoids unnecessary outbound prompts and keeps Settings calm and focused. | Optional plain link on release |
| X-07 | **Remote keyword reporting** | Replaced by purely local per-app rule overrides (`F-19`, `F-21`). | Never |
| X-08 | **Pinch-to-zoom on charts** | Ranked horizontal bars with a TalkBack text alternative provide clearer readability without gesture conflicts (`F-33`). | If denser charts are added |
| X-09 | **Exact-alarm reminders** | Reminders use inexact WorkManager scheduling (`F-30`, `F-31`) to avoid restricted exact-alarm permissions. | Only if user-requested |
| X-10 | **Work-profile notification capture** | Android isolates work-profile notifications from personal-profile listeners. | No |
| X-11 | **Pre-posting sound/vibration/heads-up blocking** | No public Android API allows a third-party listener to intercept a notification before posting; suppression runs immediately on post (`F-20`). | If Android adds an API |
| X-12 | **Multi-user / secondary-profile support** | Operates within the installed Android user profile. | Later |

---

## 7. Design decisions

- **Q-01 (`F-15`) — Dismiss-all scope:** Moves visible records to **Dismissed** in-app only (undoable) without clearing active system shade notifications.
- **Q-02 (`F-06`) — Suppressed status:** Suppressed notifications remain **Active** with a visible **Hidden** marker so Insights and Inbox accurately distinguish user-dismissed vs. rule-hidden alerts.
- **Q-03 (`F-16`) — Swipe mapping:** Start-side swipe dismisses; end-side swipe deletes; both offer instant Undo.
- **Q-04 (`F-30`, `F-31`) — Reminders:** Supports both individual notification re-alerts (re-posted under NotiCue's identity) and periodic summaries of waiting suppressed notifications.
- **Q-05 (`F-34`) — App detail & system settings:** App Management opens a unified App Detail screen pairing NotiCue's per-app bypass toggle with direct links to Android's native app notification and channel settings.
- **Q-06 (`F-09`) — System packages:** Explicitly scoped to `android` and `com.android.systemui`.
- **Q-07 (`F-19`, `F-26`) — Smart shortcuts:** Three deterministic shortcut categories: One-time codes, Payments/Transactions, and Promotions.
- **Q-08 (`F-37`) — Local encrypted backup:** User-initiated `.ncbak` encrypted file export/restore via permissionless Scoped Storage (SAF primary + MediaStore.Downloads / app-external fallback).
- **Q-09 (`F-23`) — Category derivation:** Derived on-device from `ApplicationInfo.category` (plus user-editable overrides in Groups), requiring zero static package datasets.
- **Q-10 (`F-24`) — Feeds scope:** Single chronological reading surface with 5 chips (`All`, `News`, `Audio`, `Video`, `Images`) and List/Grid toggle.
- **Q-11 (`F-35`) — Theming:** Material 3 Dynamic Color + Light/Dark/System modes + Pure Black (AMOLED) dark mode + 4 WCAG AA fallback palettes (`Default`, `Slate`, `Moss`, `Clay`).
- **Q-12 (`F-36`) — App lock scope:** Locks the entire app on cold start and after 60 seconds in background, with `FLAG_SECURE`.
- **Q-13 (§1.4) — SDK levels:** `minSdk 26`, `compileSdk`/`targetSdk` 36.
- **Q-14 (§1.3) — Identity:** App name **NotiCue**, application ID `dev.premtechworks.noticue`, tagline *"Your notifications, on your cue."*
- **Q-15 (`F-19`) — Rule resources:** English rule file (`res/raw/rules_en.txt`) loaded dynamically so additional locales can be added without logic changes.

---

## 8. Verification plan

| Layer | What it covers | Requirements |
|---|---|---|
| Unit (JVM) | Rule engine, tag classifier, OTP extraction, relative-time formatting, retention arithmetic, search & masking, Inbox consolidation, persistent suppression & snooze release, reminders & periodic summaries, Insights aggregation, export serialization & crypto round-trip, AMOLED color tokens | F-02, F-08, F-11, F-13, F-19, F-20, F-21, F-25, F-27, F-30, F-32, F-34, F-35, F-37 |
| Manifest assertions | Exact permission set, no `INTERNET`, no `QUERY_ALL_PACKAGES`, no storage permissions, `allowBackup="false"` | F-41, §5 |
| Accessibility checks | TalkBack labels, 200% font scale, `48.dp` touch targets, color-independence | F-43 |
| Manual acceptance walkthrough | End-to-end verification script in `DESIGN.md` §13 across phone/tablet, light/dark/AMOLED, and airplane mode | All |

---

## 9. Traceability (requirements → design)

| Screen / Surface | Requirements | Design Section |
|---|---|---|
| Navigation shell & adaptive layout | F-40 | D-01 |
| Inbox (populated & empty states) | F-01, F-06, F-11, F-12, F-13, F-15, F-16, F-18 | D-02, D-03 |
| Filter group sheet | F-14, F-22 | D-04 |
| Per-app history sheet | F-17 | D-05 |
| Search & smart tag panel | F-25, F-26 | D-06, D-07 |
| Feeds | F-24 | D-08 |
| Settings hub | F-03, F-20, F-35, F-36 | D-09 |
| App Management & App Detail | F-21, F-34 | D-10, D-17 |
| Reminders & Periodic Summary Settings | F-30, F-31 | D-11 |
| Storage, retention & full reset | F-08, F-09, F-10 | D-12, D-12a |
| Encrypted export & restore | F-37 | D-13 |
| Insights | F-32, F-33 | D-14 |
| Appearance (Dynamic, Palettes, AMOLED) | F-35 | D-15 |
| Groups | F-22, F-23 | D-16 |
| Assistant | F-27, F-28, F-29 | D-18 |
| Access, battery guidance & App Lock gate | F-04, F-36, F-39 | D-19, D-19a |
| About & offline Privacy Policy | F-38 | D-20 |
| Onboarding & global states | F-42, F-43, F-44 | D-22, D-23 |

---

## 10. Change log

| Version | Date | Change |
|---|---|---|
| 1.0 | 2026-12-15 | Complete NotiCue v1 specification: 44 functional requirements, 14 privacy invariants, permission policy, design decisions, and verification plan. |