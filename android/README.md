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
2. Type a place ("Cubbon Park") or paste an Apple/Google Maps link → **Send**.
3. Speedo **Home** shows the pin and a Destination card. **Navigate** opens Google Maps turn-by-turn for now.

Optional Shortcut (share sheet from Apple Maps / Google Maps):
1. Shortcuts app → New Shortcut → "Show in Share Sheet", accepts URLs and Text.
2. Add **Get Contents of URL**: `http://<Speedo address>:8765/go?format=text&q=` + **Shortcut Input**.
3. Add **Show Result**. Name it "Send to Speedo".

## Test 2: Car screen (GPS logic today)
- [ ] Speed matches the car's speedometer within a few km/h.
- [ ] Braking hard shows red on the braking bar and counts in "Harsh braking".
- [ ] Park on level ground → **Level here**; pitch/roll then follow slopes and turns.
- [ ] Trip distance, moving time, average and top speed look right after a short drive.
RPM, coolant and battery say "OBD later": the ELM327 source will fill them without changing the screen.

## Dash widgets
Dash → **Add** → pick a widget (e.g. Spotify, if installed on the Realme). Allow Speedo to add widgets when asked. **Edit** shows ✕ to remove.

## Make Speedo the home screen (optional)
Settings → **Use Speedo as the home screen** → choose Speedo. Also tap **Allow running in background** so realme UI doesn't stop the iPhone link.

## Build
GitHub Actions (`.github/workflows/speedo-apk.yml`) runs `./gradlew :core:test :app:assembleDebug` and publishes the APK. `core` is plain Kotlin (ANCS/AMS parsing, destination parsing, GPS car logic) with JVM unit tests.

The APK is signed with a **test key committed in `app/speedo-test.keystore`**, so builds update in place. Swap it for a private key before any public release.

## Credits
Widget board adapted from [DiPlay](https://github.com/shihabal3amri/DiPlay) (GPL-3.0). Map © OpenStreetMap contributors, tiles by OpenFreeMap, rendered with MapLibre. Search by Photon (Komoot). ANCS and AMS are Apple's published Bluetooth accessory services; Speedo does not use CarPlay or any Apple authentication.
