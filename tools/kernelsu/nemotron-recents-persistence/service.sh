#!/system/bin/sh
MODDIR=${0%/*}
LOG=/data/local/tmp/nemotron-recents-persistence.log
TARGET=/system/priv-app/TouchWizHome_2017/TouchWizHome_2017.apk
SOURCE="$MODDIR/oneui-home-lock-first-page-20261201.apk"
EXPECTED=3021a6e55ced80be2e7e5c2e06af945aca811a4094df5f4e0d9550a5d56e76c1
STOCK=b97823026a11786674f49ab0b763b055a539426e6f1221d5d54a8e93a18d9da1
log() { echo "$(date '+%F %T') $*" >> "$LOG"; }
hash() { sha256sum "$1" 2>/dev/null | cut -d ' ' -f1; }
zyg=''
n=0
stable=0
while [ "$n" -lt 180 ] && [ "$stable" -lt 3 ]; do
  [ "$(getprop sys.boot_completed)" = 1 ] || { sleep 1; n=$((n+1)); continue; }
  current=$(pidof zygote64 2>/dev/null || true)
  if [ -n "$current" ] && nsenter -t "$current" -m -- true >/dev/null 2>&1 && service check package 2>/dev/null | grep -q found && pm path com.sec.android.app.launcher 2>/dev/null | grep -q '^package:/system/priv-app/TouchWizHome_2017/TouchWizHome_2017.apk$'; then
    if [ "$current" = "$zyg" ]; then stable=$((stable+1)); else zyg="$current"; stable=1; fi
  else
    stable=0
    zyg=''
  fi
  [ "$stable" -ge 3 ] || sleep 2
  n=$((n+1))
done
[ "$stable" -ge 3 ] || { log framework_not_ready; exit 1; }
[ "$(hash "$SOURCE")" = "$EXPECTED" ] || { log candidate_hash_mismatch; exit 1; }
[ "$(hash "$TARGET")" = "$STOCK" ] || { log stock_hash_mismatch; exit 1; }
active=$(nsenter -t "$zyg" -m -- sha256sum "$TARGET" | cut -d ' ' -f1)
if [ "$active" != "$EXPECTED" ]; then
  [ "$active" = "$STOCK" ] || { log "unexpected_zygote_hash=$active"; exit 1; }
  chmod 0644 "$SOURCE" || { log chmod_failed; exit 1; }
  chcon u:object_r:system_file:s0 "$SOURCE" || { log chcon_failed; exit 1; }
  nsenter -t "$zyg" -m -- mount --bind "$SOURCE" "$TARGET" || { log mount_failed; exit 1; }
fi
[ "$(nsenter -t "$zyg" -m -- sha256sum "$TARGET" | cut -d ' ' -f1)" = "$EXPECTED" ] || { log verify_failed; exit 1; }
am force-stop --user 0 com.sec.android.app.launcher >/dev/null 2>&1 || true
log "active zygote=$zyg sha256=$EXPECTED"
