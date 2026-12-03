# T23 · Receta (solo las partes verificadas)

**Requisito:** R-43 (P2), solo lo verificado · LOS arts. 7 g, 167 y 168 ✅; Res. ACESS‑2022‑0046 ✅;
AM 5216 art. 3 ✅ (integridad)

## Fuera de alcance
El formato detallado del AM 0031‑2020 (bloques, desprendible de indicaciones, validez de antimicrobianos): su
fuente es ⚠️.

## Objetivo
El profesional registra una prescripción ligada a la consulta. Queda legible, con el genérico primero, y no se
puede editar después de emitida.

## Qué hacer
- `core`: `Prescription(consultationId, items, issuedAt, authorEmail, status: EMITIDA | ANULADA, replacesId)`, con
  `Item(genericName, brandName?, concentration, form, route, quantity, dose, frequency, duration)`.
- **Solo prescriben** medicina, odontología y obstetricia (LOS art. 168), según `StaffType` (T07). El servidor
  lo exige.
- Texto escrito, no a mano (art. 167: no se aceptan recetas ilegibles); el **genérico va primero** (art. 7 g).
- Inmutable: anular y volver a emitir conserva la original (R-12).
- **Psicotrópicos y estupefacientes** (ACESS‑2022‑0046): solo se *registra* la prescripción con la cédula del
  paciente, el número de historia y el diagnóstico CIE‑10; un medicamento por receta y un máximo de 90 días.
  **No** se genera el formato oficial de ACESS (su número y su QR son de ACESS).
- Imprimir usa el generador de T17, con los datos del profesional de T18.
- R-46: no se envía al paciente por correo ni por notificación.

## Toca
`core:` (nuevo), `server:` (tablas y rutas), `app:consultations/`, strings, tests.

## Hecho cuando
Hay tests de que recepción y enfermería no pueden emitir, de que una receta emitida no se edita (anular la
conserva) y de que una receta especial con dos medicamentos o 91 días se rechaza.
