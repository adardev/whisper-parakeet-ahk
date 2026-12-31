#!/system/bin/sh
MODDIR=${0%/*}
LOG=/data/local/tmp/nemotron-recents-persistence.log
LOCK=/data/local/tmp/nemotron-recents-persistence.lock
TARGET=/system/priv-app/TouchWizHome_2017/TouchWizHome_2017.apk
SOURCE="$MODDIR/oneui-home-lock-first-page-20261201.apk"
EXPECTED=6dfa729aa46105b7aabddab3c40d25e7d2d2265a2937ba4a308434b894816fb6
STOCK=b97823026a11786674f49ab0b763b055a539426e6f1221d5d54a8e93a18d9da1
PATH=/system/bin:/system/xbin:/vendor/bin
export PATH

log() { echo "$(date '+%F %T') $*" >> "$LOG"; }
file_hash() { sha256sum "$1" 2>/dev/null | cut -d ' ' -f1; }
ns_hash() { nsenter -t "$1" -m -- sha256sum "$TARGET" 2>/dev/null | cut -d ' ' -f1; }
ready() {
  pid="$1"
  [ -n "$pid" ] && nsenter -t "$pid" -m -- true >/dev/null 2>&1 \
    && service check package 2>/dev/null | grep -q found \
    && pm path com.sec.android.app.launcher 2>/dev/null \
      | grep -q '^package:/system/priv-app/TouchWizHome_2017/TouchWizHome_2017.apk$'
}

# A kernel lock is released if the process dies, including across reboots.
# The lock file itself may safely persist.
exec 0>"$LOCK" || { log watchdog_lock_open_failed; exit 1; }
flock -n 0 || { log watchdog_already_running; exit 0; }
last_zyg=''
last_launcher=''

activate_for_zygote() {
  candidate_pid="$1"
  if [ "$(file_hash "$SOURCE")" != "$EXPECTED" ]; then
    log candidate_hash_mismatch
    return 1
  fi
  if [ "$(file_hash "$TARGET")" != "$STOCK" ]; then
    log stock_hash_mismatch
    return 1
  fi

  active=$(ns_hash "$candidate_pid")
  if [ "$active" = "$EXPECTED" ]; then
    log "verified zygote=$candidate_pid sha256=$EXPECTED"
    last_zyg="$candidate_pid"
    return 0
  fi
  if [ "$active" != "$STOCK" ]; then
    log "unexpected_zygote_hash=$active zygote=$candidate_pid"
    return 1
  fi

  chmod 0644 "$SOURCE" || { log chmod_failed; return 1; }
  chcon u:object_r:system_file:s0 "$SOURCE" || { log chcon_failed; return 1; }
  nsenter -t "$candidate_pid" -m -- mount --bind "$SOURCE" "$TARGET" \
    || { log mount_failed; return 1; }
  [ "$(ns_hash "$candidate_pid")" = "$EXPECTED" ] || { log verify_failed; return 1; }

  # New launcher processes inherit the verified mount from Zygote.
  am force-stop --user 0 com.sec.android.app.launcher >/dev/null 2>&1 || true
  log "reapplied zygote=$candidate_pid sha256=$EXPECTED"
  last_zyg="$candidate_pid"
}

while :; do
  [ -f "${MODDIR}/disable" ] && { log module_disabled; exit 0; }
  [ "$(getprop sys.boot_completed)" = 1 ] || { sleep 10; continue; }

  zyg=$(pidof zygote64 2>/dev/null || true)
  case "$zyg" in
    ''|*[!0-9]*) last_zyg=''; sleep 10; continue ;;
  esac

  if [ "$zyg" = "$last_zyg" ] \
      && grep -F "/nemotron-recents-persistence/oneui-home-lock-first-page-20261201.apk $TARGET " "/proc/$zyg/mountinfo" >/dev/null 2>&1; then
    launcher=$(pidof com.sec.android.app.launcher 2>/dev/null || true)
    case "$launcher" in
      ''|*[!0-9]*) last_launcher='' ;;
      *)
        if [ "$launcher" != "$last_launcher" ]; then
          launcher_hash=$(ns_hash "$launcher")
          if [ "$launcher_hash" = "$EXPECTED" ]; then
            last_launcher="$launcher"
          elif [ "$launcher_hash" = "$STOCK" ]; then
            log "launcher_stock_reload pid=$launcher"
            am force-stop --user 0 com.sec.android.app.launcher >/dev/null 2>&1 || true
            last_launcher="$launcher"
          else
            log "launcher_hash_unavailable_or_unknown pid=$launcher hash=$launcher_hash"
          fi
        fi ;;
    esac
    sleep 30
    continue
  fi

  # Wait for the replacement Zygote and PackageManager to settle after a
  # framework restart before attaching the APK or restarting One UI Home.
  stable=0
  previous=''
  n=0
  while [ "$n" -lt 90 ] && [ "$stable" -lt 3 ]; do
    current=$(pidof zygote64 2>/dev/null || true)
    if [ "$current" = "$zyg" ] && ready "$current"; then
      if [ "$current" = "$previous" ]; then stable=$((stable + 1)); else stable=1; fi
    else
      stable=0
    fi
    previous="$current"
    [ "$stable" -ge 3 ] || sleep 2
    n=$((n + 1))
  done
  if [ "$stable" -ge 3 ] && [ "$(pidof zygote64 2>/dev/null || true)" = "$zyg" ]; then
    activate_for_zygote "$zyg" || true
  else
    log framework_not_ready
  fi
  sleep 10
done
