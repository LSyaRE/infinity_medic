# T03 · Tipo de documento, validar la cédula y número de historia único

**Requisitos:** R-02 y R-03 (P0) · AM 115 art. 10 ✅; AM 115 arts. 5 y 10 ✅

## Objetivo
Cada paciente tiene **tipo de documento** (cédula, pasaporte o carné de refugiado) y número. La cédula se
valida con el dígito verificador. El documento es el número de historia clínica, único dentro del conjunto de
clínicas que comparten pacientes.

## Fuera de alcance
"Sin documento" y su código temporal de 17 dígitos: el formato está en el AM 4934, que no se leyó. No lo añadas.

## Qué hacer
- `enum DocumentType { CEDULA, PASAPORTE, REFUGIADO }` en `core`, y el campo en `PatientSummary` y en `Patients`.
- `isValidCedula(text)` en `core`, con módulo 10: 10 dígitos; provincia `01`–`24` o `30`; tercer dígito menor que
  6; coeficientes `2,1,2,1,2,1,2,1,2` sobre los 9 primeros (si un producto pasa de 9, se le resta 9); el
  verificador es `(10 - suma % 10) % 10`.
  Pruébalo con cédulas válidas e inválidas conocidas.
- Error nuevo `PatientError.DOCUMENT_INVALID`, en el formulario y en el servidor.
- **R-03:** al crear, el servidor rechaza el documento si ya existe en cualquier clínica que comparte con esta
  (`ClinicService.visibleIds`), no solo en la misma clínica.
- Migración: a los pacientes existentes se les asigna `CEDULA` si el número es válido; si no, el tipo queda vacío y
  se pide completarlo en la ficha.
- Añade `documentType` a `PATIENT_FIELDS`.

## Toca
`core:patients/Patient.kt`, `server:Database.kt`, `server:patients/PatientRoutes.kt`,
`app:patients/NewPatientDialog.kt`, `PatientOverview.kt`, strings, tests.

## Hecho cuando
Hay tests de la cédula en `core` y un test del servidor para un duplicado entre clínicas que comparten.
