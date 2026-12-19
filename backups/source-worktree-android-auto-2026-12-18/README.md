# Recuperación de cambios de Android Auto en Nemotron

Esta instantánea cifrada amplía `../source-worktree-2026-12-18/` con el diff
local y la documentación de la reparación de Android Auto, además del APK Core
compilado e instalado. Los cambios incluyen otros archivos que ya estaban sin
commit; revísalos antes de aplicarlos. El archivo `manifest.json` contiene el
commit base y los hashes; se verificó el descifrado de ambos archivos.

La APK tiene la misma firma que la versión instalada y el módulo de arranque
se actualizó con ella. Tras reconectar ADB se leyó la prueba: con tile apagado
el paquete quedó oculto y detenido, y siguió así tras encender Bluetooth y
simular un evento A2DP. Con tile encendido quedó visible y `stopped=false`;
se verificó también el montaje del parche de barra. Wi-Fi y Bluetooth quedaron
encendidos, datos móviles y ubicación apagados, como estaban al comenzar.
No se ha verificado con un dispositivo A2DP real ni con el coche por cable.
La documentación cifrada fue capturada antes de recuperar ese resultado y puede
describir la prueba como pendiente; el teléfono es la fuente del estado actual.

La clave es la misma de `../kernelsu-2026-12-18/`. Descifra y extrae solo en
un directorio privado; comprueba hashes y ejecuta `git apply --check` sobre un
worktree del commit base. No publiques la clave ni el contenido descifrado.
