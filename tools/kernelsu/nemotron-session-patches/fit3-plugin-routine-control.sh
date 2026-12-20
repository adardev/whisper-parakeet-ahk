#!/system/bin/sh
# Reversible Zygote-namespace overlay for the stock Samsung Fit3 plugin.
# Never replaces PackageManager's APK; it only affects newly started processes.
set -eu

pkg=com.samsung.wearable.fit3plugin
store=/data/adb/nemotron-session-patches
source=/data/local/tmp/fit3-plugin-routine-native.apk
expected=ae74f5833216a2f24ecf9d4b5ec76ed8411a59aa09661fcd20e8ec5500bd023b
original=766cb19615aa85d5fa5d417031ed6c70f9d34d6dff67ef4af29db98bd341c68a
marker=/data/local/tmp/fit3-plugin-routine.target

zyg=$(pidof zygote64 2>/dev/null || true)
case "$zyg" in ''|*[!0-9]*) echo no_zygote; exit 1;; esac
nsenter -t "$zyg" -m -- true >/dev/null 2>&1 || { echo zygote_namespace_unavailable; exit 1; }

target=$(pm path "$pkg" 2>/dev/null | sed -n '1s/^package://p')
case "$target" in /data/app/*/com.samsung.wearable.fit3plugin-*/base.apk) ;; *) echo unsupported_target; exit 1;; esac
file_hash() { [ -f "$1" ] && sha256sum "$1" 2>/dev/null | cut -d' ' -f1; }
ns_hash() { nsenter -t "$zyg" -m -- sha256sum "$target" 2>/dev/null | cut -d' ' -f1; }
kill_plugin_processes() {
  pids=$(pidof "$pkg" 2>/dev/null || true)
  [ -z "$pids" ] || kill -9 $pids 2>/dev/null || true
}

case "${1:-}" in
  enable|boot-enable)
    [ "$(file_hash "$target")" = "$original" ] || { echo plugin_original_hash_mismatch; exit 1; }
    [ "$(file_hash "$source")" = "$expected" ] || { echo candidate_hash_mismatch; exit 1; }
    active=$(ns_hash)
    if [ "$active" != "$expected" ]; then
      [ "$active" = "$original" ] || { echo unexpected_existing_mount; exit 1; }
      chmod 0644 "$source"
      chcon u:object_r:system_file:s0 "$source"
      nsenter -t "$zyg" -m -- mount --bind "$source" "$target" || { echo mount_failed; exit 1; }
    fi
    [ "$(ns_hash)" = "$expected" ] || {
      nsenter -t "$zyg" -m -- umount -l "$target" >/dev/null 2>&1 || true
      echo zygote_hash_verification_failed
      exit 1
    }
    printf '%s\n' "$target" > "$marker"
    # Restart only the Fit3 companion processes so their next class load sees
    # the patched base.apk. This does not restart Health, Android, or the phone.
    kill_plugin_processes
    n=0
    while [ "$n" -lt 30 ]; do
      pids=$(pidof "$pkg" 2>/dev/null || true)
      [ -n "$pids" ] && break
      sleep 1
      n=$((n+1))
    done
    [ -n "${pids:-}" ] || { echo plugin_process_not_restarted; exit 1; }
    [ "$(ns_hash)" = "$expected" ] || { echo mount_not_in_zygote; exit 1; }
    echo active
    ;;
  disable)
    [ -f "$marker" ] && target=$(cat "$marker")
    case "$target" in /data/app/*/com.samsung.wearable.fit3plugin-*/base.apk) ;; *) echo unsupported_target; exit 1;; esac
    nsenter -t "$zyg" -m -- umount -l "$target" >/dev/null 2>&1 || true
    for info in $(grep -l -F "$target" /proc/[0-9]*/mountinfo 2>/dev/null || true); do
      grep -F "$target" "$info" >/dev/null 2>&1 || continue
      pid=${info#/proc/}; pid=${pid%/mountinfo}
      nsenter -t "$pid" -m -- umount -l "$target" >/dev/null 2>&1 || true
    done
    kill_plugin_processes
    [ "$(file_hash "$target")" = "$original" ] || { echo installed_apk_changed; exit 1; }
    [ "$(ns_hash)" = "$original" ] || { echo restore_unverified; exit 1; }
    rm -f "$marker"
    echo restored
    ;;
  status)
    echo "installed=$(file_hash "$target")"
    echo "zygote=$(ns_hash)"
    echo "candidate=$(file_hash "$source" 2>/dev/null || true)"
    echo "expected=$expected"
    ;;
  *) echo 'usage: enable|boot-enable|disable|status'; exit 2 ;;
esac
