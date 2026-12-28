# Build and test report (28 December 2026)

## Summary
| Item | Result |
|---|---|
| Android APK | **Not built.** No Android SDK; Google's Maven repository was blocked. |
| Android (UI, USB, BLE, Wi-Fi classes) | **Never compiled.** Syntax pass with kotlinc found no grammar errors; types against Android APIs unchecked. |
| ESP32 sketches and update libraries | **Never compiled.** No Arduino core available. |
| Android-free logic | Compiled with Kotlin 2.0.21; 20 JUnit tests pass. |
| Build server | 3 Python tests pass with a stand-in compiler. |
| App build client ↔ server ↔ flash planner | One end-to-end run passed with a stand-in compiler. |
| Physical ESP32 (USB, Wi-Fi OTA, BLE OTA) | **Not tested.** |

## What the tests cover
ZIP traversal, corruption and non-ZIP input; originals left unchanged; workflow accept/reject;
evidence ignoring comments, strings and file names; board and radio limits; missing files;
partition and image checks; flash plans; the ROM serial protocol for all five chips against a
**simulated** bootloader, including a corrupted write; Wi-Fi OTA success, rollback and wrong key
against a mock device; BLE OTA with lost packets against a mock device.

Simulators were written from the same understanding as the code, so they show internal
consistency, not that real chips behave this way.

## Run them
    tools/run_tests.sh
    python3 -B tests/test_build_server.py

## Still to do
1. Run the GitHub Actions workflow; fix whatever the first compile reports.
2. On hardware: USB flash, Wi-Fi update, BLE update, a wrong-key attempt, and a cable pulled mid-flash.

No independent code review was completed: the reviewer run stopped at a usage limit.
