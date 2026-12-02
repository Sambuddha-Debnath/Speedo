# Speedo APK: rebuild plan

Status: plan only, no code yet. Branch: `speedo-apk`. Written 2 Dec 2026.

## 1. What we are building

Speedo is rebuilt from scratch as a **native Android app (Kotlin + Jetpack Compose)**, modelled on how DiPlay is built. It runs on the old **Realme X2 Pro** mounted in the Tata Tiago, in landscape (about 914 × 411 dp), and acts as the car's head unit, the way Android Auto would.

It takes from the **iPhone** everything iOS allows over **Wi-Fi and Bluetooth**, with no dongle:

- internet through the iPhone's Personal Hotspot;
- incoming calls, caller name and notifications (Apple ANCS over Bluetooth LE);
- now playing plus play/pause/next/previous for Spotify or any app (Apple AMS over Bluetooth LE);
- destinations sent from the iPhone with a one-tap Shortcut.

It takes **engine data from an ELM327** Bluetooth OBD adapter, and **position from the Realme's own GPS**.

The current PWA on `speedo-ai-v10` is not extended. Its features are re-implemented natively (section 4), and its scoring rules and tests are the reference for the port.

**Out of scope:** showing the iPhone's real CarPlay screen. That needs Apple's MFi authentication, which only licensed hardware has. Speedo draws every screen itself. Accepted iOS limits: no screen mirroring, no Siri, call audio stays on the iPhone (or car Bluetooth), iPhone apps do not run on the Realme.

## 2. What we take from DiPlay

DiPlay (github.com/shihabal3amri/DiPlay, commit 476e311, 30 Nov 2026) is a Kotlin, multi-module Gradle project: `:mobile` (the app), `:common` and `:shared` (libraries), `samples/home` (a small launcher with widgets) and `samples/maphost`. About 1,800 files. Most of it is the CarPlay receiver, which Speedo does not need.

### Reused (adapt with GPL notices)

| DiPlay part | What it does there | What Speedo uses it for |
| --- | --- | --- |
| Gradle layout, `libs.versions.toml`, `.github/workflows/android.yml` | Multi-module build, unit tests, lint and APK build on every push | Same structure and CI, so the APK is built on GitHub (no laptop toolchain needed) |
| `samples/home/HomeActivity.kt` | An ordinary app that can be set as the Android home screen | Speedo becomes the Realme's launcher, so it opens on boot and the Home button returns to it |
| `samples/home/WidgetBoard.kt` | Hosts any installed Android widget (AppWidgetHost), saves order, edit mode | The "customisable" third of the Dash: Spotify's widget, weather, calendar, anything installed |
| `BootReceiver.kt`, `DiPlaySessionService.kt` | Start on boot; foreground service keeps the connection alive | Keeps the iPhone link, OBD and trip recording alive while the screen changes |
| `glance/CarPlayGlance.kt` | One snapshot object (next turn, distance, road, arrival, song) that every screen and widget reads | `SpeedoGlance`: one state object fed by GPS, OBD, navigation, AMS and ANCS |
| `hud/BydHudRouteState.kt`, `CarPlayGlance.Snapshot` | Turn-by-turn data model: maneuver type, driving side, distance, road, remaining time/distance, arrival, lanes | Data model of Speedo's own navigation engine |
| `ClusterTurnCardView.kt` | Turn banner: glyph chip on the left, distance and road on the right, Material Symbols icons | Design and drawing approach of the turn card on Home and Dash |
| `ClusterSpeedometerView.kt`, `ClusterMusicView.kt` | Custom-drawn speedometer and music card | Starting point for Speedo's speed gauge and now-playing card |
| `CarPlayNightMode.kt`, `DarkMode.kt`, `DiPlayPalette.kt` | Day/night: system, ambient light, day, night, schedule; semantic colour tokens | Day/night switching and the theme tokens for the chosen UI option |
| Diagnostics (`DiagnosticExportStore`, `DiagnosticRedactor`) | Save a redacted report to Downloads | Share a report when something fails in the car |
| `AGENTS.md` conventions | Settings grouped by driver goal; dp constants; translations | Same rules in Speedo's own `AGENTS.md` |

### Not used

`mfi/`, `iap2/`, `airplay/`, `transport/`, `network/` (CarPlay session and authentication), `media/` codecs, `hud/` BYD-specific outputs, ADB tools, `automotive`, `maphost`. Also **not** `DiPlayActivity.kt`: it adapts DiAuto and is AGPL-3.0-only, so copying it would change Speedo's licence.

### Licence

Speedo APK is **GPL-3.0-or-later**. Every adapted file keeps DiPlay's / xcertplay's copyright line plus a "modified for Speedo" note, and `THIRD_PARTY_NOTICES.md` lists them.

## 3. The three screens

A slim rail on the left switches screens (Home, Car, Dash) and opens Trips, Places and Settings. Swipe also works.

| Screen | Content |
| --- | --- |
| **1. Home** | Full-screen map, turn card top-left, lane hints, ETA strip, speed and speed limit bottom-left, now-playing pill bottom-right, call banner on top when the iPhone rings |
| **2. Car** | Live OBD: speed, RPM, coolant, battery voltage, load, throttle, intake temp, fuel trims; pitch/roll car diagrams; trip stats; fault codes with clear-code button (parked only) |
| **3. Dash** | Thirds: map with turn-by-turn / 4 key OBD values / widget column (Spotify, weather, Speedo tiles, any Android widget) |

The visual style is the UI option still to be chosen (A Cockpit Mono, B Soft Panels, C Instrument), each with day and night.

## 4. Speedo features carried over

| From the PWA | Native version |
| --- | --- |
| Speedometer, max/avg, altimeter | GPS speed (LocationManager, 1 Hz), OBD speed when connected, altitude graph |
| Trip recording and logs (IndexedDB) | Room database; auto start/stop on movement; GPX/CSV export |
| Driver scoring engine v2 (braking, acceleration, cornering per 100 km, speed, consistency) | Ported 1:1 in Kotlin; the 31 JS tests become JUnit tests with the same inputs and expected scores |
| Tilt (pitch/roll with GPS reference) | Rotation-vector sensor + the same GPS-reference rules from `gps-reference.js` |
| Places (one-tap save, grouped by day) | Room table; send to navigation |
| Speed limits and camera alerts (Overpass) | Cached per road segment, shown on Home |
| GitHub log upload with blurred coordinates | Kept as an option in Trips & Data |

## 5. Technical design

### 5.1 Modules

| Module | Responsibility |
| --- | --- |
| `:app` | Activity, launcher intent, screen rail, settings, dependency wiring |
| `:core` | `SpeedoGlance`, units, preferences, theme tokens, logging, diagnostics |
| `:location` | GPS, sensors, tilt |
| `:trips` | Room database, recorder, scoring engine, places, export |
| `:obd` | ELM327 link, PID decoding, poll scheduler, fault codes, simulator |
| `:iphone` | BLE: ANCS and AMS clients, pairing; local destination server |
| `:nav` | Map, search, routing, route progress, voice, speed limits |
| `:widgets` | Widget board (from DiPlay) and Speedo's own tiles |

### 5.2 Data flow

Every source writes into one `StateFlow<SpeedoGlance>` in `:core`. Screens and widgets only read it.

```
GPS ─┐
OBD ─┤
Nav ─┼─► SpeedoGlance (StateFlow) ─► Home / Car / Dash / tiles
AMS ─┤
ANCS ┘
```

```kotlin
data class SpeedoGlance(
    val speedKmh: Float?, val speedSource: Source,          // GPS or OBD
    val obd: Map<Pid, ObdValue>, val obdLink: LinkState,
    val route: RouteProgress?,                               // maneuver, distance, road, ETA, lanes
    val nowPlaying: NowPlaying?, val call: IncomingCall?,    // from AMS / ANCS
    val iphoneLink: LinkState, val night: Boolean,
)
data class ObdValue(val value: Double, val unit: String, val atMillis: Long)
data class Destination(val lat: Double, val lon: Double, val name: String?)
```

### 5.3 iPhone link (no dongle)

1. **Wi-Fi.** The Realme joins the iPhone's Personal Hotspot and gets internet for maps, search, routing and weather.
2. **Bluetooth LE, one-time pairing.** Speedo advertises as a BLE peripheral that solicits ANCS. The driver pairs it once in iPhone Settings → Bluetooth and allows "Share System Notifications". Speedo then works as a GATT client to the iPhone:
   - **ANCS**: incoming call (caller name), missed calls, messages, other notifications. Speedo can answer or decline the call through ANCS actions; the call audio stays on the iPhone or car Bluetooth.
   - **AMS**: title, artist, album, duration, position, play/pause/next/previous, volume. Works for Spotify without the Spotify API.
   - The link reconnects automatically when the iPhone comes back in range.
3. **Destinations.** Speedo runs a small HTTP server on the hotspot network (port 8765). An iOS Shortcut, "Send to Speedo", posts `{lat, lon, name}`, and accepts an Apple Maps or Google Maps link from the share sheet. Settings shows the Realme's address and a QR code to set the Shortcut up.
4. **Optional:** Spotify Web API (PKCE, own developer app) only for large album art.

### 5.4 OBD (ELM327)

- Classic Bluetooth serial (SPP UUID `00001101-…`); BLE adapters (e.g. Vgate iCar Pro) supported in a later step.
- Start-up: `ATZ`, `ATE0`, `ATL0`, `ATS0`, `ATH0`, `ATSP0`, then read supported PIDs (`0100`, `0120`, `0140`).
- Poll scheduler: fast group about 5 Hz (speed `010D`, RPM `010C`, throttle `0111`); slow group 1 Hz (coolant `0105`, load `0104`, intake `010F`, voltage `0142`, fuel trims `0106`/`0107`); fault codes `03`/`07` on demand.
- Handles clone quirks: `SEARCHING...`, `NO DATA`, `STOPPED`, timeouts, reconnect.
- A simulator replays recorded sessions so the Car screen can be built without the car.

### 5.5 Map and navigation

- Map: **MapLibre Native Android** (BSD) with **OpenFreeMap** vector tiles (free, no key, allows apps). Night style for the night theme. Offline regions later with PMTiles.
- Search: **Photon** (type-ahead), Nominatim only for one-shot lookups.
- Routing: **OSRM** (FOSSGIS, car profile, steps and lanes); fallback Valhalla (FOSSGIS).
- Route progress (own code, using DiPlay's maneuver model): snap to route, distance to next maneuver, ETA, off-route detection, reroute after 3 bad fixes.
- Voice: Android TextToSpeech in English (Hindi optional), ducking music.
- Speed limit from OSM `maxspeed` along the route; camera alerts from Overpass.

### 5.6 Always-on head unit behaviour

- Speedo is set as the home app; starts on boot; foreground service.
- Keep screen on while moving; dims at night.
- Asks once to be excluded from realme battery optimisation.
- Touch targets at least 64 dp; no typing while the car moves (search uses voice or the iPhone Shortcut).

### 5.7 Build and install

- Same toolchain as DiPlay: Android Gradle Plugin 9.x, Kotlin 2.2, Compose BOM, JDK 25; `minSdk 29`, `targetSdk` current.
- GitHub Actions `apk.yml` on every push to `speedo-apk`: unit tests, lint, debug APK uploaded as an artifact.
- Tag `v*`: signed release APK attached to a GitHub Release. The signing key lives in repository secrets.
- Install: on the Realme, open the Release page, download the APK, allow "install unknown apps", install. Updates install over the top.

## 6. Build phases

| Phase | Delivers | Done when |
| --- | --- | --- |
| 0. Hardware check | Test APK with three buttons: pair iPhone (ANCS/AMS), read RPM from ELM327, show the map over the hotspot | All three work in the car; Realme Android version and screen size confirmed |
| 1. Skeleton | Modules, CI, launcher, rail, three empty screens, theme tokens, `SpeedoGlance` | APK from GitHub installs and boots into Speedo |
| 2. Speedometer and trips | GPS speed, trip recording, scoring engine port, tilt, Places | Ported JUnit tests pass; a real trip records and scores |
| 3. Car screen | OBD link, PIDs, gauges, fault codes, simulator | Live values in the car for 30 minutes without dropping |
| 4. Navigation | Map, search, routing, turn card, voice, reroute, speed limits | A known route driven with correct turns and reroute |
| 5. iPhone link | ANCS calls and notifications, AMS now playing, destination Shortcut | Call banner, Spotify controls and a sent destination all work in the car |
| 6. Dash | Thirds layout, widget board, Speedo tiles | Spotify widget and Speedo tiles placed and kept after reboot |
| 7. Polish | Chosen UI option, day/night, diagnostics export, battery and heat handling | One week of daily drives without a crash |
| 8. Release | v1.0 signed APK, README, notices | Installed from the Release page |

## 7. Testing

- JVM unit tests: scoring engine (port of the 31 PWA tests), PID decoding, ANCS/AMS parsing, route progress, Shortcut payloads.
- Robolectric UI tests for screen layout at 914 × 411 dp, day and night, large font.
- Replays: GPX tracks for navigation, recorded ELM327 sessions for OBD.
- In-car checklist per phase, with a diagnostics report attached to any failure.

## 8. Risks

| Risk | Mitigation |
| --- | --- |
| ANCS/AMS from an Android phone depends on the Realme's BLE peripheral support | Phase 0 proves it first; if it fails, calls and music come only through widgets/notifications on the Realme |
| realme UI kills background services | Home app + foreground service + battery exemption |
| Free routing/tile servers rate-limit or go down | Cache tiles normally, fallback router, clear "offline" state |
| Cheap ELM327 clones misbehave | Tolerant parser, slower polling, recommend a known-good adapter |
| Old phone on the dashboard overheats or the battery swells | Charge limit / bypass if supported, heat warning, shade mount |
| Driver distraction | Large targets, no typing while moving, voice prompts |

## 9. Open questions

- [ ] UI option: A, B or C (user will decide later)
- [ ] Realme's current Android version (expected Android 11, realme UI 2.0)
- [ ] ELM327 model: Classic Bluetooth or BLE
- [ ] Tiago model year and fuel type (decides which PIDs exist)
- [ ] Does the car stereo have Bluetooth for call audio?
- [ ] Release signing: create a key now or use debug builds until v1.0
