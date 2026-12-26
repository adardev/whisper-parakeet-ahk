#!/system/bin/sh
# Reapply the Settings and Samsung Dialer session mounts after Zygote restarts.
MODDIR=${0%/*}
STORE=/data/adb/nemotron-session-patches
LOG=/data/local/tmp/nemotron-session-patches.log
PATH=/system/bin:/system/xbin:/vendor/bin
export PATH
log() { echo "$(date '+%F %T') session_mount_watchdog $*" >> "$LOG"; }

settings_hash=61274055d41821998cb6e1a840d7d31a63bf6290a7e842bdd532c98d0a9c3f12
dialer_hash=f90284b44047fb60817cb2911fbb3cb1aba9ee009fa272db920827b8793e60e5
last_zyg=''

while :; do
  if [ -f "$STORE/disabled" ]; then
    last_zyg=''
    sleep 15
    continue
  fi

  zyg=$(pidof zygote64 2>/dev/null || true)
  case "$zyg" in ''|*[!0-9]*) last_zyg=''; sleep 5; continue;; esac
  if [ "$zyg" = "$last_zyg" ]; then sleep 15; continue; fi

  stable=0
  sample=''
  n=0
  while [ "$n" -lt 90 ] && [ "$stable" -lt 3 ]; do
    current=$(pidof zygote64 2>/dev/null || true)
    case "$current" in ''|*[!0-9]*) stable=0;;
      *)
        if [ "$current" = "$sample" ] \
          && nsenter -t "$current" -m -- true >/dev/null 2>&1 \
          && service check package 2>/dev/null | grep -q 'found' \
          && pm path com.android.settings 2>/dev/null | grep -q '^package:/system/priv-app/SecSettings/SecSettings.apk$' \
          && pm path com.samsung.android.dialer 2>/dev/null | grep -q '^package:/system/priv-app/SamsungDialer/SamsungDialer.apk$'; then
          stable=$((stable+1))
        else
          stable=0
        fi
        sample="$current"
        ;;
    esac
    [ "$stable" -ge 3 ] || sleep 2
    n=$((n+1))
  done

  current=$(pidof zygote64 2>/dev/null || true)
  if [ "$stable" -ge 3 ] && [ "$current" = "$zyg" ]; then
    # Let KernelSU's boot-completed hook win the initial-boot race.
    sleep 15
    current=$(pidof zygote64 2>/dev/null || true)
    if [ "$current" = "$zyg" ] && [ ! -f "$STORE/disabled" ]; then
      settings_status=$(sh "$MODDIR/settings-app-filter-control.sh" status 2>/dev/null || true)
      case "$settings_status" in *"zygote=$settings_hash"*) :;;
        *) sh "$MODDIR/settings-app-filter-control.sh" enable >> "$LOG" 2>&1 || log settings_filter_reapply_failed;;
      esac
      dialer_status=$(sh "$MODDIR/dialer-control.sh" status 2>/dev/null || true)
      case "$dialer_status" in *"zygote=$dialer_hash"*) :;;
        *) sh "$MODDIR/dialer-control.sh" enable >> "$LOG" 2>&1 || log samsung_dialer_reapply_failed;;
      esac
      last_zyg="$zyg"
      log "session_mount_check_complete zygote=$zyg"
    fi
  else
    log "framework_not_ready zygote=$zyg"
    last_zyg="$zyg"
  fi
  sleep 15
done
