// ===== loads.h — accessory load policy, per-output behaviour (ADR-0019, ADR-0026) =====
// The rider says what they WANT (buttons, app, console -> request()); this decides what is
// ALLOWED and drives the relays to (wanted AND allowed). Every switched output OUT1-OUT4 is
// managed, each with its own settings (OutCfg, stored in NVS by out_names):
//
//   engineOnly  only on while the engine runs (RUNNING); held off in POWERED / OFF_DELAY and
//               comes back by itself when the engine restarts ("waits for the engine").
//   shed        goes off when charging is marginal. ALL shed outputs go off at once and come
//               back together shedStep after charging has recovered (owner, ADR-0026).
//   crank       held off while cranking (START held, plus crankHold after release).
//   keyOn       what is wanted when a new key-on starts: OFF (forget), LAST (as at the last
//               key-off, kept in NVS), ON. A latching handlebar switch then overrides it.
//   hold        after key-off: false = off once the key has been off for keyOffMs (30 s,
//               the supervisor's offDelay); true = stays on for the whole box hold.
//               engineOnly outputs are always off at key-off.
//
// MASTER stays supervisor-owned. Headlights are NOT here: they are off the ESP by design
// (ADR-0004/0018). A held output is remembered as wanted and comes back by itself.
//
// The relays only move when the computed state changes, so the bench console's raw
// `on/off` is a bypass until the next change. If a NEW block reason appears while a
// relay is physically on (e.g. switched on from the console), it is shed and treated as
// wanted, so it is restored with the rest.
//
// Inputs come in as a plain struct (main.cpp fills it from Engine/Sensor) so this has
// no dependency on the supervisor and is unit-testable on the host.
#pragma once

#include <Arduino.h>
#include "relays.h"

struct LoadInputs {
  bool     engineRunning  = false;   // supervisor RUNNING (charging)
  bool     chargeMarginal = false;   // supervisor's debounced marginal-charging flag
  bool     cranking       = false;   // START held (raw; crankHold is applied here)
  bool     keyOn          = true;    // debounced ignition
  bool     asleep         = false;   // supervisor SLEEP: the key-on session has ended
  uint32_t keyOffMs       = 0;       // ms since key-off while in OFF_DELAY (0 otherwise)
  uint32_t holdShortMs    = 30000;   // after key-off, non-hold outputs go off at this age
};

enum ShedWhy : uint8_t {         // bit flags: why a wanted output is held off
  WHY_NONE       = 0,
  WHY_ENGINE_OFF = 1,            // engine-only output, engine not running
  WHY_CHARGE     = 2,            // shed for marginal charging
  WHY_CRANK      = 4,            // starter cranking
  WHY_KEY_OFF    = 8,            // key off (past its after-key-off time) or session ended
};

enum KeyOnMode : uint8_t { KEYON_OFF = 0, KEYON_LAST = 1, KEYON_ON = 2 };

// One output's behaviour (ADR-0026). Plain data; validated by LoadManager::valid().
struct OutCfg {
  bool    engineOnly = false;
  bool    shed       = false;
  bool    crank      = false;
  uint8_t keyOn      = KEYON_OFF;
  bool    hold       = false;
};

enum OutPreset : uint8_t { PRESET_HEATER, PRESET_LIGHT, PRESET_CHARGER, PRESET_PLAIN, PRESET_COUNT };

class LoadManager {
public:
  // Tunables (persisted by Config, ADR-0013).
  uint32_t shedStepMs  = 30000;  // after charging recovers, shed outputs return this much later
  uint32_t crankHoldMs = 1500;   // hold crank outputs off this long after START release; 0 = off

  // Per-output behaviour, indexed by RelayId (MASTER unused). Firmware defaults until
  // out_names loads the saved settings.
  OutCfg cfg[RELAY_COUNT];

  static OutCfg preset(OutPreset p);
  static const char* presetName(OutPreset p);          // "heater", "light", ...
  static bool presetFromName(const char* s, OutPreset& out);
  static OutCfg defaultCfg(RelayId r);                 // OUT1 light, OUT2 heater, OUT3/4 plain
  static bool valid(const OutCfg& c, const char** err = nullptr);

  void begin();                        // defaults for cfg + state; call before out_names loads
  void update(const LoadInputs& in);   // call every loop, after the supervisor

  void request(RelayId r, bool on);    // rider intent (MASTER refused)
  bool managed(RelayId r) const { return r > RELAY_MASTER && r < RELAY_COUNT; }
  bool wanted(RelayId r) const;
  uint8_t blockedWhy(RelayId r) const; // ShedWhy flags, WHY_NONE = allowed
  uint8_t shedLevel() const { return shed_ ? 1 : 0; }  // 0 none, 1 = shed outputs are off
  bool crankHold() const;              // cranking, or inside crankHold after release

  // "Last" wants across key-off and reboots (ADR-0026 keyOn LAST). Bit i = relay i.
  void    setLastWanted(uint8_t mask) { lastWant_ = mask; }
  uint8_t lastWanted() const { return lastWant_; }
  bool    takeSessionEnd();            // true once after a key-on session ended (save lastWanted)
  bool    takeSessionStart();          // true once after a new session started (resync latching)

private:
  void apply();
  void startSession();
  void endSession();

  LoadInputs in_;
  bool     want_[RELAY_COUNT]    = { false };
  bool     applied_[RELAY_COUNT] = { false };   // last state this manager drove
  uint8_t  lastWhy_[RELAY_COUNT] = { 0 };
  bool     shed_        = false;   // shed outputs are currently off for marginal charging
  uint32_t recoverAt_   = 0;       // when charging recovered (0 = not recovering)
  bool     wasCranking_ = false;
  uint32_t crankRelease_ = 0;
  bool     crankEver_   = false;   // a release time is valid
  bool     wasAsleep_   = true;    // so the first wake starts a session
  uint8_t  lastWant_    = 0;
  bool     sessionEnded_   = false;
  bool     sessionStarted_ = false;
};

extern LoadManager Loads;
