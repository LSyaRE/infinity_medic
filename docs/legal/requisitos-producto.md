# Requisitos legales del producto (Infinity Clinic)

> Parte de la [base legal](README.md). Última revisión: **2026-12-02**.
> Cada requisito tiene un código (`R-xx`) para citarlo en código, issues y commits, y remite a su
> fuente. Prioridad: **P0** es obligatorio antes de usar la app con pacientes reales; **P1** antes de
> crecer o vender; **P2** cuando se construya la función.

## Datos del paciente

| ID | Requisito | Prioridad | Fuente |
|---|---|---|---|
| R-01 | Apellido paterno, apellido materno, primer nombre y segundo nombre **en campos separados**, como en la cédula | P0 | [historia-clinica §2](historia-clinica.md); certificados IESS 10.1 c |
| R-02 | Tipo de documento (cédula, pasaporte, carné de refugiado, sin documento) más número. **Validar la cédula** con el dígito verificador (módulo 10). Sin documento, código temporal de 17 dígitos | P0 | AM 115 art. 10 |
| R-03 | El número de historia clínica es el documento; es único por paciente dentro del conjunto de clínicas que comparten pacientes | P0 | AM 115 arts. 5 y 10 |
| R-04 | Dirección dividida en provincia, cantón y parroquia (catálogo del INEC), más teléfono | P1 | formulario 001 ⚠️ |
| R-05 | Autoidentificación étnica, estado civil, instrucción, ocupación y tipo de seguro (opcionales, marcados como sensibles cuando corresponda) | P1 | formulario 001, RDACAA ⚠️; LOPDP art. 4 |
| R-06 | **Representante legal** de menores e incapaces: nombre, cédula, parentesco y teléfono | P0 | AM 5316; LOPDP art. 21 |
| R-07 | Contacto de emergencia (**ya existe**) | — | formulario 001 |
| R-08 | Indicador de **enfermedad catastrófica**: en listados e impresiones se muestra la cédula en lugar del nombre | P1 | AM 5216 art. 13 |

## Registro clínico

| ID | Requisito | Prioridad | Fuente |
|---|---|---|---|
| R-10 | Entidad **Consulta** (formulario 002): motivo, antecedentes, enfermedad actual, signos vitales, examen, **diagnósticos CIE‑10** (presuntivo o definitivo) y plan | P0 | [historia-clinica §3](historia-clinica.md) |
| R-11 | Cada registro clínico guarda **quién lo hizo** (profesional) y cuándo; idealmente con firma electrónica | P0 | AM 115 art. 4; AM 0009‑2017 art. 10 |
| R-12 | **Registros clínicos inmutables**: no se editan ni se borran; las correcciones se agregan como una versión nueva que referencia a la original | P0 | AM 5216 art. 3; LCE art. 7 |
| R-13 | Los diagnósticos se guardan con **sistema y versión** (CIE‑10 2018) para poder pasar a la CIE‑11 | P1 | [software-clinico §5](software-clinico.md) |
| R-14 | Los datos de identificación se guardan separados de los datos clínicos | P1 | AM 5216 art. 38 |
| R-15 | Consentimientos (formulario 024) con estados de aceptado, negado y revocado, firmas y documento adjunto | P2 | [consentimiento-informado](consentimiento-informado.md) |
| R-16 | Aviso al registrar un diagnóstico de notificación obligatoria, y exportación EPI 1 | P2 | LOS art. 61; SIVE |

## Acceso y seguridad

| ID | Requisito | Prioridad | Fuente |
|---|---|---|---|
| R-20 | **Cuentas personales**, nunca compartidas | P0 | AM 5216 art. 15; AM 0009‑2017 |
| R-21 | Permisos por **tipo de personal**: la cadena sanitaria (médico, odontólogo, psicólogo, obstetriz, enfermería, estadística, trabajo social) ve lo clínico; la recepción y la administración solo la identificación. Se combina con los roles actuales (administrador, jefe de sucursal, trabajador) | P0 | AM 5216 arts. 14 y 27 |
| R-22 | **Bitácora de accesos** a historias clínicas (quién, qué paciente, cuándo, qué acción), inalterable | P0 | AM 5216 art. 8; LCE art. 8 |
| R-23 | Cifrado en tránsito (TLS) y en reposo, respaldos cifrados y probados | P0 | LOPDP art. 37; telesalud §7.2 |
| R-24 | Autenticación multifactor para el personal | P1 | LOPDP art. 37; borrador SPDP de salud ⚠️ |
| R-25 | Plan de respuesta a incidentes: avisar a la clínica en **2 días** ante una brecha | P0 | LOPDP art. 43; SPDP‑2026‑0040‑R |
| R-26 | Procedimiento manual para cuando el sistema se cae | P1 | AM 0009‑2017, Disp. Gen. única |

## Conservación y borrado

| ID | Requisito | Prioridad | Fuente |
|---|---|---|---|
| R-30 | **No se purgan historias clínicas.** Borrar un paciente es solo lógico. Conservar como mínimo **15 años desde la última atención** | P0 | [historia-clinica §5](historia-clinica.md) |
| R-31 | **Cerrar o borrar una cuenta de usuario no elimina datos clínicos.** Los pacientes pertenecen a la clínica, que es la responsable. La purga de cuentas cerradas a un año debe limitarse a datos de la cuenta (credenciales, preferencias), nunca a pacientes ni consultas | **P0** | AM 5216 arts. 5 y 16; LOPDP art. 18 |
| R-32 | Una petición de eliminación de un paciente borra contacto y marketing, pero **no** la historia clínica | P1 | LOPDP arts. 15 y 18 |
| R-33 | Al terminar el contrato con una clínica: exportarle **todo** y solo después eliminar todas las copias | P1 | Reglamento LOPDP art. 46 |
| R-34 | Los comprobantes tributarios se conservan 7 años (si se factura) | P2 | Reglamento de comprobantes art. 41 |

## Derechos y documentos

| ID | Requisito | Prioridad | Fuente |
|---|---|---|---|
| R-40 | Exportar la historia de un paciente en PDF con "CONFIDENCIAL" en el margen superior y **sin datos identificativos en el nombre del archivo ni en el asunto** | P1 | AM 5216 arts. 28, 30 y 33 y Disp. Gen. 1.ª |
| R-41 | Exportación en un formato estructurado (portabilidad) | P2 | LOPDP art. 17 |
| R-42 | Perfil del profesional: cédula, profesión, especialidad, **registro ACESS** y teléfono | P1 | AM 0031‑2020; ACESS‑2022‑0046 |
| R-43 | Recetas: DCI primero, cantidades en números y letras, CIE‑10, alergias, desprendible de indicaciones; no editables después de emitidas | P2 | [recetas-y-certificados §1](recetas-y-certificados.md) |
| R-44 | Certificados de reposo: días en números y letras, fechas desde y hasta, CIE‑10, máximo de días según el profesional y la tipología | P2 | [recetas-y-certificados §2](recetas-y-certificados.md) |
| R-45 | Firma electrónica de PDF (.p12, PAdES) que valide en FirmaEC | P2 | LCE arts. 14 y 53 |
| R-46 | Las notificaciones y correos al paciente no incluyen diagnósticos ni datos clínicos | P0 | AM 5216 art. 25 y Disp. Gen. 1.ª |

## Sucursales

| ID | Requisito | Prioridad | Fuente |
|---|---|---|---|
| R-50 | Cada sucursal guarda su tipología (AM 00030‑2020), su Unicódigo RUES y la vigencia de su permiso ACESS (anual) | P2 | [operacion-clinica §1](operacion-clinica.md) |

## Legal y organizativo (no es código)

| ID | Requisito | Prioridad | Fuente |
|---|---|---|---|
| R-60 | Contrato de encargo del tratamiento entre Infinity Clinic y cada clínica, con lista de subencargados (nube, correo) | P0 | Reglamento LOPDP art. 41; SPDP‑2025‑0006‑R |
| R-61 | Política de privacidad y aviso al paciente | P0 | LOPDP art. 12; SPDP‑2026‑0005‑R art. 18 |
| R-62 | DPD de la empresa inscrito en la SPDP | P1 | SPDP‑2025‑0028‑R art. 10.13 |
| R-63 | Evaluación de impacto del tratamiento | P1 | LOPDP art. 42; SPDP‑2025‑0003‑R |
| R-64 | Si la empresa no está domiciliada en Ecuador: apoderado especial (LOPDP) y domicilio (telesalud) | P1 | Reglamento LOPDP art. 3; telesalud §7.1.6 |
| R-65 | No crear funciones de diagnóstico, dosis ni recomendaciones con IA sin revisar ARCSA (software dispositivo médico) y SPDP‑2026‑0009‑R | — | [software-clinico §4](software-clinico.md) |

## Estado actual de la app (2026-12-02)

| ID | Estado |
|---|---|
| R-01 | ❌ `PatientSummary.name` es un único campo |
| R-02 | ⚠️ existe `document`; faltan el tipo y la validación |
| R-07 | ✅ |
| R-10 a R-12 | ❌ no existe la entidad Consulta (hay alergias, condiciones y medicación como texto libre) |
| R-21 | ⚠️ hay roles por clínica y sucursal, pero no por tipo de personal |
| R-30 | ✅ el borrado de pacientes es lógico |
| R-31 | ❌ **Incumple.** `purgeClosedAccounts` (`server/.../Database.kt`) borra físicamente, un año después de cerrar la cuenta, `Patients`, `Branches` y `Clinics` de las clínicas del dueño. Debe limitarse a los datos de la cuenta y dejar la clínica y sus pacientes conservados (o exportados y transferidos) |
| R-42 | ⚠️ el perfil tiene `title` y `license` (texto libre); faltan cédula y especialidad, y que `license` se identifique como registro ACESS |
| Resto | ❌ pendiente |
