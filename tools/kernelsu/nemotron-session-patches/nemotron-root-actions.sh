#!/system/bin/sh
# Root-owned backend for small system operations exposed by Nemotron's UI.
# Android event receivers and configuration remain in the app; this script is
# the sole implementation of the corresponding privileged device actions.
set -u
PATH=/system/bin:/system/xbin:/vendor/bin
STORE=/data/adb/nemotron-session-patches
export PATH

PACKAGE_RE='^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$'
MODE_RE='^(allow|ignore|default|foreground|errored|ask)$'

valid_package() { printf '%s\n' "$1" | grep -Eq "$PACKAGE_RE"; }
read_mode() {
  op="$2"
  out=$(cmd appops get --user 0 "$1" "$op" 2>/dev/null || true)
  mode=$(printf '%s\n' "$out" | sed -n "s/^$op: //p" | tail -n 1)
  [ -n "$mode" ] || mode=default
  printf '%s\n' "$mode" | grep -Eq "$MODE_RE" || mode=default
  printf '%s' "$mode"
}
read_bucket() {
  am get-standby-bucket --user 0 "$1" 2>/dev/null | tail -n 1 | tr -cd '0-9'
}

action=${1:-}
[ "$#" -gt 0 ] && shift
case "$action" in
  battery-snapshot)
    [ "$#" -gt 0 ] || exit 2
    failed=0
    for pkg in "$@"; do
      valid_package "$pkg" || { failed=1; continue; }
      any=$(read_mode "$pkg" RUN_ANY_IN_BACKGROUND)
      run=$(read_mode "$pkg" RUN_IN_BACKGROUND)
      bucket=$(read_bucket "$pkg")
      case "$bucket" in ''|*[!0-9]*) failed=1; continue;; esac
      printf '__NEMO_ROOT_BATTERY_SNAPSHOT__%s|%s|%s|%s\n' "$pkg" "$any" "$run" "$bucket"
    done
    [ "$failed" -eq 0 ]
    ;;
  battery-restore)
    [ "$#" -gt 0 ] || exit 2
    for entry in "$@"; do
      pkg=${entry%%:*}
      rest=${entry#*:}
      any=${rest%%:*}
      rest=${rest#*:}
      run=${rest%%:*}
      bucket=${rest#*:}
      valid_package "$pkg" || exit 2
      printf '%s\n' "$any" | grep -Eq "$MODE_RE" || exit 2
      printf '%s\n' "$run" | grep -Eq "$MODE_RE" || exit 2
      case "$bucket" in ''|*[!0-9]*) exit 2;; esac
      ok=1
      cmd appops set --user 0 "$pkg" RUN_ANY_IN_BACKGROUND "$any" >/dev/null 2>&1 || ok=0
      cmd appops set --user 0 "$pkg" RUN_IN_BACKGROUND "$run" >/dev/null 2>&1 || ok=0
      # Bucket 5 is EXEMPTED and Android refuses to set it explicitly.
      if [ "$bucket" != 5 ]; then
        am set-standby-bucket --user 0 "$pkg" "$bucket" >/dev/null 2>&1 || ok=0
      fi
      actual_any=$(read_mode "$pkg" RUN_ANY_IN_BACKGROUND)
      actual_run=$(read_mode "$pkg" RUN_IN_BACKGROUND)
      actual_bucket=$(read_bucket "$pkg")
      [ "$actual_any" = "$any" ] && [ "$actual_run" = "$run" ] && [ "$actual_bucket" = "$bucket" ] || ok=0
      printf '__NEMO_ROOT_BATTERY_RESTORE__%s|%s\n' "$pkg" "$ok"
    done
    ;;
  doze-exempt)
    [ "$#" -eq 1 ] && valid_package "$1" || exit 2
    pkg=$1
    out=$(dumpsys deviceidle whitelist +"$pkg" 2>&1) || exit 1
    am set-standby-bucket --user 0 "$pkg" active >/dev/null 2>&1 || exit 1
    printf '__NEMO_ROOT_DOZE_EXEMPT__%s|%s\n' "$pkg" "$out"
    ;;
  doze-force)
    [ "$#" -eq 0 ] || exit 2
    out=$(cmd deviceidle force-idle 2>&1) || exit 1
    printf '__NEMO_ROOT_DOZE_FORCE__%s\n' "$out"
    printf '%s' "$out" | grep -qi forced
    ;;
  doze-unforce)
    [ "$#" -eq 0 ] || exit 2
    cmd deviceidle unforce >/dev/null 2>&1
    ;;
  dnd-off)
    [ "$#" -eq 0 ] || exit 2
    cmd notification set_dnd off
    ;;
  lock-screen)
    [ "$#" -eq 0 ] || exit 2
    input keyevent 26
    ;;
  nfc-get)
    [ "$#" -eq 0 ] || exit 2
    state=$(dumpsys nfc 2>/dev/null | grep -m 1 'mState=' | sed 's/.*mState=//')
    [ -n "$state" ] || exit 1
    printf '__NEMO_ROOT_NFC__%s\n' "$state"
    ;;
  nfc-set)
    [ "$#" -eq 1 ] && { [ "$1" = 0 ] || [ "$1" = 1 ]; } || exit 2
    if [ "$1" = 1 ]; then cmd nfc enable-nfc || exit 1
    else cmd nfc disable-nfc '[persist]' || exit 1
    fi
    target=off; [ "$1" = 1 ] && target=on
    n=0
    while [ "$n" -lt 12 ]; do
      state=$(dumpsys nfc 2>/dev/null | grep -m 1 'mState=' | sed 's/.*mState=//')
      [ "$state" = "$target" ] && { printf '__NEMO_ROOT_NFC__%s\n' "$state"; exit 0; }
      sleep 0.25; n=$((n+1))
    done
    exit 1
    ;;
  double-tap)
    [ "$#" -eq 2 ] && { [ "$1" = wake ] || [ "$1" = sleep ]; } \
      && { [ "$2" = 0 ] || [ "$2" = 1 ]; } || exit 2
    key=double_tab_to_wake_up; [ "$1" = sleep ] && key=double_tap_to_sleep
    settings put system "$key" "$2"
    ;;
  android-auto-options)
    [ "$#" -eq 1 ] && { [ "$1" = on ] || [ "$1" = off ]; } || exit 2
    enabled=false; radio=disable; value=0
    if [ "$1" = on ]; then enabled=true; radio=enable; value=1; fi
    cmd location set-location-enabled "$enabled" >/dev/null 2>&1 & p1=$!
    cmd bluetooth_manager "$radio" >/dev/null 2>&1 & p2=$!
    svc data "$radio" >/dev/null 2>&1 & p3=$!
    settings put system double_tab_to_wake_up "$value" >/dev/null 2>&1 & p4=$!
    settings put system double_tap_to_sleep "$value" >/dev/null 2>&1 & p5=$!
    wait "$p1"; r1=$?; wait "$p2"; r2=$?; wait "$p3"; r3=$?
    wait "$p4"; r4=$?; wait "$p5"; r5=$?
    printf '__NEMO_ROOT_AA_OPTIONS__%s|%s|%s|%s|%s\n' "$r1" "$r2" "$r3" "$r4" "$r5"
    [ "$r1$r2$r3$r4$r5" = 00000 ]
    ;;
  bluetooth-ensure)
    [ "$#" -eq 0 ] || exit 2
    current=$(settings get global bluetooth_on)
    if [ "$current" = 0 ]; then cmd bluetooth_manager enable >/dev/null 2>&1 || exit 1; fi
    printf '__NEMO_ROOT_WEAR_BT_OK__\n'
    ;;
  bluetooth-set)
    [ "$#" -eq 1 ] && { [ "$1" = 0 ] || [ "$1" = 1 ]; } || exit 2
    command=disable; [ "$1" = 1 ] && command=enable
    cmd bluetooth_manager "$command" >/dev/null 2>&1 || exit 1
    printf '__NEMO_ROOT_BLUETOOTH_SET__%s\n' "$1"
    ;;
  device-setting)
    [ "$#" -eq 2 ] && { [ "$2" = 0 ] || [ "$2" = 1 ]; } || exit 2
    case "$1" in
      location)
        enabled=false; [ "$2" = 1 ] && enabled=true
        cmd location set-location-enabled "$enabled"
        ;;
      mobile-data)
        command=disable; [ "$2" = 1 ] && command=enable
        svc data "$command"
        ;;
      wifi)
        command=disable; [ "$2" = 1 ] && command=enable
        svc wifi "$command"
        ;;
      *) exit 2 ;;
    esac
    ;;
  exact-alarm)
    [ "$#" -eq 1 ] && valid_package "$1" || exit 2
    cmd appops set --user 0 "$1" SCHEDULE_EXACT_ALARM allow || exit 1
    printf '__NEMO_ROOT_EXACT_ALARM__%s\n' "$1"
    ;;
  workout-power-start)
    [ "$#" -eq 0 ] || exit 2
    mkdir -p "$STORE" || exit 1
    saved=''
    if [ -f "$STORE/health-workout-saver.previous" ]; then
      saved=$(cat "$STORE/health-workout-saver.previous")
      case "$saved" in 0|1) ;; *) exit 1;; esac
    else
      saved=$(settings get global low_power)
      case "$saved" in 0|1) ;; *) exit 1;; esac
      printf '%s\n' "$saved" > "$STORE/health-workout-saver.previous.new" || exit 1
      chmod 0600 "$STORE/health-workout-saver.previous.new"
      mv -f "$STORE/health-workout-saver.previous.new" "$STORE/health-workout-saver.previous" || exit 1
    fi
    current=$(settings get global low_power)
    if [ "$saved" = 1 ] && [ "$current" != 0 ]; then
      settings put global low_power 0 || exit 1
      [ "$(settings get global low_power)" = 0 ] || exit 1
    fi
    printf '__NEMO_ROOT_WORKOUT_POWER_START__%s\n' "$saved"
    ;;
  workout-power-end)
    [ "$#" -le 1 ] || exit 2
    legacy=${1:-0}
    case "$legacy" in 0|1) ;; *) exit 2;; esac
    saved=$legacy
    if [ -f "$STORE/health-workout-saver.previous" ]; then
      saved=$(cat "$STORE/health-workout-saver.previous")
      case "$saved" in 0|1) ;; *) exit 1;; esac
    fi
    current=$(settings get global low_power)
    if [ "$saved" = 1 ] && [ "$current" = 0 ]; then
      settings put global low_power 1 || exit 1
      [ "$(settings get global low_power)" = 1 ] || exit 1
    fi
    rm -f "$STORE/health-workout-saver.previous" || exit 1
    printf '__NEMO_ROOT_WORKOUT_POWER_END__%s\n' "$saved"
    ;;
  notification-listener)
    [ "$#" -ge 2 ] && [ "$#" -le 3 ] || exit 2
    component=$1; direction=$2; user=${3:-}
    printf '%s\n' "$component" | grep -Eq '^[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+$' || exit 2
    case "$direction" in enable|disable) ;; *) exit 2;; esac
    if [ -n "$user" ]; then case "$user" in *[!0-9]*|'') exit 2;; esac; fi
    command=allow_listener; [ "$direction" = disable ] && command=disallow_listener
    if [ -n "$user" ]; then
      cmd notification "$command" "$component" "$user" >/dev/null 2>&1; rc=$?
    else
      cmd notification "$command" "$component" >/dev/null 2>&1; rc=$?
    fi
    listeners=$(settings get secure enabled_notification_listeners)
    active=0
    case ":$listeners:" in *":$component:"*) active=1;; esac
    printf '__NEMO_ROOT_NOTIFICATION_LISTENER__%s|%s\n' "$rc" "$active"
    [ "$rc" -eq 0 ] && { [ "$direction" = enable ] && [ "$active" = 1 ] || [ "$direction" = disable ] && [ "$active" = 0 ]; }
    ;;
  airplane-get)
    [ "$#" -eq 0 ] || exit 2
    settings get global airplane_mode_on
    ;;
  airplane-set)
    [ "$#" -eq 1 ] && { [ "$1" = on ] || [ "$1" = off ]; } || exit 2
    if [ "$1" = on ]; then
      cmd connectivity airplane-mode enable
    else
      cmd connectivity airplane-mode disable
    fi
    ;;
  packages)
    [ "$#" -ge 2 ] || exit 2
    mode=$1; shift
    case "$mode" in toggle|freeze|unfreeze) ;; *) exit 2;; esac
    for pkg in "$@"; do valid_package "$pkg" || exit 2; done
    if [ "$mode" != unfreeze ]; then
      enabled_imes=$(settings get secure enabled_input_methods)
      for pkg in "$@"; do
        case ";$enabled_imes;" in *"$pkg/"*) printf '__NEMO_IME_SKIP__%s\n' "$pkg"; exit 0;; esac
      done
    fi
    installed=''; disabled=''; frozen=1
    for pkg in "$@"; do
      state=$(dumpsys package "$pkg" 2>/dev/null | sed -n '/^[[:space:]]*User 0:/p')
      case "$state" in *installed=true*) installed="$installed $pkg";; *) continue;; esac
      case "$state" in *hidden=true*|*enabled=2*|*enabled=3*|*enabled=4*) frozen=0;; esac
      case "$state" in *enabled=2*|*enabled=3*|*enabled=4*) disabled="$disabled $pkg";; esac
    done
    [ "$mode" = freeze ] && frozen=1
    [ "$mode" = unfreeze ] && frozen=0
    contains_pkg() { case " $1 " in *" $2 "*) return 0;; *) return 1;; esac; }
    operation_ok=1
    for pkg in "$@"; do
      contains_pkg "$installed" "$pkg" || continue
      if [ "$frozen" = 1 ]; then
        result=$(pm hide --user 0 "$pkg" 2>&1)
        case "$result" in *'new hidden state: true'*) ;; *) operation_ok=0;; esac
        am force-stop --user 0 "$pkg" >/dev/null 2>&1
      else
        result=$(pm unhide --user 0 "$pkg" 2>&1)
        case "$result" in *'new hidden state: false'*) ;; *) operation_ok=0;; esac
        if contains_pkg "$disabled" "$pkg"; then
          result=$(pm enable --user 0 "$pkg" 2>&1)
          case "$result" in *'new state: enabled'*) ;; *) operation_ok=0;; esac
        fi
        result=$(pm unstop --user 0 "$pkg" 2>&1)
        case "$result" in *'new stopped state: false'*) ;; *) operation_ok=0;; esac
      fi
    done
    printf '__NEMO_ACTION__%s|%s\n' "$frozen" "$operation_ok"
    for pkg in "$@"; do
      contains_pkg "$installed" "$pkg" || continue
      hidden=0; is_disabled=0; stopped=false
      if [ "$frozen" = 1 ]; then hidden=1; stopped=true
      else contains_pkg "$disabled" "$pkg" && is_disabled=1
      fi
      printf '__NEMO_STATE__%s|%s|%s|%s\n' "$pkg" "$hidden" "$is_disabled" "$stopped"
    done
    ;;
  package-state)
    [ "$#" -gt 0 ] || exit 2
    for pkg in "$@"; do
      valid_package "$pkg" || exit 2
      state=$(dumpsys package "$pkg" 2>/dev/null | sed -n '/^[[:space:]]*User 0:/p')
      [ -n "$state" ] || continue
      installed=0; hidden=0; disabled=0; suspended=0; stopped=false
      case "$state" in *installed=true*) installed=1;; esac
      case "$state" in *hidden=true*) hidden=1;; esac
      case "$state" in *suspended=true*) suspended=1;; esac
      case "$state" in *enabled=2*|*enabled=3*|*enabled=4*) disabled=1;; esac
      case "$state" in *stopped=true*) stopped=true;; *stopped=false*) stopped=false;; esac
      printf '__NEMO_ROOT_PACKAGE_STATE__%s|%s|%s|%s|%s|%s\n' "$pkg" "$installed" "$hidden" "$disabled" "$suspended" "$stopped"
    done
    ;;
  package-stop)
    [ "$#" -eq 1 ] && valid_package "$1" || exit 2
    out=$(am force-stop --user 0 "$1" 2>&1) || exit 1
    printf '__NEMO_ROOT_PACKAGE_STOP__%s|%s\n' "$1" "$out"
    ;;
  package-hide)
    [ "$#" -eq 1 ] && valid_package "$1" || exit 2
    pkg=$1
    out=$(pm hide --user 0 "$pkg" 2>&1) || exit 1
    case "$out" in *'new hidden state: true'*) ;; *) exit 1;; esac
    state=$(dumpsys package "$pkg" 2>/dev/null | sed -n '/^[[:space:]]*User 0:/p')
    case "$state" in *hidden=true*) printf '__NEMO_ROOT_PACKAGE_HIDDEN__%s|1\n' "$pkg";; *) exit 1;; esac
    ;;
  package-unhide)
    [ "$#" -eq 3 ] && valid_package "$1" \
      && { [ "$2" = 0 ] || [ "$2" = 1 ]; } \
      && { [ "$3" = 0 ] || [ "$3" = 1 ]; } || exit 2
    pkg=$1; hidden_before=$2; disabled_before=$3; ok=1
    if [ "$hidden_before" = 1 ]; then
      out=$(pm unhide --user 0 "$pkg" 2>&1) || ok=0
      case "$out" in *'new hidden state: false'*) ;; *) ok=0;; esac
    fi
    if [ "$disabled_before" = 1 ]; then
      out=$(pm enable --user 0 "$pkg" 2>&1) || ok=0
      case "$out" in *'new state: enabled'*) ;; *) ok=0;; esac
    fi
    printf '__NEMO_ROOT_PACKAGE_UNHIDDEN__%s|%s\n' "$pkg" "$ok"
    [ "$ok" = 1 ]
    ;;
  package-enable)
    [ "$#" -eq 1 ] && valid_package "$1" || exit 2
    pkg=$1
    state=$(dumpsys package "$pkg" 2>/dev/null | sed -n '/^[[:space:]]*User 0:/p')
    [ -n "$state" ] || exit 1
    case "$state" in
      *installed=false*)
        out=$(pm install-existing --user 0 "$pkg" 2>&1) || exit 1
        ;;
    esac
    # pm unsuspend is unnecessary for ordinary dependencies and can stall
    # Samsung's package manager when the package was never suspended.
    case "$state" in
      *suspended=true*) pm unsuspend --user 0 "$pkg" >/dev/null 2>&1 || exit 1 ;;
    esac
    out=$(pm enable --user 0 "$pkg" 2>&1) || exit 1
    state=$(dumpsys package "$pkg" 2>/dev/null | sed -n '/^[[:space:]]*User 0:/p')
    case "$state" in *installed=true*suspended=false*enabled=1*|*installed=true*suspended=false*enabled=0*) printf '__NEMO_ROOT_PACKAGE_ENABLED__%s|1\n' "$pkg";; *) exit 1;; esac
    ;;
  package-unstop)
    [ "$#" -eq 1 ] && valid_package "$1" || exit 2
    pkg=$1
    out=$(pm unstop --user 0 "$pkg" 2>&1) || exit 1
    state=$(dumpsys package "$pkg" 2>/dev/null | sed -n '/^[[:space:]]*User 0:/p')
    case "$out:$state" in *'new stopped state: false'*|*stopped=false*) printf '__NEMO_ROOT_PACKAGE_UNSTOPPED__%s|1\n' "$pkg";; *) exit 1;; esac
    ;;
  service-stop)
    [ "$#" -eq 1 ] || exit 2
    component=$1
    printf '%s\n' "$component" | grep -Eq '^[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+$' || exit 2
    out=$(am stopservice --user 0 -n "$component" 2>&1) || exit 1
    case "$out" in *'Stopping service:'*) printf '__NEMO_ROOT_SERVICE_STOP__%s|%s\n' "$component" "$out";; *) exit 1;; esac
    ;;
  health-connect-grants)
    [ "$#" -eq 1 ] && valid_package "$1" || exit 2
    pkg=$1
    requested=$(dumpsys package "$pkg" 2>/dev/null | awk '
      /^[[:space:]]*requested permissions:[[:space:]]*$/ { section=1; next }
      section && /^[[:space:]]*[A-Za-z0-9_.-]+ permissions:[[:space:]]*$/ { exit }
      section { gsub(/^[[:space:]]+|[[:space:]]+$/, ""); if ($0 ~ /^android\.permission\.health\.[A-Z0-9_]+$/) print }
    ')
    [ -n "$requested" ] || { echo health_permissions_not_declared; exit 1; }
    runtime=$(dumpsys package "$pkg" 2>/dev/null | awk '
      /^[[:space:]]*runtime permissions:[[:space:]]*$/ { section=1; next }
      section && /^[[:space:]]*[A-Za-z0-9_.-]+ permissions:[[:space:]]*$/ { exit }
      section { print }
    ')
    missing=''
    for permission in $requested; do
      case "$permission" in android.permission.health.[A-Z0-9_]*) ;; *) exit 2;; esac
      if ! printf '%s\n' "$runtime" | awk -v permission="$permission" '
        index($0, permission ":") == 1 && /granted=true/ { found=1 }
        END { exit(found ? 0 : 1) }
      '; then
        pm grant --user 0 "$pkg" "$permission" >/dev/null 2>&1 || true
        missing="$missing $permission"
      fi
    done
    after=$(dumpsys package "$pkg" 2>/dev/null | awk '
      /^[[:space:]]*runtime permissions:[[:space:]]*$/ { section=1; next }
      section && /^[[:space:]]*[A-Za-z0-9_.-]+ permissions:[[:space:]]*$/ { exit }
      section { print }
    ')
    requested_count=$(printf '%s\n' "$requested" | wc -l | tr -d ' ')
    granted_count=0
    for permission in $requested; do
      if printf '%s\n' "$after" | awk -v permission="$permission" '
        index($0, permission ":") == 1 && /granted=true/ { found=1 }
        END { exit(found ? 0 : 1) }
      '; then granted_count=$((granted_count+1)); fi
    done
    printf '__NEMO_ROOT_HEALTH_GRANTS__%s|%s|%s\n' "$requested_count" "$granted_count" "${missing# }"
    [ "$requested_count" -gt 0 ] && [ "$requested_count" = "$granted_count" ]
    ;;
  fit3-capability)
    [ "$#" -eq 0 ] || exit 2
    out=$(am broadcast --user 0 --receiver-include-background \
      -a com.samsung.android.sdk.healthconnectivity.REQUEST_MANAGER_CAPABILITY \
      -n com.samsung.wearable.fit3plugin/com.samsung.wearable.providers.sahealthdataprovider.connection.MobileConnectionReceiver 2>&1) || exit 1
    printf '__NEMO_ROOT_FIT3_CAPABILITY__%s\n' "$out"
    printf '%s' "$out" | grep -qi 'Broadcast completed' &&
      ! printf '%s' "$out" | grep -Eqi 'Error|Permission Denial|SecurityException'
    ;;
  fit3-link)
    [ "$#" -eq 3 ] || exit 2
    case "$1" in connect) action=com.samsung.android.watchmanager.ACTION_HM_REQUEST_CONNECT;; disconnect) action=com.samsung.android.watchmanager.ACTION_HM_REQUEST_DISCONNECT;; *) exit 2;; esac
    address=$2
    caller=$3
    printf '%s\n' "$address" | grep -Eqi '^[0-9a-f]{2}(:[0-9a-f]{2}){5}$' || exit 2
    valid_package "$caller" || exit 2
    set -- am broadcast --user 0 -a "$action" \
      -n 'com.samsung.wearable.fit3plugin/com.samsung.wearable.hostmanager.connection.SAPHolder$ExternalDisconnectListener' \
      --es device_address "$address" --es request_app_package_name "$caller"
    [ "$action" != com.samsung.android.watchmanager.ACTION_HM_REQUEST_DISCONNECT ] || set -- "$@" --ei reason 1
    out=$("$@" 2>&1) || exit 1
    printf '__NEMO_ROOT_FIT3_LINK__%s\n' "$out"
    printf '%s' "$out" | grep -qi 'Broadcast completed' &&
      ! printf '%s' "$out" | grep -Eqi 'Permission Denial|SecurityException'
    ;;
  fit3-host-start)
    [ "$#" -eq 0 ] || exit 2
    out=$(am start-foreground-service --user 0 \
      -a com.samsung.android.hostmanager.service.NSHostManager \
      -n com.samsung.wearable.fit3plugin/com.samsung.wearable.hostmanager.service.HostManager 2>&1) || exit 1
    printf '__NEMO_ROOT_FIT3_HOST__%s\n' "$out"
    ! printf '%s' "$out" | grep -Eqi 'Error|Exception|Permission Denial'
    ;;
  fit3-accessory-stop)
    [ "$#" -eq 0 ] || exit 2
    am force-stop --user 0 com.samsung.accessory
    ;;
  fit3-accessory-start)
    [ "$#" -eq 0 ] || exit 2
    out=$(am startservice --user 0 -n com.samsung.accessory/.services.SAFrameworkService \
      -a com.samsung.accessory.api.ISAGenFrameworkManager 2>&1) || exit 1
    printf '__NEMO_ROOT_FIT3_ACCESSORY__%s\n' "$out"
    printf '%s' "$out" | grep -qi 'Starting service:' &&
      ! printf '%s' "$out" | grep -Eqi 'Error|Exception|Permission Denial'
    ;;
  process-running)
    [ "$#" -eq 1 ] && valid_package "$1" || exit 2
    pkg=$1
    pids=$(pidof "$pkg" 2>/dev/null || true)
    printf '__NEMO_ROOT_PROCESS__%s|%s\n' "$pkg" "$pids"
    ;;
  android-auto-active)
    [ "$#" -eq 0 ] || exit 2
    pkg=com.google.android.projection.gearhead
    pids=$(pidof "$pkg" "$pkg:car" "$pkg:shared" "$pkg:watchdog" "$pkg:provider" 2>/dev/null || true)
    printf '__NEMO_ROOT_ANDROID_AUTO__%s\n' "$pids"
    ;;
  assistant-get)
    [ "$#" -eq 0 ] || exit 2
    user=$(am get-current-user 2>/dev/null | tr -cd '0-9')
    [ -n "$user" ] || user=0
    holder=$(cmd role get-role-holders --user "$user" android.app.role.ASSISTANT 2>/dev/null | sed -n '1{s/[[:space:]]//g;p;}')
    case "$holder" in *.*) ;; *) holder=$(settings get secure assistant 2>/dev/null | sed 's#/.*##' | tr -d '\r\n');; esac
    case "$holder" in ''|*[!A-Za-z0-9_.]*) holder='';; esac
    printf '__NEMO_ROOT_ASSISTANT__%s\n' "$holder"
    ;;
  assistant-set)
    [ "$#" -eq 1 ] || exit 2
    case "$1" in com.google.android.googlequicksearchbox|com.adarbot.app) pkg=$1;; *) exit 2;; esac
    user=$(am get-current-user 2>/dev/null | tr -cd '0-9')
    [ -n "$user" ] || user=0
    cmd role add-role-holder --user "$user" android.app.role.ASSISTANT "$pkg" 0 >/dev/null 2>&1 || exit 1
    printf '__NEMO_ROOT_ASSISTANT_SET__%s\n' "$pkg"
    ;;
  *) echo "unknown_action:$action" >&2; exit 2 ;;
esac
