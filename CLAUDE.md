# moto-11 — V-Strom DL650 Smart Cockpit

Modular ESP32-based smart-cockpit, accessory, and security system for a **2013 Suzuki
V-Strom DL650**. Hardware + firmware + documentation monorepo. Built on weekends; the
philosophy is **"fairings off once"** — provision generously now, upgrade in place later.

## Hardware platform
- **Bike-side controller:** ESP32-WROOM-32D — always-hot, deep-sleeps when parked, wakes
  on ignition. **Two physical units**: a *bench twin* for regression testing and the
  *bike unit*. Identical firmware, distinguished only by `DEVICE_NAME`.
- **Dashboard:** a *thin* BLE display, chosen by an app setting (ADR-0023). **TABLET mode:** a
  full Android tablet (Galaxy Tab Active5 target; the kids' spare tablet for bench tests) runs our
  app and is the BLE central. **PROJECTED mode:** the app runs on the phone (BLE central) and shows
  Android Auto templates on a mirror-only screen (Venbas 6.86" bought 2026-11-28). Android Auto
  only, no CarPlay. The ESP is authoritative and mode-agnostic; the display is UI only and never
  decides.
- **Phone:** navigation, connectivity, and BLE relay client when parked.
- USB-UART on the ESP boards is **CP2102** (needs the Silicon Labs CP210x driver on Windows).

## Architecture & philosophy
- ESP32 = single source of truth for all bike logic. The dashboard (tablet or projected) renders, never decides.
- **Bench-twin-first:** every change is proven on the bench twin before it touches the bike
  unit. OTA with **A/B rollback** so a bad flash can never brick the bike.
- v1 = on/off control via the mechanical relay box; v2 = MOSFET/PWM dimming as a drop-in on
  the same GPIO enable lines.

## Hard constraints — do not violate
- **Colourblind-safe output, always.** Any diagram, chart, UI, or document uses the
  **Okabe-Ito palette** and never encodes meaning by colour alone — always pair colour with
  line pattern + a text label/tag. The owner is colourblind; this is non-negotiable across
  firmware UI, docs, and any tooling.
- **Fail-safe direction matters.** Accessories (fog, grips, tablet) are **fail-OFF** (ESP
  dies → they go dark, which is safe). Headlights are **fail-ON** (ESP dies → they stay lit).
  The ESP must never be the single point that can leave the bike dark.
- **Safety-critical lighting is never solely behind the ESP** — headlights stay *outside* the
  master-gated relay box.

## Locked-in technical decisions
- **Charging:** series R/R (Shindengen SH775 / SH847), not a MOSFET unit (still shunt).
  Stator: **measure with the INA3221 before any upgrade** — do not pre-emptively replace it.
- **Engine-run detection:** `engineRunning = ignitionHIGH && (Vbus >= 13.2 V)`. Resolves the
  charger-vs-running ambiguity (a tender can't fake it because the key is off). **Power model
  (ADR-0012):** the ignition key is the master switch — once powered, accessories stay on until
  key-off; engine-run only gates first power-on and separates `RUNNING` (charging) from `POWERED`
  (engine off, key on — stall/kill/stop keep power). 10-min POWERED backstop saves the battery
  on a forgotten key; charge-marginal warning (hysteresis 13.4 V warn / 13.6 V clear + 5 s
  debounce, so ripple/transients don't false-trigger) when running but barely charging. Ladder:
  V_RUN_OFF 12.9 < V_RUN_ON 13.2 < CHARGE_WARN 13.4 < CHARGE_CLEAR 13.6.
- **Relay coil drive:** ULN2803A Darlington array, 5 of 8 channels (ADR-0018). The relay box's
  commoned coil **pin 86 is reused as the +12 V coil rail** (wired to the box's own master-gated
  red supply); each white **pin-85 wire is low-side sunk** by one ULN channel on **J3** (FOG/
  GRIP/SPARE/AUX = ch2–5). The external master relay is on **J2** (J2.1 always-hot coil +,
  J2.2 = ch1). ULN **COM (pin 10) → `+12V_PROT`, always-hot, on-board** (*not* the gated box
  rail; ADR-0017) gives internal flyback, so **no external 1N4007s**.
  Active-HIGH (GPIO high → relay on). 10 kΩ pull-down on every ULN input for boot safety.
- **Box gating:** an external ESP-driven **master relay** gates the whole combo box on the
  engine-run signal; this also turns the box's 5 A / 30 A direct-out fuses into engine-switched
  feeds. The **ESP is powered from its own always-hot battery tap (inline 2 A fuse), NOT from
  the box** — it must outlive the master relay for the off-delay and parked sentinel.
- **Headlights:** a **5-pin relay whose coil is driven from the start-button signal**: bulbs on
  **87a** (NC), 30 on an ignition-switched fused feed. Cranking drops the bulbs (factory cranking
  cut, relieves the starter switch); otherwise lit. **No ESP, no ULN** in the path: fail-ON by
  construction (ADR-0004 amendment, ADR-0018). Load-shed priority: **grips → fog** only; the ESP
  never sheds forward light.
- **Sensing:** INA3221 (3-ch; was INA226 — ADR-0011) over I²C for bus voltage (engine-run +
  battery telemetry). **Always sense
  on a dedicated lead to the battery +** (zero current = no IR drop); never on a load-carrying
  wire. PC817 2-channel opto isolates two 12 V inputs: ignition/run-sense and start-button/
  headlight-feed sense (logic inverts — 12 V present pulls the GPIO low).
- **Connectivity (layered):** riding = the dashboard device's radio (tablet in TABLET mode,
  phone in PROJECTED mode); parked (shared underground garage,
  no WiFi) = opportunistic BLE relay through the owner's/wife's phones draining an NVS event
  queue; v2 = dedicated LTE Cat-M/NB-IoT + GPS + backup LiPo.
- **CAN:** the 2013 DL650 has **no CAN** — its data is **K-line SDS** (6-pin diagnostic port).
  CAN is reserved for the owner's *own* module network (ESP32 TWAI + SN65HVD230 transceiver,
  twisted pair, 120 Ω at both ends).
- **Security/telemetry:** multi-wake (ignition / IMU motion / 24 h timer). 6-axis IMU for
  crash + theft + tilt. Crash → corroborate (orientation + was-moving) → 30 s cancel window →
  SMS via the dashboard device (tablet LTE, or the phone in PROJECTED mode).

## Repository layout
- `firmware/` — PlatformIO project. **This is the PlatformIO root — open it directly in VS Code.** (MIT)
- `hardware/` — KiCad boards and relay-box as-built notes. (CERN-OHL-P)
  - `mainboard/`: the ESP carrier; master relay + max 4 relay outputs OUT1–OUT4.
  - `pwm-board/`: PCA9685 + 4× 8 A MOSFET on the mainboard's J6 I²C header, OUT5–OUT8
    (ADR-0022).
  - Fab zips go in `*/fab-v1/` and are never committed.
- `harness/`  — WireViz source + rendered output.
- `docs/`     — `electrical-plan.html` and `wiring-schematic.html` (authoritative design
                references), `bench-relay-guide.html` (hands-on bench walkthrough), `adr/`
                decision records, build log. Published via GitHub Pages from `/docs`
                (`.nojekyll` → HTML served as-is, so Pages-facing docs are HTML; markdown like
                ADRs is read on GitHub). (CC-BY-4.0)
- `app/`      — Android app (Kotlin, Gradle; **open `app/` itself in Android Studio**, module
                `mobile/`). Live over BLE (ADR-0025, `ble/BleBike.kt` + `ble/StatusCodec.kt`, which
                mirrors `firmware/src/ble_proto.h`) or demo data (`FakeBike`), switchable; Android
                Auto grid of tiles (Car App Library, IOT). Build/install: `tools/build-app.ps1`.
                See `app/README.md`. (MIT)
- `tools/`    — PC-side scripts that drive the ESP console (run with PlatformIO's Python,
                which ships pyserial). `run-relay-test.ps1 [-Mode bench|bike]` = guided
                relay/load walk-through in its own window. **Every reusable script Claude
                writes goes here (never left in a scratch dir)** and gets a line in
                `tools/README.md`. (MIT)

## Firmware
- PlatformIO: `platform = espressif32`, `board = esp32dev`, `framework = arduino`.
- Environments: `bench` / `bench_ota` / `bike` / `bike_ota`. Shared `src/`; `DEVICE_NAME` is
  set per environment via a build flag.
- Credentials live in `firmware/include/secrets.h` (**gitignored**; `secrets.h.example` is the
  committed template). The OTA password in `secrets.h` must match `--auth` in `platformio.ini`.
- GPIO pin map lives in `src/pins.h` (ADR-0009): relay enables `MASTER_EN`/`FOG_EN`/`GRIP_EN`/
  `SPARE`/`AUX_EN` = GPIO 13/25/26/27/12 (active-HIGH into ULN in1–5; GPIO 12 is a strapping pin,
  must be LOW at reset, held by its pull-down; ADR-0018), `IGN_SENSE` = GPIO 34 (RTC wake),
  I²C = 21/22, onboard LED = 2, aux buttons `PIN_BTN[8]` = GPIO 4/14/16/17/18/19/23/32
  (ADR-0014, active-LOW dry contacts).
- `RelayController` (`src/relays.{h,cpp}`) owns the five coil enables `master/fog/grip/spare/aux`
  (fail-OFF at boot). A
  serial/Telnet **bench console** (`src/console.{h,cpp}`) drives them by hand: `status`, `on/off
  <ch|all>`, `toggle <ch>`, `selftest`. Onboard LED = heartbeat when all off, solid when any on.
- Engine-run supervisor (`src/supervisor.{h,cpp}`, ADR-0012): `SLEEP→ARMED→RUNNING⇄POWERED` +
  `OFF_DELAY`, drives the master relay; reads via `src/sensors.{h,cpp}` (bench SIM until the
  INA3221/opto are wired — console `sim ign`/`sim vbus`). Real mode: INA3221 CH1 via the
  library-free driver `src/ina3221.{h,cpp}` (0x40, 128-sample averaging; missing/failed →
  vbus 0.0 V = fail-OFF). Console `sensors` = raw INA CH1-3 + IGN/START pin levels,
  `sensors probe` re-detects, `i2c` scans the bus. Leveled logging (`src/log.h`): `LOGD`
  compiles out unless `MOTO_DEBUG` (bench only).
- Runtime config (`src/config.{h,cpp}`, ADR-0013): supervisor tunables persist in NVS via the
  `Preferences` lib; firmware values are the defaults + safe fallback, edits are validated
  (range + threshold ladder) and survive reboot/OTA. Console: `config` / `get <key>` /
  `set <key> <val>` / `config reset`. BLE/tablet/app are later front-ends on this backend.
- Aux buttons (`src/buttons.{h,cpp}`, ADR-0014, ADR-0016): 8 handlebar dry-contact inputs,
  per-GPIO, active-LOW + debounce. Mapping is runtime config in NVS: each input has a relay and a
  type, momentary (press toggles) or latching (position sets). Defaults: BTN1 fog latching, BTN2
  grip, BTN3 spare; MASTER stays supervisor-owned. Console: `btn` (states + mapping), `btn press
  <1-8>` (bench sim, no hardware needed), `btn map <1-8> <fog|grip|spare|aux|none> [push|latch]`,
  `btn reset`. NVS mapping is schema 2: "unmapped" is stored as a fixed `0xFF`, never as
  `RELAY_COUNT` (which moves when a channel is added); schema-1 data is migrated once at boot. Ring mode (`btn ring <on|off>`, default on, `src/button_ring.h`) reads the case's
  factory button loop by pulling BTN5 low (never high) and reports it as BTN4-7; turn it off once
  each button has its own wire.
- IMU: MPU-6050 on a GY-521/HW-123 breakout (A2), via the library-free driver
  `src/mpu6050.{h,cpp}` on the shared I²C bus. Address 0x68 (AD0 NC), INT → GPIO 33. Set to
  ±4 g, ±500 dps, 44 Hz DLPF, 100 Hz. The console's `imu` prints accel/tilt/gyro/temp
  (`imu probe` re-detects). Bench unit: z offset +0.115 g, gyro bias about 3 °/s, so it needs
  calibration. `tools/run-watch-imu.ps1` gives a live view.
- Security/crash (`src/motion.{h,cpp}`, ADR-0020): pure logic fed at about 100 Hz.
  - `imu cal` (still + upright, about 2 s, std-dev check) stores the gyro bias + upright
    vector in NVS.
  - Context is RIDING if the engine ran within 10 s, otherwise PARKED.
  - Events:
    - BUMP (parked knock > 0.15 g);
    - MOVED (parked attitude change > `moveDeg` for 1 s; re-arms after 10 s still);
    - TIPPED/UPRIGHT (> `tipDeg` 60°);
    - CRASH (riding: impact > `crashG` 3 g, then lying 3 s → PENDING; after `crashCancel`
      30 s → CONFIRMED, the SMS hook). Cancelled by `crash cancel` or by standing upright.
  - The IMU runs at ±8 g, with wake-on-motion at 60 mg latched on INT/GPIO 33. The driver
    drops corrupt `FF 00` bursts, about 1 % of reads on the breadboard.
  - Console: `motion`, `imu cal`, `crash cancel`. Tool: `tools/run-security-walk.ps1`.
- Load manager (`src/loads.{h,cpp}`, ADR-0019 + ADR-0026): buttons, the app and `loads want`
  record what the rider *wants*; relays = wanted AND allowed. Every OUT1–OUT4 is managed with
  its own behaviour (`OutCfg`, NVS via `out_names`): runs with engine/key, shed, off while
  starting, at key-on off/last/on, after key-off 30 s/hold. Presets heater/light/charger/plain;
  defaults OUT1 light, OUT2 heater (grips forget at key-off), OUT3/OUT4 plain. Marginal charging
  sheds all shed outputs at once; they return together `shedStep` (30 s) after recovery. START
  held (+ `crankHold` 1.5 s; 0 = off) holds crank outputs off. Key-on sessions: leaving SLEEP
  starts one (wants from "at key-on", then latching switches re-applied); entering SLEEP ends it
  ("last" wants saved to NVS once). Edge-driven: console `on/off` is a bench bypass. Console:
  `loads`, `loads want <ch> <on|off>`, `out preset <1-4> <preset|default>`,
  `out cfg <1-4> runs engine|key shed on|off crank on|off keyon off|last|on after 30s|hold`,
  `sim start on|off`. Inputs are a plain `LoadInputs` struct filled in `main.cpp` (host-testable).
- Supervisor additions (ADR-0026): OFF_DELAY lasts the **box hold** `boxHold` (30 s … 10 min,
  default 30 s; owner sets 10 min for the battery-less Venbas on a purple direct line); outputs
  without `hold` still go off after `offDelay` (30 s). **Battery guard**: engine off (POWERED /
  OFF_DELAY) and Vbus < `lowBatt` (12.0 V, 0 = off) for `lowBattTime` (10 s) → MASTER off
  (→ ARMED / → SLEEP), STATUS flag bit 7 until the engine runs.
- BLE app link (`src/ble_link.{h,cpp}`, wire format `src/ble_proto.{h,cpp}`, ADR-0025): NimBLE
  2.x GATT server, one service `6d6f7431-0001-…`, STATUS (16 bytes, read + notify, on change
  ≤ 2/s + 5 s keep-alive) and COMMAND (`01 <1-4> <0|1>` = want OUTn via the load manager, never
  master; `02` = crash cancel; `03 <name>` = rename the bike, ≤ 18 bytes; `04 <1-4> [name]` =
  name an output, none = reset; `05 <1-4> <0-5>` = output icon; `06 <1-4> runs shed crank keyon
  after` = output behaviour, ADR-0026), OUTPUT CONFIG (`…0009`, read + notify, 4 × 5 bytes) and
  OUTPUT NAMES (`…0008`,
  read + notify, the 4 names + 4 icon digits joined by newlines). Outputs are generic OUT1–OUT4,
  default "Relay 1"–"Relay 4", named by the rider (≤ 34 bytes, app caps at 17 characters, so
  Cyrillic fits; the app asks for MTU 185), each with one of 6 icons (switch, fog, grips, seat,
  charging, aux light) (`src/out_names.{h,cpp}`, NVS `out`; console `out`,
  `out name <1-4> <text|reset>`, `out icon <1-4> <icon>`). Encrypted + bonded
  with the fixed passkey `BLE_PASSKEY` in `secrets.h`. Callbacks only queue; `loop()` applies.
  Bike name: NVS, default `BIKE_NAME` = `moto11` (not `DEVICE_NAME`, which stays the WiFi/OTA
  host), advertised + GAP Device Name, shown by the app. Console: `ble`, `ble unpair`,
  `ble name [<text>|reset]`. Flash is at 86 % of an OTA slot; next step if tight is a custom
  partition table.
- Current milestone: engine-run supervisor + runtime config + aux buttons proven on the bench
  (config persistence verified across a hardware reset); ESP→ULN2803→relay box on 12 V proven
  on the breadboard, all 5 channels, fail-OFF across reset (2026-11-09). **Supervisor proven on
  REAL sensors** (2026-11-10): PC817 IGN/START (47 kΩ pull-ups) + INA3221 CH1 (WCMCU-3221: CH1 =
  IN−, POW = shared IN+; one wire to CH1) fed from an XY-SK35H bench supply; `run-voltage-walk.ps1`
  9/9. The bench twin is now ESP unit #2 (unit #1 died in a bench short). Load manager proven on
  the LEDs (ADR-0019). IMU security layer (ADR-0020): calibration, MOVED, BUMP, TIPPED and
  UPRIGHT proven on the bench; the crash path is only host-tested (a bench knock is under
  1.5 g). **Next:** alert delivery (NVS event queue → BLE/tablet SMS), deep sleep with IMU/IGN
  wake. On the bike: verify the START wire (`set crankHold 0` until then), `imu cal` once
  mounted, measure vibration/knock peaks before trusting the thresholds. Hardware-side: add the JST-XH button
  connector to the mainboard.

## Dev environment
- **Windows only, PowerShell only.** All shell commands must be PowerShell (or plain `pio`/git
  invocations that work as-is) — never generate bash/Linux-isms (`cp`, `rm`, `&&` chains,
  `/dev/null`, forward-slash-only paths). Use PowerShell equivalents.

## Build / flash / OTA — run from `firmware/`
- Build:          `pio run -e bench`
- USB flash:      `pio run -e bench -t upload`
- Serial monitor: `pio device monitor` (115200)
- Unit tests:     `pio test -e bench` (Unity supervisor tests run on the ESP; SIM sensors,
  shrunk timers, no host compiler/INA3221/relay-box needed; `test/test_supervisor/`)
- Native tests:   `bash test_host/run.sh` under WSL/Linux (g++ only — `sudo apt install
  build-essential`; fake clock + real tunables, no ESP; supervisor + config suites in `test_host/`)
- OTA flash:      `pio run -e bench_ota -t upload`
  (device must be on the same WiFi; if `bike-bench.local` won't resolve on Windows, set the
  device's IP as `upload_port`)
- Bike unit: swap `bench` → `bike`.

## Working agreement
- **Claude Code does:** edit firmware, build, run USB/OTA uploads, read serial output, write and
  run tests, manage git (clear commit messages, push), keep `docs/` and ADRs in sync with code.
- **The owner does (physical, manual):** plug/unplug the ESPs, confirm real-world behaviour
  (LED, relay clicks, multimeter voltages), and all bike wiring/hardware.
- **Never assume:** that the bike bus is CAN (it's K-line SDS); that an upload "worked" without
  serial/multimeter confirmation; that colour alone is acceptable in any output.
- When a real architectural decision is made, record it as a new ADR in `docs/adr/`.

## Where the detail lives
`docs/electrical-plan.html` (23 sections — full electrical design) and
`docs/wiring-schematic.html` (single-sheet wiring + the ULN2803 driver detail). Read those for
the reasoning behind any decision above before changing related code or hardware.
