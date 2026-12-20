#!/system/bin/sh
set -eu
stage=/data/local/tmp/nemotron-session-patches-update
mod=/data/adb/modules/nemotron-session-patches
store=/data/adb/nemotron-session-patches
[ -d "$store" ] || { echo candidate_store_missing; exit 1; }
for f in boot-completed.sh service.sh oneui-control.sh honeyboard-control.sh settings-app-filter-control.sh dialer-control.sh android-auto-rail-control.sh waze-control.sh fit3-plugin-routine-control.sh dns-enforcer.sh immersive-status-policy.sh nemotron-root-actions.sh install-update.sh; do sh -n "$stage/$f"; done
for pair in 'nemotron-oneui-home-root-candidate-home100ms.apk 3021a6e55ced80be2e7e5c2e06af945aca811a4094df5f4e0d9550a5d56e76c1' 'nemotron-honeyboard-root-candidate-waveform.apk ca1bf8a41d7b6af7387296d400b56b3378b241773709ca455423b29c3975b11b' 'systemui-wallpaper-candidate.apk 73df730fd66944febf64867d32dc9ce032cba5afa5bf642054d2d2d6430e8b4e'; do
 set -- $pair
 [ "$(sha256sum "$store/$1" | cut -d ' ' -f1)" = "$2" ] || { echo candidate_hash_mismatch; exit 1; }
done
quickstep_expected=86535cbb0888e9dc95617ed890e99d819d0ab0c019d9b7c637e329439ac3f3f5
quickstep_source="$stage/product/overlay/OneUIQuickstep/OneUIQuickstep.apk"
[ "$(sha256sum "$quickstep_source" | cut -d ' ' -f1)" = "$quickstep_expected" ] || { echo quickstep_hash_mismatch; exit 1; }
grep -q 'com.nemotron.oneuiquickstep.overlay' "$stage/product/overlay/config/config.xml" || { echo quickstep_config_invalid; exit 1; }
if [ -f "$store/waze-aa.sha256" ]; then
 waze_hash=$(cat "$store/waze-aa.sha256")
 [ "$(sha256sum "$store/nemotron-waze-aa-candidate-v1.apk" | cut -d ' ' -f1)" = "$waze_hash" ] || { echo waze_candidate_hash_mismatch; exit 1; }
fi
mkdir -p "$mod"
for f in module.prop oneui-control.sh honeyboard-control.sh settings-app-filter-control.sh dialer-control.sh android-auto-rail-control.sh boot-completed.sh service.sh waze-control.sh fit3-plugin-routine-control.sh dns-enforcer.sh immersive-status-policy.sh nemotron-root-actions.sh install-update.sh; do cp "$stage/$f" "$mod/$f.new"; done
chmod 644 "$mod/module.prop.new"
mkdir -p "$mod/product/overlay/OneUIQuickstep" "$mod/product/overlay/config"
cp "$quickstep_source" "$mod/product/overlay/OneUIQuickstep/OneUIQuickstep.apk.new"
cp "$stage/product/overlay/config/config.xml" "$mod/product/overlay/config/config.xml.new"
chmod 0644 "$mod/product/overlay/OneUIQuickstep/OneUIQuickstep.apk.new" "$mod/product/overlay/config/config.xml.new"
chcon u:object_r:system_file:s0 "$mod/product/overlay/OneUIQuickstep/OneUIQuickstep.apk.new" "$mod/product/overlay/config/config.xml.new"
chmod 755 "$mod/oneui-control.sh.new" "$mod/honeyboard-control.sh.new" "$mod/settings-app-filter-control.sh.new" "$mod/dialer-control.sh.new" "$mod/android-auto-rail-control.sh.new" "$mod/boot-completed.sh.new" "$mod/service.sh.new" "$mod/waze-control.sh.new" "$mod/fit3-plugin-routine-control.sh.new" "$mod/dns-enforcer.sh.new" "$mod/immersive-status-policy.sh.new" "$mod/nemotron-root-actions.sh.new" "$mod/install-update.sh.new"
for f in module.prop oneui-control.sh honeyboard-control.sh settings-app-filter-control.sh dialer-control.sh android-auto-rail-control.sh boot-completed.sh service.sh waze-control.sh fit3-plugin-routine-control.sh dns-enforcer.sh immersive-status-policy.sh nemotron-root-actions.sh install-update.sh; do mv -f "$mod/$f.new" "$mod/$f"; done
mv -f "$mod/product/overlay/OneUIQuickstep/OneUIQuickstep.apk.new" "$mod/product/overlay/OneUIQuickstep/OneUIQuickstep.apk"
mv -f "$mod/product/overlay/config/config.xml.new" "$mod/product/overlay/config/config.xml"
echo installed_no_reboot
