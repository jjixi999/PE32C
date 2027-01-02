// PE32C Control firmware: live pin control and receive-only Wi-Fi/BLE monitoring over USB serial.
// One command per line; every reply is a line starting with '@' followed by JSON.
#include <WiFi.h>
#include <Preferences.h>
#if CONFIG_IDF_TARGET_ESP32S2
#define HAS_BLE 0  // no Bluetooth radio, and the macro below is not defined there
#else
#define HAS_BLE 1
#include <BLEDevice.h>
#endif

// Only pins that are safe to drive: flash, PSRAM, USB and the serial console are left out.
#if CONFIG_IDF_TARGET_ESP32
const int PINS[] = {2, 4, 5, 12, 13, 14, 15, 18, 19, 21, 22, 23, 25, 26, 27, 32, 33, 34, 35, 36, 39};
bool inputOnly(int p) { return p >= 34; }
bool hasAdc(int p) { return p >= 32; }  // ADC1 only: ADC2 clashes with Wi-Fi
const char *CHIP = "esp32";
#elif CONFIG_IDF_TARGET_ESP32S2
const int PINS[] = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 21, 33, 34, 35, 36, 37, 38};
bool inputOnly(int p) { return false; }
bool hasAdc(int p) { return p <= 10; }
const char *CHIP = "esp32s2";
#elif CONFIG_IDF_TARGET_ESP32S3
const int PINS[] = {1, 2, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 21, 38, 39, 40, 41, 42, 47, 48};
bool inputOnly(int p) { return false; }
bool hasAdc(int p) { return p <= 10; }
const char *CHIP = "esp32s3";
#elif CONFIG_IDF_TARGET_ESP32C3
const int PINS[] = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
bool inputOnly(int p) { return false; }
bool hasAdc(int p) { return p <= 4; }
const char *CHIP = "esp32c3";
#elif CONFIG_IDF_TARGET_ESP32C6
const int PINS[] = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 15, 18, 19, 20, 21, 22, 23};
bool inputOnly(int p) { return false; }
bool hasAdc(int p) { return p <= 6; }
const char *CHIP = "esp32c6";
#endif
const int COUNT = sizeof(PINS) / sizeof(PINS[0]);

enum { M_OFF, M_IN, M_PULLUP, M_OUT, M_PWM, M_ADC };  // plain names collide with Arduino macros
const char *MODES[] = {"off", "in", "pullup", "out", "pwm", "adc"};
uint8_t mode[COUNT], level[COUNT], duty[COUNT];

int indexOf(int pin) {
  for (int i = 0; i < COUNT; i++)
    if (PINS[i] == pin) return i;
  return -1;
}

bool apply(int i, int m) {  // int: Arduino puts prototypes above the enum
  int p = PINS[i];
  if (inputOnly(p) && (m == M_OUT || m == M_PWM || m == M_PULLUP)) return false;
  if (m == M_ADC && !hasAdc(p)) return false;
  if (mode[i] == M_PWM) ledcDetach(p);
  mode[i] = m;
  level[i] = 0;
  duty[i] = 0;
  if (m == M_OUT) { pinMode(p, OUTPUT); digitalWrite(p, LOW); }
  else if (m == M_PULLUP) pinMode(p, INPUT_PULLUP);
  else if (m == M_PWM) {
    if (!ledcAttach(p, 5000, 8)) { mode[i] = M_OFF; pinMode(p, INPUT); return false; }
    ledcWrite(p, 0);
  } else pinMode(p, INPUT);
  return true;
}

String quoted(const String &s) {
  String out = "\"";
  for (unsigned i = 0; i < s.length(); i++) {
    char c = s[i];
    if (c == '"' || c == '\\') { out += '\\'; out += c; }
    else if ((uint8_t)c >= 32) out += c;
  }
  return out + "\"";
}

void error(const char *m) { Serial.printf("@{\"t\":\"err\",\"m\":\"%s\"}\n", m); }

void info() {
  Serial.printf("@{\"t\":\"info\",\"fw\":\"PE32C_CONTROL_V1\",\"chip\":\"%s\",\"flash\":%u,\"ble\":%s,\"pins\":[", CHIP,
                (unsigned)ESP.getFlashChipSize(), HAS_BLE ? "true" : "false");
  for (int i = 0; i < COUNT; i++)
    Serial.printf("%s{\"n\":%d,\"c\":\"I%s%s\"}", i ? "," : "", PINS[i], inputOnly(PINS[i]) ? "" : "OP", hasAdc(PINS[i]) ? "A" : "");
  Serial.println("]}");
}

void state() {
  Serial.printf("@{\"t\":\"state\",\"up\":%lu,\"heap\":%u,\"temp\":%.1f,\"pins\":[", millis() / 1000,
                (unsigned)ESP.getFreeHeap(), temperatureRead());
  for (int i = 0; i < COUNT; i++) {
    int v = mode[i] == M_ADC ? analogRead(PINS[i]) : mode[i] == M_PWM ? duty[i] : mode[i] == M_OUT ? level[i]
            : mode[i] == M_OFF ? 0 : digitalRead(PINS[i]);
    Serial.printf("%s{\"n\":%d,\"m\":\"%s\",\"v\":%d}", i ? "," : "", PINS[i], MODES[mode[i]], v);
  }
  Serial.println("]}");
}

// Passive scan: the radio only listens.
void scanWifi() {
  int n = WiFi.scanNetworks(false, true, true, 120);
  if (n < 0) return error("Wi-Fi scan failed");
  Serial.print("@{\"t\":\"wifi\",\"nets\":[");
  for (int i = 0; i < n && i < 30; i++)
    Serial.printf("%s{\"s\":%s,\"r\":%d,\"c\":%d,\"o\":%s}", i ? "," : "", quoted(WiFi.SSID(i)).c_str(), (int)WiFi.RSSI(i),
                  (int)WiFi.channel(i), WiFi.encryptionType(i) == WIFI_AUTH_OPEN ? "true" : "false");
  Serial.println("]}");
  WiFi.scanDelete();
}

void scanBle() {
#if HAS_BLE
  static bool ready = false;
  if (!ready) { BLEDevice::init(""); ready = true; }
  BLEScan *scan = BLEDevice::getScan();
  scan->setActiveScan(false);
  BLEScanResults *found = scan->start(2, false);
  Serial.print("@{\"t\":\"ble\",\"devs\":[");
  for (int i = 0; i < found->getCount() && i < 30; i++) {
    BLEAdvertisedDevice d = found->getDevice(i);
    Serial.printf("%s{\"a\":%s,\"n\":%s,\"r\":%d}", i ? "," : "", quoted(String(d.getAddress().toString().c_str())).c_str(),
                  quoted(String(d.getName().c_str())).c_str(), d.getRSSI());
  }
  Serial.println("]}");
  scan->clearResults();
#else
  error("This chip has no Bluetooth radio");
#endif
}

void save() {
  Preferences p;
  p.begin("pe32cctl", false);
  p.putBytes("mode", mode, COUNT);
  p.putBytes("level", level, COUNT);
  p.putBytes("duty", duty, COUNT);
  p.end();
}

void restore() {
  Preferences p;
  p.begin("pe32cctl", true);
  uint8_t m[COUNT] = {0}, l[COUNT] = {0}, d[COUNT] = {0};
  bool ok = p.getBytes("mode", m, COUNT) == COUNT && p.getBytes("level", l, COUNT) == COUNT && p.getBytes("duty", d, COUNT) == COUNT;
  p.end();
  for (int i = 0; ok && i < COUNT; i++) {
    if (m[i] == M_OFF || m[i] > M_ADC || !apply(i, m[i])) continue;
    if (m[i] == M_OUT) digitalWrite(PINS[i], level[i] = l[i]);
    if (m[i] == M_PWM) ledcWrite(PINS[i], duty[i] = d[i]);
  }
}

void handle(const String &line) {
  char cmd[12] = "", word[12] = "";
  int pin = -1;
  sscanf(line.c_str(), "%11s %d %11s", cmd, &pin, word);
  String c = cmd;
  if (c == "info") return info();
  if (c == "state") return state();
  if (c == "wifi") return scanWifi();
  if (c == "ble") return scanBle();
  if (c == "save") { save(); return state(); }
  if (c == "off") {
    for (int i = 0; i < COUNT; i++)
      if (mode[i] != M_OFF) apply(i, M_OFF);
    return state();
  }
  int i = indexOf(pin);
  if (i < 0) return error("Unknown command or pin");
  if (c == "mode") {
    for (int m = M_OFF; m <= M_ADC; m++)
      if (String(word) == MODES[m]) return apply(i, m) ? state() : error("This pin cannot do that");
    return error("Unknown mode");
  }
  int value = atoi(word);
  if (c == "set" && mode[i] == M_OUT) { digitalWrite(pin, level[i] = value ? 1 : 0); return state(); }
  if (c == "pwm" && mode[i] == M_PWM) { ledcWrite(pin, duty[i] = constrain(value, 0, 255)); return state(); }
  error("Set the pin mode first");
}

String buffer;

void setup() {
  Serial.begin(115200);
  WiFi.mode(WIFI_STA);
  restore();
}

void loop() {
  while (Serial.available()) {
    char c = Serial.read();
    if (c == '\n') {
      buffer.trim();
      if (buffer.length()) handle(buffer);
      buffer = "";
    } else if (buffer.length() < 64) buffer += c;
  }
  delay(2);
}
