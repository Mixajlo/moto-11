// ===== loads.cpp — see loads.h (ADR-0019, ADR-0026) =====
#include "loads.h"
#include "log.h"

#include <string.h>
#include <strings.h>   // strcasecmp (host builds)

LoadManager Loads;

namespace {
const char* whyText(uint8_t why) {
  if (why & WHY_CRANK)      return "cranking";
  if (why & WHY_KEY_OFF)    return "key off";
  if (why & WHY_ENGINE_OFF) return "engine not running";
  if (why & WHY_CHARGE)     return "charging marginal";
  return "";
}
const char* const PRESET_NAMES[PRESET_COUNT] = { "heater", "light", "charger", "plain" };
}  // namespace

// ---------------------------------------------------------------- presets / defaults

namespace {
// C++11 on the ESP: OutCfg has default member initializers, so no brace-init; build it here.
OutCfg makeCfg(bool engineOnly, bool shed, bool crank, uint8_t keyOn, bool hold) {
  OutCfg c;
  c.engineOnly = engineOnly; c.shed = shed; c.crank = crank; c.keyOn = keyOn; c.hold = hold;
  return c;
}
}  // namespace

OutCfg LoadManager::preset(OutPreset p) {
  switch (p) {                       //  engineOnly shed   crank  keyOn       hold
    case PRESET_HEATER:  return makeCfg(true,      true,  true,  KEYON_OFF,  false);
    case PRESET_LIGHT:   return makeCfg(false,     true,  true,  KEYON_LAST, false);
    case PRESET_CHARGER: return makeCfg(false,     false, false, KEYON_LAST, true);
    default:             return makeCfg(false,     false, false, KEYON_OFF,  false);  // plain
  }
}

const char* LoadManager::presetName(OutPreset p) { return p < PRESET_COUNT ? PRESET_NAMES[p] : "?"; }

bool LoadManager::presetFromName(const char* s, OutPreset& out) {
  for (uint8_t i = 0; i < PRESET_COUNT; i++)
    if (s && strcasecmp(s, PRESET_NAMES[i]) == 0) { out = static_cast<OutPreset>(i); return true; }
  return false;
}

// Today's behaviour, minus "grips remembered" (ADR-0026 defaults).
OutCfg LoadManager::defaultCfg(RelayId r) {
  switch (r) {
    case RELAY_FOG:  return preset(PRESET_LIGHT);    // OUT1
    case RELAY_GRIP: return preset(PRESET_HEATER);   // OUT2
    default:         return preset(PRESET_PLAIN);    // OUT3, OUT4
  }
}

bool LoadManager::valid(const OutCfg& c, const char** err) {
  if (c.keyOn > KEYON_ON) { if (err) *err = "keyon must be off, last or on"; return false; }
  if (c.engineOnly && c.hold) {
    if (err) *err = "an engine-only output is always off at key-off (hold not possible)";
    return false;
  }
  return true;
}

// ---------------------------------------------------------------- state

void LoadManager::begin() {
  in_ = LoadInputs{};
  for (uint8_t i = 0; i < RELAY_COUNT; i++) {
    want_[i] = false; applied_[i] = false; lastWhy_[i] = 0;
    cfg[i] = defaultCfg(static_cast<RelayId>(i));
  }
  shed_ = false;
  recoverAt_ = 0;
  wasCranking_ = false;
  crankEver_ = false;
  wasAsleep_ = true;
  lastWant_ = 0;
  sessionEnded_ = sessionStarted_ = false;
}

bool LoadManager::wanted(RelayId r) const {
  return managed(r) ? want_[r] : (r < RELAY_COUNT && Relays.isOn(r));
}

bool LoadManager::crankHold() const {
  if (crankHoldMs == 0) return false;
  if (in_.cranking) return true;
  return crankEver_ && millis() - crankRelease_ < crankHoldMs;
}

uint8_t LoadManager::blockedWhy(RelayId r) const {
  if (!managed(r)) return WHY_NONE;
  const OutCfg& c = cfg[r];
  uint8_t why = WHY_NONE;
  if (c.engineOnly && !in_.engineRunning) why |= WHY_ENGINE_OFF;
  if (c.shed && shed_)                    why |= WHY_CHARGE;
  if (c.crank && crankHold())             why |= WHY_CRANK;
  // Key off: the session is over (SLEEP), or in OFF_DELAY past this output's time.
  // Engine-only outputs are always off at key-off (WHY_ENGINE_OFF already covers them).
  if (in_.asleep) why |= WHY_KEY_OFF;
  else if (!in_.keyOn && !c.hold && in_.keyOffMs >= in_.holdShortMs) why |= WHY_KEY_OFF;
  return why;
}

void LoadManager::request(RelayId r, bool on) {
  if (!managed(r)) return;               // MASTER is the supervisor's
  want_[r] = on;
  const uint8_t why = blockedWhy(r);
  const bool desired = on && !why;
  Relays.set(r, desired);                // a request always lands, even after a console bypass
  applied_[r] = desired;
  lastWhy_[r] = why;
  if (on && why) LOGI("loads: %s requested - held off (%s), comes on when allowed",
                      Relays.name(r), whyText(why));
}

// ---------------------------------------------------------------- key-on sessions

// A new key-on (leaving SLEEP): what is wanted now comes from each output's keyOn setting.
// A key back on during OFF_DELAY is NOT a new session: everything just continues.
void LoadManager::startSession() {
  for (uint8_t r = RELAY_MASTER + 1; r < RELAY_COUNT; r++) {
    switch (cfg[r].keyOn) {
      case KEYON_ON:   want_[r] = true; break;
      case KEYON_LAST: want_[r] = (lastWant_ >> r) & 1; break;
      default:         want_[r] = false; break;
    }
  }
  sessionStarted_ = true;
  LOGI("loads: key-on - wanted from settings (last=0x%02X)", lastWant_);
}

// The session ended (SLEEP): remember what was wanted for the LAST outputs.
void LoadManager::endSession() {
  uint8_t m = 0;
  for (uint8_t r = RELAY_MASTER + 1; r < RELAY_COUNT; r++) if (want_[r]) m |= 1 << r;
  if (m != lastWant_) sessionEnded_ = true;   // only then is there something to save
  lastWant_ = m;
}

bool LoadManager::takeSessionEnd()   { bool v = sessionEnded_;   sessionEnded_ = false;   return v; }
bool LoadManager::takeSessionStart() { bool v = sessionStarted_; sessionStarted_ = false; return v; }

// ---------------------------------------------------------------- update

void LoadManager::apply() {
  for (uint8_t i = RELAY_MASTER + 1; i < RELAY_COUNT; i++) {
    const RelayId r = static_cast<RelayId>(i);
    const uint8_t why = blockedWhy(r);
    const bool newWhy = (why & ~lastWhy_[r]) != 0;
    // A new block reason while the relay is physically on (maybe switched on from the
    // console, bypassing request()): shed it and remember it as wanted. Not at the end of a
    // session: key-off is not a reason to bring something back next time.
    const bool forceOff = newWhy && Relays.isOn(r);
    if (forceOff && !(why & WHY_KEY_OFF)) want_[r] = true;
    const bool desired = want_[r] && !why;
    if (desired != applied_[r] || forceOff) {
      Relays.set(r, desired);
      if (desired)  LOGI("loads: %s ON%s", Relays.name(r), lastWhy_[r] ? " (restored)" : "");
      else if (why) LOGI("loads: %s held off (%s)", Relays.name(r), whyText(why));
      else          LOGI("loads: %s off", Relays.name(r));
    }
    applied_[r] = desired;
    lastWhy_[r] = why;
  }
}

void LoadManager::update(const LoadInputs& in) {
  const uint32_t now = millis();
  if (wasCranking_ && !in.cranking) { crankRelease_ = now; crankEver_ = true; }
  wasCranking_ = in.cranking;

  if (in.asleep && !wasAsleep_) endSession();
  if (!in.asleep && wasAsleep_) startSession();
  wasAsleep_ = in.asleep;
  in_ = in;

  // Shedding, all at once (ADR-0026): marginal charging while running -> every shed output
  // off now; back together once charging has been healthy for shedStep.
  if (!in.engineRunning) {
    if (shed_) LOGI("loads: engine not running - shedding cleared");
    shed_ = false;
    recoverAt_ = 0;
  } else if (in.chargeMarginal) {
    if (!shed_) LOGW("loads: charging marginal - shed outputs off");
    shed_ = true;
    recoverAt_ = 0;
  } else if (shed_) {
    if (recoverAt_ == 0) recoverAt_ = now ? now : 1;
    else if (now - recoverAt_ >= shedStepMs) {
      LOGI("loads: charging healthy - shed outputs back");
      shed_ = false;
      recoverAt_ = 0;
    }
  }
  apply();
}
