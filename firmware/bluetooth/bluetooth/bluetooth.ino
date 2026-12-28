// PE32C Bluetooth starter. Advertises the update service and prints the device key on serial.
// Not for ESP32-S2, which has no Bluetooth radio.
#include <BLEDevice.h>
#include "PE32C_OTA_BLE.h"

Pe32cBleOta ota;
String name;

void setup() {
  Serial.begin(115200);
  uint64_t mac = ESP.getEfuseMac();
  char buf[16];
  snprintf(buf, sizeof buf, "PE32C-%04X", (unsigned)(mac >> 32) & 0xffff);
  name = buf;
  ota.begin(name);
}

void loop() {
  ota.handle();
  static uint32_t last = 0;
  if (millis() - last > 5000) {
    last = millis();
    Serial.printf("%s  device key %s\n", name.c_str(), ota.key().c_str());
  }
  delay(10);
}
