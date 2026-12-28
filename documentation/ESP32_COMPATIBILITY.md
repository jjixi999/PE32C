# ESP32 compatibility

| Chip | USB OTG | Wi-Fi OTA | BLE OTA | Bluetooth Classic | Bootloader offset |
|---|---|---|---|---|---|
| ESP32 | yes (UART bridge) | yes | yes | accepted | 0x1000 |
| ESP32-S2 | yes | yes | no radio | no | 0x1000 |
| ESP32-S3 | yes | yes | yes | no | 0x0 |
| ESP32-C3 | yes | yes | yes | no | 0x0 |
| ESP32-C6 | yes | yes | yes | no | 0x0 |

"yes" means supported by design. None is verified on hardware yet. C2, C5, H2, P4 and ESP8266 are refused.

- USB bridges: CP210x, CH340/CH9102, FTDI, PL2303, and native USB (CDC / USB-Serial-JTAG).
- Bluetooth Classic firmware is updated through the BLE service, so it must include it.
- Flashing uses the ROM bootloader without compression or a RAM stub: expect roughly 1-2 minutes
  per MB at 115200. A higher speed can be chosen in Settings.
- Boards with Secure Boot or flash encryption: refused on S3/C3/C6. **On classic ESP32 and S2
  this is not detected**, so do not flash such a board.
- Native-USB boards re-enumerate on reset and may need BOOT held. The ROM watchdog is not
  disabled, so if a native-USB flash drops part-way, use the board's UART port.
- Wireless updates replace only the application. To change partitions or bootloader, use USB.
- Power: a board with Wi-Fi active can draw more than some phones supply over OTG.
