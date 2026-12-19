# Archivos del dispositivo cifrados — 18 de diciembre de 2026

Contiene tres paquetes de firmware encontrados en `/data/local/tmp` del teléfono
y el APK original de Samsung Health guardado en el PC. Son copias binarias de
material del dispositivo; los archivos se cifraron con la misma frase del
respaldo `../kernelsu-2026-12-18/`. El SHA-256 del APK descifrado coincide con
el original identificado por el control del módulo de Health.

**Los tres paquetes de firmware son candidatos.** Su presencia en el teléfono
no demuestra que alguno sea el firmware actualmente instalado ni que conserve
todos los parches. No instalarlos sin comparar la documentación, el dispositivo,
la versión exacta y un plan de recuperación. El firmware stock de Fit3 no se ha
identificado en este respaldo. Sigue siendo necesario conservarlo aparte.

Cada archivo se descifró y comparó con su fuente durante la preparación. Las
sumas de los archivos cifrados y descifrados están en `manifest.json`. Consulta
el README del directorio vecino para la clave, Git LFS y el comando de descifrado.
No publiques los binarios descifrados ni la clave.
