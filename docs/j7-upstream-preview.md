# EZCall J7 upstream preview 3

Base upstream: d8498eff115618e2083a75edcc94ebeed4fbde26 (Sender 0.1.90 / Receiver 0.1.63).
Preserved backend: the exact tested Exynos native source and JNI wrapper from the prior J7 branch. Supported target is j7velte on Android API 30–32, rooted, normal cellular call route. It does not claim support for other Samsung models or Android versions.

## Changes in this integration
- Latest upstream Android and iOS source baseline, including bounded audio queues, audio-priority workers, direct authenticated LAN audio submission, Opus native codec/FEC/PLC, call recovery, Pezhvak diagnostics, local-only hotspot and current SMS/security fixes.
- J7-specific root-only Exynos PCM route remains isolated from Android 13+ telephony interception. Calibration, redirect, handset isolation and raw LAN PCM are not used on the J7 path.
- New Wi-Fi preferred / GATT fallback media policy. The J7 default is Wi-Fi first; when local Wi-Fi is not ready or drops, the active call retries on Bluetooth GATT. L2CAP is not selected by this profile.
- Temporary local-only hotspot remains opt-in. Enable it in Call Audio → Advanced audio settings → Use a temporary Wi-Fi hotspot for calls. The iPhone must allow Local Network and accept the authenticated hotspot join.
- Internet rendezvous and Android VoIP push remain opt-in in Settings. Bluetooth and local Wi-Fi audio do not depend on this switch.
- Sender's built-in upstream updater is disabled; update from this fork's GitHub Releases.

## Validation boundary
CI builds and unit tests validate source integration and native ARM32/ARM64 packaging. A real J7 call, iPhone pairing, Wi-Fi/hotspot audio quality, Wi-Fi-loss GATT fallback, screen-off behavior and call teardown still require physical-device testing. This is a prerelease debug-signed APK, not a production release. The debug signing key may differ from earlier preview APKs; uninstalling the previous preview may be required and will require pairing again. Back up pairing details before replacing an installation.
