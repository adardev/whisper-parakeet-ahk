#!/system/bin/sh
set -eu

# KernelSU invokes this action from its module card.
package=com.nemotron.core
setup="$package/com.nemotron.voiceime.ui.SetupActivity"
if ! pm path --user 0 "$package" >/dev/null; then
    echo 'Nemotron Core no está instalado. Instala la versión del módulo que incluye Core.'
    exit 1
fi

am start -W --user 0 -n "$setup"
