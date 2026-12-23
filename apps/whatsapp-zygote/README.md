# Nemotron WhatsApp Hooks — LSPosed

Módulo LSPosed para la instalación original de WhatsApp. La aplicación objetivo permanece `com.whatsapp`; este módulo no reemplaza ni modifica su APK instalado.

## Opciones de aplicación y firma

La implementación disponible usa `KernelSU → Zygisk Next → LSPosed → Nemotron WhatsApp Hooks`, con alcance limitado a WhatsApp. El módulo invoca la API de Xposed, por lo que necesita LSPosed además de Zygisk. Desactivar LSPosed impide que se apliquen estos hooks. WhatsApp conserva su APK instalado y su firma original.

El parche de One UI Home usa otro mecanismo: KernelSU monta un APK candidato para el proceso del launcher. El nombre del paquete y la ruta pueden coincidir con los originales, pero eso no hace que un APK modificado conserve una firma válida del fabricante. Modificar un APK invalida su firma anterior; solo quien posee la clave de firma correspondiente puede volver a firmarlo con esa identidad. El montaje tampoco restituye la firma original.

Una segunda implementación mediante Zygisk directo podría mantener el APK original de WhatsApp. Requeriría adaptar los hooks actuales y comprobar de nuevo las funciones y la compatibilidad. **Esa implementación todavía no existe ni está verificada en este repositorio**; la opción disponible y probada aquí sigue siendo LSPosed.

## Fuente en Git

El proyecto Android Gradle está completo en esta carpeta. Las clases de hook están en `app/src/main/java/com/nemotron/whatsapphooks/`; el scope LSPosed declara solo WhatsApp en `app/src/main/res/values/arrays.xml`. El artefacto versionado `Nemotron-WhatsApp-Hooks.apk` corresponde a la versión 0.46 (`versionCode 46`). La investigación funcional y el registro de cambios están en [`INVESTIGATION.md`](INVESTIGATION.md).

## Funciones documentadas

- Reordena las páginas nativas Chats, Groups, Updates y You, y mantiene Chats/Groups como fragmentos y listas separados.
- Aplica filtros reales de conversaciones para que Chats y Groups no mezclen chats privados y grupales, incluso cuando WhatsApp vuelve a asignar la consulta nativa.
- Conserva búsqueda nativa de grupos y mantiene la interacción del pager.
- Personaliza la barra flotante y los encabezados, FAB, transiciones de Home y controles de conversación sin sustituir las vistas nativas de envío, llamada ni navegación.
- Aplica de forma persistente la paleta elegida a recursos, texto, spans y tintes nativos de WhatsApp; tintes dirigidos al drawable de la burbuja enviada preservan su forma y los entrantes mantienen el color original: ticks/menciones/respuestas en `#0091ff`, burbuja enviada en `#1DAB59` y divisor de no leídos en `#25D366`. Mantiene el título de WhatsApp en verde y dibuja las actividades bajo barras transparentes y la zona de cámara, conservando la entrega nativa de insets al teclado.
- Añade los controles locales de ads de Updates y elementos retenidos/eliminados documentados en `UpdatesAds.java` y `RetainedItems.java`.
- Oculta la fila `Subscriptions` de You; Updates conserva el comportamiento nativo de WhatsApp.
- Reutiliza una superficie común para navegación, conversación, selección y toolbars secundarios de WhatsApp. Sus cápsulas se dimensionan y centran con los controles visibles de cada pantalla; las acciones siguen siendo nativas.
- Intenta mantener disponibles los medios View Once recibidos y también copia los archivos aún accesibles al cerrar el visor. La reproducción repetida requiere una prueba real y no recupera archivos ya eliminados.

## Diseñador de paleta

Abre [`palette-lab.html`](palette-lab.html) en un navegador para editar colores por rol con selector, HEX o sliders RGB, ver una vista previa de Chats/conversación y exportar `whatsapp-palette-proposal.json`. Los valores iniciales son referencias del tema oscuro y del AMOLED personalizado del teléfono. Los nombres de color del APK instalado están ofuscados; el HTML lo indica y no presenta esa referencia como extracción exacta de cada recurso.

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
