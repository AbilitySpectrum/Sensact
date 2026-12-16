# SensaCT Phone assistive call-control prototype

This handoff preserves the Android app, SensAct controller firmware, and ESP32-C5 bridge provided for the working December 2026 prototype. It is an addition under `Related_Projects/`; it does not replace the main SensAct firmware or modify upstream hardware definitions.

An accessible switch sends a press to SensAct. The controller sends a byte over UART to the C5, which sends a Bluetooth Low Energy (BLE) notification to SensaCT Phone. The Android app uses the notification to answer, reject, or end a call according to its current state. Call audio stays on the Android device, not on the C5.

| Component | Location |
| --- | --- |
| Android Studio project and Gradle wrapper | [android/](android/) |
| Complete SensAct sketch, GPL notice, and bundled IRLib2 dependency | [firmware/sensact/](firmware/sensact/) |
| ESP32-C5 Arduino sketch | [firmware/esp32-c5/](firmware/esp32-c5/) |
| Build and setup, C5 pin map and solder joints, and regression checks | [Handoff report](docs/Handoff-Report.md) |

The deployment check is a **Moto G Power on Android 11 (API 30)**. The maintainer reported that the December app update resolved the incoming-call crash there. A Pixel 5 Android 11 emulator was also tested while ringing and locked. Neither the upstream project nor a cloud service is needed to run the phone-button path. The earlier Alexa, offline browser, and Wio ESP-NOW demonstrations are separate and are not included in this prototype.

Keep the matching `app-debug.apk` with the handoff or attach it to a GitHub Release for the tagged source. It is a test APK, not a Play Store release. See the report for its SHA-256 and the difference between the provided APK and a fresh rebuild.
