#!/system/bin/sh
set -eu

# Control the launcher entry without disabling the package or its TileServices.
package=com.nemotron.core
alias_component="$package/com.nemotron.voiceime.SetupAliasV2"

case "${1:-}" in
    hide) pm disable --user 0 "$alias_component" ;;
    show) pm default-state --user 0 "$alias_component" ;;
    *) echo 'Usage: core-launcher.sh hide|show' >&2; exit 2 ;;
esac
