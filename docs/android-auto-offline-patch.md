# Android Auto: barra inferior

Estado al 6 de noviembre de 2026: probado con el teléfono y Desktop Head Unit (DHU) a 800 × 480, incluido un ciclo de apagado y encendido del tile de Android Auto. La barra dejó de verse y la proyección ocupó prácticamente toda la altura. Falta verificar la pantalla física del Suzuki.

El candidato actual se generó desde Android Auto `18.1.164344` (`181164344`). El constructor ya localiza por nombre cuatro dimensiones en `resources.arsc` —`car_rail_height`, `cielo_rail_height`, `floating_rail_space_height` y `rail_height`— y cambia sus valores a 1 dp sin asumir IDs de recurso fijos. Para actualizar Android Auto, reconstruye el candidato desde el `base.apk` instalado y conserva junto a él el manifiesto con los hashes del original y del candidato. Si una futura APK cambia o elimina esos recursos, el constructor se detiene sin crear un candidato.

`tools/android-auto/build-patched-apk.ps1` ejecuta el constructor estructural, alinea y firma el APK privado, verifica la firma y genera el manifiesto. La firma local solo se usa para el montaje privado en Zygote; Android Auto conserva su APK original del sistema. Ni claves ni datos personales se incluyen aquí. Las capturas de DHU pueden contener la ubicación del usuario.

## Aplicación temporal

El tile de Nemotron activa `AndroidAutoRailPatch` al encenderse y limpia el montaje al apagarse. El APK candidato se empaqueta como recurso de Nemotron desde el artefacto versionado y se vuelve a copiar a `/data/local/tmp` antes de cada activación; así, que Android limpie ese directorio ya no deja el parche permanentemente ausente. Nemotron comprueba el SHA-256 del recurso antes de copiarlo, y el controlador `android_auto_rail_control.sh` verifica tanto el original como el candidato antes de montar el APK solo dentro del espacio de montaje de zygote64. El sistema y PackageManager siguen viendo el APK original. Al apagar el tile, se desmontan las instancias heredadas asociadas a ese candidato. Si cambia la versión original, el parche se omite y se usa Android Auto original.

El candidato instalado de la versión actual está en `artifacts/android-auto-rail/android-auto-rail-candidate.apk`; su manifiesto está en `artifacts/android-auto-rail/android-auto-rail-candidate.apk.manifest`. El constructor acepta otra versión cuando el `base.apk` contiene los cuatro recursos dimensionales con esos nombres. El control valida el hash de la base instalada contra el manifiesto antes de montar el candidato, por lo que un candidato viejo no se aplica sobre una actualización nueva.

El montaje es privado al namespace de Zygote y se pierde si Zygote se reinicia.
El módulo KernelSU `nemotron-session-patches` prepara y aplica el candidato
descrito por el manifiesto durante su hook de arranque. El tile sigue pudiendo
encender y apagar el parche en la sesión. Si Android Auto se actualiza y cambia
el APK original, el control omite el montaje hasta reconstruir el candidato
desde la nueva base. El estado y hashes
del arranque se documentan en
[`session-patches-boot-2026-11-22.md`](session-patches-boot-2026-11-22.md).

## Desactivación de emergencia por crash en A54 — 22 de diciembre de 2026

En el Galaxy A54 con Android 16, los intentos cableados con el candidato
montado coincidieron con crashes nativos repetidos de `gearhead:car` en
`EncodingThread`, dentro de `/system/lib64/libstagefright.so` (SIGSEGV, lectura
de `0x550`). Tras restaurar el APK original y renegociar USB, los procesos
`gearhead:car`, `:shared`, `:projection`, `:watchdog` y `:provider` permanecieron
activos durante la observación, sin un nuevo SIGSEGV. Sin embargo,
`mCarModeEnabled` siguió en `false`, así que todavía no se confirma que la
pantalla del auto haya completado la proyección. El parche de rail queda
desactivado en el dispositivo mientras se comprueba el inicio con el APK
original; el candidato no se considera compatible con este firmware mientras
persista ese fallo.

El marcador persistente
`/data/adb/nemotron-session-patches/android-auto-rail.disabled` impide que el
hook KernelSU, el controlador de root o el tile de Nemotron vuelvan a montar
el APK candidato. El tile mantiene su función de congelar/descongelar Android
Auto y de preparar ubicación, Bluetooth, datos y medios, pero deja el APK
original cargado. Para reactivar el candidato en el futuro, primero hay que
resolver el crash en una prueba controlada y retirar explícitamente el
marcador.

## Recuperación del candidato y opciones del tile — 14 de noviembre de 2026

Android limpiaba `/data/local/tmp`, donde el controlador esperaba encontrar el APK parcheado. Nemotron ahora empaqueta el candidato del artefacto versionado, valida su SHA-256, lo extrae a su almacenamiento privado y lo vuelve a copiar al directorio temporal antes de cada activación. El controlador vuelve a validar la huella antes del montaje. La app ocupa unos 35 MB adicionales por llevar este recurso; solo se copia al activar Android Auto.

El cambio de ubicación, Bluetooth, datos móviles y los dos gestos se despacha en un solo proceso root, en paralelo. Cada comando devuelve su propio código; si alguno falla, Nemotron vuelve a intentar las acciones separadas. Las opciones se ejecutan concurrentemente con el montaje o desmontaje del parche para reducir el tiempo total. Al encender, la configuración del puente de medios espera a que el montaje termine, porque el parche reinicia Android Auto. El build Core probado usa `versionCode 9`.

En el A54, Logcat midió el montaje del parche en 1,651 ms al encender; al apagar, el desmontaje/restauración tardó 1,150 ms. En paralelo, los cinco ajustes tardaron 433 ms y el puente de medios 427 ms. Estos son tiempos por tarea y se solapan; no deben sumarse para estimar el tiempo total. Tras el ciclo real desde Quick Settings, el tile quedó apagado y se verificó que Android Auto estaba oculto/detenido y que ubicación, Bluetooth, datos móviles y ambos gestos estaban apagados.

Una instalación normal del APK firmado localmente falló con `INSTALL_FAILED_UPDATE_INCOMPATIBLE` porque Android Auto es una aplicación de sistema firmada por Google. Se restauró el paquete original y su acceso a notificaciones; no repetir la desinstalación para evitar ese control. No modificar `/product/overlay/config/config.xml`: el intento anterior causó fallos de arranque.

Los respaldos privados de los módulos KernelSU y de los datos de Android Auto se encuentran en `Documents/NemotronPrivateBackups/`; no se suben al repositorio. Los APK originales están en `Documents/AndroidAutoOfflinePatch/original-splits/`.


## Waze horizontal framing

Waze's landscape marker position and the reversible Keep map north up adjustment are documented in [waze-android-auto-centering-2026-11-06.md](waze-android-auto-centering-2026-11-06.md). The setting was changed on-device; its physical-head-unit result remains unverified.
