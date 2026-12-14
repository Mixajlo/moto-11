# 26. Per-output behaviour: engine, stall, key-on, key-off hold, cranking and load shedding

- Status: Proposed (owner's answers to A–E folded in 2026-12-14). **Firmware implemented
  2026-12-14** (loads, supervisor box hold + battery guard, NVS, console, BLE `06` / `0009`,
  host tests); not yet run on the bench. App 2026-12-14: shows "held: key off" / "held:
  battery low" and the battery-low alert, demo mirrors the defaults; the behaviour settings
  stay console-only on purpose (owner: not for app users to change).
- Date: 2026-12-14
- Deciders: Miki
- Refines: [ADR-0021](0021-generic-outputs-per-output-config.md) (the behaviour fields it agreed but never built).
  Builds on [ADR-0012](0012-ignition-master-switch-powered-state.md) (supervisor states),
  [ADR-0019](0019-load-manager-shed-policy.md) (load manager), [ADR-0016](0016-button-wiring-and-runtime-mapping.md)
  (buttons), [ADR-0025](0025-ble-gatt-service-v1.md) (BLE).

## Context

### What the master relay already does (ADR-0012)
The master relay powers the whole relay box, so it decides whether any output *can* be on.
Per-output settings only matter while it is on.

| Supervisor state | Key | Engine | Master relay |
|---|---|---|---|
| SLEEP | off | off | off |
| ARMED | on | not started yet | off (first power-on needs the engine running) |
| RUNNING | on | running (≥ 13.2 V for 1 s) | **on** |
| POWERED | on | stopped (< 12.9 V for 2 s): stall, kill switch | **on**, for at most 10 min (`backstop`), then off → ARMED |
| OFF_DELAY | off | – | **on for 30 s** (`offDelay`), then off → SLEEP |

So an output can only be on in **RUNNING, POWERED and OFF_DELAY**. The question for each
output is what it does in those three, while cranking, and when charging is weak.

### What the outputs do today (firmware, `loads.cpp`)
The behaviour is fixed per relay, from the time OUT1/OUT2 were "fog" and "grips":

| Output | Needs the engine | Off while cranking | Shed when charging is low | After key-off |
|---|---|---|---|---|
| OUT1 (was fog) | no | yes | second | remembered until the ESP restarts |
| OUT2 (was grips) | **yes** (waits in POWERED, comes back on restart) | yes | **first** | remembered until the ESP restarts |
| OUT3 | no | no | never | relay just stays as it was |
| OUT4 | no | no | never | relay just stays as it was |

Problems:
- It only fits one bike. Outputs now have rider names and icons (ADR-0021 amendment), but a
  rider who wires a heated seat to OUT3 gets none of the heater behaviour.
- ADR-0021 agreed "grips forget at key-off" (a request lives for one key-on); not built yet.
- In POWERED with the engine off, nothing protects the battery for up to 10 minutes except
  the engine-only rule.

## Decision (proposed)

### 1. Five settings per output, stored on the ESP
Each OUT1–OUT4 gets these settings, in NVS next to its name and icon, with the
ADR-0013 rules: firmware defaults, validated edits, survives reboot and OTA.

| Setting | Values | Meaning |
|---|---|---|
| **Runs with** | `engine` / `key` | `engine`: only on while the engine runs (RUNNING). In POWERED and OFF_DELAY it is held off and shows "waits for the engine"; it comes back by itself when the engine restarts. `key`: on whenever the master is on, so it survives a stall, the kill switch and the 30 s off-delay. |
| **Shed when charging is low** | `yes` / `no` | When charging is weak (RUNNING + charge marginal for 5 s): **all** outputs with `yes` go off **at once** (owner, 2026-12-14). They come back together `shedStep` (30 s) after charging has recovered. Replaces the one-step-per-30-s ladder of ADR-0019. |
| **After key-off** | `30 s` / `hold` | `30 s`: goes off 30 s after key-off (`offDelay`, as today). `hold`: stays on (if it was on) for the whole **box hold** below. Heaters (`engine`) are always off at key-off. |
| **Off while starting** | `yes` / `no` | Held off while the starter cranks (START wire, or the voltage dip from ADR-0021), and for `crankHold` after. |
| **At key-on** | `off` / `last` / `on` | What the rider wants when the key turns on: `off` = always starts off (forget at key-off, ADR-0021); `last` = as it was at the last key-off; `on` = always wanted on. A **latching** handlebar switch overrides this: its position sets the output at key-on (ADR-0016). |

"Wanted" (rider intent, from a button, the app or Android Auto) is separate from "on": an
output is **on = wanted AND allowed**, as today. The settings only change what "allowed" means
and what "wanted" starts as.

### 2. What each output does in each state

| | RUNNING | POWERED (stall, ≤ 10 min) | OFF_DELAY (key off) | ARMED / SLEEP |
|---|---|---|---|---|
| Runs with `engine` | on if wanted (unless shed or cranking) | **held off**, remembered | off | master off |
| Runs with `key`, after key-off `30 s` | on if wanted (unless shed or cranking) | **on if wanted** | on for 30 s, then off | master off |
| Runs with `key`, after key-off `hold` | on if wanted (unless shed or cranking) | **on if wanted** | **on for the whole box hold** | master off |

**Box hold: one time for the master relay after key-off** (`boxHold`, **30 s … 10 min**, default
30 s = today's `offDelay`). OFF_DELAY lasts `boxHold`; the master, the box's **direct fused
feeds (purple wires)**, the `hold` outputs and the ESP with its BLE link stay up for that time,
then the master goes off and the ESP sleeps, as today. Relay outputs set to `30 s` go off 30 s
after key-off, even while the box is still held.

Owner's setup (2026-12-14): the **Venbas screen has no battery** and gets a **direct line from
the master** (a purple wire: the box's fused direct output), **not** one of the four relay outputs
OUT1–OUT4, so no output setting switches it. Any power cut restarts it. It is powered whenever the
box is on: RUNNING, POWERED and the box hold, not ARMED or SLEEP. With `boxHold` = 10 min, a fuel
stop (key out to open the tank) keeps the Venbas running and the phone connected; the relay
outputs go dark 30 s after key-off. Key back on inside the 10 min: everything continues
(POWERED / RUNNING). Past 10 min the screen restarts at the next key-on, which is acceptable.

A tablet *with* a battery on this feed simply charges whenever the box is on. How a builder wires
and charge-limits such a tablet (direct feed, relay output with `hold`, ADR-0024's 40–80 % idea)
is left to them.

Cost of the hold: the master coil (~0.13–0.15 A) plus the awake ESP with BLE (~0.05–0.1 A), about
0.25 A, or ~0.04 Ah for 10 min, small next to the screen's own draw.

**Battery guard (owner, 2026-12-14):** in POWERED and OFF_DELAY (engine off, so nothing charges),
if the battery stays below `lowBatt` (default 12.0 V) for `lowBattTime` (10 s), every output goes
off and the master is cut (→ ARMED with the key on, → SLEEP with the key off). This is separate
from the 10-min POWERED backstop and protects the start battery during long stops with lights or
chargers on. The app shows it as an alert ("Battery low: outputs off").

When the master comes back on (engine start after ARMED or after the backstop), every output
returns to what is wanted. Nothing has to be pressed again within one key-on.

### 3. Presets (the app shows these first)
A rider picks a preset and only changes a setting if needed. Presets are just filled-in
values, so the ESP stores the five settings, not a preset name.

| Preset | Runs with | Shed | Off while starting | At key-on | After key-off | Typical use |
|---|---|---|---|---|---|---|
| **Heater** | engine | yes | yes | off | off at key-off | heated grips, seat, vest |
| **Light** | key | yes | yes | last | 30 s | fog lights, aux / driving lights |
| **Charger** | key | no | no | last | hold | phone / tablet charger on a relay |
| **Plain** | key | no | no | off | 30 s | anything else |

**Defaults** keep today's behaviour, minus "grips remembered":

| Output | Preset | Runs with | Shed | Crank | Key-on | After key-off |
|---|---|---|---|---|---|---|
| OUT1 | Light | key | yes | yes | last | 30 s |
| OUT2 | Heater | engine | yes | yes | **off** (was: remembered) | off at key-off |
| OUT3 | Plain | key | no | no | off | 30 s |
| OUT4 | Plain | key | no | no | off | 30 s |

`boxHold` defaults to 30 s (unchanged behaviour); the owner sets 10 min for the Venbas.

### 4. Unchanged, on purpose
- **Headlights are never an output.** They stay on the start-button 5-pin relay, outside the ESP,
  fail-ON (ADR-0004/0018). No setting can switch or shed forward lighting.
- **Fail-OFF:** if the ESP resets, every output goes off; the settings change nothing about that.
- **The master relay stays supervisor-owned**; no output setting can hold it on.

### 5. How it is set
- **App:** the output's page (name + icon) gets a **Behaviour** part: four preset buttons, then the
  five settings in plain words. The ESP checks the values and refuses invalid ones (e.g. a box
  hold over 10 min); the app shows why.
- **BLE (ADR-0025 additions):**
  - command `06 <out 1-4> <runs 0|1> <shed 0|1> <crank 0|1> <keyon 0|1|2> <afterOff 0|1>`;
  - an **OUTPUT CONFIG** characteristic `…0009` (read + notify) with 4 × 5 bytes;
  - `boxHold`, `lowBatt` and `lowBattTime` are ordinary tunables (ADR-0013), set like the others
    (the app's Config page, later).
- **Console:**
  - `out cfg <1-4> runs engine|key shed on|off crank on|off keyon off|last|on after 30s|hold`;
  - `set boxHold <sec>` (30–600), `set lowBatt <V>`, `set lowBattTime <sec>`;
  - `out preset <1-4> heater|light|charger|plain`;
  - `out` lists the settings.
- **Storage:** NVS namespace `out`, one packed value per output (`c1`–`c4`).
  - For `last`, the wanted state is written once at key-off (OFF_DELAY → SLEEP), not on every
    toggle, so the flash isn't worn out.

## Owner's answers (2026-12-14)
- **A. After key-off:** relay outputs off after 30 s, but a fuel stop (key out to open the tank)
  must not restart the **Venbas, which has no battery**. It goes on a **purple direct-fused feed**
  (powered by the master, no relay). → One **box hold** for the master, **30 s … 10 min**
  (owner: 10 min; no need for longer). Relay outputs `30 s` or `hold`. A tablet with a battery is
  the builder's own wiring choice.
- **B. Battery guard:** yes → `lowBatt` 12.0 V for 10 s, in POWERED and OFF_DELAY (above).
- **C. Shedding:** all shed-able outputs at once, not one per 30 s → "Shed" becomes yes/no.
- **D. `last` survives** an ESP reset or reflash (NVS is kept). It never turns anything on by
  itself before the engine runs: the master is off in ARMED anyway.
- **E. Shed order in the app:** not needed any more (C).

## Consequences
- Any builder can match the outputs to their own wiring without a firmware edit, and the
  PWM outputs OUT5–OUT8 (ADR-0022) fit the same settings later (plus a duty %).
- The load manager changes from fixed `RELAY_GRIP` / `RELAY_FOG` rules to a loop over
  per-output settings. Host tests cover the matrix: each setting × each supervisor state ×
  cranking × shed.
- The app gets the Behaviour part, the presets, and the `…0009` read; the WAITING reason
  ("waits for the engine", "held: charging low", "held: starting") keeps working because it
  comes from STATUS.
- More settings to validate. Defaults stay safe if NVS holds rubbish (each output falls back to
  its default).
- The supervisor's OFF_DELAY lasts `boxHold` (30 s … 10 min); relay outputs keep the fixed 30 s
  unless `hold`. The supervisor gains the battery guard. Both need host tests and a bench run on the XY supply (drop it below 12.0 V
  with the key off and a light on).
- A long hold keeps the ESP awake longer after key-off (BLE up, ~tens of mA); the battery guard
  and the 10-min maximum bound that.
- Not covered here: crank detection itself (START wire vs voltage dip, ADR-0021) and PWM
  levels (ADR-0022); this ADR only says which outputs react to them.

## Alternatives considered
- **Presets only, no individual settings:** simpler app, but a rider with an odd load (e.g. a
  heater that should survive a stall) has no way out.
- **Settings in the app only (not on the ESP):** the ESP decides (ADR-0001) and must behave the
  same with no phone connected, so the settings have to live on the ESP.
- **Keep fixed roles per relay and only rename:** what we have now; it fits one bike.
- **A hold time per output (first draft):** the master would follow the longest one anyway, so a
  single box hold plus `off`/`hold` per output says the same thing more simply, and it also covers
  loads on the direct fused feeds, which have no output of their own.
- **One longer `offDelay` with every output on:** lights would stay on for minutes after the rider
  walks away. With `off`/`hold` per output, lights go dark at key-off while the box stays up.
- **Tablet on its own always-hot feed:** never cut, but then the ESP can't manage its charging
  (ADR-0024's 40–80 % plan) and it drains the battery when parked.
- **Shed ladder, one output per 30 s (ADR-0019):** finer, but the owner prefers all at once:
  simpler to understand, and the charge comes back sooner.
