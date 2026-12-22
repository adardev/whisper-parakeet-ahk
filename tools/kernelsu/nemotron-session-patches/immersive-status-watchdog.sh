#!/system/bin/sh
MODDIR=${0%/*}
STORE=/data/adb/nemotron-session-patches
ENABLED="$STORE/immersive-status-policy.enabled"
DESIRED="$STORE/immersive-status-policy.desired"
LOG=/data/local/tmp/nemotron-session-patches.log
LOCK=/data/local/tmp/nemotron-immersive-status-watchdog.lock
DEFAULT='immersive.status=apps,-com.sec.android.app.launcher'
PATH=/system/bin:/system/xbin:/vendor/bin
export PATH
log() { echo "$(date '+%F %T') immersive_watchdog $*" >> "$LOG"; }

mkdir "$LOCK" 2>/dev/null || exit 0
trap 'rmdir "$LOCK" 2>/dev/null' EXIT HUP INT TERM

while :; do
  if [ "$(getprop sys.boot_completed)" = 1 ] && [ -f "$ENABLED" ]; then
    desired=$DEFAULT
    [ ! -s "$DESIRED" ] || desired=$(cat "$DESIRED")
    current=$(settings get global policy_control 2>/dev/null || true)
    [ "$current" = null ] && current=''
    if [ "$current" != "$desired" ]; then
      if sh "$MODDIR/immersive-status-policy.sh" apply >> "$LOG" 2>&1; then
        log policy_reapplied
      else
        log policy_reapply_failed
      fi
    fi
  fi
  sleep 30
done
