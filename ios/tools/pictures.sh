#!/bin/bash
# Pictures of every screen in the simulator, drawn from the invented answers in contract/fixtures.
#   ios/tools/pictures.sh <Viola.app> <folder for the pictures>
set -euo pipefail
app=$1
out=$2
fixtures=$(cd "$(dirname "$0")/../../contract/fixtures" && pwd)
mkdir -p "$out"
say() { echo "$(date +%T) $*"; }
# macOS has no timeout command, and a simulator that hangs would hold the build for an hour.
within() { local seconds=$1; shift; perl -e 'alarm shift; exec @ARGV' "$seconds" "$@"; }

# The smallest promise of this app is an iPhone 12 Pro Max, so the pictures are of that one where Xcode still has it.
phone=$(xcrun simctl create viola-phone "iPhone 12 Pro Max" 2>/dev/null) ||
  phone=$(xcrun simctl create viola-phone "$(xcrun simctl list devicetypes | sed -n 's/^\(iPhone .* Pro Max\) (.*/\1/p' | tail -1)")
trap 'xcrun simctl delete "$phone"' EXIT
say "Starting the phone"
within 600 xcrun simctl bootstatus "$phone" -b | tail -2
xcrun simctl list devices | grep viola-phone
xcrun simctl status_bar "$phone" override --time 14:20 --batteryState charged --batteryLevel 100 --cellularBars 4
within 180 xcrun simctl install "$phone" "$app"
say "The app is installed"

picture() { # name, person, screen
  say "$1"
  SIMCTL_CHILD_VIOLA_FIXTURES=$fixtures SIMCTL_CHILD_VIOLA_DEMO=$2 SIMCTL_CHILD_VIOLA_SCREEN=$3 \
    within 90 xcrun simctl launch --terminate-running-process "$phone" com.violakrd.workspace >/dev/null
  sleep "${4:-4}"
  within 60 xcrun simctl io "$phone" screenshot "$out/$1.png" 2>/dev/null
}
picture 0-first-start out start 12
picture 1-welcome out start
picture 1-waiting waiting start
picture 2-home-designer designer home
picture 2-home-client client home
picture 2-home-admin admin home
picture 4-calendar admin calendar
picture 4-day admin day
picture 4-production admin production
picture 4-production-client admin production-client
picture 4-reports admin reports 6
picture 4-late-work admin late-work
picture 5-tools-admin admin tools
picture 5-tools-client client tools
picture 5-clients admin clients
picture 5-client admin client
picture 6-profile-admin admin profile
picture 6-profile-client client profile
picture 6-screen-time admin screen-time
picture 6-activity-log admin activity-log
picture 5-work-time admin work-time
picture 5-talk admin talk
picture 5-passwords admin passwords
picture 5-notes admin notes
picture 5-inspiration admin inspiration
picture 5-logo-brief admin logo-brief
picture 5-social-brief client social-brief
picture 5-sponsor admin sponsor
picture 5-support client support
picture 5-feedback client feedback
picture 5-services client services
picture 5-packages client packages
picture 7-inbox designer inbox
picture 7-search designer search
xcrun simctl ui "$phone" content_size accessibility-medium
picture 8-home-large-text designer home
if xcrun simctl spawn "$phone" launchctl list | grep -q com.violakrd.workspace; then echo "The app is still running after the last picture."; else echo "The app closed itself." >&2; exit 1; fi
