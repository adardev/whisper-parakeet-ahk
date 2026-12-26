# Parches reactivados al arrancar — 22 nov 2026

El módulo `nemotron-session-patches` vuelve a montar los cambios después de que
Android y KernelSU terminen de iniciar. Los montajes son privados al namespace
de Zygote: Package Manager y los APK originales del sistema conservan sus
firmas y hashes.

## Parches del módulo

| Función | Candidato | SHA-256 | Activación |
|---|---|---|---|
| One UI Home: status bar solo en Inicio y tarjetas de Finder opacas | Home 100 ms | `406a11a4484c338a2fa2419cc9ca9df25668d6ca9070f828ec4f679342e834c5` | Hook de arranque; Finder opaco viene del cambio `4083183` |
| Filtro de apps + bloqueo de DNS privado en Settings | Settings filter v2 | `61274055d41821998cb6e1a840d7d31a63bf6290a7e842bdd532c98d0a9c3f12` | Hook de arranque |
| Samsung Phone: fondo negro del keypad | Dialer fullscreen | `f90284b44047fb60817cb2911fbb3cb1aba9ee009fa272db920827b8793e60e5` | Hook de arranque |
| Android Auto: rail de 1 dp | Android Auto 18.1.164344 | `6e14eb65f4df0293352ed5da478ada2445341b776956746693e75da205d17cd8` | Hook de arranque, solo con la versión original esperada |
| Waze para Android Auto | Candidato v7 | `738db3b2618d47db57a05a3ab69632b9bfdb161c45616795ebe7d79148f6be25` | Hook de arranque solo si APK y hash persistente coinciden con v7 |
| HoneyBoard y SystemUI/fondo | Candidatos conocidos | Hashes fijados en `boot-completed.sh` | Hook de arranque; SystemUI conserva su vigilancia de reversión |
| Política inmersiva activada por Nemotron | `immersive-status-policy.sh` | Estado y valor anterior en `/data/adb/nemotron-session-patches/` | Se reaplica tras el arranque y permite restaurar la política previa |

## Generación Android Auto por estructura — 21 dic 2026

La fila de Android Auto registra el candidato probado originalmente para
18.1.164344. El constructor mantenido ahora resuelve las cuatro dimensiones
por nombre en cada APK base y genera un manifiesto nuevo de hashes. El control
de KernelSU y el tile de Core leen ese manifiesto; por eso no aplican un
candidato de una base anterior y pueden usar un candidato reconstruido tras
actualizar Android Auto. El procedimiento y las verificaciones están en
[`android-auto-offline-patch.md`](android-auto-offline-patch.md).

El APK v7 de Waze se conserva en el almacén persistente de KernelSU. El hook
rechaza cualquier candidato distinto: los experimentos anteriores de templates
que causaban pantalla negra no se vuelven a activar. La ruta directa a navegación
tras elegir destino no está resuelta en v7; este montaje conserva la navegación
normal de Waze, además del mapa/toolbar conocido. El botón de Android Auto y el
puente de media de Nemotron conservan sus funciones existentes.

El puente de media no es un APK de sistema montado por Zygote: está en la APK de
Nemotron y selecciona la sesión activa de Salt Player o YouTube Music. Su acceso
de notificaciones queda guardado por Android. La selección de Waze en Android
Auto también pertenece al host/coche; el mount del APK de Waze no cambia el HOME
ni deshabilita otra aplicación.

## Espera de arranque

El error observado tras el reinicio era una carrera: `sys.boot_completed` ya
valía `1`, pero Zygote estaba reiniciándose y Package Manager todavía no
respondía. Los controladores recibían `no_zygote`, `Can't find service: package`
o una ruta de APK vacía. Ahora el hook espera hasta 180 segundos por tres
comprobaciones consecutivas del mismo PID de Zygote, namespace montable, servicio
Package Manager disponible y `pm path` del launcher coincidente con el destino
stock. Después prepara cada candidato por SHA-256 y ejecuta cada controlador.
La espera es acotada y no reinicia el dispositivo.

Los fallos de un candidato se registran con su nombre en
`/data/local/tmp/nemotron-session-patches.log`; un candidato inválido se omite
sin tocar `/system`. No se reinició el A54 para validar el nuevo arranque. La
revisión local encontró el ADB desconectado al preparar esta versión, así que el
paquete documenta el estado de arranque; la carga del módulo actualizado en el
teléfono necesita que KernelSU reciba esta versión del módulo.

## Recuperación de Settings y Samsung Dialer — 26 dic 2026

La auditoría encontró ambos APK originales visibles dentro del namespace de
Zygote, aunque los candidatos persistentes estaban intactos. El log del módulo
registraba fallos `no_zygote` en arranques previos. Se reactivaron los montajes
con los controladores existentes y se confirmó el hash esperado en Zygote para
Settings (`61274055…`) y Samsung Dialer (`f90284b4…`).

`session-mount-watchdog.sh` ahora vigila cambios del PID de Zygote y, una vez
que Package Manager y ambas rutas de sistema estén estables, consulta el estado
de esos dos montajes y reaplica solo el que falte. Así cubre tanto el arranque
como reinicios posteriores de Zygote. El servicio de Samsung Dialer se
reinicializa únicamente cuando realmente hay que volver a montar el candidato.

## Waze late_start hook repair

El 22 de noviembre, la auditoría del A54 encontró el APK v7 y su hash en el
almacén persistente, pero no encontró `waze-control.sh` ni `service.sh` en el
módulo activo. Por eso el montaje que se había hecho durante una sesión ADB no
se reconstruía automáticamente al iniciar. Se instaló `service.sh` como hook
late_start de KernelSU: espera a Zygote y Package Manager, valida el APK v7 y
monta Waze sin detenerlo si ya está abierto. El montaje de esta sesión se
verificó por hash en Zygote; el proceso Waze que ya estaba conectado a Android
Auto no se reinició y conserva el código que cargó al arrancar. El próximo
proceso Waze nuevo hereda el patch. No se reinició el teléfono.
