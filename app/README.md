# app/ — moto-11 Android app

The phone/tablet app from [ADR-0023](../docs/adr/0023-dashboard-mode-tablet-or-projected.md).
In **PROJECTED** mode it runs on the rider's phone and Android Auto shows it on the Venbas
screen. The ESP stays authoritative (ADR-0001): the app shows the bike's state and sends
requests ("I want fog on"); the ESP decides.

Licensed MIT, like `firmware/`.

## Status: proof of concept, demo data

- **Android Auto screen** (`car/StatusScreen.kt`): one pane with Battery, State, Outputs and
  Alerts rows and two buttons, **Fog on/off** and **Grips on/off**. It's all text, so it is
  colourblind-safe by construction.
- **Phone screen** (`MainActivity.kt`): the same status, plus buttons to simulate the bike
  (start/stop the engine, low charging), so you can watch the car screen react.
- **No Bluetooth yet.** `data/FakeBike.kt` stands in for the ESP and copies its rules: grips
  only with the engine running, and shed when charging is low. The real link waits for the
  firmware's BLE GATT service (ADR-0006), which is the next firmware milestone.

What the proof of concept has to show: a sideloaded app appears in Android Auto, and **on the
Venbas**, and the screen updates and the buttons work.

## Layout

| Path | What |
|---|---|
| `settings.gradle.kts`, `build.gradle.kts` | Gradle project (AGP 8.7, Kotlin 2.0, Gradle 8.9) |
| `mobile/` | The phone app module (package `io.github.mixajlo.moto11`) |
| `mobile/src/main/AndroidManifest.xml` | The `CarAppService` with the **IOT** car-app category |
| `mobile/src/main/java/.../car/` | Android Auto: service → session → `StatusScreen` |
| `mobile/src/main/java/.../data/FakeBike.kt` | Demo data; replaced by the BLE client later |

The Car App Library is `androidx.car.app:app:1.7.0` (stable). Android Studio may offer newer
versions of AGP/Kotlin/the library: accept them if the build stays green.

## One-time setup (Windows)

1. **Android Studio:** install it from developer.android.com/studio, or in PowerShell:
   `winget install Google.AndroidStudio`. First start: the standard setup installs the SDK.
2. **Open the project:** *File → Open* → `D:\projects\moto-11\repo\moto-11\app` (this folder,
   not the repo root). Let the Gradle sync finish (first time downloads Gradle 8.9 and SDK 35).
   There is no `gradlew` script in the folder yet; Android Studio doesn't need it. To add it,
   run the **Gradle → Tasks → build setup → wrapper** task once.
3. **Phone:** *Settings → About phone →* tap **Build number** 7 times → *Developer options →*
   **USB debugging** on. Plug it in by USB and accept the prompt.
4. **Android Auto developer mode** on the phone: open Android Auto's settings, tap **Version**
   10 times, confirm. Then in the three-dot menu → **Developer settings** → tick **Unknown
   sources**. Without this, Android Auto hides apps that didn't come from the Play Store.

## Run it

1. In Android Studio pick the `mobile` run configuration and your phone, then **Run** (▶).
   The phone shows the moto-11 demo screen.
2. **On the PC first:** install the DHU (*SDK Manager → SDK Tools →* **Android Auto Desktop
   Head Unit Emulator**). On the phone: Android Auto → three-dot menu → **Start head unit
   server**. Then, from the repo root: `.\tools\run-dhu.ps1`. A car screen opens on the PC.
   Open the app launcher in it → **moto-11**.
3. **On the Venbas:** connect the phone by wireless Android Auto as usual → app launcher →
   **moto-11**.

### What to check (proof of concept)
- [ ] moto-11 is in the Android Auto launcher (DHU, then Venbas).
- [ ] The pane shows four rows; the Battery voltage changes every few seconds.
- [ ] **Fog on** → Outputs shows `Fog ON`; the button now reads **Fog off**.
- [ ] **Grips on** with the engine running → `Grips ON`. On the phone, *Simulate: stop engine* →
      the car screen shows `Grips WAITING`, State `POWERED`, Alert "Grips wait for the engine".
- [ ] *Simulate: charging low* → `CHARGING LOW`, grips `WAITING`, Alert "Charging low".
- [ ] Maps (Waze / Google Maps) and moto-11 can be switched between without the link dropping.

## Next steps
1. Firmware: BLE GATT service on the ESP (Status / CrashFlag / EventRead / EventAck / Config).
2. Here: replace `FakeBike` with a BLE client (bonding, auto-reconnect, foreground service).
3. Crash countdown as an Android Auto heads-up alert with a **Cancel** action.
4. The `Dashboard mode` setting (TABLET / PROJECTED) and the full tablet UI (ADR-0023).
