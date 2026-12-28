// Minimal first firmware for checking USB OTG installation: prints a heartbeat.
void setup() {
  Serial.begin(115200);
}

void loop() {
  Serial.printf("PE32C USB test: %lu s, chip %s\n", millis() / 1000, ESP.getChipModel());
  delay(1000);
}
