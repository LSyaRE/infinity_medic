# T06 · Separar identificación de datos clínicos

**Requisito:** R-14 (P1) · AM 5216 art. 38 ✅ («deben estar separados»)

## Objetivo
Los datos clínicos se guardan aparte de los de identificación, para poder protegerlos y mostrarlos por separado
(T07).

## Estado actual
`Patients` mezcla identificación con `bloodType`, `allergies`, `conditions` y `medications`.

## Qué hacer
- Tabla nueva `patient_clinical(clinic_id, document, blood_type, allergies, conditions, medications, version)`.
  Migra los datos y quita esas columnas del uso (SQLite no las borra; deja de leerlas).
- Sus ediciones guardan versión (R-12), igual que `PatientVersions`: cada cambio deja la versión anterior con autor
  y fecha.
- En la API: `PatientSummary` sigue llevando los campos para quien puede verlos. El servidor los arma con un join.
  T07 los quitará para quien no puede.
- Los registros clínicos que lleguen después (consultas, T19) ya nacen separados.

## Toca
`server:Database.kt`, `server:patients/PatientRoutes.kt`, tests del servidor. La app no debería cambiar.

## Hecho cuando
- Una base vieja migra sin perder datos.
- Los tests existentes de pacientes pasan, y uno nuevo comprueba que los datos clínicos están en `patient_clinical`.
