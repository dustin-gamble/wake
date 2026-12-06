#!/bin/zsh
# Runs the WAKE dashboard at login with no Terminal window: swaps the start-dashboard.command login
# item for a small background app, ~/Applications/WAKE Dashboard.app (no window, no Dock icon).
#
#   tools/dashboard-app.sh            install it, start it, replace the Terminal login item
#   tools/dashboard-app.sh --undo     remove it and put the Terminal login item back
#
# macOS asks ONCE whether "WAKE Dashboard" may access your Documents folder - click Allow. That is
# narrower than the Full Disk Access a hidden launchd agent would need, and it can be revoked in
# System Settings > Privacy & Security > Files and Folders. Log: /tmp/wake-dashboard.log.
set -e
ROOT="${0:A:h:h}"
APP="$HOME/Applications/WAKE Dashboard.app"
CMD="$ROOT/tools/start-dashboard.command"

stop_running() {
  pkill -f "start-dashboard.command" 2>/dev/null || true
  pkill -f "node server/server.js" 2>/dev/null || true
  sleep 1
}

if [[ "$1" == "--undo" ]]; then
  osascript -e 'tell application "System Events" to delete login item "WAKE Dashboard"' 2>/dev/null || true
  stop_running
  rm -rf "$APP"
  osascript -e "tell application \"System Events\" to make login item at end with properties {path:\"$CMD\", hidden:false}" >/dev/null
  open -a Terminal "$CMD"
  echo "Back to the Terminal login item."
  exit 0
fi

mkdir -p "$HOME/Applications"
rm -rf "$APP"
# The applet starts the same restart loop Terminal ran, detached, then quits. node inherits the
# applet as its "responsible" app, which is what the Documents prompt is asked for.
osacompile -o "$APP" -e "do shell script \"cd \" & quoted form of \"$ROOT\" & \" && /bin/zsh tools/start-dashboard.command > /tmp/wake-dashboard.log 2>&1 &\""
/usr/libexec/PlistBuddy -c "Add :LSUIElement bool true" "$APP/Contents/Info.plist" 2>/dev/null \
  || /usr/libexec/PlistBuddy -c "Set :LSUIElement true" "$APP/Contents/Info.plist"
/usr/libexec/PlistBuddy -c "Set :CFBundleIdentifier local.wake.dashboard" "$APP/Contents/Info.plist" 2>/dev/null \
  || /usr/libexec/PlistBuddy -c "Add :CFBundleIdentifier string local.wake.dashboard" "$APP/Contents/Info.plist"
codesign --force --deep --sign - "$APP"

osascript -e 'tell application "System Events" to delete login item "start-dashboard.command"' 2>/dev/null || true
osascript -e "tell application \"System Events\" to make login item at end with properties {path:\"$APP\", hidden:true}" >/dev/null
stop_running
open "$APP"
for i in {1..15}; do
  if curl -s -o /dev/null --max-time 1 http://127.0.0.1:8787/; then
    echo "Dashboard running with no window. Close the old Terminal window if one is left."
    exit 0
  fi
  sleep 1
done
echo "Not up yet - if macOS asked about Documents, click Allow. Log: /tmp/wake-dashboard.log"
