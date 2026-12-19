# Respaldo cifrado de módulos KernelSU — 18 de diciembre de 2026

Esta es una instantánea de archivos del teléfono capturada antes de la última
restauración del overlay de Health. Incluye `fit3_health_suite`,
`meta-overlayfs`, `nemotron-session-patches`, `noogle-microg` y una copia
archivada `nemotron-recents`. `meta-overlayfs-modules.img.gz` es la imagen
independiente del overlay. No es una copia completa de las aplicaciones,
bases de datos de salud, particiones ni firmware de la Fit3. No presupone que
el estado habilitado y los montajes coincidan con los del momento de captura.

Los archivos `*.gpg` contienen las copias originales completas, incluidos
identificadores y posibles datos privados. La frase se creó por separado en
`Documents/Fit3-Recovery/module-backup-passphrase.txt` en el PC del dueño;
debe guardarse también fuera del PC y fuera de Git. Perderla impide abrir esta
copia. Este repositorio es público; no subas la frase ni archivos descifrados.

Clona con Git LFS y confirma que descargó los objetos reales. En una carpeta
privada y con GnuPG instalado, descifra cada archivo; GnuPG pedirá la frase:

```sh
gpg --output fit3_health_suite.tar.gz --decrypt fit3_health_suite.tar.gz.gpg
```

Repite con los demás nombres. Comprueba SHA-256 de los archivos cifrados y
descifrados contra `manifest.json` antes de extraer. Se verificaron los seis
descifrados contra sus originales al preparar este respaldo. Examina el
contenido en un directorio aislado y comprueba compatibilidad, versión de
Android, rutas, permisos y estado del módulo antes de restaurar; no reemplaces
recursivamente módulos activos ni `modules.img` sin una recuperación viable.

El código y el procedimiento de la banda están en `adardev/fit3`, rama
`firmware`, en `AGENTS.md` y `docs/RECUPERACION-Y-ESTADO.md`. Las instrucciones
de reconstrucción requieren además un paquete stock compatible y la clave de
otro archivo cifrado (`fit3-private-build-inputs.f3enc`); esta copia no prueba
que ese paquete o esa otra clave estén disponibles. El repositorio Fit3 sigue
siendo la fuente de verdad del código, y este directorio respalda archivos del
teléfono tal como se capturaron.
