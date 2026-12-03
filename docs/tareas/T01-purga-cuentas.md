# T01 · La purga de cuentas cerradas no borra datos clínicos

**Requisito:** R-31 (P0, la app hoy **incumple**) · AM 5216 arts. 5 y 16; LOPDP art. 18 ✅

## Objetivo
Un año después de cerrar una cuenta solo se borran los datos de la cuenta. Las clínicas, sus sucursales,
sus pacientes y sus versiones se conservan: pertenecen a la clínica, que es la responsable.

## Estado actual
`purgeClosedAccounts` en `server:Database.kt` borra físicamente `Patients`, `Branches` y `Clinics` del dueño.

## Qué hacer
- Borrar solo: la fila de `Users` (credenciales y perfil), sus sesiones y sus lugares en `Members` de otras clínicas.
- Conservar `Clinics`, `Branches`, `Patients`, `PatientVersions` y todo registro clínico futuro.
- Que las clínicas del dueño **no queden a merced del correo liberado**: si alguien se registra luego con ese
  correo, no debe heredarlas. Guarda el correo anterior en una columna nueva (`former_owner_email`), pon en
  `owner_email` un marcador con el que nadie puede iniciar sesión (por ejemplo `purged:<id>`) y deja las clínicas
  con borrado lógico.
- Actualiza los textos que prometen borrar los datos: el diálogo de cerrar cuenta
  (`app:auth/CloseAccountDialog.kt` y sus strings), el KDoc de `ACCOUNT_RETENTION_DAYS` (`core:auth/Auth.kt`)
  y el README.

## Toca
`server:Database.kt`, `server:auth/AuthRoutes.kt` (si hace falta), `core:auth/Auth.kt`, strings, README,
`server/src/test/.../PatientTest.kt` (`closedAccountsCantSignInAndTheirDataIsErasedAYearLater`).

## Hecho cuando
- El test comprueba que, tras la purga, la clínica y sus pacientes siguen guardados, y que un registro nuevo con el
  mismo correo no ve esas clínicas.
- `./gradlew :server:test` pasa.
