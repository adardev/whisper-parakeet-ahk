#!/system/bin/sh
MODDIR=${0%/*}
LOG=/data/local/tmp/nemotron-session-patches.log
BOOTFIX="$MODDIR/components/noogle-bootfix/boot-completed.sh"
ORIGINAL="$MODDIR/nemotron-boot-completed.sh"
if [ -f "$BOOTFIX" ]; then
  /system/bin/sh "$BOOTFIX" "$@" >> "$LOG" 2>&1
fi
exec /system/bin/sh "$ORIGINAL" "$@"
