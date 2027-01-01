# Nemotron WhatsApp Hooks — LSPosed

Módulo LSPosed para la instalación original de WhatsApp. La aplicación objetivo permanece `com.whatsapp`; este módulo no reemplaza ni modifica su APK instalado.

## Opciones de aplicación y firma

La implementación disponible usa `KernelSU → Zygisk Next → LSPosed → Nemotron WhatsApp Hooks`, con alcance para WhatsApp y para el splash de WhatsApp en SystemUI. El módulo invoca la API de Xposed, por lo que necesita LSPosed además de Zygisk. Desactivar LSPosed impide que se apliquen estos hooks. WhatsApp conserva su APK instalado y su firma original.

El parche de One UI Home usa otro mecanismo: KernelSU monta un APK candidato para el proceso del launcher. El nombre del paquete y la ruta pueden coincidir con los originales, pero eso no hace que un APK modificado conserve una firma válida del fabricante. Modificar un APK invalida su firma anterior; solo quien posee la clave de firma correspondiente puede volver a firmarlo con esa identidad. El montaje tampoco restituye la firma original.

Una segunda implementación mediante Zygisk directo podría mantener el APK original de WhatsApp. Requeriría adaptar los hooks actuales y comprobar de nuevo las funciones y la compatibilidad. **Esa implementación todavía no existe ni está verificada en este repositorio**; la opción disponible y probada aquí sigue siendo LSPosed.

## Fuente en Git

El proyecto Android Gradle está completo en esta carpeta. Las clases de hook están en `app/src/main/java/com/nemotron/whatsapphooks/`; el scope LSPosed declara WhatsApp y SystemUI en `app/src/main/res/values/arrays.xml`. SystemUI solo recibe el hook estrecho que recolorea el splash cuando el paquete de destino es WhatsApp. El artefacto `Nemotron-WhatsApp-Hooks.apk` corresponde a la versión 0.96 (`versionCode 96`). La investigación funcional y el registro de cambios están en [`INVESTIGATION.md`](INVESTIGATION.md).

## Funciones documentadas

- Reordena las páginas nativas Chats, Groups, Updates y You, y mantiene Chats/Groups como fragmentos y listas separados.
- Aplica filtros reales de conversaciones para que Chats y Groups no mezclen chats privados y grupales, incluso cuando WhatsApp vuelve a asignar la consulta nativa.
- Chats y Groups usan un botón de búsqueda en el encabezado. Abre la búsqueda nativa; en Groups se conserva el filtro de grupos. Updates mantiene su búsqueda nativa y el pager sigue siendo interactivo.
- La lupa superior de Chats/Groups usa el elemento nativo de WhatsApp sin reengancharlo durante la transición del pager; así se evita el bloqueo del hilo UI que introdujo el intento de estabilización anterior.
- Personaliza la barra flotante y los encabezados, FAB, transiciones de Home y controles de conversación sin sustituir las vistas nativas de envío, llamada ni navegación.
- Aplica la paleta elegida a recursos, texto, spans y tintes nativos de WhatsApp: ticks/menciones/respuestas en `#0091ff`, burbuja enviada en `#1DAB59` y divisor de no leídos en `#25D366`. Las burbujas recibidas conservan el color nativo del tema de WhatsApp. La selección nativa de temas todavía puede entrar en conflicto con los tintes de burbuja: integrar el color predeterminado con esa selección sigue pendiente. Mantiene el título de WhatsApp en verde y dibuja las actividades bajo barras transparentes y la zona de cámara, conservando la entrega nativa de insets al teclado.
- Conserva el splash original de WhatsApp y recolorea su icono y la marca `Meta` a `#25D366`, conservando `from` en gris. La superficie AMOLED de Home se aplica al adjuntar cada vista para evitar recorridos repetidos del árbol visual.
- La paleta sustituye los tonos de superficie identificados por negro `#000000` y dibuja en negro las pastillas personalizadas; se conservan los fondos de pantalla de las conversaciones. El splash se desvanece cuando la lista y la navegación están preparadas, con un límite de espera para que una lista vacía no bloquee la apertura.
- En conversaciones, el botón nativo de adjuntar se presenta como `+` a la izquierda; el selector nativo de emojis y stickers se sitúa a la derecha y se oculta el botón directo de cámara. La cámara sigue disponible en el menú de adjuntos. La burbuja de hora de stickers y emojis enviados, y el botón de audio, usan el mismo verde que los mensajes enviados.
- La cámara directa del compositor queda oculta desde el primer `onAttachedToWindow` y cualquier intento posterior de volverla visible se filtra en `View.setVisibility`. El botón nativo de adjuntar conserva el `+` aunque WhatsApp intente cambiar su imagen al alternar micrófono y enviar, evitando el destello de cámara durante la escritura.
- La entrada de los paneles de adjuntos y stickers aplica un desplazamiento corto desde antes del primer fotograma visible, evitando el destello y salto del primer uso. No modifica el gesto nativo de arrastre para cerrarlos. Los hooks visuales generales se saltan las miniaturas y controles hijos del panel; la relación con el panel se calcula al adjuntar cada vista y se cachea, evitando recorrer padres durante cada frame de sus animaciones. La composición del chat también omite recalcular las cápsulas y márgenes en cada frame del arrastre nativo.
- Las superficies nativas del selector de adjuntos y del panel de stickers se recolorean a negro AMOLED; el hook no recorre la cuadrícula ni modifica las imágenes de medios o stickers.
- Añade los controles locales de ads de Updates y elementos retenidos/eliminados documentados en `UpdatesAds.java` y `RetainedItems.java`.
- Intenta mantener disponibles los medios View Once recibidos y también copia los archivos aún accesibles al cerrar el visor. La reproducción repetida requiere una prueba real y no recupera archivos ya eliminados.

## Diseñador de paleta

Abre [`palette-lab.html`](palette-lab.html) en un navegador para editar colores por rol con selector, HEX o sliders RGB, ver una vista previa de Chats/conversación y exportar `whatsapp-palette-proposal.json`. Los valores iniciales son referencias del tema oscuro y del AMOLED personalizado del teléfono. Los nombres de color del APK instalado están ofuscados; el HTML lo indica y no presenta esa referencia como extracción exacta de cada recurso.

## Versión y alcance

La versión observada e instalada el 21 de diciembre de 2026 fue WhatsApp **2.26.49.97**. El módulo va en **0.103**. LSPosed registró la carga del módulo y la navegación/pager durante esa sesión. Las clases internas de WhatsApp son ofuscadas: los hooks se intentan de forma independiente y los grupos de hooks registran si no encuentran sus puntos de entrada. No se declara compatibilidad verificada con futuras versiones hasta revisar esa versión y confirmar sus funciones.

En LSPosed, habilitar `Nemotron WhatsApp Hooks` con alcance para WhatsApp y SystemUI. El código de SystemUI solo inspecciona la actividad que va a mostrar y modifica la vista de inicio si esa actividad pertenece a WhatsApp. El proyecto no almacena conversaciones, datos de cuenta ni capturas privadas.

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
