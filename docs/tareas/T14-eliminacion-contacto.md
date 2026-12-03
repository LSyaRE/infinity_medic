# T14 · Solicitud de eliminación: contacto sí, historia no

**Requisito:** R-32 (P1) · LOPDP arts. 15 y 18 ✅

## Objetivo
Cuando un paciente pide eliminar sus datos, se borran su **contacto** (teléfono, correo, dirección, contacto de
emergencia) y cualquier dato de marketing, pero **no** su identificación ni su historia clínica, que se conservan
por ley.

## Qué hacer
- Acción «Solicitud de eliminación de datos» en el menú ⋮ del paciente (`OverflowMenu`), con un diálogo que
  explica qué se borra y qué no, y por qué.
- `POST /clinics/{id}/patients/{document}/erase-contact`:
  - pone en null los campos de contacto;
  - los quita también de las versiones guardadas en `PatientVersions`. El contacto no es un registro clínico, así
    que no choca con R-12;
  - guarda la solicitud en `erasure_requests(clinic_id, document, requested_by, at)`;
  - lo registra en la bitácora (T08).
- Los datos de identificación (nombre, documento, nacimiento, sexo) y los clínicos no se tocan.

## Toca
`server:patients/PatientRoutes.kt`, `server:Database.kt`, `app:patients/PatientOverview.kt` o `MainScreen.kt`,
`app:patients/PatientApi.kt`, strings, tests.

## Hecho cuando
Un test del servidor comprueba que tras la solicitud no queda el teléfono en el paciente ni en sus versiones, y que
el nombre y las alergias siguen.
