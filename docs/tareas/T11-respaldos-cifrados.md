# T11 · Respaldos cifrados y probados

**Requisito:** R-23 (P0, «respaldos cifrados y probados») · LOPDP art. 37 ✅

## Objetivo
La app de escritorio respalda sola su base, cifrada, y **comprueba que cada respaldo se puede restaurar**.

## Qué hacer
- Un respaldo diario al abrir la app (y desde un botón): `VACUUM INTO` o la API de backup de SQLite, en
  `<datos>/backups/clinic-<fecha>.db.enc`. Como la base ya está cifrada (T09), el respaldo hereda el cifrado; si se
  usa otro formato, cífralo con AES-GCM y la misma clave del almacén del sistema.
- **Probado:** después de cada respaldo, ábrelo en una copia temporal, corre `PRAGMA integrity_check` y compara
  que el número de pacientes sea igual. Si falla, avisa en la app.
- Conserva los últimos 30 y borra los más viejos. Son copias de la misma base, no historias: borrarlas no choca
  con R-30.
- *Ajustes › Servidor* (o una pestaña *Respaldos*): fecha del último respaldo y su resultado, «Respaldar ahora» y
  «Restaurar» (con confirmación; la restauración guarda antes la base actual).
- Documenta en el README dónde están y cómo restaurar a mano.

## Toca
`app/desktopApp/.../main.kt` o un archivo nuevo de escritorio, `app/shared/src/jvmMain/`, `app:settings/`,
strings, README, tests.

## Hecho cuando
Un test crea un respaldo, lo verifica, lo restaura en otra ruta y encuentra los mismos datos.
