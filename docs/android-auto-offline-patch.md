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

## Android Auto 18.3.665024 and rail candidate — 22 December 2026

Android Auto was updated from `18.2.664664-release` to `18.3.665024-release`
using the full Google-signed arm64 bundle for Android 12L+. The first APK
download contained only the base; Package Manager rejected it with
`INSTALL_FAILED_MISSING_SPLIT` and left the existing installation intact. The
complete bundle was then installed with `adb install-multiple -r` using
`base.apk`, `split_config.arm64_v8a.apk`, `split_config.en.apk`, and
`split_config.xxhdpi.apk`, preserving app data. All four APKs use Google's
signing certificate SHA-256
`1ca8dcc0bed3cbd872d2cb791200c0292ca9975768a82d676b8b424fb65b5295`.

The APKMirror bundle SHA-256 is
`70a8da2c656f43ad5b9d05aba67a4782ae2a26941f3b1efa947ba9847e535bb8`. The
installed `base.apk` is `ab5800c301beb51c75490fd9b3b2379215cf3c8a479b472d9e8e6b3642f43d10`.
The four rail dimensions were rebuilt from that exact base. The locally signed
candidate SHA-256 is
`ea225cc0c350841d2605ff2366c6ec124b158c47d915589e273972a1872a742f`. The
KernelSU controller verified the official base remains in Package Manager and
Zygote sees exactly the patched candidate. Its boot hook continues to apply
this candidate. No video resolution or related display parameter was changed.

The previous 18.2 APK splits were backed up locally, along with the existing
private KernelSU module and Android Auto data backups. Those backups and APKs
remain off GitHub. The 18.3 installation and Zygote mount are verified, but the
physical Suzuki connection still needs to be retested on this version. The
latest available tombstone is from the previous 18.2 test and records the
`EncodingThread` SIGSEGV in `libstagefright.so`; there is not yet evidence that
18.3 fixes it. Keep ADB wireless connected while reproducing the issue in the
car and capture Logcat before disconnecting.

Source bundle: [Android Auto 18.3.665024 on APKMirror](https://www.apkmirror.com/apk/google-inc/android-auto/android-auto-18-3-6650-release/android-auto-18-3-665024-release-2-android-apk-download/).

## Waze dark map in Android Auto — 23 December 2026

Waze's phone setting already read `Dark mode: On`, and Android's global night
mode was locked to dark, but the map projected by Android Auto still appeared
in light mode. Android Auto supplies its own day/night signal to projected car
apps, so the Waze phone preference alone did not fix this path.

The structural Waze builder now forces dark mode only at Waze's two
`CarContext.isDarkMode()` consumers. It preserves the existing Android Auto
toolbar and initial-map behavior, and does not change Waze's phone UI or other
projected apps. The builder requires exactly two matching consumers so a future
Waze update fails closed if this code path moves.

Built from the installed Waze 5.30.0.0 base (`7c72ea9beae7a79277fd6cc8e050aedfb307fbbfd3d734e4ad8c5acdd5215655`).
Candidate SHA-256: `c792340f3c39d186b897c7b31d350b89e310e5fdb816d00a070cd3748d3e2960`.
The candidate signature verified; KernelSU mounted the candidate in Zygote
and verified the expected hash. Waze launched on the phone without a fatal
exception. The Android Auto rail candidate also remains mounted and its hash
matches the expected 18.3 candidate.

The Suzuki was not connected during this verification (`mCarModeEnabled=false`),
so the projected map's dark appearance still needs a visual check on the head
unit. A local backup of the previous Waze candidate was saved outside the
repository under `Documents/NemotronPrivateBackups/`.

### A54 recheck — 31 December 2026

The global night setting remained locked (`mNightMode=2`,
`mNightModeLocked=true`), but the live Waze status showed the stock APK hash in
Zygote instead of the candidate hash. This explains why the projected Waze map
could return to light mode even though the phone setting was still dark. The
verified candidate was re-enabled and the status command then reported the
candidate hash in Zygote:

```sh
sh /data/adb/modules/nemotron-session-patches/waze-control.sh status
sh /data/adb/modules/nemotron-session-patches/waze-control.sh enable
sh /data/adb/modules/nemotron-session-patches/waze-control.sh status
```

Expected candidate hash:
`c792340f3c39d186b897c7b31d350b89e310e5fdb816d00a070cd3748d3e2960`.
The final `status` must show this value for both `zygote` and `expected`; if it
shows the stock hash, `enable` restores the verified Waze-only dark-mode patch.
`enable` force-stops Waze so the next launch uses the mounted candidate. This
patch only controls Waze's projected Android Auto UI; it does not change Google
Maps or the Android Auto host theme. The dark map still needs visual
confirmation on the Suzuki head unit.

## Reconnect loop with microG — 22 December 2026

The phone's saved KernelSU state shows Noogle microG Catfish active instead of
Google Play Services. The AA 18.3 update was installed from the shell with
`adb install-multiple -r`; it was not installed through Aurora's Root
installer. The Android Auto package version and installer attribution have
not been re-read from the live phone after that update.

There is a closely matching public Android Auto failure on Android 15: the USB
projection handshake completes, then `gearhead:car` dies because Android Auto
does not have `MODIFY_PHONE_STATE` when it calls Bluetooth's
`setConnectionPolicy`. The reported fix requires checking the
`SYSTEM_AUTOMOTIVE_PROJECTION` role permission path; adding a
`privapp-permissions` entry alone did not grant that role-managed permission
on the reporter's Lineage build. This is a useful lead, not yet the confirmed
cause on the A54. The last saved A54 tombstone instead reports a native
`EncodingThread` SIGSEGV in Samsung `libstagefright.so`, so the signatures do
not match. See [LineageOS issue 546](https://github.com/lineageos/issues/issues/546)
and the [Android Auto 4 microG Android 16 fork](https://github.com/l0rdg3x/aa4mg).

The upstream Android 16 setup thread also documents an installation-path
failure: reinstalling Android Auto with Aurora's **Root installer** worked
after the **Aurora Services** method failed. Since this phone's current 18.3
bundle was installed by ADB, re-installing it with the Root installer is the
first reversible app-side correction to try before replacing any system
components. Aurora documents that Root installer records the Play Store as the
installation source; see [aa4mg issue 48](https://github.com/sn-00-x/aa4mg/issues/48)
and [Aurora's installer FAQ](https://auroraoss.gitbook.io/wiki/troubleshooting-and-faqs/faqs/aurora-store).

An A16 support payload was assembled privately from l0rdg3x/aa4mg commit
`b5772dabf89ac91adba0e6a3a8564acffe067b24`: Android Auto system stub,
privileged-permission allowlist, and overlay only. Optional Maps, TTS, Search,
and XLauncher packages are excluded. The source reports an A16 device test on
KernelSU-Next; this Galaxy uses KernelSU plus MetaOverlayFS, so this payload is
still an uninstalled candidate, not a verified fix. It must first be compared
against the Samsung stub and permissions already present on the phone to avoid
replacing a newer system stub unnecessarily.

Next device pass, once ADB authorizes this PC: read the installed AA version
and installer source, the `SYSTEM_AUTOMOTIVE_PROJECTION` role holder, the
effective `MODIFY_PHONE_STATE` grant, the existing system stub/allowlist, and
the fresh crash log. The read-only capture is automated by
`tools/android-auto/inspect-connected-phone.ps1`; its output contains device
logs and remains in the private backup directory. Apply the A16 compatibility
overlay only if those checks show the permission gap; then install the signed AA split bundle with the
Root-installer/Play-installer attribution expected by the microG setup and
reproduce on the Suzuki while capturing logcat. If the `EncodingThread`
SIGSEGV remains, preserve its new tombstone and isolate the Samsung encoder
path. Do not change the negotiated video resolution or flash firmware as part
of this sequence.

ADB currently reports an `unauthorized` transport, so no on-device changes
were made during this pass. The private candidate and phone backups remain
outside GitHub. Do not disable/remove an Android Auto system-stub module while
an AA update is installed; the upstream A16 module warns that this can prevent
boot.
