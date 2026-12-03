# T21 · Pantalla de consultas

**Requisitos:** R-10, R-11 y R-12 (P0) · ver [T19](T19-consulta-servidor.md)

## Objetivo
Desde la ficha del paciente se ven sus consultas en orden cronológico, se registra una nueva y se corrige una
existente sin borrar la original.

## Qué hacer
- `app:consultations/`: `ConsultationApi` (con `server: () -> String` como las demás APIs) y una pestaña o
  sección «Consultas» en la ficha (`app:patients/PatientOverview.kt`).
- Formulario por pasos, como `NewPatientDialog`: motivo y enfermedad actual → signos vitales → examen →
  diagnósticos (`DiagnosisPicker`, de T20) → plan.
- Cada consulta muestra autor (nombre del perfil) y fecha. «Corregir» abre el formulario con los datos y guarda
  una consulta nueva con `replacesId`. La lista muestra la vigente y permite ver las versiones anteriores.
- Oculta todo a quien no `seesClinical` (T07).
- Reutiliza `EmptyState`, `OverflowMenu`, `LoadingButton` y `ConfirmDialog` de `app:ui/`.

## Toca
`app:consultations/*` (nuevo), `app:patients/PatientOverview.kt`, strings, tests de la lógica que no sea UI.

## Hecho cuando
En la app de escritorio se puede registrar una consulta con un diagnóstico CIE‑10, corregirla y ver las dos
versiones.
