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

## Corrección aplicada

Se añadió el paquete oficial `com.google.android.apps.youtube.music` a la lista
persistente de excepciones de Doze mediante el backend root de Nemotron:

```sh
sh /data/adb/modules/nemotron-session-patches/nemotron-root-actions.sh \
  doze-exempt com.google.android.apps.youtube.music
```

El comando confirmó la entrada y puso el paquete en el bucket `EXEMPTED` (`5`).
La política general de Auto Freeze y Doze permanece activa para el resto de
apps. La excepción quedó aplicada en el dispositivo; todavía falta repetir la
prueba de reproducción después de esta corrección para confirmar el resultado
final de extremo a extremo.

## Verificación y recuperación

```powershell
adb shell dumpsys deviceidle whitelist | findstr /i "com.google.android.apps.youtube.music"
adb shell am get-standby-bucket com.google.android.apps.youtube.music
adb shell cmd appops get com.google.android.apps.youtube.music RUN_ANY_IN_BACKGROUND
```

La primera orden debe mostrar el paquete en la lista `user`, la segunda debe
devolver `5` y la AppOp de ejecución debe permanecer en `allow` o `default`.
Si la excepción desaparece después de restaurar datos del sistema, se puede
volver a aplicar con el comando root anterior. No hace falta desactivar Doze
para todas las aplicaciones.
