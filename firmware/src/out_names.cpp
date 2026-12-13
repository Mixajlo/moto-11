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
  }
  p.end();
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
