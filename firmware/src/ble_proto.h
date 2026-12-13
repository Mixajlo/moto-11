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
// Anything else is rejected and ignored.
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
};

// Bike name: 18 bytes keeps the rename command (1 + 18) inside the default 20-byte write
// and the name inside the 31-byte scan response.
constexpr size_t NAME_MAX_BYTES = 18;

// UTF-8 bytes, 1..NAME_MAX_BYTES, no control characters (< 0x20, 0x7F), no leading/trailing space.
bool validName(const uint8_t* s, size_t len);

constexpr uint8_t OUTPUT_FIRST = 1;   // OUT1 = relay index 1
constexpr uint8_t OUTPUT_LAST  = 4;   // OUT4 = relay index 4

struct Command {
  uint8_t op     = 0;
  uint8_t output = 0;      // OP_SET_OUTPUT: relay index 1-4
  bool    on     = false;  // OP_SET_OUTPUT
  char    name[NAME_MAX_BYTES + 1] = { 0 };   // OP_SET_NAME, NUL-terminated
};

// False = malformed (unknown op, wrong length, master or out-of-range output, value not 0/1,
// invalid name).
bool decodeCommand(const uint8_t* buf, size_t len, Command& out);

}  // namespace bleproto
