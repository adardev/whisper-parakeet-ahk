# Recuperación de cambios de Android Auto en Nemotron

Esta instantánea cifrada amplía `../source-worktree-2026-12-18/` con el diff
local y la documentación de la reparación de Android Auto, además del APK Core
compilado e instalado. Los cambios incluyen otros archivos que ya estaban sin
commit; revísalos antes de aplicarlos. El archivo `manifest.json` contiene el
commit base y los hashes; se verificó el descifrado de ambos archivos.

La APK tiene la misma firma que la versión instalada y el módulo de arranque
se actualizó con ella. El comportamiento real del cable y el resultado final
de la prueba del tile aún no se verificaron: se perdió ADB durante la prueba.
Consulta el documento incluido `docs/android-auto-usb-repair-2026-12-18.md`
y los logs privados del teléfono antes de concluir que funciona.

La clave es la misma de `../kernelsu-2026-12-18/`. Descifra y extrae solo en
un directorio privado; comprueba hashes y ejecuta `git apply --check` sobre un
worktree del commit base. No publiques la clave ni el contenido descifrado.
