# Android Auto: detección al activar el tile

El tile prepara Android Auto y vuelve a consultar conexiones USB y Bluetooth
A2DP después de solicitar la activación de Bluetooth. El receptor también
escucha cambios posteriores de A2DP, para atender una conexión que ocurra
después del toque. La consulta requiere el permiso Bluetooth Connect.

A2DP indica una conexión de audio, no identifica por sí mismo un automóvil:
un dispositivo de audio también puede producir esa señal. La ejecución con
un coche real y los tiempos de reconexión quedan pendientes de comprobar.
La app se compiló y la versión 2.0 (código 15) se instaló en el A54; no se
verificó una sesión de proyección en el vehículo.
