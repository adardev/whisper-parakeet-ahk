#!/system/bin/sh
MODDIR=${0%/*}
STORE=/data/adb/nemotron-session-patches
ENABLED="$STORE/immersive-status-policy.enabled"
DESIRED="$STORE/immersive-status-policy.desired"
LOG=/data/local/tmp/nemotron-session-patches.log
LOCK=/data/local/tmp/nemotron-immersive-status-watchdog.flock
DEFAULT='immersive.status=apps,-com.sec.android.app.launcher'
PATH=/system/bin:/system/xbin:/vendor/bin
export PATH
log() { echo "$(date '+%F %T') immersive_watchdog $*" >> "$LOG"; }

exec 0>"$LOCK" || exit 1
flock -n 0 || exit 0

while :; do
  if [ "$(getprop sys.boot_completed)" = 1 ] && [ -f "$ENABLED" ]; then
    desired=$DEFAULT
    [ ! -s "$DESIRED" ] || desired=$(cat "$DESIRED")
    current=$(settings get global policy_control 2>/dev/null || true)
    [ "$current" = null ] && current=''
    # One UI Home deliberately removes its exemption during app/Recents
    # gestures and restores it once Home settles. Both values are valid.
    valid=0
    [ "$current" = "$desired" ] && valid=1
    if [ "$desired" = "$DEFAULT" ] && [ "$current" = 'immersive.status=apps' ]; then valid=1; fi
    # The Home process may leave its Home-only exception set after focus has
    # moved elsewhere. Correct that state only when activity focus is known;
    # preserve the exception while the actual Home activity is in front.
    if [ "$desired" = "$DEFAULT" ] && [ "$current" = "$DEFAULT" ]; then
      resumed=$(dumpsys activity activities 2>/dev/null | grep -m 1 'topResumedActivity=ActivityRecord{' || true)
      case "$resumed" in
        # The stock Samsung HOME activity resolves as .Launcher on this A54.
        # Keep compatibility with the integrated alias used by older builds.
        *'com.sec.android.app.launcher/.Launcher'*) ;;
        *'com.sec.android.app.launcher/.activities.LauncherActivity'*) ;;
        *'topResumedActivity=ActivityRecord{'*' u0 '*'/'*)
          if [ -f "$ENABLED" ] && [ "$(settings get global policy_control 2>/dev/null)" = "$DEFAULT" ]; then
            settings put global policy_control 'immersive.status=apps'
            log corrected_home_exception_outside_home
          fi ;;
      esac
    fi
    if [ "$valid" -eq 0 ]; then
      if sh "$MODDIR/immersive-status-policy.sh" apply >> "$LOG" 2>&1; then
        log policy_reapplied
      else
        log policy_reapply_failed
      fi
    fi
  fi
  sleep 2
done
