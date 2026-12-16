# TypeBridge Android starter

An original Bluetooth HID keyboard starter app.

## Open and build
1. Install Android Studio and a JDK 17.
2. Open this `TypeBridge` folder in Android Studio.
3. Allow Gradle sync and install Android SDK 35 if prompted.
4. Connect an Android phone with USB debugging enabled.
5. Build > Build Bundle(s) / APK(s) > Build APK(s).

## First test
1. Turn Bluetooth on.
2. Open TypeBridge and tap **Enable Bluetooth Keyboard**.
3. Tap **Make phone discoverable for pairing**.
4. On the Windows PC / Android TV, open Bluetooth settings and pair with TypeBridge Keyboard.
5. Return to TypeBridge, tap Refresh, then Connect beside the paired host.
6. Type a short test message and tap Send.

## Important limitations of this starter
- Bluetooth HID Device support is hardware / Android-build dependent. Android API level 28+ is necessary, but not sufficient.
- This starter sends a basic USB HID keyboard report using a US keyboard layout.
- It sends composed text when Send is tapped; live character-by-character forwarding, background operation, saved host profiles, locale-specific layouts and full TV navigation are later milestones.
- The HID profile may be removed by Android when the app is no longer in the foreground. A robust background version needs a carefully designed foreground-service/lifecycle implementation and must follow Android's current background execution rules.
- The app does not read data from the paired host. It sends key reports only.
