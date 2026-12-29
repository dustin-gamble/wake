#!/bin/sh
# Send the dashboard and the newest build to the always-on machine that serves the tablet.
#
#   tools/deploy-pi.sh            everything: server code, comics, the APK on offer
#   tools/deploy-pi.sh --status   what is running there
#
# .pi-host (gitignored) names it: one line, `user@host /path/to/ssh_key`. publish-apk.sh runs this
# at the end when that file exists. Never touches the rows, backups or settings kept over there
# (server/data, *.local*): that machine holds the only live copy of them.
set -e
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"
[ -s .pi-host ] || { echo "no .pi-host file: nothing to deploy to" >&2; exit 1; }
read -r HOST KEY < .pi-host
SSH="ssh -o BatchMode=yes -o ConnectTimeout=10 -i $KEY"
export COPYFILE_DISABLE=1

if [ "$1" = "--status" ]; then
  $SSH "$HOST" 'systemctl is-active wake; cat ~/wake/server/public/downloads/version.json; du -sh ~/wake/events ~/wake/server/data; df -h / | tail -1; journalctl -u wake -n 5 --no-pager -o cat'
  exit 0
fi

# A build half way through publishing must not go out: the APK and its label have to agree.
D=server/public/downloads
WANT=$(sed -n 's/.*"bytes": *\([0-9]*\).*/\1/p' $D/version.json)
HAVE=$(wc -c < $D/ergatta-row-diagnostic-debug.apk | tr -d ' ')
[ "$WANT" = "$HAVE" ] || { echo "version.json says $WANT bytes, the APK is $HAVE: not deploying" >&2; exit 1; }
for f in server/*.js; do node --check "$f"; done

$SSH "$HOST" 'mkdir -p ~/wake/server/public/downloads ~/wake/server/data ~/wake/events ~/wake/app/src/main/assets/comics && chmod 700 ~/wake
  [ -s ~/wake/server/events-dir.local ] || echo ../events > ~/wake/server/events-dir.local'
CHANGED=$(rsync -rtci --delete -e "$SSH" --exclude 'data' --exclude '*.local*' --exclude 'downloads' \
  --exclude '.DS_Store' --exclude '* [0-9].*' server/ "$HOST:wake/server/" | grep '\.js$' | grep -v 'public/' || true)
rsync -rtc --delete -e "$SSH" --exclude '.DS_Store' --exclude '* [0-9].*' \
  app/src/main/assets/comics/ "$HOST:wake/app/src/main/assets/comics/"

# The APK first, its label last, each swapped in whole: the tablet acts on the label.
rsync -tc -e "$SSH" $D/ergatta-row-diagnostic-debug.apk "$HOST:wake/server/public/downloads/new.apk"
rsync -tc -e "$SSH" $D/version.json "$HOST:wake/server/public/downloads/new.json"
$SSH "$HOST" 'cd ~/wake/server/public/downloads && mv new.apk ergatta-row-diagnostic-debug.apk && mv new.json version.json'

$SSH "$HOST" "CHANGED='${CHANGED:+yes}' sh -s" <<'REMOTE'
set -e
U=/etc/systemd/system/wake.service
T=$(mktemp)
cat > "$T" <<UNIT
[Unit]
Description=WAKE rower dashboard: the tablet's rows, backups and updates (port 8787)
After=network-online.target
Wants=network-online.target
[Service]
Type=simple
User=$(id -un)
WorkingDirectory=$HOME/wake
ExecStart=/usr/bin/node $HOME/wake/server/server.js
Environment=WAKE_EVENTS_KEEP_DAYS=14
Restart=always
RestartSec=5
[Install]
WantedBy=multi-user.target
UNIT
if ! cmp -s "$T" "$U"; then
  sudo cp "$T" "$U"; sudo chmod 644 "$U"; sudo systemctl daemon-reload; CHANGED=yes
fi
rm -f "$T"
sudo systemctl enable --quiet wake
if [ -n "$CHANGED" ] || ! systemctl is-active --quiet wake; then sudo systemctl restart wake; echo "wake restarted"; fi
for i in 1 2 3 4 5 6 7 8 9 10; do curl -sf -m 2 -o /dev/null http://127.0.0.1:8787/ && break; sleep 1; done
curl -sf -m 5 http://127.0.0.1:8787/downloads/version.json
REMOTE
echo "deployed to $HOST"
