# F7 · Vigilancia epidemiológica (R-16): plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** que la app avise al registrar un diagnóstico de notificación obligatoria y que la clínica pueda bajar el
resumen semanal (EPI 1 grupal) de los casos de la semana epidemiológica.

**Architecture:** la lista de códigos de notificación obligatoria vive en `core` (`cie10/NotifiableData.kt`), con
el mismo formato de texto que `Cie10Data.kt`. **Se entrega vacía** hasta tener la lista oficial: el mecanismo se
prueba con una lista de test. Al guardar una consulta, el servidor marca en `consultation_diagnoses.notifiable`
qué diagnósticos lo eran en ese momento (R-12: se inserta y no se toca). La exportación EPI 1 agrega por código,
sexo y grupo de edad, **sin datos identificativos**.

**Tech Stack:** Kotlin Multiplatform (`core`), Ktor + Exposed (`server`), Compose Multiplatform (`app/shared`).

**Spec:** [00-indice](2026-12-09-00-indice.md) (fila F7) · `docs/legal/requisitos-producto.md` R-16 ·
`docs/legal/operacion-clinica.md` §3 (fila «Enfermedades de notificación obligatoria»: caso sospechoso en 24 h
con el EPI 1 individual; EPI 1 grupal cada semana, el lunes siguiente, cargado en VIEPI hasta el martes a las 14h00).

> ⚠️ **Avisa al usuario:** la obligación está verificada (LOS arts. 61–62, ✅), pero **la norma técnica SIVE no se
> leyó** (⚠️). Por eso no se sabe la lista oficial de eventos, el formato exacto del EPI 1 grupal, los grupos de
> edad ni la regla de la semana epidemiológica. El plan entrega el mecanismo, los marca como criterio prudente
> y no inventa ningún código.
>
> **Bloqueo externo:** la lista oficial MSP/SIVE de eventos con sus códigos CIE-10. Sin ella el aviso nunca salta;
> el resto funciona.

## Global Constraints

- Todas las del [índice](2026-12-09-00-indice.md#global-constraints-valen-en-todas-las-fases).
- **No inventes códigos.** `NotifiableData.kt` queda vacío, con un comentario que diga de dónde hay que sacar la
  lista. Los tests usan una lista propia que se pasa como parámetro.
- **R-12:** la marca `notifiable` se guarda al insertar el diagnóstico y no cambia aunque la lista cambie después.
- **R-21:** el aviso es clínico: solo lo ve la cadena sanitaria. La exportación es agregada (sin nombres,
  documentos ni fechas de nacimiento). La descarga el administrador.
- **R-22:** la descarga deja una línea `EXPORT` de clínica (documento vacío).
- **R-40:** el nombre del archivo no identifica a nadie: `epi1-<año>-S<semana>.csv`.
- **R-46:** nada se manda al paciente.

## Review Focus

1. **Consulta corregida** (`replacesId`): cuenta una sola vez, con los diagnósticos de su última versión. Lo fija
   `aCorrectedConsultationCountsOnce` (Task 4).
2. **Límite de semana en Galápagos:** una consulta atendida el sábado a las 23:30 en una sucursal de Galápagos
   cuenta en esa semana, no en la siguiente. Lo fija `weekUsesTheBranchZone` (Task 4).
3. **Semana sin casos:** 200 con solo la cabecera del CSV, no 404. Lo fija `emptyWeekGivesOnlyTheHeader` (Task 4).
4. **Quien no es administrador:** 404 (como las demás rutas de exportación de clínica). Lo fija
   `onlyTheAdministratorDownloadsEpi1` (Task 4).
5. **Lista vacía (lo que se entrega):** ninguna consulta se marca, ningún aviso sale y la exportación funciona.
   Lo fija `emptyCatalogMarksNothing` (Task 1).

---

### Task 1: Catálogo de diagnósticos de notificación obligatoria

**Files:**
- Create: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/cie10/Notifiable.kt`
- Create: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/cie10/NotifiableData.kt`
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/cie10/LEEME.md` (sección «Notificación obligatoria»)
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/NotifiableTest.kt`

**Interfaces:**
- Produces:
  - `internal const val NOTIFIABLE_CSV = """"""` (vacío), en `NotifiableData.kt`, con el comentario: fuente
    pendiente (norma técnica SIVE, RO 107-3S, 21-ago-2025), formato `código;evento`, una línea por código o
    categoría de 3 caracteres.
  - `class NotifiableCatalog(csv: String)`, que tiene:
    - `fun isNotifiable(code: String): Boolean`: compara el código exacto o su categoría de 3 caracteres (`A90`
      cubre `A90.0`). Ignora mayúsculas y el punto, como `Cie10.find`.
    - `fun event(code: String): String?`: el nombre del evento, para el aviso.
  - `val NotifiableDiseases = NotifiableCatalog(NOTIFIABLE_CSV)` (top-level).

- [ ] **Step 1: Write the failing test**

```kotlin
class NotifiableTest {
    private val sample = NotifiableCatalog("A90;Dengue\nA15.0;Tuberculosis del pulmón")
    @Test fun matchesTheCodeOrItsCategory() {
        assertTrue(sample.isNotifiable("A90"))
        assertTrue(sample.isNotifiable("a90.0"))
        assertTrue(sample.isNotifiable("A15.0"))
        assertFalse(sample.isNotifiable("A15.1"))
        assertEquals("Dengue", sample.event("A90.0"))
    }
    @Test fun emptyCatalogMarksNothing() {
        assertFalse(NotifiableCatalog("").isNotifiable("A90"))
        assertFalse(NotifiableDiseases.isNotifiable("A90")) // shipped list is empty until the official one exists
    }
}
```

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :core:jvmTest --tests "com.luminesway.infinityclinic.NotifiableTest"`
Expected: FAIL: `NotifiableCatalog` no existe.

- [ ] **Step 3: Implement `NotifiableCatalog`**, reusando la normalización de `Cie10.kt` (`codeKey`). Si es
  `private`, pásala a `internal`.
- [ ] **Step 4: Write the «Notificación obligatoria» section in `cie10/LEEME.md`**: de dónde sacar la lista, cómo
  cargarla y que hasta entonces el aviso no salta.
- [ ] **Step 5: Run the test. Expected: PASS.**
- [ ] **Step 6: Commit**

```bash
git add core/
git commit -m "Notifiable-disease catalog mechanism, shipped empty until the official SIVE list (F7, R-16)"
```

---

### Task 2: El servidor marca el diagnóstico al guardarlo

**Files:**
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/consultations/Consultation.kt` (`Diagnosis.notifiable`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Database.kt` (`ConsultationDiagnoses.notifiable` + `addMissing`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/consultations/ConsultationRoutes.kt` (`ConsultationService`)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/ConsultationTest.kt`

**Interfaces:**
- Consumes: Task 1.
- Produces:
  - `Diagnosis.notifiable: Boolean = false`. Lo rellena el servidor al listar. Lo que mande la app se ignora.
  - `ConsultationDiagnoses.notifiable = bool("notifiable").default(false)` · `addMissing("consultation_diagnoses", "notifiable" to "BOOLEAN NOT NULL DEFAULT 0")`.
  - `class ConsultationService(db: Database, notifiable: NotifiableCatalog = NotifiableDiseases)`. `create` guarda
    `notifiable.isNotifiable(code)` por diagnóstico y `toConsultations` lo devuelve.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun notifiableDiagnosisIsMarkedWhenSaved() {
    val db = testDatabase()
    val service = ConsultationService(db, NotifiableCatalog("A90;Dengue"))
    // seed a clinic + patient (reuse the helper this test file already has, or insert rows directly)
    val created = service.create(listOf(clinicId), "1700000001",
        Consultation("Fiebre", diagnoses = listOf(Diagnosis("A90", "", DiagnosisKind.PRESUNTIVO), Diagnosis("J06.9", "", DiagnosisKind.DEFINITIVO))),
        branchId = null, by = "doc@clinica.com")
    val listed = service.list(listOf(clinicId), "1700000001", "doc@clinica.com")!!.single()
    assertEquals(listOf(true, false), listed.diagnoses.map { it.notifiable })
}
@Test fun theAppCannotSetTheMark() = testApplication {
    // POST a consultation with Diagnosis("J06.9", ..., notifiable = true) → GET returns notifiable == false
}
```

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew :server:test --tests "com.luminesway.infinityclinic.ConsultationTest"`
Expected: FAIL.

- [ ] **Step 3: Implement the field, the column, the service parameter and the read.** KDoc con R-16 y R-12
  («the mark is what the list said when it was saved»).
- [ ] **Step 4: Run `./gradlew :server:test`. Expected: PASS.**
- [ ] **Step 5: Commit**

```bash
git commit -am "Diagnoses record whether they were notifiable when saved (F7, R-16)"
```

---

### Task 3: Aviso en el formulario de consulta (UI, impeccable)

**Files:**
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/consultations/ConsultationsScreen.kt`
  (`DiagnosisRow`, `ConsultationCard`)
- Modify: `values/strings.xml`, `values-en/strings.xml`
- Test: `app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/ConsultationDraftTest.kt`

**Interfaces:**
- Consumes: Task 1 (`NotifiableDiseases.isNotifiable`, `event`), Task 2 (`Diagnosis.notifiable`).
- Produces: `internal fun ConsultationDraft.notifiableEvents(catalog: NotifiableCatalog = NotifiableDiseases): List<String>`
  (en `ConsultationDraft.kt`): los eventos de los diagnósticos elegidos, sin repetir.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun draftListsTheNotifiableEvents() {
    val d = ConsultationDraft().withDiagnosis(Cie10Diagnosis("A90", "Fiebre del dengue")).withDiagnosis(Cie10Diagnosis("J06.9", "x"))
    assertEquals(listOf("Dengue"), d.notifiableEvents(NotifiableCatalog("A90;Dengue")))
}
```

(Ajusta los nombres de `withDiagnosis` y del tipo de diagnóstico del catálogo a los que ya usa `ConsultationDraft.kt`.)

- [ ] **Step 2: Run it.** `./gradlew :app:shared:jvmTest --tests "*ConsultationDraftTest*"`. Expected: FAIL.
- [ ] **Step 3: Implement `notifiableEvents`. Run the test again. Expected: PASS.**
- [ ] **Step 4: Impeccable: contexto.** `C:/Users/jonas/.claude/skills/impeccable/scripts/impeccable context --target app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/consultations/ConsultationsScreen.kt`.
  Superficie existente, modo Operate.
- [ ] **Step 5: Lee `C:/Users/jonas/.claude/skills/impeccable/reference/craft-floor.md`.**
- [ ] **Step 6: UI.**
  - En `DiagnosisRow`, si el código es de notificación obligatoria, debajo del diagnóstico va un aviso en línea que
    no bloquea el guardado: «Notificación obligatoria (<evento>): reporta el caso sospechoso al MSP en 24 h con el
    EPI 1 individual».
  - En `ConsultationCard`, una etiqueta pequeña «Notificación obligatoria» junto a cada diagnóstico con
    `notifiable == true`.
  - El color sale del rol que `DESIGN.md` usa para advertencias. No uses `error`, porque no es un error. Si no hay
    rol de advertencia, pregunta antes de añadirlo al tema.
  - Antes de escribir la etiqueta, busca en `ui/` (`Hints`, la etiqueta de rol `RoleTag`): si es el 3.er uso de una
    etiqueta igual, extrae el componente (CLAUDE.md).
- [ ] **Step 7: Impeccable: revisión.** `impeccable critique` + `impeccable audit` (`audit.native.md`) +
  `impeccable clarify` (texto del aviso) + `impeccable polish` sobre `ConsultationsScreen.kt`.
- [ ] **Step 8: Verificar mirando.** Para la captura, pon temporalmente `A90;Dengue` en `NOTIFIABLE_CSV`, **sin
  hacer commit de ese cambio**. Haz capturas del diálogo con A90 y de la tarjeta guardada, en claro y oscuro, a
  1280×800 y a ancho de teléfono. Después devuelve `NOTIFIABLE_CSV` a vacío y comprueba con `git diff` que no
  queda nada.
- [ ] **Step 9: Run the global verification command. Expected: BUILD SUCCESSFUL.**
- [ ] **Step 10: Commit**

```bash
git commit -am "Consultation form warns about notifiable diagnoses (F7, R-16)"
```

---

### Task 4: Exportación semanal EPI 1 grupal

**Files:**
- Create: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/consultations/EpiWeek.kt`
- Create: `server/src/main/kotlin/com/luminesway/infinityclinic/clinics/Epi1Routes.kt`
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt` (montar `epi1Routes`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/clinics/ClinicApi.kt`, `clinics/ClinicUi.kt` (sección del administrador)
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/EpiWeekTest.kt`
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/Epi1Test.kt`

**Interfaces:**
- Consumes: Task 2 (`ConsultationDiagnoses.notifiable`).
- Produces:
  - `data class EpiWeek(val year: Int, val week: Int)`
  - `fun epiWeekOf(date: LocalDate): EpiWeek`: semanas de domingo a sábado. La semana 1 es la primera que tiene
    al menos 4 días de enero (regla OPS/CDC). ⚠️ Criterio prudente: la norma SIVE no se leyó; queda en el KDoc.
  - `fun EpiWeek.days(): ClosedRange<LocalDate>`: del domingo al sábado.
  - `val EPI1_AGE_GROUPS = listOf(0..0, 1..4, 5..9, 10..14, 15..19, 20..49, 50..64, 65..150)`, con
    `// ponytail: PAHO-style groups until the SIVE norm is read; change here only`.
  - `class Epi1Service(db: Database)` con
    `fun weekly(clinicId: Long, week: EpiWeek, by: String, now: Long = System.currentTimeMillis()): String` (CSV).
    Cabecera `codigo;evento;sexo;grupo_edad;casos`, una fila por combinación con casos, ordenadas por código, sexo y
    grupo. Cuenta:
    - los diagnósticos `notifiable` de la **última versión** de cada consulta de la clínica;
    - con `attendedAt` dentro de la semana, en la zona de la sucursal de la consulta (`branchZone`);
    - la edad del paciente en la fecha de atención.

    Registra `logAccess(by, clinicId, "", AccessAction.EXPORT)`.
  - Ruta: `GET /clinics/{id}/epi1?year=<y>&week=<w>`. Solo el administrador (si no, 404, como `/export`). Un
    año o una semana que no son válidos (semana fuera de 1..53) dan 400. Responde con `text/csv` y
    `Content-Disposition: attachment; filename="epi1-<y>-S<w>.csv"`.
  - `ClinicApi.epi1(token: String, clinicId: Long, week: EpiWeek): ApiResult<String>`.

- [ ] **Step 1: Write the failing core test**

```kotlin
@Test fun epidemiologicalWeeks() {
    assertEquals(EpiWeek(2025, 1), epiWeekOf(LocalDate(2024, 12, 29)))
    assertEquals(EpiWeek(2025, 53), epiWeekOf(LocalDate(2026, 1, 1)))
    assertEquals(EpiWeek(2026, 1), epiWeekOf(LocalDate(2026, 1, 4)))
    assertEquals(EpiWeek(2026, 49), epiWeekOf(LocalDate(2026, 12, 9)))
    assertEquals(LocalDate(2026, 12, 6)..LocalDate(2026, 12, 12), EpiWeek(2026, 49).days())
}
```

- [ ] **Step 2: Run it.** `./gradlew :core:jvmTest --tests "*EpiWeekTest*"`. Expected: FAIL. Implementa
  `EpiWeek.kt` y vuelve a correrlo. Expected: PASS.
- [ ] **Step 3: Write the failing server tests** (`Epi1Test`, con `ConsultationService(db, NotifiableCatalog("A90;Dengue"))`
  para sembrar datos, y el resto por HTTP con `signUp`/`postJson` de `TestClients.kt`)

```kotlin
@Test fun weeklyCountsBySexAndAgeGroupWithoutIdentifiers() { /* 2 A90 cases (F 30y, M 3y) in week 49 →
    lines "A90;Dengue;FEMALE;20-49;1" and "A90;Dengue;MALE;1-4;1"; csv contains no document nor name */ }
@Test fun aCorrectedConsultationCountsOnce() { /* original + correction (replacesId) both with A90 → casos 1 */ }
@Test fun weekUsesTheBranchZone() { /* Galápagos branch, attendedAt = Sat 2026-12-12 23:30 at UTC-6 → week 49, not 50 */ }
@Test fun emptyWeekGivesOnlyTheHeader() = testApplication { /* 200, body == "codigo;evento;sexo;grupo_edad;casos\n" */ }
@Test fun onlyTheAdministratorDownloadsEpi1() = testApplication { /* worker → 404; admin → 200 and an EXPORT line with document "" */ }
```

- [ ] **Step 4: Run them.** `./gradlew :server:test --tests "*Epi1Test*"`. Expected: FAIL.
- [ ] **Step 5: Implement `Epi1Service`, `epi1Routes` and mount it in `module`.** La última versión de una
  consulta es la que no tiene `replacedById`: usa `toConsultations`, que ya lo calcula, o la misma lógica con la
  columna `replacesId`. Pon el `ponytail:` «scans the clinic's consultations of the week; index attended_at if a
  clinic has hundreds of thousands».
- [ ] **Step 6: Run `./gradlew :server:test`. Expected: PASS.**
- [ ] **Step 7: Impeccable: contexto.** `impeccable context --target app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/clinics/ClinicUi.kt`.
  Operate. Lee `craft-floor.md`.
- [ ] **Step 8: UI.** Solo para el administrador, en la administración de la clínica, junto a la exportación
  completa: «Vigilancia epidemiológica». Lleva un selector de semana con la semana anterior por defecto (la que se
  reporta el lunes), un texto con las fechas (`days()`) y el botón «Descargar EPI 1 (semana N)». El archivo se guarda
  con el mismo `FileSaver` que ya usa la exportación. Si el catálogo está vacío, una nota dice que falta cargar la
  lista oficial y que el archivo saldrá vacío.
- [ ] **Step 9: Impeccable: revisión.** `critique` + `audit` + `clarify` + `polish` sobre `ClinicUi.kt`. Haz capturas.
- [ ] **Step 10: Run the global verification command. Expected: BUILD SUCCESSFUL.**
- [ ] **Step 11: Commit**

```bash
git commit -am "Weekly EPI 1 group export of notifiable diagnoses, aggregated and logged (F7, R-16)"
```

---

## Fuera de esta fase

- **EPI 1 individual (24 h):** lo llena el profesional en VIEPI con los datos de la consulta. La app solo avisa
  (Task 3). Generarlo exige el formato oficial, que no se ha leído.
- **Estadísticas anuales RAS (INEC):** obligación verificada, pero es otra exportación con otro formato. Va en
  F10 o F11 cuando se lea el formulario del INEC.

## Cierre de la fase

- [ ] Run the global verification command (índice). Expected: BUILD SUCCESSFUL.
- [ ] Dile al usuario tres cosas: falta la lista oficial MSP/SIVE (bloqueo); la semana epidemiológica y los grupos
  de edad son ⚠️; para cargar la lista basta con rellenar `NOTIFIABLE_CSV`, siguiendo `cie10/LEEME.md`.
