#!/usr/bin/env bash
# Real-device test for Speedo Car on the Realme X2 Pro, driven over USB with adb.
#
# Needs: adb (Android platform-tools) and curl on the computer, the Realme plugged in by USB
# with Developer options → USB debugging on (tap "Allow" on the phone the first time).
#
#   bash realme-test.sh                 automatic checks + screenshots of every screen (~4 min)
#   bash realme-test.sh --update        first installs the latest APK from GitHub
#   bash realme-test.sh --interactive   also walks you through the iPhone, sound and power-on checks
#   bash realme-test.sh --demo          also runs a simulated drive (saves one trip marked DEMO)
#
# Results go to ./speedo-realme-test-<time>/ : report.txt, screenshots, Speedo's log, and a zip of it all.
# It never changes your style, day/night or saved places. A route it starts is ended again.
set -u
PKG=com.speedo.car
ACT=$PKG/.MainActivity
APK_URL=https://github.com/Sambuddha-Debnath/Speedo/releases/download/speedo-apk-latest/speedo-car.apk
UPDATE=0; INTERACTIVE=0; DEMO=0
for a in "$@"; do
  case "$a" in
    --update) UPDATE=1 ;;
    --interactive) INTERACTIVE=1 ;;
    --demo) DEMO=1 ;;
    *) echo "Unknown option $a"; exit 2 ;;
  esac
done

OUT="speedo-realme-test-$(date +%Y%m%d-%H%M)"
mkdir -p "$OUT"
REPORT="$OUT/report.txt"
PASS=0; FAIL=0; WARN=0

log()  { echo "$*" | tee -a "$REPORT"; }
pass() { PASS=$((PASS+1)); log "  PASS  $*"; }
fail() { FAIL=$((FAIL+1)); log "  FAIL  $*"; }
warn() { WARN=$((WARN+1)); log "  WARN  $*"; }
section() { log ""; log "== $*"; }
sh_() { adb shell "$@" 2>/dev/null | tr -d '\r'; }
open() { adb shell am start -n "$ACT" "$@" >/dev/null 2>&1; }
shot() { sleep "${2:-3}"; adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null && log "        screenshot $1.png"; }
status() { curl -s --max-time 5 http://127.0.0.1:8765/status; }
field() { # crude JSON read: field <json> <name>
  echo "$1" | sed -n "s/.*\"$2\":\(\"[^\"]*\"\|[^,}]*\).*/\1/p" | tr -d '"'
}
ask() { # ask "question" → PASS/FAIL from the person
  [ "$INTERACTIVE" = 1 ] || return 0
  local ans; read -r -p "  >> $1 [y/n] " ans
  case "$ans" in y|Y|yes) pass "$1" ;; *) fail "$1" ;; esac
}
pause() { [ "$INTERACTIVE" = 1 ] && read -r -p "  >> $1 Press Enter when done. " _; }

# ---------------------------------------------------------------- 0. Connection
command -v adb >/dev/null || { echo "adb not found. Install Android platform-tools first."; exit 1; }
command -v curl >/dev/null || { echo "curl not found."; exit 1; }
adb start-server >/dev/null 2>&1
STATE=$(adb get-state 2>/dev/null)
if [ "$STATE" != "device" ]; then
  echo "No phone found. On the Realme: Settings → About → tap Version/Build number 7 times,"
  echo "then Settings → Additional settings → Developer options → USB debugging ON."
  echo "Plug it in and tap Allow on the phone, then run this again."
  adb devices
  exit 1
fi

section "Phone"
log "  Model:   $(sh_ getprop ro.product.model) ($(sh_ getprop ro.product.device)), Android $(sh_ getprop ro.build.version.release), $(sh_ getprop ro.build.display.id)"
log "  Screen:  $(sh_ wm size | tail -1), $(sh_ wm density | tail -1)"
log "  Battery: $(sh_ dumpsys battery | grep -E ' level:| temperature:| AC powered:| USB powered:' | xargs)"

if [ "$UPDATE" = 1 ]; then
  section "Install the latest APK"
  if curl -sfL --max-time 300 -o "$OUT/speedo-car.apk" "$APK_URL" && adb install -r "$OUT/speedo-car.apk" >>"$REPORT" 2>&1; then
    pass "installed latest build"; rm -f "$OUT/speedo-car.apk"
  else fail "download or install of the latest APK"; fi
fi

VER=$(sh_ dumpsys package $PKG | grep -m1 versionName | sed 's/.*versionName=//')
[ -n "$VER" ] && pass "Speedo installed (version $VER)" || { fail "Speedo is not installed"; exit 1; }

# ---------------------------------------------------------------- 1. Permissions and phone settings
section "1. Permissions and phone settings"
PERMS=$(sh_ dumpsys package $PKG)
for p in ACCESS_FINE_LOCATION BLUETOOTH_CONNECT BLUETOOTH_ADVERTISE POST_NOTIFICATIONS; do
  echo "$PERMS" | grep -q "android.permission.$p: granted=true" && pass "permission $p" || fail "permission $p not granted (open Speedo and tap Allow)"
done
sh_ appops get $PKG SYSTEM_ALERT_WINDOW | grep -q allow && pass "Display over other apps" || fail "Display over other apps is off (needed to jump to the front on power)"
sh_ dumpsys deviceidle whitelist | grep -q $PKG && pass "battery optimisation off for Speedo" || fail "battery optimisation is still on (Settings → Startup → Allow running in background)"
[ "$(sh_ settings get global bluetooth_on)" = 1 ] && pass "Bluetooth on" || fail "Bluetooth is off"
[ "$(sh_ settings get secure location_mode)" = 3 ] && pass "Location on, high accuracy" || warn "Location mode is $(sh_ settings get secure location_mode) (3 = high accuracy)"
[ "$(sh_ settings get global stay_on_while_plugged_in)" != 0 ] && log "        stay awake while plugged in: on" || true

# ---------------------------------------------------------------- 2. Launch, GPS, network
section "2. Launch, GPS fix, network"
adb logcat -c 2>/dev/null
adb logcat -b crash -c 2>/dev/null
open --es screen home
sleep 4
PID=$(sh_ pidof $PKG)
[ -n "$PID" ] && pass "Speedo running (pid $PID)" || fail "Speedo did not start"
adb forward tcp:8765 tcp:8765 >/dev/null
S=""; for i in $(seq 1 10); do S=$(status); [ -n "$S" ] && break; sleep 1; done
[ -n "$S" ] && pass "destination server answers on port 8765" || fail "destination server not answering on port 8765"

T0=$(date +%s); GOT=""
for i in $(seq 1 45); do
  S=$(status); G=$(echo "$S" | grep -o '"gps":{[^}]*}')
  [ -n "$G" ] && { GOT=1; break; }; sleep 2
done
if [ -n "$GOT" ]; then
  pass "GPS fix after $(( $(date +%s) - T0 ))s: lat $(field "$G" lat), lon $(field "$G" lon), accuracy $(field "$G" accuracyM) m, speed $(field "$G" speedKmh) km/h"
  ACC=$(field "$G" accuracyM | cut -d. -f1)
  [ -n "$ACC" ] && [ "$ACC" -gt 50 ] 2>/dev/null && warn "GPS accuracy is poor (${ACC} m). Try near a window or outside."
else
  fail "no GPS fix within 90 s (go outside or near a window and run again)"
fi
log "        road: $(field "$S" roadName)   speed limit: $(field "$S" speedLimitKmh)"
log "        Wi-Fi: $(field "$S" wifi)  internet: $(field "$S" internet)  iPhone hotspot: $(field "$S" iphoneHotspot)  address: $(field "$S" address)"
[ "$(field "$S" internet)" = true ] && pass "internet reachable" || warn "no internet (search and routing will fail; turn on the iPhone hotspot or Wi-Fi)"
shot 01-home 4

# ---------------------------------------------------------------- 3. Every screen
section "3. Every screen (screenshots)"
for s in location obd trips places iphone settings; do
  open --es screen $s; shot "02-$s" 4
done
open --es screen home --es home menu;     shot 03-home-menu 3
open --es home nomenu,full;               shot 03-home-full-map 4
open --es home dash
for sec in display alerts voice startup home location trips places iphone obd about; do
  open --es screen settings --es settings $sec; shot "04-settings-$sec" 2
done
open --es screen home

# ---------------------------------------------------------------- 4. Navigation intake
section "4. Search, iPhone send, Google Maps share, geo link"
if [ "$(field "$S" internet)" = true ]; then
  open --es screen home --es search "Cubbon Park"; shot 05-search-results 10
  open --es screen home
  R=$(curl -s --max-time 40 'http://127.0.0.1:8765/go?format=text&q=Cubbon%20Park%20Bengaluru')
  echo "$R" | grep -qi cubbon && pass "iPhone-style send by name: $R" || fail "iPhone-style send by name: $R"
  sleep 8
  if [ "$(field "$(status)" navigating)" = true ]; then pass "route started from the iPhone send"
  elif adb logcat -d -s Speedo | grep -q "waiting for Go"; then pass "iPhone send is waiting for Go on screen (Places → Ask first)"
  else fail "no route after the iPhone send"; fi
  shot 06-route-from-iphone 2
  open --es route end; sleep 2
  [ "$(field "$(status)" navigating)" = false ] && pass "route ends" || fail "route did not end"

  adb shell am start -a android.intent.action.SEND -t text/plain \
    --es android.intent.extra.TEXT "'Lalbagh Botanical Garden https://maps.google.com/?q=12.9507,77.5848'" -n "$ACT" >/dev/null
  sleep 10; S=$(status)
  echo "$S" | grep -o '"destination":{[^}]*}' | grep -q '"lat":12.95' && pass "Google Maps share lands at Lalbagh (12.9507, 77.5848)" || fail "Google Maps share landed wrong: $(echo "$S" | grep -o '"destination":{[^}]*}')"
  shot 07-route-from-google-maps-share 1
  open --es route end; sleep 1

  adb shell am start -a android.intent.action.VIEW -d "geo:12.9716,77.5946?q=12.9716,77.5946(Vidhana%20Soudha)" -n "$ACT" >/dev/null
  sleep 10; S=$(status)
  echo "$S" | grep -o '"destination":{[^}]*}' | grep -q '"lat":12.97' && pass "geo link lands at Vidhana Soudha (12.9716, 77.5946)" || fail "geo link landed wrong: $(echo "$S" | grep -o '"destination":{[^}]*}')"
  shot 08-route-from-geo-link 1
  open --es route end
  adb logcat -d -s Speedo | grep -E "Route:|Routing failed|Destination|Ignored" | sed 's/^/        /' | tee -a "$REPORT"
else
  warn "skipped: no internet"
fi

# ---------------------------------------------------------------- 5. Banners
section "5. Call and message banners (sample data)"
open --es screen home --es show message; shot 09-message-banner 1
open --es show call;                      shot 10-call-banner 2
open --es show clear

# ---------------------------------------------------------------- 6. Sounds (interactive)
if [ "$INTERACTIVE" = 1 ]; then
  section "6. Sounds (listen to the Realme)"
  log "        media volume: $(sh_ cmd media_session volume --stream 3 --get 2>/dev/null | grep -o 'volume is [0-9]*')"
  open --es sound chime; ask "Heard the speed chime, loud enough for the car?"
  open --es sound voice; sleep 4; ask "Heard the voice say 'In 200 metres, turn left. Speed camera ahead.' clearly?"
fi

# ---------------------------------------------------------------- 7. iPhone link (interactive)
S=$(status)
section "7. iPhone link"
log "        link: $(field "$S" iphoneLink)  iPhone: $(field "$S" iphoneName)  notifications: $(field "$S" notificationsShared)  music: $(field "$S" musicShared)  battery: $(field "$S" iphoneBattery)%"
if [ "$(field "$S" iphoneLink)" = CONNECTED ]; then
  pass "iPhone linked over Bluetooth"
  [ "$(field "$S" iphoneBattery)" != null ] && pass "iPhone battery reads $(field "$S" iphoneBattery)%" || fail "iPhone battery % not read"
else
  warn "iPhone not linked (state $(field "$S" iphoneLink))"
fi
if [ "$INTERACTIVE" = 1 ]; then
  if [ "$(field "$S" iphoneLink)" != CONNECTED ]; then
    open --es screen iphone
    pause "Pair now: iPhone → Settings → Bluetooth → tap the Realme under Other Devices → Pair on both → Allow notifications."
    sleep 3; S=$(status)
    [ "$(field "$S" iphoneLink)" = CONNECTED ] && pass "iPhone linked after pairing" || fail "iPhone still not linked ($(field "$S" iphoneLink))"
    [ "$(field "$S" iphoneBattery)" != null ] && pass "iPhone battery reads $(field "$S" iphoneBattery)%" || fail "iPhone battery % not read"
  fi
  open --es screen home
  pause "Play a song in Spotify on the iPhone."
  sleep 3; NP=$(field "$(status)" nowPlaying)
  [ -n "$NP" ] && [ "$NP" != null ] && pass "now playing: $NP" || fail "no song shown"
  shot 11-now-playing 1
  ask "Do Previous / Pause / Next on Speedo's music ribbon control the iPhone?"
  pause "Send yourself a WhatsApp or SMS on the iPhone."
  shot 12-real-message 3
  ask "Did the message banner show on Speedo?"
  pause "Call the iPhone from another phone and leave it ringing."
  shot 13-real-call 2
  ask "Did the call banner show the caller's name, and does Decline work?"
  pause "Turn the iPhone's Bluetooth off, wait 10 s, turn it on again."
  for i in $(seq 1 30); do [ "$(field "$(status)" iphoneLink)" = CONNECTED ] && break; sleep 2; done
  [ "$(field "$(status)" iphoneLink)" = CONNECTED ] && pass "link came back by itself" || fail "link did not come back within 60 s"
  pause "Turn on the iPhone's Personal Hotspot and join it from the Realme's Wi-Fi."
  sleep 5; S=$(status)
  [ "$(field "$S" iphoneHotspot)" = true ] && pass "on the iPhone hotspot at $(field "$S" address)" || fail "Realme is not on the iPhone hotspot"
  log "        Now on the iPhone open http://$(field "$S" address):8765 in Safari and send a place."
  pause "Send 'Cubbon Park' from the iPhone page."
  sleep 8; S=$(status)
  [ "$(field "$S" navigating)" = true ] && pass "route from the iPhone page: $(echo "$S" | grep -o '"destination":{[^}]*}')" || fail "no route from the iPhone page"
  shot 14-real-iphone-send 1
  ask "Is the destination the right place on the map?"
  open --es route end

  section "8. Comes to the front on power"
  adb shell input keyevent KEYCODE_HOME; sleep 2
  pause "Unplug the USB cable, wait 5 s, plug it back in."
  adb wait-for-device; sleep 6
  sh_ dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity" | grep -q $PKG \
    && pass "Speedo came to the front on power" || fail "Speedo did not come to the front on power"
  adb forward tcp:8765 tcp:8765 >/dev/null
fi

# ---------------------------------------------------------------- 9. Demo drive (optional)
if [ "$DEMO" = 1 ]; then
  section "9. Demo drive (simulated GPS, saves one DEMO trip)"
  open --es demo drive --ei fast 3 --es screen home; shot 15-demo-turn-by-turn 25
  open --es screen location; shot 16-demo-location 5
  open --es screen obd;      shot 17-demo-obd 5
  open --es screen home
  for i in $(seq 1 40); do adb logcat -d -s Speedo | grep -q "Trip saved" && break; sleep 5; done
  adb logcat -d -s Speedo | grep -q "Trip saved" && pass "demo drive arrived and trip saved" || fail "demo trip not saved"
  open --es demo stop
fi

# ---------------------------------------------------------------- 10. Health
section "10. Crashes and slow frames"
if adb logcat -d -b crash | grep -q $PKG; then fail "Speedo crashed"; adb logcat -d -b crash >> "$REPORT"; else pass "no crashes"; fi
adb logcat -d | grep -E "ANR in $PKG" >/dev/null && fail "Speedo froze (ANR)" || pass "no freezes"
sh_ dumpsys gfxinfo $PKG | grep -E "Total frames|Janky frames" | sed 's/^/        /' | tee -a "$REPORT"
log "        memory: $(sh_ dumpsys meminfo $PKG | grep -m1 'TOTAL PSS' | xargs)"
adb logcat -d -s Speedo > "$OUT/speedo-log.txt"
adb shell run-as $PKG cat files/last-crash.txt > "$OUT/last-crash.txt" 2>/dev/null || rm -f "$OUT/last-crash.txt"
open --es screen home

section "Result: $PASS passed, $FAIL failed, $WARN warnings"
if command -v zip >/dev/null; then zip -qr "$OUT.zip" "$OUT" && log "Upload $OUT.zip to the Speedo project."
else log "Upload the folder $OUT (report.txt and the screenshots) to the Speedo project."; fi
