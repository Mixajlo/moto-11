# 25. BLE GATT service v1: status + commands, passkey-bonded, NimBLE

- Status: Accepted (firmware built and host-tested 2026-12-13; on-device test pending)
- Date: 2026-12-13
- Deciders: Miki
- Builds on: [ADR-0006](0006-layered-connectivity.md) (GATT contract), [ADR-0023](0023-dashboard-mode-tablet-or-projected.md) (one app, two display modes). Related: [ADR-0021](0021-generic-outputs-per-output-config.md)

## Context
- The app runs on demo data (`FakeBike`). The ESP is the source of truth (ADR-0001), so the app
  needs a live link to it: in PROJECTED mode the phone holds it, in TABLET mode the tablet.
- ADR-0006 named the characteristics (Status, CrashFlag, EventRead, EventAck, Config) but
  fixed no byte format, security or stack.
- The phone already runs three wireless links on the bench (helmet headset, XS01, wireless
  Android Auto to the Venbas; ADR-0023). The ESP link is the fourth.
- The app can switch loads. Anyone in BLE range (shared garage, traffic lights) must not be
  able to do that, or read the bike's state.
- Flash is tight: one OTA app slot is 1.25 MB, and the firmware without BLE used 852 KB.

## Decision
- **Stack: NimBLE-Arduino 2.x**, not the Arduino core's Bluedroid BLE. With NimBLE the bench
  build is 1.13 MB (86 % of a slot); Bluedroid would be about twice the BLE overhead and
  would not leave room for OTA growth.
- **One custom 128-bit service**, UUIDs `6d6f7431-00NN-4f0b-9a3c-2b1e5d7c8a90`:

  | NN | Characteristic | Access | v1 |
  |---|---|---|---|
  | 0001 | service | | yes |
  | 0002 | **STATUS** | read + notify | yes |
  | 0003 | **COMMAND** | write (with response) | yes |
  | 0004 | CrashFlag | | reserved |
  | 0005 | EventRead | | reserved (NVS event queue) |
  | 0006 | EventAck | | reserved |
  | 0007 | Config | | reserved (ADR-0013 tunables, ADR-0021 outputs) |
  | 0008 | **OUTPUT NAMES** | read + notify | yes (2026-12-13) |
  | 0009 | **OUTPUT CONFIG** | read + notify | yes (2026-12-14, ADR-0026): OUT1–OUT4 × 5 bytes (runs-with-engine, shed, crank, at key-on 0/1/2, hold) |

  Also from ADR-0026: command `06 <1-4> <runs> <shed> <crank> <keyon> <after>` sets an output's
  behaviour (the ESP validates it), and STATUS flag **bit 7** = the battery guard cut the box
  (until the engine runs again).

- **STATUS is 16 bytes, binary, little-endian, versioned** (`src/ble_proto.h` is the
  reference). It fits the default 20-byte payload, so no MTU negotiation is needed:
  version, supervisor state, Vbus in mV, flags (ignition, engine, charge low, crank hold,
  sim, tipped, moved), output bitmasks *on / wanted / held* (bit 0 master, bits 1–4
  OUT1–OUT4, room for OUT5–OUT8 later), shed level, crash state, last motion event, crash
  countdown s, supervisor timer s, tilt deg.
- **Notifications:** on change, at most 2 per second, plus one every 5 s as a keep-alive.
- **COMMAND:** `01 <1-4> <0|1>` sets what the rider *wants* on OUT1–OUT4, exactly like a
  handlebar button: the load manager (ADR-0019) still decides. **The master relay is never
  accepted** (supervisor-owned). `02` cancels a pending crash. Anything else is rejected and
  counted.
- **Bike name** (added 2026-12-13): `03 <name>` renames the bike, 1–18 UTF-8 bytes, so the
  command fits one default 20-byte write. The ESP stores it in NVS (namespace `ble`) and uses
  it as the BLE device name: it is advertised and readable from the standard GAP Device Name
  (0x2A00), which the app reads after connecting. So every phone shows the same name, and it is
  set once on the bike, not per phone. Default `BIKE_NAME` = **`moto11`** (build flag), for
  anyone building this system. It is separate from `DEVICE_NAME`, which stays the WiFi/OTA
  hostname. Console: `ble name [<text>|reset]`.
- **Output names** (added 2026-12-13, the naming part of ADR-0021): the four switched outputs
  are generic **OUT1–OUT4, default names "Relay 1"–"Relay 4"**, because every bike feeds
  different loads. The rider names them after what they feed.
  - `04 <1-4> [name]` names an output, with the bike-name rules but up to **34 bytes**: the app
    lets the rider type **17 characters**, so 17 Cyrillic letters always fit ("Грејач на
    седиште" is 17 characters, 32 bytes). Output names aren't advertised, so they can be longer
    than the bike name (which stays 18 bytes for the scan response). The command is then up to
    36 bytes, so the app **asks for an MTU of 185** on connect (NimBLE accepts up to 255) and
    refuses a name that wouldn't fit the agreed MTU. Without a name it goes back to "Relay n".
  - The names are kept on the ESP (NVS namespace `out`, keys `n1`–`n4`, `src/out_names.{h,cpp}`).
  - **OUTPUT NAMES (0008)** holds all four, joined by newlines (up to 144 bytes with the icons,
    read with a long read). It notifies on every change; the notification may be cut to the MTU, so the
    app treats it as "changed" and reads the value again. Older firmware lacks 0008; the
    app then shows the defaults.
  - The phone, tablet, Android Auto and the link notification all show these names.
  - Console: `out`, `out name <1-4> <text|reset>`. `on/off/toggle` also accept `out1`–`out4`
    and single-word names.
  - **Icons** (same day): each output also has one of **6 icons**, drawn like dashboard
    symbols: 0 switch (default), 1 fog lights (lamp + wavy line), 2 heated grips, 3 heated seat,
    4 charging (battery + bolt), 5 aux lights (high-beam symbol). `05 <1-4> <0-5>` sets it;
    the ESP stores only the number (NVS keys `i1`–`i4`) and the app draws it. OUTPUT NAMES
    carries the four icon digits as a 5th newline-separated part; an app that
    knows only names ignores it. Console: `out icon <1-4> <switch|fog|grips|seat|charger|light>`.
  - Names and icons are labels only. What an output *does* (engine-only, shed order) is still
    the fixed per-relay policy until the rest of ADR-0021 is built.
- **Security:** every characteristic needs an **encrypted, authenticated link**: LE Secure
  Connections, bonding, MITM with a **fixed 6-digit passkey** (`BLE_PASSKEY` in the gitignored
  `secrets.h`). A phone types it once, then stays bonded. A failed pairing is disconnected.
  Console `ble unpair` forgets all bonds (lost phone). NimBLE's default limit is 3 bonds:
  the owner's phone, the wife's phone and the tablet.
- **Threading:** NimBLE callbacks only queue commands and link events. `loop()` applies them,
  so relays, loads and logging stay single-task.
- **Advertising** is always on while the ESP is awake, under the bike name, restarting after
  every disconnect.

## Consequences
- The app can replace `FakeBike` with a BLE client that mirrors `ble_proto.h` byte for byte;
  the host tests pin the layout.
- Output names are not sent yet: the app labels bits 1–4 itself until ADR-0021's per-output
  config adds names (Config characteristic, or STATUS v2).
- **Flash at 86 %.** The event queue, Config and deep-sleep work will need room. Next step
  when it gets tight: a custom partition table with two larger OTA slots (4 MB flash allows
  about 1.9 MB each, giving up SPIFFS, which we don't use).
- A fixed passkey is weaker than a per-device random one (no display on the ESP). It stops
  casual access and passive sniffing; anyone who learns the PIN can bond until `ble unpair`.
  Good enough for v1; revisit if the bike gets a display or the app a QR code pairing flow.
- WiFi (bench OTA/telnet) and BLE share the ESP32 radio. The coexistence must be checked on
  the bench (OTA while a phone is connected).
- To check: the phone carrying Android Auto, the headset, the XS01 and the ESP at once.

## Alternatives considered
- **Bluedroid (Arduino core BLE):** familiar API, but about twice the flash.
- **Text/JSON status:** easy to read in nRF Connect, but 3–5× larger, needs MTU negotiation,
  and parsing in two languages. Binary with a version byte and tests is simpler to keep in
  sync.
- **Open (unencrypted) characteristics, or Just Works pairing:** anyone in range could switch
  loads. Rejected.
- **Commands drive relays directly:** would bypass the load policy (engine-only grips, shed
  ladder, crank hold). Rejected: the app is just another button.
