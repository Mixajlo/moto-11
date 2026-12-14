// ===== out_names.cpp — see out_names.h (ADR-0021) =====
#include "out_names.h"

#include <Preferences.h>
#include <string.h>

#include "ble_proto.h"
#include "log.h"

OutputNames OutNames;

namespace {
const char* NVS_NS = "out";

void keyFor(uint8_t out, char* key) { snprintf(key, 4, "n%u", out); }

bool valid(const char* s) {
  return s && bleproto::validName(reinterpret_cast<const uint8_t*>(s), strlen(s), bleproto::OUT_NAME_MAX_BYTES);
}

// One byte per output in NVS: bit0 engineOnly, bit1 shed, bit2 crank, bit3-4 keyOn, bit5 hold,
// bit7 = 1 (marks a stored value; 0x00 is never written).
uint8_t packCfg(const OutCfg& c) {
  return 0x80 | (c.engineOnly ? 1 : 0) | (c.shed ? 2 : 0) | (c.crank ? 4 : 0) |
         ((c.keyOn & 3) << 3) | (c.hold ? 0x20 : 0);
}
bool unpackCfg(uint8_t b, OutCfg& c) {
  if (!(b & 0x80)) return false;
  c.engineOnly = b & 1; c.shed = b & 2; c.crank = b & 4;
  c.keyOn = (b >> 3) & 3; c.hold = b & 0x20;
  return true;
}
}  // namespace

void OutputNames::begin() {
  Preferences p;
  p.begin(NVS_NS, true);
  for (uint8_t out = 1; out <= COUNT; out++) {
    char key[4];
    keyFor(out, key);
    String saved = p.isKey(key) ? p.getString(key, "") : String();
    if (saved.length() && valid(saved.c_str())) strlcpy(names_[out - 1], saved.c_str(), sizeof(names_[0]));
    else snprintf(names_[out - 1], sizeof(names_[0]), "Relay %u", out);
    key[0] = 'i';
    uint8_t ic = p.isKey(key) ? p.getUChar(key, 0) : 0;
    icons_[out - 1] = ic < ICON_COUNT ? ic : 0;
    // Behaviour: a saved, valid value replaces the firmware default already in Loads.cfg.
    key[0] = 'c';
    if (p.isKey(key)) {
      OutCfg c;
      if (unpackCfg(p.getUChar(key, 0), c) && LoadManager::valid(c)) Loads.cfg[out] = c;
    }
  }
  if (p.isKey("lw")) Loads.setLastWanted(p.getUChar("lw", 0));
  p.end();
}

OutCfg OutputNames::cfg(uint8_t out) const {
  return (out >= 1 && out <= COUNT) ? Loads.cfg[out] : OutCfg{};
}

bool OutputNames::setCfg(uint8_t out, const OutCfg& c, const char** err) {
  if (out < 1 || out > COUNT) { if (err) *err = "output 1-4"; return false; }
  if (!LoadManager::valid(c, err)) return false;
  Loads.cfg[out] = c;
  char key[4];
  keyFor(out, key);
  key[0] = 'c';
  Preferences p;
  p.begin(NVS_NS, false);
  p.putUChar(key, packCfg(c));
  p.end();
  cfgVersion_++;
  LOGI("OUT%u behaviour: runs %s, shed %s, crank %s, keyon %u, after key-off %s", out,
       c.engineOnly ? "engine" : "key", c.shed ? "yes" : "no", c.crank ? "yes" : "no",
       c.keyOn, c.hold ? "hold" : "30 s");
  return true;
}

void OutputNames::resetCfg(uint8_t out) {
  if (out < 1 || out > COUNT) return;
  char key[4];
  keyFor(out, key);
  key[0] = 'c';
  Preferences p;
  p.begin(NVS_NS, false);
  p.remove(key);
  p.end();
  Loads.cfg[out] = LoadManager::defaultCfg(static_cast<RelayId>(out));
  cfgVersion_++;
  LOGI("OUT%u behaviour reset to default", out);
}

void OutputNames::saveLastWanted(uint8_t mask) {
  Preferences p;
  p.begin(NVS_NS, false);
  p.putUChar("lw", mask);   // once per key-on session at most, so no flash wear concern
  p.end();
  LOGI("loads: last wanted outputs saved (0x%02X)", mask);
}

const char* OutputNames::get(uint8_t out) const {
  return (out >= 1 && out <= COUNT) ? names_[out - 1] : nullptr;
}

bool OutputNames::set(uint8_t out, const char* name) {
  if (out < 1 || out > COUNT || !valid(name)) return false;
  strlcpy(names_[out - 1], name, sizeof(names_[0]));
  char key[4];
  keyFor(out, key);
  Preferences p;
  p.begin(NVS_NS, false);
  p.putString(key, names_[out - 1]);
  p.end();
  version_++;
  LOGI("OUT%u is now \"%s\"", out, names_[out - 1]);
  return true;
}

void OutputNames::reset(uint8_t out) {
  if (out < 1 || out > COUNT) return;
  char key[4];
  keyFor(out, key);
  Preferences p;
  p.begin(NVS_NS, false);
  p.remove(key);
  p.end();
  snprintf(names_[out - 1], sizeof(names_[0]), "Relay %u", out);
  version_++;
  LOGI("OUT%u name reset to \"%s\"", out, names_[out - 1]);
}

namespace {
const char* const ICON_NAMES[OutputNames::ICON_COUNT] = { "switch", "fog", "grips", "seat", "charger", "light" };
}  // namespace

uint8_t OutputNames::icon(uint8_t out) const {
  return (out >= 1 && out <= COUNT) ? icons_[out - 1] : 0;
}

bool OutputNames::setIcon(uint8_t out, uint8_t ic) {
  if (out < 1 || out > COUNT || ic >= ICON_COUNT) return false;
  icons_[out - 1] = ic;
  char key[4];
  keyFor(out, key);
  key[0] = 'i';
  Preferences p;
  p.begin(NVS_NS, false);
  p.putUChar(key, ic);
  p.end();
  version_++;
  LOGI("OUT%u icon is now %s", out, ICON_NAMES[ic]);
  return true;
}

const char* OutputNames::iconName(uint8_t ic) { return ic < ICON_COUNT ? ICON_NAMES[ic] : "?"; }

int OutputNames::iconFromName(const char* tok) {
  if (!tok) return -1;
  if (tok[0] >= '0' && tok[0] < '0' + ICON_COUNT && tok[1] == 0) return tok[0] - '0';
  for (uint8_t i = 0; i < ICON_COUNT; i++)
    if (strcasecmp(tok, ICON_NAMES[i]) == 0) return i;
  return -1;
}

uint8_t OutputNames::find(const char* tok) const {
  if (!tok) return 0;
  for (uint8_t out = 1; out <= COUNT; out++)
    if (strcasecmp(tok, names_[out - 1]) == 0) return out;
  return 0;
}
