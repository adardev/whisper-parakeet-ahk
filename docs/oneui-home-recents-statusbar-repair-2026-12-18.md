# One UI Home, Recents y barra de estado — revisión del A54, 18 dic 2026

## Estado encontrado

Hay dos capas diferentes y solo una estaba activa al revisar el A54:

- El APK de One UI Home con sus cambios de Inicio, gestos, barra de estado y
  ajustes de interfaz de Recientes sí estaba montado.
- El reemplazo de Recientes del framework por la `RecentsActivity` de Nemotron
  no estaba activo. El componente efectivo y el Quickstep enlazado eran los de
  Samsung. Por eso el comportamiento de Recientes podía verse distinto al de
  la sesión en que el overlay Nemotron llegó a cambiar el componente.

La evidencia del APK montado fue:

- El APK montado en Zygote y el proceso `com.sec.android.app.launcher` tenían
  SHA-256 `3021a6e55ced80be2e7e5c2e06af945aca811a4094df5f4e0d9550a5d56e76c1`.
- El APK original bajo `/system/priv-app/TouchWizHome_2017` conservaba el hash
  stock `b97823026a11786674f49ab0b763b055a539426e6f1221d5d54a8e93a18d9da1`.
- El componente de Recientes resolvía a
  `com.sec.android.app.launcher/com.android.quickstep.RecentsActivity`, y
  ActivityTaskManager reportaba ese mismo componente.
- SystemUI tenía enlazado
  `com.sec.android.app.launcher/.globalgesture.TouchInteractionService`.
- `policy_control` era `immersive.status=apps,-com.sec.android.app.launcher`,
  que reserva la excepción de barra de estado para One UI Home.
- La consulta de errores recientes de AndroidRuntime no mostró un crash de
  Launcher/Quickstep.

El módulo viejo `nemotron-recents` no aparece entre los módulos activos del
teléfono. El archivo local de respaldo de ese módulo contiene la marca `disable`.
Además, el registro de pruebas anteriores documenta que al seleccionar Nemotron
como Recents, su proceso recibió `SecurityException` por
`MANAGE_ACTIVITY_TASKS` y `READ_FRAME_BUFFER` al registrar el listener de tareas.
Por eso esa sustitución no se ha reactivado: volver a ponerla sin resolver esos
permisos podría hacer que Nemotron se cierre y romper los gestos. El módulo
viejo apuntaba a `com.nemotron.voiceime2`, que ya no está instalado; el Home
actual es `com.sec.android.app.launcher` y el paquete Nemotron instalado es
`com.nemotron.core`.

El candidato `3021a6e5…d17c1` incluye la política persistente de una sola página
de Inicio descrita en
[`oneui-home-first-page-only-2026-12-01.md`](oneui-home-first-page-only-2026-12-01.md).
Esa política conserva los iconos, widgets y dock guardados, y bloquea que
Wearable u otras altas automáticas vuelvan a crear páginas secundarias. El
candidato conserva los ajustes anteriores de interfaz de Recientes, gestos y
barra de estado. No convierte a Nemotron en el componente privilegiado de
Recientes ni reemplaza el APK de Samsung en `/system`.

## Persistencia al reiniciar

El módulo KernelSU del A54 reportaba versión `1.11.2`, código 25. Su
`boot-completed.sh` espera a que Android, Package Manager y el mismo proceso de
Zygote estén estables. Luego copia el candidato incluido en el módulo,
comprueba su SHA-256 y el hash stock de destino, y llama a `oneui-control.sh`
para montar el APK en el namespace de Zygote. El constructor, el instalador,
`hotinstall.sh` y los controladores de montaje deben usar todos el mismo hash
`3021a6e5…d17c1`; ya están sincronizados en esta revisión.

Esto confirma que el APK de One UI Home y la política de barra de estado tienen
un camino de reactivación al arrancar. No demuestra que el overlay Nemotron de
Recientes esté instalado o vaya a activarse; actualmente no lo está. Tampoco se
reinició el teléfono ni se midió el inset visual de la barra de estado en
pantalla durante esta revisión.

## Alcance y recuperación

No se volvió a montar ni a reiniciar One UI Home porque el candidato estaba
activo. No se cambió el overlay de Recientes porque el último intento documentado
falló con permisos protegidos. El ADB inalámbrico se desconectó durante la
inspección; no se hizo ningún cambio adicional en el teléfono. Para comprobar
la capa actual tras un reinicio natural, comparar el hash de Zygote y Launcher
con el candidato, el hash de `/system` con el stock, revisar `policy_control`,
y probar Inicio, la barra, Recientes, Atrás y Quickstep.

Si una futura actualización de One UI Home cambia el APK stock, el controlador
debe rechazar el montaje hasta reconstruir y validar un candidato para esa
versión. No se debe forzar el montaje de un APK parcheado contra una base
diferente.

## Quickstep explícito en el módulo KernelSU

La auditoría en vivo encontró el APK `OneUIQuickstep.apk` bajo
`/product/overlay`, pero PackageManager y OverlayManager no listaban el
paquete. El archivo sí pasó `idmap2 create` y mapeó
`config_recentsComponentName`; faltaba la configuración de OverlayConfig que
lo habilita. En Android 11 y posteriores, un overlay no configurado queda
deshabilitado por defecto.

El módulo ahora incluye `product/overlay/config/config.xml` con el paquete
`com.nemotron.oneuiquickstep.overlay` habilitado e inmutable. El APK se compila
sin atributos estáticos de manifiesto y se instala junto con ese archivo de
configuración desde el constructor y el instalador del módulo. La confirmación
de aplicación requiere un arranque, porque ActivityTaskManager lee el
componente de Recientes al iniciar. El valor seguirá apuntando a Samsung, que
conserva los permisos protegidos de Quickstep.

## Restauración de la barra de estado en carpetas — 20 dic 2026

Al comparar la rama activa con `fix/oneui-home-statusbar-100ms`, apareció una
regresión concreta: el controlador dejó de tratar una carpeta abierta como
parte de Inicio. One UI informa esa animación como estado transitorio, así que
la excepción de barra se quitaba mientras la carpeta seguía abierta. Se
restauró la comprobación `isOpenFolderMode()` tanto en la respuesta inmediata
al cambio de estado como en el callback diferido, conservando el retardo de
100 ms para la pantalla normal de Inicio.

Se reconstruyó desde el APK stock Samsung
`b97823026a11786674f49ab0b763b055a539426e6f1221d5d54a8e93a18d9da1`, se
verificó la firma APK v3 y se guardó el candidato completo en el módulo. Su
SHA-256 es
`595f07cc6d48a5c2bfeb600d30c9ca1c3edb949c6ffb8fc4d083981034d8771b`. Los
controladores de arranque, hotinstall, instalador y constructor del módulo ya
fijan este hash. La compilación del módulo usará por defecto el APK respaldado
en el propio repositorio.

Este candidato todavía no se ha montado en el teléfono: ADB quedó desconectado
después del reinicio que cargaba el registro de Quickstep. No se afirma que la
barra en carpetas ni el arranque nuevo estén validados en el teléfono. Al
reconectar, se debe instalar el candidato en el módulo persistente, reiniciar y
comprobar Inicio, carpeta abierta, Recientes, Atrás y la barra de estado.

## Aplicación verificada — 20 dic 2026

Al reconectar ADB, el candidato `595f07cc…d8771b` ya estaba copiado en el
módulo, el almacén de respaldo y `/data/local/tmp`, pero el
`oneui-control.sh` instalado todavía fijaba el hash anterior
`3021a6e5…d17c1`. El hook de arranque dejó `candidate_changed` y `oneui_failed`,
por lo que One UI Home seguía usando el APK stock.

Se instaló el controlador actualizado, que valida el candidato actual, y se
ejecutó `enable`. `oneui-control.sh status` confirmó el APK stock sin cambios
en `/system`, y el hash `595f07cc…d8771b` tanto en Zygote como en el proceso
`com.sec.android.app.launcher` (PID 5784). Se abrió Recientes con
`KEYCODE_APP_SWITCH`: ActivityTaskManager dejó `RecentsActivity` de Samsung
como actividad superior, `mRecentsComponent` y el UID efectivo siguen siendo
los de Samsung, y SystemUI tiene enlazado su `TouchInteractionService`.

Este estado valida el parche de One UI Home y el Quickstep Samsung que ejecuta
Recientes. El overlay explícito `OneUIQuickstep` todavía no aparece registrado
por OverlayManager; el recurso activo ya resuelve al mismo componente Samsung.
No se activó el overlay experimental de Recientes de Nemotron, cuyo módulo
anterior apunta a un paquete que ya no existe y tuvo fallos de permisos.
