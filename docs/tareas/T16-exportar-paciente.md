# T16 · Exportar los datos de un paciente (portabilidad)

**Requisito:** R-41 (P2) · LOPDP art. 17 ✅. La SPDP‑2026‑0051‑R, que la desarrolla, es ⚠️: no inventes
requisitos de formato que vengan de ella.

## Objetivo
El paciente puede llevarse sus datos en un **formato estructurado** y legible por máquina.

## Qué hacer
- `GET /clinics/{id}/patients/{document}/export`: JSON con identificación, contacto, datos clínicos, versiones,
  consultas (si existen) y documentos emitidos (si existen). Reutiliza el serializador de T15 si ya está.
- El nombre del archivo no lleva datos identificativos (como en R-40), por ejemplo `paciente-<aleatorio>.json`.
- Se registra en la bitácora (T08) como `EXPORT`.
- Solo lo descarga personal clínico (T07), o lo que T07 decida para recepción.
- En la app: «Exportar datos del paciente» en el menú ⋮ de la ficha.

## Toca
`server:patients/PatientRoutes.kt` (o un archivo nuevo), `app:patients/*`, strings, tests.

## Hecho cuando
Un test del servidor exporta un paciente con una versión y comprueba que el JSON se puede volver a leer con los
tipos de `core`.
