# Android Auto: estado de reparación, 18 de diciembre de 2026

El usuario quiere controlar Android Auto con su tile: Bluetooth por sí solo no
debe encenderlo y el cable debe iniciar la proyección con el tile encendido.
La prueba de proyección real requiere el coche y un cable de datos conectados.

## Lo observado

* `CarDetector` considera cualquier dispositivo A2DP como coche. La preferencia
  `auto_android_auto_enabled` usaba `true` por defecto y no estaba presente en
  el teléfono, por lo que se podía descongelar Android Auto automáticamente.
  Se guardó `false` en los ajustes del teléfono y se reinició Nemotron. Hay un
  respaldo de la configuración anterior en
  `/data/adb/nemotron-aa-prefs-before-20261218.xml`; es privado.
* El tile descongela y quita el estado detenido de Android Auto, pero después
  el control del overlay de su barra hace `am force-stop`. El método de puesta
  a punto multimedia no quitaba ese estado detenido de nuevo. Esto puede hacer
  que la app no reciba el evento USB; no demuestra que sea la única causa del
  fallo en el coche. En el código local se agregó `unstopApp` después de aplicar
  el overlay y se limitó la preparación automática al tile encendido.
* En la inspección, Android Auto 18.1.164344 estaba habilitado y sin force-stop;
  Android no reportó accesorio USB ni host conectado. No hubo prueba del cable
  o de la pantalla del vehículo. El teléfono usa microG; no se ha atribuido el
  fallo a microG.
* Tras la autorización del usuario se compiló Core y se instaló la APK con la
  misma firma, SHA-256 `d5021b35d85cc9e7a0675aee0ce6316a30bdeecd6acb0a8a7501b939101d0a5a`.
  Se actualizó el APK y manifiesto del módulo y `core-package.sh` confirmó que
  coincidían. El APK instalado anterior y el payload anterior del módulo se
  guardaron en `/data/adb/nemotron-aa-recovery-20261218/`. La prueba del tile
  con restauración de radios se inició mediante
  `/data/local/tmp/nemotron-aa-tile-test.sh`; su salida está en
  `/data/local/tmp/nemotron-aa-tile-test.log`. ADB se desconectó durante la
  prueba. Tras reconectar se leyó el log: el tile apagado dejó Android Auto
  oculto y detenido; al encender Bluetooth y simular un evento A2DP siguió
  oculto y detenido. Con el tile encendido quedó visible y `stopped=false`.
  Wi-Fi y Bluetooth estaban encendidos al final, datos móviles y ubicación
  apagados, como al comenzar; también se observó activo el marcador del overlay.
  Esto no prueba la conexión física ni la proyección en el vehículo. Las
  modificaciones de código preexistentes se conservaron.

## Comprobaciones pendientes

1. Comprobar con un dispositivo de audio real que Bluetooth no descongele la
   aplicación con el tile apagado; la prueba anterior simuló el evento A2DP.
2. Con el coche detenido, conectar un cable de datos y registrar eventos USB,
   accesorio, errores y estado de la proyección; comprobar la pantalla del coche
   y, si falla, aislar cable, puerto, ajustes y dependencias con evidencia.
3. Probar también la secuencia de conectar cable antes del tile. Conservar las
   preferencias de radio del usuario al terminar las pruebas.
