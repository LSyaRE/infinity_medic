# T02 · Apellidos y nombres en campos separados

**Requisito:** R-01 (P0) · instructivo IESS 10.1 (nombres como en la cédula) ✅

## Objetivo
El paciente tiene **apellido paterno, apellido materno, primer nombre y segundo nombre** en campos separados,
como en la cédula.

## Estado actual
`PatientSummary.name` (`core:patients/Patient.kt`) es un solo texto; la columna es `Patients.name`.

## Qué hacer
- Campos: `firstSurname` (obligatorio), `secondSurname` (opcional), `firstName` (obligatorio), `middleName` (opcional).
- Mantén un `fullName` derivado para mostrarlo ("Torres Pérez Ana María", el orden de la cédula) y para buscar.
- Migración: las filas viejas guardan el texto actual en `firstName`, y el paciente queda marcado como «revisar el
  nombre» (columna `name_needs_review`) hasta que alguien lo complete. Nunca adivines cómo partir un nombre.
- Validación en `core`: obligatorios y largo máximo. El formulario `app:patients/NewPatientDialog.kt` muestra
  cuatro campos.
- Actualiza la tabla, la búsqueda (`PatientSearch.kt`), la ficha (`PatientOverview.kt`), las iniciales y
  `PATIENT_FIELDS` (sync).

## Toca
`core:patients/Patient.kt`, `server:Database.kt`, `server:patients/PatientRoutes.kt`, `app:patients/*`,
`app:sync/SyncEngine.kt`, strings, tests de core y del servidor.

## Hecho cuando
- Crear, listar y buscar funcionan con los cuatro campos, y la búsqueda encuentra por cualquiera de ellos.
- Una base vieja migra sin perder el nombre.
