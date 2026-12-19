# Cambios locales de código de Nemotron y KernelSU

El archivo cifrado contiene un diff binario de los cambios rastreados del
checkout original de `whisper-parakeet-ahk`, más 15 archivos de código y
documentación sin seguimiento de `apps/nemotron`, `apps/nemotron-ui`, `docs`
y `tools/kernelsu`. La captura no incluye capturas, vídeos, bases de datos ni
otros archivos sin seguimiento fuera de esos directorios. La instantánea de
módulos y los binarios del dispositivo están en los directorios vecinos.

El commit base se registra dentro de la copia y en `manifest.json`. Tras
descifrar con la clave del respaldo de módulos, verifica los hashes, extrae en
una carpeta privada y revisa el diff y los archivos antes de restaurarlos en
un worktree separado basado en ese commit. `git apply --check` permite comprobar
si el diff se aplica; no sobrescribas cambios más recientes. Los archivos
de `untracked/` conservan rutas relativas y requieren revisión antes de copiar.
No publiques la copia descifrada ni la clave.
