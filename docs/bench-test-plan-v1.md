<!-- SPDX-License-Identifier: CC-BY-4.0 -->
# Bench test plan: mainboard v1, 5-pin relays, Venbas screen

Written 2026-12-11, when the mainboard v1 PCBs (arrived 2026-12-06), the Venbas 6.86" screen,
the 5-pin automotive relays and part of the connector order were on the bench.

**How to use it:** work top to bottom. Each stage says what you need, what to do, and what you
should see. Tick the box and write the measured value next to it. Do not move to the next
stage until the current one passes: each stage assumes the one before it is good.

**Markers used (text, never colour):** `[PASS]` / `[FAIL]` in the results log;
**NEEDS: J…** = the stage needs that connector fitted; **BLOCKED** = cannot run yet, with the
reason.

## Where things stand (read first)

| Area | Ready to test now? | Why |
|---|---|---|
| Mainboard power, sensing, ULN, relays | Yes | Firmware, console and the `tools/` walks already exist and were proven on the breadboard. |
| 5-pin relays (master + headlight) | Yes | Pure wiring; the ESP side is the existing `master` channel. |
| Venbas screen with the phone (Android Auto) | Yes | Needs only 12 V and the phone. |
| PWM board (OUT5–OUT8) | Partly | Power-up and I²C detect only. **The `pca9685` driver is not in the firmware yet**, so no duty can be set. |
| BLE pairing, dashboard app | Yes (2026-12-13) | BLE GATT service (ADR-0025) and the `app/` client work on the bench: phone app + Android Auto on the PC emulator. The Venbas only shows it once the app comes from Google Play (ADR-0023). |

## Connectors: which stage needs which

Tick the ones you have. A stage that needs a missing one waits; the rest can go ahead.

| Connector | Board | Needed for stage | Have it? |
|---|---|---|---|
| J1 2-pos 5.08 mm screw terminal (12 V in) | mainboard | 2 onward (everything) | [ ] |
| DevKitC sockets 2× 1×19 female, 2.54 mm | mainboard | 4 onward | [ ] |
| A3 buck header 4-pin, A2 IMU 1×8, U3 INA3221 1×8 female headers | mainboard | 3 (buck), 5 (INA, IMU) | [ ] |
| J4 3-pos 3.5 mm screw terminal (IGN / START / SENSE_GND) | mainboard | 6, 8 | [ ] |
| J2 2-pos 5.08 mm screw terminal (master relay) | mainboard | 7 | [ ] |
| J3 4-pos 3.5 mm screw terminal (FOG/GRIP/SPARE/AUX) | mainboard | 7 | [ ] |
| J10 / J11 JST-XH 1×5 + crimped leads | mainboard | 9 | [ ] |
| J6 1×4 2.54 mm header + cable to JST-XH 4 | mainboard → PWM board | 10 | [ ] |
| PWM J2 4-pos 5.0 mm, J3–J6 2-pos 5.0 mm screw terminals | PWM board | 10 | [ ] |
| PWM F1–F4 Keystone 3568 mini-blade holders + fuses | PWM board | 10 (load test) | [ ] |
| Relay sockets / female spade connectors for the 5-pin relays | loose | 7, 8 | [ ] |

If a screw terminal is missing, do **not** solder bare wires into its holes as a stand-in on a
board that will go on the bike. Wait for it, or use a second PCB as the sacrificial bench board.

## Stage 0: bench setup and safety

You need: the XY-SK35H bench supply, a multimeter, an inline blade fuse holder (2 A) on the
supply's + lead, the bench twin (ESP unit #2), a few 12 V LEDs or a 12 V/5 W bulb as a dummy load.

- [ ] Supply set to **12.0 V, current limit 100 mA** before anything is connected. Raise the
      limit only where a stage says so.
- [ ] 2 A fuse in the + lead (the same rating as the bike's always-hot ESP feed).
- [ ] **XY protection menu** (long-press SW): **OPP 30 W, OCP 1.5 A**; OAH / OPH / OHP off (0).
      These trip separately from the current limit and cut the output with OPP/OCP flashing.
      Found 2026-12-13: OPP was 5 W and OCP 0.5 A, so 4–5 relay coils at once (about 0.5–1 A)
      tripped the supply. While USB still powered the ESP, the console kept answering, so the
      test log looked clean although the relays had lost their power. After a trip: USB out
      first (back-feed), then clear the fault.
- [ ] No bike battery on the bench. A battery has no current limit; the bench supply does.
- [ ] Laptop on battery or a grounded USB port; the USB ground and the 12 V ground meet on the board.
- [ ] **Never leave USB plugged in with the 12 V supply off.** USB 5 V back-feeds through the ESP's
      5V pin and the MP1584 onto the 12 V side (seen 2026-12-12: about 3.9 V on CH1, IGN/START
      read "on", the ESP brown-out looped). Supply on first, then USB; USB out before the supply goes off.

## Stage 1: bare board, unpowered

Do this on the board as it came from JLC, before fitting any module.

- [ ] Look over the SMD parts JLC fitted: D1 (SMBJ16A, stripe = cathode toward `+12V_PROT`) and the
      1206 resistors (R1–R12, R23); no solder bridges. Q1 (TO-220), Dz1 (DO-35), C1/C2, the ULN2803
      and the PC817 are through-hole and hand-soldered later; their holes must be clear.
- [ ] D1 in diode mode: red on GND, black on the stripe = about 0.6–0.8 V; reversed = OL.
- [ ] Resistance `+12V_PROT` to `GND` (C1 side): climbs as C1 charges, ends above 10 kΩ. Near 0 Ω = short, stop.
- [ ] Resistance `+5V` to `GND` and `+3V3` to `GND`: not a short.
- [ ] J1.1 to J1.2: not a short in either meter polarity.

## Stage 2: first power, no modules (reverse polarity + TVS)

NEEDS: J1. Supply at 12.0 V, 100 mA limit.

- [ ] Connect J1. Supply current: **under 5 mA** once C1 has charged (nothing else is fitted).
- [ ] `+12V_PROT` (C1 +) reads about 12.0 V, minus a few mV across Q1.
- [ ] **Reverse polarity:** power off, swap the leads at J1, power on. Current ~0 mA, `+12V_PROT` ~0 V.
      Put the leads back.
- [ ] Raise the supply to 14.4 V (charging voltage): current still under 5 mA (TVS standoff is
      16 V, so it must not conduct). Back to 12.0 V.

## Stage 3: buck module (A3)

- [ ] **Off the board first:** feed the MP1584 12 V and set its trimmer to **5.0 V ±0.05 V**.
- [ ] Fit it. With no ESP: `+5V` reads 5.0 V at 9 V, 12 V and 14.4 V in.
- [ ] Current at 12 V with the buck fitted, no ESP: a few mA.

## Stage 4: ESP (A1) and firmware

NEEDS: DevKitC sockets. Fit the bench twin (unit #2). Raise the limit to 300 mA.

- [ ] Power from J1 only (USB unplugged). The DevKitC power LED is on; supply current about
      60–120 mA at 12 V (WiFi idle).
- [ ] **All five relay enables are LOW at boot** (meter on GPIO 13/25/26/27/12): fail-OFF.
- [ ] GPIO 12 stays LOW through reset (R23); if it is high the ESP won't boot from flash.
- [ ] Flash the current `main` from `firmware/`: `pio run -e bench -t upload`. Repo rule: USB is for
      programming; if the ESP misbehaves with USB and J1 both connected, flash with J1 off.
- [ ] `pio device monitor`: banner shows `bike-bench`. Run `status`, `pins`, `relays`: everything off.
- [ ] Telnet / OTA still work: `pio run -e bench_ota -t upload` reaches the board.

## Stage 5: INA3221 (U3) and IMU (A2)

NEEDS: module headers.

- [ ] **INA3221 module: bridge the A0 → GND solder jumper** (the row of jumpers on the module
      edge labelled GND / SDA / SCL / VS; bridge GND only). They ship open, so A0 floats and the
      address wanders between 0x40 and 0x41, and 0x41 clashes with the PWM board.
- [ ] Console `i2c`: devices at **0x40** (INA3221) and **0x68** (MPU-6050). Nothing else yet.
- [ ] Wire the INA CH1 sense lead to the supply + (its own wire, not a load wire). `sensors` CH1
      matches the meter on J1 within 0.05 V at 12.0 and 14.4 V.
- [ ] `imu`: about 1 g on z with the board flat. Then `imu cal` (still, upright) and check `motion` shows PARKED.
- [ ] Optional: `tools\run-watch-imu.ps1`, tap the bench: BUMP appears.

## Stage 6: 12 V sense inputs (J4) and the supervisor on real sensors

NEEDS: J4. Use two switches (or jumpers) from the supply + to J4.1 (IGN) and J4.2 (START);
J4.3 to supply GND.

- [ ] `sensors`: IGN pin reads HIGH with the switch open, LOW with 12 V on J4.1 (the opto inverts).
      Same for START on J4.2.
- [ ] `sim real`, then run `tools\run-voltage-walk.ps1`: **9/9** as on the breadboard
      (2026-11-10). It walks the supply through the V_RUN_OFF / V_RUN_ON / CHARGE_WARN / CHARGE_CLEAR ladder.

## Stage 7: relay outputs, then the 5-pin relays

NEEDS: J2, J3. Raise the limit to 1 A.

**7a, LEDs first.** One 12 V LED per output (or LED + 15 kΩ to +12 V as in `tools/README.md`):
J2.2 master, J3.1 fog, J3.2 grip, J3.3 spare, J3.4 aux.

- [ ] `tools\run-relay-test.ps1 -Mode leds`: each LED follows its channel, and the reset test
      ends with all off.

**7b, a 5-pin relay as the master relay.** Coil 86 to J2.1 (always-hot `+12V_PROT`), coil 85 to
J2.2. Switch: 30 from the fused supply +, 87 to the dummy load. **Leave 87a unconnected and
insulated** (it is live whenever the relay is off).

- [ ] `on master`: click, load on. `off master`: load off.
- [ ] Coil current (meter in series with 86): note it (expect about 120–200 mA). Well inside a
      ULN channel's 500 mA.
- [ ] Reset the ESP with the master on: the relay drops and stays off through boot (fail-OFF).
- [ ] Pull the ESP out of its socket with the board powered: relay off.

**7c, relay box on J3.** Box 86 (commoned, red) on the master-switched output from 7b, so the
box is gated as on the bike.

- [ ] `tools\run-relay-test.ps1` (bench mode): all four box relays plus master, reset test passes.
- [ ] Box relays only click when the master is on (gating works).

## Stage 8: headlight relay (fail-ON, no ESP in the path)

The second 5-pin relay, wired as on the bike (ADR-0004 amendment, ADR-0018): coil driven by
the START signal, bulb on **87a** (normally closed), 30 on the "ignition" feed.

Wiring: 86 on the START switch output (same node as J4.2), 85 to GND, 30 on the IGN switch output
(same node as J4.1), 87a → lamp → GND, **87 insulated** (live while cranking). **Fit a 1N4007
across the coil, stripe on 86**, unless the relay case shows a built-in diode/resistor: without
it, the coil's release kick goes negative onto J4.2 and the PC817 LED takes only 6 V reverse
(see `hardware/mainboard/05-layout-todo.md`, v1.1 notes).

- [ ] IGN switch on, START off: dummy headlight **ON**.
- [ ] START on (hold): headlight **OFF** (crank cut). Release: back ON.
- [ ] Unplug the mainboard (or the ESP) entirely: headlight still follows IGN/START. The ESP is
      not in this path.
- [ ] With the START line also on J4.2: `sensors` shows START held, and `loads` shows fog and
      grips held off for the crank (`crankHold` 1.5 s after release).

## Stage 9: handlebar buttons

NEEDS: J10/J11 with crimped JST-XH leads. **Until those arrive**, `btn press 1`–`8` in the
console runs the same logic with no hardware.

- [ ] `btn`: all eight released.
- [ ] Short each input to its connector's GND pin: `btn` shows it pressed; BTN1 latches fog,
      BTN2 toggles grip, BTN3 toggles spare (defaults).
- [ ] Ring mode: if the case's factory button loop is wired to BTN5, `btn ring on` reads it as BTN4–7.

## Stage 10: PWM board (OUT5–OUT8)

NEEDS: J6 cable, PWM J2–J6 and the fuse holders. Connect the PWM board's ground to the same
point as the mainboard ground (ADR-0022).

What can run now:

- [ ] Unpowered: `+12V_LOAD` to `PGND` not shorted; each gate to GND about 10 kΩ (pull-down).
- [ ] Feed J2 (`+12V_LOAD`) from the master-switched output with a 1 A limit, no I²C cable:
      all four OUT LEDs off, no current beyond a few mA. This is the hardware fail-OFF.
- [ ] Plug the I²C cable: `i2c` shows **0x41** (PCA9685), plus **0x70** (its ALLCALL address,
      which the future driver turns off). OUT LEDs stay off.
- [ ] Reset the ESP: OUT LEDs stay off.

**BLOCKED, needs firmware:** setting a duty, 200 Hz PWM on the scope, OUT5–OUT8 in the load
manager, and an 8 A heater load. These wait for the `pca9685` driver (ADR-0022 follow-on).

## Stage 11: Venbas screen

The screen needs only its own 12 V cord (red to ACC, black to GND) and the phone. It does not
need the mainboard.

- [ ] Power it from the bench supply with a 3 A limit and a 3 A fuse. Note the current at boot
      and while Android Auto runs: ______ A / ______ A. The regulator gives 3 A max, so the peak must stay well under that.
- [ ] Confirm what ADR-0023 assumed: no Play Store, no way to install apps (mirror only). If it
      can install apps, tell Claude; the ADR changes.
- [ ] Pair the phone for wireless Android Auto. Maps and music play; note the connect time.
- [ ] **Crank-dip test:** with AA running, step the supply down 12 → 10 → 9 → 8 → 7 → 6 V,
      a few seconds each. Note the voltage where the screen reboots: ______ V. Then a fast drop
      12 → 8 V → 12 V. First without the regulator (tells how much margin it has), then through the
      9–40 V → 12 V buck-boost regulator (ADR-0023): the screen must stay up down to 9 V in. Note
      where it drops out below 9 V: ______ V. Regulator output at 9, 12 and 14.4 V in: ______ V.
- [ ] Screen on the same supply as the relay box from stage 7c: run the relay test and watch the
      screen for resets or flicker when the relays switch.
- [ ] Phone BLE plus wireless AA at once: with AA running, connect the phone to any BLE device
      (nRF Connect on the phone, any BLE gadget). AA stays up and the BLE link holds. The real
      test against the ESP comes after the GATT firmware.

**BLOCKED, the dashboard app on the Venbas.** The order to get there:

1. Firmware: BLE GATT service (Status / CrashFlag / EventRead / EventAck / Config, ADR-0006).
   Bench check with nRF Connect on the kids' tablet: read Status, see voltage and state change.
2. `app/` shared core + TABLET front-end on the kids' tablet: bond, live status, `loads want`
   from the tablet, ESP stays authoritative (the console sees the same state).
3. PROJECTED front-end on the phone with the Android Auto Desktop Head Unit on the PC.
4. PROJECTED on the Venbas: phone holds BLE to the ESP and wireless AA to the screen together.

## Results log

| Date | Stage | Check | Measured | Result |
|---|---|---|---|---|
| 2026-12-11 | 1 | Bare mainboard: visual, D1 diode test, J1 / +12V_PROT / +5V / +3V3 not shorted, J3/J4 flux cleaned | owner: all good | `[PASS]` |
| 2026-12-11 | 11 | Venbas current (XY 12 V) | 0.178 A idle, 0.194 A with AA + maps, 0.258 A at 9 V in (≈ 2.3 W, constant power) | `[PASS]` |
| 2026-12-11 | 11 | Venbas is mirror only | No Play Store; shows the phone's AA apps (Waze, Spotify, Calimoto, WhatsApp) | `[PASS]` (ADR-0023 holds) |
| 2026-12-11 | 11 | Venbas low voltage, no regulator | Stays up at 9 V once booted; resets at ~7.9 V; **boot/Bluetooth restart loop at ≤ 10 V**, one restart at 10.5 V, clean at 11 V | `[FAIL]` without regulator → buck-boost needed |
| 2026-12-11 | 11 | Venbas fast dip 12 → 8 → 12 V | Survives a ~1 s dip (XY showed 7.7–7.8 V); resets when held slightly longer | `[FAIL]` for a real crank (1–3 s) |
| 2026-12-11 | 11 | Venbas power-on → wireless AA maps on screen | 30–32 s | `[PASS]` (noted) |
| 2026-12-11 | 3 | MP1584 set off-board, no load | 5.01 V at 9 V and 12 V in, 5.02 V at 14.4 V in | `[PASS]` |
| 2026-12-11 | 3 | Buck on the board, no modules, fed via J2.1 (Q1/Dz1 not fitted yet) | 0.000 A on the XY; C1 12.0 V; +5V (C2) 5.0 V at 9 / 12 / 14.4 V in | `[PASS]` |
| 2026-12-11 | 3 | Note: XY − first landed on J2.2 by mistake | Board GND returned via the ULN ch1 substrate diode, ~0.55 V drop, few mA; re-check ch1 in stage 7a | info |
| 2026-12-11 | 3 | ESP socket holes before fitting sockets | 5V hole = 5.0 V; 3V3 hole ≈ 0 V (no ESP regulator yet, as expected) | `[PASS]` |
| 2026-12-12 | 4 | ESP (unit #2) on the board, fed via J2.1, USB unplugged | 65 mA at 12 V; 5V pin 5.0 V, 3V3 pin 3.3 V; GPIO 13/25/26/27/12 all 0 V (no user LED on this DevKit) | `[PASS]` |
| 2026-12-12 | 4 | Boot from flash with R23 on GPIO 12; flash `main` over USB with board powered | POWERON_RESET → SPI_FAST_FLASH_BOOT, `vstrom-bench`, all relays off, SLEEP; upload verified, reboot confirmed on serial; I²C empty (modules not fitted) | `[PASS]` |
| 2026-12-12 | 5 | IMU on the board | 0x68 (WHO_AM_I 0x68); z +1.03 g flat, gyro bias ~3 °/s (needs `imu cal`), 29 °C | `[PASS]` |
| 2026-12-12 | 5 | INA3221 on the board | First at **0x41**: module A0 jumpers all open (A0 floating). Bridged A0 → GND: now 0x40, `sensors probe` finds it | `[FAIL]` → fixed → `[PASS]` |
| 2026-12-12 | 5 | INA3221 CH1 sense lead (XY + → CH1 hole) vs the XY | XY 12.0 V → CH1 11.984 V; XY 14.4 V → CH1 14.408 V (within 0.02 V) | `[PASS]` |
| 2026-12-12 | 5 | `imu cal` on the board (flat, still) | 200 samples, sd 0.0025 g; up (−0.005, 0.029, 1.017) g, gyro bias (−2.55, 1.44, 0.61) °/s; `motion` PARKED, calibration ok, 0 corrupt reads | `[PASS]` |
| 2026-12-12 | 6 | J4 opto inputs at 12 V (XY + → J4.1 / J4.2, J4.3 → XY −) | IGN: open = HIGH/off, 12 V = LOW/ON; START: open = HIGH/released, 12 V = LOW/PRESSED; independent of each other | `[PASS]` |
| 2026-12-12 | 6 | `run-voltage-walk.ps1` on the mainboard (real INA3221 + PC817) | 9/9: SLEEP → ARMED → RUNNING + MARGINAL (13.31 V) → ok (13.82 V) → POWERED (12.39 V) → RUNNING → OFF_DELAY → SLEEP | `[PASS]` |
| 2026-12-12 | 7a | `run-relay-test.ps1 -Mode leds` (LED + 15 kΩ from +12 V on J2.2, J3.1–J3.4) | 14/14 answered; owner saw each LED alone (fog, grip, spare, aux, master), all on/off, selftest; reset test: AUX dark through boot. ULN ch1 (J2.2) OK after the earlier slip | `[PASS]` |
| 2026-12-12 | 7b | 5-pin relay as master on J2 (86 → J2.1, 85 → J2.2, 30 → +12, LED on 87, 87a insulated) | `on/off master` click + LED follow; reset with master on: relay drops and stays off through boot | `[PASS]` |
| 2026-12-12 | 11 | Venbas on the master relay's 87 (master-gated, as on the bike), XY 12 V / 3 A limit | Boots on `on master` in ~30 s to AA maps (mostly Bluetooth/AA connect); stayed up while fog/grip/spare/aux (LEDs) switched 3× with master held on. A loose lead first stopped it booting; repeat with the relay box (7c) loads | `[PASS]` (LED loads) |
| 2026-12-13 | 7c | Relay box on J3, gated by the master: box black commoned 86 → master 87 (LED on 87 for a visual), 4 coil wires → J3.1–J3.4; box load side (red 30 feeds, purple fused outs, white 87 outs) not connected. XY 12.0 V / 2 A. `run-relay-test.ps1 -Mode box` | 16/16 answered, reset test clean (all off through boot). Owner heard: no box click with master off (gating), each box relay on/off, all 4 drop with the master and pull back in. Runs 1–3: the XY cut out at the all-on steps (12/14) because its protections were set low (**OPP 5 W, OCP 0.5 A**); USB kept the ESP answering, so those logs looked clean. Run 4 with OPP 30 W / OCP 1.5 A / limit 2 A: XY stayed on, all 4 drop with the master (loud, step 13) and pull back in (14), relay 1 heard dropping at the reset test (16). `on all` (master + 4 box coils): **about 0.70 A** at 12 V, idle 65 mA, so about 0.13 A per coil, 8.4 W | `[PASS]` |
| 2026-12-17 | 2 | Q1 (IRF4905) + Dz1 fitted, XY + moved from J2.1 to J1.1 (board now fed through Q1) | owner: Q1 fully on (mV drop J1.1 → `+12V_PROT`, not a 0.6 V diode drop), gate ≈ 1.1 V, 14.4 V no extra current. Supply current 35 mA at 12 V. **Reverse-polarity test not done yet** (do it with the INA sense lead off, ESP out, 20 mA limit) | `[PASS]` (forward only) |
| 2026-12-17 | 4/5 | ESP + modules fed through Q1 (J1), USB plugged after the supply | `status` all 5 relays off; INA3221 0x40 CH1 12.008 V (XY 12.0 V); IGN/START HIGH (off/released); `i2c` 0x40 + 0x68; SLEEP. 35 mA at 12 V with the ESP in (65 mA on 12-12 via J2.1; lower draw, not a fault) | `[PASS]` |
| 2026-12-17 | 6/7c | ADR-0026 firmware (`33a74a5`) flashed to the bench twin; key cycle on real sensors, OUT1–4 wanted from the Venbas (media prototype) / phone app | Key off: grip off at once, OFF_DELAY. XY at ~11.9 V: **battery guard** cut the master after 10 s (vbus 11.91 < 12.00) → SLEEP, fog/spare/aux off. Key on: OUT2 grip stays off (keyon off), OUT3/OUT4 off, OUT1 "last" restored then set off by the BTN1 latching switch (no button wired). Second cycle at 13.9 V: box hold 30 s expired → master off → SLEEP, last saved; key on, all off as expected | `[PASS]` |
| | | | | `[PASS]` / `[FAIL]` |
