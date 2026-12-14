// ===== console.cpp =====
#include <Arduino.h>
#include <TelnetStream.h>
#include <Wire.h>
#include <string.h>
#include <math.h>

#include "console.h"
#include "relays.h"
#include "sensors.h"
#include "supervisor.h"
#include "config.h"
#include "buttons.h"
#include "loads.h"
#include "motion.h"
#include "pins.h"
#include "ble_link.h"
#include "out_names.h"

namespace {

// One line buffer per input source so a half-typed serial line and a
// half-typed telnet line don't clobber each other.
char    serialBuf[64];
uint8_t serialLen = 0;
char    telnetBuf[64];
uint8_t telnetLen = 0;

// Echo to both consoles, so the result shows up wherever you typed.
void out(const char* s)   { Serial.print(s);   TelnetStream.print(s);   }
void outln(const char* s) { Serial.println(s);  TelnetStream.println(s); }
void outln()              { Serial.println();   TelnetStream.println();  }

void printHelp() {
  outln();
  outln("=== moto-11 bench relay console ===");
  outln("  status | s        show every channel + GPIO + state");
  outln("  on   <ch|all>      energise a channel (relay pulls in)");
  outln("  off  <ch|all>      de-energise a channel");
  outln("  toggle <ch>        flip a channel");
  outln("  selftest           click each relay in turn (300ms each)");
  outln("  state | sup        show engine-run state (+ countdown to next timed change)");
  outln("  timer | t          time left until the next timed state change");
  outln("  sim ign on|off     (bench) fake the ignition input");
  outln("  sim start on|off   (bench) fake the start button (cranking)");
  outln("  sim vbus <volts>   (bench) fake the bus voltage, e.g. sim vbus 13.4");
  outln("  loads              load policy: OUT1-4 wanted vs allowed, shed, why held off, box hold");
  outln("  loads want <ch> <on|off>  ask for an output like a button would (engine-only ones wait)");
  outln("  sim real | sim     switch to real sensors / back to sim");
  outln("  sensors | sense    raw INA3221 CH1-3 + IGN/START opto pins (sensors probe = re-detect)");
  outln("  i2c                scan the I2C bus");
  outln("  imu                one IMU reading: accel, tilt, gyro, temp (imu probe = re-detect)");
  outln("  imu cal            calibrate: bike still + upright for 2 s (saved in NVS)");
  outln("  motion | sec       security/crash state: tilt, park delta, events");
  outln("  crash cancel       stop a pending crash alert");
  outln("  config             list tunables (config reset = restore defaults)");
  outln("  get <key>          show one tunable");
  outln("  set <key> <val>    change + persist a tunable (validated)");
  outln("  btn                show button states + mapping");
  outln("  btn press <1-8>    simulate a button press (bench)");
  outln("  btn map <1-8> <fog|grip|spare|aux|none> [push|latch]");
  outln("                     change + persist what a button does");
  outln("  btn reset          restore the default button mapping");
  outln("  btn ring <on|off>  on = factory loop wiring, off = one wire per button");
  outln("  ble                app link: advertising, connected phones, bonds, counters");
  outln("  ble unpair         forget every bonded phone/tablet (they pair again with the PIN)");
  outln("  ble name [<text>|reset]  show / set the bike's name (BLE + app, max 18) / build default");
  outln("  out                outputs OUT1-OUT4: name, relay channel, state");
  outln("  out name <1-4> <text|reset>  name an output (app + console, max 34 bytes) / back to Relay <n>");
  outln("  out icon <1-4> <switch|fog|grips|seat|charger|light>  the output's icon in the app");
  outln("  out preset <1-4> <heater|light|charger|plain|default>  behaviour preset (ADR-0026)");
  outln("  out cfg <1-4> [runs engine|key] [shed on|off] [crank on|off] [keyon off|last|on] [after 30s|hold]");
  outln("  help | ?           this list");
  outln("  channels: master  fog  grip  spare  aux  (or out1-out4, or an output's name)");
  outln("(onboard LED: heartbeat when all off, solid ON when any relay is on)");
}

// Format a millisecond span as "9m41s" or "41s".
void fmtDuration(uint32_t ms, char* buf, size_t n) {
  uint32_t s = ms / 1000;
  if (s >= 60) snprintf(buf, n, "%lum%02lus", (unsigned long)(s / 60), (unsigned long)(s % 60));
  else         snprintf(buf, n, "%lus", (unsigned long)s);
}

void printSupState() {
  char line[140];
  // charge= is only meaningful while RUNNING (charge health isn't judged otherwise).
  const char* charge = Engine.state() != SUP_RUNNING ? "-"
                     : Engine.chargeMarginal() ? "MARGINAL" : "ok";
  snprintf(line, sizeof(line),
           "state=%s  ign=%s  vbus=%.2f  sim=%s  master=%s  charge=%s",
           Engine.stateName(),
           Sensor.ignition() ? "ON" : "off",
           Sensor.busVoltage(),
           Sensor.sim() ? "yes" : "no",
           Relays.isOn(RELAY_MASTER) ? "ON" : "off",
           charge);
  outln(line);

  const char* what = nullptr;
  uint32_t left = Engine.timeLeftMs(&what);
  if (what) {
    char d[16]; fmtDuration(left, d, sizeof(d));
    char t[140]; snprintf(t, sizeof(t), "  timer: %s in %s", what, d);
    outln(t);
  } else {
    outln("  timer: none in this state");
  }
}

// Handle "sim ..." subcommands. `a` = first arg, `b` = second (may be null).
void handleSim(const char* a, const char* b) {
  if (a && !strcasecmp(a, "ign") && b) {
    bool on = !strcasecmp(b, "on") || !strcmp(b, "1");
    Sensor.setSimIgn(on);
    out("sim ign -> "); outln(on ? "ON" : "off");
  } else if (a && !strcasecmp(a, "start") && b) {
    bool on = !strcasecmp(b, "on") || !strcmp(b, "1");
    Sensor.setSimStart(on);
    out("sim start -> "); outln(on ? "HELD (cranking)" : "released");
  } else if (a && !strcasecmp(a, "vbus") && b) {
    Sensor.setSimVbus(atof(b));
    printSupState();
  } else if (a && !strcasecmp(a, "real")) {
    Sensor.setSim(false); outln("sensors: real");
  } else if (a && !strcasecmp(a, "sim")) {
    Sensor.setSim(true);  outln("sensors: sim");
  } else {
    outln("usage: sim ign on|off  |  sim start on|off  |  sim vbus <volts>  |  sim real|sim");
  }
}

// One IMU snapshot: accel (g) + its magnitude, tilt from gravity, gyro, die temp.
// At rest the magnitude reads ~1.00 g whatever the orientation.
void printImu() {
  outln();
  if (!Sensor.imuPresent()) {
    outln("IMU: NOT found (VCC 3.3 V, GND, SDA=21, SCL=22; 'i2c' to scan, 'imu probe' to retry)");
    return;
  }
  ImuSample s;
  if (!Sensor.imuRead(s)) { outln("IMU: read failed (I2C error)"); return; }
  char l[120];
  snprintf(l, sizeof(l), "IMU @0x%02X (WHO_AM_I 0x%02X)", Sensor.imuAddress(), Sensor.imuWhoAmI());
  outln(l);
  float mag = sqrtf(s.ax * s.ax + s.ay * s.ay + s.az * s.az);
  snprintf(l, sizeof(l), "  accel  x %+6.3f  y %+6.3f  z %+6.3f g   |a| %.3f g", s.ax, s.ay, s.az, mag);
  outln(l);
  float roll  = atan2f(s.ay, s.az) * 57.2958f;
  float pitch = atan2f(-s.ax, sqrtf(s.ay * s.ay + s.az * s.az)) * 57.2958f;
  snprintf(l, sizeof(l), "  tilt   roll %+6.1f deg   pitch %+6.1f deg  (from gravity)", roll, pitch);
  outln(l);
  snprintf(l, sizeof(l), "  gyro   x %+7.2f  y %+7.2f  z %+7.2f deg/s", s.gx, s.gy, s.gz);
  outln(l);
  snprintf(l, sizeof(l), "  temp   %.1f C (die)", s.tempC);
  outln(l);
}

// Security / crash view (ADR-0020).
void printMotion() {
  outln();
  char l[140];
  const uint32_t now = millis();
  const ImuCal& c = Motion.cal();
  snprintf(l, sizeof(l), "motion: %s  context=%s  calibration=%s",
           Sensor.imuPresent() ? "IMU ok" : "NO IMU", Motion.riding() ? "RIDING" : "PARKED",
           c.valid ? "ok" : "NONE (imu cal)");
  outln(l);
  snprintf(l, sizeof(l), "  tilt from upright %5.1f deg (tip at %.0f)   tipped=%s",
           Motion.tiltDeg(), Motion.tipDeg, Motion.tipped() ? "YES" : "no");
  outln(l);
  snprintf(l, sizeof(l), "  park reference %s   delta %4.1f deg (moved at %.1f)   moved=%s",
           Motion.parkArmed() ? "set" : "settling", Motion.parkDeltaDeg(), Motion.moveDeg,
           Motion.moved() ? "YES" : "no");
  outln(l);
  static uint32_t lastN = 0, lastT = 0;
  const uint32_t n = Motion.samples();
  const float rate = (lastT && now > lastT) ? (n - lastN) * 1000.0f / (now - lastT) : 0.0f;
  lastN = n; lastT = now;
  snprintf(l, sizeof(l), "  impact %.2f g, peak since last 'motion' %.2f g (bump %.2f, crash %.1f)   crash=%s",
           Motion.impactG(), Motion.takePeakImpact(), Motion.bumpG, Motion.crashG,
           MotionMonitor::crashName(Motion.crash()));
  outln(l);
  snprintf(l, sizeof(l), "  sample rate %.0f Hz since last 'motion'", rate);
  outln(l);
  if (Motion.crash() == CR_PENDING) {
    snprintf(l, sizeof(l), "  CRASH PENDING: alert in %lus - 'crash cancel' to stop it",
             (unsigned long)(Motion.crashLeftMs(now) / 1000));
    outln(l);
  }
  snprintf(l, sizeof(l), "  events: bump %lu  moved %lu  tipped %lu  crash pending %lu / confirmed %lu / cancelled %lu",
           (unsigned long)Motion.count(MEV_BUMP), (unsigned long)Motion.count(MEV_MOVED),
           (unsigned long)Motion.count(MEV_TIPPED), (unsigned long)Motion.count(MEV_CRASH_PENDING),
           (unsigned long)Motion.count(MEV_CRASH_CONFIRMED), (unsigned long)Motion.count(MEV_CRASH_CANCELLED));
  outln(l);
  snprintf(l, sizeof(l), "  last event %s %lus ago   IMU wake INTs %lu   corrupt reads dropped %lu",
           MotionMonitor::eventName(Motion.lastEvent()),
           (unsigned long)(Motion.lastEvent() ? (now - Motion.lastEventAt()) / 1000 : 0),
           (unsigned long)Motion.wakes(), (unsigned long)(Motion.glitches() + Sensor.imuBadReads()));
  outln(l);
}

// Load policy view (ADR-0019): what the rider wants vs what is allowed, and why not.
void printLoads() {
  outln();
  char l[120];
  snprintf(l, sizeof(l), "loads: shed %s  crank hold %s  key %s%s  box hold %lus",
           Loads.shedLevel() ? "ACTIVE (shed outputs off)" : "no", Loads.crankHold() ? "ACTIVE" : "no",
           Engine.ignitionOn() ? "on" : "off", Engine.lowBattCut() ? "  BATTERY GUARD cut" : "",
           (unsigned long)(Engine.holdMs() / 1000));
  outln(l);
  outln("  out   name                want  relay  held off because");
  for (uint8_t o = 1; o <= OutputNames::COUNT; o++) {
    const RelayId r = static_cast<RelayId>(o);
    uint8_t why = Loads.blockedWhy(r);
    char reasons[64] = "";
    if (why & WHY_ENGINE_OFF) strcat(reasons, "engine-not-running ");
    if (why & WHY_CHARGE)     strcat(reasons, "charging-marginal ");
    if (why & WHY_CRANK)      strcat(reasons, "cranking ");
    if (why & WHY_KEY_OFF)    strcat(reasons, "key-off ");
    snprintf(l, sizeof(l), "  OUT%u  %-18s  %-4s  %-5s  %s", o, OutNames.get(o),
             Loads.wanted(r) ? "yes" : "no", Relays.isOn(r) ? "ON" : "off",
             why ? reasons : "-");
    outln(l);
  }
  outln("  (console on/off bypasses this; buttons and 'loads want' go through it)");
}

void printConfig() {
  outln();
  outln("config (set <key> <val> | config reset):");
  for (int i = 0; i < Config::KEY_COUNT; i++) {
    const char* k = Config::key(i);
    float v = 0;
    Cfg.getValue(k, v);
    char line[48];
    snprintf(line, sizeof(line), "  %-15s %g", k, v);
    outln(line);
  }
}

void handleSet(const char* key, const char* val) {
  const char* err = nullptr;
  if (Cfg.set(key, atof(val), &err)) {
    float v = 0; Cfg.getValue(key, v);
    char line[48];
    snprintf(line, sizeof(line), "%s = %g (saved)", key, v);
    outln(line);
  } else {
    out("rejected: "); outln(err ? err : "?");
  }
}

void printButtons() {
  outln();
  outln("buttons (btn press <1-8> to simulate, btn map to change):");
  out("  ring scan: "); outln(Btns.ring() ? "on (BTN4-7 read through the loop)" : "off");
  for (uint8_t i = 0; i < BUTTON_COUNT; i++) {
    RelayId r = Btns.mapping(i);
    char line[64];
    char source[8];
    if (Btns.inRing(i)) snprintf(source, sizeof(source), "ring");
    else                snprintf(source, sizeof(source), "gpio%u", PIN_BTN[i]);
    snprintf(line, sizeof(line), "  BTN%u  %-6s  %-7s  %-5s -> %s",
             i + 1, source,
             Btns.pressed(i) ? "PRESSED" : "-",
             Btns.latching(i) ? "latch" : "push",
             r < RELAY_COUNT ? Relays.name(r) : "(unmapped)");
    outln(line);
  }
}

// btn map <1-8> <fog|grip|spare|aux|none> [push|latch]; the type defaults to the current one.
void handleBtnMap(const char* num, const char* target, const char* type) {
  int n = num ? atoi(num) : 0;
  if (n < 1 || n > BUTTON_COUNT || !target) {
    outln("btn map <1-8> <fog|grip|spare|aux|none> [push|latch]");
    return;
  }
  uint8_t i = static_cast<uint8_t>(n - 1);

  RelayId relay = RELAY_MASTER;              // refused by configure() unless a name matches
  if (!strcasecmp(target, "none")) relay = RELAY_COUNT;
  else if (strcasecmp(target, "master")) {
    bool found = false;
    for (uint8_t r = RELAY_FOG; r < RELAY_COUNT; r++) {
      if (!strcasecmp(target, Relays.name(static_cast<RelayId>(r)))) {
        relay = static_cast<RelayId>(r);
        found = true;
      }
    }
    if (!found) { out("rejected: unknown relay "); outln(target); return; }
  }

  bool latching = Btns.latching(i);
  if (type) {
    if      (!strcasecmp(type, "latch")) latching = true;
    else if (!strcasecmp(type, "push"))  latching = false;
    else { out("rejected: unknown type "); outln(type); return; }
  }

  const char* err = nullptr;
  if (Btns.configure(i, relay, latching, &err)) printButtons();
  else { out("rejected: "); outln(err ? err : "?"); }
}

void printStatus() {
  outln();
  outln("ch       gpio  state");
  for (uint8_t i = 0; i < RELAY_COUNT; i++) {
    char line[40];
    snprintf(line, sizeof(line), "%-8s %4u  %s",
             Relays.name(static_cast<RelayId>(i)),
             Relays.pin(static_cast<RelayId>(i)),
             Relays.isOn(static_cast<RelayId>(i)) ? "ON" : "off");
    outln(line);
  }
}

// Returns RelayId index, or -1 if the token isn't a known channel: the fixed channel names,
// out1-out4, or an output's user name (single word; ADR-0021).
int findChannel(const char* tok) {
  for (uint8_t i = 0; i < RELAY_COUNT; i++)
    if (strcasecmp(tok, Relays.name(static_cast<RelayId>(i))) == 0) return i;
  if (!strncasecmp(tok, "out", 3) && tok[3] >= '1' && tok[3] <= '4' && tok[4] == 0) return tok[3] - '0';
  uint8_t out = OutNames.find(tok);
  return out ? out : -1;
}

void printOutputs() {
  outln();
  outln("out   name                icon     relay   state | runs    shed  crank  keyon  after key-off");
  static const char* const KEYON[] = { "off", "last", "on" };
  for (uint8_t o = 1; o <= OutputNames::COUNT; o++) {
    RelayId r = static_cast<RelayId>(o);
    const OutCfg c = OutNames.cfg(o);
    char l[128];
    snprintf(l, sizeof(l), "OUT%u  %-18s  %-7s  %-6s  %-5s | %-6s  %-4s  %-5s  %-5s  %s", o, OutNames.get(o),
             OutputNames::iconName(OutNames.icon(o)), Relays.name(r), Relays.isOn(r) ? "ON" : "off",
             c.engineOnly ? "engine" : "key", c.shed ? "yes" : "no", c.crank ? "yes" : "no",
             KEYON[c.keyOn < 3 ? c.keyOn : 0], c.engineOnly ? "off" : (c.hold ? "hold" : "30 s"));
    outln(l);
  }
}

// out cfg <1-4> [runs engine|key] [shed on|off] [crank on|off] [keyon off|last|on] [after 30s|hold]
// Only the named settings change; the rest keep their current values.
void handleOutCfg(int o, char* first) {
  if (o < 1 || o > OutputNames::COUNT) {
    outln("out cfg <1-4> [runs engine|key] [shed on|off] [crank on|off] [keyon off|last|on] [after 30s|hold]");
    return;
  }
  OutCfg c = OutNames.cfg(static_cast<uint8_t>(o));
  for (char* k = first; k; k = strtok(nullptr, " \t")) {
    char* v = strtok(nullptr, " \t");
    if (!v) { out("missing value for "); outln(k); return; }
    auto yes = [&](const char* s) { return !strcasecmp(s, "on") || !strcasecmp(s, "yes") || !strcmp(s, "1"); };
    if      (!strcasecmp(k, "runs"))  c.engineOnly = !strcasecmp(v, "engine");
    else if (!strcasecmp(k, "shed"))  c.shed = yes(v);
    else if (!strcasecmp(k, "crank")) c.crank = yes(v);
    else if (!strcasecmp(k, "after")) c.hold = !strcasecmp(v, "hold");
    else if (!strcasecmp(k, "keyon")) {
      if      (!strcasecmp(v, "off"))  c.keyOn = KEYON_OFF;
      else if (!strcasecmp(v, "last")) c.keyOn = KEYON_LAST;
      else if (!strcasecmp(v, "on"))   c.keyOn = KEYON_ON;
      else { outln("keyon off|last|on"); return; }
    } else { out("unknown setting: "); outln(k); return; }
  }
  const char* err = nullptr;
  if (!OutNames.setCfg(static_cast<uint8_t>(o), c, &err)) { out("rejected: "); outln(err ? err : "?"); }
}

void setOne(RelayId id, bool on) {
  Relays.set(id, on);
  char line[40];
  snprintf(line, sizeof(line), "%s -> %s", Relays.name(id), on ? "ON" : "off");
  outln(line);
}

void setAllOrOne(const char* tok, bool on) {
  if (strcasecmp(tok, "all") == 0) {
    for (uint8_t i = 0; i < RELAY_COUNT; i++) Relays.set(static_cast<RelayId>(i), on);
    outln(on ? "all -> ON" : "all -> off");
    return;
  }
  int id = findChannel(tok);
  if (id < 0) { out("unknown channel: "); outln(tok); return; }
  setOne(static_cast<RelayId>(id), on);
}

// Blocking on purpose: a manual bench check is not running concurrently with an
// OTA push, and the short delays keep the click cadence audible/measurable.
void selftest() {
  outln("selftest: clicking each relay (300ms on, 300ms gap)...");
  Relays.allOff();
  for (uint8_t i = 0; i < RELAY_COUNT; i++) {
    RelayId id = static_cast<RelayId>(i);
    char line[40];
    snprintf(line, sizeof(line), "  %s ON", Relays.name(id));
    outln(line);
    Relays.set(id, true);
    delay(300);
    Relays.set(id, false);
    delay(300);
  }
  outln("selftest done. all off.");
}

// Raw hardware readout, independent of sim: what the INA3221 and the two opto
// inputs see right now. The tool for proving the sensing wiring on the bench.
void printSensors() {
  char line[96];
  outln();
  if (Sensor.inaPresent()) {
    snprintf(line, sizeof(line), "INA3221 @0x%02X: found", Sensor.inaAddress());
    outln(line);
    for (uint8_t ch = 1; ch <= 3; ch++) {
      float v = 0, mv = 0;
      if (Sensor.inaChannel(ch, v, mv))
        snprintf(line, sizeof(line), "  CH%u  bus %6.3f V   shunt %+8.2f mV%s",
                 ch, v, mv, ch == 1 ? "   <- battery sense (vbus)" : "");
      else
        snprintf(line, sizeof(line), "  CH%u  read error", ch);
      outln(line);
    }
  } else {
    outln("INA3221: NOT found (check VCC 3.3 V, GND, SDA=21, SCL=22; 'i2c' to scan, 'sensors probe' to retry)");
  }
  // Opto logic inverts: 12 V present -> transistor on -> pin pulled LOW.
  snprintf(line, sizeof(line), "  IGN   gpio%-2u  pin %-4s -> ignition %s",
           PIN_IGN_SENSE, Sensor.ignRawLow() ? "LOW" : "HIGH",
           Sensor.ignRawLow() ? "ON (12 V sensed)" : "off");
  outln(line);
  snprintf(line, sizeof(line), "  START gpio%-2u  pin %-4s -> start %s",
           PIN_START_SENSE, Sensor.startRawLow() ? "LOW" : "HIGH",
           Sensor.startRawLow() ? "PRESSED (12 V sensed)" : "released");
  outln(line);
  snprintf(line, sizeof(line), "  supervisor uses: %s  (vbus=%.2f ign=%s)",
           Sensor.sim() ? "SIM values ('sim real' to switch)" : "REAL sensors",
           Sensor.busVoltage(), Sensor.ignition() ? "ON" : "off");
  outln(line);
  // Same snapshot as the readings above, so a watcher never pairs an old input
  // with a newer state (two separate commands can straddle a switch flip).
  snprintf(line, sizeof(line), "  state=%s  master=%s",
           Engine.stateName(), Relays.isOn(RELAY_MASTER) ? "ON" : "off");
  outln(line);
}

void i2cScan() {
#if defined(ARDUINO)
  outln("I2C scan (SDA 21, SCL 22):");
  int found = 0;
  for (uint8_t a = 1; a < 127; a++) {
    Wire.beginTransmission(a);
    if (Wire.endTransmission() == 0) {
      char line[48];
      snprintf(line, sizeof(line), "  0x%02X%s", a,
               (a >= 0x40 && a <= 0x43) ? "  (INA3221 range)"
               : (a == 0x68 || a == 0x69) ? "  (MPU-6050 IMU)" : "");
      outln(line);
      found++;
    }
  }
  if (!found) outln("  nothing answered - check power, GND, SDA/SCL not swapped, pull-ups");
#endif
}

void dispatch(char* line) {
  char* cmd = strtok(line, " \t");
  if (!cmd) return;
  char* arg  = strtok(nullptr, " \t");
  char* arg2 = strtok(nullptr, " \t");

  if (!strcasecmp(cmd, "help") || !strcmp(cmd, "?")) {
    printHelp();
  } else if (!strcasecmp(cmd, "status") || !strcasecmp(cmd, "s")) {
    printStatus();
  } else if (!strcasecmp(cmd, "on") && arg) {
    setAllOrOne(arg, true);
  } else if (!strcasecmp(cmd, "off") && arg) {
    setAllOrOne(arg, false);
  } else if (!strcasecmp(cmd, "toggle") && arg) {
    int id = findChannel(arg);
    if (id < 0) { out("unknown channel: "); outln(arg); }
    else setOne(static_cast<RelayId>(id), !Relays.isOn(static_cast<RelayId>(id)));
  } else if (!strcasecmp(cmd, "selftest")) {
    selftest();
  } else if (!strcasecmp(cmd, "state") || !strcasecmp(cmd, "sup") ||
             !strcasecmp(cmd, "timer") || !strcasecmp(cmd, "t")) {
    printSupState();
  } else if (!strcasecmp(cmd, "sim")) {
    handleSim(arg, arg2);
  } else if (!strcasecmp(cmd, "sensors") || !strcasecmp(cmd, "sense")) {
    if (arg && !strcasecmp(arg, "probe")) {
      outln(Sensor.probeIna() ? "INA3221 found" : "INA3221 not found");
    }
    printSensors();
  } else if (!strcasecmp(cmd, "imu")) {
    if (arg && !strcasecmp(arg, "probe")) outln(Sensor.probeImu() ? "IMU found" : "IMU not found");
    if (arg && !strcasecmp(arg, "cal")) {
      if (!Sensor.imuPresent()) { outln("no IMU"); return; }
      Motion.startCal(millis());
      outln("calibrating: keep it still and upright for 2 s... ('motion' shows the result)");
      return;
    }
    printImu();
  } else if (!strcasecmp(cmd, "motion") || !strcasecmp(cmd, "sec")) {
    printMotion();
  } else if (!strcasecmp(cmd, "crash") && arg && !strcasecmp(arg, "cancel")) {
    Motion.cancelCrash(millis());
    printMotion();
  } else if (!strcasecmp(cmd, "ble")) {
    if (arg && !strcasecmp(arg, "unpair")) outln(Ble.clearBonds() ? "all bonds deleted" : "unpair failed");
    if (arg && !strcasecmp(arg, "name")) {
      if (!arg2) {
        out("bike name: "); outln(Ble.name());
      } else if (!strcasecmp(arg2, "reset")) {
        Ble.resetName();
      } else {
        // A name may have spaces: arg2 + the rest of the line.
        char name[40];
        const char* rest = strtok(nullptr, "");
        snprintf(name, sizeof(name), "%s%s%s", arg2, rest ? " " : "", rest ? rest : "");
        if (!Ble.setName(name)) outln("invalid name: 1-18 bytes, no control characters");
      }
    }
    Ble.printTo([](const char* s) { outln(s); });
  } else if (!strcasecmp(cmd, "out")) {
    if (arg && !strcasecmp(arg, "name")) {
      int o = arg2 ? atoi(arg2) : 0;
      char* first = strtok(nullptr, " \t");
      if (o < 1 || o > OutputNames::COUNT || !first) {
        outln("out name <1-4> <text|reset>");
      } else if (!strcasecmp(first, "reset")) {
        OutNames.reset(static_cast<uint8_t>(o));
      } else {
        // A name may have spaces: the first word + the rest of the line.
        char name[64];
        const char* rest = strtok(nullptr, "");
        snprintf(name, sizeof(name), "%s%s%s", first, rest ? " " : "", rest ? rest : "");
        if (!OutNames.set(static_cast<uint8_t>(o), name)) outln("invalid name: 1-34 bytes (17 Cyrillic letters), no control characters");
      }
    } else if (arg && !strcasecmp(arg, "icon")) {
      int o = arg2 ? atoi(arg2) : 0;
      int ic = OutputNames::iconFromName(strtok(nullptr, " \t"));
      if (o < 1 || o > OutputNames::COUNT || ic < 0) outln("out icon <1-4> <switch|fog|grips|seat|charger|light>");
      else OutNames.setIcon(static_cast<uint8_t>(o), static_cast<uint8_t>(ic));
    } else if (arg && !strcasecmp(arg, "cfg")) {
      handleOutCfg(arg2 ? atoi(arg2) : 0, strtok(nullptr, " \t"));
    } else if (arg && !strcasecmp(arg, "preset")) {
      int o = arg2 ? atoi(arg2) : 0;
      const char* name = strtok(nullptr, " \t");
      OutPreset p;
      if (o < 1 || o > OutputNames::COUNT || !name) outln("out preset <1-4> <heater|light|charger|plain|default>");
      else if (!strcasecmp(name, "default")) OutNames.resetCfg(static_cast<uint8_t>(o));
      else if (!LoadManager::presetFromName(name, p)) outln("presets: heater, light, charger, plain, default");
      else OutNames.setCfg(static_cast<uint8_t>(o), LoadManager::preset(p));
    }
    printOutputs();
  } else if (!strcasecmp(cmd, "i2c")) {
    i2cScan();
  } else if (!strcasecmp(cmd, "config")) {
    if (arg && !strcasecmp(arg, "reset")) { Cfg.resetDefaults(); outln("config reset to defaults"); }
    else printConfig();
  } else if (!strcasecmp(cmd, "get") && arg) {
    float v = 0;
    if (Cfg.getValue(arg, v)) { char l[48]; snprintf(l, sizeof(l), "%s = %g", arg, v); outln(l); }
    else { out("unknown key: "); outln(arg); }
  } else if (!strcasecmp(cmd, "set") && arg && arg2) {
    handleSet(arg, arg2);
  } else if (!strcasecmp(cmd, "loads")) {
    if (arg && !strcasecmp(arg, "want") && arg2) {
      int id = findChannel(arg2);
      char* v = strtok(nullptr, " \t");
      if (id <= RELAY_MASTER || !v) outln("loads want <out1-4|name> <on|off>");
      else Loads.request(static_cast<RelayId>(id), !strcasecmp(v, "on") || !strcmp(v, "1"));
    }
    printLoads();
  } else if (!strcasecmp(cmd, "btn")) {
    if (arg && !strcasecmp(arg, "press") && arg2) {
      int n = atoi(arg2);
      if (n >= 1 && n <= BUTTON_COUNT) Btns.fire(static_cast<uint8_t>(n - 1));
      else outln("btn press <1-8>");
    } else if (arg && !strcasecmp(arg, "map")) {
      char* target = strtok(nullptr, " \t");
      handleBtnMap(arg2, target, strtok(nullptr, " \t"));
    } else if (arg && !strcasecmp(arg, "reset")) {
      Btns.resetMapping();
      printButtons();
    } else if (arg && !strcasecmp(arg, "ring")) {
      if (arg2 && !strcasecmp(arg2, "on"))       { Btns.setRing(true);  printButtons(); }
      else if (arg2 && !strcasecmp(arg2, "off")) { Btns.setRing(false); printButtons(); }
      else outln("btn ring <on|off>");
    } else printButtons();
  } else {
    out("? unknown command: "); outln(cmd);
    printHelp();
  }
}

// Pull all available bytes from one stream into its line buffer; dispatch on \n.
void feed(Stream& io, char* buf, uint8_t& len, uint8_t cap) {
  while (io.available()) {
    char c = static_cast<char>(io.read());
    if (c == '\r') continue;
    if (c == '\n') {
      buf[len] = '\0';
      if (len > 0) dispatch(buf);
      len = 0;
    } else if (len < cap - 1) {
      buf[len++] = c;
    } else {
      len = 0;  // overrun — drop the line rather than wrap garbage
    }
  }
}

}  // namespace

void consoleBegin() {
  printHelp();
}

void consolePoll(bool telnetUp) {
  feed(Serial, serialBuf, serialLen, sizeof(serialBuf));
  if (telnetUp)
    feed(TelnetStream, telnetBuf, telnetLen, sizeof(telnetBuf));
}
