// ===== supervisor.cpp =====
#include "supervisor.h"
#include "sensors.h"
#include "relays.h"
#include "log.h"

Supervisor Engine;

namespace {
const char* const NAMES[] = { "SLEEP", "ARMED", "RUNNING", "POWERED", "OFF_DELAY" };
}

const char* Supervisor::stateName() const { return NAMES[state_]; }

uint32_t Supervisor::timeLeftMs(const char** what) const {
  uint32_t elapsed, total;
  const char* w;
  switch (state_) {
    case SUP_OFF_DELAY:
      elapsed = millis() - offTimer_;     total = holdMs();
      w = "key off -> cut MASTER + SLEEP";
      break;
    case SUP_POWERED:
      if (backstopMs == 0) { if (what) *what = "engine off -> backstop disabled"; return 0; }
      elapsed = millis() - poweredSince_; total = backstopMs;
      w = "engine off -> MASTER off + ARMED (battery save)";
      break;
    default:
      if (what) *what = nullptr;
      return 0;
  }
  if (what) *what = w;
  return (elapsed >= total) ? 0 : (total - elapsed);
}

void Supervisor::begin() {
  state_ = SUP_SLEEP;
  ign_ = false;                       // boot assumes key off; a real key-on is
  ignPending_ = false;                // accepted after ignDebounceMs
  LOGI("supervisor: start in SLEEP");
}

// Returns the debounced ignition. A raw change is only accepted once it has held
// for ignDebounceMs; any flicker back to the current value cancels the timer.
bool Supervisor::debounceIgn(bool raw) {
  if (raw == ign_) { ignPending_ = false; return ign_; }
  if (ignDebounceMs == 0) { ign_ = raw; ignPending_ = false; return ign_; }
  if (!ignPending_) { ignPending_ = true; ignSince_ = millis(); return ign_; }
  if (millis() - ignSince_ >= ignDebounceMs) {
    ign_ = raw;
    ignPending_ = false;
    LOGD("ignition: debounced -> %s", ign_ ? "ON" : "off");
  }
  return ign_;
}

void Supervisor::enter(SupState s) {
  LOGI("supervisor: %s -> %s", NAMES[state_], NAMES[s]);
  state_ = s;
  sleepNoted_ = false;
  aboveSince_ = 0;
  belowSince_ = 0;
  chgSince_   = 0;
  lowSince_   = 0;
  if (s != SUP_RUNNING) marginal_ = false;     // charge-health only meaningful while running
  if (s == SUP_RUNNING) lowBattCut_ = false;   // charging again: the guard's alert is over
  if (s == SUP_POWERED) poweredSince_ = millis();
}

// Battery guard (ADR-0026): with the engine off nothing charges, so outputs and loads on the
// box's direct feeds drain the start battery. Below lowBatt for lowBattTimeMs -> MASTER off.
bool Supervisor::lowBattGuard(float vbus, SupState cutTo) {
  if (lowBatt <= 0.0f || vbus >= lowBatt) { lowSince_ = 0; return false; }
  if (lowSince_ == 0) { lowSince_ = millis() ? millis() : 1; return false; }
  if (millis() - lowSince_ < lowBattTimeMs) return false;
  Relays.set(RELAY_MASTER, false);
  LOGW("supervisor: battery low (vbus=%.2f < %.2f for %lus) — MASTER off to protect it",
       vbus, lowBatt, static_cast<unsigned long>(lowBattTimeMs / 1000));
  lowBattCut_ = true;
  enter(cutTo);
  return true;
}

// While RUNNING: warn when the bus is charging but marginal. Hysteresis +
// debounce so ripple / brief load-switch dips near the threshold don't raise or
// clear a false warning. Caller only invokes this once vbus >= vRunOff.
void Supervisor::checkChargeHealth(float vbus) {
  // Hysteresis: which way we WANT to go depends on the current state.
  bool want = marginal_ ? (vbus < chargeClear)   // stay marginal until comfortably healthy
                        : (vbus < chargeWarn);    // only go marginal below the warn point

  if (want != marginal_) {                        // condition disagrees with current flag
    if (chgSince_ == 0) chgSince_ = millis();      // start debounce
    else if (millis() - chgSince_ >= chargeDebounceMs) {
      marginal_ = want;
      chgSince_ = 0;
      if (marginal_) { warnTick_ = millis();
        LOGW("charging MARGINAL: vbus=%.2f — loads too high or R/R weak", vbus); }
      else
        LOGI("charging recovered: vbus=%.2f", vbus);
    }
  } else {
    chgSince_ = 0;                                 // matches current state — cancel pending flip
  }

  if (marginal_ && millis() - warnTick_ >= 15000) {  // periodic nag while marginal
    warnTick_ = millis();
    LOGW("charging still marginal: vbus=%.2f", vbus);
  }
}

void Supervisor::update() {
  const bool  ign  = debounceIgn(Sensor.ignition());
  const float vbus = Sensor.busVoltage();

  switch (state_) {

    case SUP_SLEEP:
      // Real hardware deep-sleeps and wakes on the ignition edge; on the bench
      // (SIM) we must not sleep (it would drop WiFi/console), so we just idle.
      if (ign) {
        enter(SUP_ARMED);
      } else if (!Sensor.sim() && !sleepNoted_) {
        // Log once per SLEEP entry: update() runs every loop, so an unguarded
        // line here floods the console (~100 lines/s) until real deep-sleep lands.
        sleepNoted_ = true;
        LOGI("supervisor: would deep-sleep here (wake on ignition)");
        // TODO(hardware): esp_sleep_enable_ext0_wakeup(IGN_SENSE, 0);
        //                 esp_deep_sleep_start();
      }
      break;

    case SUP_ARMED:                          // key on, engine not yet confirmed
      if (!ign) { enter(SUP_SLEEP); break; }
      if (vbus >= vRunOn) {
        if (aboveSince_ == 0) {
          aboveSince_ = millis();
          LOGD("armed: vbus %.2f >= %.2f, debouncing", vbus, vRunOn);
        } else if (millis() - aboveSince_ >= runDebounceMs) {
          Relays.set(RELAY_MASTER, true);
          LOGI("supervisor: engine confirmed (vbus=%.2f) — MASTER on", vbus);
          enter(SUP_RUNNING);
        }
      } else {
        aboveSince_ = 0;
      }
      break;

    case SUP_RUNNING:                        // key on, engine running, MASTER on
      if (!ign) {
        offTimer_ = millis();
        LOGI("supervisor: key off — box held %lus (outputs without hold off after %lus)",
             static_cast<unsigned long>(holdMs() / 1000), static_cast<unsigned long>(offDelayMs / 1000));
        enter(SUP_OFF_DELAY);
        break;
      }
      if (vbus < vRunOff) {                  // engine may have stopped (key still on)
        if (belowSince_ == 0) {
          belowSince_ = millis();
          LOGD("running: vbus %.2f < %.2f, watching for stall", vbus, vRunOff);
        } else if (millis() - belowSince_ >= stallDebounceMs) {
          LOGI("supervisor: engine stopped, key on (vbus=%.2f) — POWERED (power held)", vbus);
          enter(SUP_POWERED);                // MASTER STAYS on; engine-only loads shed
        }
      } else {
        belowSince_ = 0;
        checkChargeHealth(vbus);             // marginal-charging warning lives here
        if (millis() - lastTick_ >= 2000) {
          lastTick_ = millis();
          LOGD("running: vbus=%.2f", vbus);
        }
      }
      break;

    case SUP_POWERED:                        // key on, engine OFF, MASTER still on
      if (!ign) {
        offTimer_ = millis();
        LOGI("supervisor: key off — box held %lus (outputs without hold off after %lus)",
             static_cast<unsigned long>(holdMs() / 1000), static_cast<unsigned long>(offDelayMs / 1000));
        enter(SUP_OFF_DELAY);
        break;
      }
      if (vbus >= vRunOn) {                  // engine restarted
        if (aboveSince_ == 0) {
          aboveSince_ = millis();
          LOGD("powered: vbus %.2f >= %.2f, debouncing", vbus, vRunOn);
        } else if (millis() - aboveSince_ >= runDebounceMs) {
          LOGI("supervisor: engine running again (vbus=%.2f) — RUNNING", vbus);
          enter(SUP_RUNNING);
          break;
        }
      } else {
        aboveSince_ = 0;
      }
      if (lowBattGuard(vbus, SUP_ARMED)) break;   // battery low: cut now, re-powers on engine start
      // Battery-save backstop: engine left off with the key on for too long.
      if (backstopMs && millis() - poweredSince_ >= backstopMs) {
        Relays.set(RELAY_MASTER, false);
        LOGW("supervisor: engine off + key on for %lumin — MASTER off to save battery",
             static_cast<unsigned long>(backstopMs / 60000));
        enter(SUP_ARMED);                    // master off; re-powers if the engine restarts
        break;
      }
      if (millis() - lastTick_ >= 5000) {
        lastTick_ = millis();
        LOGD("powered: vbus=%.2f (engine off, power held)", vbus);
      }
      break;

    case SUP_OFF_DELAY:                      // key off, MASTER held, counting down
      if (ign) {                             // key back on within the window — keep power
        if (vbus >= vRunOn) { LOGI("supervisor: engine running again — RUNNING"); enter(SUP_RUNNING); }
        else                { LOGI("supervisor: key back on — POWERED"); enter(SUP_POWERED); }
        break;
      }
      if (lowBattGuard(vbus, SUP_SLEEP)) break;   // battery low: end the box hold early
      if (millis() - offTimer_ >= holdMs()) {
        Relays.set(RELAY_MASTER, false);
        LOGI("supervisor: box hold expired — MASTER off");
        enter(SUP_SLEEP);
      }
      break;
  }
}
