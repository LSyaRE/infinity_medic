# Software clínico: historia clínica electrónica, firma, telesalud y estándares

> Parte de la [base legal](README.md). Última revisión: **2026-12-02**.
> Fuentes: `AM-0009-2017`, `AM-115-2021`, `LCE`, `TELESALUD-2025`, `AM-0068-2024`, `EGSI`, `ARCSA-DM-2026`, `CIE-11` en [fuentes.md](fuentes.md).

## Resumen para decidir rápido

- **No hay registro ni certificación obligatoria del software de historia clínica** ante MSP, ACESS
  ni ARCSA (no se encontró ninguna norma que lo exija) ⚠️. Sí lo necesitarían funciones de **apoyo a
  la decisión clínica** (por ejemplo, cálculo de dosis o diagnóstico asistido), que contarían como
  software dispositivo médico en ARCSA.
- La **firma electrónica** con certificado de una entidad acreditada tiene el mismo valor que la
  manuscrita. El AM 0009‑2017 la pide para aprobar el contenido de la historia clínica electrónica.
- **Hay que conservar los metadatos** de cada documento: origen, destino, fechas de creación,
  envío y archivo, e integridad (LCE art. 8). En la práctica: bitácora más hash o firma.
- Si el sistema se cae, la atención **no se detiene**: hay que tener un procedimiento manual.
- **Estándares**: la política del MSP apunta a **HL7 FHIR**, SNOMED CT, LOINC y CIE. Todavía no hay
  norma obligatoria. **La CIE‑10 rige hoy**; la transición a la CIE‑11 empezó en jul‑2026, sin fecha.

---

## 1. Historia clínica electrónica: AM 0009‑2017 (RO 968, 22‑mar‑2017) ✅

Sigue vigente: no tiene derogatoria y la citan normas posteriores (telesalud 2025, ACESS‑2022‑0046).

| Art. | Regla |
|---|---|
| 3 | "La Historia Clínica Electrónica es un registro electrónico personal, resultado de una atención de salud". Activa hasta 5 años; inactiva con más de 5 años sin atención |
| 5 | Admite cualquier sistema informático, siempre que genere los datos que fije la Autoridad Sanitaria |
| 7 | Principios: **seguridad, integridad, autenticidad, confidencialidad, exactitud, inteligibilidad, no repudio, conservación, disponibilidad, pertinencia y acceso** |
| 9 | Interoperabilidad entre establecimientos (sin estándar fijado) |
| 10 | Los profesionales "aprobarán y reconocerán el contenido de la Historia Clínica Electrónica a través de su **firma electrónica**", emitida por una entidad de certificación acreditada |
| Transit. 2.ª | Mientras tanto, la autenticación es con "credenciales únicas por cada usuario", entregadas mediante un proceso formal con aceptación firmada |
| Disp. Gen. única | Si el sistema no está disponible se registra a mano; "por ningún motivo" la caída del sistema puede limitar la atención |

**El AM 00115‑2021** complementa:

- La HCE es "el equivalente funcional de la historia clínica papel" (art. 3).
- Firma "autógrafa o electrónica" (art. 4).
- Acceso "únicamente [a]l personal autorizado" (art. 11).
- La CIE‑10 es la "versión 2018" (art. 3).
- Con HCE se aplica la norma de control interno 410‑11 de la Contraloría.

**Lo que no regula el AM 0009‑2017**: bitácora de auditoría, respaldos, centros de datos, estándares
técnicos ni plazos de conservación. Esos requisitos salen de la LCE (§2), del AM 5216, de la LOPDP y
de la norma de telesalud.

## 2. Firma electrónica y documentos electrónicos: Ley de Comercio Electrónico (LCE) ✅

Ley 67, RO S. 557, 17‑abr‑2002. Última reforma: Ley Orgánica para la Transformación Digital y
Audiovisual (RO S. 245, 7‑feb‑2023).

| Art. | Regla | Para el software |
|---|---|---|
| 2 | "Los mensajes de datos tendrán igual valor jurídico que los documentos escritos" | Una HCE, receta o certificado electrónico es válido |
| 6 | El requisito de constar por escrito se cumple si la información es "accesible para su posterior consulta" | — |
| 7 | Íntegro "si se mantiene completo e inalterable su contenido" | Registros inmutables |
| **8** | Para conservar un documento: que sea accesible; que esté en su formato original o en uno que lo reproduzca exactamente; que se conserve "todo dato que permita determinar el origen, el destino del mensaje, la fecha y hora en que fue creado, generado, procesado, enviado, recibido y archivado"; que se garantice su integridad. Se pueden usar servicios de terceros | **Bitácora con marcas de tiempo, más hash o firma** |
| 13–15 | La firma electrónica identifica al titular, que con ella "aprueba y reconoce" el contenido. Es individual, verificable, segura e inalterable, y está bajo el control exclusivo del firmante | Firma por profesional, nunca compartida |
| 14 | "Igual validez … que a una firma manuscrita", y se admite como prueba en juicio | — |
| 52–53 | Si la firma está certificada por una entidad acreditada, **se presume** que el documento no fue alterado y que la firma pertenece al signatario | Usar certificados de entidades acreditadas |
| Art. 63 de la LOTDA (2023) | Ante dudas, la firma se verifica con el software del ente rector, que es **FirmaEC** | Los PDF firmados deben validar en FirmaEC |

- **Entidades de certificación acreditadas**: entre otras, el Banco Central (ECIBCE). Para la lista
  vigente hay que consultar a ARCOTEL ⚠️.
- Los certificados de firma suelen ser archivos **.p12** emitidos al profesional; la firma de PDF en
  Ecuador se hace habitualmente en formato PAdES.

## 3. Telesalud: Norma técnica de telesalud, AM 00044‑2025 (RO 2.º S. 153, 28‑oct‑2025) ✅

| § | Requisito |
|---|---|
| 7.2.2 | Documentar la **autorización para usar medios telemáticos** y el **consentimiento LOPDP** para tratar datos personales y sensibles, dentro del flujo de atención. Se guarda en el registro de salud y se complementa con el consentimiento clínico cuando corresponda |
| 7.1.5 | Receta física o electrónica, enviada por el medio que indique el paciente. La farmacia archiva en digital las recetas electrónicas despachadas |
| 7.2 | Cumplir el **EGSI** (Esquema Gubernamental de Seguridad de la Información, AM MINTEL‑2024‑0003). **Alta disponibilidad**, plan de contingencia, **copias de seguridad**, acceso por perfil de usuario, **cifrado en la transmisión**, análisis de riesgos, plan de recuperación ante desastres y plan de respuesta a incidentes |
| 7.2.1 | Aplicar la LOPDP. Las brechas se notifican a la SPDP y a ARCOTEL |
| 7.1.6 | El establecimiento necesita permiso de ACESS para ofrecer telesalud y es **corresponsable** del tratamiento y de la seguridad de los datos. Las **empresas extranjeras deben domiciliarse en Ecuador** |
| 7.3.3 | La plataforma permite notificar eventos adversos |

No regula la grabación de sesiones. Un borrador de la SPDP someteria la telesalud alojada en la nube
fuera del país al régimen de transferencias internacionales. Ver
[proteccion-datos.md §7](proteccion-datos.md) ⚠️.

## 4. ¿El software necesita registro sanitario? ARCSA ✅

- **Norma actual**: Res. ARCSA‑DE‑026‑2016‑YMIH. La **sustituye** la Res. **ARCSA‑DE‑2026‑003‑DASP**
  (firmada el 28‑abr‑2026), que **entra en vigencia hacia el 28‑ene‑2027**.
- **Software como dispositivo médico (SaMD)**: "software destinado a ser utilizado para uno o más
  fines médicos, que realizan estos fines sin ser parte de un dispositivo médico de hardware". Se
  clasifica según la matriz de riesgo **IMDRF/N12** (art. 22 e).
- No requiere registro el software que controla un dispositivo de hardware sin propósito médico
  propio (art. 29 d).
- **Interpretación** ⚠️: un sistema de registro y gestión (agenda, historia clínica, facturación)
  **no es SaMD**. Las funciones que diagnostican, calculan dosis, generan alertas clínicas
  automáticas o usan IA para recomendar tratamiento **podrían serlo**. Antes de construir una función
  así, hay que revisar la norma de 2026 y la SPDP‑2026‑0009‑R (IA).

## 5. Estándares y codificación

| Tema | Estado | Verif. |
|---|---|---|
| **CIE‑10** | Obligatoria hoy (AM 115: "versión 2018"). La receta exige la CIE "vigente a la fecha de la prescripción" | ✅ |
| **CIE‑11** | El 14‑jul‑2026 se instaló la Comisión Nacional de Transición. No hay cronograma ni acuerdo ministerial | ✅ (sin fecha) |
| **HL7 FHIR** | La Política Nacional de Transformación Digital del Sector Salud 2024‑2034 (AM 00068‑2024) dice que será "fundamental" para la interoperabilidad. Es una política, no un reglamento técnico | ✅ |
| SNOMED CT, LOINC, IPS | El CONASA reporta avances técnicos (2025). No hay norma | ✅ (sin norma) |
| Catálogo geográfico | Provincia, cantón y parroquia según la división del INEC | ⚠️ |

**Decisión de producto**: guardar los diagnósticos con **sistema y versión** (por ejemplo, CIE‑10
2018) para poder usar doble codificación con la CIE‑11 sin migraciones destructivas. Modelar los datos
pensando en FHIR (Patient, Encounter, Condition, Observation, MedicationRequest, Consent), sin
implementar FHIR hasta que una norma lo exija.

## 6. Requisitos técnicos consolidados

Salen de la LCE, el AM 0009‑2017, el AM 5216, la LOPDP, la norma de telesalud y el EGSI:

1. **Cuentas personales** con credenciales únicas, y autenticación multifactor para el personal.
2. **Control de acceso por rol y por tipo de personal**: la cadena sanitaria ve lo clínico y la
   recepción solo la identificación.
3. **Bitácora inalterable** de accesos y cambios: quién, qué, cuándo y desde dónde.
4. **Registros clínicos inmutables**: las correcciones se agregan como una nueva versión.
5. **Firma electrónica** del profesional en notas, recetas, certificados y consentimientos, que
   valide en FirmaEC.
6. **Cifrado** en tránsito y en reposo, respaldos cifrados, plan de recuperación ante desastres y de
   respuesta a incidentes.
7. **Alta disponibilidad** y un **procedimiento manual** para cuando el sistema se cae.
8. **Exportación** completa de la historia de un paciente (copias en 48 h, acceso y portabilidad) y de
   la clínica entera (al terminar el contrato).
