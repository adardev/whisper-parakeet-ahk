# Inventario de parches del A54 — 21 de diciembre de 2026

Este documento reúne el código fuente, la forma de carga y el estado observado de los parches que forman parte de la reparación del Samsung Galaxy A54 SM-A546E con Android 16. El código está en este repositorio; los datos del teléfono y las capturas con contenido personal no se publican.

## Estado observado en el teléfono

En la sesión consultada el 21 de diciembre:

- KernelSU y Zygisk estaban activos. El hook de `nemotron-session-patches` había arrancado y el registro indicaba One UI Home delegado al módulo de Recents, controles restantes activos y SystemUI activo.
- One UI Home, HoneyBoard, Dialer y Settings mostraban en su namespace de Zygote los hashes de sus candidatos montados. Android Auto y Waze también mostraban el candidato activo.
- El modo oscuro estaba fijado: `ui_night_mode=2`, `mNightMode=2 (yes)` y `mNightModeLocked=true`.
- WhatsApp 2.26.49.97 y Nemotron WhatsApp Hooks 0.27 (versionCode 27) estaban instalados. Los registros de LSPosed mostraban la inicialización del módulo y la navegación nativa modificada.
- Maps 26.50.01.1037654286 seguía ejecutándose. Sus cierres repetidos de las 21:01–21:02 correspondían al choque de esquema SQLite de GServices v4/v3; la base activa quedó en formato SQLite 3 y no hubo otro crash de Maps después de esa recuperación en el registro consultado. Se conservó una copia anterior de la base.
- El volumen `/data` tenía aproximadamente 0.9 GB disponibles. La mayor parte de lo ocupado estaba en `/data/media/0/Drive`; este contenido personal no se borró ni se añadió a Git.

El estado de conexión Android Auto y un reinicio en frío no forman parte de esta comprobación. El root del teléfono usa KernelSU LKM, así que la disponibilidad del root tras un arranque en frío depende de la secuencia de inicio del dispositivo.

## Catálogo de código

| Componente | Código y artefactos fuente | Función y carga |
| --- | --- | --- |
| Android Auto, rail lateral | `tools/android-auto/`, `apps/nemotron/src/main/res/raw/android_auto_rail_control.sh`, `tools/kernelsu/nemotron-session-patches/android-auto-rail-control.sh`, `artifacts/android-auto-rail/` | El constructor parchea cuatro dimensiones por nombre de recurso y genera un manifiesto stock/candidato. KernelSU valida ese manifiesto y monta el candidato en el namespace Zygote. Si cambia el APK base, se reconstruye el candidato desde el nuevo APK; el viejo se rechaza. |
| Waze para Android Auto | `tools/kernelsu/waze-aa-patch/`, `tools/kernelsu/nemotron-session-patches/waze-control.sh` | Constructor estructural y manifiesto SHA-256; el controlador valida la base instalada y aplica el montaje en sesión. El hook de arranque vuelve a comprobarlo. |
| One UI Home / Recents | `apps/nemotron-ui/build/`, `tools/kernelsu/nemotron-recents-persistence/`, `tools/kernelsu/nemotron-session-patches/oneui-control.sh` | El candidato Samsung se reconstruye con patrones smali y guards de estructura. El módulo dedicado persiste el parche de primera página de Recents; el hook principal evita montar a la vez el candidato Home alternativo. |
| SystemUI | `apps/nemotron-ui/build/systemui-wallpaper/`, `apps/nemotron-ui/build/systemui-quick-settings-immersive/`, `tools/kernelsu/nemotron-session-patches/boot-completed.sh` | Los constructores aplican cambios a SystemUI. El hook valida stock/candidato, monta solo dentro de Zygote, reinicia SystemUI y revierte el montaje si la comprobación de inicio falla. |
| HoneyBoard | `tools/kernelsu/nemotron-session-patches/honeyboard-control.sh`, candidato versionado en el módulo | Montaje de sesión en Zygote y reactivación por el hook KernelSU. El APK es un candidato para la base instalada; al cambiar HoneyBoard debe regenerarse desde esa base. |
| Samsung Dialer | `tools/kernelsu/nemotron-session-patches/dialer-control.sh`, candidato versionado en el módulo | Control de montaje de sesión para pantalla completa. Conserva el APK stock en `/system` y valida los hashes antes de montar. |
| Samsung Settings | `tools/kernelsu/settings-app-filter/`, `tools/kernelsu/nemotron-session-patches/settings-app-filter-control.sh` | Constructor para la lista de apps y bloqueo de Private DNS; KernelSU monta el candidato en Zygote con validación de hash. |
| Nemotron Core | `apps/nemotron/`, `tools/kernelsu/nemotron-session-patches/core-package.sh` | UI, tiles, control de montajes y carga de recursos. La app integra el controlador de Android Auto y candidatos requeridos por los controles. |
| WhatsApp LSPosed | `apps/whatsapp-zygote/` | Módulo independiente de WhatsApp stock; detalles, funciones y build en [`apps/whatsapp-zygote/README.md`](../apps/whatsapp-zygote/README.md) y [`INVESTIGATION.md`](../apps/whatsapp-zygote/INVESTIGATION.md). |
| Compatibilidad microG / GServices | `tools/kernelsu/noogle-bootfix/`, `tools/kernelsu/install-noogle-recovery.ps1` | Recuperación acotada del conflicto de esquema SQLite v4/v3 y copia de respaldo validada. No requiere borrar datos ni cuentas de microG. |
| Política de barra inmersiva y acciones root | `tools/kernelsu/nemotron-session-patches/immersive-status-policy.sh`, `nemotron-root-actions.sh`, `dns-enforcer.sh` | Estado inmersivo, restauración tras arranque y acciones root usadas por Nemotron Core. |

## Persistencia, restauración y límites de versión

`nemotron-session-patches` espera a que Package Manager y Zygote estén listos y ejecuta los controladores al terminar el arranque. Los APK del sistema no se reemplazan en disco: el bind mount vive en la sesión/namespace de Zygote, y el hook vuelve a crearlo después de un reinicio de Zygote cuando KernelSU sigue disponible. `nemotron-recents-persistence` mantiene por separado el ajuste principal de Recents y desde la versión 1.1 vuelve a verificar el mount cada 30 segundos y lo restaura si Zygote cambia o el bind mount desaparece. `nemotron-session-patches` 1.12.0 añade el mismo tipo de vigilancia para la política inmersiva: mientras su marcador esté activo, vuelve a aplicar `policy_control` si otra parte del sistema lo borra. Los controladores comparan el APK stock y el candidato antes de montar y fallan cerrados si el candidato no corresponde.

El 22 de diciembre se actualizó Recents Persistence a 1.2: ambos vigilantes usan ahora bloqueos liberados por el sistema al terminar el proceso, y Recents consulta `mountinfo` para detectar el montaje del APK. La instalación rápida de session-patches respeta la prioridad del módulo de Recents y el instalador de actualizaciones incluye el vigilante inmersivo. Se comprobó el estado activo y el rechazo de procesos duplicados; queda pendiente comprobar un arranque completo.

Android Auto y Waze tienen builders estructurales que producen manifiestos para la base APK usada. One UI Home, SystemUI y Settings también conservan scripts fuente de reconstrucción con comprobaciones de estructura. Para componentes Samsung sin constructor estructural completo (incluidos HoneyBoard y Dialer), los candidatos registrados corresponden a sus bases conocidas. Por ello, el repositorio no promete compatibilidad automática con cualquier versión futura: tras una actualización se debe obtener la nueva base, reconstruir donde haya builder, revisar las guards smali y volver a generar candidato y manifiesto. El control rechazará el candidato anterior en lugar de aplicarlo a ciegas.

El desmontaje/restauración está en los controladores `disable` y en la rama de rollback de SystemUI. Antes de cambiar un módulo instalado se usa `tools/kernelsu/nemotron-session-patches/install-update.sh`, que valida archivos de entrada y conserva copia de los candidatos AA/Waze reemplazados. Para la instalación inicial o reparación se usa `tools/kernelsu/install-session-patches.ps1`.

## WhatsApp y datos privados

El código fuente, APK y diseñador interactivo de colores de **Nemotron WhatsApp Hooks 0.27** están versionados bajo `apps/whatsapp-zygote/`; abre `palette-lab.html` para ajustar roles y exportar una propuesta JSON. El módulo se limita a `com.whatsapp`; WhatsApp stock permanece instalado. El proyecto no contiene mensajes, cuentas, sesiones ni identificadores reales. Los screenshots, videos, dumps de UI y el APK completo modificado de WhatsApp permanecen fuera de Git.

## Repositorios y ramas

- Este inventario y el módulo WhatsApp pertenecen a `adardev/whisper-parakeet-ahk`, rama `nemotron-root`.
- `adardev/android-helium-browser-private` es un proyecto separado de navegador. No se copian aquí cambios de APK ni se mezclan sus archivos con los parches del teléfono.
- Las ramas de reparación One UI se preservan como ramas separadas; su documentación histórica se encuentra en los archivos `docs/oneui-home-*.md` y `docs/session-patches-boot-*.md`.


El 22 de diciembre, session-patches 1.12.2 dejó de sobrescribir la política temporal immersive.status=apps que One UI Home usa durante Recientes y gestos. Los registros mostraron reactivaciones del vigilante anterior durante esos cambios; ahora acepta esa variante cuando la configuración deseada incluye la excepción del launcher y sigue restaurando la política ante otros valores.
