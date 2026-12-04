#!/usr/bin/env bash
# Installs Speedo on the CI emulator, drives every screen and flow, and saves screenshots to shots/.
# Runs inside reactivecircus/android-emulator-runner on GitHub Actions.
set -u
APK="${1:-speedo-car.apk}"
OUT="${2:-shots}"
PKG=com.speedo.car
ACT=$PKG/.MainActivity
mkdir -p "$OUT"
REPORT="$OUT/tour-report.txt"
: > "$REPORT"

log() { echo "== $*" | tee -a "$REPORT"; }
shot() { sleep "${2:-3}"; adb exec-out screencap -p > "$OUT/$1.png"; log "screenshot $1"; }
open() { adb shell am start -n "$ACT" "$@" >/dev/null; }
check() { # name, command...; records pass/fail
  local name="$1"; shift
  if "$@" >>"$REPORT" 2>&1; then log "PASS $name"; else log "FAIL $name"; fi
}

log "Device: $(adb shell getprop ro.product.model) API $(adb shell getprop ro.build.version.sdk)"
# Realme X2 Pro: 1080x2400 at 420 dpi = 914 x 411 dp in landscape.
adb shell wm density 420
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
adb shell settings put global window_animation_scale 0.5

check "install" adb install -r -g "$APK"
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell dumpsys deviceidle whitelist +$PKG >/dev/null
adb emu geo fix 77.6060 12.9756 905
sleep 2

log "First start (night, style C)"
open --es style C --es night night --es screen home
shot 01-home-night 20

log "Home layouts"
open --es screen home --es home menu
shot 01b-home-menu-open 4
open --es home nomenu,edit
shot 01c-home-edit 4
open --es home done,tiles2,circle,top --es night day
shot 01d-home-2tiles-circle-ribbontop-day 8
open --es home tiles4,square,bottom,full --es night night
shot 01e-home-full-map 6
open --es home dash
open --es split essentials --es screen home
shot 09c-drive-home-essentials 4
open --es split third
open --es split half --es screen home
shot 01f-home-split-half 5
open --es split third

open --es screen location
shot 02-location-parked 5
open --es screen iphone
shot 03-iphone-link 4
open --es screen settings
shot 04-settings 4

log "Where to? search (Photon)"
open --es screen home --es search "Cubbon Park"
shot 05-search-results 10
open --es screen home

log "Destination from the iPhone over the hotspot (HTTP on port 8765)"
adb forward tcp:8765 tcp:8765
check "server status" curl -sf --max-time 10 http://127.0.0.1:8765/status
check "setup page" bash -c "curl -sf --max-time 10 http://127.0.0.1:8765/setup | grep -q 'Send to Speedo'"
check "iPhone search lists nearby matches" bash -c "curl -s --max-time 40 'http://127.0.0.1:8765/find?q=MG%20Road' | tee '$OUT/iphone-find-page.html' | grep -q 'km away'"
check "send a place by name" bash -c "curl -s --max-time 40 'http://127.0.0.1:8765/go?format=text&q=Cubbon%20Park%20Bengaluru' | tee -a '$REPORT' | grep -qi 'cubbon'"
shot 06-home-route-from-iphone 12
adb exec-out screencap -p > /dev/null
curl -s --max-time 10 "http://127.0.0.1:8765/" > "$OUT/iphone-safari-page.html"

log "Google Maps on the Realme: Share -> Speedo"
adb shell am start -a android.intent.action.SEND -t text/plain \
  --es android.intent.extra.TEXT "'Lalbagh Botanical Garden https://maps.google.com/?q=12.9507,77.5848'" -n "$ACT" >/dev/null
shot 07-home-route-from-google-maps-share 12
adb shell am start -a android.intent.action.VIEW -d "geo:12.9716,77.5946?q=12.9716,77.5946(Vidhana%20Soudha)" -n "$ACT" >/dev/null
shot 08-home-route-from-geo-link 12

log "Demo drive: simulated GPS through the real routing, guidance, car logic and trip scoring"
open --es demo drive --ei fast 3 --es screen home
shot 09-drive-home-turn-by-turn 25
open --es screen obd
shot 10-drive-obd 6
open --es screen location
shot 11-drive-location 6
open --es weather rain --es screen location
shot 11d-drive-location-rain 6
open --es weather clear
open --es loc map --es screen location
shot 11b-drive-location-map-scene 6
open --es loc plain --es night day
shot 11c-drive-location-plain-day 6
open --es loc terrain --es night night
open --es home full --es screen home
shot 09b-drive-full-map 4
open --es home dash
open --es show message --es screen home
shot 12-iphone-message-banner 1
open --es show call
shot 13-iphone-incoming-call 2
open --es show clear

log "Styles A/B/C, day and night"
open --es style A --es night day --es screen home
shot 14-style-A-day-home 8
open --es style A --es night night --es screen location
shot 15-style-A-night-location 4
open --es style B --es night day --es screen obd
shot 16-style-B-day-obd 8
open --es style B --es night night --es screen home
shot 17-style-B-night-home 8
open --es style C --es night day --es screen location
shot 18-style-C-day-location 4
open --es style C --es night auto --es screen home

log "Waiting for the demo drive to arrive and the trip to be scored"
for i in $(seq 1 40); do
  if adb logcat -d -s Speedo | grep -q "Trip saved"; then break; fi
  sleep 5
done
adb logcat -d -s Speedo | grep -E "Trip saved|Route:|arrived|Speed camera|Rerouting" | tee -a "$REPORT"
open --es demo trips
sleep 6
open --es screen trips --es trips list
shot 19-trips-week 10
open --es trips all
shot 19b-trips-all 4
open --es trips open
shot 19c-trip-detail 6
open --es trips list --es night day
shot 19d-trips-day 6
open --es night night
open --es screen places
shot 20-places 6
open --es screen iphone --es show message
shot 20b-iphone-this-drive 4
open --es show lowbattery --es screen iphone
shot 20c-phone-low-battery 2
open --es show notice --es screen trips
shot 20d-connection-notice 2
open --es show clear
open --es show clear
for sec in display alerts voice startup home location trips places iphone obd about; do
  open --es screen settings --es settings $sec
  shot 22-settings-$sec 3
done
open --es screen settings --es settings display --es night day
shot 22-settings-display-day 5
open --es night night --es screen home
open --es show hot --es screen location
shot 21-heat-warning 4

log "Self-test (Settings → About)"
open --es selftest run
shot 23-self-test-prompt 35
open --es selftest auto
shot 23b-self-test-done 50
open --es screen settings --es settings about
shot 23c-self-test-done-scrolled 2
adb logcat -d -s Speedo | grep -E "Self-test" | tee -a "$REPORT"

log "Crash check"
if adb logcat -d -b crash | grep -q "$PKG"; then log "FAIL no crashes"; adb logcat -d -b crash >> "$REPORT"; else log "PASS no crashes"; fi
adb logcat -d -s Speedo > "$OUT/speedo-log.txt"
adb shell run-as $PKG cat files/last-crash.txt >> "$REPORT" 2>/dev/null || true
log "Done"
