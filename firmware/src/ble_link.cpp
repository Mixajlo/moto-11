// ===== ble_link.cpp — see ble_link.h (ADR-0025) =====
#include "ble_link.h"

#include <NimBLEDevice.h>
#include <Preferences.h>
#include <string.h>

#include "secrets.h"
#include "ble_proto.h"
#include "log.h"
#include "relays.h"
#include "loads.h"
#include "supervisor.h"
#include "sensors.h"
#include "motion.h"
#include "out_names.h"

#ifndef BLE_PASSKEY
#error "Add  #define BLE_PASSKEY 123456  (your own 6 digits) to include/secrets.h - see secrets.h.example"
#endif

BleLink Ble;

namespace {

// 128-bit UUIDs: "moto1" prefix 6d6f7431, the 2nd group numbers the attribute.
// Reserved in this service: 0004 CrashFlag, 0005 EventRead, 0006 EventAck, 0007 Config.
const char* UUID_SERVICE = "6d6f7431-0001-4f0b-9a3c-2b1e5d7c8a90";
const char* UUID_STATUS  = "6d6f7431-0002-4f0b-9a3c-2b1e5d7c8a90";
const char* UUID_COMMAND = "6d6f7431-0003-4f0b-9a3c-2b1e5d7c8a90";
const char* UUID_NAMES   = "6d6f7431-0008-4f0b-9a3c-2b1e5d7c8a90";   // OUT1-OUT4 names
const char* UUID_OUTCFG  = "6d6f7431-0009-4f0b-9a3c-2b1e5d7c8a90";   // OUT1-OUT4 behaviour (ADR-0026)

constexpr uint32_t BUILD_EVERY_MS  = 250;    // re-sample the status this often
constexpr uint32_t NOTIFY_MIN_MS   = 500;    // at most 2 notifications/s on changes
constexpr uint32_t NOTIFY_KEEP_MS  = 5000;   // and one every 5 s even if nothing changed

NimBLEServer*         server   = nullptr;
NimBLECharacteristic* chStatus = nullptr;
NimBLECharacteristic* chNames  = nullptr;
uint32_t              namesVer = 0;   // OutNames.version() last published
NimBLECharacteristic* chOutCfg = nullptr;
uint32_t              cfgVer   = 0;   // OutNames.cfgVersion() last published

QueueHandle_t cmdQueue = nullptr;   // decoded commands, BLE task -> loop()

// Link events, BLE task -> loop() (logged there: logging is not safe from the BLE task).
enum EvType : uint8_t { EV_CONNECT, EV_DISCONNECT, EV_AUTH_OK, EV_AUTH_FAIL, EV_BAD_CMD, EV_SUBSCRIBE };
struct LinkEvent { EvType type; int value; char addr[18]; };
QueueHandle_t evQueue = nullptr;

// Links that have STATUS notifications switched on (only those count as notified).
volatile int subscribers = 0;

void postEvent(EvType t, int value, const NimBLEConnInfo* ci) {
  LinkEvent e{ t, value, "" };
  if (ci) strlcpy(e.addr, ci->getAddress().toString().c_str(), sizeof(e.addr));
  xQueueSend(evQueue, &e, 0);   // drop if full: it is only a log line
}

class ServerCb : public NimBLEServerCallbacks {
  void onConnect(NimBLEServer*, NimBLEConnInfo& ci) override { postEvent(EV_CONNECT, 0, &ci); }

  void onDisconnect(NimBLEServer*, NimBLEConnInfo& ci, int reason) override {
    postEvent(EV_DISCONNECT, reason, &ci);
    // advertiseOnDisconnect(true) restarts advertising by itself.
  }

  // We "display" a fixed PIN; the phone's user types it once when bonding.
  uint32_t onPassKeyDisplay() override { return BLE_PASSKEY; }

  void onAuthenticationComplete(NimBLEConnInfo& ci) override {
    bool ok = ci.isEncrypted() && ci.isAuthenticated();
    postEvent(ok ? EV_AUTH_OK : EV_AUTH_FAIL, ci.isBonded() ? 1 : 0, &ci);
    if (!ok) server->disconnect(ci);   // wrong PIN / no MITM protection: drop the link
  }
};

class CommandCb : public NimBLECharacteristicCallbacks {
  void onWrite(NimBLECharacteristic* c, NimBLEConnInfo& ci) override {
    NimBLEAttValue v = c->getValue();
    bleproto::Command cmd;
    if (bleproto::decodeCommand(v.data(), v.size(), cmd)) {
      if (xQueueSend(cmdQueue, &cmd, 0) != pdTRUE) postEvent(EV_BAD_CMD, -1, &ci);  // queue full
    } else {
      postEvent(EV_BAD_CMD, v.size() ? v.data()[0] : -2, &ci);
    }
  }
};

class StatusCb : public NimBLECharacteristicCallbacks {
  // subValue: 0 = off, 1 = notify, 2 = indicate. NimBLE also reports 0 when a
  // subscribed link drops.
  void onSubscribe(NimBLECharacteristic*, NimBLEConnInfo& ci, uint16_t subValue) override {
    if (subValue) subscribers = subscribers + 1;
    else if (subscribers > 0) subscribers = subscribers - 1;
    postEvent(EV_SUBSCRIBE, subValue, &ci);
  }
};

ServerCb  serverCb;
CommandCb commandCb;
StatusCb  statusCb;

bleproto::Status snapshot(uint32_t now) {
  using namespace bleproto;
  Status s;
  s.state  = static_cast<uint8_t>(Engine.state());
  s.vbusMv = voltsToMv(Sensor.busVoltage());

  uint8_t f = 0;
  if (Engine.ignitionOn())      f |= F_IGNITION;
  if (Engine.engineRunning())   f |= F_ENGINE;
  if (Engine.chargeMarginal())  f |= F_CHARGE_LOW;
  if (Loads.crankHold())        f |= F_CRANK;
  if (Sensor.sim())             f |= F_SIM;
  if (Motion.tipped())          f |= F_TIPPED;
  if (Motion.moved())           f |= F_MOVED;
  if (Engine.lowBattCut())      f |= F_LOW_BATT;
  s.flags = f;

  for (uint8_t i = 0; i < RELAY_COUNT && i < 8; i++) {
    RelayId r = static_cast<RelayId>(i);
    bool on = Relays.isOn(r);
    bool want = (r == RELAY_MASTER) ? on : Loads.wanted(r);
    if (on)   s.outOn     |= 1 << i;
    if (want) s.outWanted |= 1 << i;
    if (r != RELAY_MASTER && want && Loads.blockedWhy(r) != WHY_NONE) s.outHeld |= 1 << i;
  }
  s.shedLevel  = Loads.shedLevel();
  s.crash      = static_cast<uint8_t>(Motion.crash());
  s.lastEvent  = static_cast<uint8_t>(Motion.lastEvent());
  s.crashLeftS = msToSecs(Motion.crashLeftMs(now));
  s.timerLeftS = msToSecs(Engine.timeLeftMs());
  s.tiltDeg    = degToU8(Motion.tiltDeg());
  return s;
}

const char* relayLabel(uint8_t i) {
  const char* n = OutNames.get(i);
  return n ? n : Relays.name(static_cast<RelayId>(i));
}

// Put the current OUT1-OUT4 names in the NAMES characteristic; notify = tell subscribers.
void publishNames(bool notify) {
  const char* names[bleproto::OUTPUT_COUNT];
  uint8_t icons[bleproto::OUTPUT_COUNT];
  for (uint8_t i = 0; i < bleproto::OUTPUT_COUNT; i++) {
    names[i] = OutNames.get(bleproto::OUTPUT_FIRST + i);
    icons[i] = OutNames.icon(bleproto::OUTPUT_FIRST + i);
  }
  uint8_t buf[bleproto::NAMES_MAX_LEN];
  size_t n = bleproto::encodeNames(names, icons, buf, sizeof(buf));
  chNames->setValue(buf, n);
  namesVer = OutNames.version();
  if (notify) chNames->notify();   // may be cut to the MTU: the app reads the full value again
}

// Put the current OUT1-OUT4 behaviour in the OUTPUT CONFIG characteristic (20 bytes).
void publishOutCfg(bool notify) {
  bleproto::OutCfgWire w[bleproto::OUTPUT_COUNT];
  for (uint8_t i = 0; i < bleproto::OUTPUT_COUNT; i++) {
    const OutCfg c = OutNames.cfg(bleproto::OUTPUT_FIRST + i);
    w[i].engineOnly = c.engineOnly; w[i].shed = c.shed; w[i].crank = c.crank;
    w[i].keyOn = c.keyOn; w[i].hold = c.hold;
  }
  uint8_t buf[bleproto::OUT_CFG_LEN];
  bleproto::encodeOutCfg(w, buf);
  chOutCfg->setValue(buf, sizeof(buf));
  cfgVer = OutNames.cfgVersion();
  if (notify) chOutCfg->notify();
}

}  // namespace

namespace {
const char* NVS_NS   = "ble";
const char* KEY_NAME = "name";
}  // namespace

void BleLink::begin(const char* defaultName) {
  strlcpy(defName_, defaultName, sizeof(defName_));
  strlcpy(name_, defName_, sizeof(name_));
  {
    Preferences p;
    p.begin(NVS_NS, true);
    String saved = p.isKey(KEY_NAME) ? p.getString(KEY_NAME, "") : String();
    p.end();
    if (saved.length() &&
        bleproto::validName(reinterpret_cast<const uint8_t*>(saved.c_str()), saved.length())) {
      strlcpy(name_, saved.c_str(), sizeof(name_));
    }
  }
  const char* deviceName = name_;
  cmdQueue = xQueueCreate(8, sizeof(bleproto::Command));
  evQueue  = xQueueCreate(8, sizeof(LinkEvent));

  NimBLEDevice::init(deviceName);
  // Bond + MITM + LE Secure Connections; we can only "display" (a fixed PIN).
  NimBLEDevice::setSecurityAuth(true, true, true);
  NimBLEDevice::setSecurityIOCap(BLE_HS_IO_DISPLAY_ONLY);
  NimBLEDevice::setSecurityPasskey(BLE_PASSKEY);

  server = NimBLEDevice::createServer();
  server->setCallbacks(&serverCb, false);
  server->advertiseOnDisconnect(true);

  NimBLEService* svc = server->createService(UUID_SERVICE);
  chStatus = svc->createCharacteristic(
      UUID_STATUS,
      NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::READ_ENC | NIMBLE_PROPERTY::READ_AUTHEN |
      NIMBLE_PROPERTY::NOTIFY);
  chStatus->setCallbacks(&statusCb);
  NimBLECharacteristic* chCmd = svc->createCharacteristic(
      UUID_COMMAND,
      NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_ENC | NIMBLE_PROPERTY::WRITE_AUTHEN);
  chCmd->setCallbacks(&commandCb);   // not owned/deleted by NimBLE
  chNames = svc->createCharacteristic(
      UUID_NAMES,
      NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::READ_ENC | NIMBLE_PROPERTY::READ_AUTHEN |
      NIMBLE_PROPERTY::NOTIFY);
  publishNames(false);
  chOutCfg = svc->createCharacteristic(
      UUID_OUTCFG,
      NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::READ_ENC | NIMBLE_PROPERTY::READ_AUTHEN |
      NIMBLE_PROPERTY::NOTIFY);
  publishOutCfg(false);

  uint8_t buf[bleproto::STATUS_LEN];
  bleproto::encodeStatus(snapshot(millis()), buf);
  chStatus->setValue(buf, sizeof(buf));
  svc->start();

  NimBLEAdvertising* adv = NimBLEDevice::getAdvertising();
  adv->setName(deviceName);
  adv->addServiceUUID(UUID_SERVICE);
  adv->enableScanResponse(true);   // the 128-bit UUID + name don't both fit in 31 bytes
  started_ = adv->start();
  LOGI("BLE: advertising as \"%s\" (%s), %d bonded", name_,
       started_ ? "ok" : "FAILED", bonds());
}

bool BleLink::setName(const char* n) {
  if (!n || !bleproto::validName(reinterpret_cast<const uint8_t*>(n), strlen(n))) return false;
  strlcpy(name_, n, sizeof(name_));
  Preferences p;
  p.begin(NVS_NS, false);
  p.putString(KEY_NAME, name_);
  p.end();
  applyName();
  return true;
}

void BleLink::resetName() {
  Preferences p;
  p.begin(NVS_NS, false);
  p.remove(KEY_NAME);
  p.end();
  strlcpy(name_, defName_, sizeof(name_));
  applyName();
}

// GAP device name (what a connected app reads) + the advertised name (what a scan shows).
void BleLink::applyName() {
  LOGI("BLE: bike name is now \"%s\"", name_);
  if (!started_) return;
  NimBLEDevice::setDeviceName(name_);
  NimBLEAdvertising* adv = NimBLEDevice::getAdvertising();
  bool wasOn = adv->isAdvertising();
  if (wasOn) adv->stop();
  adv->setName(name_);
  if (wasOn) adv->start();
}

uint8_t BleLink::connected() const { return server ? server->getConnectedCount() : 0; }
int     BleLink::bonds() const { return started_ ? NimBLEDevice::getNumBonds() : 0; }

bool BleLink::clearBonds() {
  if (!started_) return false;
  // Drop open links first so nobody keeps using keys we are about to delete.
  for (uint16_t h : server->getPeerDevices()) server->disconnect(h);
  return NimBLEDevice::deleteAllBonds();
}

void BleLink::sendStatus(uint32_t now) {
  uint8_t buf[bleproto::STATUS_LEN];
  bleproto::encodeStatus(snapshot(now), buf);
  bool changed = !haveLast_ || memcmp(buf, last_, sizeof(buf)) != 0;
  if (changed) {
    chStatus->setValue(buf, sizeof(buf));   // reads always get the fresh value
    memcpy(last_, buf, sizeof(buf));
    haveLast_ = true;
  }
  if (connected() == 0) subscribers = 0;   // belt and braces
  if (subscribers <= 0) return;           // nobody listening: reads still get the value
  uint32_t since = now - lastNotify_;
  if ((changed && since >= NOTIFY_MIN_MS) || since >= NOTIFY_KEEP_MS) {
    chStatus->setValue(buf, sizeof(buf));
    if (chStatus->notify()) notifies++;
    lastNotify_ = now;
  }
}

void BleLink::update() {
  if (!started_) return;
  uint32_t now = millis();

  LinkEvent e;
  while (xQueueReceive(evQueue, &e, 0) == pdTRUE) {
    switch (e.type) {
      case EV_CONNECT:    LOGI("BLE: %s connected", e.addr); break;
      case EV_DISCONNECT: LOGI("BLE: %s disconnected (reason 0x%X)", e.addr, e.value); break;
      case EV_AUTH_OK:    LOGI("BLE: %s paired%s", e.addr, e.value ? " + bonded" : ""); break;
      case EV_AUTH_FAIL:  LOGW("BLE: %s pairing failed (wrong PIN?) - dropped", e.addr); break;
      case EV_SUBSCRIBE:  LOGI("BLE: %s status updates %s", e.addr, e.value ? "on" : "off"); break;
      case EV_BAD_CMD:    rejected++; LOGW("BLE: %s bad command (op %d) ignored", e.addr, e.value); break;
    }
  }

  bleproto::Command c;
  while (xQueueReceive(cmdQueue, &c, 0) == pdTRUE) {
    commands++;
    if (c.op == bleproto::OP_SET_OUTPUT) {
      LOGI("BLE: want %s %s", relayLabel(c.output), c.on ? "on" : "off");
      Loads.request(static_cast<RelayId>(c.output), c.on);
    } else if (c.op == bleproto::OP_SET_NAME) {
      LOGI("BLE: rename to \"%s\"", c.name);
      setName(c.name);
    } else if (c.op == bleproto::OP_SET_OUT_NAME) {
      if (c.name[0]) { LOGI("BLE: name OUT%u \"%s\"", c.output, c.name); OutNames.set(c.output, c.name); }
      else           { LOGI("BLE: reset OUT%u name", c.output); OutNames.reset(c.output); }
    } else if (c.op == bleproto::OP_SET_OUT_ICON) {
      LOGI("BLE: OUT%u icon %s", c.output, OutputNames::iconName(c.icon));
      OutNames.setIcon(c.output, c.icon);
    } else if (c.op == bleproto::OP_SET_OUT_CFG) {
      OutCfg oc;
      oc.engineOnly = c.cfg.engineOnly; oc.shed = c.cfg.shed; oc.crank = c.cfg.crank;
      oc.keyOn = c.cfg.keyOn; oc.hold = c.cfg.hold;
      const char* err = nullptr;
      if (!OutNames.setCfg(c.output, oc, &err)) { rejected++; LOGW("BLE: OUT%u behaviour refused: %s", c.output, err); }
    } else if (c.op == bleproto::OP_CRASH_CANCEL) {
      LOGI("BLE: crash cancel");
      Motion.cancelCrash(now);
    }
    lastBuild_ = 0;   // show the result straight away
    lastNotify_ = now - NOTIFY_MIN_MS;
  }

  // Names changed (app or console): publish and tell the app to re-read them.
  if (OutNames.version() != namesVer) publishNames(connected() > 0);
  if (OutNames.cfgVersion() != cfgVer) publishOutCfg(connected() > 0);

  if (lastBuild_ == 0 || now - lastBuild_ >= BUILD_EVERY_MS) {
    lastBuild_ = now ? now : 1;
    sendStatus(now);
  }
}

void BleLink::printTo(void (*outln)(const char*)) const {
  char l[96];
  snprintf(l, sizeof(l), "BLE: \"%s\" %s   connected %u   bonded %d   PIN in secrets.h", name_,
           started_ ? "advertising" : "NOT started", connected(), bonds());
  outln(l);
  snprintf(l, sizeof(l), "  subscribed %d   status notifies %lu   commands %lu   rejected %lu", subscribers,
           (unsigned long)notifies, (unsigned long)commands, (unsigned long)rejected);
  outln(l);
  if (!server) return;
  for (uint16_t h : server->getPeerDevices()) {
    NimBLEConnInfo ci = server->getPeerInfoByHandle(h);
    snprintf(l, sizeof(l), "  peer %s  %s%s%s", ci.getAddress().toString().c_str(),
             ci.isEncrypted() ? "encrypted" : "NOT encrypted",
             ci.isAuthenticated() ? " + PIN" : "", ci.isBonded() ? " + bonded" : "");
    outln(l);
  }
}
