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

stage_candidate nemotron-oneui-home-root-candidate-home100ms.apk 3021a6e55ced80be2e7e5c2e06af945aca811a4094df5f4e0d9550a5d56e76c1
stage_candidate nemotron-settings-app-filter-v2-private-dns-lock.apk 61274055d41821998cb6e1a840d7d31a63bf6290a7e842bdd532c98d0a9c3f12
# Drop the previous Zygote mount, then activate the same validated build.
sh "$MODDIR/oneui-control.sh" disable
sh "$MODDIR/oneui-control.sh" enable
sh "$MODDIR/settings-app-filter-control.sh" enable
sh "$MODDIR/dns-enforcer.sh"
sh "$MODDIR/immersive-status-policy.sh" migrate
sh "$MODDIR/immersive-status-policy.sh" apply
if [ -f "$MODDIR/core-package.sh" ]; then
  sh "$MODDIR/core-package.sh"
fi
