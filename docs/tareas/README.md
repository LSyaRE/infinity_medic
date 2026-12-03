# Tareas pendientes (cumplimiento legal y sincronización)

Cada archivo es **una tarea pequeña e independiente**, pensada para que la haga un agente por su cuenta.
Lee primero este índice y luego **solo** tu archivo.

## Qué entra y qué no

Entran los requisitos de [`docs/legal/requisitos-producto.md`](../legal/requisitos-producto.md) **verificados** (sin ⚠️
en su fila y con una fuente ✅ en [`fuentes.md`](../legal/fuentes.md)) que la app aún no cumple, más lo que le
falta a la sincronización de escritorio. Si una parte de un requisito viene de una fuente ⚠️ o no leída, esa parte
queda fuera y la tarea lo dice.

**Fuera, y por qué:**

| Requisito | Motivo |
|---|---|
| R-04, R-05, R-24 | Marcados ⚠️ (formulario 001 no oficial, borrador de la SPDP) |
| R-02: código temporal de 17 dígitos | El AM 4934, que define el formato, no se leyó |
| R-16 (aviso y EPI 1) | La lista de enfermedades y el formato vienen del SIVE (⚠️) |
| R-43: partes del AM 0031‑2020 | Fuente ⚠️ (reproducción). La parte ✅ está en [T23](T23-receta.md) |
| R-30: plazo de 15 años | Vigencia ⚠️. El borrado lógico ya se cumple |
| R-34 | Solo aplica si la app factura, y no lo hace |
| R-60 a R-64 | No son código (contratos, política, DPD, evaluación de impacto) |
| R-07, R-20 | Ya se cumplen (contacto de emergencia; cuentas personales por correo) |

## Reglas para todas las tareas

1. Sigue [`CLAUDE.md`](../../CLAUDE.md): componentes reutilizables, KDoc en inglés, textos en
   `values/strings.xml` (es) y `values-en/strings.xml` (en), colores desde `MaterialTheme`.
2. **Cita el requisito** (`R-xx`) en el KDoc y en el commit. No edites `docs/legal/`.
3. **Registros clínicos inmutables (R-12):** no se editan ni se borran. Una corrección es una versión nueva que
   apunta a la anterior, con autor y fecha (R-11). Borrados solo lógicos.
4. **R-46:** ninguna notificación o correo al paciente lleva diagnósticos ni datos clínicos.
5. **Validación compartida:** las reglas van en `core` y las usan la app (aviso inmediato) y el servidor (la que
   manda).
6. **Columnas nuevas** en el servidor: con `addMissing(...)` en `Database.kt`, para que las bases existentes migren.
7. **Sincronización:** si añades campos a `PatientSummary`, `Clinic`, `Branch` o `Profile`, súmalos a
   `PATIENT_FIELDS` / `CLINIC_FIELDS` / `BRANCH_FIELDS` / `PROFILE_FIELDS` en `app/shared/.../sync/SyncEngine.kt`.
8. **Pruebas:** deja al menos un test que falle si la lógica se rompe. Antes de terminar, corre
   `./gradlew :core:jvmTest :server:test :app:shared:jvmTest :app:desktopApp:test :app:shared:compileKotlinWasmJs`.
9. Trabaja en tu propio worktree o rama (`tarea/Txx`). No hagas merge: deja la rama lista y resume qué hiciste.
10. Al terminar, marca tu fila de la tabla de abajo como ✅.

Rutas abreviadas en las tareas:

- `server:` → `server/src/main/kotlin/com/luminesway/infinityclinic/`
- `core:` → `core/src/commonMain/kotlin/com/luminesway/infinityclinic/`
- `app:` → `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/`

## Olas (qué se puede hacer a la vez)

Las tareas de una misma ola tocan archivos distintos, o solo añaden líneas a listas compartidas (`Database.kt`,
`*_FIELDS`, `strings.xml`, una opción más en el menú ⋮), que se integran sin conflictos reales. Las rutas
nuevas van en archivos nuevos. Una ola empieza cuando terminó la anterior.
Las tareas del modelo de paciente van en cadena (T02 → T03 → T06 → T04 → T05 → T14) porque tocan los mismos
archivos.

| Ola | Tareas |
|---|---|
| 1 | T01, T02, T08, T09, T10, T12, T13, T18, T20, T26, S04 |
| 2 | T03, T07, T11, T19 |
| 3 | T06, T21, T15, S01 |
| 4 | T16, T17, S02 |
| 5 | T04, T23, T24 |
| 6 | T05, T22, T25 |
| 7 | T14, S03, S05 |

## Tareas

| ID | Tarea | Req. | Prioridad | Depende de | Estado |
|---|---|---|---|---|---|
| [T01](T01-purga-cuentas.md) | La purga de cuentas cerradas no borra datos clínicos | R-31 | **P0 (incumple)** | — | ✅ |
| [T02](T02-nombres-separados.md) | Apellidos y nombres en campos separados | R-01 | P0 | — | ✅ |
| [T03](T03-tipo-documento.md) | Tipo de documento, validar la cédula y HC única | R-02, R-03 | P0 | T02 | ✅ |
| [T04](T04-representante-legal.md) | Representante legal de menores e incapaces | R-06 | P0 | T06 | ✅ |
| [T05](T05-enfermedad-catastrofica.md) | Enfermedad catastrófica: la cédula en lugar del nombre | R-08 | P1 | T04, T17 | ✅ |
| [T06](T06-separar-datos-clinicos.md) | Separar identificación de datos clínicos | R-14 | P1 | T03 | ✅ |
| [T07](T07-tipo-de-personal.md) | Permisos por tipo de personal | R-21 | P0 | — | ✅ |
| [T08](T08-bitacora-accesos.md) | Bitácora de accesos inalterable | R-22 | P0 | — | ✅ |
| [T09](T09-cifrado-base-local.md) | Cifrar la base de datos de escritorio | R-23 | P0 | — | ✅ |
| [T10](T10-tls.md) | Exigir TLS fuera de la computadora | R-23 | P0 | — | ✅ |
| [T11](T11-respaldos-cifrados.md) | Respaldos cifrados y probados | R-23 | P0 | T09 | ✅ |
| [T12](T12-aviso-brechas.md) | Aviso de brechas a las clínicas en 2 días | R-25 | P0 | — | ✅ |
| [T13](T13-contingencia-manual.md) | Procedimiento para cuando el sistema se cae | R-26 | P1 | — | ✅ |
| [T14](T14-eliminacion-contacto.md) | Solicitud de eliminación: contacto sí, historia no | R-32 | P1 | T05 | ✅ |
| [T15](T15-exportar-clinica.md) | Exportar todo a la clínica al terminar el contrato | R-33 | P1 | T19 | ✅ |
| [T16](T16-exportar-paciente.md) | Exportar los datos de un paciente (portabilidad) | R-41 | P2 | T15 | ✅ |
| [T17](T17-pdf-historia.md) | PDF de la historia con «CONFIDENCIAL» | R-40 | P1 | T19 | ✅ |
| [T18](T18-perfil-profesional.md) | Perfil profesional: cédula, profesión, especialidad, ACESS | R-42 | P1 | — | ✅ |
| [T19](T19-consulta-servidor.md) | Consulta inmutable con autor y CIE‑10 (servidor) | R-10 a R-13 | P0 | T20 | ✅ |
| [T20](T20-catalogo-cie10.md) | Catálogo CIE‑10 2018 | R-13 | P1 | — | ✅ |
| [T21](T21-consulta-ui.md) | Pantalla de consultas | R-10 a R-12 | P0 | T19, T07 | ✅ |
| [T22](T22-consentimientos.md) | Consentimiento informado (formulario 024) | R-15 | P2 | T04, T21 | ✅ |
| [T23](T23-receta.md) | Receta (solo las partes verificadas) | R-43 | P2 | T21, T07, T18, T17 | ✅ |
| [T24](T24-certificado-reposo.md) | Certificado de reposo para el IESS | R-44 | P2 | T21, T17, T26 | ✅ |
| [T25](T25-firma-electronica.md) | Firma electrónica de PDF (PAdES) | R-45 | P2 | T17, T23, T24 | ✅ |
| [T26](T26-datos-sucursal.md) | Tipología, RUES y permiso ACESS de cada sucursal | R-50 | P2 | — | ✅ |
| [S01](S01-sync-bajar-datos.md) | Sincronización: bajar lo creado en el servidor | — | — | — | ✅ |
| [S02](S02-sync-clinicas-miembro.md) | Sincronización: clínicas donde la cuenta es miembro | — | — | S01 | ✅ |
| [S03](S03-historial-versiones.md) | Ver el historial de versiones de un paciente | R-12 | P1 | T14 | ✅ |
| [S04](S04-puerto-configurable.md) | Puerto del servidor configurable | — | — | — | ✅ |
| [S05](S05-sync-registros-clinicos.md) | Sincronizar consultas y documentos clínicos | R-12 | — | T19, S02, T22, T23, T24 | ✅ |
