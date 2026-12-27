# Sentinel Cloud

A **separate app** — desktop (Windows / macOS / Linux, a fork of SentinelX Desktop) and
Android (`android/`, a fork of SentinelX Android) — whose vault lives in an account on the
home server and syncs between devices, zero-knowledge.
Accounts are invite-only (join codes). **SentinelX itself (phone and desktop) is not part of
it and stays fully offline.** Records come over from SentinelX once, by importing a Migration
Seal (merge only).

## Pieces

| Piece | Where |
|---|---|
| Server (Node 22, no npm deps: `node:http`, `node:crypto`, `node:sqlite`) | `cloud-server/server.mjs`, `db.mjs` |
| Admin CLI (first admin code, users, snapshot, remove-user) | `cloud-server/cli.mjs` |
| Server tests (9) | `cloud-server/test.mjs` — run in `node:22-alpine` (the laptop's Node 20 has no `node:sqlite`) |
| Container + deploy | `cloud-server/Dockerfile`, `docker-compose.yml`, `deploy.sh` (from the laptop) |
| Tunnel rule | `sentinel-cloud/hostname-apply.sh` in the home-server ops notes (own hostname; replaced the first `/api` path rule on sentinelx.) |
| Gate: unlock / sign in / create account | `ui/UnlockScreen.kt` → `AppState.unlockCloud` / `joinCloud` |
| Which account this computer holds | `core/cloud/LocalAccount.kt` (`account.json`) |
| Key-based local copy | `VaultStore.createWithKey` / `unlockWithKey` / `wipe` |
| Key derivation + record/picture sealing | `core/cloud/CloudCrypto.kt` |
| Vault ↔ items mapping, uid helpers | `core/cloud/CloudItems.kt` |
| Sync engine (pull → reconcile → push → settle) | `core/cloud/CloudSync.kt` |
| HTTP client | `core/cloud/CloudApi.kt` |
| Background sync, account, admin calls | `ui/CloudController.kt` |
| Screen | `ui/panes/CloudPane.kt` (sidebar section **Account**) |
| Engine tests (8, offline) | `src/test/.../core/cloud/CloudSyncTest.kt` |
| Live checks (skipped unless env set) | `CloudLiveCheck.kt` (`SXC_E2E_CODE`), `snap/CloudControllerLiveCheck.kt` (`SXC_E2E_ADMIN`, optional `SXC_SERVER`) — two AppStates through the real gate paths |
| Gate renders | `snap/GateSnapshots.kt` → `/tmp/sc-gate-{signin,create,unlock}.png` |

Server: `https://sentinelcloud.indraprasthaserver.in/api/v1/` → `127.0.0.1:4700` (container
`sentinel-cloud`), the app's default. Live since 2026-12-05 22:46 via `hostname-apply.sh`,
which also removed the first version's path rule (`sentinelx.indraprasthaserver.in/api/`). Data: `~/apps/sentinel-cloud/data` on the box (restic covers `~/apps`;
a cron at 02:50 writes `data/snapshot/cloud.db` with `VACUUM INTO` so the 03:00 backup gets a
consistent copy).

## Crypto (never weaken)

```
password ─Argon2id(64 MB, 3 passes, salt)─▶ master ─┬─HKDF "sentinel-cloud auth"─▶ auth key → server stores scrypt(auth key)
                                                    └─HKDF "sentinel-cloud enc" ─▶ enc key  → never leaves the device
vault key (random 32 bytes) ─AES-256-GCM(enc key)─▶ wrapped key, stored on the server
record  ─AES-256-GCM(vault key, AAD "item:<uid>")─▶ blob     picture ─AES-256-GCM(vault key, AAD "img:<name>")─▶ blob
```

- The server can check a login but cannot decrypt anything. **No password reset exists, by
  design** — a forgotten password loses the cloud copy (each computer keeps its local vault).
- Password change re-wraps the same vault key (no re-encryption) and signs out other sessions.
- `prelogin` returns a stable fake salt for unknown usernames (no account enumeration).
- Rate limits: login 40/10 min per IP and 10 failures/15 min per username; register 20/10 min.
- The signed-in account (server, token, vault key) lives in the encrypted sidecar
  `cloud_account` of the local vault; sync bookkeeping in `cloud_sync`.

## This computer's copy

- There is **no separate local master password**. The local copy (the ordinary SentinelX
  vault format, in `…/SentinelCloud/`, never SentinelX's folder) is encrypted with
  `HMAC-SHA256(vault key, "sentinel-cloud local cache")`.
- `account.json` beside it (plain, on purpose) holds server, username, admin flag, the Argon2
  salt and the wrapped vault key — exactly what the server hands any login, useless without the
  password. Unlock = Argon2 → unwrap → open: **one password, works offline**.
- First run: SIGN IN (empty copy, filled by the first sync) or CREATE ACCOUNT (join code).
  If a copy of the *same* account is already in the folder (account.json lost), sign-in
  reopens it with its sync position instead of wiping it.
- Password changed on another computer → this one's session ends → the Account pane asks for
  the current password (`CloudController.reauth`), which also rewrites `account.json`. A
  password change made here rewrites it too (`CloudHost.saveAccountKeys`).
- **Remove this computer** (Account pane) signs out and deletes the local copy; it counts
  unsynced changes first (`pendingChanges`) and says so. The account is untouched.
- **Imports are merge-only** (dialog and `adoptArchive` both refuse REPLACE): in a shared
  account a Replace would sync out as a deletion of everything on every computer.
- The browser bridge is off: SentinelX owns the extension, the native-host name and the socket.

## Sync rules

- Every synced record has a `uid` (a field on the 8 synced entities; a Room column on the
  Sentinel Cloud phone, DB v12; SentinelX's own Gson drops it). Local `id`s stay per-device. The item plaintext is the record with `id`/`uid`
  blanked (a ledger row carries its account's uid instead of `accountId`), serialised with
  nulls, so the same record hashes the same on every computer.
- Not synced: cash book and bank book (moved to Argus; their rows wait for the hand-off export).
- **First sync of a copy** merges it into the account with `VaultMerge` (MERGE + KEEP_BOTH):
  identical records link up, a differing one becomes `… (imported)`. A fresh sign-in starts
  empty, so in practice this is just the download.
- After that: server wins when both sides edited (the local version stays in Version History,
  and the status line says so); an edit beats a delete on the other side; pushes carry the seq
  they are based on and a stale one is refused (`conflict`) and retried after a pull.
- **Only a real edit beats a delete.** Up to 1.1.0 deleted records came back: a device that was
  locked, closed or cut off after its upload landed but before it saved the answer forgot the
  cloud had those records, so when someone deleted them its own copies looked like new edits.
  Now `SyncState.sent` (uid → hash of what is being sent) is saved **before** the upload leaves,
  and a copy that matches it is not an edit. Neither is a record sent again unchanged
  (`CloudItems.ownHash`), nor a leftover on a device that lost its sync position. A device still
  on 1.1.0 can bring records back for everyone: the server can't tell, so update them all.
- **The position is loaded at start, on both apps.** The phone up to 1.2.0 saved it but never read
  it back, so every start linked again and undid deletes that had not gone up yet. Fixed in 1.2.1
  (Android only; the desktop always read its own).
- Known hashes are of the **local re-serialisation**, never the raw download — otherwise an
  older app would see every record from a newer one as "changed" and ping-pong it forever.
- `mutate` runs `CloudItems.keepUidsById` (editors that rebuild a record keep its uid);
  archive imports and Version History restores run `CloudItems.carryUids` (by merge identity)
  so a phone archive or an old version reads as edits, not delete + new.
- Sync runs on unlock, 3 s after edits, and every 60 s; one worker thread, vault touched
  only on the UI thread. Pictures referenced by records upload/download by filename.

## Admin

First admin (once): `docker exec sentinel-cloud node cli.mjs invite --admin` → a code that
creates an **admin** account. After that, join codes come from the app (Cloud → JOIN CODES,
single-use, 7 days). Other CLI: `users`, `snapshot`, `remove-user NAME --yes`.
Live checks make throwaway accounts (`e2e-admin`, `e2e-check`): always `remove-user` them after.

## Wire protocol (`/api/v1`)

`GET health` · `POST prelogin {username}` → `{kdfSalt}` · `POST register {joinCode, username,
kdfSalt, authKey, wrappedVK, device}` → `{token, user}` · `POST login {username, authKey, device}`
→ `{token, wrappedVK, user}` · `POST logout` · `GET me` · `POST password {currentAuthKey,
kdfSalt, authKey, wrappedVK}` · `GET sync?since=&limit=` → `{items[{uid,seq,deleted,blob}],
cursor, more, head}` · `POST sync {items[{uid, baseSeq, blob | deleted}]}` → `{results[{uid, ok,
seq | conflict}]}` · `POST blobs/missing {names}` · `PUT/GET blobs/<name>` · admin:
`GET/POST admin/invites`, `DELETE admin/invites/<code>`, `GET admin/users`,
`POST admin/users/<name>/disabled {disabled}`. Bearer token auth; sessions slide to 90 days.

## The phone (`android/`)

Same crypto, same items, same sync rules — `CloudCrypto` / `CloudItems` / `CloudSync` are
ports of the desktop files and must stay identical. What only the phone has to do (details in
`android/CLAUDE.md`):

- **Room, not a JSON document.** Unique indexes + REPLACE can't hold two records with one key,
  which the desktop can. Before every write the phone renames the later uid `… (2)` (folders:
  one record kept, a locked one preferred) and sends the rename back out, so all devices end
  up with both records under distinct names. Notes are left alone: since phone DB v14 their
  table has no unique index, and a title only has to be its own within its folder. A phone
  still on 1.1.0 does rename a repeated title and sends that to every device.
- **One Room transaction per round**, diff writes only.
- **Unlock:** account password at sign-in, then fingerprint / screen lock (the SentinelX Seal).
  A Keystore canary invalidated by biometric enrolment makes the Seal ask for the account
  password again whenever the phone's fingerprints change.
- **Syncs only while unlocked:** on unlock, 3 s after a change, every minute.
- **Remove this phone** wipes the phone's records and pictures; the account is untouched.

