# Gemini Live directo desde Android Auto

Módulo LSPosed limitado al proceso de Google. Durante una proyección Android
Auto (`CarConnectionState=2`), deja `VOICE_ASSIST` en Gemini normal y redirige
`VOICE_COMMAND` a Gemini Live. Esto permite separar el toque normal del evento
de voz manos libres/mantenido cuando el estéreo los entrega como acciones
distintas. Ya no convierte en Live cualquier pantalla de voz con `triggerType=3`.
Si el teléfono no está proyectando a un auto, ambos eventos siguen el flujo
normal de Google.

La detección usa el proveedor descrito por `CarConnection` de Android for Cars;
no usa el modo UI de auto, que Android Auto no cambia en Android 12 o superior.
Tampoco omite el bloqueo del teléfono. Si el teléfono está bloqueado, la
redirección se cancela.

Google 17.74.18.ve.arm64 en SM-A546E conserva las clases internas necesarias
para construir la ruta de Live (`MainActivity` y
`RobinRouterArgs$FullScreen$ConversationMode`). La acción de voz estándar del
teléfono con proyección desconectada permanece en su flujo normal. El evento
concreto del botón del volante debe validarse con el head unit conectado. Si el
estéreo manda el toque corto y la pulsación larga con el mismo intent, una
modificación en el teléfono no puede distinguir cuánto se sostuvo el botón; en
ese caso hace falta una asignación separada del estéreo. El módulo registra
acción, `triggerType` y estado de proyección en el log de LSPosed.

## Build

```powershell
.\tools\lsposed\gemini-live-direct\build.ps1
```

La salida se guarda en `%TEMP%\GeminiLiveDirect-build\GeminiLiveDirect.apk`.

## Activación

- LSPosed habilitado.
- Módulo habilitado con alcance solo `com.google.android.googlequicksearchbox`.
- Reiniciar Google con `adb shell am force-stop com.google.android.googlequicksearchbox` tras actualizar.

No requiere cambiar la app de Google, Android Auto ni la asignación del asistente.
