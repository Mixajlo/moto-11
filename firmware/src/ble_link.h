// ===== ble_link.h — BLE GATT server for the moto-11 app (ADR-0025) =====
// One service, two characteristics so far:
//   STATUS   read + notify: the 16-byte snapshot in ble_proto.h (state, Vbus, outputs, crash)
//   COMMAND  write: rider intents (set OUT1-OUT4 wanted, cancel crash, rename bike/outputs)
//   NAMES    read + notify: the OUT1-OUT4 names (out_names.h), joined by newlines
// Both need an encrypted, authenticated (passkey) link: the phone asks for the PIN in
// BLE_PASSKEY (secrets.h) once, then stays bonded. Reserved for later in the same service:
// CrashFlag, EventRead, EventAck, Config (ADR-0006).
//
// Threading: NimBLE callbacks run in the BLE host task. They only queue work; update(),
// called from loop(), applies commands, logs and sends notifications, so the relays,
// loads and console are still touched from one task only.
#pragma once

#include <Arduino.h>

// Default bike name until it is renamed (app or console `ble name`). Builders can also set it
// per build: -D BIKE_NAME=\"...\" in platformio.ini. Not the WiFi/OTA hostname (DEVICE_NAME).
#ifndef BIKE_NAME
#define BIKE_NAME "moto11"
#endif

class BleLink {
public:
  // defaultName = BIKE_NAME; a name saved in NVS (rename) takes precedence.
  void begin(const char* defaultName);
  void update();                 // call every loop()

  bool     started() const { return started_; }
  uint8_t  connected() const;    // links open right now
  int      bonds() const;        // phones/tablets remembered
  bool     clearBonds();         // forget every bonded device (needs re-pairing)

  // The bike's name: BLE device name + what the app shows. Persisted in NVS.
  const char* name() const { return name_; }
  bool     setName(const char* n);   // false = invalid (see bleproto::validName)
  void     resetName();              // back to the build default
  void     printTo(void (*outln)(const char*)) const;   // console `ble`

  // Counters for the console.
  uint32_t notifies = 0;
  uint32_t commands = 0;
  uint32_t rejected = 0;

private:
  void sendStatus(uint32_t now);
  void applyName();

  bool     started_    = false;
  uint32_t lastBuild_  = 0;
  uint32_t lastNotify_ = 0;
  uint8_t  last_[16]   = { 0 };
  bool     haveLast_   = false;
  char     name_[19]   = { 0 };   // bleproto::NAME_MAX_BYTES + 1
  char     defName_[19] = { 0 };
};

extern BleLink Ble;
