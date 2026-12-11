# 24. One hybrid phone/tablet app (hub + dashboard roles); ESP-managed tablet battery charging

- Status: Proposed. Builds on [ADR-0023](0023-dashboard-mode-tablet-or-projected.md) (Accepted:
  the TABLET / PROJECTED dashboard-mode setting); to be reconciled with it before acceptance.
- Date: 2026-11-18
- Deciders: Miki
- Refines: [ADR-0001](0001-esp32-authoritative-controller.md), [ADR-0006](0006-layered-connectivity.md). Related: [ADR-0012](0012-ignition-master-switch-powered-state.md), [ADR-0021](0021-generic-outputs-per-output-config.md)

## Context
- ADR-0001 makes a rugged Android tablet (Galaxy Tab Active5 target) the dashboard and the
  Android Auto receiver. ADR-0006 makes its LTE the riding radio for the crash SMS.
- The tablet is the most expensive part of the build. Cheap motorcycle Android Auto / CarPlay
  screens (12 V, IP65–67, no battery) exist, but they only show Android Auto and cannot run a
  custom dashboard.
- Android Auto can show a phone app on the car screen through Google's Car App Library:
  fixed templates (lists, panes, grids), IoT-style controls and heads-up notifications with
  actions. It has no free drawing and rate-limited refreshes.
- Builders of this open design will choose differently: phone + cheap AA screen, phone +
  tablet, or tablet only.
- A tablet kept with its battery fitted wakes instantly, but sitting at 100 % in a hot
  cockpit swells Li-ion cells. No Battery Mode avoids that but cold-boots (20–40 s) at every
  engine start, because the tablet feed is master-gated (ADR-0012).
- The ESP stays authoritative (ADR-0001): every screen only renders and sends requests.

## Decision
- **One hybrid Android app** (Kotlin, in `app/`) for any phone or tablet. Each device picks its
  **roles** in settings, and the roles can be combined:

  | Role | What the device does |
  |---|---|
  | **Hub** | BLE client of the ESP in the background (foreground service): alerts, crash SMS over its LTE, parked event relay (ADR-0006). Projects the **Android Auto** screens when an AA display is connected. |
  | **Dashboard** | Full custom dashboard on the device's own screen, as its own BLE client of the ESP. |

  The setups are just combinations:

  | Setup | Riding phone | Other device |
  |---|---|---|
  | **A. Android Auto screen** (e.g. a VENBES) | Hub; shows on the AA screen | — |
  | **B. Phone + tablet / spare phone** | Hub (navigation / AA, crash SMS) | Dashboard |
  | **C. Phone as the display** (no AA screen carried) | Hub **and** Dashboard, on a handlebar mount | — |
  | **D. Tablet only** | Parked relay only | Dashboard + its own LTE for the SOS |

  The app switches itself: when Android Auto connects it serves the AA screens; when the
  dashboard role is on it shows the full dashboard. The owner's plan: a VENBES AA screen on the
  bike (A) and the riding phone as the display when the VENBES stays at home (C); an old Android
  phone or tablet at home as a dashboard for bench testing.
- **Every screen is a direct BLE client of the ESP** (ESP32 serves 2–3 connections). Devices
  never sync with each other; the ESP holds the state. The bench twin works the same way, so
  the app is tested against the bench ESP first.
- **Android Auto content uses only Car App Library templates.** Status is text plus icons, so it
  is colourblind-safe by construction. Warnings and the crash countdown are heads-up
  notifications with action buttons.
- **Bike battery and config in every setup:** voltage, RUNNING/POWERED, charge state and the
  marginal warning; editing the supervisor, load and output config (the console's `config`, as
  in ADR-0013).
- **Tablet battery manager (only when the tablet runs with its battery fitted):**
  - the tablet's PD buck moves from the box's 5 A direct-out to a switched output, by default
    **OUT4 (the unassigned AUX channel)**;
  - the tablet app reports its battery % and battery temperature over BLE;
  - the ESP switches OUT4 to keep the battery between about **40 % and 80 %**, and cuts charging
    above about **40 °C** battery temperature (both tunable);
  - **no report for about 2 min** (app dead, tablet asleep without reporting) → the ESP keeps
    OUT4 **on**: the tablet needs power more than it needs the charge limit;
  - ESP dies or key-off → OUT4 goes off (fail-OFF) and the tablet runs on its own battery;
  - in No Battery Mode the manager is disabled and OUT4 simply stays on with the master.
- **Firmware prerequisite:** the ESP BLE GATT service (ADR-0006 contract: Status, Events,
  Config) gains an Output-control and a Tablet-battery characteristic. It is built first, as
  part of the alert-delivery milestone.

## Consequences
- **Easier:**
  - a cheap AA screen becomes a real option; the expensive tablet is optional;
  - one codebase for every setup;
  - the tablet can keep its battery and wake instantly without living at 100 % in the heat.
- **Harder:**
  - in setup A the phone must be on the bike and connected for the dash and the crash SOS;
    the app has to keep the BLE link alive as a foreground service;
  - Android Auto limits: one full-screen app at a time, capped list lengths while moving,
    throttled refreshes, no gauges;
  - a sideloaded AA app needs Android Auto's developer *Unknown sources*; Play Store release
    needs Google's car-app review;
  - OUT4 is taken by the tablet when the battery manager is used.
- **Follow-on work:**
  - ESP BLE GATT service, bonding/whitelist, and host tests;
  - the app: BLE client, status, outputs, settings, alerts; then AA screens; then tablet
    dashboard role and the battery manager;
  - ADR-0021 defaults: OUT4 = `tablet` when this ADR is accepted;
  - harness: the tablet feed lands on OUT4 instead of the 5 A direct-out (same 18 AWG pair).
- A simpler first step for a Samsung tablet is its built-in "Protect battery" (stop at 80–85 %).
  The ESP manager adds the heat cut-off and works on any tablet.

## Alternatives considered
- **Tablet only (ADR-0001 as written):** best dashboard, but expensive, and the only option for
  builders.
- **AA screen only, no custom app:** cheapest, but the rider never sees charge state, warnings
  or the crash countdown.
- **Phone relays data to the tablet:** two links to keep alive, and the tablet goes blind when
  the phone isn't there. Direct BLE from each screen is simpler and matches ADR-0001.
- **Tablet battery managed by the tablet app alone:** Android can't stop its own charging
  without root. Only cutting the feed works, and the ESP owns the feed.
- **No Battery Mode only:** safest for the battery, but a 20–40 s cold boot at every engine start.
