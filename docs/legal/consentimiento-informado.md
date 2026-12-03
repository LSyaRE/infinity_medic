# Consentimiento informado

> Parte de la [base legal](README.md). Última revisión: **2026-12-02**.
> Fuentes: `AM-5316`, `LOS` (arts. 7 h y 77), `AM-5216` (arts. 22–23), `TELESALUD-2025` en [fuentes.md](fuentes.md).

Hay dos consentimientos que **no se deben confundir**:

| | Consentimiento clínico | Consentimiento de datos (LOPDP) |
|---|---|---|
| Para qué | Autorizar un procedimiento médico | Autorizar un uso de datos que no es la atención: marketing, compartir con terceros, investigación |
| Norma | AM 5316, formulario 024 | LOPDP art. 8 |
| Atención clínica | Obligatorio por escrito en procedimientos de riesgo (§1) | **No hace falta** (LOPDP art. 31.1) |

En **telesalud** se piden los dos, más la autorización para usar medios telemáticos. Ver
[software-clinico.md §3](software-clinico.md).

---

## 1. Cuándo debe ser escrito (AM 5316) ✅

Es obligatorio por escrito en:

- Cirugías de riesgo mayor.
- Radiología bajo anestesia o con medio de contraste.
- Radioterapia y quimioterapia.
- Endoscopias diagnósticas y terapéuticas.
- Biopsias.
- Reproducción asistida.
- **Prueba de VIH**.
- Todo procedimiento de riesgo mayor. La obligación pesa más cuanto más incierta es la relación entre
  beneficio y riesgo, menos urgente es el procedimiento y más experimental es.
- Donante vivo y trasplante: escrito **y notariado**.
- Transfusión de sangre: aceptación o negativa por escrito (LOS art. 77).

**No hace falta** consentimiento firmado en:

- Emergencias en las que no se puede informar al paciente ni contactar a la familia. La actuación se
  justifica por escrito en la historia clínica.
- Tratamientos exigidos por ley (pandemias, epidemias).
- Una corrección necesaria e imprevista durante una intervención.
- **Intervenciones de riesgo mínimo**.

El consentimiento **no puede pedirse como requisito de admisión**. Cada establecimiento revisa sus
formularios **cada 2 años**.

## 2. Quién firma ✅

| Caso | Firma |
|---|---|
| Paciente capaz | Paciente y profesional responsable |
| Adulto sin capacidad | Representante legal, tutor o curador. El paciente también recibe información adaptada |
| Sin representante, o en disputa | El profesional actúa según el interés superior del paciente |
| Menor de edad | Padre, madre, tutor o curador |
| Padres menores emancipados | Ellos mismos |
| Padres menores no emancipados | El abuelo bajo cuya patria potestad vive el menor |
| Mayores de 12 años | Además, se les informa verbalmente |
| Analfabeto | **Huella digital** |
| **Negativa** | El paciente firma en el apartado de negativa. Si se niega a firmar, firman el profesional y un **testigo externo** al establecimiento |
| **Revocatoria** | En cualquier momento, salvo que suspender el procedimiento ya iniciado ponga en riesgo la vida |

Se escribe en español y se traduce verbalmente a quien no hable el idioma. Un paciente en fase
terminal puede renunciar por escrito a recibir información y pedir que se informe a otra persona.

## 3. Campos del formulario 024 ✅

| Sección | Campos |
|---|---|
| **a. Datos generales** | Título del procedimiento; nombre del establecimiento y del servicio; **fecha y hora**; **número de cédula/HCU**; nombres completos del paciente; tipo de atención (internación o ambulatoria) |
| **b. Procedimiento** | Nombre y tipo (diagnóstico o terapéutico); en qué consiste; cómo se realiza; duración aproximada; gráfico |
| **c. Beneficios y riesgos** | Para qué sirve; riesgos frecuentes (poco graves); riesgos poco frecuentes (graves); riesgos propios del paciente |
| **d. Alternativas** | Alternativas, o constancia de que es la única opción |
| **e. Post‑tratamiento** | Cuidados y responsabilidades del paciente |
| **f. Consecuencias** | Qué puede pasar si no se realiza |
| **g. Declaratoria** | Texto fijo de aceptación; fecha y hora; firma y cédula del paciente; **firma, sello, código y cédula del profesional**; firma, sello y código del anestesiólogo si lo hay; si firma el representante: cédula, **parentesco y teléfono**; huella si el firmante es analfabeto |
| **h. Negativa** | Texto fijo; nombre, cédula, firma, parentesco y teléfono de quien se niega; datos del profesional; **firma y cédula del testigo**; fecha |
| **i. Revocatoria** | Texto fijo con la fecha del consentimiento revocado; nombre, firma y cédula; profesional que la recibe; fecha |

**Texto de la declaratoria** (AM 5316, g):

> "He facilitado la información completa que conozco, y me ha sido solicitada, sobre los
> antecedentes personales, familiares y de mi estado de salud. Soy consciente de que omitir estos
> datos puede afectar los resultados del tratamiento. Estoy de acuerdo con el procedimiento que se
> me ha propuesto; he sido informado de las ventajas e inconvenientes del mismo; se me ha explicado
> de forma clara en qué consiste, los beneficios y posibles riesgos del procedimiento. He escuchado,
> leído y comprendido la información recibida y se me ha dado la oportunidad de preguntar sobre el
> procedimiento. He tomado consciente y libremente la decisión de autorizar el procedimiento.
> Consiento que durante la intervención, me realicen otro procedimiento adicional, si es considerado
> necesario según el juicio del profesional de la salud, para mi beneficio. También conozco que
> puedo retirar mi consentimiento cuando lo estime oportuno".

**Texto de la negativa** (h):

> "Una vez que he entendido claramente el procedimiento propuesto, así como las consecuencias
> posibles si no se realiza la intervención, no autorizo y me niego a que se me realice el
> procedimiento propuesto y libero de responsabilidades futuras de cualquier índole al
> establecimiento de salud y al profesional sanitario que me atiende, por no realizar la
> intervención sugerida".

**Texto de la revocatoria** (i):

> "De forma libre y voluntaria, revoco el consentimiento realizado en fecha y manifiesto
> expresamente mi deseo de no continuar con el procedimiento médico que doy por finalizado en esta
> fecha: __________. Libero de responsabilidades futuras de cualquier índole al establecimiento de
> salud y al profesional sanitario que me atiende".

## 4. Implicaciones para el software

- Un consentimiento tiene un **estado**: aceptado, negado o revocado. Cada estado tiene sus propias
  firmas y su fecha, y **ninguno borra el anterior**.
- Hay que guardar el documento firmado (PDF con firma electrónica, o escaneado) vinculado a la
  historia clínica.
- Las plantillas son por procedimiento y por establecimiento, con fecha de revisión (cada 2 años).
- La huella digitalizada es un dato **biométrico** (LOPDP art. 4; SPDP‑2026‑0039‑R ⚠️).
