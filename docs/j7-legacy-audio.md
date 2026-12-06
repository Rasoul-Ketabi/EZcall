# Experimental Android 11 J7 Exynos audio (0.1.65-j7-alpha1)

This fork adds an opt-in direct-root legacy AP PCM backend for device code j7velte on SDK 30–32. It ports the native C route from Rasoul-Ketabi/android-gsm-gateway commit 39d390c7473a1fbd87197bbd481c1891afc9fd53 (derived from Tether, MIT). The Android 13+ framework path and iOS wire protocol are unchanged. No promise of compatibility with other Exynos devices, other J7 models, or arbitrary ROMs.

The existing authenticated loopback helper runs as verified UID 0. Mixer access starts only for an active SIM call and an authenticated ready receiver. Native baseline checks, bounded ALSA transfers and conditional rollback are retained. The modem PCM is never opened. On pause, handoff, disconnect, route failure or end, the route is closed and restoration attempted. Forced kill or kernel fault can prevent rollback; end the test and reboot if normal handset audio is affected. No SELinux or persistent vendor/system edits. Native AP routing is normal call mode only; the low-latency LAN PCM extension is disabled for this backend, but normal Opus over BLE or negotiated local UDP is unchanged. No guarantee that the handset speaker/microphone are isolated on this ROM: verify with a consenting third party before relying on the relay.

## Test
1. Check adb shell getprop ro.product.device is j7velte and SDK is 30–32. Grant direct root using Settings > Call audio > Audio setup methods. Do not select Shizuku/ADB for this legacy backend. Pair the existing compatible iOS app. Setup reporting ready means the root helper and native library loaded, not a successful live route.
2. Enable Call alerts and Call control; use the optional Phone role for full call control. Simulated audio tests validate transport only. Place a real non-emergency call to a consenting third phone; answer on iPhone. Check RX, TX, handset leakage, mute, hangup and return to handset. Test outgoing and incoming, BLE only and shared Wi-Fi.
3. Test Bluetooth disconnect, receiver pause, ending on Android, and a subsequent ordinary handset call. Stop if route fails; do not force mixer changes or disable SELinux. Capture the built-in audio report without private numbers or message contents. Reboot if handset audio is not restored.
4. Verify a recent Android 13+ device still uses the original framework path. No hardware test is represented by CI.

Debug APKs use a different key from upstream; keep backups of pairing/local data before uninstalling any existing app. An independent branch protects main until device acceptance.
