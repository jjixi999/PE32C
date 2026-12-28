// PE32C Wi-Fi starter. Creates an access point, or joins your network if you fill in the
// two lines below. The device key (also the access point password) is printed on serial.
#include <WiFi.h>
#include "PE32C_OTA_WiFi.h"

const char *WIFI_SSID = "";      // your network name, or leave empty
const char *WIFI_PASSWORD = "";  // your network password

Pe32cWifiOta ota;
String key, name;

void setup() {
  Serial.begin(115200);
  WiFi.mode(WIFI_STA);  // the radio must be on before random numbers are truly random
  key = Pe32cWifiOta::deviceKey();
  uint8_t mac[6];
  WiFi.macAddress(mac);
  char buf[16];
  snprintf(buf, sizeof buf, "PE32C-%02X%02X", mac[4], mac[5]);
  name = buf;

  bool joined = false;
  if (strlen(WIFI_SSID) > 0) {
    WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
    for (int i = 0; i < 40 && WiFi.status() != WL_CONNECTED; i++) delay(500);
    joined = WiFi.status() == WL_CONNECTED;
  }
  if (!joined) {
    WiFi.mode(WIFI_AP);
    WiFi.softAP(name.c_str(), key.c_str());
  }
  ota.begin(name, key);
}

void loop() {
  ota.handle();
  static uint32_t last = 0;
  if (millis() - last > 5000) {
    last = millis();
    String ip = WiFi.getMode() == WIFI_AP ? WiFi.softAPIP().toString() : WiFi.localIP().toString();
    Serial.printf("%s  address %s  device key %s\n", name.c_str(), ip.c_str(), key.c_str());
  }
  delay(2);
}
