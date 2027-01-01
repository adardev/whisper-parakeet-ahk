# YouTube Music al apagar la pantalla — 2026-12-31

## Diagnóstico observado

En el Galaxy A54, Nemotron tenía `auto_freeze_enabled=true` y
`auto_freeze_doze=true`. Al apagar la pantalla, el watchdog programa un
congelamiento a los 30 segundos y luego fuerza Doze profundo. YouTube Music no
estaba en la lista de apps congeladas, pero tampoco estaba exenta de Doze. En
la prueba, su sesión seguía en `PLAYING` a los 20 segundos; al siguiente
muestreo, cerca de los 40 segundos, la sesión ya había desaparecido. El registro
de Nemotron solo reportó congelar WhatsApp, mientras Android informó
`mForceIdle=true` y `mState=IDLE`. Esto separa el fallo del `pm hide` de la app:
la restricción que coincidió con la pausa fue el Doze forzado global.

Salt Player mantuvo su sesión de reproducción con la pantalla apagada. Esa
comparación por sí sola no descarta Doze: una pista local o ya almacenada no
depende de la conexión de red como una transmisión de YouTube Music.

## Excepción anterior y causa de la recurrencia

Se añadió el paquete oficial `com.google.android.apps.youtube.music` a la lista
persistente de excepciones de Doze mediante el backend root de Nemotron:

```sh
sh /data/adb/modules/nemotron-session-patches/nemotron-root-actions.sh \
  doze-exempt com.google.android.apps.youtube.music
```

El comando confirmó la entrada y puso el paquete en el bucket `EXEMPTED` (`5`),
pero esa excepción no protegía a YouTube Music de las otras acciones de Nemotron.
El watchdog también escondía `com.google.android.gms` y forzaba Doze para todo
el dispositivo. El historial de salida de YouTube Music muestra repetidas
terminaciones relacionadas con `stop com.google.android.gms due to hiding pkg`;
en la reproducción observada, el sistema también registró la pérdida del dueño
de audio focus cuando empezó el idle profundo. Por eso la whitelist por sí sola
no solucionó el corte.

## Corrección en el watchdog

En el límite de 30 segundos, el watchdog revisa `dumpsys audio` para detectar un
reproductor activo con `USAGE_MEDIA`. Si encuentra reproducción, deja correr el
congelamiento de las demás apps, conserva visible Google Play services y omite
`force-idle` mientras el audio está activo. Cuando no hay reproducción, el
comportamiento de ahorro habitual sigue igual.

La corrección está en `tools/kernelsu/nemotron-session-patches/auto-freeze-watchdog.sh`
y ya se instaló en el módulo KernelSU conectado; el watchdog se reinició y la
versión del dispositivo pasó `sh -n`.

## Prueba de pantalla apagada

El 31 de diciembre de 2026 se inició la prueba con YouTube Music en
`PLAYING(3)` y un `AudioTrack` del UID de YouTube Music en `state:started`. Se
hicieron dos ciclos de pantalla apagada. En el primero, el watchdog detectó el
audio al llegar a los 30 segundos y registró que conservó GMS y omitió
`force-idle`; a los 80 segundos la sesión seguía en `PLAYING`, el `AudioTrack`
seguía `started` y `mForceIdle=false`. En el segundo ciclo, la sesión y el track
siguieron activos durante más de 100 segundos después de apagar la pantalla,
con `mState=ACTIVE` y `mForceIdle=false`. En ambos ciclos se congeló WhatsApp.

La evidencia confirma que el corte de 30 segundos ya no ocurrió durante estas
pruebas y que el ahorro de apps restantes siguió funcionando. Conviene repetir
la comprobación si cambia la versión de YouTube Music o el modo de ahorro.

## Verificación y recuperación

```powershell
adb shell dumpsys deviceidle whitelist | findstr /i "com.google.android.apps.youtube.music"
adb shell am get-standby-bucket com.google.android.apps.youtube.music
adb shell cmd appops get com.google.android.apps.youtube.music RUN_ANY_IN_BACKGROUND
```

La primera orden debe mostrar el paquete en la lista `user`, la segunda debe
devolver `5` y la AppOp de ejecución debe permanecer en `allow` o `default`.
Durante música activa, `dumpsys audio` debe mantener un reproductor de YouTube
Music en `state:started`; el registro del watchdog debe saltarse el Doze forzado.
No hace falta desactivar Doze para todas las aplicaciones cuando no hay audio.
