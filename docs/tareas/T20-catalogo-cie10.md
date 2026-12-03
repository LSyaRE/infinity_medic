# T20 · Catálogo CIE‑10 2018

**Requisito:** R-13 (P1) · AM 115 («versión 2018») ✅

## Objetivo
La app busca diagnósticos por código o por texto en la **CIE‑10 en español, versión 2018**, sin inventar códigos.

## Qué hacer
- Consigue el catálogo oficial en español, de una fuente con licencia que permita usarlo (MSP, OPS/OMS). Anota la
  fuente y la licencia en `core/src/commonMain/resources/cie10/LEEME.md` (o donde vayan los recursos). **Si no
  encuentras una fuente con licencia clara, para y avisa**: no generes códigos.
- Formato compacto (CSV o JSON: código, descripción), cargado una vez.
- `core`: `Cie10.search(query, limit)`, que busca por prefijo de código o por palabras sin tildes, y
  `Cie10.find(code)`.
- Componente de UI reutilizable `DiagnosisPicker` en `app:ui/` (una línea en la sección *Patterns* de `DESIGN.md`,
  según `CLAUDE.md`), con KDoc y `@Preview`.

## Toca
`core:` (archivo nuevo y recurso), `app:ui/DiagnosisPicker.kt`, `DESIGN.md`, strings, tests.

## Hecho cuando
Hay tests de búsqueda por código («J06»), por texto con y sin tildes («infeccion respiratoria») y del límite de
resultados.
