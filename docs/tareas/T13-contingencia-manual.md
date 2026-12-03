# T13 · Procedimiento para cuando el sistema se cae

**Requisito:** R-26 (P1) · AM 0009‑2017, disposición general única ✅; AM 115 arts. 13–19 (plan de
contingencia) ✅

## Objetivo
La clínica sabe qué hacer si no puede usar la app, y lo que se registró en papel entra después sin perder la
fecha real de la atención.

## Qué hacer
- `docs/operacion/contingencia.md` (no en `docs/legal/`): qué hacer si se cae el servidor central (la app de
  escritorio sigue trabajando en local), si se cae la computadora (formularios en papel 001 y 002 del MSP) y cómo
  transcribir después.
- Cuando existan las consultas (T19), un campo opcional `attendedAt` (la fecha real) distinto de `createdAt`, y la
  marca `transcribedFromPaper`, para no falsear la cronología (AM 115 art. 5). Si T19 no está hecha, deja esta
  parte anotada en T19 y termina solo el documento.
- En la app de escritorio, un indicador visible de «Trabajando sin el servidor central» cuando la sincronización
  no llega (ya existe `SyncError.NETWORK`): que se vea fuera de Ajustes.

## Toca
`docs/operacion/contingencia.md` (nuevo), `app:sync/SyncUi.kt` y la cabecera de `MainScreen`, strings.

## Hecho cuando
El documento existe y está enlazado desde el README, y el indicador aparece cuando el servidor remoto no responde.
