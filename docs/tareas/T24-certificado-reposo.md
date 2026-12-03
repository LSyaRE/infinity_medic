# T24 · Certificado de reposo para el IESS

**Requisito:** R-44 (P2) · instructivo IESS 10.1 ✅; trámite en gob.ec (22‑dic‑2025) ✅
([recetas-y-certificados §2](../legal/recetas-y-certificados.md))

## Objetivo
El profesional emite un certificado de reposo que el IESS acepta: días en números y letras, desde y hasta,
CIE‑10, y sin pasar del máximo de días que le corresponde.

## Qué hacer
- Lee §2 entero: lleva los 9 puntos del instructivo y los datos adicionales de gob.ec.
- `core`:
  - `numberToSpanishWords(n)` («tres», «quince», «treinta»), reutilizable y con tests;
  - `RestCertificate(consultationId, from, to, days, diagnosis, hospitalization?, ...)`;
  - `maxRestDays(staffType, specialty, tipología)` según la tabla de §2. La tipología sale de la sucursal (T26).
    Los odontólogos, solo por salud oral.
- Días, nunca horas. `days == to - from + 1`.
- Inmutable: anular y volver a emitir (R-12).
- PDF con el generador de T17, en «papel membretado» (datos de la clínica y la sucursal) y con los datos del
  profesional de T18. Si está T25, la firma electrónica va en la modalidad virtual (1 a 30 días).

## Toca
`core:` (nuevo), `server:` (tablas, rutas y PDF), `app:consultations/`, strings, tests.

## Hecho cuando
Hay tests de `numberToSpanishWords`, de rechazar 4 días para un médico general de consulta externa y de que el PDF
muestra los días en números y en letras.
