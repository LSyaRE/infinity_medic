# Recetas y certificados médicos

> Parte de la [base legal](README.md). Última revisión: **2026-12-02**.
> Fuentes: `LOS` (arts. 7 g, 167–168), `AM-0031-2020`, `ACESS-2022-0046`, `IESS-REPOSO`, `IESS-TRAMITE`, `TELESALUD-2025` en [fuentes.md](fuentes.md).

## 1. Receta médica

### 1.1 Ley Orgánica de Salud ✅

- El paciente tiene derecho a una receta con el **nombre genérico en primer lugar** (art. 7 g y
  art. 167).
- "No se aceptarán recetas ilegibles, alteradas o en clave" (art. 167).
- **Solo prescriben** médicos, odontólogos y obstetrices (art. 168).

### 1.2 Receta general: AM 00031‑2020 (RO 251, 22‑jul‑2020), reformado por el AM 00052‑2022 ⚠️

Se leyó en una reproducción íntegra, no en el PDF oficial. La reforma de 2022 no se revisó en
detalle; según fuentes secundarias, admite además la firma "digitalizada".

| Bloque | Datos (art. 6) |
|---|---|
| Generales | Ciudad, fecha (dd/mm/aaaa), establecimiento |
| Paciente | Nombres completos; edad (en menores de 5 años, en años y meses); **diagnóstico CIE "vigente a la fecha de la prescripción"**; **alergias** |
| Medicamento | **DCI** sin siglas ni abreviaturas; forma farmacéutica; concentración; vía; cantidad **en números y letras**; dosis; frecuencia; duración |
| Prescriptor | Nombres; **número de registro de ACESS**; firma. El sello vale para los datos, no para la firma |
| Indicaciones (parte desprendible) | DCI primero; posología; signos de alarma; recomendaciones no farmacológicas; firma; registro; teléfono de contacto |

- La receta puede ser física o **electrónica**, con firma física o **firma electrónica** (art. 3).
- En papel: letra legible, tinta indeleble de un solo color y sin enmendaduras (art. 10).
- La receta de **antimicrobianos vale 3 días** (art. 7). No se dispensan recetas caducadas ni
  posfechadas (art. 8).
- La Res. ACESS‑2023‑0030 (norma técnica de control de la receta) no se pudo leer ⚠️.

### 1.3 Receta especial de estupefacientes y psicotrópicos: Res. ACESS‑2022‑0046 ✅

- Formato oficial de ACESS, con **número secuencial y código QR**. Se puede llenar en digital
  (art. 27).
- **Datos obligatorios** (art. 6):
  - Ciudad y fecha.
  - Del paciente: nombres, edad, cédula y **número de historia clínica**.
  - **Diagnóstico CIE‑10** y establecimiento.
  - Del medicamento: genérico, concentración, forma, cantidad en letras y números, dosis,
    frecuencia, vía y duración.
  - Del prescriptor: nombres, profesión, teléfono, **registro del título en ACESS**, firma y sello.
- **Un paciente y un medicamento por receta**, con un máximo de **90 días** de tratamiento (art. 29).
- Lo prescrito debe constar en la historia clínica (art. 26).
- **Para el software**: no generar este formato de forma libre. El número secuencial y el QR son de
  ACESS; solo se registra la prescripción y se vincula a la historia clínica.

### 1.4 Receta en telesalud (Norma técnica de telesalud, 2025) ✅

- Puede ser física o electrónica, emitida por un profesional facultado.
- Se envía "al correo electrónico, a una aplicación móvil o cualquier otro medio telemático que el
  paciente/usuario indique" (§7.1.5).

---

## 2. Certificado médico de reposo (IESS) ✅

Para que el IESS revalide un certificado emitido por un prestador externo, público o privado, debe
tener (instructivo del IESS, num. 10.1):

1. Letra de imprenta, en **papel membretado** con dirección y teléfonos del establecimiento o del profesional.
2. **Lugar y fecha** de emisión.
3. **Nombres y apellidos completos** del paciente como constan en la cédula.
4. **Número de cédula**.
5. **Diagnóstico con código CIE‑10**.
6. **Días de reposo en números y letras**, con fechas desde y hasta. **Nunca en horas.**
7. **Nombre, firma y sello** del médico con su registro. El instructivo dice "MSP: libro, folio y
   número", que es un formato antiguo; hoy se usa el **registro de ACESS**. Los médicos rurales
   ponen su cédula y el código del dispensario.
8. Si hubo hospitalización: fechas de ingreso y alta. Si es maternidad: ingreso, parto y alta.
9. Sin borrones, tachones ni enmiendas.

**Página del trámite en gob.ec** (actualizada el 22‑dic‑2025), que es más reciente que el
instructivo:

- Datos adicionales:
  - Del paciente: dirección, teléfono, empresa, puesto de trabajo y **número de historia clínica**.
  - Del establecimiento: correo electrónico.
  - Si el paciente tiene síntomas (sí/no).
  - Del médico: **cédula y especialidad**.
- **Modalidad virtual**: un PDF con **firma electrónica** del médico, para reposos de 1 a 30 días.
- **Modalidad presencial**: el original con firma física, que el IESS valida hasta **8 días** después
  del fin del reposo. El instructivo decía 15 días; vale el de gob.ec.

**Días máximos por certificado**:

| Profesional | Máximo |
|---|---|
| Médico general de consulta externa (1.º y 2.º nivel), rural, obstetriz (control de embarazo) | 3 días |
| Emergencia | 3 días |
| Especialista de consulta externa (2.º y 3.º nivel) | 7 días |
| Hospital del día, cirugía | 15 días, renovables |
| Hospitalización o cirugía en hospital | 30 días, renovables |

Los odontólogos solo dan reposo por salud oral.

## 3. Implicaciones para el software

- **Datos del profesional** para imprimir: nombres, cédula, profesión, especialidad, **registro
  ACESS**, teléfono. Opcionalmente una imagen de sello.
- **Recetas**: DCI primero, cantidades en números y letras (hay que convertir números a palabras en
  español), CIE‑10 y alergias del paciente, y un desprendible de indicaciones.
- **Certificados**: días en números y letras, fechas desde y hasta, CIE‑10, y validar el máximo de
  días según el tipo de profesional y el nivel del establecimiento.
- **Firma electrónica** en el PDF, para la modalidad virtual del IESS y para la receta electrónica.
  Ver [software-clinico.md §2](software-clinico.md).
- **Nada editable después de emitir**: anular y volver a emitir, conservando el original.
