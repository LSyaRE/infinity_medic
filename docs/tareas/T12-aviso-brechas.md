# T12 · Aviso de brechas a las clínicas en 2 días

**Requisito:** R-25 (P0) · LOPDP art. 43 ✅; SPDP‑2026‑0040‑R art. 11 ✅ (el encargado avisa al responsable en
**2 días**)

## Objetivo
Si hay una vulneración de datos, Infinity Clinic (el encargado) puede avisar en menos de 2 días a cada clínica
afectada (la responsable), y queda constancia de cuándo se avisó y de cuándo la clínica lo vio.

## Qué hacer
- **Procedimiento escrito** en `docs/operacion/incidentes.md` (no en `docs/legal/`): quién detecta, quién decide,
  plazos (2 días al responsable; la clínica notifica en servicios.spdp.gob.ec), qué datos lleva el aviso
  (qué pasó, qué datos, desde cuándo, qué se hizo, contacto) y una plantilla.
- **En el servidor**, `incidents(id, created_at, title, body, affected_clinic_ids)` y
  `incident_acks(incident_id, clinic_id, email, at)`. Un incidente se crea con
  `POST /admin/incidents`, protegido por un token de operador que se lee de una variable de entorno
  (`OPERATOR_TOKEN`). No es una cuenta de usuario.
- **En la app**, el administrador de una clínica afectada ve un aviso fijo hasta pulsar «Entendido», que registra
  el acuse.
- R-46: el aviso va a la clínica, no a los pacientes.

## Toca
`docs/operacion/incidentes.md` (nuevo), `server:` (tablas y ruta), `app:` (aviso en `MainScreen` o
`ClinicGate`), strings, tests.

## Hecho cuando
Un test del servidor crea un incidente con el token, lo ve el administrador de la clínica afectada, no lo ve otra
clínica, y el acuse queda guardado.
