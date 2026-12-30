#!/system/bin/sh
set -eu
stage=/data/local/tmp/nemotron-session-patches-update
mod=/data/adb/modules/nemotron-session-patches
store=/data/adb/nemotron-session-patches
[ -d "$store" ] || { echo candidate_store_missing; exit 1; }
for f in boot-completed.sh service.sh session-mount-watchdog.sh auto-freeze-watchdog.sh oneui-control.sh honeyboard-control.sh settings-app-filter-control.sh dialer-control.sh android-auto-rail-control.sh waze-control.sh fit3-plugin-routine-control.sh dns-enforcer.sh immersive-status-policy.sh immersive-status-watchdog.sh nemotron-root-actions.sh; do sh -n "$stage/$f"; done
for pair in 'nemotron-oneui-home-root-candidate-home100ms.apk 595f07cc6d48a5c2bfeb600d30c9ca1c3edb949c6ffb8fc4d083981034d8771b' 'nemotron-honeyboard-root-candidate-waveform.apk ca1bf8a41d7b6af7387296d400b56b3378b241773709ca455423b29c3975b11b' 'systemui-wallpaper-candidate.apk 73df730fd66944febf64867d32dc9ce032cba5afa5bf642054d2d2d6430e8b4e'; do
 set -- $pair
 [ "$(sha256sum "$store/$1" | cut -d ' ' -f1)" = "$2" ] || { echo candidate_hash_mismatch; exit 1; }
done
if [ -f "$stage/nemotron-waze-aa-candidate.apk" ] || [ -f "$stage/nemotron-waze-aa.manifest" ]; then
 [ -f "$stage/nemotron-waze-aa-candidate.apk" ] && [ -f "$stage/nemotron-waze-aa.manifest" ] || { echo waze_candidate_pair_missing; exit 1; }
 waze_hash=$(sed -n 's/^candidate_sha256=//p' "$stage/nemotron-waze-aa.manifest" | head -n 1)
 waze_stock=$(sed -n 's/^stock_sha256=//p' "$stage/nemotron-waze-aa.manifest" | head -n 1)
 case "$waze_hash:$waze_stock" in *[!0-9a-f:]*|'':*|*:'' ) echo waze_manifest_invalid; exit 1;; esac
 [ "${#waze_hash}" -eq 64 ] && [ "${#waze_stock}" -eq 64 ] || { echo waze_manifest_invalid; exit 1; }
 [ "$(sha256sum "$stage/nemotron-waze-aa-candidate.apk" | cut -d ' ' -f1)" = "$waze_hash" ] || { echo waze_candidate_hash_mismatch; exit 1; }
 waze_path=$(pm path com.waze 2>/dev/null | sed -n '1s/^package://p')
 [ -n "$waze_path" ] && [ "$(sha256sum "$waze_path" | cut -d ' ' -f1)" = "$waze_stock" ] || { echo waze_stock_hash_mismatch; exit 1; }
fi
if [ -f "$stage/nemotron-aa-rail-candidate.apk" ] || [ -f "$stage/nemotron-aa-rail-candidate.apk.manifest" ]; then
 [ -f "$stage/nemotron-aa-rail-candidate.apk" ] && [ -f "$stage/nemotron-aa-rail-candidate.apk.manifest" ] || { echo android_auto_candidate_pair_missing; exit 1; }
 aa_hash=$(sed -n 's/^candidate_sha256=//p' "$stage/nemotron-aa-rail-candidate.apk.manifest" | head -n 1)
 aa_stock=$(sed -n 's/^stock_sha256=//p' "$stage/nemotron-aa-rail-candidate.apk.manifest" | head -n 1)
 case "$aa_hash:$aa_stock" in *[!0-9a-f:]*|'':*|*:'' ) echo android_auto_manifest_invalid; exit 1;; esac
 [ "${#aa_hash}" -eq 64 ] && [ "${#aa_stock}" -eq 64 ] || { echo android_auto_manifest_invalid; exit 1; }
 [ "$(sha256sum "$stage/nemotron-aa-rail-candidate.apk" | cut -d ' ' -f1)" = "$aa_hash" ] || { echo android_auto_candidate_hash_mismatch; exit 1; }
 aa_path=$(pm path com.google.android.projection.gearhead 2>/dev/null | sed -n '1s/^package://p')
 [ -n "$aa_path" ] && [ "$(sha256sum "$aa_path" | cut -d ' ' -f1)" = "$aa_stock" ] || { echo android_auto_stock_hash_mismatch; exit 1; }
fi
mkdir -p "$mod"
for f in module.prop oneui-control.sh honeyboard-control.sh settings-app-filter-control.sh dialer-control.sh android-auto-rail-control.sh boot-completed.sh service.sh session-mount-watchdog.sh auto-freeze-watchdog.sh waze-control.sh fit3-plugin-routine-control.sh dns-enforcer.sh immersive-status-policy.sh immersive-status-watchdog.sh nemotron-root-actions.sh; do cp "$stage/$f" "$mod/$f.new"; done
chmod 644 "$mod/module.prop.new"
chmod 755 "$mod/oneui-control.sh.new" "$mod/honeyboard-control.sh.new" "$mod/settings-app-filter-control.sh.new" "$mod/dialer-control.sh.new" "$mod/android-auto-rail-control.sh.new" "$mod/boot-completed.sh.new" "$mod/service.sh.new" "$mod/session-mount-watchdog.sh.new" "$mod/auto-freeze-watchdog.sh.new" "$mod/waze-control.sh.new" "$mod/fit3-plugin-routine-control.sh.new" "$mod/dns-enforcer.sh.new" "$mod/immersive-status-policy.sh.new" "$mod/immersive-status-watchdog.sh.new" "$mod/nemotron-root-actions.sh.new"
if [ -f "$stage/nemotron-waze-aa-candidate.apk" ]; then
 backup="$store/backup-waze-update-$(date +%Y%m%d-%H%M%S)"
 mkdir -p "$backup"
 for f in nemotron-waze-aa-candidate.apk nemotron-waze-aa.manifest waze-control.sh; do [ ! -f "$mod/$f" ] || cp -a "$mod/$f" "$backup/$f"; done
fi
if [ -f "$stage/nemotron-aa-rail-candidate.apk" ]; then
 backup="$store/backup-android-auto-update-$(date +%Y%m%d-%H%M%S)"
 mkdir -p "$backup"
 for f in nemotron-aa-rail-candidate.apk nemotron-aa-rail-candidate.apk.manifest android-auto-rail-control.sh; do [ ! -f "$mod/$f" ] || cp -a "$mod/$f" "$backup/$f"; done
fi
for f in module.prop oneui-control.sh honeyboard-control.sh settings-app-filter-control.sh dialer-control.sh android-auto-rail-control.sh boot-completed.sh service.sh session-mount-watchdog.sh auto-freeze-watchdog.sh waze-control.sh fit3-plugin-routine-control.sh dns-enforcer.sh immersive-status-policy.sh immersive-status-watchdog.sh nemotron-root-actions.sh; do mv -f "$mod/$f.new" "$mod/$f"; done
if [ -f "$stage/nemotron-waze-aa-candidate.apk" ]; then
 cp "$stage/nemotron-waze-aa-candidate.apk" "$mod/nemotron-waze-aa-candidate.apk.new"
 cp "$stage/nemotron-waze-aa.manifest" "$mod/nemotron-waze-aa.manifest.new"
 chmod 0644 "$mod/nemotron-waze-aa-candidate.apk.new" "$mod/nemotron-waze-aa.manifest.new"
 mv -f "$mod/nemotron-waze-aa-candidate.apk.new" "$mod/nemotron-waze-aa-candidate.apk"
 mv -f "$mod/nemotron-waze-aa.manifest.new" "$mod/nemotron-waze-aa.manifest"
fi
if [ -f "$stage/nemotron-aa-rail-candidate.apk" ]; then
 cp "$stage/nemotron-aa-rail-candidate.apk" "$mod/nemotron-aa-rail-candidate.apk.new"
 cp "$stage/nemotron-aa-rail-candidate.apk.manifest" "$mod/nemotron-aa-rail-candidate.apk.manifest.new"
 chmod 0644 "$mod/nemotron-aa-rail-candidate.apk.new" "$mod/nemotron-aa-rail-candidate.apk.manifest.new"
 mv -f "$mod/nemotron-aa-rail-candidate.apk.new" "$mod/nemotron-aa-rail-candidate.apk"
 mv -f "$mod/nemotron-aa-rail-candidate.apk.manifest.new" "$mod/nemotron-aa-rail-candidate.apk.manifest"
fi
echo installed_no_reboot
