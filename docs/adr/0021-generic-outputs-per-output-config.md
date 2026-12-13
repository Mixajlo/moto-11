# 21. Generic outputs OUT1–OUT4 with per-output config; crank detection by START or voltage dip

- Status: Accepted (agreed 2026-11-10 / 2026-11-12). **Names built 2026-12-13** (see the
  amendment at the end); the per-output behaviour config and crank detection are not built yet.
- Date: 2026-11-18
- Deciders: Miki
- Amends: [ADR-0019](0019-load-manager-shed-policy.md). Related: [ADR-0016](0016-button-wiring-and-runtime-mapping.md), [ADR-0018](0018-five-channel-relay-drive.md), [ADR-0022](0022-pwm-expansion-board.md)

## Context
- The four box relays (J3.1–4, ULN ch2–5, ADR-0018) are named after one owner's loads: FOG,
  GRIP, SPARE and AUX. The load manager (ADR-0019) hard-codes their behaviour: grips are
  engine-only and shed first, fog is shed second, spare and AUX pass straight through.
- This is an open design. Other builders will differ: factory grips, no fog lights, a heated
  seat, a DRL. The owner already plans OUT3 = heated seat, and the PWM board adds four more
  outputs (OUT5–OUT8, ADR-0022) that need the same policy.
- Grips are currently remembered across key-off. In practice every ride should start with them
  off and turn them on only on demand.
- Crank detection uses the START opto (GPIO 35). That needs a wire to the start-button signal,
  which the owner does not want to depend on. Looking at when cranking actually matters:
  - on a first start the box is off anyway, because the master relay closes only at RUNNING;
  - grips are engine-only, so they are already off while cranking;
  - the only real case is the fog during a restart after a stall, with the key still on.

  That case shows up as a battery-voltage dip on the INA3221, which is already wired. But the
  fog must not run while cranking, so the START wire stays the fast path when it is fitted.

## Decision
- **MASTER stays fixed** and supervisor-owned. FOG / GRIP / SPARE / AUX become generic
  **OUT1–OUT4** (J3.1–J3.4, ULN ch2–5). PWM-board outputs continue as OUT5–OUT8.
- **Each output has its own runtime config in NVS** (ADR-0013 style: firmware defaults, validated
  edits, survives reboot/OTA):

  | Field | Meaning |
  |---|---|
  | `name` | Free label shown in the console/app, e.g. `fog`, `grips`, `seat`. |
  | `engineOnly` | Held off unless RUNNING (remembered while held, as grips are today). |
  | `shed` | Load-shed order on marginal charging; 1 is shed first, `0` = never shed. |
  | `crank` | Held off while cranking is detected. |
  | `default` | On or off at key-on. |

- **Defaults** (reproduce today's behaviour, minus the changes below):

  | Output | Name | engineOnly | shed | crank | default |
  |---|---|---|---|---|---|
  | OUT1 (J3.1) | fog | no | 2 | yes | off |
  | OUT2 (J3.2) | grips | yes | 1 | yes | off |
  | OUT3 (J3.3) | — (planned: seat) | no | 0 | no | off |
  | OUT4 (J3.4) | — | no | 0 | no | off |

  A latching button still sets its output from the switch position at key-on (ADR-0016).
- **Grips forget at key-off.** A rider request lives for one key-on. A stall and restart within
  the same key-on may bring a request back; key-off clears it.
- **Crank detection: START wire OR voltage dip.** Cranking is detected when either is true:
  - **START held** (GPIO 35 via the U5 opto). This is instant, so the outputs drop the moment the
    button is pressed. An unwired J4.2 reads "not pressed" (R10 pull-up), so leaving it out costs
    nothing;
  - **a Vbus dip** below about **11 V** with the key on (ARMED/POWERED). The threshold is a
    starting guess; confirm it on the bike with `sensors`. This is the fallback when the START
    wire isn't fitted.
- **The INA3221 samples fast while the key is on and the engine isn't running.** The normal
  setting (3 channels × 128 averages ≈ 0.85 s per reading) would be about 1 s late and would
  smooth the dip away. So in ARMED/POWERED the driver reads **CH1 only with 16 averages
  (≈ 35 ms per reading)**, and returns to the heavy averaging once RUNNING, where it filters
  alternator ripple.
- **Outputs with `crank` set stay off while cranking**, and until RUNNING plus a settle time.
  The settle time reuses `crankHold`, default changed to **2 s** (was 1.5 s after START
  release).
- **Buttons map by output number.** The internal channel order (master, OUT1–OUT4) is
  unchanged, so stored button mappings and relay indices need **no NVS migration**.
- The console accepts `out1`–`out4` and each output's configured name. The old names `fog`,
  `grip`, `spare` and `aux` stay as aliases, so existing `tools/` scripts keep working.

## Consequences
- **Easier:**
  - any builder can change what each output does without a firmware edit;
  - OUT5–OUT8 on the PWM board slot into the same config, plus a PWM duty;
  - the START wire becomes optional. Without it, a restart after a stall may leave the
    `crank` outputs (fog) on for about 0.1 s of cranking before the dip is seen. With it, they
    drop instantly.
- **Harder:**
  - more config to validate (shed orders must be unique among shed outputs);
  - the 11 V threshold has to be measured on the real bike; a weak battery or a cold start may
    need a different value;
  - the INA driver gains a second sampling mode, and the supervisor has to switch it on state
    changes. Fast readings are noisier, so the charge thresholds (ADR-0012) must only be judged
    on the slow, averaged readings.
- **The START opto (U5, J4.2) stays on the PCB.** It is cheap and keeps the option open
  (fairings-off-once). It is no longer a pre-order or pre-ride blocker.
- **The headlight cranking cut is unaffected.** That 5-pin relay is driven straight from the
  start-button signal, with no ESP involved (ADR-0018). It stays fail-ON.
- **Follow-on work:**
  - `pins.h`, `relays`, `loads`, `config`, `buttons` and the console move to OUTn naming;
  - the INA3221 fast/slow sampling switch in `ina3221.{h,cpp}`;
  - host tests for the per-output config and for crank detection (START, dip, and both);
  - the `run-voltage-walk.ps1 -Mode loads` profile: crank = drop the XY to about 10.5 V;
  - schematic net names to OUTn (via Konnect; copper unchanged);
  - `docs/` and CLAUDE.md updated to match.

## Alternatives considered
- **Keep the fixed FOG/GRIP/SPARE/AUX roles:** fits only this bike, and the PWM board would need
  its own hard-coded roles too.
- **START wire only:** instant, but every bike would need the extra wire to the start button.
- **Voltage dip only:** with the normal averaging it is about 1 s late and may miss the dip
  entirely, so the fog would run through the start of a restart crank. Kept as the fallback,
  with fast sampling.
- **Remember grips across key-off:** convenient on a cold week, but a forgotten grip request
  comes back silently on the next ride. On demand is clearer.
- **Rename the RelayId order:** would force an NVS migration of the button mappings for no gain.

## Amendment 2026-12-13: names first, neutral defaults
- The owner asked for the outputs to be generic in the app as well: not everyone uses the same
  relay for the same load. So the `name` field was built first, on its own.
- **Default names are neutral: "Relay 1"–"Relay 4"** (not fog/grips as in the table above). The
  rider names them in the app (Settings > Outputs) or the console (`out name <1-4> <text>`).
- Stored on the ESP (`src/out_names.{h,cpp}`, NVS `out`), sent to the app over BLE (ADR-0025:
  command `04`, OUTPUT NAMES characteristic `0008`). Phone, tablet, Android Auto and the
  notification all show them. The console also accepts `out1`–`out4` and single-word names.
- The **behaviour defaults stay as in the table** (OUT2 engine-only and shed first, OUT1 shed
  second) until `engineOnly` / `shed` / `crank` / `default` become per-output config. Until
  then a builder should wire the heated load to OUT2 and the fog lights to OUT1.
- Each output also gets **one of 6 icons** (switch, fog lights, heated grips, heated seat,
  charger, light bulb), picked in the same dialog as the name and stored on the ESP as a number.
- The app's car screen drops its Engine tile: the engine state moves into the title, so the four
  outputs, alert and battery still fit one screen (6 tiles).
