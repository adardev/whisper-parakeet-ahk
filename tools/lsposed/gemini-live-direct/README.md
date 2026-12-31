# Gemini Live directo desde Android Auto

Módulo LSPosed limitado al proceso de Google. Durante una proyección Android
Auto (`CarConnectionState=2`), intenta redirigir a Gemini Live eventos
`VOICE_COMMAND`. Una segunda pulsación de ese tipo mientras Live sigue activo cierra
la actividad de Live. El toque corto y el doble toque siguen la ruta normal de
Gemini. Si el teléfono no está proyectando a un auto, el hook no intercepta la
voz.

Se ignoran eventos largos repetidos durante los primeros 3,5 segundos de la
sesión para que una repetición del head unit durante el arranque no cierre Live.
En la pantalla de Live del teléfono, el módulo oculta las barras del sistema en
modo inmersivo para aprovechar el alto disponible.

La detección usa el proveedor descrito por `CarConnection` de Android for Cars;
no usa el modo UI de auto, que Android Auto no cambia en Android 12 o superior.
El bloqueo del teléfono respeta la opción AutoAuth: si está apagada, un evento
de voz con el teléfono bloqueado no abre Live; si está encendida, se conserva
el flujo de autenticación configurado para Live.

Google 17.74.18.ve.arm64 en SM-A546E conserva las clases internas necesarias
para construir la ruta de Live (`MainActivity` y
`RobinRouterArgs$FullScreen$ConversationMode`). En un registro anterior del
A54, se registró `triggerType=14` con `CarConnectionState=2`, pero una prueba
real del botón el 31 de diciembre abrió GhostActivity sin que esa ruta se
ejecutara. `triggerType=14` también aparece al abrir Gemini en el teléfono;
por eso no se redirige, hasta identificar el evento real del volante.
La validación física de toque corto, toque largo,
doble toque y segundo toque con Live activo sigue pendiente de hacer con el
head unit conectado. El módulo registra acción, `triggerType` y estado de
proyección en el log de LSPosed.

Diagnóstico de Android Auto 18.3: `mtf.ac(VoiceSessionConfig)` inicia la sesión
de voz y recibe un identificador entero `f`. El módulo puede registrar ese
identificador en el proceso de Android Auto; se requiere comparar pulsaciones
reales para conocer su significado. También registra los valores numéricos del
evento `CarAssistantEvent` antes de iniciar la sesión. No registra contenido de
voz ni mensajes.
La clase está ofuscada y puede cambiar con una actualización de Android Auto.
En la versión inspeccionada, el registro de analítica de `mtf.G` clasifica los
disparadores 2, 3 y 11 como botón físico y el 1 como toque en el micrófono.
En la sesión real se observaron 3 y 1. Esto identifica su origen general, no
demuestra si una pulsación breve y una larga llegan como eventos distintos.
La versión 2.3 amplía el diagnóstico para registrar los nombres de campos de
los `Bundle` de `CarAssistantEvent` y `VoiceSessionConfig`, junto con sus
valores numéricos y booleanos. Omite texto y contenido serializado. Esto permite
comprobar si la interfaz de coche transmite estado o duración de tecla antes de
redirigir una pulsación física a Live. Si el `Bundle` contiene un `KeyEvent`, el
registro también captura código, acción, repetición, indicador de pulsación
larga y marcas de tiempo; nunca el contenido de voz.

En Google 17.74.18, el proceso de la interfaz de Gemini para el auto incluye
un manejador de evento `openConversationMode`: el flujo de `akxh.invokeSuspend`
envía el evento `akyl.a(akum.m)` mediante `akwo.b`. Es una posible vía nativa
para iniciar Live en la superficie del coche, pero todavía no se ha probado ni
se conoce el objeto receptor vivo. Los nombres son ofuscados y requieren
comprobar la versión antes de usarlos. Esto no demuestra que el botón pueda
distinguir pulsaciones ni que la sesión Live se abra o cierre correctamente.

## Build

```powershell
.\tools\lsposed\gemini-live-direct\build.ps1
```

La salida se guarda en `%TEMP%\GeminiLiveDirect-build\GeminiLiveDirect.apk`.

## Activación

- LSPosed habilitado.
- Módulo habilitado con alcance `com.google.android.googlequicksearchbox` y
  `com.google.android.projection.gearhead` para el diagnóstico del volante.
- Reiniciar Google con `adb shell am force-stop com.google.android.googlequicksearchbox` tras actualizar.

No requiere cambiar la app de Google, Android Auto ni la asignación del asistente.
