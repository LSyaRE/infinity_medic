# T08 · Bitácora de accesos inalterable

**Requisito:** R-22 (P0) · AM 5216 art. 8 ✅; LCE art. 8 ✅

## Objetivo
Cada acceso a la historia de un paciente queda registrado: **quién, qué paciente, cuándo y qué acción**, de forma
que no se pueda alterar sin que se note.

## Qué hacer
- Tabla `access_log(id, at, email, clinic_id, document, action, prev_hash, hash)`. Acciones: `READ`, `CREATE`,
  `UPDATE`, `DELETE`, `RESTORE`, `EXPORT`, `PRINT`, `REVEAL_NAME`.
- Solo se añaden filas: no hay rutas ni funciones que actualicen o borren, y la purga (T01) no la toca.
- Cadena de hashes: `hash = SHA-256(prev_hash + contenido de la fila)`. Añade una función `verifyAccessLog()` que
  recorra la cadena, y un test que altere una fila y compruebe que se detecta.
- Registrar un `READ` cuando se abre la ficha: crea `GET /clinics/{id}/patients/{document}` y haz que la app lo
  llame al abrir un paciente (`app:patients/PatientOverview.kt` / `MainScreen.kt`). El listado no cuenta como
  lectura de historia.
- Registrar las escrituras desde `PatientService` (crear, editar, borrar, restaurar).
- `GET /clinics/{id}/access-log`, solo para el administrador, y una vista sencilla en la app (pestaña o sección
  del equipo).

## Toca
`server:Database.kt`, `server:patients/PatientRoutes.kt`, ruta nueva, `app:patients/*`, `app:clinics/`, strings,
tests.

## Hecho cuando
Hay tests de que abrir una ficha deja un `READ` y de que la verificación detecta una fila alterada.
