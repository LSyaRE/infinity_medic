# T17 · PDF de la historia con «CONFIDENCIAL»

**Requisito:** R-40 (P1) · AM 5216 arts. 28, 30 y 33, y disposición general 1.ª ✅

## Objetivo
La historia de un paciente se exporta en PDF con **«CONFIDENCIAL» en el margen superior de cada página** y **sin
datos identificativos en el nombre del archivo ni en el asunto**.

## Qué hacer
- Se genera en el servidor, para que funcione en todas las plataformas: `GET /clinics/{id}/patients/{document}/pdf`,
  con Apache PDFBox (revisa la licencia) en `server`.
- Contenido: datos de la clínica y la sucursal; identificación (con `displayLabel` si existe T05); datos
  clínicos; consultas en orden cronológico con su autor y fecha (T19); correcciones marcadas como versiones.
- Cabecera de todas las páginas: «CONFIDENCIAL». Pie: página X de Y y fecha de emisión.
- El nombre del archivo es aleatorio (`historia-<aleatorio>.pdf`), nunca el nombre ni la cédula.
- Se registra en la bitácora (T08) como `PRINT`.
- En la app: «Descargar historia (PDF)» en el menú ⋮ de la ficha. En escritorio se guarda con un diálogo de
  archivo; en web, como descarga.
- Deja la función de generar PDF reutilizable: T24 y T25 la usarán.

## Toca
`server/build.gradle.kts`, `gradle/libs.versions.toml`, `server:` (archivo nuevo de PDF y ruta), `app:patients/*`,
strings, tests.

## Hecho cuando
Un test genera el PDF, lo lee con PDFBox y encuentra «CONFIDENCIAL» en cada página, y comprueba que la cabecera
`Content-Disposition` no contiene el nombre ni el documento.
