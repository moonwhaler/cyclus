# Cyclus for Android — Architecture and Design

> What the Android app is and how it is built. Companion to `DESIGN_SPEC.md` (product spec), `IOS_PLAN.md` and `PARITY.md` (features per platform). **The Android app is the reference implementation** for iOS; reference screenshots: `screens/`.
> The app follows **Material 3 Expressive** and matches the HTML prototype (`prototype/index.html`) visually. Reading order: `README.md` → `DESIGN_SPEC.md` §0 → this file §0–§2 → `PARITY.md` → `screens/README.md`.

---

## 0. Design choices

| # | Topic | Rule | Why |
|---|---|---|---|
| **D10** | Code-sharing strategy | **Kotlin Multiplatform (KMP) shared core + native UI on each platform.** The shared Kotlin module holds the domain model, storage schema, cycle/fertility engines, "Your patterns", "Outlook", report model and backup format/crypto; strings come from one source for both platforms (§2.2). **Jetpack Compose + Material 3 Expressive** on Android; the iOS design (SwiftUI on the same module) is in `IOS_PLAN.md`. | One algorithm = one validation, instead of two diverging copies (§8). Native UI keeps Google standards on Android and the Apple feel on iOS. |
| D10-alt A | Two fully native code bases (Swift + Kotlin) | Not used | Engine written and validated twice; parity drifts; double regulatory evidence. |
| D10-alt B | Compose Multiplatform UI on both | Not used | One UI, but iOS loses the native feel (Liquid Glass, SwiftUI behaviours). It conflicts with the iOS principle "feels like Apple built it". |
| D10-alt C | Flutter / React Native | Not used | Rewrite of everything; neither platform's standard look; more third-party runtime code (SOUP). |
| **D11** | Platform order | **Android is the reference implementation.** The shared core is the same for both platforms; iOS builds its SwiftUI shell on the same `shared/` module against the parity rows in `PARITY.md`. | Parity comes from the shared core and the parity matrix, not from build order. |
| **D12** | Android baseline | `minSdk 29` (Android 10), `targetSdk 36` (Android 16, **required by Play since 31 Aug 2026**), `compileSdk 37`. | Covers the vast majority of DACH devices; Health Connect is available from Android 9 via Play and built into 14+. |
| **D13** | Material You dynamic colour | Part of Settings › Appearance next to curated palettes, custom colours and Light/Dark/System; the default is Cyclus Rosé (= prototype). Wallpaper colours drive the **accent roles and surfaces** (bg = `surface`, cards = `surfaceContainerLowest`, surface2 = `surfaceContainer`, ink = `onSurface`, ink2 = `onSurfaceVariant`, line = `outlineVariant`, mid = `outline`, inverse accent = `inversePrimary`). Period, pre-period, fertile, success, warning and danger never change, because they carry meaning. | Google-standard personalisation without touching what the cycle colours mean. |

### 0.1 Trust rules
Local first, data security and trust beat every feature.
1. **No network:** the manifest never contains `INTERNET` or `ACCESS_NETWORK_STATE`. A build check (`verifyNoInternet`) fails the build otherwise.
2. **No third-party runtime services:** no Google Play services, Firebase, analytics, ads or crash SDKs.
3. **Intelligence is on-device:** prediction, fertility, "Your patterns" and "Outlook" are deterministic local statistics; their texts come from templates. No cloud AI.
4. **Encrypted at rest:** SQLCipher with a Keystore-wrapped key (§2.4).
5. **Never lose data silently:** key or DB errors show a blocking error; the app never deletes or recreates an existing database on its own.
6. **No backup or device transfer of the database:** device backup carries only the encrypted snapshot defined in §6.4 (`dataExtractionRules` and `fullBackupContent` include exactly the backup files).

---

## 1. Parity principle

**Same features, same data, same algorithms, same words. Native interaction.**

1. **Feature parity:** every feature in DESIGN_SPEC (incl. fertility, "Your patterns", "Outlook", Doctor Visit Pack, Privacy Center) has one row in `PARITY.md` and the same feature flags on both platforms (e.g. `fertility(region:)`).
2. **Data parity:** the `.cyclus` encrypted backup format (`docs/export/FORMAT.md`) is platform-neutral, so the same file opens on both platforms and moving between iPhone and Android keeps all data.
3. **Algorithm parity:** one Kotlin implementation (shared module). Golden test vectors from the prototype run on the JVM and on Android devices.
4. **Copy parity:** one string source generates the platforms' resources. The banned-term check runs once, in the generator.
5. **Visual parity:** same tokens (colours, type roles, spacing, radii), same custom visuals (ring, droplets, body map, heat grids, charts, fertility shading), same screen structure and order. The **HTML prototype is the visual source of truth**.
6. **Native interaction:** navigation, back behaviour, sheets, system integrations, haptics and accessibility follow each platform's conventions (§1.1).

### 1.1 Allowed platform differences (exhaustive)
The canonical list is **`PARITY.md` › Allowed platform differences**. Anything not listed there is a parity bug.

### 1.2 Parity matrix
- `docs/PARITY.md`: one row per feature ID (`F-001 Today ring`, `F-002 Log flow` …), with columns *Feature*, *Spec §*, *Prototype screen*, *Android*, *iOS*, *Screenshot pair*, *Notes*.
- Every PR touching UI updates its row.

---

## 2. Architecture

### 2.1 Repository layout (monorepo)
```
cyclus/
├── docs/                         DESIGN_SPEC, ANDROID_PLAN, IOS_PLAN, PARITY, export/, screens/, assets/, archive/
├── prototype/                    HTML prototype = visual + behavioural reference, string source, golden-vector source
├── shared/                       Kotlin Multiplatform module (commonMain, androidMain, jvmCommon; JVM + Android targets)
│   ├── core/                     days, DayLog, episodes, overrides, catalog, medicines (pure)
│   ├── engine/                   cycle detection, prediction (§11.5), fertility (§11.11), learning
│   ├── insights/                 "Your patterns" (§11.12), "Outlook" (§11.13), stats, texts
│   ├── presenter/                one immutable UI state per screen + platform-neutral rules (appearance, consent, Today layout, notification plan, widget model, report)
│   ├── store/                    SQLDelight schema + migrations, repository
│   ├── health/                   Health Connect / HealthKit record mapping and sync rules
│   ├── backup/                   .cyclus format, crypto (expect/actual → javax.crypto in jvmCommon)
│   ├── security/                 Cyclus PIN
│   └── golden/                   golden vectors exported from the prototype
├── androidApp/                   Compose UI, Health Connect, Glance, QS tile, notifications, backup agent, Biometric, PDF
├── baselineprofile/              Baseline Profile generator (Macrobenchmark)
├── site/                         GitHub Pages site (privacy policy)
└── tools/                        deploy.sh, strings/ (string export + banned-term check), golden/ (golden-vector export), screens/ (reference screenshots), export/ (reference decoder)
```

### 2.2 What is shared vs native
| Concern | Shared (Kotlin) | Native (Android) |
|---|---|---|
| Domain model, validation | ✅ | — |
| Cycle / fertility / pattern / outlook engines | ✅ (pure, deterministic, seedable RNG) | — |
| Persistence | ✅ SQLDelight schema, queries, migrations | Driver + encryption: SQLCipher + Keystore |
| View state | ✅ Presenters exposing immutable `UiState` (one per screen) + intents | Rendering (Compose) |
| Health store sync rules (ownership, dedup, precedence) | ✅ state machine (§11.4 of spec) | Health Connect adapter |
| Notifications schedule (what & when) | ✅ | Delivery (NotificationManager + AlarmManager) |
| Report content | ✅ `ReportModel` | PDF drawing (`android.graphics.pdf.PdfDocument`) |
| Backup format, crypto | ✅ format; PBKDF2-HMAC-SHA256 + AES-256-GCM via `expect/actual` (javax.crypto) | File pickers (SAF) |
| Strings | `tools/strings/export.mjs` generates `strings.xml` (+ plurals) from the prototype's translation table (de/en) and `tools/strings/i18n/<lang>.json`; base locale English (`values/`), plus `values-de`, `-fr`, `-es`, `-pt`, `-it`, `-pl`, `-cs`, `-hr`; per-app language list generated from the folders (`generateLocaleConfig`, `resources.properties` = en) | — |

The iOS counterparts of the native column are in `IOS_PLAN.md` §2.

### 2.3 Key libraries (Android)
Versions are pinned in `gradle/libs.versions.toml`; the bundled components and their licenses are listed in the app under About Cyclus › Open-source licenses (AboutLibraries).
- Kotlin 2.4 (K2), Coroutines, kotlinx-datetime, kotlinx-serialization. JDK 21 toolchain.
- **SQLDelight** (KMP) with the **SQLCipher** Android driver (encryption at rest); migrations verified by SQLDelight (`verifyMigrations`).
- **Compose Material 3 1.5** (via the Compose BOM; Expressive APIs such as `ButtonGroup`, `MotionScheme.expressive()` and `MaterialExpressiveTheme` are public from 1.5, not 1.4) and `material3-adaptive-navigation-suite`.
- **Navigation 3:** saveable back stack of `@Serializable` keys for pushed screens (Settings, Privacy, Doctor Visit Pack, Notifications, Your patterns, About, Licenses, Medicines), predictive back; tabs are `NavigationSuiteScaffold` state.
- **Glance** (widgets), **WorkManager** (pulled in by Glance), **Biometric** (`BiometricPrompt`), **Health Connect client** (`androidx.health.connect`).
- Testing: `kotlin.test` with JUnit 4, Compose UI test, AndroidX Test; Macrobenchmark + ProfileInstaller for the Baseline Profile.
- **No** analytics, ads, crash SDKs or network libraries. Android manifest **without `INTERNET` permission** (enforced by the OS).

### 2.4 Process & storage (Android counterpart of spec §11.2 / §3.3)
- **Single writer:** the app process. Widgets and QS tile intents run in the app process, behind an unlock requirement.
- **Encryption at rest:** the SQLDelight DB uses SQLCipher. The 256-bit DB key is random, stored **wrapped by an Android Keystore AES key** (StrongBox if available). On **Android 15+** that key is created with `setUnlockedDeviceRequired(true)`: while the device is locked the key cannot be unwrapped, the Android equivalent of iOS `.complete`. **Android 10–14 get the key without that rule**: there Keystore fails to create such a key on a phone without a screen lock, and deletes it when the screen lock is removed, which would make the data unreadable. The wrapped file's version byte records the rule; a mismatch (for example after an OS upgrade) is re-wrapped on the next open. A "device locked" failure is detected via the keyguard and retried automatically on unlock (`ACTION_USER_PRESENT`) and when the app returns to the foreground.
- **Widget snapshot:** `files/widget/snapshot.sealed` (AES-GCM, Keystore key `cyclus_side_kek_v1`, usable while locked) with days only (last start, range, last bleeding day, paused), written **only while "Details in widget" is on**; the widget computes the cycle day from today, so it stays right after midnight. Readable without the DB key.
- **Reminder plan:** `files/notify/plan.sealed` (same key; reminder kinds, days, local times, discreet flag). A plaintext `.json` file from an older app version is read once and replaced on the next write. Planning happens only in the app with the DB open; one DB-free inexact alarm re-arms from this file (boot, update, clock and time-zone change, midnight). Receivers never open the DB.
- **No pending-event queue on Android:** widget, tile and shortcut actions open the app through the non-exported alias `.ActionEntry` and run there after the app lock, exactly once (stripped from the intent, dropped during onboarding). Nothing writes outside the app UI, so there is nothing to queue. The exported launcher entry ignores action extras.
- **App lock:** `BiometricPrompt` (Class 3, device credential fallback) **plus** optional Cyclus PIN and "PIN only" (same as iOS).
- **Recents:** `setRecentsScreenshotEnabled(false)` (API 33+; `FLAG_SECURE` fallback on older versions) by default. Optional full `FLAG_SECURE`.

### 2.5 Spec sections affected by D10
Where `DESIGN_SPEC.md` §11.1–§11.3 and §12.1 use Swift-only terms, the KMP architecture (D10) maps them as follows; nothing user-visible differs.

| Spec § | Spec text (Swift-only) | With D10 |
|---|---|---|
| 11.1 | Swift packages CycleCore, CycleEngine, CycleInsights, CycleBackup | KMP `shared/*`; on iOS consumed via SKIE, with Swift packages only for UI (CycleDesign), HealthKit adapter, Report renderer (`IOS_PLAN.md`) |
| 11.2–11.3 | SwiftData models | SQLDelight schema (same fields). The file protection rules for the SQLite file and its `-wal`/`-shm` apply as specified |
| 12.1 | Swift Testing for engine | Kotlin `commonTest`/`jvmTest` (JVM, fast) + Android device tests; Swift tests for iOS UI and adapters |

---

## 3. Android design system — "Cyclus on Material 3 Expressive"

**Principle:** structure, tokens and custom visuals come from the prototype. Components, motion, elevation and interaction come from Material 3 Expressive. The result is recognisably *Cyclus* and recognisably *Android*.

### 3.1 Colour → M3 colour roles (same hex values as spec §5.1)
| Prototype token | M3 role | Light | Dark |
|---|---|---|---|
| `period` | `primary` | `#B3264E` | `#FF8FA8` |
| `onPeriod` | `onPrimary` | `#FFFFFF` | `#141114` |
| period 14% on surface | `primaryContainer` | `#F4E1E6` | `#43202B` |
| — | `onPrimaryContainer` | `#5C0F26` | `#FFD9E1` |
| `prePeriod` | `secondary` | `#6A4C9C` | `#BBA6EC` |
| `fertile` | `tertiary` | `#13706F` | `#5FD0C8` |
| `bg` | `background`, `surface` | `#FBF8F5` | `#141114` |
| `surface` | `surfaceContainerLowest` / card colour | `#FFFFFF` | `#1E1A1E` |
| `surface2` | `surfaceContainer` / `surfaceContainerHigh` | `#F3EEEA` | `#29242A` |
| `ink` | `onSurface`, `onBackground` | `#1D1A1C` | `#F4EFF1` |
| `ink2` | `onSurfaceVariant` | `#6B6267` | `#ABA1A6` |
| `line` | `outlineVariant` | `#E6DED8` | `#3A3438` |
| `mid` | `outline` (non-text only) | `#8A7F76` | `#8F858A` |
| `success` / `warning` | custom `CyclusColors` extension | as spec | as spec |

- **Accent vs meaning:** `primary`/`secondary` (+ containers, `inversePrimary`) come from the chosen theme (`CyclusColors.accent*`): buttons, links, selection, FAB. `period`, `pre`, `fertile`, `success`, `warning` stay fixed and are used only where something means bleeding / a cycle phase / a status. `error` = fixed `danger` (today's period red) for errors and destructive actions. Theme palettes, OKLCH contrast correction and tests: `shared/.../presenter/Appearance.kt`. The table above is the default theme (Rosé).
- Appearance is a device setting in SharedPreferences (`appearance`), not health data: read before the encrypted DB opens (no theme flash on the lock screen), never exported or backed up, reset by erase. Night mode: `UiModeManager.setApplicationNightMode` on Android 12+, a base-context `uiMode` override (+ recreate) before.
- Today layout (spec §7.2): `today.layout`, `today.ring`, `quick.picks` and `doctor.questions` are user prefs (`SettingKeys.USER_PREFS`: exported, merged, in device snapshots) but not engine settings (`SettingKeys.ENGINE` = mode, fertile window, muted patterns), so editing Today never recomputes the engine; they are also excluded from `SystemSurfaces.sync` (no reminder/widget replanning). Edit-mode drags are kept locally and saved on drop. Appointment questions change through one VM writer (mutex, read-modify-write on the stored list), so the card and the sheet never overwrite each other; the Doctor Visit Pack builder starts from the open ones.
- Notice consent (`consent.notice`, spec §7.1) lives in the encrypted DB settings as device bookkeeping: `version|millis;…` (newest last, ≤ 20), not in `USER_PREFS` (never exported) nor `SECURITY` (not in the device snapshot), kept by replace-import, removed by erase. `Consent.needed` (shared) drives the gate in `MainActivity` after the lock, re-checked on resume.
- **Contrast:** values are WCAG-verified (spec §5.1).
- Dynamic colour and themes per D13 (Settings › Appearance).

### 3.2 Shape, elevation, spacing
- **Shapes:** M3 shape scale: `extraSmall 8` (scale buttons), `medium 16` (cards = prototype 16), `large 24` (sheets = prototype 24), `full` (chips, FAB, badges).
- **Elevation:** tonal (surface container levels). Shadows only on FAB and sheets. No glass/blur.
- **Spacing:** the prototype's 4-dp grid (4/8/12/16/24/32) and 16-dp side gutter. Edge-to-edge with `WindowInsets` (status bar and gesture bar insets).

### 3.3 Typography
| Role | Prototype / iOS | Android (M3 role) | Face |
|---|---|---|---|
| Screen title ("Today") | 32 bold | `headlineLarge` in **LargeFlexibleTopAppBar** with date as subtitle | Roboto Flex 700 |
| Ring big value | 40–46 rounded, shrink-to-fit | `displayMedium` + `TextAutoSize` (min 18 sp), single line | **Nunito 800** |
| Ring kicker / sub | 13 | `labelLarge` / `bodySmall` | Roboto Flex |
| Range | 18–20 rounded | `titleLarge` | Nunito 700 |
| Card title | 15–16 semibold | `titleMedium` | Roboto Flex 600 |
| Body | 14–15 | `bodyMedium` / `bodyLarge` | Roboto Flex |
| Section label (uppercase) | 11–12, tracking .06em | `labelSmall`, letterSpacing 0.6 sp | Roboto Flex 700 |
| Numbers in stats/charts | rounded | — | Nunito |

- **Roboto Flex and Nunito are bundled** (both OFL) so OEM system fonts (e.g. Samsung One UI) don't change the look.
- Font scale up to 200% is honoured (non-linear scaling, Android 14+). The ring rules from spec §6 apply: three lines max, big value shrinks, details below the ring.

### 3.4 Motion & haptics
- `MaterialExpressiveTheme(motionScheme = MotionScheme.expressive())` for components. Cards in Today's edit mode settle with a spring (`Spring.StiffnessMediumLow`).
- **Haptics** (Today's edit mode): `LongPress` when a card drag starts, `TextHandleMove` when two cards swap.

### 3.5 Iconography
- **Icons are traced from the prototype's inline SVGs** (`CyclusIcons`: 24×24, stroked, round caps and joins), tinted by the `Icon` composable.
- **Custom visuals** follow the prototype's SVG geometry: droplet (0–4 fill levels + dotted spotting), ring glyph, body map regions, ◎ ovulation, ✦ peak.

---

## 4. Component mapping (prototype → Compose Material 3 Expressive)

| Prototype / iOS | Android (Compose M3) | Notes |
|---|---|---|
| Tab bar (glass, 3 tabs) | `NavigationBar` via `NavigationSuiteScaffold` → `NavigationRail` on ≥ 600 dp | Labels always shown (Today / Calendar / Insights) |
| Floating "+ Log" | `ExtendedFloatingActionButton`, above the nav bar, collapses to icon on scroll | Same label, same position (bottom-end) |
| Nav header (date + title + 2 icon buttons) | `LargeFlexibleTopAppBar` (title + subtitle) with two `IconButton`s (Privacy shield, Settings) | Collapses on scroll |
| Cycle ring | Custom `Canvas` composable, identical geometry (270°, segments, dashed predicted arc, knob, ◎/✦) | Semantics: one node with the full sentence |
| Bottom sheets (Log, Day, Why, Method, Erase) | `ModalBottomSheet` with drag handle; Log sheet opens expanded at large font scale | Predictive back closes the sheet |
| Pushed screens (Privacy, Settings, Doctor Visit Pack …) | Full-screen destinations with `LargeFlexibleTopAppBar` + back arrow | Predictive back animation |
| Chips (symptoms, feelings, tags, LH, medicines) | Custom pill `CyclusChip` (selected = ✓ + accent tint; LH uses the `fertile` colour); `FilterChip` for the area filter in "Your patterns" | Suggested chips: dashed outline |
| Flow droplets (5) | Custom toggle tiles in a 5-column row (`selectable` semantics, role = RadioButton) | Same labels incl. "Spotting" hyphenation |
| 1–5 scale | Custom single-select tiles (`ScaleRow`, role = RadioButton; a second tap clears) | End labels below, as prototype |
| Segmented control (goal, period of time; language and PDF language use a sheet with nine endonyms) | `SingleChoiceSegmentedButtonRow` | — |
| iOS switch rows | `ListItem` + `Switch` (thumb icon) | Whole row clickable |
| Status / tier badges | Custom pill `Surface` (non-interactive). Pattern statuses: filled / dashed / success text | Same wording |
| Grouped lists | `Card` containing `ListItem`s with dividers (`outlineVariant`) | — |
| Toast with "Undo" | `Snackbar` with action (5 s for undo, longer when the system accessibility timeout asks for more) | Above FAB and nav bar |
| Pain map | Custom body map with region hit-testing + M3 `Slider` (0–10, 11 stops) | TalkBack: each region is its own button with its value |
| Date header arrows in log sheet | `IconButton`s | — |
| Onboarding date | `DatePicker` (M3) | — |
| Calendar month grid | Custom 7-column grid (one row per week), horizontal swipe between months, identical cell semantics | Same legend |
| Charts (cycle bars, temperature, heatmaps, Outlook grid) | Custom `Canvas` (no chart library, so pixel parity with prototype and less SOUP) | Semantics summary text, same as iOS audio-graph text |
| "Why?" disclosure | Expandable row with `AnimatedVisibility` | — |
| App lock screen | Full-screen composable + `BiometricPrompt` | — |
| Progress (import) | `LinearWavyProgressIndicator` (Expressive) | — |

---

## 5. Screens (Android specifics only; content = DESIGN_SPEC §7 + prototype)

| Screen | Same as | Android specifics |
|---|---|---|
| Onboarding (6 steps) | §7.1 | Health Connect availability check. If missing (Android ≤ 13): "Health Connect installieren" → Play link, or skip. Import requests read + `READ_HEALTH_DATA_HISTORY` (otherwise only 30 days are readable). Notification permission (`POST_NOTIFICATIONS`, API 33+) is asked in context when reminders are switched on, as on iOS |
| Today (Track / Conceive / Period / Paused / Empty) | §7.2, §7.14, prototype | Ring + "Period started today" button; Outlook card; "N patterns found" link. Top app bar collapses; FAB shrinks on scroll |
| Log sheet | §7.3 | Same stable section order incl. Feelings and Libido. `imePadding()` for the note field |
| My medicines (Settings › More) | §7.3 | Pushed screen with groups Every day / As needed / Archived (folded); row overflow `DropdownMenu` (Edit, Change dose, Stop taking, Archive/Restore, Delete with history), delete confirmation as `AlertDialog` with the number of days. Add/edit, Change dose, Stop taking and the doses picker (log sheet long press, 1–20) are `ModalBottomSheet`s; dates via the Material 3 `DatePicker` (no future days) |
| Calendar + Day sheet | §7.4 | Long-press → context menu "Mark as period start" (TalkBack: custom action) |
| Insights ("Your patterns", charts, Doctor Visit Pack, history) | §7.5, §11.12 | From 840 dp: two columns (summary + patterns ↔ charts + history) |
| Why this window? | §7.14 | — |
| Doctor Visit Pack | §7.7 | `PdfDocument` + `Canvas`, A4 / Letter by locale. Shared via `FileProvider` URI from `cacheDir/share/` (the same file is previewed), deleted at the next build, at app start and on erase — not on the share result, because the target app may read it later. Metadata: only Skia's /Producer (spec m11) |
| Privacy Center | §7.8 | Extra rows: "Block screenshots" (FLAG_SECURE), "Move to Private space" (explainer, Android 15+), Health Connect categories (§6.1), backup (§6.4) |
| Settings | spec §4 | Language via per-app locale (`LocaleManager` / AppCompat). Follow system theme. Dynamic colour toggle (D13) |
| App lock | §7.12 | `BiometricPrompt` + PIN pad |
| Large screens | — | Navigation rail from 600 dp; from 840 dp Today and Calendar side by side. No orientation lock (Android 16 ignores it on large screens anyway) |

---

## 6. Platform services

### 6.1 HealthKit → Health Connect mapping
**Every write category is off until the user switches it on (both platforms).** Reading (import) is offered separately.

| Cyclus field | iOS HealthKit | Android Health Connect |
|---|---|---|
| Flow light/medium/heavy | `menstrualFlow` (+ cycle start flag) | `MenstruationFlowRecord` (LIGHT/MEDIUM/HEAVY/UNKNOWN) **+ `MenstruationPeriodRecord`** (start–end of the period) |
| Spotting | `intermenstrualBleeding` | `IntermenstrualBleedingRecord` |
| Discharge | `cervicalMucusQuality` | `CervicalMucusRecord` (appearance incl. EGG_WHITE, UNUSUAL; sensation) |
| LH test | `ovulationTestResult` | `OvulationTestRecord` (POSITIVE / HIGH / NEGATIVE / INCONCLUSIVE) |
| BBT | `basalBodyTemperature` | `BasalBodyTemperatureRecord` |
| Sex | `sexualActivity` | `SexualActivityRecord` (protection used) |
| Symptoms, feelings, mood, libido, pain, tags, notes | Symptom types / `HKStateOfMind` | **No equivalent types**: Cyclus only |
| Pregnancy / lactation / contraceptive | HK types | No equivalent: Cyclus only |

**Health Connect integration:** import + opt-in write; sync **only while the app is open** (app start/resume, 3 s after the person's own entries or the Health Connect toggles change, "Sync now"); no background permission, no WorkManager jobs.
- Health Connect values are merged **before** `CycleData` (`HealthMerge`), so the engine and its golden vectors are unchanged; they fill only fields the person left empty. A user `flow = none` hides an external flow; other external values can't be hidden.
- External `MenstruationPeriodRecord` days become bleeding without a level, so the engine finds the start itself (no external START overrides).
- Writes come from the person's own entries only; `clientRecordVersion = max(previous + 1, now)` so imports with older timestamps still update. Local deletes keep a `deleting` tombstone until Health Connect confirms.
- Reinstall recovery (rule 7) only into an empty store and only after an explicit "Bring them back" in the Privacy Center (offer shown once per connection), so deleted, erased or deliberately unmirrored entries never come back on their own.
- Reads run outside the erase lock; each page is stored together with its changes token in one transaction; writes run inside the lock for the current store only.
- Imported samples, links and tokens are device data: not in `.cyclus` exports or device snapshots; gone with erase and "Disconnect".

**Sync rules** are the same shared state machine (spec §11.4). Health Connect equivalents:
- `Metadata.clientRecordId` = sync identifier (`cyclus:<key>`);
- `clientRecordVersion` = sync version (an upsert replaces lower versions);
- record time: a day value at local noon, a period from its first day 00:00 to the day after its last; **never in the future** (Health Connect rejects such records, and with them the whole insert): today before noon uses the current time, an ongoing period ends now (`RecordTimeTest`);
- **Changes API** (`getChangesToken` / `getChanges`) replaces anchored queries and gives deletions of own records → `removedInHealth` review, as on iOS;
- `dataOrigin` = source app → precedence: Cyclus > Samsung Health / Google Fit / Fitbit > other apps.

**Permissions:**
- Health Connect uses granular per-type permissions; they are requested per category when the user enables mirroring.
- `READ_HEALTH_DATA_HISTORY` is needed for a full history import.
- `READ_HEALTH_DATA_IN_BACKGROUND` is not requested: sync runs only while the app is open.
- Play requires the **Health apps declaration** plus a justification for each Health Connect type (read: import; write: opt-in mirror).

### 6.2 Widgets, tiles, shortcuts
- **Glance widgets:** small (2×2: ring, "Day N", range) and medium (4×2: plus "Log period" / "Log"). **"Details in widget" is off by default** (Privacy Center › Visibility): the widget then shows only the app glyph and "Cyclus", and no widget file exists. Buttons open the app (app lock applies); "Log period" logs the period start with Undo, or opens the log sheet if today already has bleeding.
- **Quick Settings tile** "Cyclus · Log" → `startActivityAndCollapse` (the system asks for the device unlock on the lock screen) → log sheet behind the app lock. `unlockAndRun` is not used: with it, SystemUI drops the start after unlocking (API 36).
- **App shortcut** "Log" (long-press icon): **off by default**, opt-in in Privacy Center › Visibility (parity with iOS no-auto-App-Shortcuts).
- Glance brings WorkManager; its `ACCESS_NETWORK_STATE` and `FOREGROUND_SERVICE` permissions are removed in the manifest (`verifyNoInternet` checks the merged manifest).

### 6.3 Notifications
- **Opt-in on every API level:** no reminder is scheduled until the user says yes (Today card "Remind you before your period?" or Settings › Notifications). Android 13+ then asks for `POST_NOTIFICATIONS`. A restore or new phone starts without reminders (the `notify.*` settings are device settings, not in exports or snapshots).
- **Defaults after opt-in:** "Period soon" (2 days before the earliest expected start, 09:00) on; "Later than usual" off (spec m9); daily reminder, backup reminder off; Conceive: fertile window and LH test on, temperature off.
- **Discreet by default:** title "Cyclus · Check-in" / "Cyclus · Reminder" / "Cyclus · Backup", text "Tap to open Cyclus." Detailed mode shows a fixed sentence, never dates, numbers or symptoms. `VISIBILITY_PRIVATE` with a public version that shows only the neutral title.
- Channels "Period", "Fertility", "Reminders", "Backup".
- **Scheduling:** one `setAndAllowWhileIdle` (inexact, up to about an hour late) for the next item of the plan file; **no exact-alarm permission**, no WorkManager jobs. Missed reminders older than 12 h are dropped instead of shown late.

### 6.4 Backup & transfer
- **Rule:** spec D5. An encrypted snapshot goes into Android backup **only** when the transport is end-to-end encrypted (client-side encryption with the screen lock) or a device-to-device transfer. Toggle "Device only" turns it off. Plus passphrase-encrypted `.cyclus` export/import (`docs/export/FORMAT.md`).
- **Mechanism:** `CyclusBackupAgent` (full backup, custom) reads files only, never the database (it runs restricted, often while locked):
  - `files/backup/snapshot.cyclus` = mode-2 `.cyclus` of all data incl. app-lock settings, written when the app goes to the background after a change;
  - the 256-bit backup key, wrapped by Keystore key `cyclus_backup_kek_v1` (no unlocked-device requirement, so nightly backups work);
  - `.device-only` marker, `snapshot.absent` marker, `status.json` (shown in the Privacy Center).
- **Backup run:** device-only, no E2E/D2D flag or intentionally no snapshot → nothing written. Everything (key unwrap + full snapshot authentication) is validated before the first byte; on failure nothing is written and the status says "failed". Only then the snapshot and a transient plain copy of the key are streamed (deleted in `finally`; stale copies swept in `Application.onCreate`). With LocalTransport, the transport rejects an empty run, so no empty set is committed (not promised to users).
- **Restore:** `onRestoreFile` wraps the backup key from the stream for the new device (no plaintext key on disk) into `restore/`; `onRestoreFinished` marks `restore/pending` only if snapshot and key both arrived. The first launch imports atomically into a fresh encrypted DB, promotes the key, and on failure deletes only that fresh DB (Retry / "Start fresh").
- **Never backed up:** the database, its Keystore-wrapped key, preferences. Rules XML include exactly the two backup files (defence in depth).
- **Encrypted export/import** via the Storage Access Framework (`CreateDocument` / `OpenDocument`). Same `.cyclus` v1 format on both platforms. Exports never contain app-lock/PIN settings. The passphrase is normalized to NFC (with a fallback for older files), see `docs/export/FORMAT.md` and IOS_PLAN §6.4.4.

---

## 7. Threat model deltas (Android vs spec §3)
| Adversary / surface | Android behaviour | Mitigation |
|---|---|---|
| A2/A3 person with device PIN | Can open apps | Cyclus PIN / "PIN only"; Privacy Center explains **Private Space** (Android 15+) |
| A4 seizure | FBE credential-encrypted storage + SQLCipher key bound to unlocked device (Android 15+; 10–14: hardware-bound only, see §2.4) | `setUnlockedDeviceRequired(true)` on 15+ |
| A5 cloud | Google backup is E2E with the screen lock | Toggle "Device only"; honest copy |
| Other apps with Health Connect access | The user may have granted other apps cycle read access | Every write category off by default (both platforms); Privacy Center says Health Connect has no own lock and that other apps with access can read what Cyclus writes |
| Health Connect permission rationale | Must be reachable by the system and reviewers | Static `HealthRationaleActivity` with text only (no data, no app lock); the `VIEW_PERMISSION_USAGE` alias requires `START_VIEW_PERMISSION_USAGE` |
| Screenshots / screen sharing | Possible | Optional `FLAG_SECURE`; recents thumbnail hidden by default |
| OEM cloud features (e.g. Samsung) | OEM backup/sync of app data varies | Same `dataExtractionRules` |
| Rooted devices | Keystore can be weaker | No blocking (accessibility/fairness) |
| Network | **No `INTERNET` permission** | OS-enforced "no data leaves via the app" (privacy label claim is verifiable) |
| Device backup snapshot | The snapshot key is hardware-wrapped and not usable from a disk image, but **code running as Cyclus on a locked phone after first unlock can decrypt the snapshot** (the DB key needs an unlocked device) | Accepted for automatic backups; only sent over E2E/D2D; "Device only" removes snapshot and key |
| Reminder plan / widget file | `files/notify/plan.sealed` (reminder kinds and days, which hint at the predicted period) and, only with "Details in widget", `files/widget/snapshot.sealed` are outside the encrypted DB, sealed with their own Keystore key that works while locked, so alarms and widgets work while the phone is locked; readable by code running as Cyclus after first unlock (the DB is not) | Sealed + credential-encrypted storage (a disk image alone can't read them), never in backups (include-only rules), files and key deleted on erase; honest note in Privacy Center › Visibility; AlarmManager holds the same times anyway |
| Widget / tile / shortcut actions | Other apps could try to send actions to the exported launcher activity | Actions are honoured only through the non-exported `.ActionEntry` alias; they run after the app lock, once |
| Cyclus PIN | UI gate only: its hash lives inside the encrypted DB | Back-off after 5 wrong tries (elapsedRealtime); not presented as data encryption |

---

## 8. Regulatory & distribution
- **Intended purpose:** Cyclus is not for birth control and not a medical device (`README.md`). The intended-purpose wording and banned terms (spec §1.4, §9.3) apply to every text; `tools/strings/export.mjs` fails on banned wording.
- **One implementation of the safety-relevant algorithms:** with KMP the engines exist once, in the shared core, and are validated once against the golden vectors (§9); the platform shells are separate software items.
- **Third-party components (SOUP):** Kotlin stdlib, kotlinx, SQLDelight, SQLCipher, AndroidX/Compose, Glance, WorkManager, Health Connect client, AboutLibraries; the full list is in About Cyclus › Open-source licenses.
- **Play Integrity, Firebase and Google Play services dependencies: none** (no server, works on de-Googled devices).
- **No data collected or shared**, backed by the missing `INTERNET` permission.
- **Target API 36** (D12).
- **Privacy policy** and Consumer Health Data policy: `PRIVACY.md` / `PRIVACY.de.md` (the US consumer health
  data policy is section 8), published by `.github/workflows/pages.yml` at moonwhaler.github.io/cyclus/privacy/ and
  /de/datenschutz/; linked from About and the Health Connect rationale screen.
- **Distribution:** signed release APK on GitHub Releases (`./gradlew :androidApp:assembleRelease`); `bundleRelease` builds the Play bundle (AAB).

---

## 9. Quality & parity testing
| Layer | Tooling | Command |
|---|---|---|
| Shared engine (prediction, fertility, patterns, outlook, backup crypto) | `commonTest` / `jvmTest` on the JVM + `androidDeviceTest` on a device. **Golden vectors generated from the prototype harness** (`tools/golden/export.mjs` → `shared/golden/`; same inputs → same outputs) | `./gradlew :shared:jvmTest` |
| Encrypted store | `EncryptedStoreTest` (file is encrypted and reopens; wrapped key moves between key rules) | Android device test |
| Store migrations | SQLDelight `verifyMigrations` (`1.sqm`, `2.sqm`) | `./gradlew check` |
| Compose UI and device integration | Compose UI tests and device tests (Today layout, patterns, medicines, report, backup, Health Connect, system surfaces, plurals) | `./gradlew :androidApp:connectedDebugAndroidTest` (emulator only) |
| Visual parity | `tools/screens/capture.py`: reference screenshots of every area into `docs/screens/` (light/dark, per language), compared with the prototype | `python3 tools/screens/capture.py` (emulator only) |
| Strings | Key, placeholder and banned-term checks in `tools/strings/export.mjs`; `StringKeysTest` | `node tools/strings/export.mjs` |
| No network | `INTERNET` / `ACCESS_NETWORK_STATE` absent from the merged manifest (`verifyNoInternet`) | `./gradlew check` |

---

## Sources
- Compose Material 3 releases: https://developer.android.com/jetpack/androidx/releases/compose-material3 · component overview: https://composables.com/material-3-expressive
- Health Connect data types and history/background permissions: https://developer.android.com/health-and-fitness/health-connect/data-types · records package: https://developer.android.com/reference/kotlin/androidx/health/connect/client/records/package-summary
- Play target API requirements (API 36 by 31 Aug 2026): https://support.google.com/googleplay/android-developer/answer/11926878 · publishing health apps: https://developer.android.com/health-and-fitness/health-connect/publish
- Kotlin Multiplatform: https://developer.android.com/kotlin/multiplatform · https://kotlinlang.org/docs/multiplatform/kmp-for-ios.html
