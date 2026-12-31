#!/bin/bash
# Safe deploy (sturdiness plan, step 2). Run from the folder that holds the server key as ./rsa, like deploy.sh.
#
#   1. Checks the jar here first: every page and file of frontend/out is inside it.
#   2. Uploads it beside the live one (as .new) and checks it arrived whole (sha256).
#   3. Backs up the live database on the server before anything changes.
#   4. Keeps the running jar, swaps in the new one and restarts the app.
#   5. Waits for the app to report healthy and for the main pages to load.
#   6. If it does not come up, puts the previous jar back, restarts it and says ROLLED BACK (exit code 2).
#
# Exit codes: 0 deployed and healthy; 1 stopped before anything changed on the server; 2 rolled back to the
# previous version; 3 rollback also failed (the site needs a person now).
set -u

HOST=root@192.168.1.157
PORT=42132
KEY=rsa
ROOT="$(cd "$(dirname "$0")" && pwd)"
JAR="$ROOT/backend/target/investments-1.0.0.jar"
OUT="$ROOT/frontend/out"
SSH="ssh -i $KEY -p $PORT -o BatchMode=yes -o ConnectTimeout=20"
SCP="scp -i $KEY -P $PORT -o BatchMode=yes -o ConnectTimeout=20"

say() { echo "[$(date +%H:%M:%S)] $*"; }
stop() { say "STOPPED: $*"; say "Nothing was changed on the server."; exit 1; }

[ -f "$KEY" ] || stop "no server key ($KEY) in $(pwd)"
[ -f "$JAR" ] || stop "no jar at $JAR: build the frontend, then the backend"

# 1. the jar holds every page and file of the frontend build
say "Checking the jar against frontend/out ..."
CHECK=$(python - "$JAR" "$OUT" <<'EOF'
import os, sys, zipfile
names = set(zipfile.ZipFile(sys.argv[1]).namelist())
pre = 'BOOT-INF/classes/static/'
files = [os.path.relpath(os.path.join(r, f), sys.argv[2]).replace('\\', '/') for r, _, fs in os.walk(sys.argv[2]) for f in fs]
pages = sum(1 for f in files if f.endswith('index.html'))
in_jar = sum(1 for n in names if n.startswith(pre) and n.endswith('index.html'))
missing = [f for f in files if pre + f not in names]
print(f"{pages} {in_jar} {len(missing)} {' '.join(missing[:3])}")
EOF
) || stop "could not read the jar"
read -r PAGES INJAR MISSING REST <<< "$CHECK"
[ "$PAGES" -gt 0 ] || stop "frontend/out has no pages: build the frontend first"
[ "$INJAR" = "$PAGES" ] || stop "the jar has $INJAR pages but frontend/out has $PAGES: rebuild the backend"
[ "$MISSING" = "0" ] || stop "$MISSING frontend file(s) are not in the jar (e.g. $REST): rebuild the backend"
SUM=$(sha256sum "$JAR" | cut -d' ' -f1)
say "Jar OK: $PAGES pages, every file present, sha256 ${SUM:0:12}..."

# 2. upload beside the live jar and check it arrived whole
say "Uploading ..."
$SCP "$JAR" "$HOST:/root/investments-1.0.0.jar.new" || stop "upload failed"
REMOTE_SUM=$($SSH $HOST "sha256sum /root/investments-1.0.0.jar.new | cut -d' ' -f1") || stop "could not check the upload"
[ "$REMOTE_SUM" = "$SUM" ] || { $SSH $HOST "rm -f /root/investments-1.0.0.jar.new"; stop "the upload arrived damaged (sha256 differs)"; }
say "Upload OK."

# 3-6 on the server
$SSH $HOST "bash -s" <<'REMOTE'
set -u
cd /root
STAMP=$(date +%Y%m%d_%H%M%S)
mkdir -p ~/backup
say() { echo "[$(date +%H:%M:%S)] server: $*"; }

start_app() {
  sudo screen -S empire -X quit >/dev/null 2>&1
  sleep 2
  sudo screen -S empire -d -m bash && sleep 1 && sudo screen -S empire -p 0 -X stuff "java -jar investments-1.0.0.jar^M"
}

# healthy: the app says UP, and the home page, portal, staff sign-in and app page load
healthy() {
  local limit=$1 waited=0
  while [ $waited -lt $limit ]; do
    if curl -fsS -m 5 http://127.0.0.1:8080/actuator/health 2>/dev/null | grep -q '"UP"'; then
      for p in / /portal/ /staff/ /get-app/; do
        code=$(curl -s -o /dev/null -m 10 -w '%{http_code}' "http://127.0.0.1:8080$p")
        if [ "$code" != "200" ]; then say "page $p answered $code"; return 1; fi
      done
      say "healthy after ${waited}s"
      return 0
    fi
    sleep 5; waited=$((waited + 5))
  done
  say "no healthy answer after ${limit}s"
  return 1
}

# the checks must work on the version running now, or a good deploy could be rolled back by a broken check
if ! command -v curl >/dev/null 2>&1; then
  rm -f /root/investments-1.0.0.jar.new; say "STOPPED: curl is not installed, so the app cannot be checked. Nothing was changed."; exit 1
fi
if ! healthy 15; then
  rm -f /root/investments-1.0.0.jar.new
  say "STOPPED: the version running now does not pass the checks, so they cannot judge the new one. Nothing was changed."
  say "If the site is down, use deploy.sh."
  exit 1
fi

# 3. database backup before anything changes (kept: the last 10 of these)
DUMP=~/backup/db-before-deploy-$STAMP.sql.gz
if mysqldump --single-transaction --routines empire_investments 2>/dev/null | gzip > "$DUMP" && gzip -t "$DUMP" && [ "$(stat -c %s "$DUMP")" -gt 10000 ]; then
  say "database backed up ($(du -h "$DUMP" | cut -f1)) to $DUMP"
  ls -1t ~/backup/db-before-deploy-*.sql.gz 2>/dev/null | tail -n +11 | xargs -r rm -f
else
  rm -f "$DUMP" /root/investments-1.0.0.jar.new
  say "STOPPED: the database backup failed. Nothing was changed."
  exit 1
fi

# 4. keep the running jar, swap in the new one, restart
PREV=~/backup/investments.jar.$STAMP
if [ -f /root/investments-1.0.0.jar ]; then cp -p /root/investments-1.0.0.jar "$PREV"; else PREV=""; fi
mv -f /root/investments-1.0.0.jar.new /root/investments-1.0.0.jar
say "new version in place; restarting"
start_app

# 5. wait for it (startup takes up to a few minutes)
if healthy 300; then
  say "DEPLOYED"
  say "previous version kept at ${PREV:-none}"
  say "jar backups kept: $(ls -1 ~/backup/investments.jar.* 2>/dev/null | wc -l) ($(du -ch ~/backup/investments.jar.* 2>/dev/null | tail -1 | cut -f1)); disk $(df -h /root | tail -1 | awk '{print $5}') used"
  exit 0
fi

# 6. roll back
if [ -z "$PREV" ]; then say "ROLLBACK IMPOSSIBLE: there was no previous jar"; exit 3; fi
mv -f /root/investments-1.0.0.jar ~/backup/failed.$STAMP.jar
cp -p "$PREV" /root/investments-1.0.0.jar
say "the new version did not come up: ROLLING BACK to $PREV (the failed jar is kept as ~/backup/failed.$STAMP.jar)"
start_app
if healthy 300; then
  say "ROLLED BACK: the previous version is running again"
  exit 2
fi
say "ROLLBACK FAILED: the site is down. Check the screen session 'empire' (sudo screen -r empire)."
exit 3
REMOTE
RC=$?
case $RC in
  0) say "Done: deployed and healthy." ;;
  1) say "Stopped on the server before the swap: nothing changed." ;;
  2) say "ROLLED BACK: the new version failed its checks; the previous version is live again." ;;
  *) say "PROBLEM: the rollback did not come up healthy (code $RC). The site needs attention now." ;;
esac
exit $RC
