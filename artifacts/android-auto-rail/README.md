# Android Auto rail candidate

El APK actual se construyó para Android Auto 18.1.164344 (`181164344`), con las cuatro dimensiones de la barra inferior a 1 dp. El constructor estructural `tools/android-auto/build-patched-apk.ps1` acepta otra APK base si conserva los cuatro recursos por nombre; escribe el APK nuevo y su manifiesto de hashes en la ruta de salida. No renombres ni edites el candidato sin actualizar el manifiesto.

El candidato actual fue probado en DHU 800×480 al encender y apagar el tile Auto. La barra inferior dejó de verse y la proyección recuperó prácticamente toda la altura. Falta comprobarlo en el Suzuki.

Android rechaza instalar directamente este APK porque está firmado con una clave local y el Android Auto del sistema lleva la firma de Google. Nemotron lo monta temporalmente en el espacio de zygote64 al encender el tile; el sistema conserva su APK original. Reiniciar elimina el montaje y el hook KernelSU lo vuelve a montar después de validar el manifiesto. El método y el script están en `docs/android-auto-offline-patch.md`.
