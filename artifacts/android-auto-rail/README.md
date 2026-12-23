# Android Auto rail candidate

El APK actual se construyó para Android Auto 18.2.664664 (`182664664`), versión estable, con las cuatro dimensiones de la barra inferior a 1 dp. El constructor estructural `tools/android-auto/build-patched-apk.ps1` acepta otra APK base si conserva los cuatro recursos por nombre; escribe el APK nuevo y su manifiesto de hashes en la ruta de salida. No renombres ni edites el candidato sin actualizar el manifiesto.

En el A54, esta base reemplazó `18.1.164344-release.daily` el 22 de diciembre de 2026 mediante `adb install-multiple -r`, usando el base y los splits arm64, inglés y xxhdpi del mismo XAPK. La firma de todos los APK coincide con el certificado de Google (SHA-256 `1ca8dcc0bed3cbd872d2cb791200c0292ca9975768a82d676b8b424fb65b5295`). La instalación conservó los datos de la app. La proyección física del Suzuki todavía requiere comprobarse con el auto conectado.

La prueba DHU 800×480 del 6 de noviembre pertenece al candidato anterior: al encender y apagar el tile, la barra desapareció y la proyección recuperó prácticamente toda la altura. La reconstrucción 18.2.664664 está validada por hashes y montaje Zygote, pero todavía no se ha probado en DHU ni en el Suzuki.

Android rechaza instalar directamente este APK porque está firmado con una clave local y el Android Auto del sistema lleva la firma de Google. Nemotron lo monta temporalmente en el espacio de zygote64 al encender el tile; el sistema conserva su APK original. Reiniciar elimina el montaje y el hook KernelSU lo vuelve a montar después de validar el manifiesto. El método y el script están en `docs/android-auto-offline-patch.md`.
