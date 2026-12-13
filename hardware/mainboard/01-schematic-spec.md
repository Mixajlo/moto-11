<!-- SPDX-License-Identifier: CERN-OHL-P-2.0 -->
# Mainboard — schematic specification

The complete schematic as text: functional blocks, a component list with reference
designators, and a **net-by-net connection table**. This is the source of truth for KiCad
capture ([04-kicad-guide.md](04-kicad-guide.md)).

**What this board is:** the brain. It sockets an ESP32-DevKitC, drives the existing relay-box
coils through a ULN2803, senses the 12 V bus (INA3221) and two 12 V logic inputs (PC817 opto),
carries a 6-axis IMU, takes 8 handlebar aux buttons, and makes its own 5 V from the always-hot
battery feed. It carries only control and coil current — **never** load current.

---

## Design decisions (resolved)

1. **ESP mounting = socketed DevKitC** (2× female headers), not a bare WROOM module. Reuses
   your existing boards, keeps USB programming, matches the docs' "USB = programming-only,
   power from buck 5 V" note. *(Bare-module alternative = adds USB-UART + auto-reset + LDO; more
   parts, more risk.)*
2. **12 V sense = PC817 opto — decided.** Chosen over the divider+Zener (electrical-plan Fig 5.1)
   for transient robustness on a noisy bike bus and to keep the input-only GPIOs current-driven.
   Logic inverts (12 V present → GPIO LOW). Recorded in
   [ADR-0010](../../docs/adr/0010-twelve-volt-sense-opto.md). *(The divider+Zener stays a
   documented drop-in if you ever want fewer parts.)*
3. **Two pins added (accepted):** `START_SENSE` = **GPIO35** (input-only, RTC) = 2nd opto channel
   (start-button / headlight-feed sense); `IMU_INT` = **GPIO33** (RTC) = IMU wake-on-motion
   interrupt (deep-sleep wake source). Reflected in `firmware/src/pins.h` and
   [ADR-0009](../../docs/adr/0009-gpio-pin-map.md).
4. **Sensing IC = INA3221 (3-channel), not INA226** — the shipped part changed. Bonus: 3 channels
   → CH1 = battery bus voltage now; CH2/CH3 reserved for per-branch current sensing later (smarter
   load-shed). Watch the **26 V bus-input limit** (vs INA226's 36 V): the sense input gets a clamp
   (D3). Needs an INA3221 firmware driver (different register map). Recorded in
   [ADR-0011](../../docs/adr/0011-ina3221-replaces-ina226.md).
5. **INA3221, IMU, and buck are breakout modules on headers**, not raw chips — keeps this
   hand-solderable. *(All-SMD alternative is denser but needs reflow/hot-air.)*
6. **ULN2803: 5 of 8 channels used** ([ADR-0018](../../docs/adr/0018-five-channel-relay-drive.md)).
   ch1 = master relay (J2), ch2–5 = the four box relays FOG/GRIP/SPARE/AUX (J3). ch5 is driven
   from **GPIO 12** (`AUX_EN`, pull-down R23). ch6–8 inputs are tied to GND and their outputs are
   unconnected. The headlight relay is **not** on the ULN: it is driven from the start button
   (fail-ON, ADR-0004).

---

## Functional blocks

```
 +12V always-hot (fused 2A, external)
        │
   [reverse-polarity P-FET]──[TVS + bulk cap]──┬─────────────► +12V_PROT (board 12V)
        │                                      │
        │                              [MP1584 buck module A3] ──► +5V ──► ESP 5V/VIN
        │                                                                    │
        │                                                          ESP onboard LDO ──► +3V3
        │
 +12V_PROT (always-hot) ──► ULN2803 COM (pin10, flyback)  +  J2.1 (master coil +)   [ADR-0017]
   (box pin 86 goes to the box's own gated red supply, NOT to the board)

 ESP GPIO 13          ─► ULN in1 ─► out1 ─► J2.2  master relay coil 85
 ESP GPIO 25/26/27/12 ─► ULN in2..5 ─► out2..5 ─► J3.1..4  box relay 85 wires (FOG/GRIP/SPARE/AUX)
 ESP I2C 21/22 ─────────► INA3221 module + IMU module (shared bus, 4k7 pull-ups)
 12V IGN  ─► PC817 U4 ─► GPIO34 (pull-up 3V3)   [LOW when 12V present]
 12V START─► PC817 U5 ─► GPIO35 (pull-up 3V3)   [LOW when 12V present]
 IMU INT  ─────────────► GPIO33 (wake)
 BTN1..8  ─► J10+J11 (2× 1×5 JST-XH) ─► GPIO 4/14/16/17/18/19/23/32 (INPUT_PULLUP, active-LOW, RC)
```

---

## Power rails / nets (naming)

| Net | Meaning |
|-----|---------|
| `+12V_HOT` | Always-hot battery feed, after the external 2 A inline fuse (board input). |
| `+12V_PROT` | After reverse-polarity FET + TVS — the protected board 12 V. Feeds the buck. |
| `+5V` | Buck output → ESP 5V/VIN pin. |
| `+3V3` | From the ESP DevKitC onboard regulator → powers INA3221, IMU, opto + button pull-ups. |
| *(no `COIL_RAIL`)* | Removed in v1 ([ADR-0018](../../docs/adr/0018-five-channel-relay-drive.md)). ULN COM is tied to `+12V_PROT` on the board, which is always-hot, and `+12V_PROT` also comes out on J2.1 as the master-relay coil +. **Not** the box's pin 86, which sits on the master-gated box supply (ADR-0017). |
| `GND` | Single board ground; ties to the star ground externally. |

---

## Component list

| Ref | Part | Value / type | Footprint | Notes |
|-----|------|--------------|-----------|-------|
| A1 | ESP32-DevKitC | ESP32-WROOM-32D module | 2× 1×19 (or 1×15) female header, 2.54 mm, 0.9″/1.0″ rows | Socketed; verify your board's pin count/row spacing. |
| A2 | IMU module | GY-521 (MPU-6050) breakout | 1×8 female header, 2.54 mm | 6-axis, I²C (0x68). Pins VCC/GND/SCL/SDA/XDA/XCL/AD0/INT; **INT = pin 8 → GPIO33**; XDA/XCL/AD0 NC. |
| A3 | Buck module | MP1584EN mini buck | 4-pad (IN+ IN− OUT+ OUT−), 2.54 mm | Pre-set to 5.0 V **and verify** before fitting. |
| U2 | ULN2803A | Darlington array, 8-ch | DIP-18 (socketed) or SOIC-18 | Active-HIGH; COM→`+12V_PROT` (always-hot) for flyback. ch1–5 used, ch6–8 inputs to GND. |
| U3 | INA3221 module | CJMCU-3221 3-ch breakout (+ shunts) | `INA3221_Module_38.1x31.6mm` (custom, `mainboard.pretty`) — 1×8 labeled header | CH1 = bus voltage now; CH2/CH3 reserved for branch current. **26 V input max** → clamp D3. Socketed via the `VS GND SCL SDA PV CRI WAR TC` header; only VS/GND/SCL/SDA wired. |
| U4, U5 | PC817 | Optocoupler, single | DIP-4 | One per 12 V sense channel (IGN, START). |
| Q1 | P-MOSFET | AOD4185 / DMP3017SFG / IRF4905 | DPAK / TO-220 | Reverse-polarity (ideal-diode orientation). |
| D1 | TVS | SMBJ16A (uni, 16 V standoff, 17.8 V min breakdown, 26 V max clamp) | SMB / DO-214AA | Load-dump clamp on +12V_PROT. Clamp stays under the MP1584's 28 V operating limit and C1's 35 V; standoff stays above the 14.4 V charging voltage. |
| D2 | LED | **not on the v1 board** | — | Removed from the BOM. |
| D3 | TVS | P6KE18A (uni, leaded, ~25 V max clamp) | **off-board**, at module CH1 | Clamp across the CH1 sense lead → GND to hold the INA 26 V limit. Wired at the module or in the harness, **not on the PCB or schematic**. Fuse the sense lead at the battery. |
| C1 | Cap | 470 µF / 35 V electrolytic | radial 8 mm | Bulk on +12V_PROT. |
| C2 | Cap | 100 µF / 16 V electrolytic | radial 6.3 mm | Bulk on +5V. |
| C3, C4, C5, C7 | Cap | 100 nF X7R | 1206 | Decoupling, one per IC: ESP, ULN, INA3221, IMU. (C6/C8 dropped — optos don't need it.) |
| C9 | Cap | 10 µF X7R | 1206 | **Optional** +3V3 sensor-rail bulk near ESP (DevKitC already regulates 3V3). Not on v1. |
| R1–R4 | Res | 10 kΩ | 1206 / THT | ULN input pull-downs ch1–4 (boot-safe OFF). |
| R23 | Res | 10 kΩ | 1206 | ULN ch5 (`AUX_EN`, GPIO 12) pull-down. Doubles as the GPIO 12 strap: LOW at reset = 3.3 V flash. Must stay a pull-**down**. |
| R5, R6 | Res | 4.7 kΩ | 1206 | I²C SDA/SCL pull-ups to +3V3. |
| R7, R8 | Res | 2 kΩ, 0.25 W | 1206 | PC817 LED series (12 V side), ~5.4 mA. (Was 2.2 kΩ; 2 kΩ is a JLC basic part, 2026-11-13.) |
| R9, R10 | Res | 10 kΩ | 1206 | Pull-ups on GPIO34/35 (opto outputs; input-only pins). |
| R11 | Res | 100 kΩ | 1206 | Q1 gate–source. |
| R12 | Res | 10 kΩ | 1206 | Q1 gate pull-down. Limits Dz1 current when the clamp conducts: at the 26 V TVS clamp, (26 − 18) V / 10 kΩ = 0.8 mA. Do not reduce to 100 Ω (80 mA, 1.4 W in a 0.5 W zener). |
| Dz1 | Zener | 18 V, 0.5 W | SOD-123 / THT | Q1 gate–source clamp. >14.4 V so idle while charging; <20 V Vgs(max). |
| R13 | Res | **not on the v1 board** | — | Removed with D2. |
| J1 | Term block | 2-pos, 5.08 mm | THT | `+12V_HOT`, `GND` (power in). |
| J2 | Term block | 2-pos, 5.08 mm | THT | **Master relay.** J2.1 `+12V_PROT` (master coil + / 86, always-hot), J2.2 `COIL_MASTER` (coil 85, ULN ch1). |
| J3 | Term block | 4-pos, 3.5 mm | THT | **Relay box** 85 wires: J3.1 FOG, J3.2 GRIP, J3.3 SPARE, J3.4 AUX (ULN ch2–5). Box pin 86 is on the box's own gated supply, not here. |
| J4 | Term block | 3-pos, 3.5 mm | THT | `IGN_12V`, `START_12V`, `SENSE_GND`. |
| J6 | Header | 1×4, 2.54 mm | THT | Value `INA3221` in KiCad. I²C header: `+3V3`, `SDA`, `SCL`, `GND`. |
| J7 | Header | **not on the v1 board** | — | ULN ch6–8 are not broken out (inputs tied to GND). |
| J10 | Connector | JST-XH, 1×5, 2.50 mm | `Connector_JST:JST_XH_B5B-XH-A_1x05_P2.50mm_Vertical` | Handlebar buttons group A: BTN1–4 + GND (ADR-0014). |
| J11 | Connector | JST-XH, 1×5, 2.50 mm | `Connector_JST:JST_XH_B5B-XH-A_1x05_P2.50mm_Vertical` | Handlebar buttons group B: BTN5–8 + GND. |
| R15–R22 | Res | 1 kΩ | 1206 / THT | Button series (RC with C11–C18); bench can omit, fit for the bike (noise). |
| C11–C18 | Cap | 100 nF | 1206 / THT | Button RC to GND (debounce/noise); pairs with R15–R22. |
| TP1–TP4 | Test point | **not on the v1 board** | — | Measure at terminals or module pads. |

---

## ESP32-DevKitC pin usage (A1)

| GPIO | Net | Direction | Notes |
|------|-----|-----------|-------|
| 13 | `MASTER_EN` | out | → ULN in1 |
| 25 | `FOG_EN` | out | → ULN in2 |
| 26 | `GRIP_EN` | out | → ULN in3 |
| 27 | `SPARE_EN` | out | → ULN in4 |
| 12 | `AUX_EN` | out | → ULN in5. **Strapping pin** (flash voltage): R23 holds it LOW at reset = 3.3 V flash, correct for the WROOM-32D. Firmware drives it only after boot. *(ADR-0018)* |
| 34 | `IGN_SENSE` | in | ← opto U4, pull-up R9. Input-only/RTC (ext0 wake). |
| 35 | `START_SENSE` | in | ← opto U5, pull-up R10. Input-only/RTC. *(added; ADR-0009)* |
| 33 | `IMU_INT` | in | ← IMU INT. RTC (wake-on-motion). *(added; ADR-0009)* |
| 21 | `SDA` | I/O | I²C; pull-up R5. |
| 22 | `SCL` | I/O | I²C; pull-up R6. |
| 4 | `BTN1` | in | ← `J10.1`; INPUT_PULLUP + RC (R15/C11). Active-LOW. *(ADR-0014)* |
| 14 | `BTN2` | in | ← `J10.2`; INPUT_PULLUP + RC (R16/C12). |
| 16 | `BTN3` | in | ← `J10.3`; INPUT_PULLUP + RC (R17/C13). |
| 17 | `BTN4` | in | ← `J10.4`; INPUT_PULLUP + RC (R18/C14). |
| 18 | `BTN5` | in | ← `J11.1`; INPUT_PULLUP + RC (R19/C15). |
| 19 | `BTN6` | in | ← `J11.2`; INPUT_PULLUP + RC (R20/C16). |
| 23 | `BTN7` | in | ← `J11.3`; INPUT_PULLUP + RC (R21/C17). |
| 32 | `BTN8` | in | ← `J11.4`; INPUT_PULLUP + RC (R22/C18). Spare. |
| 5V (VIN) | `+5V` | pwr in | from buck A3. |
| 3V3 | `+3V3` | pwr out | from ESP LDO → board 3V3 rail. |
| GND (×) | `GND` | pwr | tie all DevKitC GND pins. |

> Do **not** feed +5V to VIN while USB is also connected (see electrical-plan §05). On the
> bench, power via USB *or* the buck, not both.

---

## Net-by-net connection table

Every electrical node, listed by net. `A1.13` = DevKitC GPIO13; `U2.1` = ULN2803 pin 1; etc.
Decoupling caps: place one 100 nF physically next to each IC's V+/GND.

### Power & ground
| Net | Connects |
|-----|----------|
| `+12V_HOT` | `J1.1`, Q1 **drain**. External 2 A fuse upstream. |
| `+12V_PROT` | Q1 **source**, `D1` cathode (TVS across PROT→GND), `C1+`, `A3.IN+`, `U2.10 (COM)`, `J2.1` (master coil +). |
| `+5V` | `A3.OUT+`, `C2+`, `A1.5V/VIN`. |
| `+3V3` | `A1.3V3`, `U3.VS`/`U3.VCC`, `A2.VCC`, `R5`, `R6`, `R9`, `R10`. *(v1 has no D2/R13 power LED, C9 or test points.)* |
| `GND` | `J1.2`, `A3.IN−`, `A3.OUT−`, `A1.GND`, `U2.9`, `U2.6–8` (unused ULN inputs), `U3.GND`, `U4.gnd side`, `U5.gnd side`, `A2.GND`, `J4.SENSE_GND`, `J6.4`, all cap −. |

### Reverse-polarity + TVS (input protection)
| Net | Connects |
|-----|----------|
| Q1 gate | → `GND` via `R12` (10 k); `R11` (100 k) gate→source; `Dz1` zener gate→source clamp. |
| `D1` (TVS) | cathode → `+12V_PROT`, anode → `GND` (unidirectional). |

*P-FET reverse-polarity (high-side): **drain = +12V_HOT (battery in), source = +12V_PROT (load)**,
gate to GND via R12. Correct polarity → body diode forward (HOT→PROT), then Vgs ≈ −12 V turns the
channel fully on (tiny drop). Reverse polarity → body diode reverse-biased → blocked. R11 keeps a
defined off-state if the gate floats; Dz1 clamps Vgs against load-dump.*

### Relay coil driver (ULN2803 U2)
| Net | Connects |
|-----|----------|
| `MASTER_EN` | `A1.13` → `U2.1`; `R1` (10k) `U2.1`→GND. |
| `FOG_EN` | `A1.25` → `U2.2`; `R2` `U2.2`→GND. |
| `GRIP_EN` | `A1.26` → `U2.3`; `R3` `U2.3`→GND. |
| `SPARE_EN` | `A1.27` → `U2.4`; `R4` `U2.4`→GND. |
| `AUX_EN` | `A1.12` → `U2.5`; `R23` `U2.5`→GND. |
| `COIL_MASTER` | `U2.18` → `J2.2` (master relay coil 85; its coil + / 86 on `J2.1` = `+12V_PROT`, always-hot). |
| `COIL_FOG` | `U2.17` → `J3.1`. |
| `COIL_GRIP` | `U2.16` → `J3.2`. |
| `COIL_SPARE` | `U2.15` → `J3.3`. |
| `COIL_AUX` | `U2.14` → `J3.4`. |
| ULN COM | `U2.10` → `+12V_PROT` (internal flyback clamps to always-hot +12). |

> **Two +12 nodes, kept apart (ADR-0017).** Box coils (fog/grip/spare/aux): coil + = the box's
> commoned black pin 86 → the box's own red supply (master-gated). Master coil + and ULN COM:
> **always-hot**. If COM were on the gated box rail, the ch1 clamp diode would carry current
> from always-hot through the master coil into the dead box rail, and the master could turn
> itself on. Box coils' flyback still clamps fine to always-hot, because the box rail is never
> higher than always-hot.
| ULN GND | `U2.9` → `GND`. |
| unused ch6–8 | `U2.6..8` → `GND`; `U2.13..11` unconnected. |

### I²C bus (INA3221 U3 + IMU A2)
| Net | Connects |
|-----|----------|
| `SDA` | `A1.21`, `U3.SDA`, `A2.SDA`, `R5`→+3V3, `J6.2`. |
| `SCL` | `A1.22`, `U3.SCL`, `A2.SCL`, `R6`→+3V3, `J6.3`. |
| `IMU_INT` | `A2.INT` → `A1.33`. |
| INA3221 CH1 sense | **Off-board** — a dedicated clean lead from **battery +** runs straight to the module's **CH1** hole. On the WCMCU-3221 (bench-verified 2026-11-10), **CH1 = IN−**, **POW = the shared IN+ of all three channels**, and a 0.1 Ω shunt sits between POW and each CHx. One wire to CH1 is therefore a zero-current bus-voltage read; no jumper is needed. The **GND holes next to CHx are ground**: never jumper CHx to them, because that shorts the sense lead to ground. CH2/CH3 can only measure loads fed **from POW**. Does **not** route through the mainboard; CH1 is not on the 8-pin socket. |
| INA3221 GND ref | Comes through the header: `U3.2` → board `GND` → (external) battery −. This is what makes the off-board CH1 reading correct. |
| INA3221 CH2/CH3 | Reserved — module terminals, future per-branch current sensing. |

> INA3221 measures bus voltage on a **clean dedicated lead to battery +** (zero current = no IR
> drop), per ADR-0005/0011. The lead goes **directly to the module CH1 terminal** (no on-board
> filter/clamp network — J5/R14/C10 dropped). **Protection:** keep a TVS (D3, leaded P6KE18A) across that CH1 lead → GND at the module/harness to hold the INA's **26 V input limit**;
> the always-hot battery tap normally clamps the bus, so this is belt-and-suspenders. Default I²C
> address **0x40** (A0 set on the module — confirm). The PV/CRI/WAR/TC alert pins (header 5–8) stay
> **unconnected** — alerts are read over I²C. Populate shunts only when you want branch current.

**INA3221 module header pin map (U3) — confirmed from the board silk.** The custom
`INA3221_Module_38.1x31.6mm` footprint is a 1×8 row matching the labeled header. We wire only VS/GND/SCL/SDA;
the four open-drain alert pins (PV = power-valid, CRI = critical, WAR = warning, TC = timing-
control) are read over I²C, so they're left unconnected here. CH2/CH3 terminals likewise unused
for now.

| Pad | Silk label | Net |
|-----|-----------|-----|
| 1 | VS  | `+3V3` |
| 2 | GND | `GND` |
| 3 | SCL | `SCL` |
| 4 | SDA | `SDA` |
| 5 | PV  | — (NC) |
| 6 | CRI | — (NC) |
| 7 | WAR | — (NC) |
| 8 | TC  | — (NC) |
| 9–14 | CH3 / GND / CH2 / GND / CH1 / GND (big holes; silk fixed 2026-11-12, was CHx+/CHx−) | — (NC) |
| 15 | VPU (big hole) | — (NC) |
| *(none)* | POW, GND (the big holes between VPU and the corner) | — (NC, padless number) |

> **Fixed 2026-11-12, before the first order:** in the footprint, the POW hole and the GND hole next
> to it were numbered pad 2, which put them on board `GND`. POW is the shared IN+ of the 0.1 Ω
> shunts, so with the battery sense lead on CH1 that is a dead short through the CH1 shunt. It is
> the same fault as the bench jumper that likely killed ESP #1. Both holes now have no pad number,
> so they can never take a net. Rule: **no big hole on the module may ever carry a net on the
> mainboard.** The module's GND comes only through header pin 2.

> **I²C address:** `A0` is **not** on this header. It is set on the module by a row of solder
> jumpers labelled **A0 → GND / SDA / SCL / VS**. **Bridge the GND jumper (only that one) on
> every module = 0x40.** The WCMCU-3221 ships with all four open, which leaves A0 floating: on
> the bench twin it read 0x40 on the breadboard and 0x41 on the mainboard (found 2026-12-12).
> 0x41 also clashes with the PWM board's PCA9685 (ADR-0022), so the address is fixed on the
> module, not in the driver.

### Aux buttons — handlebar (J10 + J11, ADR-0014)
Dry contacts, **active-LOW**: each button shorts its GPIO to GND when pressed; the ESP's
internal pull-up idles it HIGH. Debounced in firmware (`src/buttons.cpp`). The per-line RC
(series R15–R22 + C11–C18 to GND) filters bus noise on the bike run — optional on the bench.

| Net | Connects |
|-----|----------|
| `BTN1` | `J10.1` → `R15` (1k) → `A1.4`; `C11` (100n) node→GND. |
| `BTN2` | `J10.2` → `R16` → `A1.14`; `C12`→GND. |
| `BTN3` | `J10.3` → `R17` → `A1.16`; `C13`→GND. |
| `BTN4` | `J10.4` → `R18` → `A1.17`; `C14`→GND. |
| `BTN5` | `J11.1` → `R19` → `A1.18`; `C15`→GND. |
| `BTN6` | `J11.2` → `R20` → `A1.19`; `C16`→GND. |
| `BTN7` | `J11.3` → `R21` → `A1.23`; `C17`→GND. |
| `BTN8` | `J11.4` → `R22` → `A1.32`; `C18`→GND. |
| button GND | `J10.5` **and** `J11.5` → `GND` (each connector carries its own ground return). |

> Pull-ups are the ESP's internal ones (`INPUT_PULLUP`), so no external pull-up resistors are
> needed. Keep the RC light (1 kΩ / 100 nF ≈ 0.1 ms) — far faster than the 25 ms firmware
> debounce, so it only knocks down spikes. Past 8 buttons → swap to an MCP23017 on I²C (ADR-0014).

### 12 V sense — opto-isolated (PC817 U4 = IGN, U5 = START)
PC817 pins: 1 = anode (LED+), 2 = cathode (LED−), 3 = emitter, 4 = collector.

| Net | Connects |
|-----|----------|
| `IGN_12V` | `J4.1` → `R7` (2k) → `U4.1`; `U4.2` → `SENSE_GND` (`J4.3`). |
| IGN out | `U4.4` (collector) → `+3V3` via `R9` (10k) **and** → `A1.34`; `U4.3` (emitter) → `GND`. |
| `START_12V` | `J4.2` → `R8` (2k) → `U5.1`; `U5.2` → `SENSE_GND`. |
| START out | `U5.4` → `+3V3` via `R10` **and** → `A1.35`; `U5.3` → `GND`. |

> Inverted logic: 12 V present → opto LED on → transistor pulls the GPIO **LOW**. Firmware reads
> `engineRunning`/start with this inversion in mind. `SENSE_GND` ties to board `GND`.

### Indicator
| Net | Connects |
|-----|----------|
| pwr LED | `+3V3` → `R13` (220Ω) → `D2.anode`; `D2.cathode` → `GND`. |

---

## Sanity checks baked in
- **Boot-safe:** R1–R4 and R23 hold ULN inputs low while the ESP boots → all relays OFF (fail-OFF). R23 also holds the GPIO 12 strap LOW (3.3 V flash).
- **No external flyback diodes:** ULN COM→`+12V_PROT` uses the chip's internal clamps (ADR-0003); COM is always-hot, never the gated box rail (ADR-0017).
- **Input-only pins fed:** GPIO34/35 have no internal pull-ups, so R9/R10 are mandatory.
- **One ground:** single `GND` net, star-tied off-board; sense grounds returned here.
- **Decoupling:** a 100 nF within ~5 mm of every IC power pin; bulk where rails enter.

Next: [02-bom.csv](02-bom.csv) · [03-design-rules.md](03-design-rules.md) · [04-kicad-guide.md](04-kicad-guide.md)
