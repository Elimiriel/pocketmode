# Changelog

## 3.2 (versionCode 5)

- Keep the wake-up proximity listener after a covered reading and release the measurement CPU lock.
- Suppress repeated wake gestures and replace the fixed fingerprint pause with recovery on uncover, screen transition or setting change.
- Ask SystemUI to confirm pocket state when the system server detects a covered touch-panel wake key.
- Drop blocked inputs permanently, including on sensor errors and timeouts.

## 3.1 (versionCode 4)

- Migrated to Modern Xposed API 101.
- Fixed scope to the system server, SystemUI and Sony PocketMode2.
- Added separate development signing, dependency verification and release packaging to the source distribution. The published app version remains 3.1.

## 3.0

- Replaced the module's continuous screen-off proximity subscription with event-triggered sampling.
- Added a short pause after covered fingerprint events.

## 2.0

- Added screen-off wake key, AOD double-tap and fingerprint listening controls.

## 1.0

- Requested sleep when Sony's pocket warning would appear.
