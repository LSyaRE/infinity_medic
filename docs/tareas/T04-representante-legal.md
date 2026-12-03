# T04 · Representante legal de menores e incapaces

**Requisito:** R-06 (P0) · AM 5316 (quién firma) ✅; LOPDP art. 21 (datos de menores) ✅

## Objetivo
Para menores de 18 años, o pacientes marcados como incapaces, se registra un **representante legal**: nombre,
cédula, parentesco y teléfono.

## Qué hacer
- Campos en el paciente: `representativeName`, `representativeDocument`, `representativeRelation`,
  `representativePhone`, y la marca `legallyIncapable`.
- Validación en `core`: los cuatro son obligatorios cuando `ageOn(today) < 18` o `legallyIncapable`. La cédula se
  valida con `isValidCedula` (T03).
- Un paso más en `NewPatientDialog`, que solo aparece cuando aplica, y una sección en la ficha.
- Si estos datos se guardan en la tabla de identificación o en la clínica (T06): son de identificación, no clínicos.
- Añade los campos a `PATIENT_FIELDS`.
- Consulta [`docs/legal/consentimiento-informado.md` §2](../legal/consentimiento-informado.md): el representante
  firma por el paciente; T22 usará estos datos.

## Toca
`core:patients/Patient.kt`, `server:Database.kt`, `server:patients/PatientRoutes.kt`, `app:patients/*`,
`app:sync/SyncEngine.kt`, strings, tests.

## Hecho cuando
Hay un test de `core` para la regla (menor sin representante = error; adulto sin representante = válido) y el
servidor rechaza un menor sin representante.
