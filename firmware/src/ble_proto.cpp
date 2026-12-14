// ===== ble_proto.cpp — see ble_proto.h for the byte layout (ADR-0025) =====
#include "ble_proto.h"

#include <string.h>

namespace bleproto {

namespace {
void put16(uint8_t* p, uint16_t v) { p[0] = v & 0xFF; p[1] = v >> 8; }
uint16_t get16(const uint8_t* p) { return static_cast<uint16_t>(p[0] | (p[1] << 8)); }
}  // namespace

size_t encodeStatus(const Status& s, uint8_t* b) {
  b[0] = STATUS_VERSION;
  b[1] = s.state;
  put16(b + 2, s.vbusMv);
  b[4] = s.flags;
  b[5] = s.outOn;
  b[6] = s.outWanted;
  b[7] = s.outHeld;
  b[8] = s.shedLevel;
  b[9] = s.crash;
  b[10] = s.lastEvent;
  put16(b + 11, s.crashLeftS);
  put16(b + 13, s.timerLeftS);
  b[15] = s.tiltDeg;
  return STATUS_LEN;
}

bool decodeStatus(const uint8_t* b, size_t len, Status& s) {
  if (!b || len < STATUS_LEN || b[0] != STATUS_VERSION) return false;
  s.state      = b[1];
  s.vbusMv     = get16(b + 2);
  s.flags      = b[4];
  s.outOn      = b[5];
  s.outWanted  = b[6];
  s.outHeld    = b[7];
  s.shedLevel  = b[8];
  s.crash      = b[9];
  s.lastEvent  = b[10];
  s.crashLeftS = get16(b + 11);
  s.timerLeftS = get16(b + 13);
  s.tiltDeg    = b[15];
  return true;
}

uint16_t voltsToMv(float v) {
  if (!(v > 0.0f)) return 0;                 // also catches NaN
  if (v >= 65.535f) return 65535;
  return static_cast<uint16_t>(v * 1000.0f + 0.5f);
}

uint16_t msToSecs(uint32_t ms) {
  // Round up ("1 s left" until it is really over) without ms + 999 wrapping near 2^32.
  uint32_t s = ms / 1000 + (ms % 1000 ? 1 : 0);
  return s > 65535 ? 65535 : static_cast<uint16_t>(s);
}

uint8_t degToU8(float deg) {
  if (!(deg > 0.0f)) return 0;
  if (deg >= 180.0f) return 180;
  return static_cast<uint8_t>(deg + 0.5f);
}

bool validName(const uint8_t* s, size_t len, size_t maxBytes) {
  if (!s || len == 0 || len > maxBytes) return false;
  if (s[0] == ' ' || s[len - 1] == ' ') return false;
  for (size_t i = 0; i < len; i++) {
    if (s[i] < 0x20 || s[i] == 0x7F) return false;
  }
  return true;
}

bool decodeCommand(const uint8_t* b, size_t len, Command& c) {
  if (!b || len == 0) return false;
  c = Command{};
  c.op = b[0];
  switch (b[0]) {
    case OP_SET_OUTPUT:
      if (len != 3) return false;
      if (b[1] < OUTPUT_FIRST || b[1] > OUTPUT_LAST) return false;
      if (b[2] > 1) return false;
      c.output = b[1];
      c.on = b[2] == 1;
      return true;
    case OP_CRASH_CANCEL:
      return len == 1;
    case OP_SET_NAME:
      if (!validName(b + 1, len - 1)) return false;
      memcpy(c.name, b + 1, len - 1);
      c.name[len - 1] = '\0';
      return true;
    case OP_SET_OUT_NAME:
      if (len < 2 || b[1] < OUTPUT_FIRST || b[1] > OUTPUT_LAST) return false;
      c.output = b[1];
      if (len == 2) return true;                       // no name: reset to the default
      if (!validName(b + 2, len - 2, OUT_NAME_MAX_BYTES)) return false;
      memcpy(c.name, b + 2, len - 2);
      c.name[len - 2] = '\0';
      return true;
    case OP_SET_OUT_CFG:
      if (len != 7 || b[1] < OUTPUT_FIRST || b[1] > OUTPUT_LAST) return false;
      if (b[2] > 1 || b[3] > 1 || b[4] > 1 || b[5] > 2 || b[6] > 1) return false;
      c.output = b[1];
      c.cfg.engineOnly = b[2]; c.cfg.shed = b[3]; c.cfg.crank = b[4]; c.cfg.keyOn = b[5]; c.cfg.hold = b[6];
      return true;
    case OP_SET_OUT_ICON:
      if (len != 3 || b[1] < OUTPUT_FIRST || b[1] > OUTPUT_LAST || b[2] >= ICON_COUNT) return false;
      c.output = b[1];
      c.icon = b[2];
      return true;
    default:
      return false;
  }
}

size_t encodeNames(const char* const names[OUTPUT_COUNT], const uint8_t icons[OUTPUT_COUNT],
                   uint8_t* buf, size_t cap) {
  size_t n = 0;
  for (uint8_t i = 0; i < OUTPUT_COUNT; i++) {
    const char* s = names[i] ? names[i] : "";
    size_t l = strlen(s);
    if (n + l + (i ? 1 : 0) > cap) return 0;
    if (i) buf[n++] = static_cast<uint8_t>(NAMES_SEP);
    memcpy(buf + n, s, l);
    n += l;
  }
  if (n + 1 + OUTPUT_COUNT > cap) return 0;
  buf[n++] = static_cast<uint8_t>(NAMES_SEP);
  for (uint8_t i = 0; i < OUTPUT_COUNT; i++) {
    uint8_t ic = icons ? icons[i] : 0;
    buf[n++] = static_cast<uint8_t>('0' + (ic < ICON_COUNT ? ic : 0));
  }
  return n;
}

size_t encodeOutCfg(const OutCfgWire cfgs[OUTPUT_COUNT], uint8_t* buf) {
  for (uint8_t i = 0; i < OUTPUT_COUNT; i++) {
    uint8_t* p = buf + i * OUT_CFG_BYTES;
    p[0] = cfgs[i].engineOnly ? 1 : 0;
    p[1] = cfgs[i].shed ? 1 : 0;
    p[2] = cfgs[i].crank ? 1 : 0;
    p[3] = cfgs[i].keyOn <= 2 ? cfgs[i].keyOn : 0;
    p[4] = cfgs[i].hold ? 1 : 0;
  }
  return OUT_CFG_LEN;
}

}  // namespace bleproto
