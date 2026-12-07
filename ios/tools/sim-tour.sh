#!/usr/bin/env bash
# Boots an iPhone Simulator, installs Speedo and takes a screenshot of each screen, driven by
# launch arguments (see AppState.launch). Usage: sim-tour.sh <Speedo.app> <out dir>
set -euo pipefail
APP="$1"; OUT="$2"; BUNDLE=com.speedo.ios
mkdir -p "$OUT"

UDID=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
d = json.load(sys.stdin)["devices"]
best = None
for rt, devs in d.items():
    if "iOS" not in rt: continue
    for x in devs:
        if x["name"].startswith("iPhone") and "Pro" in x["name"] and "Max" not in x["name"]:
            best = (rt, x["udid"], x["name"])
print(best[1]); print(best[2] + " " + best[0], file=sys.stderr)')
echo "Simulator: $UDID"
xcrun simctl boot "$UDID" || true
xcrun simctl bootstatus "$UDID" -b
xcrun simctl status_bar "$UDID" override --time "09:41" --batteryState charged --batteryLevel 100 || true
xcrun simctl install "$UDID" "$APP"
xcrun simctl privacy "$UDID" grant location-always "$BUNDLE" || xcrun simctl privacy "$UDID" grant location "$BUNDLE" || true
# MG Road metro, Bengaluru: where the demo drive starts.
xcrun simctl location "$UDID" set 12.97560,77.60600 || true

shot() { # name wait args...
  local name="$1" wait="$2"; shift 2
  xcrun simctl terminate "$UDID" "$BUNDLE" >/dev/null 2>&1 || true
  sleep 1
  SIMCTL_CHILD_TZ=Asia/Kolkata xcrun simctl launch "$UDID" "$BUNDLE" "$@" >/dev/null
  sleep "$wait"
  xcrun simctl io "$UDID" screenshot --type=png "$OUT/$name.png" >/dev/null
  echo "shot $name"
}

shot 01-home-parked 15 -screen home -theme night
shot 02-home-demo-drive 40 -screen home -demo drive -theme night
shot 03-location-demo-drive 55 -screen location -demo drive -theme night
shot 04-home-demo-drive-day 40 -screen home -demo drive -theme day
shot 05-trips 12 -screen trips -demo trips -theme day
shot 06-places 10 -screen places -theme night
shot 07-search 14 -screen home -search "Lalbagh" -theme night
shot 08-settings-about 8 -screen settings -settings About -theme night

# The simulator captures in portrait; the app is landscape-only, so turn the pictures upright.
for f in "$OUT"/*.png; do
  w=$(sips -g pixelWidth "$f" | awk '/pixelWidth/{print $2}')
  h=$(sips -g pixelHeight "$f" | awk '/pixelHeight/{print $2}')
  if [ "$h" -gt "$w" ]; then sips -r 270 "$f" >/dev/null; fi
done
xcrun simctl spawn "$UDID" log show --last 10m --predicate 'process == "Speedo"' --style compact > "$OUT/speedo-log.txt" 2>/dev/null || true
ls -la "$OUT"
