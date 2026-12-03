# Base legal de Infinity Clinic (Ecuador)

Qué exige la normativa ecuatoriana a un software clínico, organizado para que **una persona o una IA**
lo consulte antes de diseñar o cambiar una función. Se revisa cada mes de forma automática
([REVISION.md](REVISION.md)).

> **No es asesoría legal.** Resume normas públicas para orientar el producto. Antes de usar la app con
> pacientes reales, conviene que un abogado revise [requisitos-producto.md](requisitos-producto.md).

**Última revisión: 2026-12-02** · Próxima: ver [REVISION.md](REVISION.md).

## Documentos

| Archivo | Cuándo consultarlo |
|---|---|
| [requisitos-producto.md](requisitos-producto.md) | **Siempre primero.** La lista de requisitos `R-xx` con prioridad, fuente y estado en la app |
| [historia-clinica.md](historia-clinica.md) | Datos del paciente, consultas, formularios HCU, acceso, conservación, copias |
| [proteccion-datos.md](proteccion-datos.md) | LOPDP, SPDP, consentimiento de datos, derechos del paciente, brechas, nube, contratos |
| [consentimiento-informado.md](consentimiento-informado.md) | Formulario 024: cuándo, quién firma, campos y textos |
| [recetas-y-certificados.md](recetas-y-certificados.md) | Receta médica, receta especial, certificado de reposo del IESS |
| [software-clinico.md](software-clinico.md) | Historia clínica electrónica, firma electrónica, telesalud, ARCSA (software dispositivo médico), CIE‑10/11, HL7 FHIR |
| [operacion-clinica.md](operacion-clinica.md) | Permisos ACESS, tipología de establecimientos, registro de profesionales, reportes al MSP/INEC, facturación SRI |
| [fuentes.md](fuentes.md) | Registro de todas las normas (ID, estado, enlace, fecha de revisión) y páginas que hay que vigilar |
| [REVISION.md](REVISION.md) | Procedimiento de revisión mensual y bitácora de cambios |

## Cómo usar esta base (instrucciones para la IA)

1. **Antes de implementar algo que toque** pacientes, historias clínicas, consultas, documentos
   (recetas, certificados, consentimientos, PDF), permisos y roles, borrado, exportación,
   notificaciones, sucursales o facturación, lee
   [requisitos-producto.md](requisitos-producto.md) y el documento temático correspondiente.
2. **Cita el requisito** (`R-xx`) en el KDoc, en el commit o en tu respuesta cuando una decisión
   dependa de él. Ejemplo: `// R-12: los registros clínicos no se editan, se versionan`.
3. **Respeta la marca de verificación**:
   - ✅ se comprobó en el texto de la norma: trátalo como regla.
   - ⚠️ viene de una fuente secundaria o no se confirmó la vigencia: aplícalo como criterio prudente,
     pero avisa al usuario de que no está verificado.
4. **Si una petición del usuario choca con un requisito** (por ejemplo, "borra los pacientes de esta
   cuenta" frente a R‑30/R‑31), dilo antes de implementarla y propón la alternativa que cumple.
5. **Si la revisión es antigua** (la última fecha supera los 45 días) o el tema no está cubierto, avisa
   de que puede estar desactualizado y sugiere ejecutar la revisión ([REVISION.md](REVISION.md)).
6. **No modifiques estos archivos** mientras implementas una función. Se actualizan con la revisión
   periódica, o cuando el usuario lo pide de forma explícita.
7. Si existe `docs/legal/ALERTA.md`, la última revisión encontró un cambio que afecta a la app:
   menciónalo al usuario.

## Mapa rápido: «¿puedo…?»

| Pregunta | Respuesta corta | Ver |
|---|---|---|
| ¿Borrar un paciente o su historia? | No. Solo borrado lógico; conservar 15 años desde la última atención | R‑30, R‑32 |
| ¿Purgar los datos de una cuenta cerrada? | Solo los datos de la cuenta; nunca pacientes ni consultas | R‑31 |
| ¿Editar una consulta ya guardada? | No. Se agrega una corrección como nueva versión | R‑12 |
| ¿Que la recepción vea diagnósticos? | No. Solo la identificación | R‑21 |
| ¿Mandar el diagnóstico por correo o en una notificación? | No | R‑46 |
| ¿Pedir consentimiento LOPDP para atender? | No hace falta para la atención; sí para marketing o compartir datos | [proteccion-datos §1.2](proteccion-datos.md) |
| ¿Alojar en AWS u otra nube fuera de Ecuador? | Sí, con contrato de encargo; no es transferencia (vigilar el borrador de salud) | [proteccion-datos §5](proteccion-datos.md) |
| ¿Poner el diagnóstico en la factura? | No | [operacion-clinica §4](operacion-clinica.md) |
| ¿Usar IA para sugerir diagnósticos o dosis? | No sin revisar ARCSA y la SPDP | R‑65 |
| ¿Cuánto tiempo tengo para entregar una copia de la historia? | 48 horas | R‑40 |
| ¿Cuánto tiempo para avisar de una brecha? | 2 días a la clínica (Infinity Clinic como encargado) | R‑25 |
