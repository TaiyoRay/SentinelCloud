# Sentinel Cloud

Your vault on every computer. Sentinel Cloud is the SentinelX desktop vault — passwords,
ID and bank cards, scanned documents, notes, ledgers, bills — kept in an account on a
private home server and synced between your computers.

- **Invite-only accounts.** An admin hands out single-use join codes from the Account pane.
- **Zero-knowledge.** Records and pictures are sealed with AES-256-GCM on your computer before
  they leave it. The password goes through Argon2id and never reaches the server; the server
  stores only sealed data and cannot read it.
- **No password reset, by design.** Forget the password and the cloud copy can't be opened by
  anyone.
- **Works offline.** Each computer keeps an encrypted copy and opens it with the account
  password; changes sync when the server is reachable again.
- **Coming from SentinelX?** Export a Migration Seal (`.sxv`) in SentinelX, then use
  Import Migration Seal here. It is merged into the account; nothing is overwritten.

There is an **Android app** too ([`android/`](android/README.md)): the same vault on your phone,
with fingerprint unlock, camera scanning and autofill.

SentinelX itself (Android and desktop) stays fully offline and is not part of this app.

## Install

Download from the [latest release](https://github.com/TaiyoRay/SentinelCloud/releases/latest):
Windows `.msi`/`.exe`, Linux `.deb`/`.rpm`/`.tar.gz`, macOS (Apple Silicon) `.dmg`, Android `.apk`.

- **Android** — open the `.apk` on the phone and allow installs from your browser or file
  manager when asked. Sign in with your account, then unlock with your fingerprint.

- **Windows** — SmartScreen says *"Windows protected your PC"*: **More info → Run anyway**.
- **macOS** — the `.dmg` is not notarized, so Gatekeeper blocks the first launch. Clear it once:
  `xattr -dr com.apple.quarantine /Applications/SentinelCloud.app`, or
  **System Settings → Privacy & Security → Open Anyway**. Intel Macs are not supported.
- **Linux** — `sudo apt install ./sentinelcloud_<version>_amd64.deb`, or extract the tarball.

You need a join code from the server's admin to create an account.

## Build

```bash
./gradlew run            # run from source
./gradlew test           # unit tests (live server checks skip unless their env vars are set)
./gradlew packageDeb     # Linux installer (MSI / DMG are built on their own OS)
```

Server: `cloud-server/` (Node 22, no npm dependencies). Design, runbook and protocol:
[`docs/CLOUD.md`](docs/CLOUD.md).
