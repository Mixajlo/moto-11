// ===== ble_proto.h — the app <-> ESP wire format over BLE (ADR-0025) =====
// Pure byte packing, no Arduino or BLE stack, so it is unit-tested on the host and the
// Android app can mirror it byte for byte. All multi-byte fields are little-endian.
//
// STATUS characteristic (read + notify), version 1, 16 bytes (fits the default 20-byte
// payload, so no MTU negotiation is needed):
//
//   [0]      version        = 1
//   [1]      supervisor     SupState: 0 SLEEP, 1 ARMED, 2 RUNNING, 3 POWERED, 4 OFF_DELAY
//   [2..3]   vbus           millivolts (u16)
//   [4]      flags          bit0 ignition, bit1 engine running, bit2 charge marginal,
//                           bit3 crank hold, bit4 bench sim, bit5 tipped, bit6 moved
//   [5]      outputs on     bit i = relay i on     (0 master, 1-4 = OUT1-OUT4)
//   [6]      outputs wanted bit i = rider wants relay i (master: same as on)
//   [7]      outputs held   bit i = wanted but held off by the load manager
//   [8]      shed level     0 none, 1 first step, 2 second step
//   [9]      crash          CrashState: 0 none, 1 impact, 2 tipped, 3 PENDING, 4 CONFIRMED
//   [10]     last event     MotionEvent (0 none ... 7 crash confirmed)
//   [11..12] crash left     seconds of the cancel window left (u16), 0 if none
//   [13..14] timer left     seconds to the supervisor's next timed change (u16), 0 if none
//   [15]     tilt           degrees from upright (u8, clamped 0-180)
//
// COMMAND characteristic (write with response):
//   01 <out 1-4> <0|1>   set what the rider wants on OUT1-OUT4 (same as a button; the
//                        load manager still decides). Master (0) is never accepted.
//   02                   cancel a pending crash alert
//   03 <name, 1-18 bytes> rename the bike (UTF-8, no control characters, no leading or
//                        trailing space). Stored on the ESP; it is also the BLE device name.
//   04 <out 1-4> [name, 1-34 bytes]  name an output (bike-name rules, but 34 bytes; ADR-0021).
//                        No name = back to the default "Relay <n>". Stored on the ESP.
//   05 <out 1-4> <icon 0-5>  pick an output's icon: 0 switch, 1 fog lights, 2 heated grips,
//                        3 heated seat, 4 charger, 5 light bulb. The app draws it.
//   06 <out 1-4> <runs 0|1> <shed 0|1> <crank 0|1> <keyon 0-2> <after 0|1>
//                        an output's behaviour (ADR-0026, OutCfgWire below). The ESP still
//                        validates (an engine-only output can't hold after key-off).
//
// OUTPUT CONFIG characteristic (read + notify, 0009): OUT1-OUT4 x 5 bytes, OutCfgWire order.
// Anything else is rejected and ignored.
//
// OUTPUT NAMES characteristic (read + notify): the names of OUT1-OUT4, UTF-8, then the four
// icon numbers as digits, all joined by a newline (0x0A, which a name can't contain), e.g.
// "Fog|Grips|Relay 3|Relay 4|1200" with | = 0x0A. Up to 144 bytes, so it is read with a long
// read; a notification only says "changed" (it may be cut to the link's MTU), and the app reads
// the characteristic again. (An app that knows only names ignores the 5th part.)
#pragma once

#include <stdint.h>
#include <stddef.h>

namespace bleproto {

constexpr uint8_t STATUS_VERSION = 1;
constexpr size_t  STATUS_LEN     = 16;

enum StatusFlag : uint8_t {
  F_IGNITION   = 1 << 0,
  F_ENGINE     = 1 << 1,
  F_CHARGE_LOW = 1 << 2,
  F_CRANK      = 1 << 3,
  F_SIM        = 1 << 4,
  F_TIPPED     = 1 << 5,
  F_MOVED      = 1 << 6,
  F_LOW_BATT   = 1 << 7,   // the battery guard cut the box (ADR-0026), until the engine runs
};

struct Status {
  uint8_t  state      = 0;
  uint16_t vbusMv     = 0;
  uint8_t  flags      = 0;
  uint8_t  outOn      = 0;
  uint8_t  outWanted  = 0;
  uint8_t  outHeld    = 0;
  uint8_t  shedLevel  = 0;
  uint8_t  crash      = 0;
  uint8_t  lastEvent  = 0;
  uint16_t crashLeftS = 0;
  uint16_t timerLeftS = 0;
  uint8_t  tiltDeg    = 0;
};

// Writes exactly STATUS_LEN bytes into buf and returns STATUS_LEN.
size_t encodeStatus(const Status& s, uint8_t* buf);
// Inverse, for tests (and documentation of the layout). False if too short or wrong version.
bool decodeStatus(const uint8_t* buf, size_t len, Status& out);

// Helpers that clamp instead of wrapping.
uint16_t voltsToMv(float v);
uint16_t msToSecs(uint32_t ms);
uint8_t  degToU8(float deg);

enum Op : uint8_t {
  OP_SET_OUTPUT   = 0x01,
  OP_CRASH_CANCEL = 0x02,
  OP_SET_NAME     = 0x03,
  OP_SET_OUT_NAME = 0x04,
  OP_SET_OUT_ICON = 0x05,
  OP_SET_OUT_CFG  = 0x06,
};

// Output behaviour on the wire (ADR-0026), 5 bytes per output, each 0/1 except keyOn 0-2:
//   [0] runs with engine (1) or key (0)  [1] shed  [2] off while starting
//   [3] at key-on: 0 off, 1 last, 2 on  [4] after key-off: 0 = 30 s, 1 = hold
struct OutCfgWire { uint8_t engineOnly = 0, shed = 0, crank = 0, keyOn = 0, hold = 0; };
constexpr size_t OUT_CFG_BYTES = 5;

constexpr uint8_t ICON_COUNT = 6;   // 0 switch ... 5 light bulb (out_names.h)

// Bike name: 18 bytes keeps the rename command (1 + 18) inside the default 20-byte write
// and the name inside the 31-byte scan response.
constexpr size_t NAME_MAX_BYTES = 18;
// Output names are not advertised, so they can be longer: 34 bytes = 17 Cyrillic letters
// ("Грејач на седиште"). The 04 command is then up to 36 bytes, so the app asks for a bigger
// MTU when it connects (NimBLE accepts up to 255).
constexpr size_t OUT_NAME_MAX_BYTES = 34;

// UTF-8 bytes, 1..maxBytes, no control characters (< 0x20, 0x7F), no leading/trailing space.
bool validName(const uint8_t* s, size_t len, size_t maxBytes = NAME_MAX_BYTES);

constexpr uint8_t OUTPUT_FIRST = 1;   // OUT1 = relay index 1
constexpr uint8_t OUTPUT_LAST  = 4;   // OUT4 = relay index 4

struct Command {
  uint8_t op     = 0;
  uint8_t output = 0;      // OP_SET_OUTPUT: relay index 1-4
  bool    on     = false;  // OP_SET_OUTPUT
  uint8_t icon   = 0;      // OP_SET_OUT_ICON
  OutCfgWire cfg;          // OP_SET_OUT_CFG
  char    name[OUT_NAME_MAX_BYTES + 1] = { 0 };   // OP_SET_NAME / OP_SET_OUT_NAME, NUL-terminated
                                              // (OP_SET_OUT_NAME: empty = reset to default)
};

// False = malformed (unknown op, wrong length, master or out-of-range output, value not 0/1,
// invalid name).
bool decodeCommand(const uint8_t* buf, size_t len, Command& out);

// OUTPUT NAMES value: OUTPUT_COUNT names, then the icons as OUTPUT_COUNT digits, joined by
// NAMES_SEP. Writes at most cap bytes and returns the length (0 if cap is too small).
// An icon out of range is sent as 0.
constexpr uint8_t OUTPUT_COUNT   = OUTPUT_LAST - OUTPUT_FIRST + 1;
constexpr char    NAMES_SEP      = 0x0A;   // newline
constexpr size_t  NAMES_MAX_LEN  = OUTPUT_COUNT * OUT_NAME_MAX_BYTES + OUTPUT_COUNT + OUTPUT_COUNT;
size_t encodeNames(const char* const names[OUTPUT_COUNT], const uint8_t icons[OUTPUT_COUNT],
                   uint8_t* buf, size_t cap);

// OUTPUT CONFIG value (characteristic 0009, ADR-0026): OUT1-OUT4 x OUT_CFG_BYTES = 20 bytes.
constexpr size_t OUT_CFG_LEN = OUTPUT_COUNT * OUT_CFG_BYTES;
size_t encodeOutCfg(const OutCfgWire cfgs[OUTPUT_COUNT], uint8_t* buf);   // writes OUT_CFG_LEN

}  // namespace bleproto
