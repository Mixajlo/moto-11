// ===== supervisor.h — autonomous power/engine-run state machine =====
// States: SLEEP -> ARMED -> RUNNING <-> POWERED, plus OFF_DELAY on key-off.
//
//   SLEEP      key off; (real hw) deep-sleep, wake on ignition.
//   ARMED      key on, engine not yet confirmed; MASTER off (a battery tender
//              can't power the box because that needs the key on AND charging).
//   RUNNING    key on AND engine running (Vbus >= V_RUN_ON); MASTER on.
//   POWERED    key on, engine OFF (stall / kill switch / brief stop); MASTER
//              STAYS on so accessories survive a restart — but engine-only loads
//              (e.g. heated grips) may be shed since we're not charging.
//   OFF_DELAY  key off; MASTER held briefly, then cut + sleep.
//
// The ignition key is the master switch: once powered, accessories stay on until
// the key goes OFF. A long battery-save backstop cuts power if the engine is left
// off with the key on (forgotten key).
#pragma once

#include <Arduino.h>

enum SupState : uint8_t { SUP_SLEEP, SUP_ARMED, SUP_RUNNING, SUP_POWERED, SUP_OFF_DELAY };

class Supervisor {
public:
  void begin();
  void update();                       // call every loop()

  SupState    state() const { return state_; }
  const char* stateName() const;
  bool engineRunning() const { return state_ == SUP_RUNNING; }  // charging — engine-only loads OK

  // Remaining ms until the next time-based transition (POWERED backstop or
  // OFF_DELAY). Returns 0 if the current state has no countdown. If `what` is
  // non-null it receives a short label of the pending transition (nullptr when
  // there is no active timer).
  uint32_t timeLeftMs(const char** what = nullptr) const;

  // Tunables (future: tablet-configurable over BLE — see roadmap).
  float    vRunOn          = 13.2f;    // V: engine confirmed running
  float    vRunOff         = 12.9f;    // V: below = not charging (engine stopped)
  uint32_t runDebounceMs   = 1000;     // ms above vRunOn before RUNNING
  uint32_t stallDebounceMs = 2000;     // ms below vRunOff before RUNNING -> POWERED
  uint32_t offDelayMs      = 30000;    // ms after KEY-OFF: outputs without "hold" go off (ADR-0026)
  uint32_t boxHoldMs       = 30000;    // ms MASTER (box + direct fused feeds) held after KEY-OFF before
                                       // cut+sleep (30 s..10 min, ADR-0026); never shorter than offDelay
  uint32_t backstopMs      = 600000;   // ms in POWERED before battery-save cut (10 min; 0 = off)
  // Battery guard (ADR-0026): engine off (POWERED / OFF_DELAY) and the battery below lowBatt
  // for lowBattTimeMs -> MASTER off (POWERED -> ARMED, OFF_DELAY -> SLEEP). 0 V = off.
  float    lowBatt         = 12.0f;
  uint32_t lowBattTimeMs   = 10000;
  // Charge-health (while RUNNING). Hysteresis deadband + debounce so bus ripple and
  // brief load-switch dips near the threshold don't raise/clear a false warning:
  //   marginal  when vbus <  chargeWarn  sustained chargeDebounceMs
  //   cleared   when vbus >= chargeClear sustained chargeDebounceMs
  // Clean ladder: vRunOff 12.9 < vRunOn 13.2 < chargeWarn 13.4 < chargeClear 13.6.
  // (The INA3221 driver will also hardware-average samples to pre-filter noise.)
  float    chargeWarn       = 13.4f;   // V: below = heading marginal
  float    chargeClear      = 13.6f;   // V: at/above = healthy again (deadband 13.4..13.6)
  uint32_t chargeDebounceMs = 5000;    // ms a charge condition must hold before the flag flips
  // Ignition input debounce: the raw IGN level must hold this long before the
  // supervisor believes a key change, so key-switch contact bounce or a vibration
  // dropout can't cause a spurious state change (e.g. RUNNING -> OFF_DELAY).
  // 0 = react instantly. Applies both ways (key on and key off).
  uint32_t ignDebounceMs    = 100;

  bool ignitionOn() const { return ign_; }             // debounced key state the supervisor acts on

  bool chargeMarginal() const { return marginal_; }   // latched flag for UI/load-shed later

  // True after the battery guard cut the box, until the engine runs again (STATUS flag).
  bool lowBattCut() const { return lowBattCut_; }
  // ms since key-off while in OFF_DELAY, else 0 (the load manager's after-key-off timing).
  uint32_t keyOffMs() const { return state_ == SUP_OFF_DELAY ? millis() - offTimer_ : 0; }
  // How long OFF_DELAY lasts: the box hold, never shorter than offDelay.
  uint32_t holdMs() const { return boxHoldMs > offDelayMs ? boxHoldMs : offDelayMs; }

private:
  bool lowBattGuard(float vbus, SupState cutTo);   // true = cut done (state changed)
  void enter(SupState s);
  void checkChargeHealth(float vbus);
  bool debounceIgn(bool raw);

  SupState state_       = SUP_SLEEP;
  uint32_t aboveSince_  = 0;           // run-debounce timer  (0 = not counting)
  uint32_t belowSince_  = 0;           // stall-debounce timer (0 = not counting)
  uint32_t offTimer_    = 0;           // off-delay start
  uint32_t poweredSince_= 0;           // POWERED entry time (for the backstop)
  uint32_t lastTick_    = 0;           // throttle for the periodic debug log
  uint32_t warnTick_    = 0;           // throttle for the charge-marginal nag
  uint32_t chgSince_    = 0;           // charge-health debounce timer (0 = not counting)
  bool     marginal_    = false;       // current charge-marginal state (debounced)
  bool     ign_         = false;       // debounced ignition (what the state machine acts on)
  bool     ignPending_  = false;       // raw IGN disagrees with ign_ and is being timed
  uint32_t ignSince_    = 0;           // when the disagreement started
  bool     sleepNoted_  = false;       // "would deep-sleep" already logged this SLEEP visit
  uint32_t lowSince_    = 0;           // battery-guard debounce timer (0 = not counting)
  bool     lowBattCut_  = false;       // the guard cut the box (cleared when RUNNING)
};

extern Supervisor Engine;
