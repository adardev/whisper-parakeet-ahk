# Icono transparente de Nemotron Core

El usuario aclaró que desea el icono PNG completamente transparente, no el icono verde de NVIDIA. Se revirtió el cambio del 30 de diciembre: la aplicación y su alias de lanzamiento vuelven a usar `@mipmap/ic_launcher` y `@mipmap/ic_launcher_round`. Se verificó que todos los píxeles de ambos PNG, en cada densidad, tienen alfa cero.

Se restauró sin borrar datos el APK instalado antes del cambio, con SHA-256 `d245fbdc43dedd7b3762518c07f519fc98bb40af739bd4aedb6be4c94aaeb7ca`, y se actualizó el mismo APK y su hash en `nemotron-session-patches`. `core-package.sh` confirmó que el instalado coincide con el del módulo. El APK de respaldo está en `Documents/Nemotron-icon-backup-20261230` en la computadora. La presentación de un PNG transparente dentro de Finder depende también del launcher y debe verificarse visualmente en esa pantalla.

Gradle acepta `-PandroidAutoPatchApk=...` y `-PandroidAutoPatchManifest=...` juntos para conservar un candidato concreto al reconstruir Core. Sin esas propiedades usa los artefactos predeterminados del repositorio. El APK restaurado conserva el recurso de Android Auto que ya traía; no se probó la proyección en el automóvil.
