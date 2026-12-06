#!/bin/zsh
# WAKE laptop dashboard, opened in Terminal by a macOS Login Item (Terminal can read ~/Documents;
# a hidden launchd agent cannot without Full Disk Access for node). It receives the tablet's rows
# and backups and refreshes the agent-link gist. Close this window to stop it.
cd "${0:A:h}/.." || exit 1
if curl -s -o /dev/null --max-time 2 http://127.0.0.1:8787/; then
  echo "WAKE dashboard is already running on port 8787 - nothing to do."
  exit 0
fi
echo "WAKE dashboard - leave this window open (minimise it); close it to stop."
while true; do
  /opt/homebrew/bin/node server/server.js
  echo "dashboard exited ($?) - restarting in 5 s. Close the window to stop."
  sleep 5
done
