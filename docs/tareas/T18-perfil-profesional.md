# T18 · Perfil profesional: cédula, profesión, especialidad y registro ACESS

**Requisito:** R-42 (P1) · ACESS‑2022‑0046 ✅ (registro del título en ACESS); LOS art. 168 ✅

## Objetivo
El perfil de cada profesional tiene **cédula, profesión, especialidad, registro ACESS y teléfono**, que se
imprimen en recetas, certificados y PDF.

## Estado actual
`Profile` (`core:auth/Profile.kt`) tiene `title` y `license`, ambos texto libre.

## Qué hacer
- Campos: `cedula` (validada con `isValidCedula` si T03 existe; si no, con una función propia en `core` que T03
  reutilice), `profession` (texto o enum: medicina, odontología, obstetricia, enfermería, psicología, otra),
  `specialty` (texto) y `acessRegistration`, que reemplaza el uso de `license` (migra el valor).
- El registro ACESS no tiene un formato público verificado (⚠️): texto libre, sin validar el formato.
- Formulario en `app:auth/ProfileScreen.kt`; columnas en `Users`; validación en `core`.
- Añade los campos a `PROFILE_FIELDS` (sync).

## Toca
`core:auth/Profile.kt`, `server:Database.kt`, `server:auth/AuthRoutes.kt`, `app:auth/ProfileScreen.kt`,
`app:sync/SyncEngine.kt`, strings, tests.

## Hecho cuando
Hay un test de servidor que guarda y relee el perfil con los campos nuevos, y uno de `core` que rechaza una cédula
inválida.
