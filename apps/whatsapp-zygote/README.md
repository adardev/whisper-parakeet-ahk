# Nemotron WhatsApp Hooks — LSPosed

Módulo LSPosed para la instalación original de WhatsApp. La aplicación objetivo permanece `com.whatsapp`; este módulo no reemplaza ni modifica su APK instalado.

## Fuente en Git

El proyecto Android Gradle está completo en esta carpeta. Las clases de hook están en `app/src/main/java/com/nemotron/whatsapphooks/`; el scope LSPosed declara solo WhatsApp en `app/src/main/res/values/arrays.xml`. El artefacto versionado `Nemotron-WhatsApp-Hooks.apk` corresponde a la versión 0.17 (`versionCode 17`). La investigación funcional y el registro de cambios están en [`INVESTIGATION.md`](INVESTIGATION.md).

## Funciones documentadas

- Reordena las páginas nativas Chats, Groups, Updates y You, y mantiene Chats/Groups como fragmentos y listas separados.
- Aplica filtros reales de conversaciones para que Chats y Groups no mezclen chats privados y grupales, incluso cuando WhatsApp vuelve a asignar la consulta nativa.
- Conserva búsqueda nativa de grupos y mantiene la interacción del pager.
- Personaliza la barra flotante y los encabezados, FAB, transiciones de Home y controles de conversación sin sustituir las vistas nativas de envío, llamada ni navegación.
- Añade los controles locales de ads de Updates y elementos retenidos/eliminados documentados en `UpdatesAds.java` y `RetainedItems.java`.
- Copia medios View Once que aún estén disponibles localmente cuando se cierra el visor. No recupera medios que WhatsApp ya eliminó del almacenamiento.

## Versión y alcance

La versión observada e instalada el 21 de diciembre de 2026 fue WhatsApp **2.26.49.97**. LSPosed registró la carga del módulo y la navegación/pager durante esa sesión. Las clases internas de WhatsApp son ofuscadas: los hooks se intentan de forma independiente y los grupos de hooks registran si no encuentran sus puntos de entrada. No se declara compatibilidad verificada con futuras versiones hasta revisar esa versión y confirmar sus funciones.

En LSPosed, habilitar `Nemotron WhatsApp Hooks` y limitar el scope a WhatsApp. No habilitarlo para otras aplicaciones. El proyecto no almacena conversaciones, datos de cuenta ni capturas privadas.

## Compilación

Requisitos: JDK 17 y Android SDK configurado (`ANDROID_HOME`). Desde esta carpeta:

```powershell
..\..\gradlew.bat assembleDebug --quiet
```

El APK se genera en `app/build/outputs/apk/debug/app-debug.apk`. Para instalar la app del módulo sin tocar WhatsApp:

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am force-stop com.whatsapp
adb shell monkey -p com.whatsapp -c android.intent.category.LAUNCHER 1
```

Si el nuevo APK del módulo está firmado con una clave distinta, Android puede requerir quitar solo la app del módulo antes de instalarlo de nuevo. Eso no requiere desinstalar WhatsApp. Tras compilar o instalar, revisar que el módulo esté habilitado y con scope correcto en LSPosed.
