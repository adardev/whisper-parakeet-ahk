#!/system/bin/sh
# Mounts a structurally rebuilt Android Auto candidate only in Zygote's namespace.
set -eu

pkg=com.google.android.projection.gearhead
MODDIR=${NEMOTRON_AA_MODULE_DIR:-${0%/*}}
source=/data/local/tmp/nemotron-aa-rail-candidate.apk
source_name=nemotron-aa-rail-candidate.apk
manifest=$MODDIR/nemotron-aa-rail-candidate.apk.manifest
marker=/data/local/tmp/nemotron-aa-rail.target
disabled_marker=/data/adb/nemotron-session-patches/android-auto-rail.disabled

zyg=$(pidof zygote64)
case "$zyg" in ''|*[!0-9]*) echo no_zygote; exit 1;; esac

manifest_value() { sed -n "s/^$1=//p" "$manifest" | head -n 1; }
valid_hash() { case "$1" in *[!0-9a-f]*|'') return 1;; esac; [ "${#1}" -eq 64 ]; }
stock=$(manifest_value stock_sha256)
patched=$(manifest_value candidate_sha256)
valid_hash "$stock" && valid_hash "$patched" || { echo manifest_invalid; exit 1; }

get_target() {
  path=$(pm path "$pkg" | sed -n '1s/^package://p')
  if [ -z "$path" ]; then
    path=$(cmd package list packages -u -f "$pkg" | sed -n 's/^package:\(.*\/base.apk\)=com\.google\.android\.projection\.gearhead$/\1/p')
  fi
  printf '%s\n' "$path"
}
valid_target() {
  case "$1" in /data/app/*/com.google.android.projection.gearhead-*/base.apk) return 0;; *) return 1;; esac
}
file_hash() { sha256sum "$1" | cut -d ' ' -f 1; }
ns_hash() { nsenter -t "$zyg" -m -- sha256sum "$1" 2>/dev/null | cut -d ' ' -f 1; }

case "${1:-}" in
  enable)
    [ ! -f "$disabled_marker" ] || { echo disabled_for_stability; exit 0; }
    target=$(get_target)
    valid_target "$target" || { echo unsupported_path; exit 1; }
    system_hash=$(file_hash "$target")
    [ "$system_hash" = "$stock" ] || { echo "stock_hash_mismatch expected=$stock actual=$system_hash"; exit 1; }
    if [ "$(file_hash "$source" 2>/dev/null || true)" != "$patched" ]; then
      archive="$MODDIR/$source_name"
      [ -f "$archive" ] && [ "$(file_hash "$archive")" = "$patched" ] || { echo candidate_hash_mismatch; exit 1; }
      staged=$(mktemp "$source.XXXXXX")
      trap 'rm -f "$staged"' EXIT
      cp "$archive" "$staged"
      [ "$(file_hash "$staged")" = "$patched" ] || { echo candidate_copy_mismatch; exit 1; }
      chmod 0644 "$staged"
      mv -f "$staged" "$source"
    fi
    chown system:system "$source"
    chmod 0644 "$source"
    chcon u:object_r:apk_data_file:s0 "$source"
    zygote_hash=$(ns_hash "$target")
    if [ "$zygote_hash" = "$patched" ]; then
      printf '%s\n' "$target" > "$marker"
      echo already_active
      exit 0
    fi
    [ "$zygote_hash" = "$stock" ] || { echo unexpected_existing_mount; exit 1; }
    printf '%s\n' "$target" > "$marker"
    am force-stop --user 0 "$pkg" >/dev/null
    if ! nsenter -t "$zyg" -m -- mount --bind "$source" "$target"; then
      rm -f "$marker"
      echo mount_failed
      exit 1
    fi
    [ "$(ns_hash "$target")" = "$patched" ] || {
      nsenter -t "$zyg" -m -- umount -l "$target" || true
      rm -f "$marker"
      echo verification_failed
      exit 1
    }
    echo active
    ;;
  disable)
    if [ -f "$marker" ]; then target=$(cat "$marker"); else target=$(get_target); fi
    valid_target "$target" || { echo unsupported_path; exit 1; }
    for info in $(grep -l -F "$source_name" /proc/[0-9]*/mountinfo 2>/dev/null || true); do
      grep -F "$target" "$info" >/dev/null 2>&1 || continue
      pid=${info#/proc/}; pid=${pid%/mountinfo}
      nsenter -t "$pid" -m -- umount -l "$target" >/dev/null 2>&1 || true
    done
    system_hash=$(file_hash "$target")
    zygote_hash=$(ns_hash "$target")
    [ "$system_hash" = "$stock" ] && [ "$zygote_hash" = "$stock" ] || { echo restore_unverified; exit 1; }
    rm -f "$marker"
    echo restored
    ;;
  status)
    target=$(get_target)
    valid_target "$target" || { echo unsupported_path; exit 1; }
    echo "stock=$(file_hash "$target")"
    echo "zygote=$(ns_hash "$target")"
    echo "candidate=$(file_hash "$source" 2>/dev/null || true)"
    echo "expected=$patched"
    ;;
  *) echo 'usage: enable|disable|status'; exit 2;;
esac
