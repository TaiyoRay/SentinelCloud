# Sentinel Cloud — Android

The phone half of Sentinel Cloud: a fork of SentinelX Android (same screens, same Room vault,
same Seal) that keeps the vault in a Sentinel Cloud account and syncs it with the desktop app.
Application id `com.nikhil.sentinelcloud`; the code namespace stays `com.nikhil.sentinelx` so
the fork stays diffable against SentinelX. **SentinelX Android itself stays offline — never
carry network code back into it.**

Design and protocol: `../docs/CLOUD.md`. Everything under "Inherited from SentinelX" below is
the SentinelX handoff, still accurate for the parts this app did not change.

## The cloud on the phone

| Piece | Where |
|---|---|
| Engine, ported from the desktop — keep identical | `cloud/CloudCrypto.kt`, `cloud/CloudItems.kt`, `cloud/CloudSync.kt` |
| HTTP client (HttpURLConnection — Android has no `java.net.http`) | `cloud/CloudApi.kt` |
| Controller: account, sync rounds, pictures, admin calls | `cloud/PhoneCloud.kt` |
| Room read / diff write / wipe, picture files | `cloud/RoomVault.kt` |
| Phone-only: clash resolver, row diff, `reconcileForRoom` | `cloud/PhoneVault.kt` |
| Encrypted account + sync files, fingerprint canary | `cloud/CloudAccountStore.kt` |
| Sign-in / create-with-join-code gate | `ui/screens/CloudGateScreen.kt` |
| Account screen (sync, password, join codes, members, remove phone) | `ui/screens/CloudAccountScreen.kt` |
| Password sheet, fields, buttons | `ui/components/CloudWidgets.kt` |
| Tests: engine (ported, must pass unchanged) + phone-only | `app/src/test/.../cloud/CloudSyncTest.kt`, `PhoneVaultTest.kt` |

**Rules that must not regress:**

- **Same engine as the desktop.** `CloudCrypto` / `CloudItems` / `CloudSync` are ports: a diff
  against `../src/main/kotlin/.../core/cloud/` should show only the package, imports and the
  header comment. Change one, change both. `VaultMerge.kt` stays byte-identical across
  SentinelX, SentinelX Desktop, Sentinel Cloud desktop and this app.
- **`uid` on the eight synced tables** (DB v12, `MIGRATION_11_12`) is the sync id — the same
  on every device, never part of a merge identity. An editor that rebuilds an entity must carry
  `uid = existing?.uid` (all of them do; a new editor must too). `keepUidsById` against the
  last round's snapshot is only the fallback.
- **Room can't hold what the desktop can.** Unique indexes + REPLACE mean two records with one
  key would silently lose one. `PhoneVault.resolveClashes` renames the later uid `… (2)`
  (folders: one record kept, a locked one preferred) before any write. Notes are not renamed:
  since DB v14 (`MIGRATION_13_14`) `prophecies` has no unique index. Never write an engine
  result to Room except through `reconcileForRoom`.
- **A round is one Room transaction** (read → reconcile → diff-write), so an edit made mid-round
  waits instead of being overwritten. Writes are diffs: a no-op sync doesn't wake every Flow or
  the change observer.
- **`PhoneCloud` must load the sync position from disk at start** (`store.readSync()` in `init`).
  Up to 1.2.0 it only ever wrote it, so every start of the app was a "first sync" that merged the
  whole account back in: a delete not sent yet (app closed within 3 s, or no internet) came back,
  an unsent edit became a second `(imported)` copy. The first start after 1.1.0 or older also
  re-checks bills once (`PhoneVault.recheckBills`), because 1.0.0 dropped their `details`.
- **Sync runs only while unsealed**: on unseal, 3 s after a change (Room `InvalidationTracker`),
  every 60 s. Sealing stops it (`isLocked` setter → `PhoneCloud.onLocked`).
- **Unlock is "password once, then fingerprint".** The account password at sign-in, then the
  Seal exactly as in SentinelX. `FingerprintCanary` is a Keystore key the OS invalidates when
  fingerprints are added or removed; when that happens the Seal asks for the account password
  instead (checked offline against the wrapped key, online as a fallback for a password changed
  on another device). Like the database key, the account file is Keystore-sealed but not
  auth-bound — the canary is a gate, not encryption.
- **Imports always merge.** `commitImport` requires MERGE and the sheet has no Replace (it would
  delete the account's records on every device); uids are carried by identity
  (`CloudItems.carryUids`).
- **Cash and bank books are not synced** (they moved to Argus); rounds carry them through untouched.
- **Network:** `INTERNET` is declared on purpose; `ACCESS_NETWORK_STATE` and ML Kit's telemetry
  transport stay stripped, `usesCleartextTraffic="false"`. Expected merged permissions:
  `CAMERA`, `INTERNET`, `USE_BIOMETRIC`, `USE_FINGERPRINT` and the app's own
  `com.nikhil.sentinelcloud.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. Anything else is a regression.
- **Ships as a debug-signed APK**, like SentinelX (there is no release keystore). **Build it on
  this machine** — the signature is `~/.android/debug.keystore`; an APK built anywhere else (CI)
  carries a different key and cannot install over an existing copy without uninstalling, which
  deletes the phone's vault. R8 keep rules
  cover `cloud.**` in case a release build is ever made — the envelope and the account file are
  Gson-by-field-name.
- **After changing an `@Entity`, check the generated database.** kapt once reused an old copy, so
  the build still expected an index the migration drops: a crash at launch after updating. Run
  `./gradlew :app:kaptGenerateStubsDebugKotlin --rerun :app:kaptDebugKotlin --rerun` before a
  release and see that `app/schemas/…/<version>.json` really changed.
- **End-to-end checks** use a throwaway account from `cli.mjs invite --days 1`, removed afterwards
  with `cli.mjs remove-user <name> --yes`. Never leave one behind.

---

# Inherited from SentinelX

# SentinelX — Project Handoff

Context document for continuing work in Claude Code.

---

## 1. What the app is

**SentinelX** — a fully offline personal vault for Android. Nothing leaves the device; there is no network layer and no server.

| | |
|---|---|
| **Package** | `com.nikhil.sentinelx` |
| **Stack** | Kotlin, Jetpack Compose, Room, Android Keystore, MVVM |
| **Theme** | Elden Ring — gold/cyan on near-black, rune glyphs, Serif display type |
| **Dev env** | Zorin OS 18, VS Code / Android Studio |

### Stored data types

| Elden Ring name | What it actually is |
|---|---|
| **Seal** | Biometric lock screen |
| **Vault** | Main dashboard |
| **Logins** | Password manager (grouped by site) |
| **Artifacts / Cards** | Bank cards + identity docs (Aadhaar, PAN, Passport, DL, Voter ID, Health Card) |
| **Prophecies** | Notes — text & checklists, real folders ("Tomes", lockable with passcode/biometric), pin, archive ("the Crypt"), per-note lock, per-note colour, bulk select |
| **Chronicles** | Multi-page scanned documents |
| **Account Chamber → Ledger** | Multi-account finance tracker |
| **Cash Book / Bank Book** | **Moved to the standalone finance app** — see §3.5. Tables, DAOs and wire fields stay; the dashboard offers a one-time hand-off export while rows remain |
| **Wealth Forge / Vision** | Add transaction / analytics dashboard |

### Architecture

```
MainActivity
  └── SentinelNavGraph (navigation/NavGraph.kt)
        └── 19 composable routes
              └── all share one VaultViewModel (AndroidViewModel)
                    └── SentinelDatabase (Room, singleton, v13)
                          └── 10 DAOs → 10 entities
```

State flows out of Room via `StateFlow` with `SharingStarted.WhileSubscribed(5000)`. Screen-local selection state (`selectedLoginForEdit`, `activeAccountId`, etc.) lives as `mutableStateOf` on the ViewModel.

### Security model

- **Live DB**: **SQLCipher-encrypted** (AES-256) at `sentinel_vault.db`. The passphrase is
  32 random bytes generated on first run, sealed with the Android Keystore and stored in
  SharedPreferences — see `util/VaultCrypto.kt`. A pre-existing plaintext vault is
  migrated in place on first launch via `sqlcipher_export`, verified before the swap.
- **Backups**: AES-256-GCM, two modes
  - **Hardware Seal** — key bound to Android Keystore, fast, does *not* survive reinstall or device change
  - **Migration Seal** — PBKDF2-HMAC-SHA256 password-derived key, portable across devices.
    **Versioned**: v2 archives carry an `SXV2` marker and use 600,000 iterations; unmarked
    legacy archives are still read at the old 65,536. Never remove the v1 read path.
- Backup format is a ZIP containing encrypted JSON + all vault images. Extraction is
  path-traversal guarded (`BackupManager.safeVaultFile`) — archives are arbitrary user files.
- Images live in app-internal storage, referenced by filename (not URI) — see `util/ImageUtils.kt`
- **Screen capture blocked** app-wide via `FLAG_SECURE`; secrets copied to the clipboard are
  flagged sensitive and auto-cleared after 30s (`util/SecureClipboard.kt`).
- **Auto-lock**: `ProcessLifecycleOwner` re-arms `VaultViewModel.isLocked` on background;
  the nav graph then forces a return to the Seal.

### Offline guarantee (SentinelX only)

> **Sentinel Cloud declares `INTERNET`** — see "Network" at the top. The ML Kit telemetry
> stripping below still applies here; the "no INTERNET" part does not.


The app declares no network permission, but `com.google.mlkit:text-recognition` pulls in
`com.google.android.datatransport:transport-backend-cct` (Google Cloud Client Telemetry),
which **merges `INTERNET` and `ACCESS_NETWORK_STATE` into the manifest transitively**, plus a
transport service and an alarm receiver that flush ML Kit usage telemetry.

`AndroidManifest.xml` removes all of it with `tools:node="remove"`. Removing the INTERNET
permission is the actual enforcement — the OS then refuses to open a socket regardless of what
any dependency attempts. On-device OCR does not need it.

**After adding or upgrading any dependency, re-verify:**

```bash
grep -o 'uses-permission android:name="[^"]*"' \
  app/build/intermediates/packaged_manifests/debug/*/AndroidManifest.xml | sort -u
```

Expected: `CAMERA`, `USE_BIOMETRIC`, `USE_FINGERPRINT`, plus
`com.nikhil.sentinelx.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` — that last one is
androidx-core's auto-generated **signature permission owned by this app's own package**
(it guards dynamically-registered receivers), not a capability grant. Anything else —
above all `INTERNET` — is a regression. Do **not** exclude the datatransport artifact in
Gradle instead — stripping the classes risks `NoClassDefFoundError` inside ML Kit,
whereas the manifest approach cannot crash it.

---

## 2. Work completed

### 2a. UI overhaul — all 18 screens + 2 theme files

Every screen was rebuilt to a consistent premium design language. Delivered as drop-in replacements.

**Design system now in use everywhere:**
- `SurfaceGem` cards with gradient borders, 14–20dp corner radii
- Left or top accent stripes in a per-context color
- `Brush.linearGradient(listOf(GoldBright, GoldTarnished))` for all primary buttons
- Serif + Black weight for display headings, wide `letterSpacing` for labels
- Press-scale springs (`0.95f–0.97f`) on every interactive element
- Rune glyph watermarks (ᚠ ᛗ ᚦ ᚱ ᛀ) in screen corners

| Screen | Headline change |
|---|---|
| `SealScreen` | Hold-to-unlock with a 700ms circular progress ring; tap-without-hold shakes |
| `VaultDashboardScreen` | Bento tiles with per-category accent color and icon bubbles |
| `CardScreen` | Holographic cards — unique gradient per card, animated shimmer sweep, masked numbers |
| `LoginListScreen` | Deterministic per-site avatar colors, glass search bar, staggered entrance |
| `LoginDetailScreen` | Copy buttons on username + password with checkmark confirmation |
| `AddLoginScreen` | 4-bar password strength meter (WEAK → FORTRESS) |
| `AccountChamberScreen` | Balance hero card with counter-rotating decorative rings |
| `LedgerScreen` | Income/expense color language, category icon bubbles, stat cards |
| `ProphecyListScreen` | Masonry staggered grid, per-sigil color coding |
| `ProphecyForgeScreen` | 2×3 sigil grid with rune glyphs, sealing overlay with dual rotating rings |
| `ProphecyReadScreen` | Sigil-tinted ambient glow, copy-all |
| `ArtifactDetailScreen` | Holographic reveal card with shimmer + rotating ring |
| `AddArtifactScreen` | Scrollable form, gradient toggle, camera-icon capture slots |
| `ChronicleLibraryScreen` | Book spine grid — unique color per volume, pulsing gilt edges |
| `AddChronicleScreen` | Page thumbnails with page-number badges, pulsing add-page slot |
| `ChronicleReaderScreen` | Glassmorphism HUD, vignette, page indicator dots |
| `WealthForgeScreen` | Amount card that shifts green/red with the flow toggle |
| `WealthVisionScreen` | **Full redesign** — 6-section dashboard (was a bare graph) |
| `Color.kt` | Expanded to 30+ named tokens |
| `SentinelBackground.kt` | Three-layer drifting nebula |

**`WealthVisionScreen` sections:** net balance hero → income/expense tiles → self-drawing animated trend graph → flow ratio bar → category breakdown bars → recent activity list.

### 2b². Autofill provider (Aug 2026)

SentinelX is an Android **AutofillService**: it fills sealed logins into other
apps/browsers and captures newly-typed credentials back into the vault. All of it
is on-device OS IPC — the merged-manifest permission set is unchanged (the
service's `BIND_AUTOFILL_SERVICE` is the *system's* right to bind to us, not a
uses-permission). Enabled via the dashboard's ENABLE AUTOFILL tile (hides itself
once active; re-checks on resume).

| Piece | Where |
|---|---|
| Service (fill + save requests, IO scope) | `autofill/SentinelAutofillService.kt` |
| Structure walker + pure field classifier | `autofill/AutofillParser.kt` |
| Pure site↔domain/package matcher | `autofill/AutofillMatcher.kt` |
| Biometric gate → real dataset | `autofill/AutofillAuthActivity.kt` |
| Capture confirmation sheet | `autofill/AutofillSaveActivity.kt` |
| Dropdown row (RemoteViews, self-coloured) | `res/layout/autofill_dataset.xml` |
| Heuristic pins (19 tests) | `app/src/test/.../AutofillMatcherTest.kt` |

**Rules that must not regress:**

- **Credentials never enter a `FillResponse` in the clear.** Every dataset is a
  locked placeholder (`setValue(id, null, …)` + `setAuthentication`); the real
  values are built in `AutofillAuthActivity` only after `BIOMETRIC_STRONG or
  DEVICE_CREDENTIAL` succeeds — same policy as the Seal, no fail-open branches.
  This is deliberate: the DB key is not auth-bound (§5), so the service *could*
  read logins silently — the per-fill biometric is the gate, keep it.
- **Inside a browser, the web domain is the only identity.** A browser request
  with no `webDomain` gets no datasets (only SaveInfo) — and logins never match
  a browser's own package name (`BROWSER_PACKAGES`).
- **Matching is by free-text `siteName` heuristics** (domain core / package
  segments, tiny `ALIASES` map for gmail→google-style mismatches) — there is no
  URL column and no schema change. False positive = one extra suggestion behind
  biometrics; keep the heuristics honest rather than clever.
- **Capture always confirms.** `onSaveRequest` → the save sheet with an editable
  site name; if (site, username) already exists the sheet says the password will
  be replaced (the `logins` unique index REPLACEs — the sheet makes that loud)
  and reuses the existing row id. The insert runs on an application-scoped job
  so dismissing the sheet can't abort it.
- Both activities are `exported="false"` (reachable only via our own
  PendingIntents), `FLAG_SECURE`, `excludeFromRecents`. The service never logs
  credential values — only exception class names.

### 2c. Motion system — the app-wide physics layer (Aug 2026)

Everything above got a second pass built on one motion system. The rules, so nobody
regresses them piecemeal:

- **`ui/theme/Motion.kt` is the physics.** `SentinelMotion` spring tokens (damping 1.0 /
  response ≈ 0.35 s as the house default; bounce only where the gesture carried momentum),
  plus the primitives: `Modifier.pressable()` (the one press interaction — spring scale on
  pointer-down, haptic, owns the click/long-click), `staggeredEntrance(index)` (plays once
  per screen visit, rememberSaveable-guarded against scroll replay, items past index 14
  render instantly), `popIn()` (dialog surfaces), `tiltOnTouch()` (holographic cards track
  the finger 1:1 and spring flat), `breathe()` (idle life, tween — the one place tween
  belongs is uninterruptible loops), and `rememberReduceMotion()` (honours the system
  animator-off setting, which Compose ignores by itself). **State-driven motion uses these
  springs; do not reintroduce `tween` for anything a user can interrupt.**
- **`util/Haptics.kt` is the vocabulary**: `touch` (every press-down, fired by
  `pressable`), `tick` (detents: steppers, checkboxes, toggles), `confirm` (saves/seals —
  wired into every forge's save path), `reject` (refusals — the Seal's shake), `heavy`
  (long-press selection). Same-frame as the visual, always. Don't add a raw Vibrator.
- **`NavGraph.kt` owns spatial consistency**: pushes slide in from the right over a
  parallaxing, dimming parent and pop back out the same way; the routes in `sheetRoutes`
  rise from the bottom as sheets while the parent is pushed back (scale+dim) — a new
  editor screen must be added to that set or it will slide sideways like a sibling.
  Seal↔Vault is the zoom-through gate. Predictive back is enabled in the manifest
  (`enableOnBackInvokedCallback`); the pop transitions are what the gesture drags, so
  keep pops as exact mirrors of their pushes.
- **`RollingMoneyText`** (SentinelComponents) is how money renders everywhere a balance
  can change on screen — per-digit odometer keyed from the units digit. New money
  displays should use it, monospace style, rather than a formatted `Text`.
- **Every lazy list/grid item carries `Modifier.animateItem(placementSpec =
  SentinelMotion.default())`** so filters, pins, moves and archives physically reflow.
  New list screens follow the pattern.
- **`SentinelSealButton` is the commit button** for forges: IDLE → SEALING (spin) →
  confirm haptic + ✓ SEALED → `onSealed` navigates. The *write* belongs in `onCommit`
  at the instant of the tap (return false to refuse with a shake); only navigation
  goes in `onSealed`, so backing out mid-choreography can never lose data. AddLogin is
  the one exception (its nav-graph callback fuses write+pop, so both live in
  `onSealed` with the values captured at tap). AddArtifact keeps its own button — its
  save can branch into the overwrite dialog, which a boolean commit can't express.
- **Scroll is a motion source**: `Modifier.collapseOnScroll(listState)` shrinks the
  big serif titles with the finger (list screens hoist a `rememberLazyListState` for
  it), and `rememberScrollAware()` + `AnimatedVisibility` tucks FABs away on
  scroll-down. `rememberDeviceTilt()` (game-rotation sensor, no permission, baseline
  self-centres, off under reduced motion) gives the Seal and the card deck gyroscope
  parallax. The Wealth Vision graph is scrubbable — while touched it consumes the
  gesture and ticks per data point.

### 2b. Backend fixes — 3 files

| File | Fixes |
|---|---|
| `VaultViewModel.kt` | 4 fixes (below) |
| `NavGraph.kt` | 1 fix (below) |
| `SentinelDatabase.kt` | Migration system |

**`VaultViewModel.kt`**

1. **Deadlock removed.** `performRestore` had `runBlocking { accountDao.insertAccount(...) }` nested inside `db.runInTransaction { }`. `runInTransaction` holds a DB lock; `runBlocking` blocked that same thread. Replaced with the non-suspend `accountDao.insertAccountSync()`.
2. **Restore now clears tables first.** Previously `REPLACE` only overwrote conflicts, leaving orphaned records from before the restore. All 6 tables are now wiped inside the transaction before import — ledger before accounts (FK order).
3. **`onError` wired through.** The catch block only did `Log.e`, so a half-failed restore still showed a success toast. `onError` is now called with an actionable message.
4. **`capitalize()` → `toVaultTitle()`.** Stopped shadowing the deprecated stdlib function.

**`NavGraph.kt`**

The Account Chamber received an account ID and discarded it:

```kotlin
// before — Ledger always loaded empty
onAccountClick = { id -> navController.navigate(Screen.Ledger.route) }

// after
onAccountClick = { accountId ->
    vViewModel.activeAccountId = accountId
    navController.navigate(Screen.Ledger.route)
}
```

`allTransactions` keys off `activeAccountId`; when null it emits `flowOf(emptyList())`, so the Ledger was blank 100% of the time when opened this way.

**`SentinelDatabase.kt`**

`fallbackToDestructiveMigration()` — which silently wipes all user data on any schema version bump — was replaced with a real migration system:

- Step migrations `MIGRATION_1_2` through `MIGRATION_5_6`
- Direct-jump migrations `MIGRATION_1_6` … `MIGRATION_4_6` for users who skipped versions
- `safeAlter()` helper that swallows "column already exists" on `ALTER TABLE`
- `MIGRATION_5_6` recreates the `ledger` table via temp-table copy, because SQLite can't `ALTER TABLE ADD COLUMN` a NOT NULL column without a default (`accountId`)

---

## 3. Blocking items — ALL RESOLVED

> This section previously listed 6 missing DAO methods and 6 compile errors. All were
> verified against the source and are now closed. Left here so nobody re-does them.

### 3a. Six DAO methods — ✅ already present

All six `deleteAllSync()` exist: `LoginDao:15`, `ArtifactDao:25`, `ChronicleDao:15`,
`ProphecyDao:15`, `LedgerDao:15`, `AccountDao:16`.

### 3b. Six compile errors — ✅ five were already fixed, one is now fixed

| # | Problem | Status |
|---|---|---|
| 1 | `SectionLabel` declared twice | ✅ single declaration, `VaultDashboardScreen.kt:329` |
| 2 | `private fun siteColor` cross-file | ✅ not private, `LoginListScreen.kt:42` |
| 3 | `private val sigilDefs` cross-file | ✅ not private, `ProphecyForgeScreen.kt:45` |
| 4 | bad `androidx.compose.ui.clip` import | ✅ gone |
| 5 | duplicate `SentinelLaserCropper` | ✅ **fixed — see below** |
| 6 | recursive `Float.roundToInt()` | ✅ gone, real import present |

**On #5 — the old prescribed fix was wrong and would have broken the build.** There were
*two* duplicated symbols, not one: `SentinelLaserCropper` (4-param unified version in
`TestCropScreen.kt`, stale 3-param card-only copy in `AddArtifactScreen.kt`) and
`processPerspectiveCrop` (5-param vs 4-param). Different arities meant Kotlin accepted them as
overloads and it never failed to compile — it just silently bound the artifact scanner to the
card-only crop engine, so ID documents came out at 1000x630 instead of A4.

Adding `isDocumentMode` to the `AddArtifactScreen` copy, as previously instructed, would have
produced two identical signatures in one package and a genuine *conflicting overloads* error.

Resolution: both symbols now live once in **`ui/components/SentinelCropper.kt`**. The stale
copies were deleted, and `TestCropScreen.kt` — an unreferenced dev harness — was removed
entirely. Do not re-declare either symbol in a screen file.

The broader advice still stands: shared composables (`SectionLabel`, `PremiumFab`,
`SentinelOptionDialog`, `CopyIconButton`, `siteColor`, `sigilDefs`) are still each defined in
whichever screen happened to need them first. Moving them into `ui/components/` is worthwhile.

---

## 3.5. Cash Book & Bank Book — MOVED to the standalone finance app

Both books left SentinelX for a dedicated app (name pending — `HANDOFF_APP_NAME` in
`data/Handoff.kt` is the one place it appears; rename it there). Gone from this repo:
`CashBookScreen`, `CashEntryForgeScreen`, `BankBookScreen`, `StatementImportScreen`,
`util/CashBookExport.kt`, the `DenominationCounter` / `DenominationChips` composables, the
whole `statement/` engine and `StatementEngineTest`. The **mirrored-package rule for
`statement/` no longer applies here** — the engine's one home is the new app. The data
did not move:

| Kept | Where |
|---|---|
| Room tables `cash_book` (v7) + `bank_txns` (v10), DAOs, entities, codec + vocabulary helpers | `data/CashEntryEntity.kt`, `data/CashBookDao.kt`, `data/BankTxnEntity.kt`, `data/BankTxnDao.kt` — **no migration**, DB stays v11 |
| Wire fields `MasterBackup.cashBook` / `bankTxns`, `VaultSection.CASHBOOK` / `BANK`, the `countIn` / `scopedTo` / `referencedImages` arms | `data/MasterBackup.kt` |
| Merge identities (cash: content tuple, `unique = false`; bank: `(book, fingerprint)`) | `data/VaultMerge.kt` — still byte-identical to the desktop copy |
| Full export / restore of both tables, `allCashEntries` / `allBankTxns` flows | `VaultViewModel` |
| `businessDateOf` / `todayBusinessDate` (Bills use them) | `data/CashEntryEntity.kt` |
| `VaultMergeTest` pins for both sections | `app/src/test/…/VaultMergeTest.kt` |

**The hand-off:** while either table holds a row, the dashboard shows a
"CASH & BANK BOOKS — Moved to …" tile → `ui/screens/CashBankHandoffScreen.kt` (counts,
an explanation, one EXPORT button). The button sets
`transferScope = CashBankHandoff.SCOPE` and launches the ordinary **Migration Seal**
(password) export; `MainActivity.transferSections()` expands that scope through
`CashBankHandoff.sectionsOf()` into `[CASHBOOK, BANK]`, so what lands on disk is a
normal scoped `.sxv` (`Sentinel_CashBank_*.sxv`, slip photos included via
`referencedImages`). Password mode only — a Hardware Seal is bound to this app's
Keystore key and no other app can open it. **Nothing in SentinelX deletes these rows**;
the tile simply disappears once both tables are empty.

**Rules that still hold** (the data contract stayed behind):

- `amount` is authoritative, `denominations` is commentary; `decodeDenominations` never
  throws. For bank rows `narration` is authoritative and the extracted fields are labels
  over it.
- `entryDate` / `txnDate` are UTC midnight (`businessDateOf`).
- No unique index on `cash_book` (two identical entries are legitimate). The bank
  book's unique REPLACE index is `(book, fingerprint)` and that pair is the merge
  identity in both `VaultMerge` copies. The fingerprint algorithm (SHA-256 of
  date + amount + direction + reference + normalised narration + balance, `#n` twin
  suffixes, book outside the hash) now lives in the new app — anything that re-imports
  bank rows into this vault must keep producing the same hash, or cross-device
  re-imports duplicate instead of deduplicating.
- `CashBankHandoff.SCOPE` is a *transfer scope*, never a wire tag: it is expanded before
  the archive is built and is never written into `sections`.

---

## 3.6. Merge import & scoped transfers (archive v8) — shipped

Import used to have exactly one behaviour: wipe all seven tables and write the archive.
Carrying an `.sxv` between a phone and a desktop that were both in use therefore destroyed
whichever side you imported into, and the only protection was an "Overwrite Vault?" prompt.

| Piece | Where |
|---|---|
| Wire format + section vocabulary | `data/MasterBackup.kt` (moved out of the ViewModel) |
| The merge engine | `data/VaultMerge.kt` |
| Preview → confirm → commit | `VaultViewModel.beginImport` / `commitImport` / `cancelImport` |
| Confirmation sheet, per-screen button | `ui/components/VaultTransfer.kt` |
| Scoped image packing | `BackupManager.createZipBackup(imageFilter =)` |
| Unit tests | `app/src/test/.../VaultMergeTest.kt` (10) |

**Things worth knowing before touching it:**

- **`data/VaultMerge.kt` is byte-identical to the desktop's
  `core/format/VaultMerge.kt`** apart from the package line and the mirror comment. Keep
  it that way — the same merge run on both apps has to produce the same vault. A quick
  `diff` of the two files is the check.
- **Identity is the unique index, not the primary key.** `id` is a per-device
  autoincrement, so the same login is `id = 4` here and `id = 17` there. Every entity's
  `unique = true` index is what "already exists" means; if you change one of those
  indices, change the matching key in `VaultMerge` and in `assertUniqueOnIndex`.
- **Every `@Insert` in this project is `OnConflictStrategy.REPLACE`.** A merged list
  still holding two records with the same unique key does not fail — SQLite deletes one.
  That is why `KEEP_BOTH` renames (`Gmail (imported)`) instead of just appending, and why
  the tests assert uniqueness rather than trusting the write to complain.
- **`sections` is what makes per-screen import safe.** Null means the whole vault, which
  is every pre-v8 archive and every full export — so a full export stays *untagged*
  deliberately, and old builds keep reading it. A scoped archive names what it holds, and
  `performImport` only clears the tables it names.
- **A pre-v8 build ignores `sections`** and would treat a logins-only file as a whole
  vault backup. The filename (`Sentinel_Logins_*.sxv`) is the only other signal, which is
  why scoped exports are named after their section.
- **A scoped export filters the images too.** A full backup still zips the whole image
  folder blindly (it catches orphans); a scoped one passes `referencedImages()`, or
  exporting Notes would ship the photographs of the user's ID cards.
- **`transferScope` is set by the screen and cleared by the dashboard.** A cancelled file
  picker leaves it set, so the dashboard's own buttons null it before launching.

---

## 3.7. Bank Book — MOVED

See §3.5: the Bank Book left with the Cash Book. Its tables, wire fields and
`(book, fingerprint)` merge identity remain in this repo; the statement engine does not.

---

## 3.8. Bills, OTP logins, RC cards, manual bank entries (database v11) — shipped

Database v10 → v11 (`MIGRATION_10_11`, schema in `app/schemas/…/11.json`): the `bills`
table (two plain indices, **no unique index — deliberately**, see below) plus
`logins.isOtpOnly` via `safeAlter` with `DEFAULT 0`. Archive version did NOT move —
`MasterBackup.bills` and `LoginEntity.isOtpOnly` are additive; old builds drop the keys.

| Piece | Where |
|---|---|
| Entity + `Bills` vocabulary + helpers | `data/BillEntity.kt` |
| DAO | `data/BillDao.kt` |
| List (month groups, paid toggle, filters) | `ui/screens/BillsScreen.kt` |
| Editor (type grid, provider chips, photo) | `ui/screens/BillForgeScreen.kt` (sheet route) |
| OTP checkbox + greyed password | `ui/screens/AddLoginScreen.kt` → `addLogin(…, isOtpOnly)` |
| OTP display | `ui/screens/LoginDetailScreen.kt` ("OTP LOGIN" chip, no secret block) |
| RC card type + KNOWN DOB chips | `AddArtifactScreen.kt` (`idRunes`), `ArtifactDetailScreen.kt` (`idHeaders`) |
| Manual bank entry | moved out with the Bank Book (§3.5) |
| Desktop mirrors of all of it | `MasterBackup.kt`, `VaultMerge.kt`, `BillsPane.kt`, `ArtifactEditor.kt` |

**Rules that must not regress:**

- **`bills` has NO unique index**, the cash-book convention: two identical bills are
  legitimate (two SIMs on the same plan, due the same day) and REPLACE would silently
  merge them. Merge identity in both `VaultMerge` copies is the content tuple
  (type + provider + dueDate + amount + ref), `unique = false`, KEEP_BOTH keeps both
  untouched. Restore clears the table first, as everywhere.
- **`isOtpOnly` carries `@ColumnInfo(defaultValue = "0")`** — the migration adds the
  column `NOT NULL DEFAULT 0`, and Room validates migrated defaults against the entity;
  dropping the annotation is a launch crash on upgraded vaults. OTP logins store an
  empty password; autofill fills the **username only** when the password is blank
  (never push "" into a field the user typed in), and the desktop's password audit
  skips the record.
- **RC caption maps exist in four places** (phone editor + detail, desktop editor +
  pane) — change all four together. The phone's `isDateField` now matches "VALID" so
  RC's VALID UPTO (and DL's VALIDITY) get the calendar; the desktop's `ExpiryScan`
  reads RC's `label5`.
- **Manual bank entries** moved out with the Bank Book; the fingerprint contract they
  relied on is recorded in §3.5.
- **Bills stay out of the Ledger and Wealth Vision** — the cash-book double-count rule.

---

## 3.8b. Bills by type, paying by UPI, AutoPay (database v13) — shipped in 1.1.0

Every bill used to show the same electricity-shaped form. Now each type has its own fields,
its own summary line and its own view. All of it hangs off **one nullable column**,
`bills.details`: a flat JSON string map (`MIGRATION_12_13`, additive, archive version did
NOT move; old builds drop the key).

| Piece | Where |
|---|---|
| The engine: `BillProfiles` (fields per type), details codec, insights, "coming up", UPI link | `data/BillDetails.kt` — **identical in all four apps** apart from the package line |
| Half-written bill, held on the ViewModel | `viewmodel/BillForm.kt` |
| Installed UPI apps, pay intent, QR photo reader (ZXing core) | `util/UpiApps.kt` |
| Type hero, bars, pay sheet, payment-check card | `ui/components/BillWidgets.kt` |
| UPI launcher + "did it go through?" dialog | `navigation/NavGraph.kt` (root level) |

**Rules that must not regress:**

- **The app never moves money and never goes online for it.** Pay hands an ordinary
  `upi://pay` link to a UPI app the user picks; the PIN is entered there. The manifest's
  `<queries>` entry is visibility, not a permission. **Only the user's own answer marks a
  bill paid**: what the UPI app returns is a hint shown in the question, never proof.
- **AutoPay is set up in the UPI app.** `details` only remembers that it is on, where, and
  the most it may take. No wording may suggest this app starts or cancels one. Rent has
  `upiAutopay = false`: UPI AutoPay is a company's mandate, so rent points to a bank
  standing instruction.
- **Leaving for the UPI app seals the vault.** That is why the launcher sits above every
  screen, the form lives on the ViewModel, and the payment check waits for the unlock. It
  must never draw over the Seal.
- **Save by copying the source bill** (`BillForm.toBill()`, the desktop's `toBill()`), never
  by building a new `BillEntity`: a rebuild silently drops `details` (and the Cloud `uid`).
  `draftNext()` is the opposite on purpose: a new bill, with no id and no uid.
- **Unknown keys in `details` survive an edit**; `decodeBillDetails` never throws.
- Merge identity is unchanged (type + provider + dueDate + amount + ref); `details` is in
  the fingerprint in every `VaultMerge` copy.

**Sync:** `CloudItems` leaves `details` out of a bill's JSON while it is null, so hashes match
1.0.0, and an incoming bill with no `details` keeps this device's. A 1.0.0 device that edits
a bill still drops its details from the server copy, so update every device.

## 3.9. Sentinel Cloud — a separate desktop app (Dec 2026)

Sentinel Cloud is **its own desktop app** (Windows/Mac/Linux) at
`~/AndroidStudioProjects/SentinelCloud`: the SentinelX desktop vault, kept in an invite-only
account on the home server and synced between computers, zero-knowledge (server container
`sentinel-cloud`, address `sentinelcloud.indraprasthaserver.in`). Design and runbook:
`SentinelCloud/docs/CLOUD.md`. It was briefly a Cloud tab inside SentinelX Desktop (1.10.0,
never released) and was taken back out: **SentinelX — this app and SentinelX Desktop — stays
fully offline**; the §1 offline guarantee is unchanged. Records move between SentinelX and
Sentinel Cloud only by `.sxv` Migration Seal.

The one thing that touches this repo: Sentinel Cloud's `MasterBackup.kt` entities carry an
extra nullable `uid` (the sync id), so its archives contain `"uid"` keys, which this app's
Gson drops on import — harmless. `VaultMerge.kt` stays byte-identical across the phone,
SentinelX Desktop and Sentinel Cloud; do not add `uid` to the phone's entities or to any
merge fingerprint.

---

## 4. Notes upgrade (database v8) — shipped

Prophecies are now a full notes system: text **and checklist** notes, folders, pin,
archive ("the Crypt"), per-note biometric lock, per-note colour, live search across
title + body + checklist items + folder, and sort by recent / title / sigil. Database
version went 7 → 8 (`MIGRATION_7_8`, seven additive `safeAlter` columns, schema in
`app/schemas/…/8.json`). The archive version did **not** move — `MasterBackup.version`
is still 8; every new field is nullable or a defaulted primitive, so pre-v8 archives
restore with safe defaults and old builds simply drop the new keys.

| Piece | Where |
|---|---|
| Entity + `Notes` vocabulary + `CheckItem` codec + helpers | `data/ProphecyEntity.kt` |
| Migration | `SentinelDatabase.kt` → `MIGRATION_7_8` |
| Toggles, checklist writes, per-note unlock tracking | `viewmodel/VaultViewModel.kt` |
| Folders, pinned section, search, sort, Crypt view, quick actions | `ui/screens/ProphecyListScreen.kt` |
| Mode toggle, checklist editor, colour, folder, pin/lock, dup guard | `ui/screens/ProphecyForgeScreen.kt` |
| Tappable checkboxes, progress, share-as-text | `ui/screens/ProphecyReadScreen.kt` |
| Colour palette + `parseNoteColor` + `NoteProgressBar` | `ui/components/SentinelComponents.kt` |
| Desktop mirror of all of it | `SentinelXDesktop` — `core/format/MasterBackup.kt`, `panes/NotesPane.kt`, `panes/NoteEditor.kt` |

**Things worth knowing before touching it:**

- **The title is the note's identity.** The `prophecies` unique index is still `title`
  alone, and `VaultMerge` keys notes on it in both apps. Every insert is REPLACE, so a
  duplicate title would silently destroy the other note — which is why **both editors
  block saving a clashing title** (the phone offers a free `Title (2)` chip). If this
  index ever changes, change the identity key in both copies of `VaultMerge.kt` in the
  same pair of commits.
- **`checkItems` is authoritative; `content` is its plain-text mirror.** Every save and
  every checkbox tick regenerates `content` via `itemsToText()`. The mirror is what
  keeps search, copy-all and pre-v8 builds working, and what survives a corrupt
  `checkItems` (`decodeCheckItems` never throws — empty list on garbage, the
  `decodeDenominations` contract). Never write one without the other.
- **Merge fingerprints call `noteType()`, not the raw `type` field.** Gson fills an
  absent `type` with null on Android but `"TEXT"` on the desktop (all-defaults data
  classes get a real no-arg constructor on the JVM). The normalised accessor keeps the
  same archive classifying identically on both apps; there are tests for this in both
  repos' `VaultMergeTest`.
- **Folders are the `book` pattern** — a nullable free-text column, no second table. A
  folder exists exactly as long as a note claims it; `folderName()` normalises blank to
  null so `""` and null cannot become two folders. Both editors offer existing folders
  as one-tap chips because a typo silently starts a new folder.
- **The blanket biometric-on-read is gone.** Opening a note used to demand biometrics
  every time; now only notes with `isLocked` do, tracked per-session in
  `VaultViewModel.unlockedNoteIds`, which the `isLocked` vault setter clears on every
  re-seal. Locked notes never show their body in list cards, the desktop rows, or the
  desktop command palette.
- **Pin/archive/tick go through `@Update` (phone) / `patchProphecy` (desktop)**, which
  leave `timestamp` alone — pinning must not shove a note to the top of "recent".
  Editor saves go through insert/`upsertProphecy` and do bump it. Keep that split.
- **Share-as-text warns first.** It is the notes' one plaintext exit and follows the
  cash-book rule: never plaintext out of the vault without telling the user. Clipboard
  copy stays warning-free because `SecureClipboard` flags + auto-clears it.
- **Colours are stored as the hex string**, palette mirrored hex-for-hex between
  `noteColorChoices` (phone `SentinelComponents.kt`, desktop `NotesPane.kt`). A hex not
  in the palette still renders; `parseNoteColor` never throws.

### 4b. Real folders — "Tomes" (database v9) — shipped

The tag-style folder filter was replaced by real folders after one day of use: the
home screen now shows **folder tiles + pinned + loose notes only**; a folder's notes
appear when it is opened, folders can be **sealed** (biometric and/or passcode), and
notes move in **bulk** via long-press multi-select (phone) / SELECT mode (desktop).
Database v8 → v9: the `note_folders` table (`MIGRATION_8_9`, purely additive, schema
in `app/schemas/…/9.json`). Archive version unchanged; `MasterBackup` gained
`noteFolders`, which travels with the NOTES section.

| Piece | Where |
|---|---|
| Entity + passcode hash + `folderKey` | `data/FolderEntity.kt` |
| DAO + bulk note updates | `data/FolderDao.kt`, `data/ProphecyDao.kt` |
| Coupled folders+notes merge | both `VaultMerge.kt` → `mergeNotes` |
| Folder CRUD, lock, bulk ops, unlock session | `viewmodel/VaultViewModel.kt` |
| Tiles, folder view, selection bar, dialogs | `ui/screens/ProphecyListScreen.kt` |
| Desktop mirror | `panes/NotesPane.kt`, `AppState.kt` |

**Things worth knowing before touching it:**

- **The note→folder join is the folder's `name`, not its id** — ids are per-device
  autoincrements, the name is already the merge identity (the accounts precedent).
  Renaming a folder MUST rename every member note's `folder` string in the same
  transaction/mutation; `renameFolder` in the ViewModel / AppState are the only
  places that do it right. Folder names compare case-insensitively (`folderKey`);
  save paths snap typed names onto an existing record's spelling.
- **A folder can be implicit** — notes carrying a name with no record, which is every
  pre-v9 vault. Implicit folders are unlocked and default-styled; customising or
  locking one materialises the record (`id == 0` paths in the CRUD).
- **`mergeNotes` couples folders and notes like `mergeLedger` couples accounts and
  rows.** A KEEP_BOTH-renamed folder carries its incoming notes to the marked name —
  otherwise they would land inside the folder it collided with and inherit its lock.
  Tests in both repos pin this.
- **The lock is a privacy gate over the screen, not encryption over the bytes.** The
  vault is already encrypted and the folder's notes travel in the same archive JSON.
  Lock without passcode = biometric on the phone, an honest reveal-curtain on the
  desktop. Lock with passcode = both apps demand it; the phone's biometric and the
  desktop's vault master password are the recovery paths, so a lost passcode never
  loses notes. Hash is salted SHA-256 (`hashFolderPasscode`) — deliberately not a
  KDF, and the entity doc says why. Keep the hashing identical on both apps.
- **Sealed folders hide their notes everywhere**: home, Crypt, search (an aggregate
  "N sealed matches" row instead), and the desktop command palette (titles too —
  `buildIndex(backup, sealedFolders)`). One visibility rule, applied uniformly.
  Unlocks live per-session (`unlockedFolders`) and are revoked on every re-seal.
- **`setFolderLock(passcode = null)` means KEEP the existing passcode**, not clear
  it — clearing happens only on unlock. The lock dialogs rely on this for the
  "leave blank to keep" flow.

---
## 5. Remaining issues (not blocking, ranked)

### Fixed

| Issue | Resolution |
|---|---|
| Live DB was plaintext | SQLCipher via `util/VaultCrypto.kt` + `openHelperFactory` |
| App shipped `INTERNET` transitively | Stripped in the manifest — see §1 "Offline guarantee" |
| `directJumpTo6` crashed v1–v4 upgrades | Old ledger is column-backfilled *before* the `INSERT..SELECT` copy |
| Zip Slip in restore | `BackupManager.safeVaultFile()` canonical-path containment |
| Biometric gate failed open | No branch calls `onSuccess()` without real authentication |
| `allowBackup="true"` + stub rules | `false`, with explicit excludes for cloud backup *and* device transfer |
| No `FLAG_SECURE` | Set in `MainActivity.onCreate` |
| Clipboard leaked secrets | `util/SecureClipboard.kt` — sensitive flag + 30s auto-clear |
| PBKDF2 at 65,536 | 600,000 with an `SXV2` header; legacy archives still readable |
| Weak migration-password entry | Masked input, confirm field, 8-char minimum |
| `SentinelSecurity.init {}` | Lazy `ensureKey()` — avoids `ExceptionInInitializerError` poisoning the object. (The old note that it ran on the main thread was wrong; both call sites were already on `Dispatchers.IO`.) |
| No auto-lock | `ProcessLifecycleOwner` → `VaultViewModel.isLocked` → nav graph returns to Seal |
| Restore silently destructive | Explicit "Overwrite Vault?" confirmation before any restore |
| Release build unminified | R8 + `isShrinkResources`, keep rules in `proguard-rules.pro` |
| Dead code | `MasterArchive.kt`, `Artifact.kt`, `TestCropScreen.kt`, 7 unused DAO methods deleted |
| `SentinelSecurity.kt` in `data/` but `package util` | Moved to `util/` |
| Restore/image desync | Images extract to `sentinel_restore_staging/` and are promoted only *after* the transaction commits (`afterCommit`), discarded on any failure |
| Silent encryption failure | `VaultCrypto.isVaultEncrypted()` + a launch-time warning dialog — a failed migration is no longer invisible |
| No schema export | `exportSchema = true`, schemas land in `app/schemas/` — **commit them** |
| No version control | `git init` done, initial commit `cdc0f8d` |

> `data/VaultEntity.kt` was listed as misnamed — no such file exists; it is `LoginEntity.kt`.

### Also fixed (second pass, compiler-verified)

| Issue | Resolution |
|---|---|
| Artifact silent overwrite | `ArtifactDao.findByLabels()` + a REPLACE confirmation dialog in `AddArtifactScreen`. Committing a new artifact that collides on `(label1,label2)` now asks instead of silently destroying the original. |
| DB open on main thread | `DeferredEncryptedOpenHelper` in `SentinelDatabase.kt` — library load, Keystore unseal and the plaintext migration all defer to the first real DB open, which Room does off the main thread. `databaseName`/`close()` deliberately do not trigger init. |
| Encryption result unobservable | `VaultCrypto.encryptionState: StateFlow<VaultEncryptionState>`; `MainActivity` collects it via `repeatOnLifecycle` and warns only on `PLAINTEXT_FALLBACK`. Replaces the synchronous check, which no longer works now the migration is lazy. |
| Shared composables scattered | 9 symbols + `SigilDef` + `avatarPalette` moved to `ui/components/SentinelComponents.kt`. `SentinelConfirmDelete` alone was declared in `CardScreen.kt` and called from six unrelated screens. All screens now use `import com.nikhil.sentinelx.ui.components.*`. |

### Fixed in the bank-book pass (audit findings, all verified against source)

| Issue | Resolution |
|---|---|
| **Room defeated the deferred DB open** — `build()` calls `setWriteAheadLoggingEnabled` eagerly on the main thread, and the wrapper opened the delegate from it, so the SQLCipher library load, Keystore unseal and the one-time plaintext→SQLCipher table copy all ran on the MAIN thread at startup (ANR on the upgrade launch) | `DeferredEncryptedOpenHelper` now caches the WAL flag and applies it when the delegate is really created; `setWriteAheadLoggingEnabled` never triggers `open()` |
| **Every configuration change re-locked the vault** — `MainActivity.onCreate` set `isLocked = true` unconditionally; rotation/dark-mode/split-screen recreated the activity around the surviving ViewModel and threw the user to the Seal mid-session | Sealed only when `savedInstanceState == null`; backgrounding still locks via `ProcessLifecycleOwner.onStop` |
| **The import-confirm sheet floated OVER the Seal** — `pendingImport` survived re-lock, so whoever held the phone could tap Replace→Confirm and wipe the vault without authenticating | The `isLocked` setter discards any pending import (staged images included) on every re-seal |
| **Half-failed image promotion reported success** — `commitStagedImages` returning false was ignored; a disk-full mid-copy left records pointing at missing images under a success toast | `commitImport` now fails loudly with an actionable message when promotion fails |

### Fixed in the notes-v8 pass

| Issue | Resolution |
|---|---|
| `BillViewerPortal` lived in `LedgerScreen.kt` | Moved to `ui/components/SentinelComponents.kt` — it was called from two screens. |
| `activeAccount` sampled `allAccounts.value` non-reactively | Now `combine`d, so an account list that loads *after* the selection still resolves. |
| Blanket biometric prompt on every note read | Replaced by the per-note lock (see §4) — the vault Seal already guards the app. |
| Duplicate note title silently destroyed the other note | Both editors now block the save and the phone offers a free `Title (2)` chip. |

### Still open

| Priority | Issue | Detail |
|---|---|---|
| **Low** | `ledger` unique index can collapse rows | Unique on `(accountId,title,amount,timestamp)` with REPLACE, so two identical transactions in the *same millisecond* merge. Not reachable through the UI and only matters for a hand-crafted archive. **Deliberately left out of the v8 work**: since §3.6, `VaultMerge` on both apps uses this index as the transaction's merge identity, so "fixing" it now means changing the identity key in two repos and their tests for a defect nothing can trigger. Revisit only if a synthetic per-row key is ever introduced. |
| **Low** | Key not bound to user authentication | The SQLCipher passphrase is Keystore-sealed without `setUserAuthenticationRequired(true)`, so encryption protects the *file* (root, extracted image, ADB) but not an attacker holding the unlocked running device. Binding it to biometrics means the vault becomes unopenable if enrollment changes — a real trade-off, **needs a decision**, not an oversight. |
| **Low** | Plaintext exits | The cash-book CSV/HTML export left with the Cash Book (§3.5). The notes' share-as-text is now the only plaintext exit, still warned before every share. |
| **Low** | APK size | Debug 90 MB / release 70 MB, dominated by SQLCipher `.so` for four ABIs plus ML Kit. `splits { abi { } }` or `abiFilters` would cut this substantially. |

---

## 6. Working preferences

- Individual files, never zips
- One screen at a time
- Clarifying questions before large builds
- Full file rewrites for large changes; targeted find/replace for small edits
- Premium aesthetics, gaming-influenced (claymorphism, glassmorphism, dark themes)

---

## 7. Suggested first session in Claude Code

§3 is closed and the §5 security work is done, but **none of it has been compiled** — it was
written on a machine with no JDK. First session is verification, not new features:

```
1. EXPORT A MIGRATION SEAL FIRST, off-device.
   First launch after this change rewrites sentinel_vault.db in place
   (plaintext -> SQLCipher). It is written to fail safe and leave the
   original intact, but it has never been executed.

2. ./gradlew assembleDebug          → expect SQLCipher to need one download
3. Install, launch, confirm the vault opens and existing records are intact
     - logcat SENTINEL_CRYPTO shows "Vault encrypted successfully."
     - relaunch: no migration line (already encrypted)
4. Verify offline lockdown on the MERGED manifest:
     grep -o 'uses-permission android:name="[^"]*"' \
       app/build/intermediates/packaged_manifests/debug/*/AndroidManifest.xml | sort -u
     → CAMERA, USE_BIOMETRIC, USE_FINGERPRINT only
5. Smoke test:
     - biometric gate; background the app and confirm it re-locks
     - Account Chamber -> Ledger shows transactions
     - export -> restore round-trip
     - scan an ID via Chronicle (document mode) and via Cards (card mode)
       -> confirms the deduplicated cropper
6. Release build: assembleRelease, then re-test export -> restore.
   R8 is newly enabled and the Gson keep rules are load-bearing.
7. git init
8. Notes v8 migration check: install this build over a v7 vault, confirm existing
   notes open unchanged (they arrive as TEXT notes, no folder, no pin), then pin one,
   lock one, make a checklist, archive one — and run an export → import round trip
   against the desktop to confirm the new fields survive both directions
```
