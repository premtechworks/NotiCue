# DESIGN.md — NotiCue v1

| Field | Value |
|---|---|
| Document | Design brief, screen specifications, and architecture |
| Version | 1.0 |
| Status | Companion to `SPEC.md` (normative requirements). Where the two disagree, `SPEC.md` wins. |

**Reading order:** §2 (screen map) → §3–§5 (visual system, shared components, screens) → §6–§10 (data, domain, settings, security, performance) → §12–§13 (testing and manual acceptance walkthrough).

---

## 1. Design brief

### 1.1 Who it is for

Someone whose phone is noisy. They want to know what arrived while they were away, keep the useful parts, and stop the rest from interrupting. They are not an Android power user; they will not read a manual. They are, however, plausibly worried about what a notification app can see — so the product must look as careful as it is.

### 1.2 The three design promises

1. **Nothing leaves the phone.** Not a claim in a policy page: a property of the build (no network permission). The UI states it once per surface, quietly, and never nags.
2. **The system stays in charge.** We never fake being the system. Suppression is explained honestly, including what it cannot prevent (`F-20`).
3. **Every automatic decision is explainable in one tap.** "Why is this hidden?" always has an answer naming the rule.

### 1.3 Tone

Plain, calm, specific. No exclamation marks. No security theatre. No "AI". Sentences in the second person where an action is expected, third person where behaviour is described. Numbers are shown as numbers, not "several".

### 1.4 Non-goals for the visual design

- No brand-coloured chrome. The accent is the user's wallpaper (dynamic colour) or one restrained fallback.
- No custom illustration system in v1; Material Symbols plus well-set type carries the product.
- No decorative animation. Motion only explains a change of state or place.

---

## 2. Screen & surface map

Every primary screen, sheet, and global state in NotiCue is indexed below. `SPEC.md` §9 holds the full requirement cross-reference.

| Section | Surface | Purpose |
|---|---|---|
| D-01 | Navigation shell | Adaptive 4-destination shell (`NavigationBar` / `NavigationRail`) |
| D-02 | Inbox (populated) | Active / Dismissed notification stream, consolidated by app |
| D-03 | Inbox (empty states) | Missing access, paused capture, empty list, empty filter states |
| D-04 | Filter sheet | Group filter modal bottom sheet |
| D-05 | App history sheet | Per-app Active / Dismissed notification history |
| D-06 | Search | Instant offline search with filter bar, filter sheet, and quick filters |
| D-07 | Search tag panel | Tag-scoped results sheet (OTPs, Payments, Promotions) |
| D-08 | Feeds | Chronological content stream (All, News, Audio, Video, Images) in List/Grid |
| D-09 | Settings | Grouped configuration hub |
| D-10 | App Management | Per-app suppression rules, search, bulk actions, and entry into App Detail |
| D-11 | Reminders | Individual notification re-alerts + Periodic Summary settings |
| D-12 / D-12a | Storage & retention | Retention rules, manual bulk deletes, and full wipe/reset |
| D-13 | Export & restore | Passphrase-encrypted `.ncbak` backup and restore via Scoped Storage |
| D-14 | Insights | Local SQLite notification counts by app (Today / 7 days / 30 days) |
| D-15 | Appearance | Theme mode, Pure Black (AMOLED), Dynamic Color, and 4 fallback palettes |
| D-16 | Groups | Derived and custom app groups |
| D-17 | App Detail / Apps | Unified per-app bypass toggle + Android system notification & channel links |
| D-18 | Assistant | Local OTP/payment digest and opt-in OTP auto-copy controls |
| D-19 / D-19a | Access & App Lock gate | Notification access, battery guidance, diagnostics, and biometric/PIN lock |
| D-20 | About & Privacy Policy | Build version, license info, and bundled offline privacy policy |
| D-22 | First run | 3-step privacy-first onboarding flow |
| D-23 | Global states & feedback | Loading skeletons, inline errors, snackbars, and confirmation dialogs |

---

## 3. Visual system

### 3.1 Colour

Material 3 colour roles only. No literal hex values in feature code; every colour is read from `MaterialTheme.colorScheme`.

| Role | Use |
|---|---|
| `surface` | Screen background |
| `surfaceContainerLow` / `surfaceContainer` | Grouped content cards, list rows in a section |
| `surfaceContainerHigh` | Bottom sheets, dialogs |
| `primary` | Selected tab indicator text, primary buttons, active filter pill fill (on-container text) |
| `secondaryContainer` | Chips in the selected state, the current filter chip |
| `tertiaryContainer` | The hidden-by-rule marker (paired with an icon, never colour alone) |
| `error` / `onErrorContainer` | Destructive actions and their confirmations |
| `outlineVariant` | Row dividers where a divider is needed (used sparingly; grouped cards prefer spacing) |
| `onSurfaceVariant` | Timestamps, subtitles, secondary metadata |

**Dynamic colour** (default on, Android 12+): `dynamicLightColorScheme` / `dynamicDarkColorScheme` from the system. **Fallback palette** (below Android 12, or when dynamic colour is off): one seeded scheme we own — a desaturated teal-grey primary, neutral surfaces, no decorative accent. Generated with Material Theme Builder and committed as `Color.kt`; contrast verified per §3.8.

**Semantic accents** are role-based, never hue-based: "hidden" is `tertiaryContainer` plus an icon and the word *hidden*; "dismissed" is `onSurfaceVariant` plus the state label. Colour-blind and monochrome-safe.

### 3.2 Type

Material 3 type scale, default Roboto/system family, no custom typeface in v1.

| Element | Token |
|---|---|
| Screen title (large top app bar) | `headlineSmall` |
| Section header inside a screen | `titleSmall`, `onSurfaceVariant`, letter-spacing 0.5 |
| App name on a card | `labelLarge` |
| Card title | `titleMedium` |
| Card body | `bodyMedium`, max 4 lines collapsed |
| Timestamp, subtitle, package name | `bodySmall` / `labelMedium` |
| Setting row title / description | `bodyLarge` / `bodyMedium` (`onSurfaceVariant`) |
| Button label | `labelLarge` |
| Count badge | `labelMedium`, tabular figures |

Body text is never justified, never letter-spaced, never all-caps except the small section headers.

### 3.3 Spacing, shape, elevation

- 4 dp base grid; screen horizontal padding 16 dp; card inner padding 16 dp; gap between cards in a list 8 dp; gap between sections 24 dp.
- Shapes: cards and grouped containers `shapes.large` (16 dp); sheets `shapes.extraLarge` top corners (28 dp); buttons and chips fully rounded; filter pill `shapes.full`; badges circular.
- Elevation: 0 for list cards (a container colour carries the grouping), level 1 for sticky headers, level 2 for bottom sheets and dialogs. No shadows on cards in lists — the surface container colour is the separator.

### 3.4 Iconography

Material Symbols (Outlined, 24 dp, weight 400), Apache-2.0, attributed in the licence screen. Mapping:

| Meaning | Symbol |
|---|---|
| Inbox destination | `inbox` |
| Search destination | `search` |
| Feeds destination | `newspaper` |
| Settings destination | `settings` |
| Filter | `filter_list` |
| Dismiss all in view | `done_all` |
| Hidden by rule | `visibility_off` |
| Delete | `delete` |
| Delete all | `delete_sweep` |
| Export / restore | `save` / `restore` |
| Insights | `bar_chart` |
| Assistant | `auto_awesome` → use `bolt` if the former reads as AI marketing |
| Lock | `lock` |
| Appearance | `palette` |
| Groups | `category` |
| Apps | `apps` |
| Access | `key` |
| Back | `arrow_back` (auto-mirrored) |
| Expand / collapse | `expand_more` / `expand_less` |
| Reminders | `alarm` |

Content descriptions are authored per use site, never the icon name. Decorative icons inside a labelled row are `null` for accessibility.

### 3.5 Motion

- Destination changes: 220 ms fade-through; predictive back previews the previous destination.
- List item insert: 150 ms fade + 8 dp slide; removal: 150 ms fade with the snackbar appearing simultaneously.
- Bottom sheets: M3 default sheet spec; scrim fades with the sheet.
- No motion on capture arrival unless the Inbox is the visible destination (then the insert animation plays once).
- All durations drop to zero when the system reports animations removed (`F-43`).

### 3.6 Layout, windows, insets

- Edge to edge everywhere: `enableEdgeToEdge()`, a `Scaffold` per destination with `contentWindowInsets = WindowInsets.safeDrawing`, and lists that add bottom content padding equal to the navigation-bar inset plus the bar height.
- Window size classes:
  - **Compact** (<600 dp): bottom navigation, single pane, sheets for per-app history.
  - **Medium** (600–839 dp): navigation rail, single pane, sheets become side panels capped at 480 dp.
  - **Expanded** (≥840 dp): navigation rail plus list-detail — Inbox/master on the left, app history or search results on the right, no sheet.
- Landscape on a compact-height window is treated as compact for navigation but the app bar collapses to a small top app bar on scroll.
- Sticky headers are avoided; a small top app bar with `TopAppBarScrollBehavior` (enter-always, pinned collapse) is used on list screens so the title remains reachable.

### 3.7 Copy

All user-facing copy lives in `res/values/strings.xml` so it can be localized cleanly.

| Key | Text |
|---|---|
| `app_name` | NotiCue |
| `inbox_title` | Inbox |
| `inbox_empty_title` | Nothing here yet |
| `inbox_empty_body` | New notifications will show up here once access is on. |
| `privacy_reassurance` | Everything stays on this device. |
| `access_missing_title` | Notification access is off |
| `access_missing_body` | Without access, this app can't see notifications. Nothing else is affected. |
| `access_open_settings` | Open settings |
| `tab_active` | Active |
| `tab_dismissed` | Dismissed |
| `filter_all` | All |
| `filter_title` | Filter by group |
| `hidden_label` | Hidden |
| `hidden_reason_app` | Hidden by an app rule |
| `hidden_reason_promo` | Hidden as promotional |
| `hidden_reason_group_chat` | Hidden as a group chat |
| `hidden_reason_content` | Hidden as content |
| `hidden_ongoing_note` | This one can't be hidden while it's running. |
| `action_dismiss` | Dismiss |
| `action_delete` | Delete |
| `action_undo` | Undo |
| `dismiss_all_done` | Moved %1$d to dismissed |
| `delete_confirm_title` | Delete %1$d notifications? |
| `delete_confirm_body` | This can't be undone. Search results and counts update right away. |
| `settings_title` | Settings |
| `settings_capture` | Save notifications |
| `settings_capture_desc` | Off means nothing new is recorded. History stays readable. |
| `settings_app_rules` | App rules |
| `settings_app_rules_desc` | Choose which apps can show notifications |
| `settings_reminders` | Reminders |
| `settings_retention` | Storage & retention |
| `settings_retention_desc` | Decide how long history is kept and delete it |
| `settings_export` | Export & restore |
| `settings_export_desc` | Save an encrypted copy, or restore one |
| `settings_insights` | Insights |
| `settings_lock` | App lock |
| `settings_lock_desc` | Require biometrics or device PIN to open |
| `settings_appearance` | Appearance |
| `settings_assistant` | Assistant |
| `settings_assistant_desc` | Find codes and payments in your notifications |
| `settings_groups` | Groups |
| `settings_groups_desc` | Organise apps for filtering and bulk actions |
| `settings_apps` | Apps |
| `settings_apps_desc` | Notification settings for each app |
| `settings_access` | Access |
| `settings_about` | About |
| `capture_off_banner` | New notifications aren't being saved. |
| `error_db_write` | Couldn't save that notification. |
| `error_retry` | Try again |
| `error_import_bad_passphrase` | That passphrase didn't work. Nothing was changed. |
| `assistant_codes` | One-time codes |
| `assistant_payments` | Payments |
| `assistant_promos` | Promotions |
| `assistant_last_24h` | Last 24 hours |
| `assistant_copy` | Copy code |
| `assistant_reveal` | Show code |
| `assistant_hide` | Hide code |
| `reminder_new` | New reminder |
| `reminder_empty` | No reminders yet |
| `reminder_empty_body` | Create one with the + button. |
| `reminder_due_past` | Pick a time in the future. |
| `export_passphrase` | Passphrase |
| `export_passphrase_hint` | At least 8 characters. You'll need it to restore. |
| `export_include_records` | Include notifications |
| `export_action` | Save encrypted copy |
| `export_last` | Last export |
| `export_size` | File size |
| `access_notification` | Notification access |
| `access_reset` | Reset access |
| `access_battery` | Battery optimisation |
| `access_battery_desc` | Some phones stop background work. Opening this screen lets you exempt the app yourself. |
| `about_version` | Version |
| `about_policy` | Privacy policy |
| `about_licences` | Open-source licences |
| `about_contact` | Contact |
| `no_network_note` | This app has no internet permission. |
| `deferred_note` | Not in this version. |
| `time_now` | A moment ago |
| `time_minutes` | %d min ago (plurals: 1 min, N min) |
| `time_hours` | %d h ago (plurals) |
| `time_days` | %d d ago (plurals) |

Rules: no sentence exceeds 120 characters where it is a row description; every plural uses `<plurals>`; every number that counts something uses a formatted quantity string.

### 3.8 Accessibility and contrast

- Text on `surface` and `surfaceContainer*` meets WCAG AA (4.5:1 body, 3:1 large) across light, dark, and AMOLED themes.
- Every icon-only control has a `contentDescription` from resources; decorative icons use `null`.
- Touch targets ≥48 dp, with 8 dp minimum spacing between independent targets.
- State is conveyed by text + icon + shape, never hue alone (§3.1).
- Font scale 200%: settings rows reflow title/description vertically; cards allow the body to grow to 6 lines before truncation; the insights chart falls back to a plain list above 150% scale.
- Reading order matches visual order; merged semantics for cards (one node per card, §D-02).

---

## 4. Shared components

| Component | Anatomy | States | Notes |
|---|---|---|---|
| `NotificationCard` | 40 dp app icon · app label (`labelLarge`) · timestamp (`bodySmall`) · optional count badge · optional hidden marker · title (`titleMedium`, 2 lines) · body (`bodyMedium`, 4 lines) · expand affordance when truncated | normal, pressed, hidden, selected (expanded), dismissible (swipe offset) | One merged semantics node, custom actions for dismiss/delete |
| `CountBadge` | Circular, `secondaryContainer` on `onSecondaryContainer`, min 20 dp, `labelMedium`, tabular figures | hidden when count ≤ 0 | Values > 99 render `99+` with a full content description |
| `StatusTabs` | `PrimaryTabRow` with two tabs and counts | selected, unselected, disabled (Dismissed when empty) | Counts in the tab label as `labelLarge` |
| `FilterPill` | Filled tonal pill, label + `filter_list`, full radius | default, active (group ≠ All), pressed | Min height 40 dp, 48 dp touch target |
| `GroupedCard` | `surfaceContainerLow`, 16 dp radius, 16 dp padding, optional header, rows separated by 8 dp | — | Used for every settings section |
| `SettingRow` | Leading icon 24 dp · title · description · trailing control (switch / chevron / value + chevron) | default, pressed, disabled, danger | Whole row is one click target; trailing control is not separately focusable unless it is a switch |
| `SwitchSettingRow` | As above with `Switch` | on, off, disabled | Switch has its own label for TalkBack; row click toggles too |
| `ActionRow` | Leading icon (danger tone), title, description, no trailing control | default, pressed | Used for delete actions and navigation rows |
| `AppRow` | 40 dp icon · label · secondary line · trailing action | default, pressed | Secondary line is the package name (Apps screen) or a state sentence (rules) |
| `EmptyState` | Centred icon (48 dp, `onSurfaceVariant`) · title · one-sentence body · optional action · privacy line | — | Never used while loading |
| `ErrorState` | Icon · title · body · retry action | — | Errors carry a stable code in the copy for support, never an exception |
| `TagChip` | Assist chip with icon + label + count | default, selected, disabled (count 0) | Horizontally scrollable row, no clipping of the last chip |
| `InsightBarRow` | App icon · label · bar (`LinearProgressIndicator` styled as a bar) · count · share % | default, expanded | Bar is decorative; the label carries the value |
| `SectionHeader` | `titleSmall`, letter-spaced, `onSurfaceVariant` | — | Sits outside the grouped card |
| `PrimaryActionBar` | Full-width filled button inside the content flow | default, loading, disabled | Used for export, save reminder |

Component contract rules:

- Components receive data models, never database entities.
- No component formats user-visible text; formatting happens in a mapper (`NotificationCardUiModel`), so tests can assert strings without Compose.
- No component reads settings directly; the ViewModel exposes `uiState`.

---

## 5. Screen specifications

Legend for every screen: **Purpose** · **Entry/exit** · **Components** · **M3 mapping** · **States** · **Interactions** · **Accessibility** · **Privacy** · **Source**.

---

### D-01 — Navigation shell

**Purpose.** One frame for four destinations plus nested screens, with predictable back behaviour.

**Entry/exit.** Cold start → Inbox (or lock gate D-19a when enabled, or first run D-22). Nested screens push onto the Inbox/Search/Settings back stacks.

**Components.**
- Compact: `NavigationBar` with four items — Inbox, Search, Feeds, Settings. Labels always shown on the current item; icons always shown.
- Medium/expanded: `NavigationRail` with the same four items and always-visible labels.
- Each destination owns a `NavHost` back stack; the bottom bar is not part of the graph, so switching destinations never animates a back transition.
- Re-selecting the current destination scrolls its list to the top (second tap).
- Nested routes: app history (sheet on compact, pane on expanded), filter (sheet), search tag panel (sheet on compact, pane on expanded), app rules, reminders, retention, export, insights, appearance, groups, apps, assistant, access, about and its sub-pages.

**M3 mapping.** `Scaffold` + `NavigationBar`/`NavigationRail` + `NavHost` + `TopAppBar` per screen; `ModalBottomSheet` on compact, a `Row` with a weighted pane on expanded.

**States.** Destination unselected / selected. No loading state at shell level. Shell is present in every state including error and empty.

**Interactions.** Predictive back shows the destination being revealed. Back from a nested screen returns to the parent with scroll position intact. Back at a destination root exits the app (no "press back again" toast).

**Accessibility.** Navigation items expose `role = Tab` semantics with selected state; the current destination is announced on change. Rail items keep their labels.

**Privacy.** None beyond the global chrome.

**Reference.** https://developer.android.com/develop/ui/compose/system/insets · https://developer.android.com/guide/navigation/custom-back/predictive-back-gesture

---

### D-02 — Inbox, populated

**Purpose.** The product's centre: what arrived, newest first, with one action per card and one filter for the noise.

**Entry/exit.** Default destination. Tapping a card opens D-05. The filter pill opens D-04.

**Components.**
1. **Large top app bar** — title = current group name or Inbox; actions: hidden-only toggle (`visibility_off`), dismiss-all-in-view (`done_all`).
2. **Status tabs** — Active | Dismissed with counts.
3. **Filter pill** — right-aligned under the tabs, shows the current group; opens the filter sheet.
4. **Notification list** — `LazyColumn` of `NotificationCard`, 8 dp gaps, windowed query (50 per page, prefetch 20). Pull-to-refresh re-reads the current query (it does not fetch from anywhere).
5. **Empty / error / loading** states per D-03.
6. **Snackbar host** for undo actions.

**Card anatomy (in order).** App icon 40 dp (rounded 12 dp) → app label → relative timestamp → top-right anchored count badge (if any) → hidden marker (if any) → title (2 lines) → body (4 lines) → inline expand/collapse chevron when the stored body exceeds the clamp. The icon sits in a 56 dp leading gutter so the text block aligns cleanly across cards and long app names never crowd the timestamp or badge.

**M3 mapping.**

| Region | Component |
|---|---|
| Screen frame | `Scaffold` + `LargeTopAppBar` (`TopAppBarScrollBehavior` pinned) |
| Tabs | `PrimaryTabRow` + `Tab` |
| Filter | `FilterChip` restyled as a pill, or `FilledTonalButton` with leading icon |
| List | `LazyColumn` + custom `NotificationCard` built on `ElevatedCard`/`Card` with `surfaceContainerLow` |
| Badge | `Badge` semantics with custom size, or custom `Box` on `secondaryContainer` |
| Expand | `IconToggleButton` with `expand_more` |
| Undo | `Snackbar` + `SnackbarHostState` |
| Refresh | `PullToRefreshBox` (M3) |

**States.**

| State | Presentation |
|---|---|
| Populated | List as above; tabs show counts; filter pill shows group |
| Empty | D-03 |
| Loading | Skeleton cards (3 placeholders, no shimmer) only if the first read exceeds 300 ms; never on subsequent loads |
| Error | Inline `ErrorState` replacing the list, with retry; tabs remain visible but counts show `—` |
| Capture paused | A dismissible banner at the top: "New notifications aren't being saved." with a link to Settings |
| Access missing | D-03 takes precedence over every other state |

**Interactions.**
- Tap card → D-05 for that app.
- Swipe start → dismiss record (state change + snackbar with undo). Swipe end → delete record (snackbar with undo).
- Long-press → selection mode with multi-select for delete/dismiss of the selection; a contextual top bar replaces the title bar.
- Expand chevron → expands the body in place, height animates 150 ms.
- Dismiss-all → confirmation only when more than 20 records are affected; otherwise immediate with undo.

**Accessibility.** Each card is one semantics node, read in this order: app label, relative time, stack count if present, hidden marker if present, title, body — for example "Mail, 11 minutes ago, 8 items, Training reminder, Your daily practice is ready". Custom accessibility actions expose Dismiss and Delete. Expanded/collapsed state is announced. The hidden marker is part of the label, not only an icon.

**Privacy.** Body text is what the notification carried; nothing is fetched to enrich it. Masked codes render as a fixed-width mask (`PR-05`).

---

### D-03 — Inbox, empty states

**Purpose.** Explain the vacuum without implying a failure, and make the missing-access case unmissable.

**Components.** `EmptyState` with:
- Access granted, filter empty: icon `inbox`, title "Nothing here yet", body pointing at capture being on, plus the privacy reassurance line. If the current filter is a group, the body names the group and offers "Show all".
- Dismissed tab empty: title "Nothing dismissed", body explaining that dismissing in the app or in the shade moves items here.
- Search-like empty inside a sheet: shorter variant (title + one line).
- Access missing: title "Notification access is off", body explaining consequences precisely, primary button opening the system screen, secondary text link to the access screen (D-19). The privacy line stays.

**M3 mapping.** Centred `Column` inside the content area, `Icon`, `Text` (`titleMedium` / `bodyMedium`), `Button` (filled) and `TextButton`; scrolls when the font scale is large.

**States.** Access missing → capture on but empty → filter empty. Loading is never shown here (see D-02). Error is not an empty state and must not reuse this layout.

**Interactions.** "Show all" clears the group filter. "Open settings" leaves the app; on return the state re-evaluates.

**Accessibility.** The empty state is one live region announced once when it appears; the button is the first focus stop.

**Privacy.** The reassurance line must be literally true; it is asserted by `F-41`'s manifest test.

---

### D-04 — Filter sheet

**Purpose.** Narrow the Inbox to one app group.

**Components.** `ModalBottomSheet` with a drag handle, title "Filter by group", and a `LazyColumn` of rows: leading icon (group icon or app count), group name, count, trailing check for the selected group. "All" is first and always present. Footer text: how groups are managed, with a text button to D-16.

**M3 mapping.** `ModalBottomSheet` + `ListItem` rows with `RadioButton` semantics (single choice) + `HorizontalDivider` between "All" and the groups.

**States.** Populated (always, since All exists). Empty is impossible. Loading/error: counts show `—` if the count query fails, and selection still works.

**Interactions.** Tap selects and closes with a 220 ms dismiss. Back closes the sheet without navigating. The selected row scrolls into view on open. Long-press a group opens nothing (no hidden affordance).

**Accessibility.** Rows are `selectable` with `role = RadioButton`; the sheet announces its title on open; focus starts on the selected row.

**Privacy.** Group names are user-authored; nothing external is read.

---

### D-05 — App history (per-app sheet / detail pane)

**Purpose.** Everything one app ever sent, with the same tools scoped to it.

**Components.**
- Header: 40 dp icon, app label (`titleLarge`), total count as `N notifications`, secondary line = package name in a monospace treatment, copyable.
- Actions: dismiss all for this app (`done_all`), delete all for this app (`delete_sweep`, danger).
- Status tabs scoped to the app.
- List of `NotificationCard` variants without the app icon/label (redundant here): timestamp, title, body, hidden marker, expand affordance.
- Footer note when records were purged by retention: "Older items were removed by your retention settings."

**M3 mapping.** `ModalBottomSheet` (compact) or `Surface` pane (expanded) + `TopAppBar` inside the pane + `PrimaryTabRow` + `LazyColumn`.

**States.**

| State | Presentation |
|---|---|
| Populated | Header + tabs + rows |
| Empty (all records deleted while open) | Short empty state: "Nothing left from this app." with a close action |
| Loading | Header renders immediately from cached app metadata; rows show 3 skeletons |
| Error | Header remains, rows replaced by inline error + retry |
| App uninstalled | Header shows a neutral placeholder icon and the label as last seen, plus a note that the app is no longer installed |

**Interactions.** Expand per row. Swipe per row (same mapping as Inbox). Scoped delete asks for confirmation with the exact count. Back returns to the Inbox with scroll position preserved.

**Accessibility.** The pane's title is the app label; the count is read as part of the header, not per row. Delete actions are labelled with the app name ("Delete all from Gmail").

**Privacy.** The package name is shown because the user asked to look at one app; it is not shown anywhere else in bulk.

---

### D-06 — Search

**Purpose.** Find a notification you half-remember, without knowing which app sent it.

**Components.**
1. Search field pinned under the top app bar (`SearchBar` in docked form): leading search icon, placeholder "Search notifications", trailing clear.
2. Tag chip row: One-time codes, Payments, Promotions — each with a count; the row scrolls horizontally.
3. Group filter row: chips for the user's groups plus All.
4. "Results" section header with the result count.
5. Results list of `NotificationCard` with highlighted match.
6. Initial state (empty query): a short explanation of what is searched ("Titles, message text, and app names. Nothing leaves the device.") plus the tag chips.

**M3 mapping.** `SearchBar`/`DockedSearchBar` + `AssistChip` row + `LazyColumn`; highlight via `AnnotatedString` with `SpanStyle(background = primaryContainer)`.

**States.**

| State | Presentation |
|---|---|
| Initial (empty query) | Explanation + tag chips + group chips |
| Typing (debounce 250 ms) | Previous results stay visible with a thin `LinearProgressIndicator` under the field; no layout jump |
| Populated | Result cards, count, highlight |
| No results | "No matches" + the exact query quoted + a hint to try a shorter word |
| Error | Inline error + retry; query text preserved |
| Loading (cold) | Single centred `LoadingIndicator` only if >300 ms |

**Interactions.** Submitting the keyboard action keeps focus and the list scrolls to the first match. Tapping a result opens D-05 at that record, scrolled to it and briefly outlined. Clearing the query returns to the initial state. Search scope (Active/Dismissed/both) is stated in the results header.

**Accessibility.** Result count is a live region announced after typing settles. Highlight is decorative; the full text is read regardless. Chips expose their counts in the label.

**Privacy.** The query is never persisted and never logged; it is dropped when the destination is left (`PR-11`).

---

### D-07 — Search tag panel

**Purpose.** A tag-scoped result set (codes, payments, promotions) without a text query.

**Components.** The same sheet anatomy as D-05 but with a tag header: icon, tag name, count, and a secondary line naming the rule that produced the tag. Rows show masked code for the codes tag. A "why am I seeing this?" text button opens a one-paragraph explanation of that rule.

**M3 mapping.** `ModalBottomSheet` + header + `PrimaryTabRow` + `LazyColumn`; masked values use a `Text` with `FontFeatureSetting` tabular figures.

**States.** Populated; empty ("No one-time codes found in this range" with the time range named); loading (skeletons); error (inline + retry). A zero-count chip is disabled on D-06, so empty is reachable only after deletion while open.

**Interactions.** Reveal/copy per row (D-18 rules apply). Scoped dismiss/delete available from the header.

**Accessibility.** Masked code announces "code hidden" and the reveal control's label states the action, not the value.

**Privacy.** `PR-05`, `PR-12`.

---

### D-08 — Feeds

**Purpose.** A quieter surface for content-type apps only, so reading material is not mixed with messages and payments.

**Components.**
1. Top app bar: "Feeds".
2. Chip row: All, News, Audio, Video, Images (content categories only).
3. Status tabs (Active/Dismissed).
4. Presentation toggle: `SingleChoiceSegmentedButtonRow` with list and grid icons.
5. Content list (`LazyColumn`) or grid (`LazyVerticalGrid`, 2 columns compact, 3+ expanded), same card with the body clamped to 3 lines in grid.

**M3 mapping.** `SingleChoiceSegmentedButtonRow`, `FilterChip` row, `LazyVerticalGrid`.

**States.** Populated; empty (explains which app categories feed this view and links to groups); loading (grid skeletons); error (inline + retry); filter empty (chip with zero results stays selectable, shows empty state naming the chip).

**Interactions.** Changing chip preserves the tab and presentation. The toggle animates a crossfade of 200 ms.

**Accessibility.** Grid items keep the same semantics as cards; the toggle announces "List view" / "Grid view" with selected state.

**Privacy.** Same as Inbox.

---

### D-09 — Settings

**Purpose.** The control room: capture, rules, retention, export, insights, presentation, safety, access, about.

**Components.** A single scrolling column of sections, each a header plus a `GroupedCard`:

1. **Saving** — `SwitchSettingRow` "Save notifications" with the honest description that history stays readable when off.
2. **Rules** — App rules (chevron), Reminders (chevron), Hide group chats (switch), Hide promotions (switch), Hide content (switch).
3. **Storage** — Storage & retention (chevron), Export & restore (chevron), Insights (chevron).
4. **Privacy** — App lock (switch), Access (chevron, with a status dot).
5. **Appearance** — Appearance (chevron, showing current mode as the value).
6. **Organisation** — Assistant (chevron), Groups (chevron), Apps (chevron).
7. **About** — About (chevron), privacy policy (chevron), licences (chevron).
8. Footer: the app version and the no-network line.

**M3 mapping.** `LazyColumn` + `SectionHeader` + `Card` (`surfaceContainerLow`) containing `ListItem`s; `Switch` for toggles; `Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight)` for chevrons; status dot as a small `Box` with a text label for accessibility.

**States.** Always populated (settings are local). Capture paused shows a persistent banner at the top with a link to the switch. Access missing shows the Access row with an error-toned status and moves it to the top of the Privacy section. Loading: settings read from DataStore, so a single skeleton row block for <300 ms is acceptable; error: the affected row shows "Unavailable" and the rest of the screen works.

**Interactions.** Row tap navigates or toggles. Toggling a suppression switch applies immediately and shows a one-line snackbar confirming what will happen to future notifications. "Save notifications" off does not delete anything and says so once (first time only).

**Accessibility.** Section headers are `heading()` semantics. Switch rows expose the switch as part of the row label and do not create a second focus stop. Status dots have text equivalents.

**Privacy.** The only screen that can weaken privacy is App lock (turn off) and Export (writes a file); both require explicit confirmation.

---

### D-10 — App rules

**Purpose.** Decide, per app, whether its notifications are allowed to appear in the shade.

**Components.**
1. Top app bar: back, title "App rules", search action (expands an inline search field).
2. Two tabs: Allowed (count) | Suppressed (count).
3. Explainer card for the current tab, one sentence, our words: allowed → "These apps can post notifications as usual."; suppressed → "These apps' notifications are removed from the shade. They still appear here."
4. List of `AppRow`: icon, label, secondary line "Allowed" / "Suppressed", trailing `Switch` (on = allowed).
5. Footer note: what suppression can and cannot do (mention that a brief alert may still appear, and that ongoing notifications are left alone), with a link to the full explanation.
6. Search field filtering both tabs by label substring.

**M3 mapping.** `PrimaryTabRow`, `OutlinedTextField` (search), `ListItem` + `Switch`, `Card` for the explainer, `Snackbar` for the change confirmation.

**States.** Populated; empty per tab (Allowed can't be empty once apps exist; Suppressed empty reads "No apps are suppressed"); searching with no matches; loading (skeletons); error (inline + retry). A change shows a snackbar with undo for the single most recent toggle.

**Interactions.** Toggling moves the row to the other tab after a 150 ms layout animation, with the snackbar offering undo. Search persists across tab switches. Toggling applies only to future notifications and the explainer says so.

**Accessibility.** Each row's switch label includes the app name. Tab counts are announced when switching. The explainer is a single readable block, not a list of fragments.

**Privacy.** Only app labels and packages already in history (or configured) are listed (`PR-13`).

---

### D-11 — Reminders

**Purpose.** Something the user wants to be reminded of, handled by this app rather than another.

**Components.**
1. Top app bar: back, title "Reminders", action "+".
2. List of reminder rows: title, note (one line), due time (relative for today, absolute otherwise), state chip (Upcoming / Fired / Missed).
3. Empty state: title, one-line body naming the + button.
4. Create/edit sheet: title field, note field (multiline, optional), date picker row, time picker row, save button. Delete action when editing.
5. Permission notice inside the sheet when POST_NOTIFICATIONS is missing: explains the reminder won't ring until permission is granted, with a button to request it.

**M3 mapping.** `TopAppBar` with top-bar `+` action + `ElevatedCard` periodic summary overview + `ListItem` / `Card` reminder rows + `AssistChip` for state + `ModalBottomSheet` with `DatePicker`/`TimePicker` dialogs + `OutlinedTextField` + `Button`.

**States.**

| State | Presentation |
|---|---|
| Populated | Rows sorted by due time ascending; past items grouped under "Earlier" |
| Empty | Empty state with the + hint |
| Loading | Skeletons for <300 ms cases only |
| Error | Inline error + retry; existing rows keep rendering |
| Missed | Row shows a Missed chip and muted title; tapping opens the editor |
| Permission missing | Banner at the top of the screen plus the notice in the sheet |

**Interactions.** Save validates future time (inline error), closes the sheet, and shows a snackbar naming the time. Delete asks for confirmation. Editing reschedules. Pull-to-refresh is disabled (nothing to refresh).

**Accessibility.** Rows expose title, due time, and state as one node. The + action is labelled "New reminder". Date and time pickers are the platform M3 dialogs, which already handle accessibility.

**Privacy.** Reminder text lives in the encrypted database and appears only in our own notification, which contains the user's own words.

**Reference.** https://developer.android.com/topic/libraries/architecture/workmanager

---

### D-12 — Storage & retention

**Purpose.** Decide how much history exists, and delete it deliberately.

**Components.**
1. Top app bar: back, title "Storage & retention".
2. **Automation card**: Auto-dismiss (switch + subtitle naming the current days), Auto-delete (switch), Auto-delete frequency (value + chevron opening a menu), Limit history (switch + subtitle naming the limit).
3. **Delete card**: Delete all, Delete older than the retention window, Delete dismissed, Delete hidden, Delete system notifications — each an `ActionRow` with a danger icon and a one-line description of exactly what will go.
4. **Delete by group card**: header with an expand/collapse chevron, a checkbox per group, and a full-width destructive button that is disabled until at least one group is selected. The button label states the count of selected groups.
5. **Live size readout**: current record count and database size, updated after every destructive action.

**M3 mapping.** `Card` sections, `Switch`, `ListItem` with trailing value + `DropdownMenu`, `Checkbox` rows, `Button` with `ButtonDefaults.buttonColors(containerColor = errorContainer)` for destructive actions, `AlertDialog` for confirmations.

**States.** Populated; empty (no records: the delete actions are disabled with the reason stated inline, not hidden); loading (counts show `—`); error (inline + retry); confirming (dialog); working (button shows a progress indicator and the screen is inert); done (snackbar with the count deleted).

**Interactions.** Every destructive action opens a confirmation naming the count and stating irreversibility. The frequency menu offers 7/14/30/60 days. Changing a switch applies to the next sweep and the subtitle updates immediately.

**Accessibility.** Each delete row's label includes its scope ("Delete 42 dismissed notifications"). The confirmation dialog's title repeats the count.

**Privacy.** `PR-07` — this is the only screen that removes data in bulk; it is also where the reset entry point lives (D-12a).

#### D-12a — Delete everything

Reached from the bottom of D-12. A full-screen confirmation (not a snackbar-undoable action) listing what is removed — notifications, search index, groups, rules, reminders, settings, encryption key — with a required checkbox "I understand this cannot be undone" before the destructive button enables.

---

### D-13 — Export & restore

**Purpose.** A portable, encrypted copy the user controls.

**Components.**
1. Top app bar: back, title "Export & restore".
2. **Include notifications** switch with a description of what the file contains when on vs off.
3. Readouts: Last export (timestamp or "Never"), File size.
4. **Save encrypted copy** button (primary, full width).
5. **Restore from file** row (secondary action) opening the system open-document flow.
6. Passphrase flow: a dialog with passphrase + confirm fields for export; a single field for import. Both show strength/hint text and an error slot.
7. Explanation paragraph: the file is encrypted with the passphrase; losing the passphrase means the file cannot be opened; nothing is uploaded anywhere.
8. Import result summary: counts of records, groups, rules, settings restored, and a warning that importing replaces matching data.

**M3 mapping.** `SwitchSettingRow`, `ListItem` readouts, `Button`, `OutlinedTextField` with password visual transformation and a visibility toggle, `AlertDialog` for passphrase and for the import summary, `LinearProgressIndicator` during hashing.

**States.**

| State | Presentation |
|---|---|
| Idle | Readouts + buttons |
| Passphrase entry | Dialog, validation inline |
| Working | Buttons disabled, determinate progress while hashing, indeterminate while writing |
| Success | Snackbar + updated readouts |
| Cancelled in the file picker | Nothing changes, no message |
| Wrong passphrase | Dialog stays open, error text, nothing written |
| Unsupported version | Dialog closes, error banner names the file's version |
| Restore conflict | Summary dialog asks to replace; cancel writes nothing |

**Interactions.** Export is disabled when the passphrase is under 8 characters. The file name is pre-filled with the app name and date (`NotiCue-backup-YYYY-MM-DD.ncbak`) and editable in the system picker (`ACTION_CREATE_DOCUMENT` with `CATEGORY_OPENABLE` and `type = "*/*"`). Import uses `OpenDocument` with `arrayOf("*/*")` and validates the binary header in code. Neither flow gates on `resolveActivity()`. If a stripped device or emulator throws `ActivityNotFoundException`, export falls back with zero permissions to `MediaStore.Downloads` (API 29+) or app-external files (API 26–28) and shows a confirmation dialog with the exact saved path, while import lists `.ncbak`/`.enc` backups from `MediaStore.Downloads` and app-external storage in an in-app picker. Import is transactional: on any failure nothing is applied.

**Accessibility.** Progress is announced ("Encrypting", "Writing file"). Password fields announce their visibility state. Errors are associated with the field via `error` semantics.

**Privacy.** `PR-06` — the only path that writes data outside the app's sandbox, always user-initiated, always encrypted, using permissionless Scoped Storage (SAF primary + `MediaStore.Downloads` fallback; zero storage permissions).

---

### D-14 — Insights

**Purpose.** Show, without exposing content, how much noise arrived and how much the app dealt with.

**Components.**
1. Top app bar: back, title "Insights".
2. Range selector: `SingleChoiceSegmentedButtonRow` — Today, 7 days, 30 days.
3. Overview card: total count as a headline number with the range named, plus "hidden N times" as a secondary metric.
4. Bar chart: up to 8 rows (`InsightBarRow`) with app icon, label, bar, count, share percentage; an "Other" row when more exist.
5. Full ranked list below, with the same rows in list form (no bars) so long tails are readable.
6. Footnote: counts only, no message content.

**M3 mapping.** `SingleChoiceSegmentedButtonRow`, `Card`, custom bar rows built on `LinearProgressIndicator` (track = `surfaceContainerHighest`, indicator = `primary`), `LazyColumn` list rows.

**States.**

| State | Presentation |
|---|---|
| Populated | Chart + list |
| Empty range | Zero-total state: "No notifications in this range." with a range switcher still visible |
| Loading | Chart skeleton, then content (single read) |
| Error | Inline error + retry; range selector remains |
| Single app | Chart shows one bar; list shows one row; no "Other" |

**Interactions.** Range change crossfades (200 ms) without a full reload flash. Tapping a row opens D-05 for that app scoped to the range. Long-press on a bar shows the count in a tooltip (optional; not required).

**Accessibility.** The chart exposes a text summary ("Top apps: Gmail 12, Naukri 7, …") and each bar row is a list item with label + count + share. Values are never conveyed by bar length alone.

**Privacy.** `PR-10` — counts and labels only; the screen must not render body text even if a row is expanded.

---

### D-15 — Appearance

**Purpose.** Fit the app to the user's device and eyes.

**Components.**
1. Top app bar: back, title "Appearance".
2. Theme mode row: value + chevron → menu with System / Light / Dark.
3. Dynamic colour switch (hidden below Android 12, replaced by an explanatory row).
4. Palette rows for the fallback scheme: Default plus three presets ("Slate", "Moss", "Clay"), each shown as a colour swatch strip and a check for the active one. Presets are disabled while dynamic colour is on.
5. Preview card showing a sample notification card rendered in the current scheme.

**M3 mapping.** `ListItem` with value + `DropdownMenu`, `SwitchSettingRow`, selectable rows with `RadioButton` semantics, preview built from the real `NotificationCard` component.

**States.** Populated only. Dynamic colour unsupported → switch replaced by a row explaining the device doesn't support it (no disabled control). Loading: values read synchronously from the theme state; no skeleton needed. Error: not applicable (no IO on this screen).

**Interactions.** Every change applies immediately to the whole app including the preview. Selection persists across restart. Changing mode does not animate the transition beyond a 200 ms crossfade to avoid a jarring flash.

**Accessibility.** Palette rows announce the colour name and selection; swatches are decorative. Contrast of each preset is verified in CI, not by the user.

**Privacy.** None.

**Reference.** https://developer.android.com/develop/ui/compose/designsystems/material3

---

### D-16 — Groups

**Purpose.** The organising model behind filtering, bulk deletion, and feeds.

**Components.**
1. Top app bar: back, title "Groups", action "+" (new group).
2. List of group cards: name, member count sentence, and a row of actions — Delete notifications (text action), Edit (icon), Delete (icon, danger).
3. The first card is "All", always present, no actions, member count = all apps.
4. Editor screen/sheet: name field, app picker with search and checkboxes (grouped by derived category), save. Validation for empty and duplicate names.

**M3 mapping.** `Card` + `ListItem` + `IconButton`s, `ModalBottomSheet`/full screen for the editor, `OutlinedTextField`, `LazyColumn` with `Checkbox` rows, `SearchBar` for the picker.

**States.**

| State | Presentation |
|---|---|
| Populated | Group cards |
| Only "All" | Single card + a hint to create a group |
| Loading | Skeletons |
| Error | Inline + retry |
| Editing | Editor with dirty-state back confirmation |
| Empty search in picker | "No apps match" |

**Interactions.** Delete asks for confirmation naming the group. Delete-notifications asks with the record count. Creating a group with a duplicate name shows an inline error and keeps the sheet open. The app picker's selection is staged and applied on save.

**Accessibility.** Group cards expose name + member count as one node; the icon actions have labels including the group name ("Edit Communication").

**Privacy.** Membership is local; the picker lists apps from history first, then all launcher apps (documented `<queries>` scope), never a silent full inventory.

---

### D-17 — Apps

**Purpose.** One row per app that has ever notified, with a direct route to that app's own notification settings.

**Components.**
1. Top app bar: back, title "Apps".
2. Count line: "N apps".
3. `AppRow` list: 40 dp icon, label, package name (monospace, `bodySmall`), trailing settings icon. Sorted by label with locale collation; sticky initial letters are optional (not in v1).
4. Search action filtering by label or package substring.

**M3 mapping.** `LazyColumn` + `ListItem` + `IconButton` + `OutlinedTextField` for search.

**States.** Populated; empty ("No apps yet — notifications from apps will appear here", with the access hint if access is missing); loading (skeletons); error (inline + retry); the settings action failing shows a snackbar naming the app.

**Interactions.** Row tap toggles nothing (rows are not toggles here); the settings icon opens the system screen. Long-press copies the package name with a snackbar confirmation.

**Accessibility.** Rows read as "Gmail, com.google.android.gm" plus the action label "Open Gmail's notification settings".

**Privacy.** The list derives from history so no installed-app enumeration is required for the default case (`PR-13`).

**Reference.** https://developer.android.com/reference/android/provider/Settings#ACTION_APP_NOTIFICATION_SETTINGS

---

### D-18 — Assistant

**Purpose.** Make codes and payment messages immediately useful, locally.

**Components.**
1. Top app bar: back, title "Assistant".
2. Two `SwitchSettingRow`s: Assistant (master, default on) and Copy codes automatically (default off, with the clipboard warning in its description).
3. Digest card: "Last 24 hours" with three rows — one-time codes, payments, promotions — each with a count and a chevron into D-07 for that tag.
4. Explanation block: how detection works (local patterns, no network), what is stored (the code, masked), and how to turn it off.

**M3 mapping.** `SwitchSettingRow`, `Card` with `ListItem`s, `AssistChip`s, `AlertDialog` for the clipboard-risk confirmation when enabling auto-copy.

**States.** Populated; empty digest (all zeros, with a note that tagged items will appear here); loading (digest skeletons); error (inline + retry, toggles still usable); enabling auto-copy (confirmation dialog).

**Interactions.** Turning the master off disables auto-copy and greys its row with an explanation. Copying from the digest copies the most recent code with a snackbar.

**Accessibility.** Digest rows announce label + count + action. The clipboard warning is read as part of the row description, not only in the dialog.

**Privacy.** `PR-05`, `PR-12` — no code is ever displayed on this screen; copy is explicit.

---

### D-19 — Access

**Purpose.** The one place that explains and repairs the app's platform permissions.

**Components.**
1. Top app bar: back, title "Access".
2. Status card: Notification access (state: On / Off / Not checked) with a one-line explanation and a button to open the system screen; a secondary "Reset access" row that explains it revokes and re-requests.
3. Battery row: explanation that some phones restrict background work, with a button to open the system battery-optimisation screen. Contains an explicit statement that the app never asks for a programmatic exemption.
4. Diagnostics section (collapsible): listener connection state, last capture time, record count, database version. Plain text, copyable.
5. "How to turn access off" paragraph.

**M3 mapping.** `Card` + `ListItem` + `Button`/`TextButton`, a collapsible `Card` for diagnostics, status dot with text.

**States.** Access on; access off; unknown-until-checked (a brief indeterminate state while the check runs); error reading state (shows "Couldn't check" with retry).

**Interactions.** Buttons leave the app; on return the screen re-checks state. Diagnostics expand/collapse with a 150 ms animation.

**Accessibility.** Status is text-first ("Notification access: on"). Buttons name their destination.

**Privacy.** Diagnostics contain counts and timestamps only, never notification content (`PR-11`).

---

### D-19a — Lock gate

**Purpose.** Keep history private when the app is reopened in company.

**Components.** Full-screen surface with a lock icon, title "Locked", one line naming the reason ("NotiCue is locked"), and an "Unlock" primary button that triggers the platform biometric prompt. A "Use device PIN" text button when biometrics are unavailable or fail twice.

**States.** Locked, authenticating (button shows progress), failed (error line + retry), no-enrolment (explains and offers device credential), unlocked (gate disappears).

**M3 mapping.** `Surface` at `surface` filling the window + `Icon` + `Text` (`headlineSmall` / `bodyMedium`) + `Button` (filled) + `TextButton` for the fallback; the biometric dialog itself is the platform's `BiometricPrompt`, not a custom sheet.

**Interactions.** Back exits the app rather than bypassing the gate. The prompt retries on the button, never automatically in a loop.

**Accessibility.** The gate is the only focusable subtree while locked. The prompt's own accessibility is the platform's.

**Privacy.** `PR-08` — while locked, `FLAG_SECURE` is set so recents and screenshots show nothing.

**Reference.** https://developer.android.com/identity/sign-in/biometric-auth

---

### D-20 — About

**Purpose.** Provenance, policy, and the legal minimum, offline.

**Components.** Top app bar; version row (name + code); "What's new" (last three releases, bundled text); Privacy policy (bundled long-form page, scrollable, ending with the plain statement of what the app cannot do); Open-source licences (generated list with expandable entries); Contact (a mail address, copyable, no compose intent in v1); a short note that the app is not affiliated with any other product.

**M3 mapping.** `ListItem` rows with chevrons, full-screen text pages with `TopAppBar` + scrollable `Text`, `AlertDialog` for licence detail.

**States.** Populated; licence list loading (generated at build time, so a static placeholder on failure); text pages always available offline; error only if a bundled asset is missing, shown as an inline message.

**Interactions.** Every page is a normal back-stack push. No link opens a browser.

**Accessibility.** Long text pages support selection and screen-reader navigation by heading.

**Privacy.** Policy text must match `SPEC.md` §3 and §5 exactly; it is reviewed as code.

---

### D-22 — First run

**Purpose.** Three short screens that set expectations before asking for anything.

**Components.**
1. **What this does** — one paragraph, one illustration-free layout, "Continue".
2. **What it stores** — a three-item list: notification text, app names, times; plus what it does *not* store (no images, no contacts, no accounts). "Continue".
3. **Access** — explains that Android requires the user to grant notification access, a button to open the system screen, a status line that updates on return, and "Not now" as a text button.
4. Footer on every page: the privacy reassurance line and a link to the policy page.

**M3 mapping.** `HorizontalPager` with `PrimaryTabRow`-free dots, `TextButton` for skip, `Button` for primary, `LinearProgressIndicator` for step position on wide screens only.

**States.** Step 1/2/3; access granted (button becomes "Finish"); access not granted (finish allowed, Inbox shows the panel); returning from system settings re-checks.

**Interactions.** Swipe between pages and buttons both work. Skipping marks onboarding complete and lands on the Inbox with the access panel visible. Onboarding is reachable again from D-19.

**Accessibility.** Each page is one heading plus one paragraph; the pager announces "Page 1 of 3".

**Privacy.** The copy here is where the product's promise is stated most explicitly; it must not overclaim.

**Reference.** https://developer.android.com/training/permissions/requesting

---

### D-23 — Global states and feedback

**Purpose.** One vocabulary for "working", "failed", "nothing here", "are you sure".

**Components.** The six patterns in the table below, each implemented once in `core/ui` and reused: `SkeletonList`, `ButtonWithProgress`, `FeedbackSnackbarHost`, `ConditionBanner`, `InlineError`, `ConfirmDialog`, plus the shared `EmptyState`. No screen invents its own variant of these.

**M3 mapping.** `LinearProgressIndicator`/`LoadingIndicator` (indeterminate and determinate), `SnackbarHost` + `Snackbar`, `Surface` banner with `tonalElevation`, `AlertDialog` (`DialogProperties(dismissOnBackPress = true)`), `CircularProgressIndicator` inside a button slot.

**States.** These patterns *are* the states; each row below records the rules that make them consistent across screens.

| Pattern | Use | Rules |
|---|---|---|
| Skeleton | First load of a list | 3 placeholder rows, no shimmer, only if load exceeds 300 ms |
| Inline spinner | Button-initiated work | Replaces the button label, keeps the button width |
| Snackbar | Reversible action completed | One line, one action (Undo), 4 s, never stacked more than one |
| Banner | Persistent condition (capture off, access missing, permission missing) | At the top of the affected screen, dismissible only if the condition is informational |
| Inline error | Read/write failure within a screen | Message + retry; existing content stays if any |
| Dialog | Confirmation for destructive or irreversible action | Title states the count, body states irreversibility, destructive button uses error colour and a verb |
| Empty state | No content for the current filter | Never overlaps loading; always offers a next step when one exists |

Copy rules: errors name the operation and the next step, never an exception; confirmations name the exact scope; success messages state the number affected.

---

## 6. Data model

Room database `notifications.db`, SQLCipher-encrypted, schema version 1. All timestamps are epoch milliseconds UTC; day boundaries for insights use the device's local zone at query time.

```
app_group(id INTEGER PK, name TEXT NOT NULL UNIQUE, is_default INTEGER NOT NULL DEFAULT 0,
          created_at INTEGER NOT NULL)

app_profile(package_name TEXT PK, label TEXT NOT NULL, derived_category TEXT NOT NULL,
            is_suppressed INTEGER NOT NULL DEFAULT 0, is_content INTEGER NOT NULL DEFAULT 0,
            first_seen_at INTEGER NOT NULL, last_seen_at INTEGER NOT NULL)

app_group_membership(group_id INTEGER NOT NULL, package_name TEXT NOT NULL,
                     PRIMARY KEY(group_id, package_name),
                     FK group_id -> app_group(id) ON DELETE CASCADE)

notification_record(id INTEGER PK AUTOINCREMENT,
                    sbn_key TEXT NOT NULL,               -- platform key
                    package_name TEXT NOT NULL,
                    app_label TEXT NOT NULL,             -- denormalised for search speed
                    posted_at INTEGER NOT NULL,
                    captured_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL,
                    title TEXT, body TEXT,               -- body truncated to 4096 chars
                    stack_count INTEGER,                 -- platform numeric field, nullable
                    is_group_summary INTEGER NOT NULL DEFAULT 0,
                    group_key TEXT,
                    platform_category TEXT,
                    status TEXT NOT NULL DEFAULT 'ACTIVE',   -- ACTIVE | DISMISSED
                    dismissed_at INTEGER,
                    removed_reason INTEGER,                  -- platform reason enum
                    hidden_from_shade INTEGER NOT NULL DEFAULT 0,
                    hide_reason TEXT,                        -- APP_RULE | PROMO | GROUP_CHAT | CONTENT
                    suppressed_count INTEGER NOT NULL DEFAULT 0,
                    is_clearable INTEGER NOT NULL DEFAULT 1,
                    otp_code TEXT)                            -- masked in UI, nullable

record_tag(record_id INTEGER NOT NULL, tag TEXT NOT NULL, rule_id TEXT NOT NULL,
           PRIMARY KEY(record_id, tag),
           FK record_id -> notification_record(id) ON DELETE CASCADE)

reminder(id INTEGER PK AUTOINCREMENT, title TEXT NOT NULL, note TEXT,
         due_at INTEGER NOT NULL, state TEXT NOT NULL,      -- PENDING | FIRED | MISSED | CANCELLED
         created_at INTEGER NOT NULL, fired_at INTEGER,
         source_record_id INTEGER,                          -- the captured notification being re-alerted
         FK source_record_id -> notification_record(id) ON DELETE SET NULL)

notification_fts  -- FTS4(title, body, app_label), rowid = notification_record.id
```

Indices: `notification_record(package_name, posted_at DESC)`, `(status, posted_at DESC)`, `(posted_at DESC)`, `(hidden_from_shade)`, `record_tag(tag, record_id)`, `reminder(due_at)`.

`sbn_key` is deliberately **not** unique: after a record is dismissed, the same platform key may legitimately reappear as a new Active record (`SPEC.md` F-06 AC-06.5). Deduplication therefore happens on `(sbn_key, status = 'ACTIVE')` inside the capture transaction, not through a database constraint.

**FTS is maintained manually**, not by Room's external-content triggers, because the indexed body must be sanitised: when a record carries an `otp_code`, the digits are replaced with a placeholder in the indexed text so a search cannot confirm a guessed code (`SPEC.md` F-25 privacy, `PR-05`). The repository writes the record and the FTS row in one transaction; deleting a record deletes its FTS row in the same transaction.

**Queries (DAO contract).**

| Query | Shape |
|---|---|
| Inbox page | `status = :status AND (:group IS NULL OR package IN group) AND (:hiddenOnly = 0 OR hidden_from_shade = 1) ORDER BY posted_at DESC LIMIT :limit OFFSET :offset` |
| App page | same, `package_name = :package` |
| Search | `JOIN notification_fts ON fts.rowid = record.id WHERE fts MATCH :expr` (+ filters) |
| Tag panel | `JOIN record_tag USING(tag = :tag)` |
| Tag counts | `COUNT(*) GROUP BY tag` |
| Insights | `SELECT package_name, app_label, COUNT(*) c, SUM(suppressed_count) h FROM notification_record WHERE posted_at >= :from GROUP BY package_name ORDER BY c DESC` |
| Retention sweep | `DELETE FROM notification_record WHERE posted_at < :cutoff`; `DELETE WHERE id IN (SELECT id ... ORDER BY posted_at DESC LIMIT -1 OFFSET :max)` |
| Size | `SELECT COUNT(*), page_count * page_size FROM ...` via `PRAGMA` |

**Migrations.** Any schema change ships with a `Migration`, a test that runs it against a v_previous database, and an entry in the changelog. `fallbackToDestructiveMigration` is forbidden in release builds (`PR-07`: silent data loss is a privacy event for this product).

---

## 7. Domain architecture

### 7.1 Packages

```
app/                     Application, MainActivity, navigation graph, theme
core/crypto              Keystore wrapper, SQLCipher factory, export crypto
core/time                Relative time formatter, day-boundary helpers
core/ui                  Shared components (§4), tokens, formatters
data/db                  Entities, DAOs, migrations, FTS maintenance
data/repository          NotificationRepository, SettingsRepository, GroupRepository,
                         ReminderRepository, ExportRepository
domain/model             Record, AppProfile, Group, Reminder, Tag, InsightRow, ui models
domain/rules             RuleEngine, rules (platform category, keyword, group chat, content),
                         OtpExtractor, TagCatalog
domain/insights          Aggregation use cases
service/                 NotificationListenerService, capture pipeline
feature/inbox            Inbox screen + view models
feature/search           Search + tag panel
feature/feeds            Feeds
feature/settings         Settings + sub-screens
feature/insights         Insights
feature/assistant        Assistant
feature/reminders        Reminders
worker/                  RetentionWorker, ReminderWorker
```

### 7.2 Capture pipeline

```
onNotificationPosted(sbn)                      [main thread, must return fast]
  └─ enqueue(CaptureEvent.Posted(sbn.key, sbn.postTime, sbn.notification …))
        └─ CaptureWorker (single-threaded channel, Dispatchers.IO)
             1. map to RecordDraft (allowlisted fields only, PR-10)
             2. skip if package == our own, or no text, or master switch off
             3. upsert app_profile (resolve label/category lazily, cache)
             4. tag via RuleEngine (deterministic, ≤50 ms)
             5. decide suppression: app rule > group chat > promo > content
             6. persist record + tags + FTS row in one transaction
             7. if suppress: listener.cancelNotification(key); set hidden flag + reason
             8. if retention limit exceeded: trim oldest in the same transaction
onNotificationRemoved(sbn, ranking, reason)
  └─ enqueue: if reason is one of our own cancel reasons → keep ACTIVE + hidden
              else → status = DISMISSED, dismissed_at = now
```

Ordering matters: **persist before cancel**, so a cancelled notification is never lost from history. The channel is bounded (256); on overflow the oldest event is dropped and a counter increments, which the diagnostics screen shows.

Suppression rule precedence is documented in the app: an explicit app rule beats a category rule, which beats a keyword rule. The winning rule id is stored on the record.

### 7.3 Rule engine

```kotlin
interface Rule { val id: String; fun evaluate(draft: RecordDraft, app: AppProfile): TagMatch? }
```

- `PlatformPromoRule` — tag PROMOTIONAL when the platform category is a promo or recommendation category.
- `KeywordRule(tag, languageFile)` — keyword lists in `res/raw/rules_<lang>.txt` (one keyword per line, `#` comments). Matching is case-insensitive, word-boundary aware, and runs on title + first 512 chars of body.
- `OtpRule` — context keywords + a 4–8 digit code pattern; extracts and stores the code, and blanks the digits in the search index.
- `PaymentRule` — currency symbol/code near an amount, plus a payment verb list.
- `GroupChatRule` — platform message category AND (the group-conversation extra if the platform supplies it, else a message-style history with more than one distinct sender, else a group-summary flag).
- `ContentRule` — derived category in {NEWS, AUDIO, VIDEO, IMAGE} or an explicit user "content" flag.

Rules are pure functions with a table-driven keyword source, so every rule has unit tests with positive and negative examples. A rule never throws: an exception means the tag is not applied and the failure is counted in diagnostics.

### 7.4 Category derivation

`ApplicationInfo.category` → our group seed:

| Platform category | Seeded group |
|---|---|
| `CATEGORY_SOCIAL` | Social |
| `CATEGORY_NEWS` | News |
| `CATEGORY_AUDIO` | Audio |
| `CATEGORY_VIDEO` | Video |
| `CATEGORY_IMAGE` | Images |
| `CATEGORY_GAME` | Games |
| `CATEGORY_MAPS` | Maps |
| `CATEGORY_PRODUCTIVITY` | Productivity |
| `CATEGORY_ACCESSIBILITY` | Accessibility |
| `CATEGORY_UNDEFINED` / no value / package not visible | Other |

Groups are user-editable after seeding; a user override is stored as an explicit membership row, which takes precedence over derivation forever after (`F-23` AC-23.3). Two groups (`Social`, `News`) and the derived content categories also drive the Feeds destination.

### 7.5 Insights

Aggregation is a `GROUP BY` over an indexed range query; no rollup table in v1 (add one only if `F-32` AC-32.3 fails on the 2000-record target). Day boundaries use `LocalDate` in the device zone, computed at query time so a time-zone change is correct without migration.

### 7.6 Reminders

`ReminderRepository` keeps the reminder row as the source of truth and enqueues a unique `OneTimeWorkRequest` keyed by reminder id (`ExistingWorkPolicy.REPLACE`), with `setInitialDelay(dueAt - now)`. The worker posts the notification on a dedicated channel (`reminders`, importance default) and marks the row FIRED. If posting permission is absent, the worker marks it MISSED and the UI surfaces why. WorkManager's own persistence covers reboot; no boot receiver is declared.

### 7.7 Export / import

```
payload  = { format: "noticue-export", version: 1,
             payload: { settings, groups, memberships, appProfiles, records?, reminders? } }
file     = magic "NCE1" | u8 version | u32 kdfIters(210000) | 16B salt | 12B nonce
           | AES-256-GCM(key = PBKDF2-HMAC-SHA256(passphrase, salt, iters), AAD = 37B header, payloadJson)
```

Transport uses permissionless Scoped Storage: Android's Storage Access Framework (`ACTION_CREATE_DOCUMENT` with `CATEGORY_OPENABLE` and `type = "*/*"`; `OpenDocument` with `arrayOf("*/*")`) launched directly without `resolveActivity()` checks. When `ActivityNotFoundException` occurs on devices without a document picker, export falls back to `MediaStore.Downloads` (API 29+) or app-external files (API 26–28) with zero storage permissions, and import offers an in-app picker backed by `MediaStore.Downloads` and app-external files.

Import validates magic/version first, then derives the key, authenticates and decrypts, validates the payload schema, and applies everything in one database transaction. Failure at any step leaves the database unchanged (`F-37` AC-37.3/4).

---

## 8. Settings (DataStore)

| Key | Type | Default | Used by |
|---|---|---|---|
| `capture_enabled` | Boolean | true | F-03 |
| `auto_dismiss_enabled` | Boolean | true | F-08 |
| `auto_dismiss_days` | Int | 7 | F-08 |
| `auto_delete_enabled` | Boolean | true | F-08 |
| `retention_days` | Int | 14 | F-08, F-09 |
| `history_limit_enabled` | Boolean | true | F-08 |
| `history_limit` | Int | 2000 | F-08 |
| `hide_promotional` | Boolean | false | F-19, F-20 |
| `hide_group_chat` | Boolean | false | F-19, F-20 |
| `hide_content` | Boolean | false | F-19, F-20 |
| `assistant_enabled` | Boolean | true | F-29 |
| `auto_copy_otp` | Boolean | false | F-28 |
| `theme_mode` | Enum(System/Light/Dark) | System | F-35 |
| `dynamic_color` | Boolean | true | F-35 |
| `palette` | Enum(Default/Slate/Moss/Clay) | Default | F-35 |
| `app_lock_enabled` | Boolean | false | F-36 |
| `lock_timeout_seconds` | Int | 60 | F-36 |
| `onboarding_completed` | Boolean | false | F-42 |
| `last_export_at` | Long? | null | F-37 |
| `last_export_bytes` | Long? | null | F-37 |
| `rule_language` | String | "en" | F-19 |

Settings are read through a single `SettingsRepository` exposing `Flow<Settings>`; no screen reads DataStore directly. Migration from any future shape uses DataStore's own migration API, never "clear on read".

---

## 9. Security and privacy architecture

**Key hierarchy.**

1. First launch generates a 256-bit AES data-encryption key (DEK) via `SecureRandom`.
2. That DEK is wrapped with an AES-256-GCM key held in the Android Keystore (alias `noticue_field_aes_key_v1`, `setUserAuthenticationRequired(false)` — required so the listener can encrypt and write while the screen is locked; the trade-off is documented in the About page's privacy policy).
3. The wrapped DEK is persisted in app-private storage (excluded from Android auto-backup by `android:allowBackup="false"` and `dataExtractionRules`).
4. `FieldCipher` encrypts sensitive notification fields (title, body, OTP code, custom reminder notes) in-memory using AES-256-GCM with a unique 96-bit IV per value before Room writes them to SQLite.

**Why not require user authentication for the key:** it would make background capture impossible. Privacy at rest is therefore cryptographic (Keystore-wrapped envelope encryption), and privacy against a person holding the unlocked phone is the app lock's job (D-19a).

**Other measures.**
- `FLAG_SECURE` while the lock gate is engaged (`PR-08`).
- Logging facade: `debug` builds may log non-content events; release builds log nothing containing title, body, code, or package list.
- No WebView, no JS engine, no network stack linked into the release build.
- Exported components: only the notification-listener service (bound by the system, guarded by the signature permission) and nothing else. No activities, receivers, or providers are exported.
- `android:allowBackup="false"` so the encrypted database is not swept into cloud backups.
- Export files use permissionless Scoped Storage: written through Android's Storage Access Framework document picker as primary, with a zero-permission `MediaStore.Downloads` (API 29+) / app-external fallback only if `ActivityNotFoundException` occurs. No storage permissions (`READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `MANAGE_EXTERNAL_STORAGE`) are ever requested.

---

## 10. Performance budgets

| Metric | Budget | Measured by |
|---|---|---|
| Cold start to first Inbox frame | ≤ 800 ms (mid-range device, API 33+) | Startup timing check |
| Capture: notification posted → row committed | ≤ 100 ms p90 | Instrumented timing in the pipeline test |
| Rule evaluation per notification | ≤ 50 ms | Unit benchmark on 10 000 synthetic bodies |
| Inbox scroll | 60 fps sustained with 2000 records | Macrobenchmark `FrameTimingMetric` |
| Search latency | ≤ 200 ms p90 at 2000 records | Instrumented DAO benchmark |
| Insights range switch | ≤ 300 ms at 2000 records | Instrumented DAO benchmark |
| Database growth | ≤ 2 KB per record average | Measured after a 2000-record seed |
| APK size (release, per-ABI split) | ≤ 8 MB | Build report |

List rendering uses windowed queries with `PagingSource`-like manual paging (page 50, prefetch 20) rather than loading all rows; cards avoid per-row allocation of formatted strings by formatting in the mapper with cached `DateTimeFormatter` instances.

---

## 11. Error handling and diagnostics

| Code | Condition | Surface | Copy direction |
|---|---|---|---|
| `E-DB-READ` | Query failed | Inline error in the list + retry | "Couldn't read your history." |
| `E-DB-WRITE` | Insert/update failed | Banner on Inbox + retry; capture keeps queueing | "Couldn't save that notification." |
| `E-ACCESS` | Listener not connected / access missing | Access panel (D-03) | "Notification access is off." |
| `E-POST-PERM` | Reminder could not post | Reminder banner + row state | "Reminders can't ring without notification permission." |
| `E-EXPORT` | Write or encrypt failed | Dialog keeps passphrase, error line | "Couldn't write the file." |
| `E-IMPORT-KEY` | Authentication failed | Dialog error | "That passphrase didn't work. Nothing was changed." |
| `E-IMPORT-VER` | Unknown file version | Banner naming the version | "This file is from a newer version." |
| `E-ICON` | Icon resolve failed | Placeholder initial | No message; silent by design |

Diagnostics are available on D-19 (counts, listener state, last capture, dropped-event counter, database version). There is no remote reporting; the user can copy the diagnostics block to paste into a bug report they choose to send.

---

## 12. Testing strategy

| Layer | Tooling | Focus |
|---|---|---|
| Unit | JUnit + Kotlin test | RuleEngine (positive/negative per rule), OtpExtractor, relative time (all boundaries, plurals, RTL-safe), retention arithmetic, export payload round-trip, crypto with a fixed test key |
| DAO | Instrumented, in-memory SQLCipher | Insert/dedupe/state transitions, FTS sanitisation (OTP digits absent from index), aggregation, trim-to-limit, migration from each prior schema, wrong-key open fails |
| ViewModel | Turbine + coroutines test | UiState transitions for empty/loading/error/populated, filter changes, undo restoration |
| Compose UI | `createComposeRule` | Screen states per §5, swipe + undo, dialogs, permission-gated flows, font scale 200% |
| Screenshot | Roborazzi (or Paparazzi) | Every screen in light/dark, compact/expanded, plus 200% font |
| Manifest | JUnit reading merged manifest | Exact permission set; no exported activities; `allowBackup=false` |
| Performance | Macrobenchmark | §10 budgets |
| Manual | Device matrix | Acceptance walkthrough §13 |

Test naming follows `Requirement_AC_Scenario`, so `./gradlew :app:testDebugUnitTest` output maps cleanly to `SPEC.md` IDs.

---

## 13. Manual acceptance walkthrough

Run on a device with at least 20 notifications from 6+ apps, including one app that posts a numeric stack count, one ongoing notification, one promotion, and one chat message.

1. Fresh install → first run explains scope and storage; grant access; land on Inbox.
2. Post five notifications → Inbox shows them newest first with icon, label, relative time, title, body, and top-right count badge.
3. Tap a card → app history sheet with header count and expandable rows.
4. Swipe to dismiss one, undo; swipe to delete one, undo → both restore cleanly.
5. Dismiss one notification in the system shade → it moves to Dismissed in-app.
6. Open the floating filter button → All plus seeded groups with counts; select a group; counts and list narrow.
7. Settings → App Management: suppress one app; post from it; it vanishes from the shade and appears in Inbox marked hidden with the reason; switch back to Allowed and verify any snoozed alert releases.
8. Turn on hide-promotions; post a promotion; it is hidden from the shade and marked hidden; protected OS notifications remain untouched.
9. Storage & retention: set retention days, verify cleanup, and test manual bulk deletion with confirmation naming the exact count.
10. Export with records off, restore the `.ncbak` file on a fresh install: rules and groups return, history does not.
11. Insights: switch Today / 7 days / 30 days; totals reconcile with Inbox counts; chart reads clearly under TalkBack.
12. Search: type a word from a body; result appears highlighted; clear and tap the "One-time codes" quick filter; masked code reveals and copies on demand.
13. Feeds: switch chips and List / Grid; selection survives tab changes and cards show no stack count badges.
14. Appearance: switch to Dark + Pure Black (AMOLED) and change fallback palette; every screen updates live without restart.
15. App Detail: open an app from App Management; verify live Bypass suppression toggle and Android System notifications / Notification categories shortcuts return cleanly on Back.
16. Groups: create a group, add two apps, filter Inbox by it, then delete it and confirm apps and history survive.
17. Assistant: receive a code notification; digest count rises; auto-copy stays off until explicitly confirmed.
18. About: version matches the build and the privacy policy opens offline.
19. Access: revoke notification access in system settings; Inbox shows the access card; re-grant and confirm it clears without restart.
20. Enable App Lock; background the app for >60 s; reopen; authenticate; confirm recents preview hides content.
21. Airplane mode: repeat steps 2, 10, 11, 12 — identical results.

---

## 14. Design decisions

See `SPEC.md` §7 for the resolved product and architectural decisions (`Q-01`–`Q-15`).

---

## 15. Change log

| Version | Date | Change |
|---|---|---|
| 1.0 | 2026-12-15 | Complete NotiCue v1 design & architecture spec covering D-01–D-23, data model, Keystore envelope encryption, `.ncbak` backup format, and acceptance walkthrough. |