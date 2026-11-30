# Third-party software | اجزای شخص ثالث

The MIT license covers original ezcall code. Dependencies retain their upstream licenses and notices. مجوز MIT برای کد اصلی ایزی کال است. اجزای زیر تحت شرایط ناشران خود عرضه می‌شوند.

| Component | Use | Upstream terms |
| --- | --- | --- |
| Vazirmatn | Persian typeface on Android and the website | [Bundled SIL Open Font License and copyright](docs/assets/Vazirmatn-OFL.txt) |
| DM Sans | Latin typeface on the website | [Bundled SIL Open Font License and copyright](docs/assets/DM-Sans-OFL.txt) |
| Gradle Wrapper | Android builds | [Gradle license](https://github.com/gradle/gradle/blob/master/LICENSE) |
| Material Components for Android | Android user interface | [Material Components](https://github.com/material-components/material-components-android/blob/master/LICENSE) |
| AndroidX CameraX | Receiver camera preview and live QR scanning | [AndroidX license](https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/LICENSE.txt) |
| ZXing core | Pairing QR | [ZXing](https://github.com/zxing/zxing/blob/master/LICENSE) |
| LibADB Android | Optional on-device Wireless debugging setup | [LibADB 3.1.1 license and notices](https://github.com/MuntashirAkon/libadb-android/tree/3.1.1) |
| Shizuku API | Optional call audio setup through Shizuku | [Shizuku API licenses and notices](https://github.com/RikkaApps/Shizuku-API) |
| Shizuku app icon | Identifies Shizuku in its setup guide | [RikkaApps Shizuku artwork terms](https://github.com/RikkaApps/Shizuku#license) |
| GitHub mark | Identifies GitHub APK downloads | [Primer Octicons](https://github.com/primer/octicons/blob/main/icons/mark-github-24.svg) · [GitHub brand guidelines](https://brand.github.com/foundations/logo) |
| TestFlight app icon | Identifies the TestFlight installation link | [Apple App Store](https://apps.apple.com/us/app/testflight/id899247664) |
| Android robot | Identifies the Android downloads | [Android brand guidelines](https://developer.android.com/distribute/marketing-tools/brand-guidelines) · [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/) |
| Apple mark | Identifies the iPhone downloads | [Apple website](https://www.apple.com/) |
| Conscrypt | Android TLS provider | [Conscrypt notices](https://github.com/google/conscrypt/blob/master/NOTICE) |
| Bouncy Castle | Cryptographic dependency on Android | [Bouncy Castle license](https://www.bouncycastle.org/about/license/) |

The build declares its direct Android dependencies in the [Sender](android/app/build.gradle.kts) and [Receiver](android/receiver/build.gradle.kts) Gradle files.
