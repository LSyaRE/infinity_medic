# Protección de datos personales

> Parte de la [base legal](README.md). Última revisión: **2026-12-02**.
> Fuentes: `LOPDP`, `REGL-LOPDP`, `SPDP-*` en [fuentes.md](fuentes.md).

## Resumen para decidir rápido

- Los datos de salud son **categoría especial** y la gestión de historias clínicas se considera
  **tratamiento a gran escala de forma directa** (SPDP‑2026‑0005‑R, art. 14.1). Por eso cada
  clínica tiene que nombrar delegado de protección de datos (DPD), hacer una evaluación de impacto
  previa, llevar un registro de actividades de tratamiento (RAT) y pasar una auditoría anual.
- **Infinity Clinic actúa como encargado** del tratamiento y cada clínica como **responsable**. Hace
  falta un contrato de encargo escrito (Reglamento, art. 41).
- **La empresa de Infinity Clinic también debe nombrar DPD**, porque presta servicios de
  tecnologías de la información (SPDP‑2025‑0028‑R, art. 10.13).
- **Brechas de seguridad**: Infinity Clinic avisa a la clínica en **2 días**; la clínica notifica a
  la SPDP en **5 días** y a los pacientes en **3 días**.
- **Alojar los datos fuera de Ecuador** con un encargado **no es transferencia internacional**
  (SPDP‑2026‑0004‑R, art. 23). Un borrador de norma de salud lo contradice para telesalud (ver §7).

---

## 1. Ley Orgánica de Protección de Datos Personales (LOPDP) ✅

RO 5.º Supl. 459, 26‑may‑2021. Su única reforma es la de la *Ley Orgánica para el Fortalecimiento
de la Ciberseguridad* (RO 5.º Supl. 290, 22‑may‑2026), que cambia el art. 43.

### 1.1 Definiciones (art. 4)

- **Datos relativos a la salud**: "datos personales relativos a la salud física o mental de una
  persona, incluida la prestación de servicios de atención sanitaria, que revelen información sobre
  su estado de salud".
- **Datos sensibles**: etnia, identidad de género, identidad cultural, religión, ideología,
  filiación política, pasado judicial, condición migratoria, orientación sexual, **salud**, datos
  biométricos y datos genéticos.
- **Dato biométrico**: por ejemplo, imágenes faciales o huellas dactilares. Incluye la huella
  digitalizada del consentimiento informado.
- **Categorías especiales** (art. 25): datos sensibles, datos de niñas, niños y adolescentes, datos
  de salud y datos de personas con discapacidad. Una clínica maneja las cuatro.

### 1.2 Base legal para tratar datos de salud

- **Art. 30**: las instituciones del Sistema Nacional de Salud y los profesionales pueden recolectar
  y tratar los datos de salud de sus pacientes. El deber de confidencialidad complementa al secreto
  profesional y sigue vigente aunque termine la relación laboral.
- **Art. 31.1**: el tratamiento requiere consentimiento previo, **salvo** que sea necesario para
  intereses vitales, medicina preventiva o laboral, **diagnóstico médico, prestación de asistencia o
  tratamiento sanitario**, o gestión de servicios de salud. En esos casos lo hace un profesional
  sujeto a secreto o se hace bajo su responsabilidad.
  → La atención clínica **no** necesita el consentimiento LOPDP. El marketing, los recordatorios
  comerciales y compartir datos con terceros **sí** lo necesitan.
- **Art. 31.2**: los datos se anonimizan o seudonimizan "siempre que sea posible".
- **Art. 31.3**: tratar datos de salud anonimizados requiere **autorización previa de la SPDP**.
- **Art. 32**: la investigación solo puede usar datos anonimizados, o necesita autorización de la
  SPDP con informe previo del MSP.
- **Art. 8, consentimiento**: debe ser libre, específico, informado e inequívoco. Se puede revocar
  en cualquier momento, sin justificación y de forma tan sencilla como se dio. Se pide uno por
  finalidad.

### 1.3 Derechos del titular

| Derecho | Art. | Plazo de respuesta |
|---|---|---|
| Información | 12 | — |
| Acceso, gratuito | 13 | 15 días |
| Rectificación y actualización | 14 | 15 días, avisando también a quien recibió los datos |
| Eliminación, gratuita | 15 | 15 días |
| Oposición | 16 | 15 días |
| Portabilidad | 17 | — (la SPDP‑2026‑0051‑R la desarrolla ⚠️) |
| Suspensión del tratamiento | 19 | — |
| No ser objeto de decisiones automatizadas | 20 | — |

- **Excepciones (art. 18)**: no proceden la rectificación, la eliminación, la oposición ni la
  portabilidad cuando los datos se necesitan para cumplir una **obligación legal** (la historia
  clínica es obligatoria), para un reclamo, por interés vital o con fines estadísticos.
  → **No se borra una historia clínica a petición del paciente.** Sí se pueden borrar sus datos de
  contacto o de marketing.
- **Menores (art. 21)**: hasta los 15 años ejercen sus derechos por medio de su representante; de 15
  a 18, directamente.
- **Fallecidos (art. 27)**: sus herederos pueden ejercer los derechos, salvo que el titular haya
  dispuesto otra cosa en vida.

### 1.4 Obligaciones del responsable y del encargado

- **Seguridad (arts. 37, 40, 41)**: anonimización, seudonimización o cifrado; confidencialidad,
  integridad, disponibilidad y resiliencia; análisis de riesgos.
- **Art. 47**: el responsable tiene 15 obligaciones, y el encargado "tendrá las mismas obligaciones
  que el responsable … en lo que sea aplicable".
- **Evaluación de impacto (art. 42 b)**: obligatoria para el tratamiento a gran escala de categorías
  especiales, y antes de empezar el tratamiento.
- **Brechas**:
  - **Art. 43**, reformado en 2026: el responsable notifica a la SPDP, a la ARCOTEL, al organismo de
    control competente y al **CSIRT** lo antes posible y como máximo en **5 días** (término). El
    encargado avisa al responsable en **2 días**.
  - **Art. 46**: aviso al titular en **3 días** si hay riesgo para sus derechos.
- **Encargado (art. 34)**: requiere un contrato que limite el uso a las instrucciones del
  responsable. Al terminar el servicio, devuelve o elimina los datos.
- **Transferencias internacionales (arts. 56–60)**: permitidas a un país con nivel adecuado, con
  garantías mediante un instrumento vinculante, o con autorización de la SPDP.

### 1.5 Sanciones (arts. 71–72), vigentes desde mayo de 2023

| Infracción | Sector privado | Funcionarios públicos |
|---|---|---|
| Leve | 0,1 % – 0,7 % del volumen de negocio | 1 – 10 SBU |
| Grave | 0,7 % – 1 % del volumen de negocio | 10 – 20 SBU |

La SPDP‑2025‑0022‑R fija cómo se calculan las multas ⚠️.

---

## 2. Reglamento General de la LOPDP ✅

Decreto Ejecutivo **904**, RO 3.er Supl. 435, 13‑nov‑2023. No ha sido reformado.

| Tema | Artículos | Qué exige |
|---|---|---|
| Gran escala | 4.7 | "El tratamiento de datos de pacientes en el desarrollo normal de la actividad de un hospital, o de las instituciones que conforman el Sistema Nacional de Salud" |
| Apoderado especial | 3 | Los responsables o encargados no establecidos en Ecuador nombran un apoderado en el país |
| Conservación | 8–11 | Solo el tiempo "estrictamente necesario"; al cumplirse la finalidad, eliminar, bloquear o anonimizar. La eliminación no aplica "por razones de interés público en el ámbito de la salud" |
| Evaluación de impacto | 29–32 | Análisis técnico previo, que se **presenta ante la SPDP**. Contenido mínimo: descripción, necesidad y proporcionalidad, riesgos, medidas |
| Seguridad | 33–36, 58–60 | Medidas según el estado de la técnica; la falta de recursos "no es excusa". Responsabilidad proactiva y privacidad desde el diseño y por defecto |
| RAT | 38, 39, 44 | Obligatorio con 100 o más trabajadores, **o** si se tratan categorías especiales. El encargado lleva su propio RAT |
| Contrato de encargo | 41, 43, 45–47 | Contrato escrito con objeto, duración, finalidad, categorías de datos y obligaciones. Subencargados solo si el contrato lo permite. Devolver o eliminar "todas las copias" al terminar. Permitir auditorías |
| DPD | 48–57 | Persona natural independiente, con título en Derecho, Sistemas o TIC y 5 años de experiencia |
| Transferencias | 71–78 | Nivel adecuado, garantías (cláusulas tipo, normas corporativas, certificaciones) o autorización previa |
| Registro Nacional | 84–86 | Inscribir cada base de datos en **10 días** desde el inicio del tratamiento. La SPDP tiene plazo hasta aprox. feb‑2027 para habilitar el portal ⚠️ |

---

## 3. Superintendencia de Protección de Datos Personales (SPDP)

Es la autoridad de control. Su superintendente tomó posesión el 23‑abr‑2024. Resoluciones que
afectan a un software clínico:

| Resolución | Fecha | Qué exige | Verif. |
|---|---|---|---|
| **2025‑0003‑R**: guía de gestión de riesgos y evaluación de impacto | 29‑abr‑2025 | El cap. I es **obligatorio**; la metodología es orientativa. Hay versión 2 (2026) | ✅ |
| **2025‑0006‑R**: cláusulas de protección de datos en contratos | 30‑abr‑2025 | Contratos con cláusulas de protección de datos y sin 12 defectos prohibidos (p. ej., "falta de plazo de conservación"). Modelo responsable–encargado en el Anexo I | ✅ |
| **2025‑0024‑R**: transferencias, normativa general | 25‑jul‑2025 | Remite a la LOPDP y al Reglamento | ✅ |
| **2025‑0028‑R**: reglamento del DPD | 30‑jul‑2025 | Ver §4 | ✅ |
| 2025‑0030‑R: seudonimización, anonimización, bloqueo y eliminación | 7‑ago‑2025 | Técnicas para conservar y eliminar datos | ⚠️ |
| 2025‑0040‑R: privacidad desde el diseño y por defecto | 31‑oct‑2025 | Guía | ⚠️ |
| 2025‑0041‑R: interés legítimo | 7‑nov‑2025 | — | ⚠️ |
| **2026‑0004‑R**: transferencias nacionales e internacionales | 28‑ene‑2026 | Ver §5 | ✅ |
| **2026‑0005‑R**: tratamiento a gran escala | 2‑feb‑2026 | Ver §6 | ✅ |
| 2026‑0009‑R (reformada por la 2026‑0037‑R): datos personales en sistemas de **IA** | 12‑feb‑2026 | Aplica si se usa IA con datos de pacientes | ⚠️ |
| 2026‑0039‑R: datos biométricos | 9‑sep‑2026 | Afecta huellas y firmas biométricas | ⚠️ |
| **2026‑0040‑R**: notificación de vulneraciones | 9‑sep‑2026 | Ver §6 | ✅ |
| 2026‑0051‑R: portabilidad | 25‑nov‑2026 | Exportar los datos del paciente | ⚠️ |
| 2026‑0053‑R: plan regulatorio 2027 | 29‑nov‑2026 | Normas que vienen en 2027 | ⚠️ |

## 4. Delegado de protección de datos (SPDP‑2025‑0028‑R) ✅

- **Obligatorio** para:
  - **10.7**: "Los actores del sistema de salud legalmente obligados al mantenimiento de las
    historias clínicas", excepto los profesionales que ejercen de forma particular.
  - **10.13**: las empresas de "tecnologías de la información", entre ellas las de inteligencia
    artificial. **Aplica a la empresa de Infinity Clinic.**
- El nombramiento se inscribe en la SPDP en **15 días** (art. 5).
- El DPD **no puede ser** a la vez el oficial de seguridad de la información (arts. 15–16).
- Formación obligatoria desde el 1‑ene‑2029 (art. 11).

## 5. Transferencias y nube (SPDP‑2026‑0004‑R) ✅

- **Art. 23**: "el encargo de tratamiento no constituye una transferencia ni comunicación de datos
  personales". Alojar datos en un proveedor de nube que actúa como encargado (o subencargado) **no
  requiere autorización de transferencia**, aunque esté fuera de Ecuador. Sí requiere el contrato
  de encargo.
- La Comunidad Andina cuenta como nivel adecuado (art. 59). No hay aún lista de otros países.
- Para una transferencia real se usan garantías (art. 20), por ejemplo las cláusulas modelo
  responsable–responsable de la RIPD (art. 22). El destinatario acepta la jurisdicción ecuatoriana
  (art. 21.6) y se envía un reporte anual consolidado en el primer trimestre (art. 64.3).
- La documentación se guarda **3 años** (art. 4).

## 6. Gran escala y brechas ✅

**SPDP‑2026‑0005‑R (gran escala):**

- **Art. 14.1**: "Los tratamientos relativos a la salud, en particular … de gestión de historiales
  clínicos" son gran escala directamente.
- Consecuencias (art. 12): evaluación de impacto previa, DPD, RAT y medidas reforzadas.
- El RAT se actualiza **una vez al año** (art. 6).
- **Auditoría cada 12 meses**, con el informe guardado 5 años (art. 17).
- El tratamiento se declara en la política de privacidad, con informes anuales (art. 18).
- Alcanza al encargado "que tuviere acceso, visibilidad o control efectivo" de los datos.

**SPDP‑2026‑0040‑R (vulneraciones):**

- Se notifica en el portal **servicios.spdp.gob.ec**; no notificar es una **infracción grave**.
- El encargado avisa al responsable en **2 días** por correo, salvo que el contrato fije otro medio
  (art. 11).

## 7. En consulta (todavía no vigente) ⚠️

**Norma general para el tratamiento de datos relativos a la salud y su ciclo de vida.** Estuvo en
consulta pública del 24‑sep al 22‑oct‑2026. Prevé:

- Cifrado de datos y respaldos.
- Control de acceso por roles y trazabilidad de accesos.
- Separación entre datos identificativos y clínicos.
- Enlaces de resultados "no predecibles, con vigencia limitada" y con autenticación multifactor.
- Conservación según la autoridad sanitaria.
- **Telesalud con nube fuera del país sujeta al régimen de transferencias**, en contradicción con
  el art. 23 de la 2026‑0004‑R.
- Un año de adecuación.

Es probable que se publique pronto: las otras dos normas de esa misma consulta salieron el
25‑nov‑2026. **Revisar en cada revisión periódica.**

---

## Implicaciones para Infinity Clinic

1. **Contrato de encargo** con cada clínica (Reglamento art. 41; SPDP‑2025‑0006‑R, Anexo I), con
   lista de subencargados (nube, correo).
2. **DPD de la empresa** inscrito en la SPDP.
3. **Política de privacidad** y aviso al paciente. Consentimientos LOPDP separados por finalidad para
   lo que no es atención clínica.
4. **Procedimiento de brechas**: detección, registro y aviso a la clínica en 2 días.
5. **Seguridad**: cifrado en tránsito y en reposo, control de acceso por roles, registro de accesos,
   cuentas personales y autenticación multifactor para el personal.
6. **Derechos**: exportar los datos del paciente (acceso y portabilidad) en 15 días. Sin borrado de
   datos clínicos (art. 18); los datos de contacto sí se pueden borrar.
7. **Al terminar el contrato** con una clínica: devolverle sus datos y eliminar todas las copias
   (Reglamento art. 46). Esto choca con el deber de la clínica de conservar historias, así que la
   exportación tiene que ser completa antes de eliminar.
8. **Datos anonimizados** para estadísticas o IA: necesitan autorización previa de la SPDP (LOPDP
   art. 31.3).
