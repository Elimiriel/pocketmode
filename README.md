# Xperia Quiet Pocket 3.1

[한국어](README.ko.md) · [Build instructions](BUILD.md) · [code walkthrough](docs/architecture.md) · [Changelog](CHANGELOG.md) · [Security and privacy](SECURITY.md)

Xperia Quiet Pocket is an LSPosed module for the Xperia XQ-FS54. When you double-tap the screen or touch the fingerprint sensor while the screen is off or the always-on display (AOD) is active, the module checks the proximity sensor. If it's covered, the module can prevent the screen from waking or limit fingerprint processing on the lock screen. The fingerprint hardware can still register the initial touch and attempt authentication.

## Installation and recovery

1. Check your device and firmware. The module has been tested only on the Sony Xperia XQ-FS54 running firmware `71.2.A.2.70`. Other devices or firmware versions may be incompatible.
2. Make sure you know your PIN and how to disable the module, then install the APK. It has no launcher icon.
3. Enable the module in LSPosed, turn on Sony's pocket mode, and reboot. The module's scope is fixed to the system server (`system`), System UI (`com.android.systemui`), and Sony's pocket mode service (`com.sonymobile.pocketmode2`).
4. After rebooting, unlock the device once and turn off the screen. Test double-tap to wake and fingerprint unlock with the proximity sensor both covered and uncovered.

If input stops working normally, disable the module and reboot.

## Limitations and privacy

A slow proximity reading can cause the module to ignore intentional input. If the module detects that the sensor is covered, fingerprint unlock may be unavailable for about 1.5 seconds.

The module does not replace your device's screen lock or authentication safeguards.

The module runs in system processes and temporarily processes proximity readings and fingerprint event status. It collects no fingerprint images or templates and has no mechanism for sending data to its own server. Local logs may contain initialization details and exception messages.

## Verify the release

The package name is `dev.hcy.quietpocket`. The APK signing certificate has the following SHA-256 fingerprint.

```
9bd738a1b71ba9f0822efe2bc979aa43ccaca8436ff75fec993f8444f0d88b37
```

In the extracted release directory, run `sha256sum` to check file integrity. Then use `apksigner` from the Android SDK Build Tools to compare the certificate's SHA-256 fingerprint with the one above.

```sh
sha256sum -c SHA256SUMS
apksigner verify --print-certs XperiaQuietPocket-v3.1.apk
```

## Development and license

Run `bash build.sh` from the project root to build a development APK with a separate package name and a development signing key. Enable only one version at a time, either the release module or the development module.

This project is licensed under the [Apache License 2.0](LICENSE). The build downloads the [libxposed API](https://github.com/libxposed/api) from Maven Central for compilation only.

## AI assistance

The author used AI assistance during development, tested the module on a physical device, and designed it to check proximity on demand so the sensor can remain off between checks in pocket mode. The author completed code verification before publishing the source.
