# Historia clínica

> Parte de la [base legal](README.md). Última revisión: **2026-12-02**.
> Fuentes: `LOS`, `LDAP`, `AM-115-2021`, `AM-5216`, `AM-0009-2017`, `MANUAL-HC-2007`, `AM-4934` en [fuentes.md](fuentes.md).

## Resumen para decidir rápido

- La historia clínica es **obligatoria, confidencial, única por paciente y cronológica**. Su número
  es la **cédula** (o el pasaporte, el carné de refugiado o un código temporal de 17 dígitos).
- Puede ser electrónica. Es el "equivalente funcional" de la de papel, y **cada registro lleva la
  identificación y la firma del profesional** (autógrafa o electrónica).
- **No se altera**: las correcciones se agregan. **Se registra quién accede**. Solo la manejan el
  personal de la cadena sanitaria y quien lo necesita por su función.
- **Conservación**: activa 5 años y luego pasiva. El único plazo total publicado es de **10 a 15
  años desde la última atención** (manual del MSP de 2007) ⚠️. Mientras no haya una norma nueva,
  **no se elimina nada**.
- **Copias certificadas al paciente en 48 horas.** Las impresiones llevan "CONFIDENCIAL" arriba.

---

## 1. Marco legal

| Norma | Qué aporta | Verif. |
|---|---|---|
| Constitución, art. 362 | Los servicios de salud garantizan "el consentimiento informado, el acceso a la información y la confidencialidad" | ✅ |
| **Ley Orgánica de Salud (LOS)**, art. 7 f | Derecho a "una historia clínica única redactada en términos precisos, comprensibles y completos; así como la confidencialidad … y a que se le entregue su epicrisis" | ✅ |
| **Ley de Derechos y Amparo del Paciente**, arts. 4–5 | La información médica es confidencial. Derecho a ser informado sobre diagnóstico, pronóstico, tratamiento, riesgos y alternativas, y a saber quién es su médico responsable | ✅ |
| COIP, art. 179 | Revelar un secreto profesional: 6 meses a 1 año de cárcel | ✅ |
| **AM 00115‑2021**, Reglamento para el manejo de la HCU (RO 378, 26‑ene‑2021) | Contenido, formato, numeración, apertura y formularios. Deroga los AM 0116 (2007) y 0138 (2008) | ✅ |
| **AM 00005216‑A**, Reglamento de información confidencial en el SNS (RO S. 427, 29‑ene‑2015) | Confidencialidad, acceso, custodia, archivo, copias | ✅ |
| **AM 0009‑2017**, Reglamento para el manejo de la HCE (RO 968, 22‑mar‑2017) | Historia clínica electrónica. Ver [software-clinico.md](software-clinico.md) | ✅ vigente (no hay derogatoria) |
| AM 0457 (RO 436, 12‑ene‑2007), *Manual de normas de conservación* | Archivo y conservación. Texto no obtenido | ⚠️ |
| Manual del manejo y archivo de las historias clínicas, MSP, oct‑2007 | Único plazo de conservación publicado (§5) | ✅ texto · ⚠️ vigencia |
| AM 4934 (30‑jul‑2014) | Código único de historia clínica para personas sin documento | ⚠️ |

## 2. Identificación del paciente

- **Número de historia clínica** = cédula, pasaporte o carné de refugiado. **Sin documento**: código
  temporal de **17 dígitos** según el AM 4934 (AM 115, art. 10). ✅
- **Apertura**: la abre Admisiones **antes de la atención** (AM 115, arts. 4 y 11). ✅
- **Los datos de identificación se separan de los clínicos**. AM 5216, art. 38: los datos clínicos
  "son diferentes a los datos que corresponden a la identificación personal … y deben estar
  separados de aquellos". ✅
- **Enfermedades catastróficas o raras** (VIH/SIDA, tuberculosis activa, cáncer, entre otras): en
  los documentos, el nombre se **reemplaza por el número de cédula** (AM 5216, art. 13). ✅

### Datos demográficos (formulario 001, *Admisión*) ⚠️

No se obtuvo el texto oficial de los campos (el instructivo del MSP da 404). Los campos conocidos
del 001 y del RDACAA son:

| Grupo | Campos |
|---|---|
| Nombre | Apellido paterno, apellido materno, primer nombre, segundo nombre (como en la cédula) |
| Documento | Tipo y número |
| Nacimiento | Fecha, lugar, nacionalidad |
| Sexo e identidad | Sexo; el RDACAA añade identidad de género y orientación sexual |
| Pertenencia | Autoidentificación étnica; si es indígena, nacionalidad o pueblo |
| Situación social | Estado civil, instrucción, ocupación, empresa donde trabaja |
| Residencia | Dirección, barrio, **parroquia, cantón, provincia**, teléfono |
| Aseguramiento | IESS, ISSFA, ISSPOL, privado, ninguno |
| Contacto | "En caso necesario avisar a": nombre, parentesco, dirección, teléfono |
| Admisión | Fecha y hora, cómo llegó, fuente de información, quién lo refiere |
| Menores de 5 años | Cédula del representante legal |

Etnia, identidad de género, orientación sexual y salud son **datos sensibles** (LOPDP, art. 4). Ver
[proteccion-datos.md](proteccion-datos.md).

## 3. Contenido y formato (AM 115) ✅

- Se redacta en castellano. Puede ser física, digital o electrónica (art. 4).
- **Cada profesional que interviene se identifica**: en papel, nombres, apellidos y cédula legibles;
  en un sistema, "firma autógrafa o electrónica" (art. 4).
- Es confidencial, exclusiva de cada paciente, en orden cronológico, y se registra al mismo tiempo
  que la atención cuando sea posible (art. 5).
- Se organiza en bloques que siguen la secuencia de la atención (art. 6).
- El paciente o su representante tienen acceso a ella (art. 4).
- Hay que tener un **plan de contingencia** ante pérdida o daño de expedientes. Con HCE se aplica la
  norma de control interno **410‑11 de la Contraloría** (arts. 13–19).
- **Integridad** (AM 5216, art. 3): la información no puede ser "mutilada, alterada o modificada",
  en ningún soporte y aunque migre de un sistema a otro. → Registros inmutables; las correcciones se
  añaden como un registro nuevo.

### Formularios oficiales (Anexo 1 del AM 115): 51 en total ✅

| Código | Formulario | Uso en una clínica ambulatoria |
|---|---|---|
| 001 | Admisión / Alta‑Egreso | Ficha del paciente |
| **002** | **Consulta externa**: anamnesis y examen físico | **Núcleo de la consulta** |
| 003 | Hospitalización: anamnesis y examen físico | — |
| 005 | Evolución y prescripciones | Controles posteriores |
| 006 | Epicrisis | Alta; el paciente tiene derecho a recibirla |
| 007 | Interconsulta | Derivación a otro especialista |
| 008 | Emergencia | — |
| 010 / 012 | Pedido e informe de laboratorio / imagenología | Exámenes |
| 013 | Histopatología | Según especialidad |
| 017 / 018 / 019 | Protocolo operatorio / anestesia | Cirugía |
| 020 | Signos vitales | Consulta |
| 022 | Administración de medicamentos | Si administra |
| **024** | **Consentimiento informado** | Ver [consentimiento-informado.md](consentimiento-informado.md) |
| 053 | Referencia y contrarreferencia | Derivación dentro del SNS |

### Contenido mínimo de una consulta (formulario 002) ⚠️

1. Motivo de consulta.
2. Antecedentes personales (patológicos, quirúrgicos, alergias, medicación,
   gineco‑obstétricos) y familiares.
3. Enfermedad actual.
4. Revisión de órganos y sistemas.
5. **Signos vitales y antropometría**: presión arterial, frecuencia cardiaca y respiratoria,
   temperatura, saturación, peso, talla, IMC, perímetro abdominal.
6. Examen físico.
7. **Diagnóstico CIE‑10** (versión 2018, según el AM 115, art. 3), presuntivo o definitivo.
8. Planes diagnóstico, terapéutico y educacional.
9. Fecha y hora, nombre, firma y código del profesional.

## 4. Acceso y confidencialidad (AM 5216) ✅

| Regla | Art. |
|---|---|
| Solo la maneja la **cadena sanitaria**: médicos, psicólogos, odontólogos, trabajadoras sociales, obstetrices, enfermeras, auxiliares de enfermería y personal de estadística | 14 |
| **Los datos de identificación** los ven solo quienes los necesitan: agendamiento, recepción, estadística, referencia, transporte | 27 |
| **El acceso electrónico** requiere "claves de acceso personales" autorizadas por el responsable del servicio | 15 |
| El archivo asegura la **trazabilidad del uso** de la información | 8 |
| La historia se mantiene abierta solo mientras se usa; luego se archiva | 10–11 |
| Confidencialidad **indefinida**, también tras el cierre del establecimiento, el fin del vínculo laboral o la muerte del paciente | 5, 9 |
| Informar a acompañantes exige autorización explícita del paciente (o del representante si es menor). Si el paciente no puede expresarse o falleció, se puede informar a su cónyuge o familiares hasta el 2.º grado de consanguinidad o 1.º de afinidad | 22 |
| Que un tercero esté presente en la consulta de un adulto requiere consentimiento expreso. Con niños debe estar el padre, la madre o el representante. Con adolescentes, decide el adolescente | 23 |
| Sin datos identificativos en conversaciones públicas, llamadas ni comunicaciones electrónicas | 25 |
| Usos permitidos: atención, calidad, estadística, investigación y docencia. **Autoriza el paciente** | 7 |
| En investigación y docencia, identidad protegida y registro de cada entrega (receptor, entidad, motivo, firma, fecha) | 12 |
| Los contratos de todo el personal llevan una cláusula de confidencialidad | Disp. Gen. 2.ª |

## 5. Archivo y conservación

- **Activa**: atenciones en los últimos **5 años**. **Pasiva**: más de 5 años sin atención desde la
  última (AM 5216, arts. 17 y 38; AM 115, art. 3; AM 0009‑2017, art. 3). ✅
- **El AM 115 no fija años de conservación.** Su Disposición Transitoria 1.ª ordenó dictar en 120
  días una norma de archivo, depuración, conservación y eliminación, que **no se ha encontrado** ⚠️.
- **El único plazo publicado** está en el *Manual del manejo y archivo de las historias clínicas*
  (MSP, oct‑2007). No está confirmado que sea el AM 0457 ⚠️:

  | Establecimiento (tipología antigua) | Activo | Pasivo | Total |
  |---|---|---|---|
  | Hospital de especialidades, especializado, general | 5 | 10 | **15 años** |
  | Hospital básico, centro de salud, subcentro | 5 | 5 | **10 años** |
  | Defunciones | — | — | 10 años desde el fallecimiento |

  Al terminar el plazo, el manual dispone eliminar las historias por trituración o donarlas con fines
  de investigación o docencia, con un acta del Comité de Historia Clínica.
- Los documentos físicos que no haga falta archivar se destruyen sin posibilidad de reutilizarlos
  (AM 5216, art. 20). ✅
- **Decisión de producto**: no eliminar historias clínicas. Como mínimo, conservarlas **15 años desde
  la última atención** y nunca purgarlas automáticamente. La eliminación, si algún día se implementa,
  será un acto manual y con acta.

## 6. Copias y marcado ✅

- **Quién puede pedir copia certificada** (AM 5216, art. 28): el paciente, su representante, su
  apoderado o una persona autorizada, con solicitud firmada y copia de cédula; los profesionales
  tratantes; y las autoridades judiciales o sanitarias. Si el paciente falleció, el cónyuge o
  familiares hasta el 2.º grado de consanguinidad o 1.º de afinidad.
- **Plazo: 48 horas** (art. 30). El establecimiento explica cómo pedirla (art. 29), y quien la
  recibe queda informado de su responsabilidad (art. 32).
- **"CONFIDENCIAL"** en el margen superior de todo documento con información clínica (art. 33). Si
  lleva nombre o cédula, la leyenda va en un recuadro en la primera hoja, y **el asunto nunca contiene
  datos de identificación** (Disp. Gen. 1.ª). Aplica a los PDF, a los asuntos de correo y a las
  notificaciones.
- El paciente tiene derecho a que se le entregue su **epicrisis** (LOS art. 7 f).

## 7. Cambios en camino ⚠️

- **Proyecto de reforma a la LOS** para modernizar y digitalizar los servicios de salud (feb‑2026):
  propone una historia clínica electrónica única e interoperable. Es solo un proyecto.
- **Código Orgánico de Salud**: la Asamblea lo archivó el 5‑dic‑2024. Se presentó uno nuevo el
  7‑may‑2025 y sigue siendo proyecto.
- Norma de salud de la SPDP en consulta. Ver [proteccion-datos.md §7](proteccion-datos.md).
