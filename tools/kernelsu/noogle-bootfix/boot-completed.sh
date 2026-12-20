#!/system/bin/sh
MODDIR=${0%/*}
LOG=/data/local/tmp/nemotron-noogle-bootfix.log
BOOT_ID=$(cat /proc/sys/kernel/random/boot_id 2>/dev/null)
MARKER="$MODDIR/last_boot_id"
EXPECTED=/product/priv-app/GmsCoreMG/GmsCoreMG.apk
EXPECTED_GSF=/product/priv-app/GoogleServicesFrameworkMG/GoogleServicesFrameworkMG.apk
EXPECTED_STORE=/product/priv-app/PhoneskyMG

[ -n "$BOOT_ID" ] || exit 0
[ -f "$EXPECTED" ] || exit 0

sleep 8
GMS_PATH=$(pm path com.google.android.gms 2>/dev/null)
GSF_PATH=$(pm path com.google.android.gsf 2>/dev/null)
STORE_PATH=$(dumpsys package com.android.vending 2>/dev/null | sed -n 's/^[[:space:]]*codePath=//p' | head -n 1)
printf '%s boot=%s gms=%s gsf=%s store=%s\n' "$(date '+%F %T')" "$BOOT_ID" "$GMS_PATH" "$GSF_PATH" "$STORE_PATH" >> "$LOG"
case "$GMS_PATH|$GSF_PATH|$STORE_PATH" in
  *"$EXPECTED"*"$EXPECTED_GSF"*"$EXPECTED_STORE"*) sh "$MODDIR/repair-gservices.sh"; exit $? ;;
esac

# Database recovery must run even after the one permitted soft restart.
[ "$(cat "$MARKER" 2>/dev/null)" = "$BOOT_ID" ] && exit 0

# Prevent a restart loop: this marker survives an Android userspace soft restart
# because the Linux boot ID and KernelSU module directory remain unchanged.
printf '%s\n' "$BOOT_ID" > "$MARKER"
KSUD=$(command -v ksud 2>/dev/null)
[ -n "$KSUD" ] || [ ! -x /data/adb/ksu/bin/ksud ] || KSUD=/data/adb/ksu/bin/ksud
[ -n "$KSUD" ] || [ ! -x /data/adb/ksud ] || KSUD=/data/adb/ksud
if [ -n "$KSUD" ]; then
  echo "$(date '+%F %T') running $KSUD soft-reboot" >> "$LOG"
  "$KSUD" soft-reboot >> "$LOG" 2>&1
else
  echo "$(date '+%F %T') ksud not found; manual KernelSU Soft restart required" >> "$LOG"
fi
