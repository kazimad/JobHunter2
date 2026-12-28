#!/usr/bin/env bash
# Puts the iOS app for the real server on a simulator of its own, "JobHunter", and opens it. Run it again after a change of the code: the data stay.
# The tests erase the app on the simulator that they use, so never run them on this one.
set -euo pipefail
cd "$(dirname "$0")/.."

NAME="JobHunter"
APP_ID="com.jobhunter2.app"
SETTINGS="iosApp/Config/Local.xcconfig"
BUILD="build/ios"

if ! grep -q '^RELEASE_SERVER_URL *= *https:' "$SETTINGS" 2>/dev/null; then
    echo "$SETTINGS has no address of the server. What to write there: docs/DEVELOPMENT.md, \"The iOS app\"." >&2
    exit 1
fi

find_simulator() { xcrun simctl list devices available | sed -nE "s/^ +$NAME \(([0-9A-F-]{36})\).*/\1/p" | head -n 1; }

simulator=$(find_simulator)
if [ -z "$simulator" ]; then
    echo "Making the simulator \"$NAME\"."
    simulator=$(xcrun simctl create "$NAME" "iPhone 17")
fi

echo "Building the app. The first time takes minutes."
log=$(mktemp)
if ! xcodebuild build -project iosApp/JobHunter2.xcodeproj -scheme JobHunter2 -configuration Release \
    -destination "id=$simulator" -derivedDataPath "$BUILD" >"$log" 2>&1; then
    grep -E "error:" "$log" | sort -u >&2 || true
    echo "The build failed. The whole log: $log" >&2
    exit 1
fi
rm "$log"

xcrun simctl bootstatus "$simulator" -b >/dev/null
xcrun simctl install "$simulator" "$BUILD/Build/Products/Release-iphonesimulator/JobHunter2.app"
# Xcode 27 shows simulators in DeviceHub. Before that it was the app Simulator.
open -b com.apple.dt.Devices 2>/dev/null || open -a Simulator
xcrun simctl launch "$simulator" "$APP_ID" >/dev/null
echo "The app is on the simulator \"$NAME\"."
