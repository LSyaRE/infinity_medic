# T19 · Consulta inmutable con autor y CIE‑10 (servidor)

**Requisitos:** R-10 (P0), R-11 (P0), R-12 (P0), R-13 (P1) · AM 115 arts. 4 y 5 ✅; AM 5216 art. 3 ✅;
LCE art. 7 ✅; CIE‑10 2018 ✅ ([software-clinico §5](../legal/software-clinico.md))

## Objetivo
Existe la entidad **Consulta** (formulario 002). Guarda quién la hizo y cuándo, nunca se edita ni se borra, y sus
diagnósticos llevan código, sistema y versión.

## Qué hacer
- `core`: `Consultation(id, clinicId, document, branchId, authorEmail, createdAt, reason, history,
  currentIllness, vitals, exam, diagnoses, plan, replacesId)`.
  - `vitals`: presión, frecuencia cardiaca, frecuencia respiratoria, temperatura, saturación, peso y talla, todos
    opcionales.
  - `Diagnosis(code, description, system = "CIE-10", version = "2018", kind: PRESUNTIVO | DEFINITIVO)`.
  - La validación vive en `core`.
- `server`: tablas `consultations` y `consultation_diagnoses`, separadas de la identificación (R-14).
  - `POST /clinics/{id}/patients/{document}/consultations`: el autor sale del token (R-11), y la fecha la pone el
    servidor.
  - `GET ...` devuelve las consultas en orden cronológico.
  - **No hay PUT ni DELETE.** Una corrección es un POST con `replacesId`: la original se conserva y se marca como
    reemplazada (R-12).
- Valida el código CIE‑10 contra el catálogo (T20) cuando exista.
- Si T07 está hecha, solo crea consultas quien `seesClinical`.
- **Pendiente de T13 (R-26):** `attendedAt` opcional (fecha real de la atención, la pone el cliente; si falta, es
  `createdAt`; no puede ser futura) y `transcribedFromPaper: Boolean = false`. `createdAt` la sigue poniendo el
  servidor, para no falsear la cronología (AM 115 art. 5). El orden cronológico del `GET` usa `attendedAt`. Ver
  [`docs/operacion/contingencia.md`](../operacion/contingencia.md) §3.
- El contenido detallado del 002 en `historia-clinica §3` es ⚠️: usa solo los campos de R-10 y deja el resto para
  cuando se verifique.

## Toca
`core:` (archivo nuevo `consultations/Consultation.kt`), `server:Database.kt`, `server:` (rutas nuevas),
`server:clinics/ClinicRoutes.kt` (montarlas), tests.

## Hecho cuando
Hay tests de crear, listar y corregir (la original sigue ahí, enlazada), de que PUT y DELETE no existen, y de que
el autor es el usuario del token, aunque el cuerpo diga otro.
