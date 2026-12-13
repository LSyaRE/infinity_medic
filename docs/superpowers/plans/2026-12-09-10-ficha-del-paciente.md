# F9 · Ficha del paciente — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Las cinco secciones de la ficha que hoy muestran «próximamente» (`option_soon`) abren su pantalla: datos
personales, recetas, antecedentes clínicos, exámenes (órdenes de laboratorio e imagen, entidad nueva) y citas
(esta última, cuando exista F8).

**Architecture:** `MainScreen` cambia el booleano `consultationsOpen` por `openSection: PatientSection?`, y cada
sección es una pantalla propia en `patients/` o `consultations/`. Personal, Recetas y Antecedentes reutilizan datos
y rutas que ya existen. Exámenes añade el modelo `ExamOrder` en `core`, las tablas `ExamOrders`/`ExamResults`, sus
rutas, su PDF (R-40), su exportación (R-33/R-41) y su sync, con el mismo patrón que recetas y consentimientos.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, Ktor (servidor y cliente), Exposed + SQLite, PDFBox
(`confidentialPdf`), kotlinx.serialization.

**Spec:** [00-indice](2026-12-09-00-indice.md) (fila F9), `README.md` §4 («Lab and imaging test orders»),
`docs/legal/historia-clinica.md` §3 (formularios 010/012 ✅), `docs/legal/requisitos-producto.md`
(R-10, R-11, R-12, R-13, R-21, R-22, R-33, R-40, R-41, R-46).

## Global Constraints

- Todas las de [00-indice § Global Constraints](2026-12-09-00-indice.md#global-constraints-valen-en-todas-las-fases).
  Toda tarea de UI sigue el [protocolo de impeccable](2026-12-09-00-indice.md#protocolo-de-diseño-con-impeccable-toda-tarea-que-toque-ui)
  (modo **Operate**).
- R-12: `ExamOrders` y `ExamResults` solo admiten inserciones. Anular es una fila nueva con `status = ANULADA` y
  `replacesId`. El resultado se adjunta una sola vez y nunca se reemplaza.
- R-21: leer exámenes exige `clinic.seesClinical`. Pedirlos y anularlos exige `StaffType.ordersExams` (decisión
  D-F9-1). Adjuntar el resultado exige `seesClinical`.
- R-22: listar → `READ`, crear/anular/adjuntar → `CREATE`, PDF → `PRINT`, resultado descargado → `READ`. Siempre
  con `logAccess` dentro de la transacción.
- Límite del resultado: el mismo que el consentimiento (`MAX_CONSENT_ATTACHMENT_BYTES = 5_000_000`): PNG, JPEG o
  PDF, comprobado por sus bytes mágicos.
- Rama: `fase/F9-ficha-del-paciente`. Los ayudantes de test del servidor salen de F0 (`TestClients.kt`). Si F0
  no está, copia el patrón de `PrescriptionRoutesTest.signUp`.
- Rutas abreviadas: `core:` = `core/src/commonMain/kotlin/com/luminesway/infinityclinic/`,
  `server:` = `server/src/main/kotlin/com/luminesway/infinityclinic/`,
  `app:` = `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/`,
  `stest:` = `server/src/test/kotlin/com/luminesway/infinityclinic/`,
  `atest:` = `app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/`.

### Decisiones de esta fase (pregunta antes de la tarea que las usa)

| # | Decisión | Valor por defecto |
|---|---|---|
| D-F9-1 | ¿Quién pide exámenes? | `MEDICINA`, `ODONTOLOGIA`, `OBSTETRICIA` (los mismos que `prescribes`). No hay norma verificada que lo limite: avísalo |
| D-F9-2 | ¿Catálogo de exámenes o texto libre? | Texto libre, hasta 30 líneas de 120 caracteres. El catálogo, cuando haya una fuente oficial |
| D-F9-3 | ¿Se crea la orden desde la consulta o desde la sección Exámenes? | Desde la sección Exámenes, eligiendo la consulta (por defecto la más reciente) |

## Review Focus

1. **La recepción llega a una sección clínica** (estado restaurado, atajo de teclado, URL web): no debe ver nada,
   y el servidor responde 403 en `/exam-orders`. → `visibleSectionsHidesClinicalForReception` (Task 1) y
   `receptionGets403OnExamOrders` (Task 6).
2. **Paciente con enfermedad catastrófica** (R-08): en Personal y en el PDF de la orden se ve el documento, no el
   nombre, mientras no se haya revelado. → `personalFactsShowDocumentForHiddenCatastrophic` (Task 2) y
   `examPdfNamesCatastrophicByDocument` (Task 6).
3. **Contacto borrado por solicitud** (R-32): Personal dice «borrado a petición del paciente» en vez de mostrar
   campos vacíos que parezcan un olvido. → `personalFactsMarkErasedContact` (Task 2).
4. **Segundo resultado, archivo de más de 5 MB o que no es imagen ni PDF**: 409 / 400 y nada guardado.
   → `resultIsAttachedOnceAndChecked` (Task 6).
5. **Resultado para una orden anulada, o una orden de un paciente borrado**: se rechaza (409 / 404).
   → `annulledOrderTakesNoResult` y `deletedPatientHasNoExamOrders` (Task 6).

---

### Task 1: Navegación por secciones

**Files:**
- Modify: `app:patients/PatientOverview.kt` (enum `PatientSection`, filtro de `PatientOverview`)
- Modify: `app:patients/MainScreen.kt:126` (`consultationsOpen`) y `:509-530` (rama de secciones)
- Test: `atest:PatientSectionsTest.kt` (nuevo)

**Interfaces:**
- Produces: `fun visibleSections(showClinical: Boolean): List<PatientSection>` en `PatientOverview.kt`.
  `MainScreen` guarda `var openSection by remember(selectedPatient?.document) { mutableStateOf<PatientSection?>(null) }`.
  Las tareas 2–4, 9 y 10 añaden su rama al `when (openSection)`.

- [ ] **Step 1: Write the failing test**

```kotlin
class PatientSectionsTest {
    @Test fun visibleSectionsHidesClinicalForReception() {
        assertEquals(listOf(PatientSection.PERSONAL, PatientSection.APPOINTMENTS), visibleSections(showClinical = false))
    }
    @Test fun healthStaffSeesEverySection() {
        assertEquals(PatientSection.entries, visibleSections(showClinical = true))
    }
}
```

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :app:shared:jvmTest --tests "*PatientSectionsTest*"`
Expected: FAIL, `Unresolved reference: visibleSections`.

- [ ] **Step 3: Implement `visibleSections(showClinical: Boolean): List<PatientSection>`** = `entries.filter { showClinical || !it.clinical }`.
  `PatientOverview` la usa en lugar del filtro en línea. En `MainScreen` cambia `consultationsOpen` por
  `openSection`:
  - `HISTORY` abre `ConsultationsScreen` como hoy, con `onBack = { openSection = null }`.
  - Las demás secciones siguen mostrando `option_soon` hasta su tarea.
  - Una sección clínica con `!clinic.myStaffType.seesClinical` cae en `PatientOverview` (R-21).

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :app:shared:jvmTest --tests "*PatientSectionsTest*"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/PatientOverview.kt app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/MainScreen.kt app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/PatientSectionsTest.kt
git commit -m "Patient record opens one section at a time (F9, R-21)"
```

---

### Task 2: Sección Personal (solo lectura, con «Editar»)

**Files:**
- Create: `app:patients/PatientPersonalScreen.kt`
- Modify: `app:patients/MainScreen.kt` (rama `PatientSection.PERSONAL`)
- Modify: `app/shared/src/commonMain/composeResources/values/strings.xml` y `values-en/strings.xml`
- Test: `atest:PatientPersonalTest.kt` (nuevo)

**Interfaces:**
- Consumes: `PatientApi.get(token, clinicId, document): ApiResult<PatientSummary>` (registra `READ`, R-22),
  `MainScreen.editPatient(p)` (C01, abre `NewPatientDialog`).
- Produces:
  - `internal data class PersonalFact(val label: StringResource, val value: String)`
  - `internal fun personalFacts(p: PatientSummary, nameShown: Boolean): List<PersonalFact>`, agrupados por
    `PersonalGroup { IDENTITY, CONTACT, EMERGENCY, REPRESENTATIVE }` → `Map<PersonalGroup, List<PersonalFact>>`
  - `@Composable fun PatientPersonalScreen(patient: PatientSummary, nameShown: Boolean, onBack: () -> Unit, modifier: Modifier = Modifier, onEdit: (() -> Unit)? = null)`

- [ ] **Step 1: Write the failing tests**

```kotlin
class PatientPersonalTest {
    private val p = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001",
        birthDate = LocalDate(1990, 1, 1), phone = "0999999999", allergies = "Penicilina")

    @Test fun personalFactsLeaveOutClinicalAndBlankFields() {
        val values = personalFacts(p, nameShown = true).values.flatten().map { it.value }
        assertFalse("Penicilina" in values)          // R-21: clinical data is another section
        assertTrue("0999999999" in values)
        assertTrue(personalFacts(p, true)[PersonalGroup.EMERGENCY].isNullOrEmpty())
    }
    @Test fun personalFactsShowDocumentForHiddenCatastrophic() {
        val values = personalFacts(p.copy(catastrophic = true), nameShown = false).values.flatten().map { it.value }
        assertFalse(values.any { "Ana" in it }); assertTrue("1700000001" in values)
    }
    @Test fun personalFactsMarkErasedContact() {
        val facts = personalFacts(p.withoutContact().copy(contactErasedAt = 1L), true)[PersonalGroup.CONTACT]!!
        assertEquals(Res.string.patient_contact_erased, facts.single().label)
    }
}
```

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew :app:shared:jvmTest --tests "*PatientPersonalTest*"`
Expected: FAIL, `Unresolved reference: personalFacts`.

- [ ] **Step 3: Implement `personalFacts`** (sin campos clínicos; nombre = `displayLabel` salvo `nameShown`;
  contacto borrado → un único hecho `patient_contact_erased` con la fecha) y añade las claves nuevas a los dos
  `strings.xml`.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :app:shared:jvmTest --tests "*PatientPersonalTest*"`
Expected: PASS.

- [ ] **Step 5: Design with impeccable** (superficie nueva, modo Operate)
  - Ejecuta `impeccable context --target app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/PatientPersonalScreen.kt`.
  - Ejecuta `impeccable shape patient-personal`: grupos, orden de lectura, vacío por grupo, botón «Editar» como
    acción principal única.
  - Guarda el resultado en `docs/superpowers/designs/F9-patient-personal.md` y apruébalo con el usuario.
  - Lee `craft-floor.md`.

- [ ] **Step 6: Implement `PatientPersonalScreen`**
  - Cabecera con «Volver», `headlineMedium` y grupos con `titleMedium`.
  - Al abrir, refresca con `PatientApi.get`. Si falla, usa el paciente de la lista y muestra el snackbar de error
    que ya existe.
  - `onEdit` llama a `editPatient(patient)`. Es null para un paciente de otra clínica que comparte (como en
    `PatientOverview`).
  - Si un trozo de etiqueta + valor aparece 3 o más veces junto con `ConsultationsScreen.Detail`, sácalo a
    `ui/LabeledValue.kt` (CLAUDE.md) y reemplaza las copias.

- [ ] **Step 7: Review with impeccable**: `impeccable critique` y `impeccable audit` (`audit.native.md`) sobre el
  archivo, después `impeccable polish`. Haz capturas en claro y oscuro, a 1280×800 y a 390 px, con un `APPDATA`
  de prueba.

- [ ] **Step 8: Run the global check.** Ejecuta el comando del índice. Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 9: Commit** — `git commit -m "Patient record: personal section, read-only with edit (F9, R-08, R-21, R-32)"`

---

### Task 3: Sección Antecedentes (sección `ALLERGIES`)

Muestra grupo sanguíneo, alergias, condiciones y medicación. «Editar» abre el diálogo del paciente en el paso de
salud: el `PUT` versiona (R-12) y el historial ya existe (`PatientVersionsDialog`).

**Files:**
- Create: `app:patients/PatientBaselineScreen.kt`
- Modify: `app:patients/NewPatientDialog.kt:103` (parámetro `initialStep`)
- Modify: `app:patients/MainScreen.kt` (rama `ALLERGIES`, y `editPatient` acepta el paso)
- Test: `atest:NewPatientTest.kt` (añadir)

**Interfaces:**
- Produces:
  - `NewPatientDialog(..., editing: PatientSummary? = null, initialStep: NewPatientStep = NewPatientStep.IDENTITY)`
    (opcional al final; quien llama sin él no cambia)
  - `internal fun PatientSummary.hasBaseline(): Boolean` = alguno de los cuatro campos no está en blanco
  - `@Composable fun PatientBaselineScreen(patient: PatientSummary, onBack: () -> Unit, onShowHistory: () -> Unit, modifier: Modifier = Modifier, onEdit: (() -> Unit)? = null)`

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun baselineIsEmptyUntilAnyClinicalFieldIsSet() {
    val p = PatientSummary(firstSurname = "T", firstName = "A", document = "1700000001", birthDate = LocalDate(1990, 1, 1))
    assertFalse(p.hasBaseline()); assertFalse(p.copy(allergies = "  ").hasBaseline())
    assertTrue(p.copy(bloodType = "O+").hasBaseline())
}
```

- [ ] **Step 2: Run it to verify it fails.** Ejecuta `./gradlew :app:shared:jvmTest --tests "*NewPatientTest*"`.
  Expected: FAIL, `Unresolved reference: hasBaseline`.

- [ ] **Step 3: Implement `hasBaseline` and `initialStep`.** El paso inicial se ignora si no está en
  `patientSteps(showClinical, withRepresentative)` (R-21: la recepción nunca abre el paso de salud).

- [ ] **Step 4: Run it to verify it passes.** Expected: PASS.

- [ ] **Step 5: Design with impeccable**
  - Ejecuta `impeccable shape patient-baseline`. El vacío es `EmptyState` (`ui/`) con la acción «Registrar
    antecedentes».
  - Las alergias son lo más visible (seguridad del paciente) **sin** usar el color `error`: está reservado para
    errores (`DESIGN.md`).
  - Guarda el resultado en `docs/superpowers/designs/F9-patient-baseline.md`. Lee `craft-floor.md`.

- [ ] **Step 6: Implement `PatientBaselineScreen`**
  - `onShowHistory` abre `PatientVersionsDialog` con las versiones que ya carga `showVersions(p)` (el servidor solo
    da las clínicas a la cadena sanitaria).
  - `onEdit` llama a `editPatient(p, NewPatientStep.HEALTH)`.

- [ ] **Step 7: Review with impeccable**: `critique`, `audit`, `polish` y capturas, como en la Task 2.

- [ ] **Step 8: Run the global check.** Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 9: Commit** — `git commit -m "Patient record: clinical baseline section, edits are versioned (F9, R-12, R-21)"`

---

### Task 4: Sección Recetas (todas las del paciente)

**Files:**
- Create: `app:consultations/PatientPrescriptionsScreen.kt`
- Modify: `app:consultations/PrescriptionSection.kt:130` (`PrescriptionCard` pasa de `private` a `internal`)
- Modify: `app:patients/MainScreen.kt` (rama `PRESCRIPTIONS`)
- Test: `atest:PrescriptionTimelineTest.kt` (nuevo)

**Interfaces:**
- Consumes: `PrescriptionApi.list(token, clinicId, document)` y `PrescriptionApi.pdf(...)` (ya registran
  READ/PRINT), y `FileSaver` (como `ConsultationsScreen`).
- Produces:
  - `internal fun prescriptionTimeline(all: List<Prescription>): List<Pair<Prescription, Prescription?>>`: cada
    receta `EMITIDA` con la fila que la anula o reemplaza (o null), de la más nueva a la más vieja
  - `@Composable fun PatientPrescriptionsScreen(token: String, clinicId: Long, document: String, snackbar: SnackbarHostState, onBack: () -> Unit, onSessionExpired: () -> Unit, modifier: Modifier = Modifier)`

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun timelineIsNewestFirstWithReplacement() {
    val a = Prescription(consultationId = 1, id = 1, issuedAt = 10, replacedById = 3)
    val b = Prescription(consultationId = 2, id = 2, issuedAt = 20)
    val void = Prescription(consultationId = 1, id = 3, issuedAt = 30, status = PrescriptionStatus.ANULADA, replacesId = 1)
    assertEquals(listOf(b to null, a to void), prescriptionTimeline(listOf(a, b, void)))
}
```

- [ ] **Step 2: Run it to verify it fails.** Expected: FAIL, `Unresolved reference`.
- [ ] **Step 3: Implement `prescriptionTimeline`.**
- [ ] **Step 4: Run it to verify it passes.** Expected: PASS.
- [ ] **Step 5: Design with impeccable.**
  - Superficie que extiende el sistema: reutiliza `PrescriptionCard`. Anular y reemitir se quedan en la consulta,
    porque necesitan su contexto. Aquí solo hay «PDF».
  - Usa `EmptyState` y `Pagination` (`ui/`) si pasan de 20.
  - Ejecuta `impeccable context --target .../PatientPrescriptionsScreen.kt` y lee `craft-floor.md`.
- [ ] **Step 6: Implement the screen.**
- [ ] **Step 7: Review with impeccable**: `critique`, `audit`, `polish` y capturas.
- [ ] **Step 8: Run the global check.** Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 9: Commit** — `git commit -m "Patient record: every prescription in one section (F9, R-43)"`

---

### Task 5: Modelo `ExamOrder` y validación (core)

**Files:**
- Create: `core:consultations/ExamOrder.kt`
- Create: `core:ScannedFile.kt` (comprobación de archivo escaneado compartida)
- Modify: `core:consultations/Consent.kt:144-155` (`consentAttachmentErrors` usa `scannedFileProblem`)
- Modify: `core:consultations/Prescription.kt` (añade `StaffType.ordersExams` junto a `prescribes`)
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/ExamOrderTest.kt` (nuevo)

**Interfaces:**
- Produces (las usan las tareas 6–9):

```kotlin
enum class ExamKind { LAB, IMAGING }               // formularios 010 / 012
enum class ExamOrderStatus { SOLICITADA, ANULADA }
@Serializable data class ExamOrder(
    val consultationId: Long,
    val kind: ExamKind = ExamKind.LAB,
    val items: List<String> = emptyList(),
    val indication: String = "",                   // clinical indication, required
    val diagnosis: Diagnosis? = null,              // copied from the consultation (R-13)
    val status: ExamOrderStatus = ExamOrderStatus.SOLICITADA,
    val replacesId: Long? = null,
    // filled in by the server:
    val id: Long = 0, val clinicId: Long = 0, val document: String = "",
    val authorEmail: String = "", val authorName: String? = null, val createdAt: Long = 0,
    val replacedById: Long? = null, val issuer: Issuer? = null,
    val resultAt: Long? = null, val resultBy: String? = null,
)
@Serializable data class ExamResult(val data: String, val uploadedBy: String = "", val uploadedAt: Long = 0)
enum class ExamOrderError { NO_ITEMS, TOO_MANY_ITEMS, ITEM_TOO_LONG, INDICATION_REQUIRED, ORIGINAL_REQUIRED, RESULT_INVALID, RESULT_TOO_BIG }
const val MAX_EXAM_ITEMS = 30
const val MAX_EXAM_ITEM = 120
fun ExamOrder.cleaned(): ExamOrder                 // trims, drops blank items
fun ExamOrder.validate(): Set<ExamOrderError>
fun examResultErrors(bytes: ByteArray?): Set<ExamOrderError>
fun ExamOrder.mayBeAnnulledBy(email: String, isClinicAdmin: Boolean): Boolean  // author or admin, like prescriptions
val StaffType.ordersExams: Boolean                 // D-F9-1
// core:ScannedFile.kt
enum class ScanProblem { INVALID, TOO_BIG }
fun scannedFileProblem(bytes: ByteArray?, maxBytes: Int): ScanProblem?   // PNG/JPEG/PDF by magic bytes
```

- [ ] **Step 1: Write the failing tests**

```kotlin
class ExamOrderTest {
    private val ok = ExamOrder(consultationId = 1, items = listOf("Biometría hemática"), indication = "Control anual")
    @Test fun validOrderHasNoErrors() = assertEquals(emptySet(), ok.validate())
    @Test fun blankItemsAndIndicationAreRefused() {
        assertEquals(setOf(ExamOrderError.NO_ITEMS, ExamOrderError.INDICATION_REQUIRED),
            ok.copy(items = listOf(" "), indication = "").cleaned().validate())
    }
    @Test fun limitsAreEnforced() {
        assertTrue(ExamOrderError.TOO_MANY_ITEMS in ok.copy(items = List(31) { "x" }).validate())
        assertTrue(ExamOrderError.ITEM_TOO_LONG in ok.copy(items = listOf("x".repeat(121))).validate())
    }
    @Test fun annulmentOnlyNeedsTheOriginal() {
        assertEquals(setOf(ExamOrderError.ORIGINAL_REQUIRED), ExamOrder(1, status = ExamOrderStatus.ANULADA).validate())
    }
    @Test fun resultMustBeImageOrPdfUpTo5Mb() {
        assertEquals(setOf(ExamOrderError.RESULT_INVALID), examResultErrors("hola".encodeToByteArray()))
        assertEquals(setOf(ExamOrderError.RESULT_TOO_BIG), examResultErrors("%PDF-".encodeToByteArray() + ByteArray(5_000_000)))
    }
    @Test fun onlyPrescribingProfessionsOrderExams() {
        assertTrue(StaffType.MEDICINA.ordersExams); assertFalse(StaffType.ENFERMERIA.ordersExams)
    }
}
```

- [ ] **Step 2: Run them to verify they fail.** Ejecuta `./gradlew :core:jvmTest --tests "*ExamOrderTest*"`.
  Expected: FAIL, `Unresolved reference`.
- [ ] **Step 3: Implement.** `scannedFileProblem` sale del cuerpo actual de `consentAttachmentErrors`, que se
  queda como envoltorio y conserva sus errores. Los tests de `ConsentTest` deben seguir en verde. KDoc citando
  R-12, R-13, R-21 y los formularios 010/012.
- [ ] **Step 4: Run** `./gradlew :core:jvmTest :server:test --tests "*Consent*"`. Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "Exam orders in core: lab and imaging, insert-only, result scan check shared with consents (F9, R-12, R-13)"`

---

### Task 6: Tablas, servicio, rutas y PDF de exámenes (servidor)

**Files:**
- Modify: `server:Database.kt`: tablas `ExamOrders` y `ExamResults` y su `SchemaUtils.create(...)`
- Create: `server:consultations/ExamOrderRoutes.kt` (`ExamOrderService` + `examOrderRoutes`)
- Modify: `server:Application.kt` (monta `examOrderRoutes(ExamOrderService(db), ClinicService(db))`)
- Test: `stest:ExamOrderRoutesTest.kt` (nuevo)

**Interfaces:**
- Consumes: Task 5. `IssuerColumns`, `issuerOf`, `syncedCreatedAt` (`server:consultations/Issuer.kt`).
  `confidentialPdf`, `respondPdf`, `branchZone`, `establishment`, `issuerSection`. `logAccess`.
- Produces:
  - Tabla `ExamOrders` (`exam_orders`): `id`, `clinicId`, `document`, `consultationId → Consultations.id`,
    `authorEmail`, `createdAt`, `receivedAt?`, `kind`, `status`, `items` (JSON), `indication`, y los
    `diagnosisCode/Description/Kind/System/Version` nulos, igual que `RestCertificates`. Además `issuer` y
    `replacesId` (unique). Índice `(clinicId, document)`.
  - Tabla `ExamResults` (`exam_results`): PK `orderId → ExamOrders.id`, `data`, `uploadedBy`, `uploadedAt`,
    `receivedAt?`.
  - Rutas bajo `/clinics/{id}/patients/{document}/exam-orders`:
    - `GET` → `List<ExamOrder>`. 403 sin `seesClinical`.
    - `POST` (`ExamOrder`) → 201. 403 sin `ordersExams`. 400 con `errors.map { it.name }`. 404 si la consulta no
      es de ese paciente. 409 si se anula algo ya anulado. Anular exige `mayBeAnnulledBy`.
    - `GET /{orderId}/pdf` → PDF. Solo para `SOLICITADA`; si está anulada, se imprime marcada «ANULADA: no es
      válida».
    - `GET /{orderId}/result` → bytes con su `ContentType`.
    - `POST /{orderId}/result` (`ExamResult`) → 201 con `data = ""`. 409 si ya hay resultado o la orden está
      anulada. 400 por `examResultErrors`.
  - `internal fun toExamOrders(rows: List<ResultRow>): List<ExamOrder>` (lo usa la Task 7)

- [ ] **Step 1: Write the failing tests** (en `ExamOrderRoutesTest`; los nombres son el contrato)
  - `orderAnnulPrintAndAttachResult`:
    - Un médico pide LAB y aparecen en la lista `status SOLICITADA` y `issuer.name`.
    - La lista registra `READ`; crear, `CREATE`; el PDF, `PRINT`. Comprueba `AccessLog.entries.map { it.action }`.
    - El PDF contiene `"CONFIDENCIAL"`, `"Biometría hemática"`, `"Control anual"` y el registro ACESS.
    - Anular → la original tiene `replacedById`.
  - `receptionGets403OnExamOrders`: `RECEPCION` recibe 403 en el GET y el POST de la lista, en el PDF y en el
    resultado.
  - `nurseCannotOrderButCanAttachResult`: `ENFERMERIA` recibe 403 al pedir y 201 al adjuntar un PNG.
  - `resultIsAttachedOnceAndChecked`: el segundo `POST` da 409. Un texto da 400 con `RESULT_INVALID`. Más de
    5 MB da 400 con `RESULT_TOO_BIG`. El `GET /result` devuelve los mismos bytes.
  - `annulledOrderTakesNoResult`: 409.
  - `deletedPatientHasNoExamOrders`: después de `DELETE /patients/{doc}`, el `GET` de la lista da 404.
  - `examPdfNamesCatastrophicByDocument`: el paciente marcado como catastrófico tiene el PDF sin
    `"Torres"` y con `"1700000001"`.
  - `onlyAuthorOrAdminAnnuls`: otro médico recibe 403 y el admin, 201.
- [ ] **Step 2: Run them to verify they fail.** Ejecuta `./gradlew :server:test --tests "*ExamOrderRoutesTest*"`.
  Expected: FAIL (404 en rutas que no existen o falta compilar).
- [ ] **Step 3: Implement** `ExamOrderService` siguiendo `PrescriptionService` y `ConsentService.attach`:
  - Mismo `Outcome` sellado y misma resolución de `clinics.visibleIds`.
  - El diagnóstico se copia del `ConsultationDiagnoses` que mande el cliente por código, o del primero si no
    manda ninguno.
  - El PDF lleva el título «Orden de laboratorio» o «Orden de imagenología», identificación con
    `displayLabel`, «Exámenes» numerados, «Indicación clínica», «Diagnóstico» e `issuerSection`.
- [ ] **Step 4: Run them to verify they pass.** Expected: PASS.
- [ ] **Step 5: Run the global check.** Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 6: Commit** — `git commit -m "Exam orders on the server: order, annul, PDF and result scan (F9, R-12, R-21, R-22, R-40)"`

---

### Task 7: Exámenes en la exportación y en la terminación (R-33, R-41)

**Files:**
- Modify: `core:clinics/ClinicExport.kt:30` (`ExportedPatientRecord` + `examOrders`, `examResults`, por defecto
  vacíos)
- Modify: `server:clinics/ExportRoutes.kt`: archivos `examenes.json` y `examenes-resultados.json` (`:93`),
  registro por paciente (`:142`), `eraseClinic` (`:270`; resultados, después anulaciones por id descendente,
  después órdenes) y el texto de `LEEME.txt`
- Test: `stest:ExportTest.kt` (añadir)

**Interfaces:**
- Consumes: `toExamOrders` (Task 6).
- Produces: `ExportedPatientRecord.examOrders: List<ExamOrder> = emptyList()`,
  `examResults: List<ExportedExamResult> = emptyList()` con
  `@Serializable data class ExportedExamResult(val orderId: Long, val result: ExamResult)`.

- [ ] **Step 1: Write the failing tests**
  - `exportCarriesExamOrdersAndResults`: el ZIP de la clínica tiene `examenes.json` con la orden y
    `examenes-resultados.json` con los Base64. El export del paciente trae `examOrders.size == 2` (orden y
    anulación).
  - `terminateErasesExamOrders`: después de `POST /terminate`, en la base no quedan filas de `ExamOrders` ni de
    `ExamResults` de esa clínica.
- [ ] **Step 2: Run them to verify they fail.** Ejecuta `./gradlew :server:test --tests "*ExportTest*"`.
  Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run them to verify they pass.** Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "Exports carry exam orders and results; termination erases them (F9, R-33, R-41)"`

---

### Task 8: Exámenes en la sync del escritorio

Decisión: sí se sincronizan. Una orden hecha sin conexión que no llega al servidor central rompería R-10 (la
historia está incompleta).

**Files:**
- Create: `app:consultations/ExamOrderApi.kt` (`list`, `create(..., syncedAt: Long? = null)`, `pdf`, `attach`,
  `result`, como `ConsentApi`)
- Modify: `app:sync/SyncEngine.kt` (`Side` + `exams = ExamOrderApi(server = url)`; `EXAM_ORDERS = Inserts<ExamOrder>(...)`
  junto a `CONSENTS` (`:534`); copia del resultado como `copyScan` (`:398`))
- Test: `app/desktopApp/src/test/kotlin/com/luminesway/infinityclinic/SyncTest.kt` (añadir)

**Interfaces:**
- Produces: `class ExamOrderApi(server: () -> String = { currentServerUrl }, client: HttpClient = defaultHttpClient)`
  con `suspend fun list(token: String, clinicId: Long, document: String): ApiResult<List<ExamOrder>>`,
  `create(token, clinicId, document, order: ExamOrder, syncedAt: Long? = null): ApiResult<ExamOrder>`,
  `pdf(token, clinicId, document, id: Long): ApiResult<ByteArray>`,
  `attach(token, clinicId, document, id: Long, result: ExamResult): ApiResult<ExamResult>`,
  `result(token, clinicId, document, id: Long): ApiResult<ByteArray>`.

- [ ] **Step 1: Write the failing test.** `examOrderAndResultReachTheOtherSide`: una orden con resultado en el
  servidor local aparece en el remoto con el mismo `createdAt`, el `consultationId` traducido y el resultado
  idéntico. Una segunda sync no la duplica.
- [ ] **Step 2: Run it to verify it fails.** Ejecuta `./gradlew :app:desktopApp:test --tests "*SyncTest*"`.
  Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run it to verify it passes.** Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "Desktop sync carries exam orders and their results (F9, R-10, R-12)"`

---

### Task 9: Sección Exámenes (UI)

**Files:**
- Create: `app:consultations/ExamOrdersScreen.kt` (lista, diálogo de nueva orden, acciones)
- Create: `app:consultations/ExamOrderDraft.kt`
- Modify: `app:patients/MainScreen.kt` (rama `EXAMS`) y los dos `strings.xml`
- Test: `atest:ExamOrderDraftTest.kt` (nuevo)

**Interfaces:**
- Consumes: `ExamOrderApi` (Task 8), `ConsultationApi.list`, `versionChains` (`ConsultationDraft.kt:121`),
  `OverflowMenu`, `EmptyState`, `DateField` no hace falta.
- Produces:
  - `data class ExamOrderDraft(val consultationId: Long, val kind: ExamKind = ExamKind.LAB, val itemsText: String = "", val indication: String = "", val diagnosisCode: String? = null)`
  - `fun ExamOrderDraft.toOrder(): ExamOrder` (una línea por examen)
  - `fun ExamOrderDraft.errors(): Set<ExamOrderError>` = `toOrder().cleaned().validate()`
  - `@Composable fun ExamOrdersScreen(token: String, clinic: Clinic, document: String, myEmail: String, snackbar: SnackbarHostState, onBack: () -> Unit, onSessionExpired: () -> Unit, modifier: Modifier = Modifier)`

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun draftSplitsOneExamPerLine() {
    val d = ExamOrderDraft(consultationId = 7, itemsText = "Glucosa\n\n Urea ", indication = "Control")
    assertEquals(listOf("Glucosa", "Urea"), d.toOrder().cleaned().items); assertEquals(emptySet(), d.errors())
}
```

- [ ] **Step 2: Run it to verify it fails**, then **Step 3: implement**, then **Step 4: run it to verify it
  passes.** Usa `./gradlew :app:shared:jvmTest --tests "*ExamOrderDraftTest*"`.
- [ ] **Step 5: Design with impeccable** (superficie nueva)
  - Ejecuta `impeccable context --target .../ExamOrdersScreen.kt` y después `impeccable shape exam-orders`.
  - Decide:
    - Lista agrupada por estado («Pendiente de resultado», «Con resultado», «Anulada»).
    - Una sola acción principal «Nueva orden».
    - Selector de consulta (la más reciente por defecto, D-F9-3).
    - Tipo LAB/IMAGEN con un control segmentado.
    - Los estados vacío, carga, error y «sin permiso para pedir» (enfermería ve y adjunta).
  - Guarda el resultado en `docs/superpowers/designs/F9-exam-orders.md`, apruébalo y lee `craft-floor.md`.
- [ ] **Step 6: Implement**
  - Las acciones del ⋮ son «PDF», «Adjuntar resultado» (selector de archivo como en `ConsentSection`),
    «Ver resultado» y «Anular» (destructiva, con `ConfirmDialog`, solo si `mayBeAnnulledBy`).
  - «Nueva orden» solo aparece con `clinic.myStaffType.ordersExams`.
- [ ] **Step 7: Review with impeccable**: `critique`, `audit`, `clarify` (textos de error del resultado),
  `polish` y capturas en claro y oscuro, de escritorio y de teléfono.
- [ ] **Step 8: Run the global check.** Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 9: Commit** — `git commit -m "Patient record: exam orders section (F9, R-12, R-21, R-40)"`

---

### Task 10: Sección Citas y retirada de `option_soon` (**solo cuando F8 esté integrada**)

Si F8 no está en `master`, salta esta tarea y deja que `APPOINTMENTS` siga mostrando `option_soon`. Es el único
uso que queda.

**Files:**
- Modify: `app:patients/MainScreen.kt` (rama `APPOINTMENTS` → la pantalla de citas del paciente que produce F8;
  usa el nombre exacto de su bloque *Interfaces*)
- Modify: los dos `strings.xml`: borra `option_soon`
- Test: `atest:PatientSectionsTest.kt` (añadir)

- [ ] **Step 1: Write the failing test.** `everySectionOpensAScreen`: para cada `PatientSection` (con
  `showClinical = true`), `sectionScreen(section)` no es `SectionScreen.SOON`. Primero extrae esa función pura en
  `MainScreen.kt`: `internal enum class SectionScreen { HISTORY, PERSONAL, BASELINE, PRESCRIPTIONS, EXAMS, APPOINTMENTS, SOON }`.
- [ ] **Step 2: Run it to verify it fails** (APPOINTMENTS → SOON). **Step 3: Wire F8's screen and delete
  `SOON`, `option_soon` and its snackbar branch.** **Step 4: Run it to verify it passes.**
- [ ] **Step 5: Check for leftovers.** Ejecuta `grep -rn "option_soon" app/`. Expected: sin resultados.
- [ ] **Step 6: Run the global check and commit** —
  `git commit -m "Patient record: appointments section; no section is 'coming soon' any more (F9, F8)"`

---

## Al cerrar la fase

- [ ] `DESIGN.md` → *Patterns*: una línea por componente nuevo en `ui/` (p. ej. `LabeledValue`, si se creó).
- [ ] `README.md` §4: marca como hechas las órdenes de laboratorio e imagen.
- [ ] Marca F9 como hecha en [00-indice](2026-12-09-00-indice.md).
