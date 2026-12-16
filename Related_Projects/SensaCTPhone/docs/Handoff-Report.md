# SensaCT Phone prototype handoff report

**Baseline date:** December 9, 2026. **Scope:** Android phone app, SensAct controller firmware, and ESP32-C5 UART-to-BLE bridge. This is a source snapshot with a matching archived debug APK. The firmware files are the supplied handoff copies; the images flashed onto the boards were not independently extracted or read back.

## 1. System and expected behavior

```mermaid
flowchart LR
    A[Accessible switch] --> B[SensAct]
    B -->|UART| C[ESP32-C5]
    C -->|BLE| D[SensaCT Phone]
```

| Input | Call state | Expected action |
| --- | --- | --- |
| Short press and release | Single incoming call, ringing | Answer. After the call becomes active, the app requests the phone loudspeaker and checks Android's reported route. |
| Hold for three seconds | Single incoming call, ringing | Reject. The firmware does not also send a short press when the switch is released. |
| Short press and release | Single active call | End the call, subject to the app's post-answer guard. |
| Long press | Active call | Ignore. |
| Press | Live control is off, no eligible call, or the connection is not ready | No call action. If events are subscribed but control is off, they may appear in the app log. |

The board does not carry caller audio and the app does not automatically answer calls. The phone button prototype is separate from the facility's nurse-call system and the earlier environmental-control demos.

## 2. Start from the archived sources

| Component | Source and build inputs |
| --- | --- |
| Android | Android Gradle Plugin **8.1.2**, Gradle wrapper **8.0**, Kotlin **1.9.0**, JDK **17**, Android SDK **34**. `minSdk=30`, `targetSdk=34`, `compileSdk=34`. Application ID `com.example.sensactphone`, `versionName=1.0`, `versionCode=1`. |
| SensAct | Copy or open the entire [`SensactArduinoCode`](../firmware/sensact/SensactArduinoCode/) sketch folder. Use the Arduino AVR/Leonardo target for the ATmega32U4-based controller after confirming the board label. The original firmware archive identifies **IRLib2 2.0.16** and includes the exact [`IRLib2-master.zip`](../firmware/sensact/IRLib2-master.zip) dependency snapshot retained here. |
| ESP32-C5 | Open the [`SensaCT_C5_LongPress`](../firmware/esp32-c5/SensaCT_C5_LongPress/) sketch. The code identifies the board as Stamp C5 and uses the **NimBLE-Arduino 2.x** callback interface. Use an Arduino ESP32 board package that supports the actual C5 board and select its exact profile. The original ESP32 board-core patch, NimBLE patch, and upload preset were not in the uploads. Record the versions that successfully build and flash your bench board. |

The Android archive included IDE state, local SDK paths, Gradle caches, and old build outputs. Those were omitted from source control. The packaged project retains the source, resources, wrapper, and tests. The SensAct GPLv3 license file, [upstream README notice](../firmware/sensact/UPSTREAM-NOTICE.md), and IRLib2 snapshot's bundled notices are retained. [Android build-tool compatibility](https://developer.android.com/build/releases/agp-8-1-0-release-notes) · [NimBLE-Arduino 2.x migration guide](https://h2zero.github.io/NimBLE-Arduino/md_1_8x__to2_8x__migration__guide.html)

## 3. Flash and wire a bench setup

1. Open the SensAct firmware folder in Arduino IDE. Unpack the bundled IRLib2 snapshot in a temporary folder and follow its README to install the component Arduino libraries. Use **Verify** first, then upload to the bench controller with the confirmed board and port. Preserve any existing configuration before flashing. The uploaded archives did not include a verified export of the deployed trigger configuration, so other configured SensAct functions are not reproduced by this handoff.
2. Open and verify the separate C5 sketch in Arduino IDE with the confirmed C5 profile and compatible NimBLE-Arduino 2.x library. Upload to the bench C5. At boot, check its serial monitor for `UART ready on G5 at 9600 baud.`
3. Reproduce the [soldered C5 harness](#31-soldered-c5-harness). The one-way signal is **SensAct `Serial1` TX → C5 GPIO5 RX** through a two-resistor voltage divider. The boards share a ground, and the C5 gets power through a separate series Schottky diode. The C5 sketch does not use a return TX connection.
4. Use the switch input mapped to **logical sensor ID 1**. In the supplied `Sensors.cpp`, ID 1 maps to **`SENSACT_IN3A`** (Arduino **A4**), not to the sensor used in an earlier November copy. Confirm the physical switch jack on the actual controller. The sketch treats samples **above 700** as pressed and samples **below 300** as released. Use the bench unit to verify a short and a long event before testing a real call.

| Link | Interface in these files |
| --- | --- |
| SensAct → C5 | **9600 baud, 8-N-1**. Short event `0xA1`. Long event `0xA2`. |
| C5 advertisement | `SensaCT Phone Control` |
| BLE service UUID | `7d2a0001-9c7d-4c6d-a8c4-6f6e4c534143` |
| BLE notify characteristic UUID | `7d2a0002-9c7d-4c6d-a8c4-6f6e4c534143` |
| BLE payload | ASCII `BUTTON:<counter>` or `LONG:<counter>`. The app resets its sequence tracking for each connection and discards duplicate or stale messages. This is not authentication. |

### 3.1 Soldered C5 harness

The October build notes describe the harness soldered inside the SensAct enclosure and tested with the phone prototype. The two resistors form the **UART voltage divider**. The diode is on the **power feed**. It is not a regulator and is not part of the resistor divider. The C5 board has its own power circuitry. [Stamp-C5 DIP manufacturer pin map and schematic](https://docs.m5stack.com/en/core/Stamp-C5_DIP)

| Path | Soldered connection | C5 pad |
| --- | --- | --- |
| UART input | Actual SensAct `Serial1` TX at J1203 → **12 kΩ** resistor → divider junction. Solder the C5 signal wire to that junction. Solder **22 kΩ** from the same junction to common ground. | **G5 / GPIO5** (UART RX). First pad of the G5–G28 header row as shown on the manufacturer pin map. |
| Power feed | SensAct J1203 **5 V VCC** → **unbanded end** (anode) of **1N5817**. Connect the **banded end** (cathode) to the C5 power wire. | **USB_5V** on the pin map, **USB_IN** on the schematic. Second pad from the GND end of the power-side row. Do not connect this wire to `3V3` or `VBAT`. |
| Common return | SensAct J1203 **GND** → C5 ground. Join the grounded end of the **22 kΩ** resistor to this same ground. | **GND**, the end pad next to `USB_5V` on the power-side row. |
| C5 transmit | No return UART wire was installed for this prototype. | **G6 / GPIO6** is unused by this UART connection. |

```mermaid
flowchart TD
    TX["SensAct UART TX"] --> R1["12 kΩ"] --> TAP["Solder joint"] --> RX["C5 G5 / RX"]
    TAP --> R2["22 kΩ"] --> GND["Common GND"]
    VCC["SensAct 5 V"] --> D["1N5817 · band toward C5"] --> PWR["C5 USB_5V"]
```

The nominal divider result is **3.24 V** at G5 for a **5.00 V** UART high, calculated as `5 × 22 ÷ (12 + 22)`. That is a calculation, not a measurement from the installed prototype. The diode band marks the cathode. [Vishay 1N5817 datasheet](https://www.vishay.com/docs/88525/1n5817.pdf)

Use the **printed pad labels and the manufacturer pin map** rather than a left/right instruction: the mounting view and solder-side view are mirrored. Exact **J1203 connector cavity numbers** and the as-installed wire colors were not verified from a photo or matching SensAct schematic. Identify J1203 by the **actual SensAct signals** `TX`, `5 V VCC`, and `GND`; a Bluetooth header label may describe the plug-in module's side. The wiring for the earlier Wio/Alexa receiver is not a substitute. For a new bench harness, verify the ground, diode orientation, and divider output before attaching G5 or closing the enclosure.

## 4. Build and configure Android

1. Open [`android/`](../android/) as the Android Studio project. Set the Gradle JDK to 17, install SDK 34 and sync the project. Use **Build → Generate/Build APK(s)**, or use the project wrapper from that directory:

   ```text
   Windows PowerShell: .\gradlew.bat assembleDebug
   macOS/Linux:        ./gradlew assembleDebug
   ```

   The standard output is `app/build/outputs/apk/debug/app-debug.apk`. A rebuild on another machine may have a different debug signature and checksum. If an in-place install fails, keep the known-good APK and note Android's error before uninstalling anything. [Android build instructions](https://developer.android.com/build/building-cmdline#build_apk)
2. Install on a test phone first. In **Setup**, request the **default Phone role**. Allow app notifications where prompted. Contact access is optional for basic call control; the app uses it to display saved caller information when allowed.
3. Turn on Bluetooth and tap **Scan for SensaCT C5**. On Android 11, allow the app's scan permission and enable Location for the scan if prompted. Select your C5 and wait for the app to show that BLE notifications are on. In the app log, check that a switch press is seen before enabling live control.
4. Turn **Call control ON**. Place a test call from another phone. After disconnects, reconnect the same C5 and verify control is on again. If removing the prototype from a test handset, restore its previous default Phone app in Android settings.

## 5. Verification and release record

The supplied `app-debug.apk` is **byte-for-byte identical** to the debug APK inside the uploaded Android project archive at `app/build/outputs/apk/debug/app-debug.apk`.

```text
SHA-256  83032a403c164f05b4f10a9418f6ad9b4a6fa3c9a89607381ee81bfbe67ef26d
Size     11824967 bytes
```

This links the binary to the supplied archive, not to an independent clean rebuild. The reported Android 11 emulator ringing and locked-screen checks passed, and the maintainer reported the real Moto G Power crash was fixed after the update. Do not infer that every test below has already passed.

| Regression check | Pass condition |
| --- | --- |
| Ring with the app in front, backgrounded, and the screen locked | Incoming-call UI behaves as expected. No crash in Logcat. |
| Short press during ringing | The call answers once. Android confirms the intended audio route. |
| Hold for three seconds while ringing | The call rejects once. Releasing the switch does not fire a second action. |
| Short press during a stable active call | The call ends once. Verify that the immediate post-answer guard avoids an accidental hang-up. |
| BLE disconnect and reconnect | A disconnected C5 cannot act on calls. After reconnecting, verify the app state and re-enable live control as needed. |
| Repeat on deployment hardware | Verify the entire switch → SensAct → C5 → app chain on a **Moto G Power, Android 11/API 30**. Testing on a Galaxy S25 is supplemental. |

For a local check of the pure Kotlin button parser and policy, run this from the [`android/`](../android/) directory with `kotlinc` and Java installed:

```sh
kotlinc app/src/main/java/com/example/sensactphone/ButtonPolicy.kt tests/ButtonPolicyTest.kt -include-runtime -d policy-tests.jar
java -jar policy-tests.jar
```

Keep the matching APK and checksum together as release artifacts. The source branch should not contain APKs, keystores, local SDK paths, patient logs, or deployment-specific trigger exports. Use test contacts and calls when sharing verification output. Suggested tag after maintainer review: `prototype-2026-12`. [GitHub release documentation](https://docs.github.com/en/repositories/releasing-projects-on-github)
