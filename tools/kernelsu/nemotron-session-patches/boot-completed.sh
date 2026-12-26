#!/system/bin/sh
# Run after KernelSU has loaded modules and Android has completed startup.
# Never change battery settings or reboot the device.
MODDIR=${0%/*}
STORE=/data/adb/nemotron-session-patches
LOG=/data/local/tmp/nemotron-session-patches.log
PATH=/system/bin:/system/xbin:/vendor/bin
export PATH
log() { echo "$(date '+%F %T') $*" >> "$LOG"; }
file_hash() { sha256sum "$1" 2>/dev/null | cut -d' ' -f1; }
ns_hash() { nsenter -t "$zyg" -m -- sha256sum "$1" 2>/dev/null | cut -d' ' -f1; }
[ "$(getprop ro.boot.safemode)" = 1 ] && exit 0
[ "$(getprop sys.safemode)" = 1 ] && exit 0
n=0
while [ "$(getprop sys.boot_completed)" != 1 ] && [ "$n" -lt 90 ]; do sleep 2; n=$((n+1)); done
[ "$(getprop sys.boot_completed)" = 1 ] || { log boot_not_completed; exit 1; }
# boot_completed can be published while Zygote or PackageManager is still
# restarting. Require a stable Zygote namespace and a responsive PackageManager
# before invoking any controller; otherwise pm path can return an empty target.
last_zyg=''
stable=0
n=0
while [ "$n" -lt 90 ] && [ "$stable" -lt 3 ]; do
  zyg=$(pidof zygote64 2>/dev/null || true)
  case "$zyg" in ''|*[!0-9]*) stable=0;;
    *)
      if [ "$zyg" = "$last_zyg" ] \
        && nsenter -t "$zyg" -m -- true >/dev/null 2>&1 \
        && service check package 2>/dev/null | grep -q 'found' \
        && pm path com.sec.android.app.launcher 2>/dev/null | grep -q '^package:/system/priv-app/TouchWizHome_2017/TouchWizHome_2017.apk$'; then
        stable=$((stable+1))
      else
        stable=0
      fi
      last_zyg="$zyg"
      ;;
  esac
  [ "$stable" -ge 3 ] || sleep 2
  n=$((n+1))
done
[ "$stable" -ge 3 ] || { log framework_not_ready; exit 1; }
log "framework_ready zygote=$zyg"
if [ "${1:-}" != systemui-only ]; then
if [ -f "$MODDIR/core-package.sh" ]; then
  sh "$MODDIR/core-package.sh" >> "$LOG" 2>&1 || log core_package_failed
fi
sh "$MODDIR/dns-enforcer.sh" >> "$LOG" 2>&1 || log dns_enforcer_failed
sh "$MODDIR/immersive-status-policy.sh" migrate >> "$LOG" 2>&1 || log immersive_policy_migration_failed
sh "$MODDIR/immersive-status-policy.sh" apply >> "$LOG" 2>&1 || log immersive_policy_apply_failed
# If a reboot interrupted a tracked workout, restore the user's prior power
# saver state before Android receivers reconcile any live Health notification.
sh "$MODDIR/nemotron-root-actions.sh" workout-power-end 0 >> "$LOG" 2>&1 || log workout_power_recovery_failed
fi
boot=$(cat /proc/sys/kernel/random/boot_id)
case "$boot" in ''|*[!0-9a-f-]*) log invalid_boot_id; exit 1;; esac
[ -f "$STORE/disabled" ] && { log disabled; exit 0; }
lock="/data/local/tmp/nemotron-session-patches-$boot-$zyg.lock"
mkdir "$lock" 2>/dev/null || { log already_running_or_stale_lock; exit 0; }
trap 'rmdir "$lock" 2>/dev/null' EXIT
prepare() {
 src="$MODDIR/$1"; dst="/data/local/tmp/$1"; expected="$2"
 [ -f "$src" ] || src="$STORE/$1"
 [ "$(file_hash "$src")" = "$expected" ] || { log "source_invalid $1"; return 1; }
 [ "$(file_hash "$dst")" = "$expected" ] && return 0
 cp "$src" "$dst.new" || return 1
 [ "$(file_hash "$dst.new")" = "$expected" ] || return 1
 chmod 0644 "$dst.new" || return 1
 mv -f "$dst.new" "$dst" || return 1
}
if [ "${1:-}" != systemui-only ]; then
# Each controller checks both stock and candidate hashes before mounting.
oneui=nemotron-oneui-home-root-candidate-home100ms.apk
if [ -d /data/adb/modules/nemotron-recents-persistence ] \
  && [ ! -f /data/adb/modules/nemotron-recents-persistence/disable ]; then
  # This dedicated KernelSU module owns the first-page lock candidate. Do not
  # race it with the separate home100ms APK over the same system target.
  log oneui_delegated_to_recents_persistence
elif prepare "$oneui" 595f07cc6d48a5c2bfeb600d30c9ca1c3edb949c6ffb8fc4d083981034d8771b; then
  sh "$MODDIR/oneui-control.sh" enable >> "$LOG" 2>&1 || log oneui_failed
fi
keyboard=nemotron-honeyboard-root-candidate-waveform.apk
if prepare "$keyboard" ca1bf8a41d7b6af7387296d400b56b3378b241773709ca455423b29c3975b11b; then
 sh "$MODDIR/honeyboard-control.sh" enable >> "$LOG" 2>&1 || log keyboard_failed
fi
settings=nemotron-settings-app-filter-v2-private-dns-lock.apk
if prepare "$settings" cbf5c7163b3f63eff1832f5d36f8fdee9c7c808a48fc08b7967f667ae4a54dc1; then
 sh "$MODDIR/settings-app-filter-control.sh" enable >> "$LOG" 2>&1 || log settings_filter_failed
fi
dialer=nemotron-samsung-dialer-fullscreen.apk
if prepare "$dialer" f90284b44047fb60817cb2911fbb3cb1aba9ee009fa272db920827b8793e60e5; then
 sh "$MODDIR/dialer-control.sh" enable >> "$LOG" 2>&1 || log samsung_dialer_failed
fi
if [ -f "$STORE/android-auto-rail.disabled" ]; then
  sh "$MODDIR/android-auto-rail-control.sh" disable >> "$LOG" 2>&1 || log android_auto_rail_disable_failed
  log android_auto_rail_disabled_for_stability
elif [ -f "$MODDIR/nemotron-aa-rail-candidate.apk" ] \
  && [ -f "$MODDIR/nemotron-aa-rail-candidate.apk.manifest" ]; then
  sh "$MODDIR/android-auto-rail-control.sh" enable >> "$LOG" 2>&1 || log android_auto_rail_failed
else
  log android_auto_rail_candidate_missing
fi
fi
# SystemUI is session mounted only after stock/candidate validation. A failed
# startup is rolled back and never retried until its failure marker is cleared.
target=/system/system_ext/priv-app/SystemUI/SystemUI.apk
stock=0b53ae0d66a94ada8188a3c3ed5bfb44f7e62efec70b56539c4de42bc9ce6642
patched=73df730fd66944febf64867d32dc9ce032cba5afa5bf642054d2d2d6430e8b4e
candidate=systemui-wallpaper-candidate.apk
[ "$(file_hash "$target")" = "$stock" ] || { log systemui_stock_changed; exit 0; }
active=$(ns_hash "$target")
[ "$active" = "$patched" ] && { log systemui_already_active; exit 0; }
[ "$active" = "$stock" ] || { log systemui_unknown_mount; exit 0; }
[ -f "$STORE/systemui-failed" ] && { log systemui_failure_requires_review; exit 0; }
prepare "$candidate" "$patched" || { log systemui_source_invalid; exit 0; }
chcon u:object_r:system_file:s0 "/data/local/tmp/$candidate" || { log systemui_context_failed; exit 0; }
old_pid=$(pidof com.android.systemui)
case "$old_pid" in ''|*[!0-9]*) log systemui_not_ready; exit 1;; esac
[ "$(pidof zygote64)" = "$zyg" ] || { log systemui_zygote_changed; exit 1; }
printf '%s\n' pending > "$STORE/systemui-failed" || exit 1
nsenter -t "$zyg" -m -- mount --bind "/data/local/tmp/$candidate" "$target" || { log systemui_mount_failed; exit 1; }
# Rollback remains armed unless the replacement survives the startup checks.
ok="$STORE/systemui-ok-$boot-$zyg"
rm -f "$ok"
( n=0
  while [ "$n" -lt 60 ] && [ ! -f "$ok" ]; do
    sleep 1; n=$((n+1))
  done
  if [ ! -f "$ok" ]; then
    [ "$(pidof zygote64)" = "$zyg" ] || exit 0
    nsenter -t "$zyg" -m -- umount -l "$target" || { log systemui_rollback_failed; exit 1; }
    current=$(pidof com.android.systemui)
    [ -z "$current" ] || kill -9 $current 2>/dev/null
    log systemui_rollback
  fi
) </dev/null >> "$LOG" 2>&1 &
kill -9 "$old_pid" 2>/dev/null || { log systemui_restart_failed; exit 1; }
pid=''
stable=0
n=0
while [ "$n" -lt 45 ] && [ "$stable" -lt 10 ]; do
  [ "$(pidof zygote64)" = "$zyg" ] || { log systemui_zygote_changed; exit 1; }
  current=$(pidof com.android.systemui)
  case "$current" in
    ''|*[!0-9]*) stable=0 ;;
    *)
      if [ "$current" = "$pid" ] && [ "$current" != "$old_pid" ]; then
        stable=$((stable+1))
      else
        stable=0
      fi
      ;;
  esac
  pid="$current"
  sleep 1; n=$((n+1))
done
[ "$stable" -ge 10 ] || { log systemui_unstable; exit 1; }
[ "$(pidof com.android.systemui)" = "$pid" ] || { log systemui_unstable; exit 1; }
[ "$(ns_hash "$target")" = "$patched" ] || { log systemui_mount_lost; exit 1; }
# Successful startup makes later retries possible only after a new Zygote.
printf 'ok\n' > "$ok" || exit 1
rm -f "$STORE/systemui-failed"
log systemui_active
