#!/system/bin/sh
# KernelSU late_start hook. Mount only the verified Waze Android Auto patch;
# KernelSU runs the module's boot-completed.sh at the native boot-completed stage.
MODDIR=${0%/*}
STORE=/data/adb/nemotron-session-patches
LOG=/data/local/tmp/nemotron-session-patches.log
PATH=/system/bin:/system/xbin:/vendor/bin
export PATH
log() { echo "$(date '+%F %T') waze_service $*" >> "$LOG"; }

# Keep Nemotron's opt-in immersive status policy active if another component
# clears Android's global setting. The watchdog stops enforcing it when the
# user disables the setting through Nemotron.
nohup sh "$MODDIR/immersive-status-watchdog.sh" >/dev/null 2>&1 </dev/null &

# Auto Freeze runs as a root-owned event listener so Samsung Freecess cannot
# suspend the only screen-off/unlock controller while the display is asleep.
nohup sh "$MODDIR/auto-freeze-watchdog.sh" >/dev/null 2>&1 </dev/null &

# Settings and Samsung Dialer are mounted in Zygote's private mount namespace.
# A later Zygote restart drops those session mounts without a device reboot.
# Reapply only these controllers when a new, stable Zygote appears.
nohup sh "$MODDIR/session-mount-watchdog.sh" >/dev/null 2>&1 </dev/null &

(
  [ -f "$STORE/disabled" ] && { log disabled; exit 0; }
  last_zyg=''
  stable=0
  n=0
  while [ "$n" -lt 90 ] && [ "$stable" -lt 3 ]; do
    zyg=$(pidof zygote64 2>/dev/null || true)
    case "$zyg" in
      ''|*[!0-9]*) stable=0 ;;
      *)
        if [ "$zyg" = "$last_zyg" ] \
          && nsenter -t "$zyg" -m -- true >/dev/null 2>&1 \
          && service check package 2>/dev/null | grep -q 'found' \
          && pm path com.waze 2>/dev/null | grep -q '^package:/data/app/[^ ]*/com\.waze-[^ ]*/base\.apk$'; then
          stable=$((stable + 1))
        else
          stable=0
        fi
        last_zyg="$zyg"
        ;;
    esac
    [ "$stable" -ge 3 ] || sleep 2
    n=$((n + 1))
  done
  [ "$stable" -ge 3 ] || { log framework_or_waze_not_ready; exit 1; }
  sh "$MODDIR/waze-control.sh" boot-enable >> "$LOG" 2>&1 || { log activation_failed; exit 1; }
  log activation_check_complete
) </dev/null >> "$LOG" 2>&1 &
exit 0
