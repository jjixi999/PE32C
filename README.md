# PE32C: Phone to ESP32 Configuration

**Put firmware on an ESP32 using only your Android phone.** By USB cable, over Wi-Fi, or over Bluetooth LE.
Configure • Connect • Control

## Trademark and attribution

Created by Claude. Designed by ChatGPT. Owner and credited author: **Shan Yamiguchi**.

### [⬇ Download the app and ready-made firmware](../../releases)

> **Preview release. Please read this first.** The app compiles and its logic passes automated tests
> against *simulated* devices. It has **not yet been tried on a physical ESP32**. Start with a spare
> board, and please [report what happens](../../issues), whether it works or not.

## New in 1.1
- **Built-in firmware:** connect the board and tap a button. The right file for your chip is picked for you.
- **Control:** see every usable pin, what is active on it, and switch it live (input, output, PWM, analog) over USB.
- **ESP32 RF monitor:** 2.4 GHz Wi-Fi channel chart, signal history and nearby Bluetooth LE devices. Receive only; it is not a spectrum analyser.
- A larger progress bar while flashing, a **Copy log** button, and **View / edit files** for imported packages.

For Control or RF monitor: **USB OTG → Connect ESP32 → Built-in firmware: Control + RF monitor → Flash Firmware**, then open the screen and tap Connect.

## Contents
[What you need](#what-you-need) · [Install](#1-install-the-app) · [USB](#2-first-flash-over-usb) ·
[Wi-Fi](#3-update-over-wi-fi) · [Bluetooth](#4-update-over-bluetooth) · [Your own project](#5-use-your-own-project) ·
[Boards](#supported-boards) · [Troubleshooting](#troubleshooting) · [Source](#for-developers)

## What you need
- Android 8.0 or newer.
- An ESP32, ESP32-S2, S3, C3 or C6 board.
- For the first flash: an OTG adapter (or USB-C to board cable) and a **data** cable. Charge-only cables do not work.
- A computer only if you want to compile your own source code. The ready-made firmware needs none.

## 1. Install the app
1. On your phone, open [Releases](../../releases) and download `PE32C-1.0.apk`.
2. Tap the file and allow "install unknown apps" for your browser or file manager.
3. If an older PhoneESP32 is installed and installation fails, uninstall it first. That erases its data,
   so export your projects before you do.

## 2. First flash over USB
This works on every supported board and is also how you recover one.

**Pick the right file** from the release. Names look like `pe32c-<kind>-<chip>.zip`:

| kind | what it does |
|---|---|
| `usb` | prints a heartbeat, to check that flashing works |
| `wifi` | adds wireless updates over Wi-Fi |
| `bluetooth` | adds wireless updates over Bluetooth LE |

`<chip>` is your board: `esp32`, `esp32s2`, `esp32s3`, `esp32c3` or `esp32c6`. It is usually printed on the metal module.
If the board's only USB socket is wired to the chip itself (no CP210x or CH340 chip, common on C3 and S3 mini boards),
take the file ending in **`-native-usb`**, or the serial monitor stays empty.

**Do not unzip these files.** The app imports the ZIP directly.

1. Plug the board into the phone.
2. Open **USB OTG**, tap **Connect ESP32**, and allow USB access.
3. Tap **Import ZIP** and choose the file.
4. Check the chip shown under *Project inspection*, then tap **Flash Firmware**.
5. Wait for **Completed**. It means the chip's checksum of what was written matches the file.
   Flashing takes roughly 1-2 minutes per MB at the default speed.

If it will not connect: **hold BOOT, tap RESET (EN), release BOOT**, then try again.

## 3. Update over Wi-Fi
1. Flash `pe32c-wifi-<chip>.zip` once over USB.
2. With the board still plugged in, open **Settings → Serial monitor**. Every 5 seconds it prints the board's
   name, address and **device key**. Write the key down.
3. In your phone's Wi-Fi settings join `PE32C-xxxx`. The password is the device key.
   If the phone warns there is no internet, stay connected.
4. In the app open **Wi-Fi**, enter `192.168.4.1`, tap **Connect**, and type the device key.
5. **Import ZIP**, then **Install over Wi-Fi (OTA)**.

To have the board join your home network instead, fill in `WIFI_SSID` and `WIFI_PASSWORD` in
[`wifi.ino`](firmware/wifi/wifi/wifi.ino) and build it. Then use **Search for devices**, or the address printed on serial.

## 4. Update over Bluetooth
Not available on ESP32-S2, which has no Bluetooth.
1. Flash `pe32c-bluetooth-<chip>.zip` once over USB.
2. Read the device key in **Settings → Serial monitor**.
3. Open **Bluetooth**, tap **Search for devices**, and tap your board (marked ★). Allow the permissions.
4. Enter the device key, **Import ZIP**, then **Install over Bluetooth**.

Bluetooth is much slower than USB or Wi-Fi. Keep the phone near the board.

## 5. Use your own project

### Keep wireless updates working
Copy [`PE32C_OTA_WiFi.h`](firmware/wifi/wifi/PE32C_OTA_WiFi.h) or
[`PE32C_OTA_BLE.h`](firmware/bluetooth/bluetooth/PE32C_OTA_BLE.h) next to your sketch and call it, as in the starter sketches:

```cpp
#include <WiFi.h>
#include "PE32C_OTA_WiFi.h"

Pe32cWifiOta ota;

void setup() {
  Serial.begin(115200);
  WiFi.mode(WIFI_STA);
  String key = Pe32cWifiOta::deviceKey();
  WiFi.softAP("my-board", key.c_str());
  ota.begin("my-board", key);
  Serial.println("device key: " + key);
}

void loop() {
  ota.handle();   // call often; avoid long delay()
  // your code here
}
```

If you install firmware without it, the next update needs the USB cable. The app warns you first.

### Compile it
Phones have no ESP32 compiler. ZIPs that already contain binaries install directly. To compile **source code**,
run the small build server on a computer on the same network:

```bash
# Python 3, plus the tool your project uses: arduino-cli, PlatformIO or ESP-IDF
git clone https://github.com/jjixi999/PE32C
cd PE32C
python3 tools/pe32c_build_server.py
```

It prints a key. In the app open **Settings → Build environment**, enter `http://<computer-ip>:8532` and the key,
tap **Check build server**, then import your ZIP and tap **Build Firmware**.

For Arduino projects, install the core first:

```bash
arduino-cli core update-index --additional-urls https://espressif.github.io/arduino-esp32/package_esp32_index.json
arduino-cli core install esp32:esp32 --additional-urls https://espressif.github.io/arduino-esp32/package_esp32_index.json
```

Building runs code from the project on your computer, so only build projects you trust.
More on accepted ZIP layouts: [Firmware import](documentation/FIRMWARE_IMPORT.md).

## Other tools in the app
Under **Settings → Developer tools**: project manager and code editor, serial monitor, BLE explorer,
Wi-Fi scanner and web dashboard, simulated GPIO, IoT dashboard, sensors, RF monitor (receive only),
repeater/hotspot check.

## Supported boards
| Chip | USB | Wi-Fi update | Bluetooth LE update |
|---|---|---|---|
| ESP32 | yes | yes | yes |
| ESP32-S2 | yes | yes | no radio |
| ESP32-S3 / C3 / C6 | yes | yes | yes |

"yes" means designed for, not yet confirmed on hardware. ESP8266, ESP32-C2, C5, H2 and P4 are refused.
**Do not flash boards with Secure Boot or flash encryption**; on classic ESP32 and S2 the app cannot detect it.
Details: [Compatibility](documentation/ESP32_COMPATIBILITY.md).

## Troubleshooting
| Problem | Try |
|---|---|
| No device appears | Use a data cable; reseat the OTG adapter; check that OTG is enabled on phones that have that switch |
| Cannot connect | Hold BOOT, tap RESET, release BOOT |
| Board keeps disconnecting | Use a powered USB hub; phones supply limited power |
| Flash fails part-way | Lower the speed to 115200 in Settings; prefer the board's UART port over native USB |
| Serial monitor is empty | Use the `-native-usb` file if the board has no USB-serial chip |
| Wi-Fi will not connect | Join the board's network first; turn off mobile data if the phone keeps using it |
| "wrong key" | Copy the key from the serial monitor again |
| ★ not shown in Bluetooth | The board is not running the PE32C Bluetooth firmware; flash it over USB |

## Security notes
Wi-Fi updates and the build server use plain HTTP, so use a network you trust. Updates require the device key,
but the firmware itself is not encrypted in transit. Keep your device key private.

## Get help or contribute
Open an [issue](../../issues) with your phone model, Android version, board, the file you used, and the text from
the app's **Log** panel. Remove your device key and Wi-Fi password first. Reports of boards that **work** are just as useful.
Pull requests are welcome.

## For developers
- `app/` Android app (Kotlin, Jetpack Compose). `core/` holds the Android-free logic.
- `firmware/` starter sketches and update libraries. `tools/` build server, test runner, artwork script.
- Build: JDK 17 and the Android SDK, then `./gradlew assembleDebug`.
- Test: `./gradlew testDebugUnitTest` and `python3 -B tests/test_build_server.py`.
- GitHub Actions builds the APKs and the starter firmware on every push.

## Responsible use
Only install firmware on hardware you own or are allowed to modify. This project has no jamming or
deauthentication features and will not accept them.

## License
[MIT](LICENSE). USB serial support by [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android) (MIT).
Provided as is, without warranty.
