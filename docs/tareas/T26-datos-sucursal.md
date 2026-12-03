# T26 · Tipología, RUES y permiso ACESS de cada sucursal

**Requisito:** R-50 (P2) · AM 00030‑2020 ✅; LOS art. 130 ✅ (el permiso vale un año)
([operacion-clinica §1](../legal/operacion-clinica.md))

## Objetivo
Cada sucursal guarda su **tipología**, su **Unicódigo RUES** y la **fecha de vencimiento de su permiso ACESS**, y la
app avisa antes de que venza.

## Qué hacer
- `core`: `enum Typology` con los códigos de la tabla de §1.2 (1‑1 … III‑3), y en `Branch`: `typology`,
  `ruesCode` y `permitExpiresOn: LocalDate?`.
- El formato del Unicódigo RUES no está verificado (⚠️): texto libre, sin validar el formato.
- Formulario de sucursal (`app:clinics/ClinicUi.kt`): un selector de tipología con su nombre legible, el RUES y la
  fecha.
- Aviso en la app cuando falten 30 días o menos para que venza el permiso, o ya haya vencido (para el
  administrador).
- Añade los campos a `BRANCH_FIELDS` (sync).
- T24 usará la tipología para el máximo de días de reposo.

## Toca
`core:clinics/Clinic.kt`, `server:Database.kt`, `server:clinics/ClinicRoutes.kt`, `app:clinics/ClinicUi.kt`,
`app:sync/SyncEngine.kt`, strings, tests.

## Hecho cuando
Hay un test de servidor que guarda y relee los campos, y uno de `core` para la regla del aviso de 30 días.
