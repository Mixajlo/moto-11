# app/ — moto-11 Android app

The phone/tablet app from [ADR-0023](../docs/adr/0023-dashboard-mode-tablet-or-projected.md).
In **PROJECTED** mode it runs on the rider's phone and Android Auto shows it on the Venbas
screen. The ESP stays authoritative (ADR-0001): the app shows the bike's state and sends
requests ("I want fog on"); the ESP decides.

Licensed MIT, like `firmware/`.

## Status: live over Bluetooth (bench-proven 2026-12-13)

- **Android Auto screen** (`car/StatusScreen.kt`): a grid of tiles, **Engine · Fog · Grips ·
  Alert · Battery** (battery last: the bars have a voltmeter). Each tile has its own icon shape
  and says its state in words (colourblind-safe). Tap **Fog** or **Grips** to ask for it; the
  ESP decides, so a tile may read `WAITING` (e.g. grips until the engine runs). During a crash
  countdown the Alert tile becomes **CANCEL CRASH**.
- **Phone screen** (`MainActivity.kt`): the same status, the link line, **Use demo data / Use
  the real bike**, **Rename bike**, **Forget this bike**, and in demo mode the simulate buttons.
- **Bike name:** stored on the ESP (default `moto11`), read from the BLE device name when the app
  connects, and shown in the title bar, the notification and the Android Auto title. **Rename
  bike** changes it for every paired phone (up to 18 bytes).
- **Bluetooth** (`ble/BleBike.kt`): scans for the moto-11 service once, remembers the bike,
  then reconnects to it by itself (autoConnect). Android asks for the **PIN** (`BLE_PASSKEY` in
  `firmware/include/secrets.h`) the first time. `ble/StatusCodec.kt` decodes the ESP's
  16-byte status and builds commands; it mirrors `firmware/src/ble_proto.h` byte for byte, and
  `StatusCodecTest` uses the same bytes as the firmware host test (ADR-0025).
- **Background link** (`link/BikeLinkService.kt`): a `connectedDevice` foreground service keeps the
  BLE link with the phone locked and no screen open (bench-tested 2026-12-13). Its notification
  shows the bike's state and has **Stop**. Started from the phone screen in bike mode (and tried
  from the car screen). **Xiaomi/MIUI:** if it still gets killed, set moto-11 to *Autostart* on
  and *Battery saver: No restrictions*.
- `data/Bike.kt` is the one place screens read from and send to; it forwards to BLE or to
  `data/FakeBike.kt` (demo, kept for Play reviewers without an ESP).

Build, test and install without opening Android Studio: `.\tools\build-app.ps1 -Install`.

> **Sideloaded = PC emulator only (found 2026-12-12).** Android Auto's *Unknown sources*
> setting does **not** apply to Car App Library apps on a real head unit. Installed from
> Android Studio, moto-11 is registered correctly on the phone (IOT category) but never
> appears on the Venbas. It does appear on the **Desktop Head Unit** on the PC. To reach the
> Venbas the app must come from **Google Play**: a Play Console account ($25 once), an
> **internal testing** track, and the Android Auto addendum accepted. Testers only; nothing public.
>
> **Going public later** (owner's goal): a personal account first needs a closed test with
> at least 12 testers for 14 days; Android Auto quality review (template-only UI, which we
> already have); a **demo mode** for reviewers without an ESP (keep `FakeBike` as a setting);
> a privacy policy + data safety form (Bluetooth, location); and a decision on the crash
> **SMS**, because Play restricts apps that send SMS on their own (emergency exception or an
> internet alert service instead).

## Sideloaded on a real screen: the media-route prototype (debug only)

Android Auto hides a sideloaded **template** (IOT) app on a real head unit: it asks the Play
Store app, which answers "app owners empty" (proven 2026-12-15/17, also offline and with a faked
installer). It still lists sideloaded **media** apps when Android Auto's developer setting
**Unknown sources** is on. So debug builds add `car/MotoMediaService.kt` (`src/debug/`): the bike
status as a media browse list, root → "moto11" tab → one folder row per output ("Relay 1 · ON",
same ring / dashed ring / slash icons), alert and battery rows. Opening an output's folder sends
the toggle (a folder, not a playable item, so music keeps playing); a burst of folder loads is
treated as a host preload and toggles nothing; every load is logged with tag `MotoMedia`.
Proven on the Venbas 2026-12-17. Release (Play) builds don't contain it.

## Release build (Play)

Step-by-step Play Console guide, form answers and the Android Auto category check: [`PLAY.md`](PLAY.md).

- Targets **Android 16 (API 36)**, as Play requires for new apps and updates since 2026-08-31
  (AGP 8.10, Gradle 8.11.1). Bump `versionCode` in `mobile/build.gradle.kts` for every upload.
- **Upload key, once:** `.\tools\build-app.ps1 -NewKey` → `~\.moto11\upload-key.jks` (outside
  the repo). Back up the file and its password.
- **Signed bundle:** `.\tools\build-app.ps1 -Release` asks for the key password (never stored) and
  writes `mobile\build\outputs\bundle\release\mobile-release.aab`. Use Play App Signing.
- Release builds accept only the real Android Auto hosts (`MotoCarAppService`); debug builds accept
  any host, so the DHU keeps working.
- **Privacy policy** for the Play listing: `https://mixajlo.github.io/moto-11/privacy.html`
  (source `docs/privacy.html`). The app has no INTERNET permission and collects no data, which is
  also what the Data safety form should say.

## Layout

| Path | What |
|---|---|
| `settings.gradle.kts`, `build.gradle.kts` | Gradle project (AGP 8.10, Kotlin 2.0, Gradle 8.11.1) |
| `mobile/` | The phone app module (package `io.github.mixajlo.moto11`) |
| `mobile/src/main/AndroidManifest.xml` | The `CarAppService` with the **IOT** car-app category |
| `mobile/src/main/java/.../car/` | Android Auto: service → session → `StatusScreen` |
| `mobile/src/main/java/.../ble/` | BLE client + wire format (ADR-0025) |
| `mobile/src/main/java/.../data/` | `Bike` hub, `FakeBike` demo data |
| `mobile/src/test/` | JVM unit tests (`StatusCodecTest`) |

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
3. **On the Venbas:** only once the app is installed **from Google Play** (internal testing
   track, see above). A build installed from Android Studio does not show there.

### What to check (bench, ESP on USB in sim mode)
- [x] App bar line reads **moto11: Connected** (renamed to Vstrom from the app); values match the ESP's `state` / `loads`
      (2026-12-13).
- [x] **Fog on/off** from the phone or the Fog tile switches the fog LED; the screen follows.
- [x] **Grips on** with the engine off → `WAITING`, "Grips wait for the engine"; console
      `sim ign on` + `sim vbus 14.2` → RUNNING and grips come **ON** by themselves.
- [x] Android Auto (DHU): **moto-11 · live**, tiles fit without scrolling.
- [x] Phone locked, no screen open for 2 min: still connected; the notification follows the ESP.
- [ ] Maps (Waze / Google Maps) and moto-11 can be switched between without the link dropping.
- [ ] Same with the headset + XS01 + Android Auto on the Venbas all connected (4 links).

## Next steps
1. Crash countdown as an Android Auto heads-up alert with a **Cancel** action.
2. Output names from the ESP once ADR-0021's per-output config exists (today OUT1 = fog, OUT2 = grips).
3. Google Play internal testing, so it shows on the Venbas ([`PLAY.md`](PLAY.md)).
4. The `Dashboard mode` setting (TABLET / PROJECTED) and the full tablet UI (ADR-0023).