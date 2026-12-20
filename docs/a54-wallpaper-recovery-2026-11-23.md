# Recuperación del fondo de pantalla del A54 — 23 nov 2026

## Resultado

Se recuperó el fondo azul abstracto que había quedado negro en el Samsung
SM-A546E (A54, Android 16 / One UI). Se restauró la versión clara en Inicio y
la copia oscurecida original en la pantalla de bloqueo. Android confirmó las
dos asignaciones con recortes completos de `1536 × 2752`; una captura del
launcher confirmó visualmente el fondo de Inicio.

No se reinició el teléfono, no se modificó el ahorro de batería y no se instaló
ninguna aplicación. Se restauró para el usuario 0 el componente del sistema
`com.android.wallpapercropper`, que estaba desinstalado para ese usuario.

## Copias de respaldo halladas

Las imágenes seguían guardadas en el respaldo de WallpaperManager, aunque la
referencia anterior de MediaStore (`content://media/external/images/media/38742`)
ya no resolvía a una imagen:

| Respaldo | Archivo recuperado | Tamaño | Uso |
|---|---|---:|---|
| `/data/system/users/0/wallpaper_backup/1/5/wallpaper` | Fondo azul abstracto, versión clara | 785,500 bytes | Inicio |
| `/data/system/users/0/wallpaper_backup/1/6/wallpaper` | El mismo fondo, versión oscurecida | 785,500 bytes | Pantalla de bloqueo |

Antes de restaurar, `dumpsys wallpaper` mostraba un fondo de Inicio negro con
un recorte predeterminado de apenas `20 × 20` (id 31) y sin fondo asignado a la
pantalla de bloqueo (id -1). Por eso no bastaba con volver a abrir la antigua
referencia de Gallery.

## Procedimiento que funcionó

1. Se copiaron los dos respaldos a almacenamiento temporal del usuario y se
   inspeccionaron para confirmar su contenido. La versión clara era el fondo
   original; la versión oscurecida era la que One UI había guardado para el
   bloqueo.
2. Se comprobó que el paquete del recortador estaba ausente para el usuario y
   se restauró el paquete integrado con `pm install-existing --user 0
   com.android.wallpapercropper`. No se descargó ni instaló un APK externo.
3. La ruta de Gallery/recortador no pudo completar la asignación: la referencia
   de MediaStore era obsoleta y el recortador no tenía una concesión válida al
   URI. La prueba fallida no cambió el wallpaper.
4. Se usó temporalmente un helper DEX ejecutado bajo el UID `shell` para llamar
   a la API de sistema `WallpaperManager.setStream`, con un contexto de
   `com.android.shell`. El helper no se instaló como aplicación ni quedó como
   servicio.
5. Se asignó el respaldo claro a Inicio (`which=1`, resultado id 32) y el
   respaldo oscurecido al bloqueo (`which=2`, resultado id 33).
6. `dumpsys wallpaper` confirmó ambos ids y sus recortes completos. Se volvió a
   Inicio y se verificó visualmente el fondo.

## Rutas temporales y limpieza pendiente

Durante la recuperación se usaron estas rutas temporales:

- `/sdcard/Pictures/WallpaperRestore/home.jpg`
- `/sdcard/Pictures/WallpaperRestore/lock.jpg`
- `/sdcard/Pictures/.wallpaper-restore/home.jpg`
- `/sdcard/Pictures/.wallpaper-restore/lock.jpg`
- `/data/local/tmp/WallpaperRestore.dex`

También se indexó `home.jpg` como MediaStore id 40517. Tras confirmar que ambos
fondos quedaron establecidos, estos archivos de trabajo y esa fila de
MediaStore se pueden retirar de forma específica si se necesita recuperar ese
pequeño espacio. No borrar los respaldos originales bajo
`/data/system/users/0/wallpaper_backup/1/`: son la copia de recuperación. No
borrar archivos de wallpaper activos bajo `/data/system/users/0/`.

## Si vuelve a aparecer negro

1. Confirmar que se está trabajando en el A54 (`SM_A546E`) y que ADB muestra el
   dispositivo correcto.
2. Consultar `dumpsys wallpaper` antes de cambiar nada. Si los ids de Inicio y
   bloqueo son distintos de 32/33, verificar las rutas activas y no asumir que
   el problema es la imagen.
3. Revisar primero los respaldos 5 y 6 indicados arriba. Mantener la versión
   clara para Inicio y la oscurecida para el bloqueo, salvo que el usuario pida
   expresamente que ambas sean idénticas.
4. Verificar el resultado en Inicio y en bloqueo después de asignar las
   imágenes. No cambiar modo de ahorro, AOD, ni componentes del launcher como
   parte de esta recuperación.

El helper fue temporal y no se versiona en este repositorio. Esta nota registra
los respaldos, el diagnóstico y la secuencia validada para que no se repita la
búsqueda desde cero.
