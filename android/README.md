# Speedo Car (Android head unit)

Native rebuild of Speedo for the Realme X2 Pro in the car. GPL-3.0-or-later. Plan: [`docs/APK_PLAN.md`](../docs/APK_PLAN.md).

Latest test APK (built by GitHub Actions on every push to `speedo-apk`):
https://github.com/Sambuddha-Debnath/Speedo/releases/download/speedo-apk-latest/speedo-car.apk

## Install on the Realme

1. On the Realme, open the link above in Chrome. It downloads `speedo-car.apk`.
2. Open the download. If asked, allow Chrome to install unknown apps, then tap Install.
3. Open Speedo. Allow **Nearby devices**, **Location** and **Notifications**.
4. Later builds install over the top the same way (same test key, so no uninstall).

## Test 1: iPhone ↔ Realme link (milestone 1)

### Wi-Fi (internet through the iPhone)
1. iPhone: Settings → Personal Hotspot → turn on **Allow Others to Join**.
2. Realme: Wi-Fi → join the iPhone's hotspot.
3. Speedo → **iPhone** screen: the Wi-Fi card says "iPhone hotspot, internet OK" and shows an address like `http://172.20.10.3:8765`.

### Bluetooth (calls, notifications, music)
1. Speedo → **iPhone** screen: Bluetooth says **Advertising** / "Ready to pair".
2. iPhone: Settings → Bluetooth. Under **Other Devices**, tap the Realme's name.
3. Tap **Pair** on both phones. When the iPhone asks to share notifications, tap **Allow**.
4. Speedo shows **Connected** with "Calls & notifications: yes · Music: yes".

Check each, and note pass/fail:
- [ ] Play a song in Spotify on the iPhone → title/artist on **Home** and **Dash**.
- [ ] Previous / Play-Pause / Next / Volume on Speedo control the iPhone.
- [ ] Send yourself a WhatsApp/SMS → banner on Speedo and in the iPhone screen list.
- [ ] Get a call → call banner with the caller's name; **Decline** works; **Answer** answers on the iPhone (audio stays on the iPhone or car Bluetooth).
- [ ] Turn Bluetooth off and on, or walk away and back → link comes back (or tap the Realme again in iPhone Settings → Bluetooth).

If the Realme doesn't appear under Other Devices on the iPhone: install the free **nRF Connect** app on the iPhone, scan, connect to the Realme, then accept the pairing prompt. Tell Claude which step failed and send a screenshot of Speedo's **Log** (iPhone screen → Log).

### Destination from the iPhone
1. iPhone Safari: open the address shown on Speedo (e.g. `http://172.20.10.3:8765`). Share → **Add to Home Screen**.
2. Type a place ("Cubbon Park") or paste an Apple/Google Maps link → **Send**. Speedo starts turn-by-turn with voice straight away.
3. Open `http://<address>:8765/setup` on the iPhone for the one-time Shortcut, Siri ("take me home", "send to car") and car-automation steps.

## Test 3: Speedo's own navigation (v0.2)
- [ ] Home → **Where to?** → type a place (parked) → pick a result → turn card, blue route, ETA and voice.
- [ ] Above 10 km/h typing is locked; Home, Work, favourites and recents still work.
- [ ] Google Maps on the Realme: open a place → Share → **Speedo** → navigation starts.
- [ ] Take a wrong turn → "Rerouting" and a new route within ~15 s.
- [ ] Plug the Realme into the car's USB → Speedo comes to the front (allow "Display over other apps" in Settings first).

## Test 4: Looks, trips and the road (v0.3–v0.5)
- [ ] Settings → Style A/B/C and Day/Night/Auto recolour every screen and the map.
- [ ] After a drive and 3 minutes parked (or **New trip**), **Trips** shows it with the driver score and the route replayed; GPX/CSV share works.
- [ ] Speed-limit sign shows on mapped roads; a speed camera within 600 m ahead shows a yellow alert.
- [ ] Settings → **Share diagnostics report** produces a text file.

### Demo drive (try everything parked)
`adb shell am start -n com.speedo.car/.MainActivity --es demo drive` runs a simulated drive (marked DEMO DATA) through the real routing, guidance, car logic and trip scoring.

## Test 2: Car screen (Speedo's GPS logic today)
- [ ] Speed matches the car's speedometer within a few km/h.
- [ ] Braking hard shows red on the braking bar and counts in "Harsh braking".
- [ ] Park on level ground → **Level here**; pitch/roll then follow slopes and turns.
- [ ] Trip distance, moving time, average and top speed look right after a short drive.
- [ ] The dial, limit sign, altitude with the elevation profile, grade, acceleration/braking/cornering bars with peaks, pitch/roll and heading all move.
RPM, coolant and battery arrive with the ELM327 (v0.6) without changing the screen.

## Dash widgets
Dash → **Add** → pick a widget (e.g. Spotify, if installed on the Realme). Allow Speedo to add widgets when asked. **Edit** shows ✕ to remove.

## Make Speedo the home screen (optional)
Settings → **Use Speedo as the home screen** → choose Speedo. Also tap **Allow running in background** so realme UI doesn't stop the iPhone link.

## Real-device test script
Plug the Realme into a computer with adb (USB debugging on) and run `bash android/tools/realme-test.sh --interactive`. It checks permissions, GPS, the destination server, every screen, map links, sounds, the iPhone link and power-on wake, then writes a report, screenshots and a zip to upload. Add `--update` to install the latest APK first.

## Build
GitHub Actions (`.github/workflows/speedo-apk.yml`) runs `./gradlew :core:test :app:assembleDebug` and publishes the APK. A second job runs it on an Android 14 emulator sized like the Realme (`tools/emulator-tour.sh`), walks every screen and flow, and publishes screenshots as `speedo-screens.zip` on the `speedo-apk-screens` prerelease. `core` is plain Kotlin (ANCS/AMS parsing, destination parsing, GPS car logic) with JVM unit tests.

The APK is signed with a **test key committed in `app/speedo-test.keystore`**, so builds update in place. Swap it for a private key before any public release.

## Credits
Widget board adapted from [DiPlay](https://github.com/shihabal3amri/DiPlay) (GPL-3.0). Map © OpenStreetMap contributors, tiles by OpenFreeMap, rendered with MapLibre. Search by Photon (Komoot). Routing by OSRM (FOSSGIS). Speed limits and cameras from OpenStreetMap via Overpass. ANCS and AMS are Apple's published Bluetooth accessory services; Speedo does not use CarPlay or any Apple authentication.
