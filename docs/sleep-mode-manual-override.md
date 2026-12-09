# Sleep Mode: horario y restauración de Fit3

## Funcionamiento (26 de octubre de 2026)

Sleep Mode solo se activa automáticamente cada día a las 23:00, usando la zona horaria local. No hay apagado automático por la mañana: el modo avión y Sleep Mode permanecen como están hasta que el usuario los cambie. El apagado manual restaura los ajustes diurnos de Fit3, incluido Always On Display (AOD), y la conectividad del teléfono.

La activación nocturna se reprograma al iniciar Core, después de reiniciar el teléfono, al cambiar la hora o la zona horaria y al actualizar la aplicación. Al programarla también se cancela la antigua alarma de las 08:00 y cualquier reintento antiguo de apagado. El receptor descarta alarmas atrasadas y nunca permite que una alarma programada desactive Sleep Mode. Si falla la activación nocturna, se agenda un solo reintento diez minutos después. Una acción manual nueva cancela ese reintento pendiente.

La acción del tile, el atajo lateral y la activación nocturna ejecutan el cambio mediante el servicio en primer plano de Sleep Mode. La app no usa el estado de la pantalla para inferir que el usuario despertó ni hace cambios automáticos por la mañana.

La entrega real de la alarma de las 23:00 y la sincronización BLE con Fit3 deben confirmarse en el dispositivo después de instalar esta versión; la existencia de la alarma programada no demuestra por sí sola que el reloj haya aceptado el cambio.

Al apagar Sleep Mode, Nemotron restaura AOD, Tocar para activar y Levantar para activar en la Fit3. Este último ajuste es necesario para que la pantalla despierte al levantar la muñeca, además de dejar visible el reloj atenuado en AOD. En Sleep Mode los tres quedan apagados.

Si la Fit3 no confirma los ajustes al apagar Sleep Mode, se agenda una restauración tras 30 segundos, con hasta tres intentos. Solo reenvía los ajustes diurnos y no cambia el modo avión. Activar Sleep Mode cancela el reintento.

La recuperación de Samsung Accessory solo vuelve a mostrar y desbloquear el paquete. No inicia `SAFrameworkService`: el servicio no llama a `startForeground`, por lo que forzarlo como servicio foreground provoca un ANR en Android 16. Galaxy Wearable conserva el ciclo de vida de ese servicio.

## Orca y Termux

Al tocar Orca cuando Termux está congelado, Nemotron la muestra y abre la actividad de terminal con una sola llamada root. No usa Shizuku, no solicita `RUN_COMMAND` y no escribe ni envía texto. El usuario inicia la sesión desde el prompt. El siguiente toque oculta y fuerza el cierre de Termux.
