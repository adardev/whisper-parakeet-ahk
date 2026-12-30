# Icono de Nemotron Core

El icono anterior a la conversión a transparente se recuperó del historial de Git (`5a41f07^`): símbolo verde y fondo oscuro. La aplicación y su actividad de lanzamiento usan ahora ese icono adaptativo. Los recursos transparentes `mipmap/ic_launcher` siguen disponibles para los accesos que dependen de ellos.

El 30 de diciembre de 2026 se compiló Core, se comprobó que la firma coincidía con la app instalada y se actualizó sin borrar datos. Se verificó el icono en información de la aplicación y se actualizó el APK y su hash en `nemotron-session-patches`, cuya reconciliación confirmó que coincidían con la app instalada. La copia anterior está en `Documents/Nemotron-icon-backup-20261230` en la computadora.

Para preservar el recurso de Android Auto de la versión anterior, se extrajeron de ese respaldo el APK y manifiesto originales y se pasaron juntos a Gradle mediante `-PandroidAutoPatchApk=...` y `-PandroidAutoPatchManifest=...`. El manifiesto resultante conserva el candidato `6e14eb65f4df0293352ed5da478ada2445341b776956746693e75da205d17cd8`. Sin esas dos propiedades, el build sigue usando los artefactos predeterminados del repositorio. El teléfono tenía Android Auto 18.3 al comprobarlo; no se probó la proyección con el automóvil ni se afirma compatibilidad del candidato anterior con esa versión.
