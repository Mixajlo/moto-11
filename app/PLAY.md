# Publishing moto-11 on Google Play

Why Play at all: Android Auto on a real head unit (the Venbas) only lists **Car App Library**
apps whose installer is the Play Store (found 2026-12-12/16, see `README.md`). Any Play track
counts, including **internal testing**, so the app shows on the Venbas as soon as it is installed
from an internal-testing link. Public release is a separate, later step.

Checked against Google's pages on 2026-12-20; re-check them before each step, they change often.

## Does the Android Auto part fit Play's rules?

Yes, as it is. The car service declares `androidx.car.app.category.IOT` and draws a
`GridTemplate`, which is what Google suggests for IoT car apps
([IoT car apps](https://developer.android.com/training/cars/apps/iot)). The only IoT quality rule,
**IT-1** ([car app quality](https://developer.android.com/docs/quality-guidelines/car-app-quality)),
allows while driving: viewing device state (Engine, Battery, Alert tiles), one-touch on/off
(Fog, Grips, the OUT tiles) and event alerts (crash). It forbids setup, renaming/reordering and
fine-grained control while driving. Those live only on the phone screen (rename bike, name
outputs, output behaviour, pairing), so keep it that way: **never add setup or dimming levels
to the car screen** (v2 PWM dimming stays a phone-only control, or plain on/off in the car).

Release builds don't contain the debug media prototype (`src/debug/`), so the Play bundle is
template-only.

## Fast path: on the Venbas, just for you (no 12 testers, no review)

1. **Account** (once): https://play.google.com/apps/publish/signup, personal account, US$25 by
   credit or debit card (no prepaid cards), government ID + card in the same legal name. Then
   install the **Play Console** app on your Android phone and verify the device in it.
2. **Upload key** (once): `.\tools\build-app.ps1 -NewKey`. Back up `~\.moto11\upload-key.jks`
   and its password somewhere outside the PC.
3. **Bundle:** `.\tools\build-app.ps1 -Release` → `app\mobile\build\outputs\bundle\release\mobile-release.aab`.
   (The `.aab` from 2026-12-14 in that folder is unsigned and older: rebuild.)
4. **Play Console → Create app:** name `moto-11`, App, Free. Accept **Play App Signing**.
5. **Testing → Internal testing → Create release:** upload the `.aab`, release notes, roll out.
   Play opts the app into Android Auto by itself (it reads the car metadata).
6. **Testers tab:** create an email list with your own Google account (and your wife's for the
   parked BLE relay), save, copy the **opt-in link**.
7. On the phone (signed in with that account): open the link → *Become a tester* → install from
   Play. Uninstall any adb/Android Studio copy first, Play won't replace a different signature.
8. Plug into the Venbas: moto-11 appears in the Android Auto launcher. AA's *Unknown sources*
   and the `adb install -i com.android.vending` trick are no longer needed.

Every new upload: bump `versionCode` in `mobile/build.gradle.kts`.

## App content forms (Play Console → Policy → App content)

Play may ask for some of these before the first internal rollout; all are needed before a public release.

| Form | Answer |
|---|---|
| Privacy policy | `https://mixajlo.github.io/moto-11/privacy.html` (live, checked 2026-12-20) |
| Ads | No ads |
| App access | "All or some functionality is restricted" → instructions: *Settings → Use demo data* shows every screen and the Android Auto grid without a motorcycle controller. No login. |
| Content rating | Questionnaire, category *Utility*; all answers No → rated for everyone |
| Target audience | 18+ only (it controls a vehicle) |
| Data safety | **No data collected, no data shared.** The app has no INTERNET permission; bike status and the Bluetooth address stay on the phone. Location: none collected (on Android 8–11 the permission exists only because BLE scanning requires it, `maxSdkVersion 30`). |
| Foreground service | Type **connectedDevice**, use case *Continuous data transfer to an external device*. Description: keeps the Bluetooth link to the rider's motorcycle controller while the screen is off, so status and alerts stay current and the car screen works. Impact if stopped: the bike status freezes and crash alerts are missed. **Needs a video link** (unlisted YouTube): show pairing with the bike inside the app and then switching an output, not Android's system settings. |
| Government / financial / health / news | No |

Not needed today: SMS/Call log declaration (the app has no SMS permission; the crash SMS idea
must use an emergency-exception declaration or an internet alert service later, see `README.md`).

## Public release later (anyone can install it)

Personal accounts made after 2023-11-13 must first run a **closed test with at least 12 testers
opted in for 14 days in a row**, then *Dashboard → Apply for production* (three short forms,
review usually ≤ 7 days)
([testing requirements](https://support.google.com/googleplay/android-developer/answer/14151465)).
Production releases with Android Auto get a **blocking** car-quality review
([distribute to cars](https://developer.android.com/training/cars/distribute)), so the store
listing then needs Android Auto screenshots (take them from the DHU, `tools\run-dhu.ps1`) and
the reviewer note about demo mode above.
