# Catálogo de medicamentos por clínica — diseño

Fecha: 2026-12-10 · Rama base: `base-tareas`

## Por qué

Al escribir una receta, el profesional tiene que teclear a mano los 9 campos de cada medicamento (genérico,
marca, concentración, forma, vía, dosis, frecuencia, días, unidad) y nadie recuerda con exactitud la
concentración, la forma o la presentación de cada uno. Un catálogo por clínica rellena esos datos al elegir el
medicamento; el profesional solo escribe lo propio del paciente: dosis, frecuencia, días y **cantidad**.

La cantidad ya existe (F3, R‑43: `PrescriptionItem.quantityAmount`, impresa en números y letras). Este cambio no
la modifica; la hace más rápida porque el resto del ítem viene relleno.

## Objetivos

- Un apartado **«Medicamentos»** en la navegación de la clínica: lista con búsqueda; añadir, editar y ocultar.
- En la receta, el campo «Genérico» busca en el catálogo y rellena el ítem al elegir.
- El catálogo viene precargado con los medicamentos más usados de atención primaria (migración Flyway `V3`).
- Cada clínica tiene su propia copia y la adapta.

## No objetivos

- Dosis o frecuencia sugeridas (R‑65: sugerir dosis exige revisar ARCSA antes).
- Interacciones, alergias cruzadas, stock, precios, códigos de barras, inventario de farmacia.
- Estupefacientes y psicotrópicos en la lista inicial (van con la receta especial de ACESS, R‑43 §1.3). Una clínica
  puede añadirlos a mano si quiere; el catálogo no cambia las reglas de receta controlada.
- Actualizar la lista inicial en clínicas que ya la tienen cuando cambie en el futuro.

## Anti-objetivos (sería un fracaso aunque funcione)

- Que editar el catálogo altere una receta ya emitida (R‑12, R‑43: no editables después de emitidas).
- Que la receta solo admita medicamentos del catálogo: lo que no está se sigue escribiendo a mano.
- Que la recepción (u otro rol que no receta) pueda cambiar el catálogo.

## Enfoques considerados

- **A. Lista por clínica con copia inicial — elegido.** Una tabla `medications` con `clinic_id`. La migración
  copia la lista base a cada clínica existente; cada clínica nueva recibe la copia al crearse. Todo es editable por
  la clínica. Un solo modelo, búsqueda en una consulta. Contra: mejoras futuras de la lista base no llegan a copias
  ya existentes (aceptado: no objetivo).
- **B. Lista base global + capa por clínica.** Mejores actualizaciones globales, pero dos tablas, reglas de mezcla
  y de ocultación. Complejidad sin necesidad hoy (la app aún no está en producción).
- **C. Catálogo local en cada equipo.** Descartado: médicos de la misma clínica en equipos distintos verían listas
  distintas.

## Decisiones del usuario

- Cada clínica añade y edita sus propios medicamentos (enfoque A).
- Pueden añadir/editar/ocultar **los que recetan**: `StaffType.prescribes` (medicina, odontología, obstetricia),
  y el administrador de la clínica. Todo miembro de la clínica puede buscar/leer (la receta solo la escriben los
  que recetan, pero la lista no tiene datos de pacientes).

## Diseño

### Datos (core)

`core/.../medications/Medication.kt`:

```kotlin
@Serializable
data class Medication(
    val genericName: String,          // DCI, obligatorio (LOS art. 7 g)
    val brandName: String? = null,
    val concentration: String,        // "500 mg", "250 mg/5 ml"
    val form: String,                 // "tableta", "suspensión oral"
    val route: String,                // "oral", "intramuscular"
    val unit: String,                 // unidad de dispensación: "tabletas", "frasco de 120 ml"
    val antimicrobial: Boolean = false,
    // del servidor:
    val id: Long = 0,
    val clinicId: Long = 0,
    val hidden: Boolean = false,
    val updatedAt: Long = 0,
    val uid: String? = null,
)
```

Validación compartida app/servidor (`validate()`): genérico, concentración, forma, vía y unidad no vacíos tras
`trim`; longitudes máximas (80 por campo de texto). Sin duplicados exactos visibles en la clínica (mismo genérico +
concentración + forma, sin distinguir mayúsculas ni tildes) → error `DUPLICATE`.

Al elegir un medicamento se rellena el borrador del ítem (`ItemDraft` de la app, cuyos campos son texto): genérico,
marca, concentración, forma, vía, unidad (`quantity`) y antimicrobiano. Dosis, frecuencia, días y cantidad quedan
como estaban.

### Base de datos

Tabla `medications` (SQLite y Postgres, `V3__medications.sql` en ambas carpetas):

`id`, `uid VARCHAR(36) NOT NULL UNIQUE`, `clinic_id → clinics(id)` (índice), `generic_name`, `brand_name NULL`,
`concentration`, `form`, `route`, `unit`, `antimicrobial BOOLEAN`, `hidden BOOLEAN DEFAULT false`,
`updated_at BIGINT`, `updated_by VARCHAR(320)` (correo, sin FK a usuarios, como `Members`; R‑31).

Sin borrado: «ocultar» pone `hidden = true` y se puede volver a mostrar. No hay vínculo desde
`prescriptions` a `medications`: la receta guarda su copia de los datos, como hoy.

`Database.kt`: `object Medications : Table("medications")`.

### Lista inicial

- Una sola fuente: `server/src/main/resources/medications/base.csv` (genérico, concentración, forma, vía, unidad,
  antimicrobiano). Sin marca: la lista base es por DCI.
- `V3__medications.sql` crea la tabla. La copia a clínicas existentes la hace una migración de código de Flyway
  `V4__seed_medications` que lee el CSV e inserta para cada clínica (uids deterministas, ver Sincronización). Las
  ubicaciones de Flyway son por dialecto, así que hay dos clases finas `V4` (una en el paquete de cada dialecto) que
  llaman a la misma función de sembrado. Solo inserta; no toca filas clínicas (regla de `Database.kt`).
  *(Llamada del diseñador: el usuario pidió «una migración»; la tabla es SQL y el sembrado es código para no duplicar
  ~80 filas × 2 dialectos.)*
- Al crear una clínica (`ClinicRoutes`, junto al `Clinics.insert`), la misma función siembra el CSV en la clínica
  nueva, dentro de la misma transacción.
- Contenido: ~60–80 medicamentos de atención primaria del Cuadro Nacional de Medicamentos Básicos (CNMB) vigente:
  analgésicos/antipiréticos, AINE, antibióticos orales y parenterales comunes (marcados antimicrobianos),
  antihipertensivos, antidiabéticos, hipolipemiantes, antihistamínicos, gastrointestinales, respiratorios,
  antiparasitarios, vitaminas/hierro, sales de rehidratación. Una línea por presentación (paracetamol 500 mg
  tableta y paracetamol 120 mg/5 ml jarabe son dos filas). ⚠️ El constructor anota en el CSV de qué edición del CNMB
  sale y la lista la revisa un profesional antes de usar con pacientes reales.

### Servidor

`server/.../medications/MedicationRoutes.kt`, con la misma autenticación y control de clínica que el resto
(`ClinicAccess`):

- `GET  /clinics/{id}/medications?q=&hidden=` — miembros de la clínica. Sin `q`: todos (ordenados por genérico).
  Con `q`: coincidencia por palabras en genérico o marca, sin tildes ni mayúsculas. `hidden=true` incluye ocultos
  (para el apartado); por defecto no.
- `POST /clinics/{id}/medications` — los que recetan + admin. Valida; `uid` del cliente o nuevo.
- `PUT  /clinics/{id}/medications/{medId}` — los que recetan + admin. Edita campos y `hidden`.
- Respuestas 403 para quien no puede editar; 409 `DUPLICATE`; 400 con los errores de `validate()`.
- No entra en el registro de accesos clínicos (no son datos de pacientes).
- Al terminar una clínica (`ExportRoutes`, línea del borrado de `specialties`), borrar también sus `medications`.
  No se incluyen en la exportación: no son datos de pacientes, igual que las especialidades. *(Llamada del
  diseñador.)*
- Sembrado al crear clínica: en `ClinicService.create`, tanto para clínicas creadas en la app como subidas por
  sincronización; los uids deterministas evitan duplicados.

### Sincronización (escritorio ↔ servidor central)

Nuevo paso de sincronización del catálogo que corre **para todo miembro de la clínica**, no solo para el
administrador (a diferencia de sucursales y equipo): así las ediciones de un médico que no es admin llegan al
central y las de los demás le llegan a él. *(Llamada del diseñador, se sigue de la decisión «editan los que
recetan».)* Empareja por `uid`. Lo que existe en un solo lado se crea en el otro (subir solo si la cuenta receta o es
admin; si no, solo se baja); si existe en ambos y difiere, gana el `updatedAt` más reciente, sin diálogo de conflicto:
es un catálogo, no un registro clínico, y la receta muestra los datos rellenos antes de emitirse. *(Llamada del
diseñador.)*

**Uids deterministas para la lista inicial**: cada fila sembrada lleva `uid = UUID por nombre (v3, `UUID.nameUUIDFromBytes`) de (uid de la clínica + clave de la
fila del CSV)`. Como el uid de la clínica es el mismo en ambos lados (A08), la copia sembrada en local y la sembrada en
el central tienen los mismos uids y no hay duplicados ni paso de emparejamiento. Los medicamentos añadidos a mano
llevan uid aleatorio. *(Llamada del diseñador.)*

### App

- `Destination.MEDICATIONS` (icono de píldora), visible para todos los miembros; los botones de añadir/editar/
  ocultar solo para los que recetan y el admin. En móvil va en la hoja «Más», no en la barra inferior; en ventana
  ancha aparece en el riel lateral como los demás.
- `medications/MedicationsScreen.kt`: buscador arriba, lista (genérico en negrita, luego concentración · forma ·
  vía; marca si hay; etiqueta «Antimicrobiano»), interruptor «Mostrar ocultos», `OverflowMenu` por fila
  (Editar / Ocultar o Mostrar), FAB «Añadir». `EmptyState` cuando no hay resultados.
- `MedicationDialog`: los 7 campos, con los errores de `validate()` en su campo.
- `medications/MedicationApi.kt`, mismo patrón que `PrescriptionApi`.
- Receta (`PrescriptionSection.ItemBlock`): el campo «Genérico» muestra, bajo él y mientras se escribe, hasta 8
  coincidencias del catálogo (mismo patrón visual que `DiagnosisPicker`). Al elegir una, se rellena el ítem con
  `toItem()` (sobrescribe marca/concentración/forma/vía/unidad/antimicrobiano) y el foco pasa a «Dosis». Escribir
  sin elegir sigue funcionando como hoy. Si el componente de sugerencias se usa 2+ veces junto a `DiagnosisPicker`,
  extraer lo común a `ui/` (regla de CLAUDE.md).
- Textos en `values/strings.xml` (es) y `values-en/strings.xml` (en). Componente nuevo en `ui/` → línea en
  `DESIGN.md` › Patterns.

### Pruebas

- core: `validate()` (campos vacíos, duplicado); uid determinista estable para la misma clínica y fila.
- server: migración en una BD con clínicas → cada clínica tiene la lista; clínica nueva sembrada; permisos
  (recepción 403 en POST/PUT, puede GET); búsqueda sin tildes; ocultar no borra y no sale por defecto; editar un
  medicamento no cambia una receta ya emitida.
- sync: alta en local llega al central; un médico miembro (no admin) sube su edición; recepción solo baja; edición más reciente gana; clínica sembrada en ambos lados no se duplica.

## Normativa citada

R‑12 y R‑43 (recetas no editables tras emitirse; la receta guarda copia), LOS art. 7 g (DCI obligatorio y
primero), R‑65 (no sugerir dosis), R‑43 §1.3 (controlados fuera de la lista base), R‑31 (correo sin FK a usuarios).

## Para el constructor

Nombres de archivos internos, orden de pasos, detalles de la UI no descritos aquí, y el contenido exacto del CSV
(dentro de los criterios de arriba).
