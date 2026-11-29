# Kona Trips: an OBD trip and battery dashboard for the Hyundai Kona Electric

An Android app that reads the Kona Electric over a Bluetooth OBD adapter. It logs every trip (GPS route, energy, driving style), every charge (with charge curves and an optional cost log), and battery and car health. On the car's Android Auto screen it shows four swipeable pages: the car, the current trip, range since the last full charge, and tyres and temperatures. A charging screen replaces them while the car charges.

All data stays on the phone. There is no account, server or analytics.

> **Using an AI coding agent?** Point it at [`AGENTS.md`](AGENTS.md). It holds step-by-step setup instructions written for agents (Claude Code, Codex, Cursor and others). For example: *"Read AGENTS.md and set this app up for my car."*

Only the code is shared; there is no ready-made app to download. You build it yourself.

---

## What you need

| | |
|---|---|
| **Car** | Hyundai Kona Electric 2019–2023 (first generation, "OS"). Written and tested on the **India 39.2 kWh** version. See [Other Kona versions](#other-kona-versions). |
| **OBD adapter** | A Bluetooth **Classic** ELM327-type adapter (shows up as a normal paired Bluetooth device). Tested with the Vgate iCar Pro BT 3.0. **Recommended: vLinker MC+**, because the Vgate doesn't wake up by itself on electric cars and stops trips from starting automatically. Bluetooth LE-only adapters won't work. |
| **Phone** | Android 12 or newer, 64-bit (arm64). |
| **Computer** | Windows, macOS or Linux with [Android Studio](https://developer.android.com/studio) (it installs the JDK and Android SDK for you). |
| **For Android Auto** | A [Google Play developer account](https://play.google.com/console/signup) (one-time US$25). See [Why Android Auto needs Google Play](#why-android-auto-needs-google-play). |

---

## 1. Build and install on your phone (no Android Auto)

This gets the phone app running. Do this first even if you want Android Auto.

1. Install Android Studio and open this folder (**File → Open**). Let it finish syncing. It downloads Gradle and the Android SDK, including platform 36.
2. On the phone: **Settings → About phone →** tap **Build number** 7 times, then turn on **Developer options → USB debugging**. Connect it by USB and accept the prompt.
3. In Android Studio, open **Build Variants** (left edge) and pick **`sideDebug`**. Press **Run ▶**.

   Or from a terminal:
   ```bash
   ./gradlew installSideDebug          # macOS / Linux
   gradlew.bat installSideDebug        # Windows
   ```
4. The app is called **Kona Trips** (package `com.akki.konatrip`).

## 2. First-time setup in the app

1. Pair the OBD adapter in the phone's **Bluetooth settings** first (PIN is usually `1234` or `0000`). The car must be on (READY) or the adapter powered.
2. Open **Kona Trips → Setup → OBD dongle**, allow Bluetooth, and pick your adapter. If it's not listed, tap **Show all paired devices**.
3. **Setup → Electricity price**: enter what you pay per kWh at home. The default (₹8) is only a placeholder.
4. Go to the **Car** tab and tap the Bluetooth chip at the top right. Allow **location** (for the route map) and **notifications** (the recording notice).
5. Optional: **Setup → Start automatically → Choose your car** and pick the car's own Bluetooth (the one used for calls). Recording then starts when the phone connects to the car. For the route map on these trips, set the app's location permission to **Allow all the time**.

Trips appear on the **Trips** tab after you drive at least 300 m. Charges are logged on the **Charging** tab.

**Before you reinstall or uninstall:** use **Setup → Back up trips → Save backup**. Uninstalling deletes all trips. Note that the backup file in Downloads holds your full GPS history.

---

## 3. Android Auto

### Why Android Auto needs Google Play
Android Auto only shows apps that were installed from Google Play. A sideloaded build is hidden even with Android Auto's "Unknown sources" developer option turned on (Android Auto 17.7 and later). The free and private way through is **your own Play Console app on the internal testing track**. It needs no Google review, only you (and up to 100 testers you invite) can see it, and it installs from the Play Store like a normal app.

### Steps
1. **Pick your own package name**, for example `com.yourname.konatrips`. It must be unique on Google Play, and it can never change for that Play app.
2. **Make a signing key** (once). Keep it safe and never commit it.
   ```bash
   keytool -genkeypair -v -keystore upload-key.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
   ```
   Then create `keystore.properties` next to this README (it is git-ignored):
   ```properties
   storeFile=upload-key.jks
   storePassword=YOUR_STORE_PASSWORD
   keyAlias=upload
   keyPassword=YOUR_KEY_PASSWORD
   ```
3. **Build the Play bundle** with your package name:
   ```bash
   ./gradlew bundlePlayRelease -PplayAppId=com.yourname.konatrips
   ```
   The file is `app/build/outputs/bundle/playRelease/app-play-release.aab`. To skip the `-P` each time, add `playAppId=com.yourname.konatrips` to `gradle.properties`.
4. In [Play Console](https://play.google.com/console): **Create app** (app, free). Then under **Test and release → Testing → Internal testing**:
   - **Testers** tab: create an email list with your own Google account (the one on your phone) and save.
   - **Create new release**: accept **Play App Signing** (Google keeps the final signing key, and your key becomes the "upload key"), upload the `.aab`, give it a name, then **Save and publish**.
   - Under **Advanced settings → Form factors**, add **Android Auto** if Play asks for it.
   - Play may ask you to fill in a few App content items first (privacy policy, data safety, target audience). For internal testing, short honest answers are enough: the app collects location and stores it only on the device.
5. Open the **opt-in link** from the Testers tab on the phone, accept, and install from the Play Store. It can take up to an hour to appear the first time.
6. Connect the phone to the car. In Android Auto's launcher, open **Kona Trips**. Swipe or use ‹ › to change pages.

**Updates:** raise `versionCode` (and `versionName`) in `app/build.gradle.kts`, build again (step 3), and upload a new internal testing release.

**Moving from the sideloaded app to the Play app:** they are different packages, so they don't share data. Save a backup in the old app (Setup → Back up trips), install the Play app, then restore it there (Setup → Restore).

---

## Other Kona versions
Things are set up for the **India 39.2 kWh, 90-cell** Kona Electric:
- Battery capacity is `CAPACITY_KWH = 39.2` in `app/src/main/java/com/akki/konatrip/Trips.kt`. The 64 kWh pack also has 98 cells, but the app reads 96 cell slots and the cell map shows 90.
- Money is shown in ₹. Distances are in km, pressures in psi, and temperatures in °C.
- The OBD byte offsets come from community tables (evDash, JejuSoul) and were checked on one car. If a value looks wrong, use **Setup → Share debug data** (the latest raw replies from the car) to compare against `Obd.kt`.

---

## Project layout
| File | What it does |
|---|---|
| `Obd.kt` | Bluetooth ELM327 link, the Kona PIDs and how each byte is decoded |
| `TripService.kt` | Foreground service: polls the car, records trips, detects charging |
| `Trips.kt` | Trip samples, summaries, driving score, storage, settings (`Prefs`) |
| `Charging.kt` | Charge log, charge curves and cost |
| `CarApp.kt`, `AaPages.kt` | Android Auto screens, drawn on the car's surface |
| `Home.kt`, `TripsUi.kt`, `TripDetail.kt`, `Health.kt`, `MainActivity.kt` | Phone screens (Jetpack Compose); Setup is in `MainActivity.kt` |
| `Charts.kt`, `Ui.kt` | Charts and shared UI pieces |
| `AutoStart.kt` | Starts recording when the phone connects to the car's Bluetooth |
| `TripBackup.kt` | Backup and restore to a zip in Downloads |
| `app/src/test/` | Unit tests and Robolectric screenshot tests (`./gradlew testSideDebugUnitTest`) |

Data on the phone (app-private storage): `files/trips/<id>.csv` (one row per ~second: GPS, speed, power, temperatures, and more) and `.sum` summaries, `files/charges.csv`, `files/charge-readings/`, and `files/raw_latest.txt` (debug).

## Privacy
Everything is stored only on the phone. The app makes two kinds of network request: map tiles from OpenStreetMap, and place names for trip start and end points from Android's geocoder (Google). Backups and shared debug files leave the phone only when you choose to share them.

## Credits
The car renders are made from ["2019 Hyundai Kona EV"](https://sketchfab.com/) by tonielpro520 on Sketchfab, licensed CC BY 4.0. Maps © OpenStreetMap contributors. PID tables thanks to the evDash and JejuSoul projects.
