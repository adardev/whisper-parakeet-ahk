# Investigación de funciones adicionales para WhatsApp

Consulta del 22 de diciembre de 2026. El nombre WhatsApp Plus también se usa para una suscripción oficial y para modificaciones de terceros; no se debe asumir que ambas tienen las mismas funciones. Como referencia pública para el enfoque de módulos se revisó [WaEnhancer](https://github.com/Waenhancer-Dev/WaEnhancer), que enumera sus funciones y publica su código con licencia GPL-3.0.

Su catálogo enumera, entre otras, conservación de mensajes y estados eliminados, opciones de una sola visualización, historial de ediciones, controles de confirmaciones de lectura y presencia, descarga de estados, calidad de medios, opciones de llamadas, temas y personalización de interfaz. La lista del proyecto describe sus objetivos: no acredita que esas opciones funcionen en esta instalación o en futuras versiones de WhatsApp.

## Estado de este módulo

- **Mensajes eliminados:** existe un hook para revocaciones entrantes si el contenido original sigue disponible. La corrección para la colisión de campos de revocaciones por administradores está instalada; requiere comprobarse con una eliminación real. No recupera contenido que ya no está almacenado.
- **Estados eliminados:** existe un hook con vencimiento normal, pero sus rutas y formatos requieren pruebas independientes.
- **Una sola visualización:** la versión 0.37 intenta conservar el estado de medios recibidos para volver a abrirlos, y mantiene una copia local al cerrar el visor si el archivo todavía puede leerse. Los hooks cargaron; falta verificar fotos, videos y audio con medios nuevos.
- **Interfaz, grupos y colores:** están implementados en este módulo con las limitaciones descritas en README e INVESTIGATION.
- **Resto del catálogo:** no está implementado ni verificado. Se debe evaluar función por función, con ajustes explícitos, compatibilidad con la versión instalada y pruebas en dispositivo. No instalar dos módulos que modifiquen las mismas rutas sin evaluar conflictos.

Referencia oficial del producto de suscripción: [WhatsApp Plus en el centro de ayuda](https://faq.whatsapp.com/1288717426659143/). No confundir sus funciones con las de mods de terceros.
