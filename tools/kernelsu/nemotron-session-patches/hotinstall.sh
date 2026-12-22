#!/system/bin/sh
set -eu
MODDIR=${0%/*}
sha() { sha256sum "$1" | cut -d ' ' -f 1; }
stage_candidate() (
  name=$1
  expected=$2
  source="$MODDIR/$name"
  target="/data/local/tmp/$name"
  [ "$(sha "$source")" = "$expected" ] || { echo "candidate_hash_mismatch $name"; exit 1; }
  if [ "$(sha "$target" 2>/dev/null)" = "$expected" ]; then
    exit 0
  fi
  staged=$(mktemp "$target.XXXXXX")
  trap 'rm -f "$staged"' EXIT
  cp "$source" "$staged"
  [ "$(sha "$staged")" = "$expected" ] || { echo "candidate_copy_mismatch $name"; exit 1; }
  chmod 0644 "$staged"
  chcon u:object_r:system_file:s0 "$staged"
  mv -f "$staged" "$target"
)

stage_candidate nemotron-oneui-home-root-candidate-home100ms.apk 595f07cc6d48a5c2bfeb600d30c9ca1c3edb949c6ffb8fc4d083981034d8771b
stage_candidate nemotron-settings-app-filter-v2-private-dns-lock.apk 61274055d41821998cb6e1a840d7d31a63bf6290a7e842bdd532c98d0a9c3f12
# The dedicated Recents module owns this mount when enabled.
if [ -d /data/adb/modules/nemotron-recents-persistence ] && [ ! -f /data/adb/modules/nemotron-recents-persistence/disable ]; then
  echo oneui_delegated_to_recents_persistence
else
  sh "$MODDIR/oneui-control.sh" disable
  sh "$MODDIR/oneui-control.sh" enable
fi
sh "$MODDIR/settings-app-filter-control.sh" enable
sh "$MODDIR/dns-enforcer.sh"
sh "$MODDIR/immersive-status-policy.sh" migrate
sh "$MODDIR/immersive-status-policy.sh" apply
nohup sh "$MODDIR/immersive-status-watchdog.sh" >/dev/null 2>&1 </dev/null &
if [ -f "$MODDIR/core-package.sh" ]; then
  sh "$MODDIR/core-package.sh"
fi
