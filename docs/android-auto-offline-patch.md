# Android Auto: barra inferior

Estado al 6 de noviembre de 2026: probado con el teléfono y Desktop Head Unit (DHU) a 800 × 480, incluido un ciclo de apagado y encendido del tile de Android Auto. La barra dejó de verse y la proyección ocupó prácticamente toda la altura. Falta verificar la pantalla física del Suzuki.

El candidato actual se generó desde Android Auto estable `18.2.664664` (`182664664`). El constructor localiza por nombre cuatro dimensiones en `resources.arsc` —`car_rail_height`, `cielo_rail_height`, `floating_rail_space_height` y `rail_height`— y cambia sus valores a 1 dp sin asumir IDs de recurso fijos. Para actualizar Android Auto, reconstruye el candidato desde el `base.apk` instalado y conserva junto a él el manifiesto con los hashes del original y del candidato. Si una futura APK cambia o elimina esos recursos, el constructor se detiene sin crear un candidato.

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

## Crash nativo y cambio a versión estable — 22 de diciembre de 2026

En el Galaxy A54 con Android 16, `18.1.164344-release.daily` registró crashes
nativos repetidos de `gearhead:car` en `EncodingThread`, dentro de
`/system/lib64/libstagefright.so` (SIGSEGV por lectura nula en `0x550`). El
mismo fallo apareció con el montaje de la barra activo y desmontado, así que
los registros no lo atribuyen únicamente al parche Zygote. La preferencia de
resolución quedó restaurada en el valor predeterminado (`none`: negociar entre
el auto y el teléfono); no se dejó una resolución manual.

La daily se actualizó a la versión estable `18.2.664664-release` con el XAPK
completo, instalando el base y los splits coincidentes para arm64, inglés y
xxhdpi mediante `adb install-multiple -r`. Se preservaron los datos de
Android Auto. Se comprobó que todos los APK del XAPK usan el certificado de
Google SHA-256
`1ca8dcc0bed3cbd872d2cb791200c0292ca9975768a82d676b8b424fb65b5295`. El SHA-256
del XAPK descargado fue
`2c88eb5fe48bdc1fe97f4c2add29099c6a7c9efa69c28c2afb33f4e0b9dc9e8a`.

Se reconstruyó el candidato para ese `base.apk`. El control de KernelSU
verificó el hash original `ef1c38a2a40a0327f9ae4f90cc4d2d7a66da93d37f5c3e642fa6122cb5f3bda7`,
el candidato `9557e41efeba291a752af60631a1fb296e25b657fe91c040c2bfe005bc680511`
y reportó el montaje activo en Zygote. El hook de arranque sigue habilitado y
el marcador `android-auto-rail.disabled` no existe. La proyección del Suzuki
no se ha comprobado después de esta actualización: al terminar la instalación
el teléfono reportó `mtp,adb`, sin el auto conectado. Por ello, el cambio de
versión y la aplicación del parche están verificados, pero la recuperación del
video en pantalla física queda pendiente de conexión al vehículo.

La fuente del XAPK fue [Android Auto en APKPure](https://apkpure.net/android-auto/com.google.android.projection.gearhead/download),
versión `18.2.664664` (`versionCode 182664664`). El enlace de descarga por
versión es `https://d.apkpure.net/b/XAPK/com.google.android.projection.gearhead?versionCode=182664664`.

## Reprueba física en Suzuki: sigue el crash nativo — 22 de diciembre de 2026

Después de conectar el Suzuki con `18.2.664664-release`, el teléfono recibió
`USB_ACCESSORY_ATTACHED` y Android Auto arrancó. Luego se repitieron las
notificaciones de conexión/desconexión y el auto no mostró la proyección.
`com.google.android.projection.gearhead:car` terminó tres veces en menos de 25
segundos. El tombstone más reciente registra `SIGSEGV` por lectura de puntero
nulo (`fault addr 0x550`) en `EncodingThread`, dentro de
`/system/lib64/libstagefright.so` (BuildId
`53064f3eea1e53aaa69b21ad83772035`). El proceso `:projection` terminó después
del proceso `:car`. La secuencia coincide con reintentos de AOA/proyección tras
la caída; no demuestra que el cable cause el crash inicial.

El mismo fallo se observó con Android Auto estable 18.2 y con la barra montada
y desmontada en pruebas anteriores. Por tanto, el parche de barra no queda
identificado como causa. La resolución siguió en `none`; no se cambió ninguna
resolución ni configuración de pantalla. ADB volvió a `mtp,adb` después del
ciclo.

**Estado: Android Auto todavía no funciona en el Suzuki.** Actualizar la APK y
el parche Zygote no reparó el encoder nativo. El crash ocurre en la biblioteca
multimedia del firmware Samsung/Android; no se ha identificado una reparación
de aplicación que sea segura y probada.

La comprobación del teléfono confirmó root efectivo de KernelSU y módulos
Nemotron habilitados, pero `ro.boot.flash.locked=1` y
`ro.boot.verifiedbootstate=green`. El firmware TPA más reciente listado para
SM-A546E es `A546EXXSOGZK2`, Android 17, revisión de bootloader O (24), frente
a la J actual. Subir a esa revisión activa la protección anti-rollback: no se
debe asumir que se podrá volver a J ni que KernelSU y sus montajes sobrevivirán
a la actualización. El build TPA aparece en
[SamFW](https://samfw.com/firmware/SM-A546E/TPA) y sus datos de Android y parche
en [SamMobile](https://www.sammobile.com/samsung/galaxy-a54-5g/firmware/SM-A546E/TPA/download/A546EXXSOGZK2/2232635/).
No se flasheó firmware. Cualquier cambio queda pendiente de preservar una ruta
de recuperación de root/parches y de autorización explícita, porque elevar la
revisión de bootloader no es reversible a la versión J instalada.

Para probar primero una reparación del sistema sin cambiar Android 16, TPA
también tiene `A546EXXSNFZJ3` (One UI 8.5, parche 2026-10-05, bootloader N/23),
con archivos publicados desde Samsung Cloud Server. Es el candidato de menor
salto de versión: actualiza los componentes de sistema que incluyen
`libstagefright`, pero **no hay evidencia pública de que corrija este SIGSEGV**.
También eleva el anti-rollback de J a N y el root actual depende de DFRoot +
KernelSU LKM con bootloader bloqueado. No se puede garantizar que DFRoot vuelva
a cargar el root ni que los parches montados se reactiven después del upgrade.
Detalles del build exacto: [TPA A546EXXSNFZJ3 en SamFW](https://samfw.com/firmware/SM-A546E/TPA/A546EXXSNFZJ3) y [registro de actualización Samsung](https://doc.samsungmobile.com/SM-A546E/026385230317/eng.html).

## Recuperación del candidato y opciones del tile — 14 de noviembre de 2026

Android limpiaba `/data/local/tmp`, donde el controlador esperaba encontrar el APK parcheado. Nemotron ahora empaqueta el candidato del artefacto versionado, valida su SHA-256, lo extrae a su almacenamiento privado y lo vuelve a copiar al directorio temporal antes de cada activación. El controlador vuelve a validar la huella antes del montaje. La app ocupa unos 35 MB adicionales por llevar este recurso; solo se copia al activar Android Auto.

El cambio de ubicación, Bluetooth, datos móviles y los dos gestos se despacha en un solo proceso root, en paralelo. Cada comando devuelve su propio código; si alguno falla, Nemotron vuelve a intentar las acciones separadas. Las opciones se ejecutan concurrentemente con el montaje o desmontaje del parche para reducir el tiempo total. Al encender, la configuración del puente de medios espera a que el montaje termine, porque el parche reinicia Android Auto. El build Core probado usa `versionCode 9`.

En el A54, Logcat midió el montaje del parche en 1,651 ms al encender; al apagar, el desmontaje/restauración tardó 1,150 ms. En paralelo, los cinco ajustes tardaron 433 ms y el puente de medios 427 ms. Estos son tiempos por tarea y se solapan; no deben sumarse para estimar el tiempo total. Tras el ciclo real desde Quick Settings, el tile quedó apagado y se verificó que Android Auto estaba oculto/detenido y que ubicación, Bluetooth, datos móviles y ambos gestos estaban apagados.

Una instalación normal del APK firmado localmente falló con `INSTALL_FAILED_UPDATE_INCOMPATIBLE` porque Android Auto es una aplicación de sistema firmada por Google. Se restauró el paquete original y su acceso a notificaciones; no repetir la desinstalación para evitar ese control. No modificar `/product/overlay/config/config.xml`: el intento anterior causó fallos de arranque.

Los respaldos privados de los módulos KernelSU y de los datos de Android Auto se encuentran en `Documents/NemotronPrivateBackups/`; no se suben al repositorio. Los APK originales están en `Documents/AndroidAutoOfflinePatch/original-splits/`.


## Waze horizontal framing

Waze's landscape marker position and the reversible Keep map north up adjustment are documented in [waze-android-auto-centering-2026-11-06.md](waze-android-auto-centering-2026-11-06.md). The setting was changed on-device; its physical-head-unit result remains unverified.
