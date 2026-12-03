# S03 · Ver el historial de versiones de un paciente

**Requisito:** R-12 (P0) · AM 5216 art. 3 ✅. Las versiones ya se guardan; falta poder verlas.

## Objetivo
Desde la ficha del paciente se ve cada versión anterior: qué cambió, quién lo cambió y cuándo.

## Estado actual
`PatientService.update` (`server:patients/PatientRoutes.kt`) guarda la versión reemplazada en `PatientVersions`
(JSON completo, `replaced_by`, `replaced_at`), pero no hay ruta para leerlas.

## Qué hacer
- `GET /clinics/{id}/patients/{document}/versions`: lista de `{ version, data: PatientSummary, replacedBy,
  replacedAt }`, de la más nueva a la más vieja. Respeta lo que oculta T07 y lo que borró T14.
- Se registra en la bitácora (T08) como `READ`.
- En la ficha: «Historial de cambios» (menú ⋮ o sección) que muestra, por versión, solo los campos que cambiaron
  respecto a la siguiente (antes → después), con el nombre de quien lo cambió.
- `PatientApi.versions(...)`, con el mismo patrón que las demás APIs.

## Toca
`server:patients/PatientRoutes.kt`, `app:patients/PatientApi.kt`, `app:patients/PatientOverview.kt`, strings,
tests.

## Hecho cuando
Un test del servidor edita dos veces y obtiene dos versiones en orden, con autor.
