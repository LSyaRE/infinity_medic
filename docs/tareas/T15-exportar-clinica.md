# T15 · Exportar todo a la clínica al terminar el contrato

**Requisito:** R-33 (P1) · Reglamento LOPDP art. 46 ✅

## Objetivo
Al terminar el contrato, Infinity Clinic **entrega a la clínica todos sus datos** y solo después elimina todas
sus copias.

## Qué hacer
- `GET /clinics/{id}/export`, solo para el administrador: un ZIP con JSON por entidad (clínica, sucursales,
  equipo, pacientes, versiones de pacientes, consultas y sus versiones si existen, bitácora si existe) y un
  `LEEME.txt` que describe el formato. Usa los mismos tipos serializables de `core`.
- Lo registra en la bitácora (T08) como `EXPORT`, y guarda `exported_at` en la clínica.
- El nombre del archivo no lleva datos identificativos (como en R-40): `infinity-clinic-export-<fecha>.zip`.
- **Eliminar tras el contrato:** `POST /clinics/{id}/terminate`, solo para el administrador. Exige un
  `exported_at` posterior al último cambio de la clínica y que se escriba el nombre de la clínica para
  confirmar. Borra físicamente la clínica y todos sus datos. Es la única purga de historias permitida: la pide la
  clínica responsable, después de recibir sus datos.
- En la app: «Exportar todos los datos» y «Terminar y eliminar» en la edición de la clínica (zona de peligro).

## Toca
`server:clinics/ClinicRoutes.kt` (o un archivo nuevo `server:clinics/ExportRoutes.kt`), `server:Database.kt`,
`app:clinics/ClinicUi.kt`, `app:clinics/ClinicApi.kt`, strings, tests.

## Hecho cuando
Un test del servidor exporta, comprueba que el ZIP trae los pacientes, rechaza `terminate` sin exportar y lo
acepta después.
