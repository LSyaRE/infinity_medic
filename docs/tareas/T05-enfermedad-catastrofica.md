# T05 · Enfermedad catastrófica: la cédula en lugar del nombre

**Requisito:** R-08 (P1) · AM 5216 art. 13 ✅

## Objetivo
Un paciente marcado con **enfermedad catastrófica o rara** (VIH/SIDA, tuberculosis activa, cáncer, entre otras)
aparece con su **número de cédula en lugar del nombre** en listados, impresiones y documentos.

## Qué hacer
- Marca `catastrophic: Boolean` en el paciente. Solo la cambia el personal clínico (T07, si existe). Es un dato
  clínico: guárdalo con lo clínico (T06).
- Una sola función en `core` decide la etiqueta visible: `displayLabel(patient)` devuelve el documento cuando está
  marcado. Úsala en la tabla, la búsqueda, el título de la ventana, los snackbars, los PDF (T17) y las
  exportaciones (T15, T16).
- La ficha muestra el documento. El nombre solo aparece al pulsar «Mostrar nombre», y ese acceso queda en la
  bitácora (T08).
- Añade el campo a `PATIENT_FIELDS`.

## Toca
`core:patients/Patient.kt`, `server:` (columna y respuesta), `app:patients/PatientsTable.kt`, `PatientSearch.kt`,
`PatientOverview.kt`, `MainScreen.kt` (títulos y snackbars), el generador de PDF si existe, strings, tests.

## Hecho cuando
- Un test de `core` cubre `displayLabel`.
- Buscando en el código no queda ningún lugar que muestre `name` sin pasar por `displayLabel`.
