# One UI Home: conservar únicamente la página principal — 1 dic 2026

## Solicitud

Conservar exactamente la página 1 de Inicio que se ve en la referencia
`homescreen-layout.md`. No mostrar en Inicio iconos de otras aplicaciones ni
crear páginas adicionales cuando el launcher refresca su lista de apps. Las
aplicaciones y sus datos permanecen instalados.

## Causa encontrada

`HomeOnly.db` ya tenía una sola página (`item_group` id 3) y contenía los
accesos, carpeta, widgets y dock deseados. Wear no era una fila de esa base;
aparecía por una segunda ruta en memoria. El paquete
`com.samsung.android.app.watchmanager` seguía en la preferencia
`nemotron_launcher/manual_apps`, y `WorkspaceViewModel.u(ItemSupplier, boolean)`
permitía que `AppItem` emitidos por el inventario de aplicaciones usaran esa
preferencia para crear iconos/páginas fuera del layout guardado.

## Cambio

El parche smali generado por
`apps/nemotron-ui/build/patch-oneui-behavior.ps1` ahora descarta los `AppItem`
de esa ruta de inventario antes de que puedan añadirse a las páginas en memoria.
El cambio es general para evitar que cualquier app instalada se cuele después;
no es una lista de paquetes. Los accesos ya guardados en `HomeOnly.db`, widgets,
carpetas, dock y accesos directos explícitos usan sus rutas existentes y no se
reescriben. No se desinstala ni se deshabilita ningún paquete y no se modifica
`HomeOnly.db` para aplicar este arreglo.

## Instalación root

El candidato se reconstruyó desde el APK Samsung original, cuyo SHA-256 es
`b97823026a11786674f49ab0b763b055a539426e6f1221d5d54a8e93a18d9da1`.
Conserva los cambios anteriores de barra de estado, Finder opaco, gestos y
Recientes. El candidato nuevo tiene SHA-256
`7c71ca1225897653b74336e17158b038a3a914b4d9fcec4b86dec6b59ca00bd5` y se usa
solo mediante el montaje de sesión de KernelSU en Zygote; el APK de `/system`
no se reemplaza. Se actualizaron los hashes de validación en los controladores
de activación, instalación rápida, actualización y arranque para que el mismo
candidato vuelva a montarse después de reiniciar.

## Estado aplicado

El candidato `7c71ca12…ca00bd5` quedó activo tanto en Zygote como en el proceso
de One UI Home. Los tres APK —módulo KernelSU, archivo de staging y almacén de
candidatos— tienen el mismo SHA-256. El APK stock de `/system` sigue con el hash
original `b9782302…a18d9da1`. Los controladores de montaje manual y de arranque
usan el hash nuevo.

Después de reiniciar el proceso del launcher, la captura de Inicio mostró el
layout de referencia sin Wear y sin indicador de segunda página. Los iconos,
widgets, carpeta y dock visibles coinciden con la página conservada. No se
modificó la base de datos ni se desinstaló ninguna app.

> Esta primera comprobación fue incompleta: no se copió el WAL de SQLite y la
> captura solo mostraba la página principal. El reporte posterior del usuario
> demostró que la página de Wear seguía guardada. La corrección definitiva y su
> verificación están en la sección siguiente.

## Corrección definitiva tras reaparecer Wear

Al incluir el WAL en la inspección se encontró en `HomeOnly.db` la página
secundaria `item_group` id 7 (`rank=1`) y la fila visible `Wearable`, id 9772,
paquete `com.samsung.android.app.watchmanager`. La política anterior borraba la
base al abrirla, pero no impedía que otro evento de One UI volviera a guardar
esa fila. La preferencia `manual_apps` seguía marcando Wearable y el filtro de
memoria por sí solo no bastaba.

La política nueva crea, una sola vez por base, una lista de IDs correspondiente
a los iconos y carpetas ya presentes en la primera página, el dock y sus
carpetas. En cada apertura elimina páginas secundarias y cualquier icono visible
fuera de esa lista/ubicación. Triggers SQLite bloquean nuevas páginas e
inserciones o movimientos de iconos que no formen parte del layout guardado.
También se limpia la lista de iconos de la base alternativa del cajón; no se
modifican paquetes, permisos ni datos de las aplicaciones. Los widgets y
accesos ya presentes en Inicio se conservan.

El APK corregido tiene SHA-256
`3021a6e55ced80be2e7e5c2e06af945aca811a4094df5f4e0d9550a5d56e76c1` y está
activo en Zygote y One UI Home. Tras reabrir el launcher, `HomeOnly.db` mostró
solo la página id 3; no quedó fila Wearable y están presentes los cuatro
triggers de límite de páginas e iconos. La captura posterior muestra el layout
de referencia sin Wear. El APK original de `/system` sigue intacto.

El candidato de esta revisión fue reemplazado el 20 de diciembre por una
reconstrucción que conserva estas reglas de Inicio y además restaura la barra
de estado al abrir carpetas. El hash nuevo y el estado de activación se anotan
en [`oneui-home-recents-statusbar-repair-2026-12-18.md`](oneui-home-recents-statusbar-repair-2026-12-18.md).
