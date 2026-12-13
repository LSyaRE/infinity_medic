# Catálogo de medicamentos — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Un catálogo de medicamentos por clínica (apartado propio, sembrado con los más usados) que rellena los ítems de la receta.

**Architecture:** Tabla `medications` con `clinic_id`, creada por `V3` y sembrada por `V4` (migración de código) y al crear cada clínica, desde un CSV, con uids deterministas. Rutas REST dentro de `clinicScope` (no `clinical`). La app añade el destino «Medicamentos», un buscador en el campo «Genérico» de la receta y un paso de sincronización por uid.

**Tech Stack:** Kotlin Multiplatform (core, app/shared), Ktor + Exposed v1 + Flyway (server), Compose Multiplatform.

**Spec:** `docs/superpowers/specs/2026-12-10-catalogo-medicamentos-design.md` (léelo antes de cada tarea).

## Global Constraints

- Código, KDoc y nombres en inglés; textos de UI con `stringResource` en `values/strings.xml` (es) y `values-en/strings.xml` (en).
- Cita requisitos en KDoc cuando decidan algo: R‑12, R‑43 (la receta guarda copia; editar el catálogo no cambia recetas), R‑65 (sin dosis ni frecuencia en el catálogo), R‑31 (`updated_by` es correo, sin FK).
- Toda tabla nueva: `V<n>__*.sql` en `db/migration/sqlite/` **y** `db/migration/postgres/`, y en `ALL_TABLES` (`SchemaTest` lo comprueba).
- Las migraciones solo insertan; nunca UPDATE/DELETE de filas clínicas.
- Editan (crear, editar, ocultar): `clinic.myStaffType.prescribes || clinic.isAdmin`. Leen: todo miembro.
- Sin borrado: ocultar = `hidden = true`.
- Longitud máxima de cada texto: 80.
- Componentes Compose según `CLAUDE.md` (orden de parámetros, KDoc, `@Preview`, colores de `MaterialTheme`); componente nuevo en `ui/` → una línea en `DESIGN.md` › Patterns.
- Ejecutar todo con `./gradlew` desde la raíz; la suite completa al final de cada tarea: `./gradlew :core:jvmTest :server:test :app:shared:jvmTest :app:desktopApp:test`.

## Review Focus

1. **Búsqueda con tildes y mayúsculas** («AMOXICILINA», «ácido») debe encontrar «Amoxicilina», «Ácido acetilsalicílico» → prueba en Task 3 (`searchIgnoresAccentsAndCase`).
2. **Clínica creada en local y subida por sync** no debe acabar con el catálogo duplicado en el central → prueba en Task 2 (`seedUidsDependOnlyOnClinicUidAndRow`) y Task 4 (`seededCatalogIsNotDuplicatedBySync`).
3. **Recepción** no debe poder escribir ni por la app ni por la API, pero sí leer → prueba en Task 3 (`onlyPrescribersAndAdminWrite`).
4. **Editar un medicamento ya usado** no altera una receta emitida → prueba en Task 3 (`editingDoesNotChangeIssuedPrescription`).
5. **Elegir del buscador y luego escribir otro genérico a mano** debe dejar el texto escrito y no volver a sobrescribir → prueba en Task 6 (`typingAfterPickKeepsText`).

---

### Task 1: Modelo y validación (core)

**Files:**
- Create: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/medications/Medication.kt`
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/MedicationTest.kt`

**Interfaces:**
- Produces:
  - `@Serializable data class Medication(genericName: String, brandName: String? = null, concentration: String, form: String, route: String, unit: String, antimicrobial: Boolean = false, id: Long = 0, clinicId: Long = 0, hidden: Boolean = false, updatedAt: Long = 0, uid: String? = null)` con `fun cleaned(): Medication` (trim; marca en blanco → null).
  - `enum class MedicationError { INCOMPLETE, TOO_LONG, DUPLICATE }`
  - `fun Medication.validate(): Set<MedicationError>` (INCOMPLETE si genérico/concentración/forma/vía/unidad en blanco; TOO_LONG si algún texto > `MAX_MEDICATION_TEXT = 80`). DUPLICATE lo decide el servidor.
  - `fun Medication.matchKey(): String` = `foldForSearch` de `"$genericName|$concentration|$form"` sin espacios extremos (para duplicados).
  - `fun Medication.sameContent(other: Medication): Boolean` (los 7 campos editables + `hidden`; ignora id, clinicId, updatedAt, uid) — la usa el sync.
  - `fun Medication.matches(query: String): Boolean` — cada palabra de `foldForSearch(query)` está en `foldForSearch("$genericName ${brandName.orEmpty()}")`.
  - `val Clinic.editsMedications: Boolean get() = myStaffType.prescribes || isAdmin` (en este mismo archivo).

- [ ] **Step 1: Write the failing tests** — `MedicationTest`:
  - `blankFieldsAreIncomplete`: `Medication("Paracetamol", null, " ", "tableta", "oral", "tabletas").validate() == setOf(INCOMPLETE)`.
  - `longTextIsTooLong`: genérico de 81 caracteres → contiene `TOO_LONG`.
  - `cleanedTrimsAndNullsBlankBrand`: `Medication(" Ibuprofeno ", "  ", ...).cleaned()` → `genericName == "Ibuprofeno"`, `brandName == null`.
  - `matchKeyIgnoresAccentsAndCase`: `Medication("Ácido fólico","1 mg","Tableta",…).matchKey() == Medication("acido FOLICO","1 mg","tableta",…).matchKey()`.
  - `matchesByWordsInGenericOrBrand`: `Medication("Amoxicilina", "Amoxil", "500 mg", …).matches("AMOXIL")` true, `.matches("amoxi")` true, `.matches("ibup")` false.
  - `onlyPrescribersAndAdminEdit`: `Clinic(name="x", role=Role.WORKER, myStaffType=StaffType.RECEPCION).editsMedications == false`; `MEDICINA` worker true; `ADMINISTRACION` admin true.
- [ ] **Step 2:** `./gradlew :core:jvmTest --tests "*MedicationTest*"` → FAIL (no compila).
- [ ] **Step 3:** Implementar `Medication.kt` con las firmas de arriba. KDoc: R‑65 (sin dosis/frecuencia), R‑43/R‑12 (la receta copia los datos).
- [ ] **Step 4:** Mismo comando → PASS.
- [ ] **Step 5: Commit** — `git add core/... && git commit -m "Medications: core model, validation and search match"`

---

### Task 2: Tabla, lista inicial y sembrado (server)

**Files:**
- Create: `server/src/main/resources/db/migration/sqlite/V3__medications.sql`, `server/src/main/resources/db/migration/postgres/V3__medications.sql`
- Create: `server/src/main/resources/medications/base.csv`
- Create: `server/src/main/kotlin/com/luminesway/infinityclinic/medications/MedicationSeed.kt`
- Create: `server/src/main/kotlin/db/migration/sqlite/V4__seed_medications.kt`, `server/src/main/kotlin/db/migration/postgres/V4__seed_medications.kt`
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Database.kt` (objeto `Medications`, añadirlo a `ALL_TABLES` tras `Specialties`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/clinics/ClinicRoutes.kt:109-133` (`ClinicService.create`: sembrar tras insertar sucursales)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/clinics/ExportRoutes.kt:408` (borrar `Medications` de la clínica junto a `Specialties`)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/MedicationSeedTest.kt`

**Interfaces:**
- Consumes: `Medication` (Task 1).
- Produces:
  - `object Medications : Table("medications")`: `id` (autoinc, PK), `uid` varchar(36) único, `clinicId` → `Clinics.id` indexado, `genericName`, `brandName` nullable, `concentration`, `form`, `route`, `unit` (varchar 80), `antimicrobial` bool, `hidden` bool default false, `updatedAt` long, `updatedBy` varchar(320).
  - `internal data class SeedRow(generic: String, concentration: String, form: String, route: String, unit: String, antimicrobial: Boolean)`; `internal val BASE_MEDICATIONS: List<SeedRow>` leída de `/medications/base.csv`.
  - `internal fun seedUid(clinicUid: String, row: SeedRow): String = UUID.nameUUIDFromBytes("$clinicUid|${row.generic}|${row.concentration}|${row.form}".toByteArray()).toString()` (stdlib, uuid v3 name-based; pasa `isValidUid`).
  - `internal fun seedMedications(clinicId: Long, clinicUid: String, now: Long)` — Exposed, en la transacción del llamador; `updatedBy = "sistema"`. Usado por `ClinicService.create`.
  - `internal fun seedAllClinics(connection: java.sql.Connection, now: Long)` — JDBC plano (Flyway no tiene Exposed): por cada `SELECT id, uid FROM clinics`, `INSERT` de cada fila con `seedUid`. Usado por ambas `V4`.
  - `class V4__seed_medications : BaseJavaMigration()` en paquetes `db.migration.sqlite` y `db.migration.postgres`; `migrate(context)` = `seedAllClinics(context.connection, System.currentTimeMillis())`.

CSV: cabecera `generic,concentration,form,route,unit,antimicrobial`; separador coma, campos con coma entre comillas dobles (parser mínimo propio, sin dependencia). Primera línea de comentario `# Fuente: CNMB <edición> — revisar por un profesional antes de uso real` (las líneas `#` se ignoran). 60–80 filas, criterios del spec (§Lista inicial), sin psicotrópicos ni estupefacientes, antibióticos con `true`.

- [ ] **Step 1: Write the failing tests** — `MedicationSeedTest`:
  - `baseListIsValidAndHasNoDuplicates`: cada `BASE_MEDICATIONS` convertida a `Medication` → `validate().isEmpty()`; `matchKey()` únicos; `size in 60..80`; al menos una con `antimicrobial`.
  - `seedUidsDependOnlyOnClinicUidAndRow`: `seedUid("u1", r) == seedUid("u1", r)`, `!= seedUid("u2", r)`, `isValidUid(...)`.
  - `newClinicGetsTheBaseList` (testApplication): `signUp`, `POST /clinics` → en BD (`transaction(db) { Medications.selectAll().where { clinicId eq id }.count() }`) == `BASE_MEDICATIONS.size`.
  - `migrationSeedsExistingClinics`: `connectDatabase(tmp)`; insertar una clínica por SQL; `DELETE FROM medications`; `seedAllClinics(conn, 0)` → `count == BASE_MEDICATIONS.size` con uids de `seedUid`.
  - `terminatedClinicLosesItsCatalog`: seguir el flujo de terminación que ya usa `ExportTest` → 0 filas de esa clínica.
- [ ] **Step 2:** `./gradlew :server:test --tests "*MedicationSeedTest*"` → FAIL.
- [ ] **Step 3:** SQL `V3` (mismas columnas en ambos dialectos; `BOOLEAN DEFAULT 0` en sqlite, `DEFAULT FALSE` en postgres; índice único en `uid`, índice en `clinic_id`, FK a `clinics(id)` como las demás), objeto `Medications`, CSV, `MedicationSeed.kt`, las dos `V4`, sembrado en `ClinicService.create` (usa el uid ya guardado de la clínica: léelo de la fila insertada) y borrado en terminación.
- [ ] **Step 4:** Mismo comando → PASS; `./gradlew :server:test --tests "*SchemaTest*" --tests "*MigrationsTest*"` → PASS.
- [ ] **Step 5: Commit** — `git commit -m "Medications: table, base list from CNMB, seeded by V4 and on clinic creation"`

---

### Task 3: Rutas REST (server)

**Files:**
- Create: `server/src/main/kotlin/com/luminesway/infinityclinic/medications/MedicationRoutes.kt`
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt:215-226` (montar dentro de `clinicScope`, fuera de `clinical`, junto a la agenda)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/MedicationRoutesTest.kt`

**Interfaces:**
- Consumes: Task 1 (`validate`, `cleaned`, `matchKey`, `matches`, `editsMedications`), Task 2 (`Medications`).
- Produces (la app los usa en Task 4):
  - `GET /clinics/{id}/medications?q=&hidden=true` → `200 List<Medication>` ordenada por genérico. Sin `hidden=true` excluye ocultos. `q` filtra con `Medication.matches` (en memoria: ~cientos de filas; `// ponytail: filtro en memoria, pasar a SQL si un catálogo supera miles`).
  - `POST /clinics/{id}/medications` body `Medication` → `201 Medication`; con `uid` ya existente en la misma clínica → `200` con la existente (reintento/sync); uid de otra clínica → `409 ["UID_TAKEN"]`; uid inválido → 400 (`requireValidUids`).
  - `PUT /clinics/{id}/medications/{mid}` body `Medication` (incluye `hidden`) → `200 Medication`; 404 si no es de la clínica.
  - Escrituras: `403` si `!call.clinic.editsMedications`; `400 [errores]` de `validate()`; `409 ["DUPLICATE"]` si otra fila **visible** de la clínica tiene el mismo `matchKey()`.
  - El servidor fija `updatedAt = now` y `updatedBy = email` de la sesión.
  - `class MedicationService(db: Database)` con `list(clinicId, query, includeHidden)`, `create(clinicId, m, by): Outcome`, `update(clinicId, id, m, by): Outcome`.

- [ ] **Step 1: Write the failing tests** — `MedicationRoutesTest`, montando un equipo como `ScheduleRoutesTest.team()` (admin MEDICINA, `recepcion@` RECEPCION, `medico@` MEDICINA worker):
  - `onlyPrescribersAndAdminWrite`: recepción `POST` → 403, `PUT` → 403, `GET` → 200 con la lista base; médico `POST` → 201.
  - `searchIgnoresAccentsAndCase`: `GET ?q=ACIDO` contiene una fila cuyo genérico empieza por «Ácido».
  - `hiddenIsExcludedByDefault`: `PUT` con `hidden = true` → no sale en `GET`, sí en `GET ?hidden=true`.
  - `duplicateIsRejected`: `POST` de copia de una fila base con otro uid → 409 `["DUPLICATE"]`.
  - `sameUidTwiceStoresOnce`: dos `POST` con el mismo `uid` → segundo 200, `GET` crece en 1.
  - `editingDoesNotChangeIssuedPrescription`: emitir receta (flujo de `PrescriptionRoutesTest`) con datos de una fila; `PUT` cambia su concentración; la receta listada conserva la concentración original.
- [ ] **Step 2:** `./gradlew :server:test --tests "*MedicationRoutesTest*"` → FAIL.
- [ ] **Step 3:** Implementar servicio y rutas; KDoc con R‑21 (lectura administrativa, fuera de `clinical`), R‑43/R‑12.
- [ ] **Step 4:** Mismo comando → PASS; `--tests "*AuthorizationMatrixTest*"` → PASS (añade las rutas nuevas a su matriz si la prueba lo exige).
- [ ] **Step 5: Commit** — `git commit -m "Medications: REST routes, prescribers and admin write, everyone reads"`

---

### Task 4: API de la app y sincronización

**Files:**
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/medications/MedicationApi.kt`
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/sync/SyncEngine.kt` (`Side` gana `medications`; `syncClinic` y el bucle `memberOf` de `run` llaman a `syncMedications`)
- Test: `app/desktopApp/src/test/kotlin/com/luminesway/infinityclinic/SyncTest.kt` (casos nuevos)

**Interfaces:**
- Consumes: rutas de Task 3; `sameContent` (Task 1).
- Produces:
  - `class MedicationApi(server: () -> String = { currentServerUrl }, client: HttpClient = defaultHttpClient)` con `list(token, clinicId, query: String? = null, includeHidden: Boolean = false): ApiResult<List<Medication>>`, `create(token, clinicId, m): ApiResult<Medication>`, `update(token, clinicId, m): ApiResult<Medication>` (usa `m.id`). Patrón de `PrescriptionApi`.
  - `private suspend fun syncMedications(lid: Long, rid: Long, canWrite: Boolean)` en `SyncEngine`.

Algoritmo de `syncMedications` (lista completa con `includeHidden = true` de ambos lados, emparejadas por `uid`):
```
para cada uid en ambos lados con !sameContent:
    gana el de updatedAt mayor; se escribe con update() en el otro lado
    (si el perdedor es el remoto y !canWrite: no se escribe allí)
solo en local  → canWrite ? remote.create(copy(id = 0)) : nada
solo en remoto → local.create(copy(id = 0))
```
Tras copiar, ambos lados tienen igual contenido, así que la siguiente pasada no hace nada (no hace falta guardar base ni ids). Un 403/409 en una escritura se ignora para esa fila (`listedOrNull`/`createdOrNull` existentes) y no falla la sincronización.
`canWrite` = `lc.editsMedications` (la clínica local trae `role` y `myStaffType`).

- [ ] **Step 1: Write the failing tests** en `SyncTest` (usa `startServer()` existente para local y central):
  - `seededCatalogIsNotDuplicatedBySync`: admin crea clínica en local, sincroniza → `GET` del central tiene `BASE_MEDICATIONS.size` filas (sin duplicados).
  - `newMedicationTravelsBothWays`: alta en local → tras sync está en central; alta en central → tras sync está en local.
  - `newerEditWins`: editar la misma fila en ambos lados, la del central después → tras sync ambos tienen la del central.
  - `memberDoctorUploadsReceptionOnlyDownloads`: médico miembro (no admin) añade en local → llega al central; recepción añade… (no puede en su local: 403) → verificar que su sync no falla y baja lo del central.
- [ ] **Step 2:** `./gradlew :app:desktopApp:test --tests "*SyncTest*"` → FAIL.
- [ ] **Step 3:** Implementar `MedicationApi` y `syncMedications`; KDoc con la llamada del spec (último `updatedAt` gana, sin conflicto; uids deterministas).
- [ ] **Step 4:** Mismo comando → PASS.
- [ ] **Step 5: Commit** — `git commit -m "Medications: app API and two-way catalog sync for every member"`

---

### Task 5: Apartado «Medicamentos»

**Files:**
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/AppNavigation.kt:20-28` (`MEDICATIONS(Res.string.nav_medications, Res.drawable.ic_pharmacy)` antes de `CLINICS`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/MainScreen.kt` (renderizar la pantalla como `TeamScreen` en ~l.694; acción de página «Añadir medicamento» en ~l.525 solo si `clinic.editsMedications`)
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/medications/MedicationsScreen.kt` (pantalla + `private MedicationDialog`)
- Modify: `app/shared/src/commonMain/composeResources/values/strings.xml`, `values-en/strings.xml`
- Modify: `README.md` (una línea en la sección de funciones)
- Test: `app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/MedicationsStateTest.kt`

**Interfaces:**
- Consumes: `MedicationApi` (Task 4), `editsMedications`, `validate` (Task 1); componentes `OverflowMenu`, `EmptyState`, `MenuAction` de `ui/`.
- Produces: `@Composable internal fun MedicationsScreen(session: Session, clinic: Clinic, snackbar: SnackbarHostState, addRequests: Int, onSessionExpired: () -> Unit, modifier: Modifier = Modifier)` (`addRequests` incrementa al pulsar la acción de página, como `bookRequests` de la agenda — mira cómo lo recibe `AgendaScreen` y copia el patrón).
- Lógica pura testeable en el mismo archivo: `internal fun medicationErrorText(errors: Set<MedicationError>, serverCodes: List<String>): List<StringResource>` (mapea `INCOMPLETE`, `TOO_LONG`, `"DUPLICATE"`).

Pantalla (spec §App): buscador; lista (genérico en `titleSmall`, luego «concentración · forma · vía», marca si hay, etiqueta «Antimicrobiano» en `tertiary`); interruptor «Mostrar ocultos»; `OverflowMenu` por fila (Editar / Ocultar o Mostrar) solo si `editsMedications`; `EmptyState` sin resultados. Diálogo con los 7 campos y errores en su campo. Strings (es/en): `nav_medications` «Medicamentos», `medication_new`, `medication_edit`, `medication_hide`, `medication_show`, `medication_show_hidden`, `medication_generic`, `medication_brand`, `medication_concentration`, `medication_form`, `medication_route`, `medication_unit`, `medication_antimicrobial`, `medication_error_incomplete`, `medication_error_too_long`, `medication_error_duplicate`, `medication_empty`, `medication_search`.

- [ ] **Step 1: Write the failing test** — `MedicationsStateTest.errorsMapToTexts`: `medicationErrorText(setOf(INCOMPLETE), listOf("DUPLICATE"))` contiene `Res.string.medication_error_incomplete` y `Res.string.medication_error_duplicate`.
- [ ] **Step 2:** `./gradlew :app:shared:jvmTest --tests "*MedicationsStateTest*"` → FAIL.
- [ ] **Step 3:** Implementar destino, pantalla, diálogo, strings, línea en README.
- [ ] **Step 4:** Mismo comando → PASS; `./gradlew :app:desktopApp:run`, entrar con un médico, abrir «Medicamentos», buscar «amox», añadir uno, ocultarlo, ver «Mostrar ocultos». Con una cuenta de recepción: la lista sí, el menú y la acción no.
- [ ] **Step 5: Commit** — `git commit -m "Medications: catalog section to search, add, edit and hide"`

---

### Task 6: Buscador en la receta

**Files:**
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/ui/SuggestionList.kt`
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/ui/DiagnosisPicker.kt` (usar `SuggestionList`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/consultations/PrescriptionSection.kt` (`ItemDraft`, `ItemBlock` ~l.404-461, quien abre `PrescriptionDialog` carga el catálogo una vez)
- Modify: `DESIGN.md` (Patterns: una línea para `SuggestionList`)
- Test: `app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/PrescriptionDraftTest.kt` (casos nuevos)

**Interfaces:**
- Consumes: `Medication`, `matches` (Task 1), `MedicationApi.list` (Task 4).
- Produces:
  - `@Composable fun <T> SuggestionList(items: List<T>, query: String, noResults: String, onSelect: (T) -> Unit, modifier: Modifier = Modifier, row: @Composable RowScope.(T) -> Unit)` — las filas clicables bajo un campo y la línea «sin resultados» (la parte hoy dentro de `DiagnosisPicker`). Nada se dibuja con `query` en blanco. KDoc + `@Preview` según `CLAUDE.md`.
  - `internal fun ItemDraft.withMedication(m: Medication): ItemDraft` — sobrescribe `generic, brand, concentration, form, route, quantity (= unit), antimicrobial`; conserva `dose, frequency, days, amount`.
  - `internal fun medicationSuggestions(catalog: List<Medication>, query: String, max: Int = 8): List<Medication>` — vacía si `query` en blanco; si no, `catalog.filter { it.matches(query) }.take(max)`.

Comportamiento: en `ItemBlock` el campo «Genérico» muestra `SuggestionList` debajo mientras tiene foco y hay coincidencias **y** el texto no es exactamente el genérico de lo último elegido. Al elegir: `onChange(item.withMedication(m))` y el foco pasa a «Dosis» (`FocusRequester`). Escribir sin elegir funciona como hoy. Si el catálogo no carga (sin red, 403), el campo funciona como texto libre, sin error visible.

- [ ] **Step 1: Write the failing tests** en `PrescriptionDraftTest`:
  - `pickingFillsCatalogFieldsAndKeepsPatientOnes`: `ItemDraft(dose="1", frequency="cada 8 h", days="7", amount="21").withMedication(Medication("Amoxicilina", null, "500 mg", "cápsula", "oral", "cápsulas", antimicrobial = true))` → `generic=="Amoxicilina"`, `quantity=="cápsulas"`, `antimicrobial`, y `dose=="1"`, `days=="7"`, `amount=="21"`.
  - `blankQueryHasNoSuggestions`: `medicationSuggestions(list, " ") == emptyList()`.
  - `suggestionsCapAtEight`: con 20 coincidencias → `size == 8`.
  - `typingAfterPickKeepsText`: `ItemDraft().withMedication(m).copy(generic = "Amoxicilina + ácido clavulánico").generic == "Amoxicilina + ácido clavulánico"` (nada vuelve a sobrescribir; el rellenado solo ocurre en `onSelect`).
- [ ] **Step 2:** `./gradlew :app:shared:jvmTest --tests "*PrescriptionDraftTest*"` → FAIL.
- [ ] **Step 3:** Extraer `SuggestionList` y usarla en `DiagnosisPicker` (sin cambio visible); implementar el buscador en `ItemBlock`; línea en `DESIGN.md`.
- [ ] **Step 4:** Mismo comando → PASS; suite completa (Global Constraints) → PASS; `./gradlew :app:desktopApp:run`: nueva receta, escribir «amox», elegir, comprobar campos rellenos y foco en «Dosis», emitir, abrir el PDF: cantidad en números y letras.
- [ ] **Step 5: Commit** — `git commit -m "Prescription: generic field searches the clinic catalog and fills the item"`
