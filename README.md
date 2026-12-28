# PE32C: Phone to ESP32 Configuration

Android app that installs firmware on ESP32 boards from your phone: over **USB OTG**, **Wi-Fi (OTA)**
or **Bluetooth LE**. Configure • Connect • Control.

> **Status: preview.** The validation, flashing and update logic is tested against simulated devices.
> Nothing has been tested on a physical ESP32 yet. See `documentation/BUILD_AND_TEST_REPORT.md`.

## Get the APK
Push this project to GitHub. The **Build PE32C** workflow (Actions tab) runs the tests and builds:
- `PE32C-apks`: the installable APK. On `main` it is also published under Releases.
- `firmware-*`: ready-to-import ZIPs of the starter firmware for each board.

Or build locally with JDK 17 and the Android SDK: `./gradlew assembleDebug`.
Install the APK on Android 8.0 or newer and allow installing from that source.

## First use
**USB OTG** (any ESP32, also the recovery path)
1. Connect the board with an OTG adapter and a data cable.
2. USB OTG → Connect ESP32 → Import ZIP → (Build) → Flash Firmware.
3. If it will not connect: hold BOOT, tap RESET, release BOOT.

If your board has only the chip's own USB socket (no CP210x or CH340), use the `-native-usb` ZIPs,
or the serial monitor will stay empty.

**Wi-Fi**
1. Once, over USB: flash `pe32c-wifi-<chip>.zip`.
2. Settings → Developer tools → Serial monitor shows the device name and **device key**.
3. Join the `PE32C-xxxx` Wi-Fi network (password = device key).
4. Wi-Fi → address `192.168.4.1` → Connect → enter the key → Import ZIP → Install.

**Bluetooth**
1. Once, over USB: flash `pe32c-bluetooth-<chip>.zip`, and read the device key from the serial monitor.
2. Bluetooth → Search → tap the ★ board → enter the key → Import ZIP → Install.

## Source projects
Android has no ESP32 compiler. To install source code, run the build server on a computer
on the same network and enter its address and key in Settings:

    python3 tools/pe32c_build_server.py

It needs arduino-cli (with the esp32 core), PlatformIO, or ESP-IDF, matching your project.
ZIPs that already contain binaries need no server.

## Also included
The earlier PhoneESP32 tools are under Settings → Developer tools: projects and code editor,
serial monitor, BLE explorer, Wi-Fi scanner, simulated GPIO, dashboard, sensors, RF monitor.

## Layout
`app/` Android app (`core/` is Android-free logic) • `firmware/` starter sketches and update
libraries • `tools/` build server, tests runner, artwork script • `tests/` server tests •
`documentation/`

## Responsible use
Only install firmware on hardware you own or are allowed to modify. No jamming or deauthentication.
