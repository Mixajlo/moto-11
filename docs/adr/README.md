# Architecture Decision Records

Short records of the significant decisions on **moto-11** — the *why* behind the build, so
future choices (and Claude Code) start with the full context instead of re-deriving it.

One file per decision, named `NNNN-short-title.md`, following Michael Nygard's template
(see `template.md`). A decision's `Status` moves Proposed → Accepted; when a later decision
overturns an earlier one we add a new ADR and mark the old one *Superseded* rather than
editing history.

## Index
- [0001](0001-esp32-authoritative-controller.md) — ESP32 as the authoritative controller; tablet as a thin BLE dashboard
- [0002](0002-series-rr-over-mosfet.md) — Series R/R over a MOSFET (shunt) regulator
- [0003](0003-uln2803-coil-driver.md) — ULN2803 coil driver; commoned pin 86 reused as +12, low-side on pin 85
- [0004](0004-master-relay-gating-and-failon-headlights.md) — External master relay gates the box; headlights stay outside it (fail-ON)
- [0005](0005-ina226-sensing.md) — INA226 for engine-run detection and battery telemetry; sense on a clean lead
- [0006](0006-layered-connectivity.md) — Layered connectivity: phone-relay BLE when parked, tablet radio when riding
- [0007](0007-can-reserved-sds-is-kline.md) — CAN reserved for own modules; the bike's data is K-line SDS, not CAN
- [0008](0008-ota-ab-rollback.md) — OTA with A/B rollback; bench-twin-first
- [0009](0009-gpio-pin-map.md) — ESP32 GPIO pin map: relay enables, ignition sense, I²C
- [0010](0010-twelve-volt-sense-opto.md) — 12 V sense front-end: PC817 opto over a resistor divider
- [0011](0011-ina3221-replaces-ina226.md) — INA3221 (3-channel) in place of the INA226 (amends 0005)
- [0012](0012-ignition-master-switch-powered-state.md) — Ignition-as-master-switch; RUNNING vs POWERED; battery backstop; charge warning (refines §13)
- [0013](0013-runtime-config-nvs-console.md) — Runtime-configurable tunables: NVS-backed, console-edited (BLE/app later)
- [0014](0014-aux-button-inputs-per-gpio.md) — Aux button inputs: one-wire-per-button, per-GPIO, JST-XH connector
- [0015](0015-piggyback-enclosure-mixed-assembly.md) — Mainboard v1: close-coupled enclosure beside the relay box, mixed SMD/module assembly (refines 0004 §21)
- [0016](0016-button-wiring-and-runtime-mapping.md) — Handlebar case read through a ring scan; button mapping is runtime config (refines 0014)
- [0017](0017-uln-com-on-always-hot.md) — ULN COM and the master-relay coil on always-hot +12, not the gated box rail (amends 0003)
- [0018](0018-five-channel-relay-drive.md) — Five-channel relay drive: J2 = master relay, J3 = four box relays, AUX on GPIO 12; headlight relay off the ESP (refines 0003/0004/0009/0017)
- [0019](0019-load-manager-shed-policy.md) — Load manager: engine-only grips, grips → fog shed ladder, crank hold (implements 0012's `manageLoads()`)
- [0020](0020-imu-security-crash-logic.md) — IMU security/crash logic: calibration, MOVED/BUMP/TIPPED, crash with a 30 s cancel window
- [0021](0021-generic-outputs-per-output-config.md) — Generic outputs OUT1–OUT4 with per-output NVS config; grips forget at key-off; crank detection by START or voltage dip (amends 0019; firmware pending)
- [0022](0022-pwm-expansion-board.md) — PWM expansion board on the I²C header (PCA9685 + 4× 8 A MOSFET); mainboard capped at four relay outputs
- [0023](0023-dashboard-mode-tablet-or-projected.md) — Dashboard mode setting: full Android tablet or projected Android Auto screen (amends 0001/0006)
- [0024](0024-phone-app-display-setups-tablet-battery.md) — *Proposed:* hybrid phone/tablet app with combinable hub + dashboard roles (phone as display, spare phone/tablet as dashboard); ESP-managed tablet battery charging on OUT4 (builds on 0023; to be reconciled with it)
- [0025](0025-ble-gatt-service-v1.md) — BLE GATT service v1: 16-byte STATUS (read/notify) + COMMAND (want OUT1–4, crash cancel), passkey-bonded, NimBLE (builds on 0006/0023)
- [0026](0026-per-output-behaviour.md) — *Proposed:* per-output behaviour (runs with engine/key, shed all-at-once, off while starting, at key-on, off/hold after key-off) with presets; box hold after key-off (tablet on a direct feed); battery guard; refines 0021
