# Continuidad de Nemotron, KernelSU y Fit3

Para el firmware Fit3, el plugin y Samsung Health consulta el repositorio
`adardev/fit3`, rama `firmware`: primero `AGENTS.md` y
`docs/RECUPERACION-Y-ESTADO.md`. La sincronización de todos los entrenamientos
no está verificada como inmediata ni infalible; comprueba el estado actual.

Los respaldos cifrados están en `backups/kernelsu-2026-12-18/`,
`backups/device-artifacts-2026-12-18/` y
`backups/source-worktree-2026-12-18/`. Lee sus README y manifiestos antes de
restaurar. Son instantáneas, no prueba del estado instalado ni copia total de
los dispositivos. La frase se guarda fuera de Git y debe estar disponible
para el dueño. Este repositorio es público: conserva claves, direcciones y
datos de salud fuera de él. No sobrescribas cambios locales del usuario.
