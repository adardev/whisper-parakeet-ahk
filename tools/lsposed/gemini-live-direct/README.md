# Gemini Live directo desde Android Auto

Módulo LSPosed limitado al proceso de Google. Cuando la acción Android
`VOICE_ASSIST` llega mientras el proveedor oficial `androidx.car.app.connection`
indica una proyección Android Auto (`CarConnectionState=2`), abre Gemini Live.
Si el teléfono no está proyectando a un auto, la acción sigue su flujo normal.

La detección usa el proveedor descrito por `CarConnection` de Android for Cars;
no usa el modo UI de auto, que Android Auto no cambia en Android 12 o superior.
Tampoco omite el bloqueo del teléfono. Si el teléfono está bloqueado, la
redirección se cancela.

Google 17.74.18.ve.arm64 en SM-A546E conserva las clases internas necesarias
para construir la ruta de Live (`MainActivity` y
`RobinRouterArgs$FullScreen$ConversationMode`). La acción de voz estándar del
teléfono con proyección desconectada permanece en su flujo normal. El botón del
vehículo necesita validación con el head unit conectado.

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
