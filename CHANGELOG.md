# Changelog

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
