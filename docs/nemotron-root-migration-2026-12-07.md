# Migración de funciones de Nemotron a KernelSU — 7 dic 2026

## Objetivo

Trasladar a módulos KernelSU las automatizaciones y cambios de sistema que hoy
se ejecutan desde Nemotron Core. Conservar las superficies Android que el
sistema exige, como InputMethodService, Quick Settings TileService, pantallas y
servicios de Android Auto. Nemotron puede quedar como interfaz; KernelSU debe
ser dueño de la ejecución privilegiada y de la persistencia tras reinicios.

## Instalación única desde KernelSU

`build-update.ps1 -CoreApk <apk> -Aapt2 <aapt2>` incorpora Nemotron Core al ZIP
del módulo. El empaquetador comprueba que el APK tenga el identificador
`com.nemotron.core`. En el teléfono, el módulo comprueba su hash y pide a
Package Manager que lo instale o actualice. Si coincide con el que ya está
instalado, omite la instalación. Android conserva el UID y los datos del
paquete en una actualización con la misma firma. En un teléfono recién
restablecido, siguen aplicando la autorización de KernelSU y la configuración
de permisos y tiles de Android.

El APK incluido registra los tiles y servicios que usa Android, además de
ejecutar la lógica que requiere sus API, como el intercambio Bluetooth con
Fit3. El botón de acción del módulo en KernelSU abre la configuración de
Nemotron. El módulo contiene los comandos de sistema y los parches de arranque.
El controlador `core-launcher.sh hide` permite quitar la entrada del cajón
de apps si se prefiere abrir los ajustes desde KernelSU. También desactiva el
acceso directo que otras apps hagan a ese alias. `core-launcher.sh show`
restaura el estado que declara el APK.
Desactivar o quitar el módulo no borra el APK ni los datos de Nemotron.

### Nemotron 1.11.1 en el Galaxy A54

El módulo puede incluir los candidatos de SystemUI, HoneyBoard y Waze con
`-SystemUiCandidateApk`, `-KeyboardCandidateApk` y `-WazeCandidateApk`. El
controlador de Waze selecciona el candidato a partir del hash del APK original.
Para Waze 5.28.5.0, el constructor sustituye `classes5.dex` en una copia
del APK original. Así se conservan los recursos con nombres que solo
difieren en mayúsculas y minúsculas, incluso si se compila en Windows.
`service.sh` realiza la activación de Waze durante el arranque.

SystemUI conserva la marca de fallo si el proceso no se estabiliza. Para una
prueba dirigida, el modo `systemui-only` del hook de arranque comprueba la
versión, monta el candidato y espera al nuevo proceso. Si no confirma el
arranque, el watchdog intenta restaurar el original. En el A54, la prueba
dirigida de las 19:15 confirmó el montaje y el nuevo proceso de SystemUI.
Después del reinicio, KernelSU confirmó la 1.11.1 activa. El registro de las
19:24 confirmó tanto el montaje de SystemUI como el de Waze. Waze abrió
`MainActivity` en el teléfono y su proceso vio el hash del candidato.

La prueba de proyección con Desktop Head Unit 2.0 conectó por ADB, pero
Android Auto rechazó la asociación de esa consola antes de abrir Waze.
El modo USB directo de la consola tampoco reconoció el A54. Queda probar
la interfaz de Waze con una conexión de Android Auto que acepte la
asociación.

Desktop Head Unit 2.1 reprodujo el rechazo de asociación
(`CAR_CONNECTION_CDM_REJECTED_INVALID_ASSOCIATION`) con el APK original
de Android Auto y con el parche de la barra activo. La prueba llegó al
transporte ADB, pero no al servicio de Waze. Se restauró el parche de la
barra y se cerraron el servidor de prueba y el túnel ADB.

En la prueba de la 1.11.1, WindowManager asignó el fondo a la pantalla de
bloqueo con el ahorro máximo activo. En la misma versión, la Fit3 confirmó
el apagado de AOD al activar Sleep Mode, pero devolvió GATT 129 durante la
suscripción al salir y GATT 133 al iniciar otra conexión. La 1.11.2 permite
un solo reintento inmediato con una conexión GATT nueva para esos dos fallos.
Ambas conexiones comparten un límite de 40 segundos. La aplicación sigue
leyendo el estado dos veces antes de darlo por aplicado.

## Funciones migradas

### DNS privado

- SecSettings candidato v2 oculta `PrivateDnsPreferenceController` en Ajustes.
- `dns-enforcer.sh` fija `private_dns_mode=hostname` y
  `private_dns_specifier=b1ed39.dns.nextdns.io` en el hook de arranque del
  módulo.
- El mismo script se ejecuta desde `hotinstall.sh`.
- El observador de contenido `DnsEnforcer` se retiró de Nemotron Core para que
  KernelSU sea el responsable del ajuste.
- El APK original de SecSettings permanece intacto; el montaje de Zygote es
  reversible con `settings-app-filter-control.sh disable`.
- Candidato: `artifacts/kernelsu/settings-app-filter/SecSettings-private-dns-lock-v2.apk`.

### Política de barra de estado inmersiva

- `immersive-status-policy.sh` es ahora dueño de habilitar, aplicar y revertir
  `policy_control`.
- Conserva en `/data/adb/nemotron-session-patches/` la política anterior y el
  estado habilitado. La copia inicial migra el respaldo que Nemotron guardaba
  en sus preferencias, una sola vez.
- El hook de arranque vuelve a aplicar el valor de Inicio visible si el modo
  quedó habilitado.
- El control de Ajustes de Nemotron llama al script con root; ya no modifica
  `Settings.Global` ni conserva el respaldo de la política dentro de la app.
- El componente One UI Home parcheado sigue gestionando su presentación; su
  comportamiento visual no se cambió en esta migración.

### AutoFreeze: app-ops, batería y Doze

- `nemotron-root-actions.sh` centraliza ahora en el módulo KernelSU la captura
  y restauración verificadas de `RUN_ANY_IN_BACKGROUND`,
  `RUN_IN_BACKGROUND` y el standby bucket, además de las órdenes Doze
  (`force-idle`, `unforce` y whitelist). También es dueño de las acciones de
  NFC, No molestar, bloqueo de pantalla, gestos de doble toque, Bluetooth,
  modo avión, Ahorro de energía, permisos de listeners multimedia y los cinco
  ajustes agrupados del tile Android Auto.
- El inicio y cierre del ahorro durante un entrenamiento guardan el estado
  original en `/data/adb/nemotron-session-patches/` para que sobreviva a una
  terminación de Nemotron. El hook de arranque también restaura el estado si el
  teléfono reinicia durante una sesión; la app conserva las claves de
  notificación para reconciliar los eventos al reconectar el listener.
- `RootShellManager` invoca esas acciones del módulo y valida las respuestas
  estructuradas antes de dar por completada una operación.
- La reparación de permisos Health Connect que Samsung Health declara
  (`android.permission.health.*`) se ejecuta con `pm grant` desde el módulo y
  se verifica leyendo `dumpsys package`. Nemotron conserva la coordinación del
  tile y solo cierra la pantalla del controlador si detecta que quedó al frente.
- El receptor Android conserva únicamente los eventos `SCREEN_OFF` y
  `SCREEN_ON`, el retardo de 30 segundos, los reintentos y la comprobación de
  Android Auto. Android necesita ese puente de eventos; no se añadió un bucle
  de sondeo permanente al módulo.
- La lista de apps y servicios sigue siendo configuración de Nemotron. El
  cambio por lote y las operaciones de ocultar/mostrar, habilitar, detener y
  reactivar paquetes ya se ejecutan en el módulo. La app conserva la protección
  del teclado (captura/restauración de IME), verifica resultados y mantiene los
  reintentos. El inventario de servicios activos y la decisión de no detener
  servicios enlazados siguen en Android; el comando `am stopservice` ya se
  ejecuta mediante el módulo.
- El paquete del módulo sube a 1.10.2 e incluye las acciones de Health Connect
  y Fit3 en su
  instalación de actualización, sin reiniciar.
- Los callbacks de TileService siguen dentro de Android; solo delegan las
  operaciones privilegiadas al controlador del módulo.
- El tile Fit3 conserva en Android el estado Bluetooth, callbacks GATT,
  timeouts y confirmación de conexión. Las órdenes Samsung para solicitar
  capacidad Health Connect, iniciar HostManager, conectar/desconectar y
  ceder/restaurar Samsung Accessory ahora son acciones explícitas del módulo;
  no se acepta un componente arbitrario desde la app.
- La consulta/cambio del rol de asistente, la detección de procesos de Android
  Auto y la comprobación genérica de proceso también pasan por acciones
  validadas del módulo. Nemotron conserva la interfaz y valida el resultado.
- Samsung Health todavía entrega la señal de entrenamiento mediante su
  notificación Android; el módulo root ya lee y cambia `low_power`. Android Auto
  habilita y verifica sus listeners multimedia mediante el mismo controlador.

## Mapa de componentes

| Grupo | Componentes actuales | Plan de migración |
|---|---|---|
| Parches APK persistentes | One UI Home, HoneyBoard, SecSettings, Samsung Phone, Android Auto, Waze y Fit3 Plugin | Mantener los controladores y montajes en `tools/kernelsu/nemotron-session-patches`; verifican hashes y conservan reversión. |
| Automatizaciones root | AutoFreeze, DNS, modo inmersivo, programación de modo avión, modo nocturno/AOD Fit3, ahorro durante entrenamientos, detección y arranque de Android Auto | DNS e inmersivo usan backends KernelSU; AutoFreeze ya delega Doze, políticas de batería y cambios PM; entrenamiento, Fit3 y Android Auto delegan órdenes privilegiadas al módulo. Migrar estado/reconciliación restantes sin perder los puentes Android. |
| Integraciones de framework | Tiles QS, IME de dictado, servicios de accesibilidad/interacción, Android Auto MediaBrowser/MediaSession | Mantener componentes Android mínimos como puente. Un script shell no puede registrarlos como TileService, teclado o servicio multimedia. |
| Funciones con UI o datos protegidos | Configuración, selectores de apps, chat/asistente, credenciales de Health/Firebase, lectura de Health y Uber | Mantener interfaz y permisos Android; mover las operaciones root y tareas de sistema al módulo cuando no requieran las APIs privadas de la app. |

## Orden de trabajo

1. DNS privado y política inmersiva: migrados al módulo y conectados al arranque.
2. AutoFreeze: backend de Doze y políticas de batería migrado; siguen en Android
   el receptor de eventos y las operaciones de paquetes/servicios.
3. Automatizaciones de sistema restantes: inventariar dueño del estado, disparador,
   reversión y dependencias de cada una; migrar una por una al módulo.
4. Mantener TileService/IME/Android Auto como puentes delgados cuando Android
   requiera un componente instalado, sin duplicar la lógica privilegiada.
5. Retirar del Core únicamente cada backend cuya versión KernelSU esté
   instalada y cuya activación tras reinicio haya quedado documentada.

## Estado operativo de DNS

La opción ya no aparece en `Settings > Connections > More connection settings`.
El valor del sistema sigue siendo `hostname / b1ed39.dns.nextdns.io`. El
controlador de Settings informa el hash original y el hash montado; la APK
original continúa sin cambios.
