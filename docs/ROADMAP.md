# Speedo Car: version roadmap

Branch `speedo-apk`. Every version is a test APK at the same link:
https://github.com/Sambuddha-Debnath/Speedo/releases/download/speedo-apk-latest/speedo-car.apk

| Version | Name | Scope | Status |
| --- | --- | --- | --- |
| **v0.1** | iPhone link | Android project and GitHub build. iPhone Bluetooth link: calls with Answer/Decline, notifications, now playing and music controls (ANCS/AMS). Destination from the iPhone over the hotspot (Safari page, maps links). Car screen on Speedo's GPS/sensor logic (speed, braking/acceleration, cornering, grade, tilt, trip). Home, Car, Dash (with Android widgets), iPhone and Settings screens. | Done, 2 Dec 2026 |
| **v0.2** | As easy as CarPlay | Speedo's own turn-by-turn with voice on Home and Dash (OSRM routing, reroute, ETA). Search on the Realme (Photon), Home/Work/favourites and recent places. Google Maps on the Realme can share a place into Speedo. Zero-touch start: opens on power, rejoins the iPhone hotspot and Bluetooth by itself. iPhone side: one-tap "Send to Speedo" share shortcut, Siri "send to car", "take me home", and a car-connect automation, with honest iOS limits. Big, glanceable controls. | Building now |
| **v0.3** | Looks | The chosen UI option (A Cockpit Mono, B Soft Panels or C Instrument), day and night with automatic switching at sunset/sunrise, final layout of all screens at 914 × 411 dp, larger touch targets, animations. | Next |
| **v0.4** | Trips and places | Trip history saved on the phone (Room database), the driver score (engine v2 port, the PWA's 31 tests as the check), trip replay on the map, Places tab with one-tap save, GPX/CSV export and GitHub log upload with blurred coordinates, OSM speed limits and camera alerts. | Planned |
| **v0.5** | Road-ready | Offline map regions (PMTiles) and cached routes for dead zones, lane guidance, diagnostics report to share, heat and battery protection for the old phone, a week of daily drives without a crash. | Planned |
| **v0.6** | OBD | ELM327 data source replacing GPS where better: RPM, coolant, battery voltage, load, throttle, intake temperature, fuel trims, fault codes (read and clear when parked), OBD speed. Same Car and Dash screens. | **On hold** until the ELM327 is set up in the Tiago |
| **v1.0** | Release | Private signing key (replaces the test key), licence notices, README, release notes, stable build on the Releases page. | After v0.6 |

Out of scope in every version: showing the iPhone's real CarPlay screen (needs Apple's MFi authentication).
