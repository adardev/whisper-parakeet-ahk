#!/system/bin/sh
# Reconcile the Android package shipped in the module without erasing app data.
set -eu
MODDIR=${0%/*}
package=com.nemotron.core
apk="$MODDIR/nemotron-core.apk"
manifest="$MODDIR/nemotron-core.sha256"

if [ ! -e "$apk" ] && [ ! -e "$manifest" ]; then
    exit 0
fi

apk_sha256() {
    result=$(sha256sum "$1") || return 1
    printf '%s\n' "${result%% *}"
}

installed_hash() {
    path=$(pm path --user 0 "$package") || return 1
    case "$path" in
        package:*/base.apk) apk_sha256 "${path#package:}" ;;
        *) return 1 ;;
    esac
}

expected=$(cat "$manifest")
if [ "${#expected}" -ne 64 ] || [ "$(apk_sha256 "$apk")" != "$expected" ]; then
    echo 'Nemotron Core payload failed integrity validation' >&2
    exit 1
fi

if [ "$(installed_hash || true)" = "$expected" ]; then
    echo 'Nemotron Core is already at the bundled version'
    exit 0
fi

# Package Manager checks the package identity, signing key and version. Stream
# the APK through a pipe so system_server does not receive a module file
# descriptor. With -S and no filename, Android takes the bytes from stdin.
size=$(stat -c %s "$apk")
cat "$apk" | pm install --user 0 --pkg "$package" -r -S "$size"
[ "$(installed_hash || true)" = "$expected" ] || {
    echo 'Nemotron Core did not match the bundled APK after installation' >&2
    exit 1
}
