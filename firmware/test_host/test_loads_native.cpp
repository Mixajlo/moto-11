// ===== Native (host) unit tests for the load manager (ADR-0019, ADR-0026) =====
// Per-output behaviour: engine-only outputs, shedding all at once with the recovery wait,
// the crank hold, request-while-blocked memory, the console-bypass catch, after key-off
// (30 s vs hold), key-on sessions (off / last / on, incl. across a reboot). Fake clock;
// g++ on Linux/WSL:  bash test_host/run.sh   (from firmware/)
#include <Arduino.h>          // mock (test_host/mock)
#include <cstdio>

#include "loads.h"
#include "relays.h"

unsigned long _hostMillis = 0;
void logLine(const char*, const char*, ...) {}

static int g_count = 0, g_fail = 0;
#define CHECK(cond, msg) do { ++g_count; if (!(cond)) { ++g_fail; std::printf("  FAIL: %s\n", msg); } } while (0)

static LoadInputs g_in;

// Advance the fake clock in 10 ms loop ticks, feeding the current inputs each tick.
static void run(unsigned long ms) {
  for (unsigned long t = 0; t < ms; t += 10) { _hostMillis += 10; Loads.update(g_in); }
}
static void set(bool running, bool marginal = false, bool cranking = false) {
  g_in.engineRunning = running; g_in.chargeMarginal = marginal; g_in.cranking = cranking;
  run(10);
}
static bool grip() { return Relays.isOn(RELAY_GRIP); }
static bool fog()  { return Relays.isOn(RELAY_FOG); }

static void reset() {
  Relays.allOff();
  Loads.shedStepMs = 30000;
  Loads.crankHoldMs = 1500;
  Loads.begin();
  g_in = LoadInputs{};
  run(10);
}

static void testEngineOnlyGrips() {
  reset();
  CHECK(!grip() && !fog(), "boot: nothing on");
  Loads.request(RELAY_GRIP, true);
  CHECK(!grip() && Loads.wanted(RELAY_GRIP), "grip asked with engine off: held, remembered");
  CHECK(Loads.blockedWhy(RELAY_GRIP) == WHY_ENGINE_OFF, "reason = engine not running");
  set(true);
  CHECK(grip(), "engine starts -> grip comes on by itself");
  set(false);
  CHECK(!grip() && Loads.wanted(RELAY_GRIP), "stall (POWERED) -> grip off, still wanted");
  set(true);
  CHECK(grip(), "restart -> grip back on");

  reset();
  Loads.request(RELAY_FOG, true);
  CHECK(fog(), "fog is not engine-only: on with engine off");
}

// ADR-0026: every output with "shed" goes off at once, and they come back together one
// shedStep after charging has recovered. Defaults: OUT1 (fog) and OUT2 (grips) shed.
static void testShedAllAtOnce() {
  reset();
  set(true);
  Loads.request(RELAY_GRIP, true);
  Loads.request(RELAY_FOG, true);
  Loads.request(RELAY_SPARE, true);       // OUT3 = plain preset: never shed
  CHECK(grip() && fog() && Relays.isOn(RELAY_SPARE), "running: grip + fog + spare on");

  set(true, true);
  CHECK(!grip() && !fog() && Loads.shedLevel() == 1, "marginal -> grip AND fog shed at once");
  CHECK(Relays.isOn(RELAY_SPARE), "spare (shed off) stays on");
  CHECK(Loads.wanted(RELAY_GRIP) && Loads.wanted(RELAY_FOG), "shed outputs are still wanted");

  set(true, false);                      // recovered
  run(29000);
  CHECK(!fog() && !grip(), "recovered: nothing back before one shedStep");
  run(1100);
  CHECK(fog() && grip() && Loads.shedLevel() == 0, "after shedStep: both back together");

  set(true, true);                       // marginal again ...
  set(true, false);
  run(20000);
  set(true, true);                       // ... and again before shedStep: the timer restarts
  set(true, false);
  run(29000);
  CHECK(!fog(), "a new marginal spell restarts the recovery wait");
  run(1100);
  CHECK(fog() && grip(), "back after a full shedStep of healthy charging");
}

static void testShedRequestWhileShed() {
  reset();
  set(true);
  Loads.request(RELAY_FOG, true);
  set(true, true);
  CHECK(!fog() && Loads.shedLevel() == 1, "only fog on: shed at once");
  Loads.request(RELAY_GRIP, true);
  CHECK(!grip() && (Loads.blockedWhy(RELAY_GRIP) & WHY_CHARGE), "grip asked while shed: held");
  set(true, false);
  run(30100);
  CHECK(fog() && grip(), "both come back after recovery, incl. the one asked for while shed");
}

static void testCancelWhileShed() {
  reset();
  set(true);
  Loads.request(RELAY_GRIP, true);
  set(true, true);
  CHECK(!grip(), "grip shed");
  Loads.request(RELAY_GRIP, false);      // rider presses again: cancel
  set(true, false);
  run(70000);
  CHECK(!grip() && !Loads.wanted(RELAY_GRIP), "cancelled grip is not restored");
}

static void testEngineStopClearsLadder() {
  reset();
  set(true);
  Loads.request(RELAY_GRIP, true);
  Loads.request(RELAY_FOG, true);
  set(true, true);
  run(30100);
  CHECK(Loads.shedLevel() == 1 && !fog() && !grip(), "both shed");
  set(false);
  CHECK(Loads.shedLevel() == 0 && fog() && !grip(), "engine stops: shedding cleared, fog back, grip engine-off");
}

static void testCrank() {
  reset();
  set(true);
  Loads.request(RELAY_GRIP, true);
  Loads.request(RELAY_FOG, true);
  set(true, false, true);
  CHECK(!grip() && !fog(), "cranking: grip + fog off");
  run(3000);
  CHECK(!fog(), "still cranking: still off");
  set(true, false, false);
  run(1400);
  CHECK(!fog(), "released: held for crankHold");
  run(200);
  CHECK(fog() && grip(), "after crankHold: both back");

  reset();
  Loads.crankHoldMs = 0;                 // crank shed disabled
  Loads.request(RELAY_FOG, true);
  set(false, false, true);
  CHECK(fog(), "crankHold 0: cranking sheds nothing");
}

static void testConsoleBypass() {
  reset();
  Relays.set(RELAY_FOG, true);           // console 'on fog' bypasses the manager
  run(1000);
  CHECK(fog(), "raw console on is left alone while nothing blocks it");
  set(false, false, true);
  CHECK(!fog() && Loads.wanted(RELAY_FOG), "new block (crank) sheds it and remembers it");
  set(false, false, false);
  run(1600);
  CHECK(fog(), "and it is restored with the rest");

  reset();
  Relays.set(RELAY_GRIP, true);          // relay test in SLEEP: engine-off was already there
  run(1000);
  CHECK(grip(), "no NEW reason -> console grip stays on (bench relay test works)");
}

static void testPlainOutputs() {
  reset();
  Loads.request(RELAY_SPARE, true);
  CHECK(Relays.isOn(RELAY_SPARE) && Loads.wanted(RELAY_SPARE), "OUT3 (plain): on when asked, engine or not");
  set(false, false, true);
  CHECK(Relays.isOn(RELAY_SPARE), "plain output: not dropped while cranking");
  Loads.request(RELAY_MASTER, true);
  CHECK(!Relays.isOn(RELAY_MASTER), "master request ignored (supervisor-owned)");
}

// ---- ADR-0026: key-off, box hold, key-on sessions ----------------------------------------

// Simulate the supervisor's OFF_DELAY: key off, and the time since key-off grows.
static void keyOff(unsigned long ms) {
  g_in.keyOn = false;
  for (unsigned long t = 0; t < ms; t += 10) { _hostMillis += 10; g_in.keyOffMs += 10; Loads.update(g_in); }
}
static void sleepNow() { g_in.asleep = true; g_in.keyOffMs = 0; run(10); }
static void keyOnAgain() { g_in.asleep = false; g_in.keyOn = true; g_in.keyOffMs = 0; run(10); }

static void testAfterKeyOff() {
  reset();
  Loads.cfg[RELAY_AUX] = LoadManager::preset(PRESET_CHARGER);   // OUT4 = charger: holds
  set(true);
  Loads.request(RELAY_FOG, true);        // OUT1 light: 30 s after key-off
  Loads.request(RELAY_GRIP, true);       // OUT2 heater: engine-only
  Loads.request(RELAY_SPARE, true);      // OUT3 plain: 30 s
  Loads.request(RELAY_AUX, true);        // OUT4 charger: hold
  g_in.engineRunning = false;            // key off -> engine stops too
  keyOff(10);
  CHECK(!grip(), "key off: heater (engine-only) off at once");
  CHECK(fog() && Relays.isOn(RELAY_SPARE) && Relays.isOn(RELAY_AUX), "key off: light, plain, charger still on");
  keyOff(29000);
  CHECK(fog() && Relays.isOn(RELAY_SPARE), "still inside 30 s: still on");
  keyOff(1100);
  CHECK(!fog() && !Relays.isOn(RELAY_SPARE), "30 s after key-off: light + plain off");
  CHECK(Loads.blockedWhy(RELAY_FOG) & WHY_KEY_OFF, "reason: key off");
  CHECK(Relays.isOn(RELAY_AUX), "charger (hold) stays on for the box hold");
  CHECK(Loads.wanted(RELAY_FOG), "light still wanted (key back on would bring it back)");

  Loads.takeSessionStart();              // clear the flag from the reset's first wake
  keyOnAgain();                          // key back on inside the box hold: same session
  CHECK(fog() && Relays.isOn(RELAY_SPARE), "key back on in OFF_DELAY: everything continues");
  CHECK(!Loads.takeSessionStart(), "... and it is not a new key-on session");
}

static void testKeyOnModes() {
  reset();
  Loads.cfg[RELAY_SPARE] = LoadManager::preset(PRESET_PLAIN);
  Loads.cfg[RELAY_SPARE].keyOn = KEYON_ON;              // OUT3: always on at key-on
  set(true);
  Loads.request(RELAY_FOG, true);        // OUT1 light: keyOn LAST
  Loads.request(RELAY_GRIP, true);       // OUT2 heater: keyOn OFF (grips forget, ADR-0021)
  g_in.engineRunning = false;
  keyOff(30100);
  sleepNow();
  CHECK(!fog() && !grip() && !Relays.isOn(RELAY_SPARE), "session ended: all off");
  CHECK(Loads.takeSessionEnd(), "session end reports something to save");
  CHECK(Loads.lastWanted() & (1 << RELAY_FOG), "fog remembered as wanted");

  keyOnAgain();
  CHECK(Loads.takeSessionStart(), "a new key-on session starts");
  CHECK(Loads.wanted(RELAY_FOG) && fog(), "keyOn LAST: fog wanted again (key on, engine off ok)");
  CHECK(!Loads.wanted(RELAY_GRIP), "keyOn OFF: grips forgotten");
  CHECK(Loads.wanted(RELAY_SPARE) && Relays.isOn(RELAY_SPARE), "keyOn ON: OUT3 on at key-on");

  // "last" survives a reboot: like setup(), a fresh manager gets the saved mask from NVS
  // (out_names) before its first update, and the supervisor starts in SLEEP.
  const uint8_t saved = Loads.lastWanted();
  Relays.allOff();
  Loads.begin();
  Loads.setLastWanted(saved);
  g_in = LoadInputs{};
  g_in.asleep = true;
  run(10);
  keyOnAgain();
  CHECK(Loads.wanted(RELAY_FOG), "after a reboot: LAST still brings fog back");
}

static void testCfgValidation() {
  OutCfg c = LoadManager::preset(PRESET_HEATER);
  CHECK(LoadManager::valid(c), "heater preset valid");
  c.hold = true;
  CHECK(!LoadManager::valid(c), "engine-only + hold refused");
  c = LoadManager::preset(PRESET_PLAIN);
  c.keyOn = 3;
  CHECK(!LoadManager::valid(c), "keyOn 3 refused");
  OutPreset p;
  CHECK(LoadManager::presetFromName("Charger", p) && p == PRESET_CHARGER, "preset by name");
  CHECK(LoadManager::defaultCfg(RELAY_FOG).shed && !LoadManager::defaultCfg(RELAY_FOG).engineOnly,
        "default OUT1 = light");
  CHECK(LoadManager::defaultCfg(RELAY_GRIP).engineOnly && LoadManager::defaultCfg(RELAY_GRIP).keyOn == KEYON_OFF,
        "default OUT2 = heater, forgets at key-off");
}

int main() {
  testEngineOnlyGrips();
  testShedAllAtOnce();
  testShedRequestWhileShed();
  testCancelWhileShed();
  testEngineStopClearsLadder();
  testCrank();
  testConsoleBypass();
  testPlainOutputs();
  testAfterKeyOff();
  testKeyOnModes();
  testCfgValidation();
  std::printf("\n%d checks, %d failed\n", g_count, g_fail);
  return g_fail ? 1 : 0;
}
