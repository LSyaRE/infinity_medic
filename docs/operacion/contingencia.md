# Contingencia: qué hacer si el sistema se cae

**Requisito:** R-26 (procedimiento manual para cuando el sistema se cae) · AM 0009‑2017, disposición general
única; AM 115 arts. 13–19 (plan de contingencia). Detalle en [`docs/legal/`](../legal/README.md).

Este documento es la base del plan de contingencia de cada clínica. Imprímalo y téngalo junto a los formularios
en papel: si el sistema no funciona, no podrá abrirlo en la app.

## 1. Se cae el servidor central (internet o nube)

La app de **escritorio** sigue funcionando: trabaja con la base de datos de la propia computadora.

- En la cabecera aparece **«Sin servidor central»** (al pasar el ratón: «Trabajando sin el servidor central»).
- Siga atendiendo con normalidad. Lo que guarde queda en esta computadora.
- La app reintenta sola cada 5 minutos. Al volver la conexión, sube lo pendiente; si alguien cambió el mismo
  dato en otra computadora, pide elegir qué valor conservar.
- Mientras dure el corte, cada computadora solo ve lo que tiene guardado: un paciente registrado en otra sucursal
  puede no aparecer. Si no aparece, **no lo cree de nuevo** con otros datos; regístrelo en papel (punto 2) y
  pase los datos cuando vuelva la conexión.
- La app **web** y la de **móvil** dependen del servidor: si no cargan, siga el punto 2.
- Quien opera el servidor lo recupera con [despliegue.md](despliegue.md) (reiniciar, sección 4; restaurar una
  copia, sección 6).

## 2. Se cae la computadora (o la app no abre)

Atienda en papel con los formularios del MSP:

- **Formulario 001** (admisión) para pacientes nuevos.
- **Formulario 002** (consulta externa) para cada atención.

En cada hoja anote, como mínimo:

- Fecha y **hora real** de la atención.
- Nombre, firma y número de registro del profesional que atiende.
- Cédula o documento del paciente.

Guarde las hojas juntas, en orden, en un lugar con acceso restringido: son parte de la historia clínica y tienen
la misma confidencialidad.

Avise al responsable del sistema de la clínica y anote la hora en que empezó y terminó el corte.

### Se perdió el equipo o la clave (frase de recuperación)

Los respaldos del escritorio están cifrados con una clave que guarda el sistema operativo de ese equipo. Para poder
abrirlos en otro, cree antes la **frase de recuperación** en *Ajustes › Servidor › Respaldos › Crear frase de
recuperación* y apúntela en papel. La app guarda `clinic.recovery` junto a la base y en la carpeta `backups/`.

- **Equipo nuevo:** instale la app y cree una cuenta local cualquiera (se reemplaza al restaurar). En *Ajustes ›
  Servidor › Respaldos › Restaurar desde otro equipo* elija un respaldo de la carpeta `backups/` copiada (debe llevar
  `clinic.recovery` al lado), escriba la frase y reinicie la app. Los datos que tuviera ese equipo se guardan aparte
  30 días.
- **Mismo equipo sin clave** (por ejemplo, Windows reinstalado conservando `%APPDATA%\InfinityClinic`): al abrir, la
  app pide la frase de recuperación y vuelve a guardar la clave.
- La frase es como una llave física: guárdela en un lugar seguro y cámbiela si sospecha que alguien la vio. Al
  cambiarla, las copias viejas de `clinic.recovery` (por ejemplo, en un USB) siguen abriendo con la frase vieja.
- Copie la carpeta `backups/` a un USB o carpeta de red cada semana: si el disco muere, es lo que queda.

## 3. Pasar el papel al sistema

Cuando el sistema vuelva:

1. Transcriba primero las admisiones (001) y luego las consultas (002), en orden cronológico.
2. Copie el contenido tal cual. No complete ni corrija de memoria: si algo falta en el papel, déjelo vacío.
3. Registre la **fecha real** de la atención, no la de la transcripción, y márquela como **transcrita desde
   papel**, para no falsear la cronología de la historia (AM 115 art. 5). *Las consultas aún no existen en la
   app; estos campos llegan con ellas (tarea T19: `attendedAt` y `transcribedFromPaper`). Hasta entonces, anote en
   el texto «Transcrito desde papel, atención del dd/mm/aaaa hh:mm».*
4. Conserve las hojas originales en el archivo físico de la historia; no las destruya.
5. Si un paciente quedó duplicado (creado en papel y en otra sucursal), no lo borre: avise al responsable para
   unificarlo.

## 4. Después del corte

- Revise en *Ajustes › Servidor* que la sincronización terminó y que no quedan conflictos.
- Anote en el registro de incidentes de la clínica: fecha, duración, causa si se conoce, cuántas atenciones se
  hicieron en papel y quién las transcribió.
- Si el corte pudo exponer datos (robo o pérdida de la computadora, acceso no autorizado), es una **brecha**:
  siga el aviso de brechas (R-25).
