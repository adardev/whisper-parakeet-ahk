# Icono transparente de Nemotron Core

El usuario quiere un icono totalmente transparente. Los PNG `mipmap/ic_launcher` y `mipmap/ic_launcher_round` tienen alfa cero en cada píxel de todas las densidades. Finder de Samsung aplicaba un fondo oscuro al recibir directamente el PNG; el recurso adaptativo `drawable/nemotron_transparent_icon.xml` usa un fondo transparente y el PNG transparente como primer plano. La aplicación y su alias de lanzamiento usan ese recurso.

El 30 de diciembre de 2026 se instaló la compilación sin borrar datos y se buscó Nemotron en Finder: la captura confirmó que ya no se dibuja el cuadro oscuro. El APK instalado, SHA-256 `83f8aca06d2a6bef2027d371b9be6ba8dc6b4d96c192532a1cd6f4a8d5dfe373`, quedó también en `nemotron-session-patches` junto a su hash; `core-package.sh` confirmó que coincide con el instalado. El APK anterior está en `Documents/Nemotron-icon-backup-20261230` en la computadora.

La compilación conservó el recurso de Android Auto del APK anterior mediante las propiedades conjuntas `-PandroidAutoPatchApk` y `-PandroidAutoPatchManifest`; su candidato tiene SHA-256 `6e14eb65f4df0293352ed5da478ada2445341b776956746693e75da205d17cd8`. Sin esas propiedades Gradle usa los artefactos predeterminados del repositorio. No se probó la proyección en el automóvil.
