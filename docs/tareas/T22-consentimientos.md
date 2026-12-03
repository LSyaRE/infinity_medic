# T22 · Consentimiento informado (formulario 024)

**Requisito:** R-15 (P2) · AM 5316 ✅ ([consentimiento-informado.md](../legal/consentimiento-informado.md) §1–3)

## Objetivo
Se registra el consentimiento informado de un procedimiento, con sus estados **aceptado, negado y revocado**, las
firmas y el documento adjunto.

## Qué hacer
- Lee §1 (cuándo es obligatorio), §2 (quién firma) y §3 (campos y textos fijos) del documento legal.
- `core`: `Consent` con las secciones a–f de §3, `status` (`ACEPTADO`, `NEGADO`, `REVOCADO`), quien firma
  (paciente o representante, de T04, con cédula, parentesco y teléfono), profesional (de T18), testigo en la
  negativa, y fechas.
- Inmutable (R-12): revocar o negar añade un registro nuevo que apunta al consentimiento, con su fecha. Nunca se
  edita el original.
- Los textos fijos (declaratoria, negativa, revocatoria) se copian **literales** de §3.
- Adjunto: imagen o PDF escaneado con las firmas, de máximo unos MB y validado por sus *magic bytes*, como el logo.
- La huella del analfabeto es un dato biométrico, regulado por la SPDP‑2026‑0039‑R (⚠️): no la digitalices; basta
  el escaneo firmado.
- UI: sección «Consentimientos» en la ficha, cerca de las consultas.

## Toca
`core:` (nuevo), `server:` (tablas y rutas), `app:` (nuevo), strings, tests.

## Hecho cuando
Hay tests de aceptar y luego revocar (los dos registros quedan, y el estado vigente es revocado) y de exigir
representante si el paciente es menor.
