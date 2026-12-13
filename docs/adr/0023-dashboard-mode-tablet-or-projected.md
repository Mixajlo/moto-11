# 23. Dashboard mode setting: full Android tablet or projected Android Auto screen

- Status: Accepted — **amends [ADR-0001](0001-esp32-authoritative-controller.md)** (the
  dashboard device) and **[ADR-0006](0006-layered-connectivity.md)** (who is the radio when riding)
- Date: 2026-11-28
- Deciders: Miki

## Context
ADR-0001 put the dashboard on a full Android tablet (Galaxy Tab Active5 target) that runs our
app, talks BLE to the ESP, and doubles as an Android Auto receiver for the phone.

Miki has since bought a **Venbas 6.86" motorcycle screen** (waterproof connector, no internal
battery). From the product photos it shows no Play Store, so it is most
likely a **CarPlay / Android Auto mirror only**: it cannot install our app. It can only show
what a phone projects to it. Miki also has a **spare full Android tablet** (bought for the
kids) that is the natural BLE client for bench tests.

So there are now two real display setups, and we may switch between them over the life of the
bike (bench vs bike, screen dies, a better tablet later). Miki wants **one app with a setting
that says which one we have**, not two apps and not a hard-coded choice.

What does not change: the ESP is authoritative (ADR-0001). The display, whichever it is,
renders state and sends user intents. It never decides.

## Decision
We will build **one Android app with a `Dashboard mode` setting** with two values:

| Mode | Where the app runs | Who is BLE central to the ESP | How the UI is shown | Riding radio (crash SMS, data) |
|---|---|---|---|---|
| **TABLET** (full Android tablet) | On the tablet on the bars | The tablet | Our own full-screen Android UI on the tablet | The tablet (its LTE if it has one, else a phone hotspot) |
| **PROJECTED** (Android Auto screen) | On the rider's phone | The phone | Android Auto templates (Car App Library), projected to the screen | The phone |

1. **Choosing the mode.** The app asks once on first launch ("What is on the bars?") and the
   answer lives in the app's settings, where it can be changed at any time. Changing it
   restarts the app's dashboard service in the new role. The setting is stored on the device
   running the app, not on the ESP: it describes the display, not the bike.
2. **One shared core.** The BLE client, the GATT contract (Status / CrashFlag / EventRead /
   EventAck / Config, ADR-0006), the event-queue drain, the crash countdown and SMS, and the
   config editor are one module used by both modes. Only the presentation layer differs:
   a normal Android activity in TABLET mode, a `CarAppService` with templates in PROJECTED mode.
3. **The ESP stays mode-agnostic.** The firmware and the GATT contract are identical in both
   modes. The ESP serves whichever bonded central connects (tablet, phone, or the wife's phone
   as a parked relay). No firmware config key is added for this.
4. **Crash SMS follows the app.** The device running the app in the dashboard role sends the
   crash SMS after the 30 s cancel window (ADR-0020): the tablet in TABLET mode, the phone in
   PROJECTED mode. The cancel action is on the dashboard UI in both modes.
5. **Parked relay is unchanged.** Whatever the mode, the owner's and wife's phones still drain
   the NVS event queue opportunistically when parked (ADR-0006).
6. **Android Auto only, not CarPlay.** The screen supports both, but our phones are Android.
   CarPlay would need a separate iOS app and an Apple entitlement; out of scope unless an
   iPhone joins the setup.
7. **Bench testing.** The kids' tablet runs the app in TABLET mode as the bench BLE client.
   PROJECTED mode is bench-tested with the phone and the Android Auto Desktop Head Unit (DHU)
   emulator on the PC, then on the Venbas screen.
8. **Harness unchanged.** The "fairings off once" switched 18 AWG dashboard pair (§08/§09,
   wire W10) stays and feeds whichever display is fitted. The 12 V → USB-C PD buck is needed
   for the tablet; the Venbas screen runs on 12 V direct from its own cord, so it needs no PD buck.
   It has no battery, so a crank dip would reboot it. It is fed through a **waterproof (IP67)
   automatic buck-boost regulator, 12 V 3 A (36 W) out, input minimum 8 V preferred (9 V
   acceptable)**, after the master-gated feed, which keeps it alive while cranking. It must be
   buck-boost, not a plain buck: a buck cannot hold 12 V out when the input sags below 12 V.
   No battery or UPS module (it would break fail-OFF). With ADR-0012 the box is off during a cold
   start, so only a restart from POWERED dips the screen.

   *Bench-measured 2026-12-11 (bench test plan, stage 11), screen on the XY supply directly:*
   about 2.3 W (0.18 A idle, 0.19 A with Android Auto at 12 V; 0.26 A at 9 V, constant power),
   so 3 A is ample. Once booted it runs down to 9 V and resets at about 7.9 V. **It needs about
   11 V to boot:** at ≤ 10 V it loops, restarting each time Bluetooth starts. It rides out a
   dip to about 7.8 V for about 1 s, but not longer, which is shorter than a real crank (1–3 s).
   Power-on to Android Auto maps takes 30–32 s. Each crank reboot therefore costs half a minute
   of navigation, so the regulator is required. Repeat the dip test through the regulator once
   it is fitted.

## Consequences
- The display hardware becomes a swap, not a redesign: change the setting, not the code.
- In PROJECTED mode the bike's dashboard is only visible while the phone is connected to the
  screen. Bike function is unaffected (ESP authoritative), and the screen still shows maps and
  music via Android Auto.
- Android Auto templates are restrictive: fixed layouts, no custom drawing, throttled refresh,
  limited items per screen. The PROJECTED UI is a compact status pane (bus voltage, state,
  load states, alerts) plus a few action buttons, not a copy of the tablet UI. The rich UI
  (config editing, button mapping, logs) lives in TABLET mode and on the phone itself.
- **Distribution (corrected 2026-12-12, bench-tested):** a sideloaded Car App Library app does
  **not** show on a real head unit, even with Android Auto's "Unknown sources" on. It only
  shows on the PC Desktop Head Unit. To reach the Venbas the app comes from **Google Play**:
  an internal testing track (testers only) first; a **public release is the owner's goal**
  later (closed test of 12 testers × 14 days for a personal account, Android Auto quality
  review, a demo mode for reviewers, privacy policy, and Play's SMS-permission rules for the
  crash alert). The app uses the **IOT** category.
- In PROJECTED mode the phone holds BLE to the ESP and the Android Auto link to the screen at
  the same time; this must be verified on the real screen (wireless AA also uses phone Wi-Fi).
- **Audio goes through the phone, not the screen** (bench-tested 2026-12-13). The Venbas has
  no headset pairing, so the helmet headset and the XS01 handlebar media remote both pair to
  the phone. With wireless Android Auto running on the Venbas at the same time, music, Google
  Maps voice prompts and a phone call all reached the helmet headset. The screen carries the
  picture only. The same pairing works in TABLET mode, so the setup does not depend on the
  display. Still open: adding the ESP's BLE link on top, and a ride test.
- The tablet section of the electrical plan (§10) now describes TABLET mode only; the Galaxy
  Tab Active5 stays the recommendation if a permanent tablet is ever fitted.
- Follow-on work: the `app/` project (shared core + two front-ends), the GATT contract spec,
  and a bench walkthrough for both modes.

## Alternatives considered
- **Tablet only (status quo, ADR-0001):** rejected. It ignores the screen Miki has bought.
- **Projected only:** rejected. It throws away the richer tablet UI and the kids' tablet as an
  easy bench client, and locks us to whatever Android Auto templates allow.
- **Two separate apps:** rejected. Doubles the BLE/alert code that must behave identically.
- **Auto-detect the mode (Android Auto connected or not):** not chosen as the primary
  mechanism. A phone may be connected to a car's Android Auto too, and the explicit setting is
  what Miki asked for. The app may still use the AA connection state as a hint later.
- **Store the mode on the ESP (NVS key):** rejected. The ESP does not need it (point 3), and it
  would let a display choice touch bike-side config.
