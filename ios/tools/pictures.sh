#!/bin/bash
# Pictures of every screen in the simulator, drawn from the invented answers in contract/fixtures.
#   ios/tools/pictures.sh <Viola.app> <folder for the pictures> [start|client|team|tools|pages|admin|tablet]
set -euo pipefail
app=$1
mkdir -p "$2"
out=$(cd "$2" && pwd)
fixtures=$(cd "$(dirname "$0")/../../contract/fixtures" && pwd)
turn=$(mktemp -d)
failed=0
looked=0
say() { echo "$(date +%T) $*"; }
# macOS has no timeout command, and a simulator that hangs would hold the build for an hour.
# One that hangs too deep to be stopped is left behind.
within() {
  local left=$(($1 * 4)) job
  shift
  "$@" &
  job=$!
  while kill -0 "$job" 2>/dev/null; do
    if [ "$left" -le 0 ]; then kill -9 "$job" 2>/dev/null; return 1; fi
    left=$((left - 1))
    sleep 0.25
  done
  wait "$job"
}

# The smallest promise of this app is an iPhone 12 Pro Max, so the pictures are of that one where Xcode still has it.
newest() { xcrun simctl list devicetypes | sed -n "s/^\($1\) (.*/\1/p" | tail -1; }
if [ "${3:-}" = tablet ]; then
  phone=$(xcrun simctl create viola-phone "$(newest 'iPad Pro 11-inch.*')")
else
  phone=$(xcrun simctl create viola-phone "iPhone 12 Pro Max" 2>/dev/null) || phone=$(xcrun simctl create viola-phone "$(newest 'iPhone .* Pro Max')")
fi
trap 'xcrun simctl delete "$phone"; rm -rf "$turn"' EXIT
# The Mac must not save power while nobody touches it: its timers would stop, and the app's with them.
caffeinate -dimsu -w $$ &
sudo -n sysctl kern.timer.coalescing_enabled=0 >/dev/null 2>&1 || true
say "Starting the phone"
within 600 xcrun simctl bootstatus "$phone" -b | tail -2
xcrun simctl list devices | grep viola-phone
xcrun simctl status_bar "$phone" override --time 14:20 --batteryState charged --batteryLevel 100 --cellularBars 4
within 180 xcrun simctl install "$phone" "$app"
say "The app is installed"

open_app() { # person, screens, more
  local person=$1 screens=$2
  shift 2
  SIMCTL_CHILD_VIOLA_FIXTURES=$fixtures SIMCTL_CHILD_VIOLA_DEMO=$person SIMCTL_CHILD_VIOLA_TOUR=$screens SIMCTL_CHILD_VIOLA_TURN=$turn \
    within 120 xcrun simctl launch --terminate-running-process "$phone" com.violakrd.workspace "$@" >/dev/null
}
shoot() { say "$1"; within 60 xcrun simctl io "$phone" screenshot "$out/$1.png" 2>/dev/null || say "No picture of $1"; }

# Why the app closed itself, when it did: the kind of fault and what ran at that moment.
crashes() {
  local one
  for one in "$HOME"/Library/Logs/DiagnosticReports/Viola*.ips; do
    [ -f "$one" ] || continue
    failed=1
    say "The app closed itself: $(basename "$one")"
    python3 - "$one" <<'PY' || true
import json, sys
text = open(sys.argv[1]).read()
report = json.loads(text[text.index("\n"):])
print(report.get("exception"), report.get("termination"), report.get("asi"))
for thread in report["threads"]:
    if thread.get("triggered"):
        print(thread.get("queue"), thread.get("name"))
        for frame in thread["frames"][:30]:
            print("  ", report["usedImages"][frame["imageIndex"]].get("name"), frame.get("symbol"), frame.get("sourceFile", ""), frame.get("sourceLine", ""))
PY
    mv "$one" "$out/" 2>/dev/null || rm -f "$one"
  done
}

# What the app is doing while a screen does not come, so the log says where it hangs.
look_inside() {
  local app_id
  app_id=$(pgrep -x Viola | head -1 || true)
  if [ -z "$app_id" ]; then say "The app is gone"; return; fi
  ps -o state=,%cpu=,time= -p "$app_id" || true
  # Reading all its names takes minutes on a busy Mac, so only the first time.
  if [ "$looked" = 1 ]; then return; fi
  looked=1
  within 300 sample "$app_id" 1 -file "$turn.txt" >/dev/null 2>&1 || say "It could not be looked into"
  if [ -f "$turn.txt" ]; then
    grep -E "Thread_|\(in Viola|_wait|semaphore|psynch|mach_msg" "$turn.txt" | sed -E 's/^[ +!:|]*//' | cut -c1-200 | head -120 || true
    sed -n '/Sort by top of stack/,$p' "$turn.txt" | cut -c1-160 | head -14 || true
    rm -f "$turn.txt"
  fi
}

# One start of the app goes through all the screens of one person: a start is the slow part. When a screen does not come,
# it gets a second start, and the third goes on behind it. The last two words of the start are a setting, as if this phone had answered the
# question about notifications already.
tour() { # person, screens, a word behind the names
  local left=$2 again="" quiet found
  while [ -n "$left" ]; do
    rm -f "$turn"/*
    open_app "$1" "$left" -alerts-asked 9999999999 || say "The app did not start"
    quiet=0
    while [ ! -e "$turn/end" ]; do
      found=$(ls "$turn" | grep -v '^end$' | head -1 || true)
      if [ -n "$found" ]; then
        shoot "$found-$1${3:-}"
        if [ "$left" = "${left#* }" ]; then left=""; else left=${left#* }; fi
        rm -f "$turn/$found"
        quiet=0
      else
        sleep 0.3
        quiet=$((quiet + 1))
        # An app without a person in front of it is sometimes put to sleep. This asks for it again, and it goes on where it was.
        if [ $((quiet % 40)) = 0 ]; then within 30 xcrun simctl launch "$phone" com.violakrd.workspace >/dev/null 2>&1 || true; fi
        if [ "$quiet" -gt 150 ]; then
          say "${left%% *}-$1 does not come"
          look_inside
          if [ "$again" != "$left" ]; then again=$left; break; fi
          failed=1
          shoot "stuck-${left%% *}-$1${3:-}"
          if [ "$left" = "${left#* }" ]; then left=""; else left=${left#* }; fi
          break
        fi
      fi
    done
    if [ -e "$turn/end" ]; then return; fi
  done
}

# Every screen in one go takes too long, so the build draws these groups at the same time, each on a Mac of its own.
case ${3:-all} in start | all)
  open_app out ""
  sleep 12
  shoot start-out
  open_app waiting ""
  sleep 6
  shoot start-waiting
  open_app designer ""
  sleep 12
  shoot invite-designer
  tour designer "home inbox search assistant"
  xcrun simctl ui "$phone" content_size accessibility-medium
  tour designer "home profile" -large-text
  xcrun simctl ui "$phone" content_size large
esac
case ${3:-all} in client | all) tour client "home tools profile social-form support feedback services packages monthly-report" ;; esac
# The camera comes last: the phone asks whether the app may use it, and that question stays over everything after it.
case ${3:-all} in team | all) tour admin "home update story-editor story-editor-stickers story-editor-sound late-work story-editor-words clients calendar story-viewer production calendar-clients production-client day reports client profile work-time work-totals talk clock personal alerts my-reminders story-archive screen-time story-camera" ;; esac
case ${3:-all} in tools | all) tour admin "tools notes inspiration logo-brief logo-brief-sent logo-form social-brief sponsor campaign monthly-report report-client" ;; esac
case ${3:-all} in pages | all) tour admin "bio bio-profile bio-links bio-looks bio-numbers branding presentation font passwords" ;; esac
case ${3:-all} in admin | all) tour admin "activity-log alert-sounds reminder-card users roles mail announcements daily story-settings seo storage telegram calendar-settings spaces board assistant assistant-talk assistant-notes assistant-admin assistant-models assistant-use" ;; esac
case ${3:-all} in tablet) tour admin "home calendar production reports tools notes board assistant-talk" -tablet ;; esac
crashes
if [ "$failed" = 1 ]; then echo "Some screens did not come." >&2; exit 1; fi
running=$(xcrun simctl spawn "$phone" launchctl list)
if grep -q com.violakrd.workspace <<<"$running"; then echo "The app is still running after the last picture."; else echo "The app closed itself." >&2; exit 1; fi
