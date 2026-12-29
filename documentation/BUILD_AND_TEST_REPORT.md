# Build and test report (29 December 2026)

## Summary
| Item | Result |
|---|---|
| Android APK (debug and release) | Builds in GitHub Actions. |
| Unit tests (20) and build server tests (3) | Pass in GitHub Actions. |
| Starter firmware, 14 chip/kind combinations | Compiles in GitHub Actions (Arduino-ESP32 3.1.3). |
| App running on a phone | **Not tested.** |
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
On a phone and real boards: install and open the app, USB flash, Wi-Fi update, BLE update,
a wrong-key attempt, and a cable pulled mid-flash. Set up a permanent release signing key.

No independent code review was completed.
