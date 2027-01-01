#!/system/bin/sh
# Own Auto Freeze transitions from the KernelSU module, outside Android's
# app freezer. The event log is blocking, so this does not poll dumpsys.
MODDIR=${0%/*}
STORE=/data/adb/nemotron-session-patches
PREFS=/data/user/0/com.nemotron.core/shared_prefs/nemotron_prefs.xml
LOG=/data/local/tmp/nemotron-session-patches.log
STATE=/data/local/tmp/nemotron-auto-freeze-state
PIDFILE=/data/local/tmp/nemotron-auto-freeze-watchdog.pid
PATH=/system/bin:/system/xbin:/vendor/bin
export PATH

log() { echo "$(date '+%F %T') auto_freeze $*" >> "$LOG"; }

pref_line() {
  [ -r "$PREFS" ] || return 1
  grep "name=\"$1\"" "$PREFS" | head -n 1
}

pref_bool() {
  case "$(pref_line "$1" 2>/dev/null)" in *'value="true"'*) echo true;; *) echo false;; esac
}

pref_items() {
  name=$1
  line=$(pref_line "$name" 2>/dev/null) || return 0
  value=${line#*>}
  value=${value%%</string>*}
  printf '%s\n' "$value" | sed 's/&quot;/ /g; s/&amp;/\&/g; s/\[/ /g; s/\]/ /g; s/,/ /g' \
    | grep -oE '[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+'
}

valid_package() {
  printf '%s\n' "$1" | grep -Eq '^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$'
}

packages_action() {
  mode=$1
  shift
  set -- "$@"
  [ "$#" -gt 0 ] || return 0
  out=$(sh "$MODDIR/nemotron-root-actions.sh" packages "$mode" "$@" 2>&1)
  case "$out" in *'__NEMO_ACTION__'*) log "packages_$mode: $(printf '%s' "$out" | tail -n 1)";; *) log "packages_$mode failed: $(printf '%s' "$out" | tail -n 1)";; esac
}

# A user-selected media player must be allowed to keep its audio session and
# network path alive after screen-off. Samsung's forced deep idle can kill the
# audio focus while the app process remains present, and hiding GMS can also
# take down YouTube Music. Inspect AudioPlaybackConfiguration at the 30 s
# boundary so ordinary screen-off savings still run when nothing is playing.
active_media_playback() {
  dumpsys audio 2>/dev/null \
    | grep 'AudioPlaybackConfiguration' \
    | grep -Eq 'state:started .*usage=USAGE_MEDIA'
}

restore_on_wake() {
  sh "$MODDIR/nemotron-root-actions.sh" doze-unforce >/dev/null 2>&1 || true
  apps=$(pref_items auto_freeze_apps)
  set --
  for pkg in $apps; do valid_package "$pkg" && set -- "$@" "$pkg"; done
  packages_action unfreeze "$@"
}

if [ "$1" = --config-check ]; then
  echo "enabled=$(pref_bool auto_freeze_enabled) doze=$(pref_bool auto_freeze_doze)"
  echo "test=$(pref_bool auto_freeze_test)"
  echo "apps=$(pref_items auto_freeze_apps | tr '\n' ' ')"
  echo "services=$(pref_items stop_on_screen_off_services | tr '\n' ' ')"
  exit 0
fi

owner=$(cat "$PIDFILE" 2>/dev/null)
if [ -n "$owner" ] && [ "$owner" != "$$" ] && kill -0 "$owner" 2>/dev/null; then
  owner_cmd=$(tr '\000' ' ' < "/proc/$owner/cmdline" 2>/dev/null)
  case "$owner_cmd" in *auto-freeze-watchdog.sh*) exit 0;; esac
fi
echo "$$" > "$PIDFILE"

freeze_after_delay() {
  token=$1
  delay=30
  test_mode=$(pref_bool auto_freeze_test)
  if [ "$test_mode" = true ]; then delay=0; fi
  (
    [ "$delay" -eq 0 ] || sleep "$delay"
    [ "$(cat "$STATE" 2>/dev/null)" = "off:$token" ] || exit 0
    enabled=$(pref_bool auto_freeze_enabled)
    [ "$enabled" = true ] || exit 0

    if sh "$MODDIR/nemotron-root-actions.sh" android-auto-active 2>/dev/null | grep -q '__NEMO_ROOT_ANDROID_AUTO__.*[0-9]'; then
      log 'freeze skipped: Android Auto is active'
      exit 0
    fi

    media_active=false
    if active_media_playback; then
      media_active=true
      log 'active media playback detected at freeze boundary'
    fi

    apps=$(pref_items auto_freeze_apps)
    set --
    for pkg in $apps; do
      valid_package "$pkg" || continue
      # YouTube Music can depend on Google Play services for its background
      # playback path. Keep GMS visible while any media player is active.
      if [ "$media_active" = true ] && [ "$pkg" = com.google.android.gms ]; then
        log 'freeze skipped for com.google.android.gms during active media playback'
        continue
      fi
      set -- "$@" "$pkg"
    done
    if [ "$#" -gt 0 ]; then
      packages_action freeze "$@"
    fi

    services=$(pref_items stop_on_screen_off_services)
    for component in $services; do
      case "$component" in */*) sh "$MODDIR/nemotron-root-actions.sh" service-stop "$component" >/dev/null 2>&1 || true;; esac
    done

    if [ "$(pref_bool auto_freeze_doze)" = true ]; then
      if [ "$media_active" = true ]; then
        log 'force-idle skipped during active media playback'
      else
        sh "$MODDIR/nemotron-root-actions.sh" doze-force >/dev/null 2>&1 || log 'force-idle failed'
      fi
    fi
  ) >/dev/null 2>&1 </dev/null &
}

screen_state=$(dumpsys power 2>/dev/null | grep -m 1 'mWakefulness=')
case "$screen_state" in *'mWakefulness=Awake'*)
  echo "on:startup" > "$STATE"
  restore_on_wake
  ;; *) echo "off:startup" > "$STATE"; freeze_after_delay startup;;
esac
log 'screen event listener started'

logcat -b events -v brief -T 1 -s screen_toggled:I 2>/dev/null | while IFS= read -r line; do
  state=$(printf '%s\n' "$line" | sed -n 's/.*screen_toggled[^:]*:[[:space:]]\([01]\)[[:space:]]*$/\1/p')
  [ -n "$state" ] || continue
  token=$(date +%s)
  if [ "$state" = 0 ]; then
    echo "off:$token" > "$STATE"
    log 'screen off; delayed freeze queued'
    freeze_after_delay "$token"
  else
    echo "on:$token" > "$STATE"
    log 'screen on; restoring apps and ending forced Doze'
    restore_on_wake
  fi
done

log 'screen event listener exited; restarting'
exec sh "$MODDIR/auto-freeze-watchdog.sh"
