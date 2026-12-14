// ===== out_names.h — user names for OUT1-OUT4 (ADR-0021) =====
// What each switched output feeds differs per bike (fog, grips, a heated seat...), so the
// outputs are generic OUT1-OUT4 and the rider names them. Default "Relay <n>". The names are
// kept in NVS (namespace "out", keys "n1"-"n4"), survive reboot/OTA, and reach the app over
// BLE (OUTPUT NAMES characteristic, ble_proto.h). Same rules as the bike name (UTF-8, no
// control characters, no leading/trailing space) but up to 34 bytes: 17 Cyrillic letters.
//
// Each output also has an icon, one of a small fixed set (keys "i1"-"i4"): the ESP only stores
// the number, the app draws it. 0 = generic switch (default).
//
// Names and icons are labels only: what an output does (engine-only, shed order...) is still
// the load manager's fixed per-relay policy until the rest of ADR-0021 lands.
#pragma once

#include <Arduino.h>
#include "loads.h"

class OutputNames {
public:
  static constexpr uint8_t COUNT = 4;    // OUT1-OUT4 = relay index 1-4

  void begin();                          // load saved names (invalid ones fall back)

  // out = 1-4. Null for anything else.
  const char* get(uint8_t out) const;
  bool set(uint8_t out, const char* name);   // false = bad output or invalid name
  void reset(uint8_t out);                   // back to "Relay <out>"

  // Icons: 0 switch, 1 fog lights, 2 heated grips, 3 heated seat, 4 charging, 5 aux lights.
  static constexpr uint8_t ICON_COUNT = 6;
  uint8_t icon(uint8_t out) const;           // 0 for a bad output
  bool setIcon(uint8_t out, uint8_t icon);   // false = bad output or icon
  static const char* iconName(uint8_t icon); // "switch", "fog"... ("?" if out of range)
  static int iconFromName(const char* tok);  // name or digit -> 0-5, -1 if unknown

  // Bumped on every change, so the BLE link knows when to re-publish.
  uint32_t version() const { return version_; }

  // Behaviour (ADR-0026): kept here in NVS ("c1"-"c4", plus "lw" = last wanted outputs) and
  // applied to the load manager (Loads.cfg). begin() loads them; call it after Loads.begin().
  OutCfg cfg(uint8_t out) const;                               // out = 1-4
  bool setCfg(uint8_t out, const OutCfg& c, const char** err = nullptr);
  void resetCfg(uint8_t out);                                  // back to the firmware default
  uint32_t cfgVersion() const { return cfgVersion_; }          // bumped on every cfg change
  void saveLastWanted(uint8_t mask);                           // at the end of a key-on session

  // Output number (1-4) whose name matches tok (case-insensitive), or 0.
  uint8_t find(const char* tok) const;

private:
  char     names_[COUNT][35] = { { 0 } };   // bleproto::OUT_NAME_MAX_BYTES + 1
  uint8_t  icons_[COUNT] = { 0 };
  uint32_t version_ = 1;
  uint32_t cfgVersion_ = 1;
};

extern OutputNames OutNames;
