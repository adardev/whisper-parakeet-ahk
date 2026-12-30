# Fondo de pantalla durante Ahorro máximo — 30 dic 2026

## Causa

En este A54, Device Care 13.8.82.1 guarda el wallpaper y luego llama a
`WallpaperManager.setBitmap()` con un bitmap completamente negro de 20×20 al
activar Ahorro máximo. SystemUI también quita `FLAG_SHOW_WALLPAPER` mientras
`minimal_battery_use=1`. Por eso el fondo desaparecía por dos causas distintas.

## Corrección instalada

- Se restauraron los fondos de Inicio y bloqueo desde las copias de respaldo
  de WallpaperManager, snapshot 16. Ambos quedaron con recorte completo
  `1536×2752`.
- `tools/lsposed/wallpaper-keeper` añade un hook acotado al proceso de Device
  Care. Conserva su respaldo y restauración normal, pero omite solo la llamada
  que intenta asignar el bitmap negro de `20×20`. El hook compara todos sus
  píxeles; el resto de cambios legítimos de wallpaper siguen pasando.
- En este firmware se verificó el candidato SystemUI firmado por Nemotron
  (`73df730f…`) con Ahorro máximo todavía activo. El fondo se mostró en Inicio
  y en bloqueo. El APK stock sigue intacto en `/system` y se usa un montaje
  dentro del namespace de Zygote.
- El arranque de KernelSU ya contiene comprobaciones de hash, arranque estable
  y reversión automática si SystemUI no se mantiene estable. Se retiró el
  marcador `systemui-failed` viejo de diciembre 22, que impedía reintentar un
  montaje de una sesión anterior.

## Recuperación manual

Los fondos activos corresponden a `wallpaper_backup/16/5/wallpaper` para Inicio
y `wallpaper_backup/16/6/wallpaper` para bloqueo. Si se vuelven a sustituir,
ejecutar el helper temporal como UID shell, no root:

```sh
su 2000 -c 'app_process -Djava.class.path=/data/local/tmp/WallpaperRestore.dex /data/local/tmp WallpaperRestore /data/local/tmp/home.img 1'
su 2000 -c 'app_process -Djava.class.path=/data/local/tmp/WallpaperRestore.dex /data/local/tmp WallpaperRestore /data/local/tmp/lock.img 2'
```

Confirmar en `dumpsys wallpaper` que ambos recortes sean `1536×2752`. No
eliminar las carpetas de snapshot del sistema; son la copia de recuperación.

## Verificación

Verificar la vista de Inicio y bloqueo con Ahorro máximo encendido. Revisar
también que la instancia activa de SystemUI tenga el hash del candidato en el
namespace de Zygote, y que `systemui-failed` haya desaparecido solo después de
pasar el chequeo de estabilidad.
