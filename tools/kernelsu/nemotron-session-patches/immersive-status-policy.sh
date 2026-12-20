#!/system/bin/sh
# Owns the persistent status-bar policy; Nemotron calls this as a small UI bridge.
set -eu

STORE=/data/adb/nemotron-session-patches
ENABLED="$STORE/immersive-status-policy.enabled"
PREVIOUS="$STORE/immersive-status-policy.previous"
DESIRED="$STORE/immersive-status-policy.desired"
MIGRATED="$STORE/immersive-status-policy.migrated"
DEFAULT_POLICY='immersive.status=apps,-com.sec.android.app.launcher'
mkdir -p "$STORE"

read_policy() {
  value=$(settings get global policy_control 2>/dev/null || true)
  [ "$value" = null ] && value=''
  printf '%s' "$value"
}

save_previous_from_core() {
  prefs=/data/user/0/com.nemotron.core/shared_prefs/immersive_status_policy.xml
  [ -f "$PREVIOUS" ] && return 0
  if [ -r "$prefs" ] && grep -q 'name="has_previous_policy_control" value="true"' "$prefs"; then
    previous=$(sed -n 's/.*<string name="previous_policy_control">\(.*\)<\/string>.*/\1/p' "$prefs" | head -n 1)
    if [ -n "$previous" ]; then
      printf '%s' "$previous" > "$PREVIOUS"
      chmod 0600 "$PREVIOUS"
      return 0
    fi
  fi
  current=$(read_policy)
  case "$current" in
    'immersive.status=apps'|'immersive.status=apps,-com.sec.android.app.launcher'|'') ;;
    *) printf '%s' "$current" > "$PREVIOUS"; chmod 0600 "$PREVIOUS" ;;
  esac
}

migrate_state() {
  [ -f "$MIGRATED" ] && return 0
  save_previous_from_core
  prefs=/data/user/0/com.nemotron.core/shared_prefs/immersive_status_policy.xml
  if [ -r "$prefs" ] && grep -q 'name="last_enabled" value="true"' "$prefs"; then
    : > "$ENABLED"
    printf '%s' "$DEFAULT_POLICY" > "$DESIRED"
    chmod 0600 "$ENABLED" "$DESIRED"
  fi
  : > "$MIGRATED"
  chmod 0600 "$MIGRATED"
}

apply_enabled() {
  [ -f "$ENABLED" ] || { echo immersive_policy_not_enabled; return 0; }
  desired=$DEFAULT_POLICY
  [ ! -s "$DESIRED" ] || desired=$(cat "$DESIRED")
  settings put global policy_control "$desired"
  actual=$(read_policy)
  [ "$actual" = "$desired" ] || { echo "verification_failed actual=$actual"; exit 1; }
  echo immersive_policy_enabled
}

case "${1:-status}" in
  migrate)
    migrate_state
    echo immersive_policy_state_migrated
    ;;
  enable)
    migrate_state
    save_previous_from_core
    : > "$ENABLED"
    printf '%s' "$DEFAULT_POLICY" > "$DESIRED"
    chmod 0600 "$ENABLED" "$DESIRED"
    apply_enabled
    ;;
  disable)
    migrate_state
    if [ -f "$PREVIOUS" ]; then
      previous=$(cat "$PREVIOUS")
      if [ -n "$previous" ]; then settings put global policy_control "$previous"; else settings delete global policy_control; fi
    else
      settings delete global policy_control
    fi
    rm -f "$ENABLED" "$PREVIOUS" "$DESIRED"
    actual=$(read_policy)
    echo "immersive_policy_disabled actual=$actual"
    ;;
  apply)
    apply_enabled
    ;;
  status)
    actual=$(read_policy)
    state=disabled
    [ ! -f "$ENABLED" ] || state=enabled
    printf 'state=%s\npolicy=%s\n' "$state" "$actual"
    ;;
  *) echo 'usage: immersive-status-policy.sh migrate|enable|disable|apply|status'; exit 2 ;;
esac
