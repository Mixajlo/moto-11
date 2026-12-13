// ===== Native (host) unit tests for the BLE wire format (ADR-0025) =====
// Byte layout of STATUS (the Android app mirrors it), clamping helpers, and COMMAND
// validation. g++ on Linux/WSL:  bash test_host/run.sh   (from firmware/)
#include <cstdio>
#include <cstdlib>
#include <cstring>

#include "ble_proto.h"

using namespace bleproto;

static int g_count = 0, g_fail = 0;
#define CHECK(cond, msg) do { ++g_count; if (!(cond)) { ++g_fail; std::printf("  FAIL: %s\n", msg); } } while (0)

static void testStatusLayout() {
  Status s;
  s.state = 2;                // RUNNING
  s.vbusMv = 14123;           // 0x372B
  s.flags = F_IGNITION | F_ENGINE | F_SIM;
  s.outOn = 0x03;             // master + OUT1
  s.outWanted = 0x07;         // + OUT2 wanted
  s.outHeld = 0x04;           // OUT2 held
  s.shedLevel = 1;
  s.crash = 3;
  s.lastEvent = 5;
  s.crashLeftS = 0x0102;
  s.timerLeftS = 600;         // 0x0258
  s.tiltDeg = 12;

  uint8_t b[STATUS_LEN];
  CHECK(encodeStatus(s, b) == 16, "status is 16 bytes");
  const uint8_t want[16] = { 1, 2, 0x2B, 0x37, 0x13, 0x03, 0x07, 0x04, 1, 3, 5,
                             0x02, 0x01, 0x58, 0x02, 12 };
  CHECK(std::memcmp(b, want, 16) == 0, "status bytes match the documented layout");

  Status d;
  CHECK(decodeStatus(b, 16, d), "decodes");
  CHECK(d.vbusMv == 14123 && d.timerLeftS == 600 && d.crashLeftS == 0x0102 && d.tiltDeg == 12,
        "round trip keeps the values");
  CHECK(!decodeStatus(b, 15, d), "too short is rejected");
  b[0] = 2;
  CHECK(!decodeStatus(b, 16, d), "unknown version is rejected");
}

static void testHelpers() {
  CHECK(voltsToMv(12.4f) == 12400, "12.4 V -> 12400 mV");
  CHECK(voltsToMv(0.0f) == 0 && voltsToMv(-1.0f) == 0, "no/negative voltage -> 0");
  CHECK(voltsToMv(100.0f) == 65535, "clamps high");
  float nan = std::strtof("nan", nullptr);
  CHECK(voltsToMv(nan) == 0, "NaN -> 0");
  CHECK(msToSecs(0) == 0, "0 ms -> 0 s");
  CHECK(msToSecs(1) == 1 && msToSecs(1000) == 1 && msToSecs(1001) == 2, "rounds up");
  CHECK(msToSecs(600000) == 600, "10 min");
  CHECK(msToSecs(0xFFFFFFFFu) == 65535, "clamps high");
  CHECK(degToU8(-3.0f) == 0 && degToU8(59.6f) == 60 && degToU8(250.0f) == 180, "tilt clamps");
}

static void testCommands() {
  Command c;
  const uint8_t fogOn[] = { 0x01, 1, 1 };
  CHECK(decodeCommand(fogOn, 3, c) && c.op == OP_SET_OUTPUT && c.output == 1 && c.on,
        "01 01 01 = OUT1 on");
  const uint8_t out4Off[] = { 0x01, 4, 0 };
  CHECK(decodeCommand(out4Off, 3, c) && c.output == 4 && !c.on, "01 04 00 = OUT4 off");

  const uint8_t master[] = { 0x01, 0, 1 };
  CHECK(!decodeCommand(master, 3, c), "master can never be switched from the app");
  const uint8_t out5[] = { 0x01, 5, 1 };
  CHECK(!decodeCommand(out5, 3, c), "OUT5 does not exist yet");
  const uint8_t badVal[] = { 0x01, 1, 2 };
  CHECK(!decodeCommand(badVal, 3, c), "value must be 0 or 1");
  CHECK(!decodeCommand(fogOn, 2, c), "short SET_OUTPUT rejected");
  const uint8_t longer[] = { 0x01, 1, 1, 0 };
  CHECK(!decodeCommand(longer, 4, c), "long SET_OUTPUT rejected");

  const uint8_t cancel[] = { 0x02 };
  CHECK(decodeCommand(cancel, 1, c) && c.op == OP_CRASH_CANCEL, "02 = crash cancel");
  const uint8_t cancelX[] = { 0x02, 0 };
  CHECK(!decodeCommand(cancelX, 2, c), "crash cancel takes no argument");

  const uint8_t unknown[] = { 0x7F };
  CHECK(!decodeCommand(unknown, 1, c), "unknown op rejected");
  CHECK(!decodeCommand(nullptr, 0, c) && !decodeCommand(cancel, 0, c), "empty rejected");
}

static void testRename() {
  Command c;
  const uint8_t blue[] = { 0x03, 'B', 'l', 'u', 'e', ' ', 'B', 'e', 'a', 's', 't' };
  CHECK(decodeCommand(blue, sizeof(blue), c) && c.op == OP_SET_NAME &&
        std::strcmp(c.name, "Blue Beast") == 0, "03 'Blue Beast' renames (spaces inside OK)");

  uint8_t max[1 + NAME_MAX_BYTES];
  max[0] = 0x03;
  std::memset(max + 1, 'x', NAME_MAX_BYTES);
  CHECK(decodeCommand(max, sizeof(max), c) && std::strlen(c.name) == NAME_MAX_BYTES, "18 bytes is the maximum");
  uint8_t tooLong[2 + NAME_MAX_BYTES];
  tooLong[0] = 0x03;
  std::memset(tooLong + 1, 'x', NAME_MAX_BYTES + 1);
  CHECK(!decodeCommand(tooLong, sizeof(tooLong), c), "19 bytes rejected");

  const uint8_t empty[] = { 0x03 };
  CHECK(!decodeCommand(empty, 1, c), "empty name rejected");
  const uint8_t lead[] = { 0x03, ' ', 'a' };
  const uint8_t trail[] = { 0x03, 'a', ' ' };
  CHECK(!decodeCommand(lead, 3, c) && !decodeCommand(trail, 3, c), "leading/trailing space rejected");
  const uint8_t ctrl[] = { 0x03, 'a', '\n', 'b' };
  CHECK(!decodeCommand(ctrl, 4, c), "control character rejected");
  const uint8_t utf8[] = { 0x03, 'M', 'i', 'l', 'o', 0xC5, 0xA1 };   // "Miloš"
  CHECK(decodeCommand(utf8, sizeof(utf8), c) && std::strlen(c.name) == 6, "UTF-8 letters allowed");
}

static void testOutputNames() {
  Command c;
  const uint8_t fog[] = { 0x04, 1, 'F', 'o', 'g' };
  CHECK(decodeCommand(fog, sizeof(fog), c) && c.op == OP_SET_OUT_NAME && c.output == 1 &&
        std::strcmp(c.name, "Fog") == 0, "04 1 'Fog' names OUT1");
  const uint8_t reset[] = { 0x04, 4 };
  CHECK(decodeCommand(reset, sizeof(reset), c) && c.output == 4 && c.name[0] == 0,
        "04 4 without a name = reset OUT4");
  const uint8_t master[] = { 0x04, 0, 'x' };
  const uint8_t out5[] = { 0x04, 5, 'x' };
  CHECK(!decodeCommand(master, 3, c) && !decodeCommand(out5, 3, c), "only OUT1-OUT4 can be named");
  const uint8_t bare[] = { 0x04 };
  CHECK(!decodeCommand(bare, 1, c), "04 needs an output");
  uint8_t max[2 + OUT_NAME_MAX_BYTES];
  max[0] = 0x04; max[1] = 2;
  std::memset(max + 2, 'x', OUT_NAME_MAX_BYTES);
  CHECK(decodeCommand(max, sizeof(max), c) && std::strlen(c.name) == OUT_NAME_MAX_BYTES,
        "34-byte output name accepted (longer than the 18-byte bike name)");
  uint8_t over[3 + OUT_NAME_MAX_BYTES];
  over[0] = 0x04; over[1] = 2;
  std::memset(over + 2, 'x', OUT_NAME_MAX_BYTES + 1);
  CHECK(!decodeCommand(over, sizeof(over), c), "35-byte output name rejected");
  // "Грејач на седиште": 17 characters = 15 Cyrillic (2 bytes) + 2 spaces = 32 bytes.
  const char* seatName = "\xD0\x93\xD1\x80\xD0\xB5\xD1\x98\xD0\xB0\xD1\x87 \xD0\xBD\xD0\xB0 "
                     "\xD1\x81\xD0\xB5\xD0\xB4\xD0\xB8\xD1\x88\xD1\x82\xD0\xB5";
  uint8_t cyr[2 + 40];
  cyr[0] = 0x04; cyr[1] = 3;
  size_t sl = std::strlen(seatName);
  std::memcpy(cyr + 2, seatName, sl);
  CHECK(sl == 32 && decodeCommand(cyr, 2 + sl, c) && std::strcmp(c.name, seatName) == 0,
        "Macedonian 'heated seat' (17 characters, 32 bytes) fits");
  uint8_t bike[1 + OUT_NAME_MAX_BYTES];
  bike[0] = 0x03;
  std::memset(bike + 1, 'x', OUT_NAME_MAX_BYTES);
  CHECK(!decodeCommand(bike, sizeof(bike), c), "the bike name stays at 18 bytes");
  const uint8_t trail[] = { 0x04, 1, 'a', ' ' };
  CHECK(!decodeCommand(trail, sizeof(trail), c), "output name: same rules as the bike name");

  const char* names[OUTPUT_COUNT] = { "Fog", "Grips", "Relay 3", "Relay 4" };
  const uint8_t icons[OUTPUT_COUNT] = { 1, 2, 0, 9 };   // 9 is out of range -> sent as 0
  uint8_t buf[NAMES_MAX_LEN];
  size_t n = encodeNames(names, icons, buf, sizeof(buf));
  CHECK(n == 30 && std::memcmp(buf, "Fog\nGrips\nRelay 3\nRelay 4\n1200", 30) == 0,
        "names, then icon digits, joined by newlines");
  CHECK(encodeNames(names, icons, buf, 27) == 0, "too small a buffer -> 0");
  CHECK(NAMES_MAX_LEN == 144, "4 x 34 bytes + 4 separators + 4 icon digits");

  const uint8_t seat[] = { 0x05, 3, 3 };
  CHECK(decodeCommand(seat, sizeof(seat), c) && c.op == OP_SET_OUT_ICON && c.output == 3 && c.icon == 3,
        "05 3 3 = OUT3 icon heated seat");
  const uint8_t badIcon[] = { 0x05, 1, 6 };
  const uint8_t badOut[] = { 0x05, 0, 1 };
  const uint8_t shortIcon[] = { 0x05, 1 };
  CHECK(!decodeCommand(badIcon, 3, c) && !decodeCommand(badOut, 3, c) && !decodeCommand(shortIcon, 2, c),
        "icon 6, master, or a missing icon is rejected");
}

int main() {
  testStatusLayout();
  testHelpers();
  testCommands();
  testRename();
  testOutputNames();
  std::printf("ble proto: %d checks, %d failed\n", g_count, g_fail);
  return g_fail ? 1 : 0;
}
