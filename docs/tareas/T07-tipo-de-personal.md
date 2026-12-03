# T07 · Permisos por tipo de personal

**Requisito:** R-21 (P0) · AM 5216 arts. 14 y 27 ✅

## Objetivo
La **cadena sanitaria** (medicina, odontología, psicología, obstetricia, enfermería, estadística, trabajo social)
ve lo clínico. **Recepción y administración** ven solo la identificación. Se combina con los roles actuales
(administrador, jefe de sucursal, trabajador).

## Qué hacer
- `enum StaffType { MEDICINA, ODONTOLOGIA, PSICOLOGIA, OBSTETRICIA, ENFERMERIA, ESTADISTICA, TRABAJO_SOCIAL,
  RECEPCION, ADMINISTRACION }` en `core`, con `val seesClinical: Boolean`.
- Cada miembro tiene su `staffType` (`Members` y `Member`). El administrador también: columna en `Clinics`
  (`owner_staff_type`), que se elige al crear la clínica.
- Servidor: si quien llama no `seesClinical`, las respuestas de pacientes llegan **sin** campos clínicos y se
  rechazan sus escrituras clínicas (403). Hazlo en un solo lugar del servidor, no en cada ruta.
- App: el equipo (`app:clinics/TeamUi.kt`) pide el tipo al añadir a alguien; la ficha y el formulario ocultan lo
  clínico a quien no lo ve.
- `Clinic` expone `myStaffType`, para que la app sepa qué mostrar.

## Toca
`core:clinics/Clinic.kt`, `server:Database.kt`, `server:clinics/*`, `server:patients/PatientRoutes.kt`,
`app:clinics/TeamUi.kt`, `app:patients/*`, strings, tests.

## Hecho cuando
Un test del servidor comprueba que recepción recibe un paciente sin alergias y no puede escribirlas, y que
medicina sí puede.
