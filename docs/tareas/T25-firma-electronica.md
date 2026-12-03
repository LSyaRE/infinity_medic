# T25 · Firma electrónica de PDF (PAdES)

**Requisito:** R-45 (P2) · LCE arts. 14 y 53 ✅ ([software-clinico §2](../legal/software-clinico.md))

## Objetivo
El profesional firma electrónicamente los PDF (historia, certificado, receta) con su certificado `.p12`, y la
firma valida en FirmaEC.

## Qué hacer
- La firma ocurre **en la computadora del profesional** (app de escritorio). El `.p12` y su contraseña nunca van
  al servidor ni se guardan en texto plano.
- PDFBox y BouncyCastle (revisa las licencias) para firmar en PAdES (PAdES‑B‑B como mínimo) sobre el PDF de T17.
- Flujo: «Firmar PDF» → elegir el `.p12` → contraseña → se guarda el PDF firmado. Opcionalmente, recordar la ruta
  del `.p12` (no la contraseña).
- La validación en FirmaEC es manual: documenta en el README cómo comprobarlo con la aplicación oficial.

## Toca
`app/shared/src/jvmMain/` o `app/desktopApp/`, la acción en la UI de documentos, `gradle/libs.versions.toml`,
README, strings, tests.

## Hecho cuando
Un test firma un PDF con un `.p12` de prueba generado en el test y verifica la firma con BouncyCastle.
