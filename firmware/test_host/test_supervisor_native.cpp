// ===== Native (host) unit tests for the engine-run supervisor =====
// Runs under g++ on Linux/WSL with a fake clock, so the real production tunables
// (incl. the 10-min backstop) resolve instantly. No ESP, no PlatformIO needed.
//   bash test_host/run.sh        (from firmware/, under WSL/Linux)
#include <Arduino.h>          // mock (test_host/mock)
#include <cstdio>
#include <cstdarg>

#include "supervisor.h"
#include "sensors.h"
#include "relays.h"

unsigned long _hostMillis = 0;
void logLine(const char*, const char*, ...) {}   // silence supervisor logging in tests

static int g_count = 0, g_fail = 0;
#define CHECK(cond, msg) do { ++g_count; if (!(cond)) { ++g_fail; std::printf("  FAIL: %s\n", msg); } } while (0)

// Advance the fake clock, pumping update() like the main loop.
static void tick(unsigned long ms) {
  unsigned long target = _hostMillis + ms;
  while (_hostMillis < target) { _hostMillis += 10; Engine.update(); }
  Engine.update();
}

static void reset() {
  _hostMillis = 0;
  Relays.begin();
  Sensor.begin();
  Sensor.setSim(true);
  Sensor.setSimIgn(false);
  Sensor.setSimVbus(12.4f);
  // Real production tunables — the fake clock makes even 10 min instant.
  Engine.runDebounceMs    = 1000;
  Engine.stallDebounceMs  = 2000;
  Engine.offDelayMs       = 30000;
  Engine.backstopMs       = 600000;
  Engine.chargeDebounceMs = 5000;
  Engine.ignDebounceMs    = 0;      // instant key; the debounce has its own tests below
  Engine.boxHoldMs        = 30000;  // ADR-0026 defaults
  Engine.lowBatt          = 12.0f;
  Engine.lowBattTimeMs    = 10000;
  Engine.begin();
  Engine.update();
}

static void toRunning() {
  Sensor.setSimIgn(true);
  Sensor.setSimVbus(13.5f);
  tick(1500);
}

int main() {
  reset(); Sensor.setSimIgn(true); Engine.update();
  CHECK(Engine.state() == SUP_ARMED, "SLEEP -> ARMED on ignition");

  reset(); toRunning();
  CHECK(Engine.state() == SUP_RUNNING, "ARMED -> RUNNING after debounce");
  CHECK(Relays.isOn(RELAY_MASTER), "MASTER on in RUNNING");

  reset(); Sensor.setSimIgn(true); Sensor.setSimVbus(12.5f); tick(1500);
  CHECK(Engine.state() == SUP_ARMED, "stays ARMED below V_RUN_ON");

  reset(); toRunning(); Sensor.setSimVbus(12.5f); tick(2500);
  CHECK(Engine.state() == SUP_POWERED, "RUNNING -> POWERED on stall (key on)");
  CHECK(Relays.isOn(RELAY_MASTER), "MASTER held in POWERED");

  reset(); toRunning(); Sensor.setSimVbus(12.5f); tick(2500); Sensor.setSimVbus(13.5f); tick(1500);
  CHECK(Engine.state() == SUP_RUNNING, "POWERED -> RUNNING on restart");

  reset(); toRunning(); Sensor.setSimVbus(12.5f); tick(2500); tick(Engine.backstopMs + 2000);
  CHECK(Engine.state() == SUP_ARMED, "POWERED backstop -> ARMED");
  CHECK(!Relays.isOn(RELAY_MASTER), "MASTER off after backstop");

  reset(); toRunning(); Sensor.setSimIgn(false); Engine.update();
  CHECK(Engine.state() == SUP_OFF_DELAY, "key off -> OFF_DELAY");
  CHECK(Relays.isOn(RELAY_MASTER), "MASTER held during OFF_DELAY");
  tick(Engine.offDelayMs + 2000);
  CHECK(Engine.state() == SUP_SLEEP, "OFF_DELAY -> SLEEP");
  CHECK(!Relays.isOn(RELAY_MASTER), "MASTER off after OFF_DELAY");

  reset(); toRunning(); Sensor.setSimIgn(false); Engine.update();
  Sensor.setSimIgn(true); Sensor.setSimVbus(13.5f); tick(500);
  CHECK(Engine.state() == SUP_RUNNING, "OFF_DELAY resume -> RUNNING");

  reset(); toRunning();
  Sensor.setSimVbus(13.3f); tick(Engine.chargeDebounceMs / 2);
  Sensor.setSimVbus(13.7f); tick(500);
  CHECK(!Engine.chargeMarginal(), "transient dip does not warn");

  reset(); toRunning(); Sensor.setSimVbus(13.3f); tick(Engine.chargeDebounceMs + 1000);
  CHECK(Engine.chargeMarginal(), "sustained low -> marginal");

  reset(); toRunning(); Sensor.setSimVbus(13.3f); tick(Engine.chargeDebounceMs + 1000);
  CHECK(Engine.chargeMarginal(), "marginal set");
  Sensor.setSimVbus(13.5f); tick(Engine.chargeDebounceMs + 1000);
  CHECK(Engine.chargeMarginal(), "13.5 deadband holds marginal");
  Sensor.setSimVbus(13.7f); tick(Engine.chargeDebounceMs + 1000);
  CHECK(!Engine.chargeMarginal(), "13.7 clears marginal");

  // --- ignition debounce (production 100 ms) ---
  reset(); Engine.ignDebounceMs = 100;
  Sensor.setSimIgn(true); tick(50);
  CHECK(Engine.state() == SUP_SLEEP, "key-on shorter than ignDebounce: still SLEEP");
  tick(100);
  CHECK(Engine.state() == SUP_ARMED, "key-on held past ignDebounce: ARMED");

  reset(); toRunning(); Engine.ignDebounceMs = 100;
  Sensor.setSimIgn(false); tick(50);                   // 50 ms dropout (bounce/vibration)
  Sensor.setSimIgn(true);  tick(500);
  CHECK(Engine.state() == SUP_RUNNING, "50 ms key dropout ignored: stays RUNNING");

  reset(); toRunning(); Engine.ignDebounceMs = 100;
  Sensor.setSimIgn(false); tick(150);
  CHECK(Engine.state() == SUP_OFF_DELAY, "sustained key-off: OFF_DELAY");
  CHECK(Relays.isOn(RELAY_MASTER), "master held during OFF_DELAY");

  reset(); toRunning(); Engine.ignDebounceMs = 100;    // repeated chatter never accumulates
  for (int i = 0; i < 10; i++) { Sensor.setSimIgn(false); tick(60); Sensor.setSimIgn(true); tick(60); }
  CHECK(Engine.state() == SUP_RUNNING, "chatter (60 ms off/on x10) ignored");

  // ---- ADR-0026: box hold -------------------------------------------------------------
  reset(); toRunning(); Engine.boxHoldMs = 600000;          // owner: 10 min for the Venbas
  Sensor.setSimIgn(false); Sensor.setSimVbus(12.6f); tick(10);
  CHECK(Engine.state() == SUP_OFF_DELAY && Engine.holdMs() == 600000, "key off: box held 10 min");
  tick(5UL * 60 * 1000);
  CHECK(Engine.state() == SUP_OFF_DELAY && Relays.isOn(RELAY_MASTER), "5 min later (fuel stop): box still on");
  CHECK(Engine.keyOffMs() >= 300000, "keyOffMs counts the time since key-off");
  Sensor.setSimIgn(true); tick(10);
  CHECK(Engine.state() == SUP_POWERED && Relays.isOn(RELAY_MASTER), "key back on inside the hold: POWERED, no cut");
  Sensor.setSimIgn(false); tick(600000 + 100);
  CHECK(Engine.state() == SUP_SLEEP && !Relays.isOn(RELAY_MASTER), "hold over: MASTER off, SLEEP");

  reset(); toRunning(); Engine.boxHoldMs = 30000; Engine.offDelayMs = 30000;
  Sensor.setSimIgn(false); Sensor.setSimVbus(12.6f); tick(30100);
  CHECK(Engine.state() == SUP_SLEEP, "default 30 s box hold: as before");

  // ---- ADR-0026: battery guard --------------------------------------------------------
  reset(); toRunning();
  Sensor.setSimVbus(12.3f); tick(2500);                     // engine stops -> POWERED
  CHECK(Engine.state() == SUP_POWERED, "stall: POWERED");
  Sensor.setSimVbus(11.9f); tick(9000);
  CHECK(Engine.state() == SUP_POWERED && Relays.isOn(RELAY_MASTER), "below 12.0 V for 9 s: not yet");
  tick(1100);
  CHECK(Engine.state() == SUP_ARMED && !Relays.isOn(RELAY_MASTER), "10 s below 12.0 V: MASTER cut -> ARMED");
  CHECK(Engine.lowBattCut(), "battery-guard flag set (STATUS alert)");
  Sensor.setSimVbus(13.5f); tick(1500);
  CHECK(Engine.state() == SUP_RUNNING && Relays.isOn(RELAY_MASTER) && !Engine.lowBattCut(),
        "engine started again: RUNNING, flag cleared");

  reset(); toRunning(); Engine.boxHoldMs = 600000;
  Sensor.setSimIgn(false); Sensor.setSimVbus(11.8f); tick(10100);
  CHECK(Engine.state() == SUP_SLEEP && !Relays.isOn(RELAY_MASTER), "low battery during the box hold: cut early -> SLEEP");

  reset(); toRunning();
  Sensor.setSimVbus(12.3f); tick(2500);
  Sensor.setSimVbus(11.9f); tick(5000);
  Sensor.setSimVbus(12.2f); tick(10);                       // recovers before 10 s
  Sensor.setSimVbus(11.9f); tick(6000);
  CHECK(Engine.state() == SUP_POWERED, "a short dip resets the 10 s timer");

  reset(); toRunning(); Engine.lowBatt = 0.0f;              // guard off
  Sensor.setSimVbus(11.0f); tick(2500 + 20000);
  CHECK(Engine.state() == SUP_POWERED, "lowBatt 0: guard off");

  reset(); toRunning();
  Sensor.setSimVbus(11.0f); tick(500);                      // running, deep dip (e.g. crank)
  CHECK(Engine.state() == SUP_RUNNING && !Engine.lowBattCut(), "guard only works with the engine off");

  std::printf("\n%d checks, %d failed\n", g_count, g_fail);
  return g_fail ? 1 : 0;
}
