# Sentinel Cloud for Android

The phone app for [Sentinel Cloud](../README.md): logins with autofill, cards and IDs with
camera scanning, notes and folders, scanned documents, ledgers and bills — the same vault as the
desktop app, kept in your Sentinel Cloud account and synced.

- **Sign in once with the account password**, then unlock with your fingerprint or screen lock.
  If the phone's fingerprints change, the account password is asked for again.
- **Zero-knowledge**, as on the desktop: records and pictures are sealed on the phone before they
  leave it, and there is no password reset.
- **Syncs while the app is open** — when you unlock it, a few seconds after each change, and
  every minute.
- **Remove this phone** (Account screen) deletes the phone's copy; the account and your other
  devices are untouched.

## Build

```bash
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # sync engine + phone-side tests
```

Android 8.0 (API 26) or newer. The APK is debug-signed; install it by allowing installs from
your browser or file manager.
