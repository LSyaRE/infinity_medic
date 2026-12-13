# F11 · Obligaciones documentales — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Cubrir las obligaciones de `docs/legal/` que todavía no tienen `R-xx` ni código: fallecimiento, archivo
activo/pasivo, epicrisis, registro de copias certificadas (48 h), solicitudes de derechos LOPDP (15 días),
entregas para investigación o docencia y autorizaciones para informar a acompañantes o terceros.

**Architecture:** Cada obligación es una tarea independiente con el mismo patrón que el resto del servidor:
- un modelo y su `validate()` en `core`;
- una tabla de solo inserción (R-12) o una columna nueva con `addMissing`;
- rutas bajo `/clinics/{id}/…` con R-21 y R-22;
- su sitio en la exportación (R-33/R-41) y en `eraseClinic`.

Los plazos (48 h, 15 días, 5 años, 10 o 15 años) se calculan en funciones puras de `core`, no se guardan. Una sola
pantalla de pendientes avisa al administrador de lo que vence.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, Ktor, Exposed + SQLite, PDFBox (`confidentialPdf`).

**Spec:** [00-indice](2026-12-09-00-indice.md) (fila F11). `docs/legal/historia-clinica.md` §1, §4, §5 y §6;
`docs/legal/proteccion-datos.md` §1.3 y la sección *Implicaciones* (puntos 6 y 8).

## Global Constraints

- Todas las de [00-indice § Global Constraints](2026-12-09-00-indice.md#global-constraints-valen-en-todas-las-fases).
  Toda tarea de UI sigue el [protocolo de impeccable](2026-12-09-00-indice.md#protocolo-de-diseño-con-impeccable-toda-tarea-que-toque-ui)
  (modo **Operate**).
- **Ninguna de estas obligaciones tiene `R-xx` todavía, y `docs/legal/` no se edita sin que el usuario lo pida.**
  La Task 0 lo resuelve. Mientras tanto, cada KDoc y cada commit citan la fuente exacta (p. ej.
  `historia-clinica §6, AM 5216 art. 30`) y la marca de verificación que tenga.
- **R-30:** nada de esta fase borra historias. «Pasivo» y «conservar hasta» son estados calculados y no disparan
  ninguna purga.
- **R-46:** ningún aviso de vencimiento sale hacia el paciente. Son avisos internos para el administrador.
- Los registros de esta fase (solicitudes, entregas, autorizaciones, epicrisis) **solo admiten inserciones**:
  responder o revocar es una fila nueva que apunta a la original (`replacesId`), igual que en las recetas.
- Plazos en **días y horas naturales** salvo que la Task 0 diga otra cosa (decisión D-F11-2).
- Rama `fase/F11-obligaciones-documentales`. Ayudantes de test de F0 (`TestClients.kt`).
- Rutas abreviadas como en [F9](2026-12-09-10-ficha-del-paciente.md#global-constraints) (`core:`, `server:`,
  `app:`, `stest:`, `atest:`, más `ctest:` = `core/src/commonTest/kotlin/com/luminesway/infinityclinic/`).

### Decisiones de esta fase

| # | Decisión | Valor por defecto |
|---|---|---|
| D-F11-1 | ¿Se añaden los `R-xx` a `requisitos-producto.md` ahora o en la revisión mensual? | Preguntar en la Task 0. No se edita sin un «sí» explícito |
| D-F11-2 | ¿Los «15 días» de la LOPDP son naturales o hábiles? | Naturales (más prudente). La base legal no lo aclara: avísalo |
| D-F11-3 | Campos de la epicrisis (formulario 006) | Los prudentes de la Task 3. `historia-clinica §3` lista el 006, pero no sus campos ⚠️ |
| D-F11-4 | Plazo de conservación que se muestra | El mayor entre 15 años desde la última atención (decisión de producto, §5) y 10 años desde el fallecimiento (manual 2007 ⚠️) |
| D-F11-5 | ¿Quién registra las solicitudes de copia? | Cualquier rol, porque es identificación. Entregar la copia (PDF clínico) exige `seesClinical` (R-21) |

## Review Focus

1. **Fecha de fallecimiento anterior al nacimiento o futura**, o un familiar que pide una copia de un paciente que
   no consta como fallecido: se rechaza. → `deceasedOnMustFallBetweenBirthAndToday` (Task 1) y
   `familyRequestNeedsDeceasedPatient` (Task 4).
2. **Paciente sin ninguna consulta** (registrado y nunca atendido): el archivo pasivo cuenta desde la fecha de
   registro, no se queda «activo» para siempre. → `neverAttendedCountsFromRegistration` (Task 2).
3. **Solicitud de copia a las 23:30 de un viernes**: vence 48 h naturales después, sin redondear a días. Un
   vencido sin entregar aparece en los pendientes. → `copyDueIs48HoursLater` (Task 4) y
   `pendingListsOverdueFirst` (Task 7).
4. **Solicitud de eliminación LOPDP marcada «atendida» sin haber borrado el contacto**: se rechaza (la eliminación
   real es R-32). → `erasureAnsweredOnlyAfterContactErased` (Task 5).
5. **La recepción descarga la copia certificada** (contiene lo clínico): 403. Registrar la solicitud sí puede.
   → `receptionRegistersButCannotDeliverCopy` (Task 4).

---

### Task 0: Autorización para los requisitos nuevos (sin código)

- [ ] **Step 1: Ask the user** (AskUserQuestion). Propón estos `R-xx` con su texto, para añadirlos a
  `docs/legal/requisitos-producto.md`. Son números libres, así que no chocan con los existentes:

  | Propuesto | Requisito | Fuente | Verif. |
  |---|---|---|---|
  | R-17 | Epicrisis (formulario 006) entregable al paciente | LOS art. 7 f; historia-clinica §1, §3, §6 | ✅ derecho · ⚠️ campos |
  | R-18 | Fecha de fallecimiento; conservar 10 años desde el fallecimiento | historia-clinica §5 (manual 2007) | ⚠️ vigencia |
  | R-19 | Archivo activo (5 años desde la última atención) y pasivo | AM 5216 arts. 17 y 38; historia-clinica §5 | ✅ |
  | R-27 | Autorización del paciente para informar a acompañantes o para que haya terceros en la consulta | AM 5216 arts. 22–23; historia-clinica §4 | ✅ |
  | R-28 | Registro de cada entrega para investigación o docencia (receptor, entidad, motivo, firma, fecha) | AM 5216 arts. 7 y 12; historia-clinica §4 | ✅ |
  | R-47 | Registro de solicitudes de copia certificada y entrega en 48 h | AM 5216 arts. 28–32; historia-clinica §6 | ✅ |
  | R-48 | Registro de solicitudes de derechos LOPDP con respuesta en 15 días | LOPDP arts. 13–16, 18, 21, 27; proteccion-datos §1.3 | ✅ |

  Opciones:
  - «Sí, añádelos ahora»: único caso en que se edita `docs/legal/`, a petición del usuario (CLAUDE.md).
  - «Espera a la revisión mensual».
  - «No los quiero».

  Pregunta también D-F11-2 y D-F11-3.
- [ ] **Step 2: Record the decision** en `docs/superpowers/designs/F11-decision-legal.md`, con la fecha, la
  respuesta y los IDs que se usarán.
  - Si la respuesta es «sí», edita **solo** las tablas de `requisitos-producto.md`, con el formato de sus filas, y
    haz un commit aparte: `"Legal base: product requirements R-17, R-18, R-19, R-27, R-28, R-47, R-48 (asked by the user)"`.
  - Si es «no», las tareas citan la fuente en lugar del `R-xx`.
  - Si el usuario rechaza alguna obligación, salta su tarea.

---

### Task 1: Fecha de fallecimiento y plazo de conservación

**Files:**
- Modify: `core:patients/Patient.kt`:
  - `PatientSummary.deceasedOn: LocalDate? = null` (identificación, R-14).
  - `PatientError.DECEASED_DATE_INVALID`.
  - `validate` comprueba la fecha.
  - Funciones de conservación.
- Modify: `server:Database.kt`: `Patients.deceasedOn = varchar("deceased_on", 10).nullable()` +
  `addMissing("patients", "deceased_on" to "VARCHAR(10) NULL")`. Lectura y escritura en `toPatient` y en el
  insert/update de `PatientRoutes.kt`.
- Modify: `app:sync/SyncEngine.kt:87` (`"deceasedOn"` en `PATIENT_FIELDS`)
- Modify: `server:patients/HistoryPdf.kt:99` (`identification` imprime «Fallecido el …»)
- Modify: `app:patients/PatientOverview.kt` (⋮ «Registrar fallecimiento», que abre un diálogo con `ui/DateField`;
  la cabecera muestra «Fallecido el …»)
- Test: `ctest:PatientTest.kt` (o el archivo de pruebas de `Patient.kt` que ya existe) y `stest:PatientTest.kt`

**Interfaces:**
- Produces:
  - `val PatientSummary.deceasedOn: LocalDate?`
  - `fun retainUntil(lastAttendedOn: LocalDate?, registeredOn: LocalDate, deceasedOn: LocalDate?): LocalDate`
    = el mayor entre (`lastAttendedOn ?: registeredOn`) + 15 años y `deceasedOn` + 10 años (D-F11-4)
  - `const val RETENTION_YEARS_FROM_LAST_CARE = 15`, `const val RETENTION_YEARS_FROM_DEATH = 10`

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun deceasedOnMustFallBetweenBirthAndToday() {
    val p = PatientSummary(firstSurname = "T", firstName = "A", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE)
    val today = LocalDate(2026, 12, 9)
    assertTrue(PatientError.DECEASED_DATE_INVALID in p.copy(deceasedOn = LocalDate(1989, 1, 1)).validate(emptySet(), today))
    assertTrue(PatientError.DECEASED_DATE_INVALID in p.copy(deceasedOn = LocalDate(2026, 12, 10)).validate(emptySet(), today))
    assertFalse(PatientError.DECEASED_DATE_INVALID in p.copy(deceasedOn = today).validate(emptySet(), today))
}
@Test fun retentionIsTheLaterOfBothRules() {
    assertEquals(LocalDate(2035, 3, 1), retainUntil(LocalDate(2020, 3, 1), LocalDate(2019, 1, 1), null))
    assertEquals(LocalDate(2041, 6, 1), retainUntil(LocalDate(2020, 3, 1), LocalDate(2019, 1, 1), LocalDate(2031, 6, 1)))
}
```

  En el servidor, `deceasedOnIsVersionedAndSurvivesSync`: un `PUT` con `deceasedOn` guarda la versión anterior en
  `/versions` (R-12) y el `GET` la devuelve.
- [ ] **Step 2: Run them to verify they fail.** Ejecuta `./gradlew :core:jvmTest :server:test --tests "*PatientTest*"`.
  Expected: FAIL.
- [ ] **Step 3: Implement** (columna, validación, sync, PDF).
- [ ] **Step 4: Run them to verify they pass.** Expected: PASS.
- [ ] **Step 5: UI with impeccable.**
  - Cambio en una superficie existente (`PatientOverview`, la cabecera). Ejecuta `impeccable context --target .../PatientOverview.kt`
    y lee `craft-floor.md`.
  - El diálogo usa `DateField` (`ui/`) y `ConfirmDialog` («Este dato queda en el historial»).
  - Después ejecuta `impeccable critique` y `audit` sobre el archivo, y haz capturas.
- [ ] **Step 6: Run the global check and commit** — `git commit -m "Patients can be marked deceased; retention counts from death too (F11, historia-clinica §5)"`

---

### Task 2: Archivo activo y pasivo (calculado, nada se purga)

**Files:**
- Modify: `core:patients/Patient.kt`:
  - `enum class ArchiveState { ACTIVE, PASSIVE }`.
  - `fun archiveState(lastAttendedOn: LocalDate?, registeredOn: LocalDate, today: LocalDate): ArchiveState`.
  - `PatientSummary.lastAttendedAt: Long? = null` (lo rellena el servidor y no va en `PATIENT_FIELDS`).
- Modify: `server:patients/PatientRoutes.kt` (`PatientService.list`/`toPatient` rellenan `lastAttendedAt` con
  `MAX(consultations.attended_at)` por paciente; ver el `ponytail:` de abajo)
- Modify: `app:patients/PatientsTable.kt` (filtro «Archivo pasivo» y su marca en la fila)
- Test: `ctest:` (archivo de pruebas de paciente) y `stest:PatientTest.kt`

**Interfaces:**
- Produces: `const val ACTIVE_ARCHIVE_YEARS = 5` (AM 5216 art. 17 ✅) y `archiveState(...)`, que es `PASSIVE`
  cuando `today > (lastAttendedOn ?: registeredOn) + 5 años` («más de 5 años»).

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun passiveOnlyAfterMoreThanFiveYears() {
    val last = LocalDate(2021, 12, 9)
    assertEquals(ArchiveState.ACTIVE, archiveState(last, LocalDate(2020, 1, 1), LocalDate(2026, 12, 9)))
    assertEquals(ArchiveState.PASSIVE, archiveState(last, LocalDate(2020, 1, 1), LocalDate(2026, 12, 10)))
}
@Test fun neverAttendedCountsFromRegistration() {
    assertEquals(ArchiveState.PASSIVE, archiveState(null, LocalDate(2019, 1, 1), LocalDate(2026, 12, 9)))
}
```

  En el servidor, `listCarriesLastAttendance`: después de dos consultas, `GET /patients` trae `lastAttendedAt`
  igual al `attendedAt` de la más reciente (también de una transcrita de papel, C16). Sin consultas trae null.
- [ ] **Step 2: Run them to verify they fail.** Expected: FAIL.
- [ ] **Step 3: Implement.**
  - Una sola consulta agregada `Consultations.attendedAt.max()` agrupada por `(clinicId, document)` dentro de
    `list`. Pon el comentario
    `// ponytail: aggregate on every list; keep a last_attended_at column if lists get slow (F12 paging)`.
  - Coordínalo con F1: si F1 ya recortó lo que devuelve `GET /patients`, `lastAttendedAt` no es clínico (R-21) y
    puede viajar.
- [ ] **Step 4: Run them to verify they pass.** Expected: PASS.
- [ ] **Step 5: UI with impeccable.**
  - Ejecuta `impeccable context --target .../PatientsTable.kt` y lee `craft-floor.md`.
  - El filtro es un `FilterChip` junto al buscador. La marca «Pasivo» va en `onSurfaceVariant`: no es un error.
  - Después ejecuta `impeccable critique` y `audit`, y haz capturas.
- [ ] **Step 6: Run the global check and commit** — `git commit -m "Patients list shows active and passive archive; nothing is purged (F11, AM 5216 art. 17, R-30)"`

---

### Task 3: Epicrisis (formulario 006)

**Files:**
- Create: `core:consultations/Epicrisis.kt`
- Modify: `server:Database.kt` (tabla `Epicrises`, de solo inserción, con `IssuerColumns` y `replacesId` unique)
- Create: `server:consultations/EpicrisisRoutes.kt` (`EpicrisisService`, `epicrisisRoutes`), montada en
  `server:Application.kt`
- Modify: `server:clinics/ExportRoutes.kt` (`epicrisis.json`, registro por paciente, `eraseClinic`) y
  `core:clinics/ClinicExport.kt` (`epicrises: List<Epicrisis> = emptyList()`)
- Modify: `app:sync/SyncEngine.kt` (`EPICRISES = Inserts<Epicrisis>(...)`)
- Create: `app:consultations/EpicrisisApi.kt` y `app:consultations/EpicrisisSection.kt` (dentro de
  `ConsultationsScreen`, como los certificados)
- Test: `ctest:EpicrisisTest.kt`, `stest:EpicrisisRoutesTest.kt`

**Interfaces:**
- Produces (campos prudentes, D-F11-3 ⚠️):

```kotlin
@Serializable data class Epicrisis(
    val consultationId: Long,                // the visit that closes the episode
    val fromDate: LocalDate, val toDate: LocalDate,   // episode of care
    val reason: String,                      // why care started
    val evolution: String,                   // summary of course and findings
    val diagnoses: List<Diagnosis> = emptyList(),     // final, CIE-10 2018 (R-13)
    val treatment: String,                   // treatment given
    val conditionAtDischarge: String,
    val recommendations: String,
    val status: EpicrisisStatus = EpicrisisStatus.EMITIDA,  // EMITIDA | ANULADA
    val replacesId: Long? = null,
    // server: id, clinicId, document, authorEmail, authorName, createdAt, replacedById, issuer
)
enum class EpicrisisError { DATES_INVALID, REASON_REQUIRED, EVOLUTION_REQUIRED, TREATMENT_REQUIRED, DIAGNOSIS_REQUIRED, FIELD_TOO_LONG, ORIGINAL_REQUIRED }
fun Epicrisis.validate(today: LocalDate): Set<EpicrisisError>
val StaffType.writesEpicrisis: Boolean      // prescribes || PSICOLOGIA
```

  Rutas: `GET|POST /clinics/{id}/patients/{document}/epicrises` y `GET …/{epicrisisId}/pdf`. Lectura con
  `seesClinical`, emisión con `writesEpicrisis`, anulación por el autor o el admin.

- [ ] **Step 1: Write the failing tests**
  - Core, `epicrisisNeedsDatesInOrderAndADiagnosis`:
    - `toDate < fromDate` da `DATES_INVALID`.
    - `toDate > today` da `DATES_INVALID`.
    - Sin diagnósticos da `DIAGNOSIS_REQUIRED`.
    - Una anulación sin `replacesId` da `ORIGINAL_REQUIRED`.
  - Servidor:
    - `issuePrintAndAnnulEpicrisis`: emitir da 201 y READ/CREATE/PRINT en la bitácora. El PDF contiene
      `"CONFIDENCIAL"`, `"Epicrisis"`, el CIE-10 y el registro ACESS, y ni el nombre del archivo ni el título
      de los metadatos llevan nombre ni cédula (R-40). Anular deja `replacedById` en la original.
    - `nurseReadsButCannotIssueEpicrisis` (403).
    - `receptionGets403OnEpicrises`.
    - `exportAndTerminateCoverEpicrises`.
- [ ] **Step 2: Run them to verify they fail.** Ejecuta `./gradlew :core:jvmTest :server:test --tests "*Epicrisis*"`.
  Expected: FAIL.
- [ ] **Step 3: Implement** core, tabla, servicio, PDF (bloques con el mismo orden que los campos), export,
  `eraseClinic` y sync (siguiendo `CERTIFICATES` en `SyncEngine.kt:530`).
- [ ] **Step 4: Run them to verify they pass.** Expected: PASS. Añade también un `SyncTest` llamado
  `epicrisisReachesTheOtherSide`.
- [ ] **Step 5: Design with impeccable** (superficie nueva)
  - Ejecuta `impeccable shape epicrisis`: formulario largo en pasos o en secciones, prellenado (diagnósticos y
    fechas de las consultas del episodio) y estados.
  - Guarda el resultado en `docs/superpowers/designs/F11-epicrisis.md`, apruébalo y lee `craft-floor.md`.
- [ ] **Step 6: Implement `EpicrisisSection`.**
  - Reutiliza el diálogo de diagnósticos de `ConsultationsScreen` (`DiagnosisRow`). Si se copia por segunda vez,
    sácalo a un componente `internal` en `consultations/`.
  - Después ejecuta `impeccable critique`, `audit` y `polish`, y haz capturas.
- [ ] **Step 7: Run the global check and commit** — `git commit -m "Epicrisis (form 006): issue, annul, PDF, export and sync (F11, LOS art. 7 f)"`

---

### Task 4: Registro de solicitudes de copia certificada (48 h)

**Files:**
- Create: `core:patients/CopyRequest.kt`
- Modify: `server:Database.kt` (tablas `CopyRequests` y `CopyDeliveries`; la segunda con PK `requestId`, una
  entrega por solicitud)
- Create: `server:patients/CopyRequestRoutes.kt`, montada en `server:Application.kt`
- Modify: `server:clinics/ExportRoutes.kt` (`solicitudes-copia.json`, `eraseClinic`)
- Test: `ctest:CopyRequestTest.kt`, `stest:CopyRequestRoutesTest.kt`

**Interfaces:**
- Produces:

```kotlin
enum class CopyRequester { PACIENTE, REPRESENTANTE, APODERADO, AUTORIZADO, PROFESIONAL_TRATANTE, AUTORIDAD, FAMILIAR_FALLECIDO }  // AM 5216 art. 28
@Serializable data class CopyRequest(
    val requester: CopyRequester, val requesterName: String, val requesterDocument: String,
    val signedRequest: String? = null,     // Base64 scan; required unless PROFESIONAL_TRATANTE or AUTORIDAD (art. 28)
    // server: id, clinicId, document, requestedAt, registeredBy, deliveredAt, deliveredBy, recipientInformed
)
@Serializable data class CopyDelivery(val recipientInformed: Boolean)  // art. 32: must be true
enum class CopyRequestError { NAME_REQUIRED, DOCUMENT_REQUIRED, SIGNED_REQUEST_REQUIRED, SCAN_INVALID, SCAN_TOO_BIG, NOT_DECEASED, RECIPIENT_NOT_INFORMED }
fun CopyRequest.validate(patientDeceased: Boolean): Set<CopyRequestError>
const val COPY_DEADLINE_HOURS = 48         // art. 30
fun copyDueAt(requestedAt: Long): Long     // requestedAt + 48 h
```

  Rutas bajo `/clinics/{id}/patients/{document}/copy-requests`:
  - `GET` y `POST`: cualquier rol (D-F11-5). Crear registra `CREATE`.
  - `POST /{requestId}/deliver` (`CopyDelivery`): exige `seesClinical`. Responde con el PDF de la historia (el
    mismo generador de `HistoryPdfService.render`), registra `PRINT` y guarda la entrega. 409 si ya se entregó.

  El escaneo reutiliza `scannedFileProblem` (F9, Task 5). Si F9 no está, sácalo aquí desde
  `consentAttachmentErrors`.

- [ ] **Step 1: Write the failing tests**
  - `copyDueIs48HoursLater`: `copyDueAt(t) == t + 172_800_000`.
  - `familyRequestNeedsDeceasedPatient`: `FAMILIAR_FALLECIDO` con `patientDeceased = false` da `NOT_DECEASED`.
  - `signedRequestRequiredExceptProfessionalsAndAuthorities`.
  - Servidor:
    - `registerAndDeliverCopyRequest`: la entrega devuelve `application/pdf` con `"CONFIDENCIAL"`. Un segundo
      deliver da 409. La bitácora tiene `CREATE` y `PRINT`.
    - `receptionRegistersButCannotDeliverCopy`: el POST da 201 y el deliver, 403.
    - `deliveryNeedsRecipientInformed` (400).
- [ ] **Step 2: Run them to verify they fail.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run them to verify they pass.** Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "Certified copy requests: register, 48-hour deadline, delivery as PDF (F11, AM 5216 arts. 28-32)"`

(La UI va con la Task 7, que junta todos los pendientes.)

---

### Task 5: Solicitudes de derechos LOPDP (15 días)

**Files:**
- Create: `core:patients/RightsRequest.kt`
- Modify: `server:Database.kt` (tablas `RightsRequests` y `RightsAnswers`, una respuesta por solicitud)
- Create: `server:patients/RightsRequestRoutes.kt`, montada en `server:Application.kt`
- Modify: `server:clinics/ExportRoutes.kt` (`solicitudes-derechos.json`, `eraseClinic`)
- Test: `ctest:RightsRequestTest.kt`, `stest:RightsRequestRoutesTest.kt`

**Interfaces:**
- Produces:

```kotlin
enum class DataRight { ACCESO, RECTIFICACION, ELIMINACION, OPOSICION, PORTABILIDAD, SUSPENSION }   // LOPDP arts. 13-17, 19
enum class RightsRequester { TITULAR, REPRESENTANTE, HEREDERO }   // arts. 21 and 27
enum class RightsOutcome { ATENDIDA, DENEGADA_ART_18, PARCIAL }
@Serializable data class RightsRequest(val right: DataRight, val requester: RightsRequester, val requesterName: String, val note: String? = null /* server: id, clinicId, document, requestedAt, registeredBy, answer */)
@Serializable data class RightsAnswer(val outcome: RightsOutcome, val note: String)
enum class RightsRequestError { NAME_REQUIRED, HEIR_NEEDS_DECEASED, MINOR_NEEDS_REPRESENTATIVE, NOTE_REQUIRED, ERASURE_NOT_DONE }
fun RightsRequest.validate(patient: PatientSummary, today: LocalDate): Set<RightsRequestError>
fun RightsAnswer.validate(request: RightsRequest, requestedAt: Long, contactErasedAt: Long?): Set<RightsRequestError>
const val RIGHTS_DEADLINE_DAYS = 15
fun rightsDueAt(requestedAt: Long): Long
```

  Solo el administrador puede usarlas (responsable del tratamiento, como `erase-contact`, R-32):
  `GET|POST /clinics/{id}/patients/{document}/rights-requests` y `POST …/{requestId}/answer`.
  - Un menor de 15 años exige `REPRESENTANTE` (art. 21).
  - `HEREDERO` exige `deceasedOn` (art. 27, Task 1).
  - `DENEGADA_ART_18` exige una nota. Es el caso de borrar la historia clínica: no procede.
  - `ELIMINACION` + `ATENDIDA` exige `contactErasedAt >= requestedAt`.

- [ ] **Step 1: Write the failing tests**
  - `rightsDueIn15Days`.
  - `minorUnder15NeedsRepresentative`.
  - `heirNeedsDeceasedPatient`.
  - `erasureAnsweredOnlyAfterContactErased`: responder antes de `POST /erase-contact` da 400 `ERASURE_NOT_DONE`;
    después, 201.
  - `onlyAdminHandlesRightsRequests`: un médico que no es admin recibe 403.
  - `answeringTwiceIsConflict` (409).
- [ ] **Step 2: Run them to verify they fail**, **Step 3: implement**, **Step 4: run them to verify they pass.**
- [ ] **Step 5: Commit** — `git commit -m "LOPDP rights requests with a 15-day deadline; erasure answered only after R-32 (F11, LOPDP arts. 13-18, 21, 27)"`

---

### Task 6: Entregas para investigación o docencia, y autorizaciones para acompañantes

Dos registros pequeños con la misma forma (de solo inserción, con revocación o anulación por `replacesId`). Van
en una tarea porque comparten las tablas y las pruebas de patrón.

**Files:**
- Create: `core:patients/Disclosures.kt`
- Modify: `server:Database.kt` (tablas `DataHandovers` y `CompanionAuthorizations`)
- Create: `server:patients/DisclosureRoutes.kt`, montada en `server:Application.kt`
- Modify: `server:clinics/ExportRoutes.kt` (`entregas-investigacion.json`, `autorizaciones-acompanantes.json`,
  `eraseClinic`)
- Modify: `app:patients/PatientPersonalScreen.kt` (F9, Task 2; grupo «Autorizados a recibir información»)
- Test: `ctest:DisclosuresTest.kt`, `stest:DisclosureRoutesTest.kt`

**Interfaces:**
- Produces:

```kotlin
// AM 5216 art. 12: one per hand-over, clinic-wide. Only a register: no data is generated or sent from the app
// (anonymised datasets need prior SPDP authorisation, LOPDP art. 31.3; proteccion-datos, Implicaciones 8).
enum class HandoverPurpose { INVESTIGACION, DOCENCIA }
@Serializable data class DataHandover(val purpose: HandoverPurpose, val receiver: String, val entity: String, val reason: String,
    val handedOn: LocalDate, val patientsCount: Int, val identified: Boolean, val signedAct: String /* Base64 scan, required */)
// AM 5216 arts. 22-23: per patient, who may be told about them or be present.
enum class CompanionScope { INFORMAR, PRESENCIA_EN_CONSULTA }
@Serializable data class CompanionAuthorization(val personName: String, val relation: String, val scope: CompanionScope,
    val grantedByRepresentative: Boolean = false, val status: AuthorizationStatus = AuthorizationStatus.VIGENTE, val replacesId: Long? = null)
enum class AuthorizationStatus { VIGENTE, REVOCADA }
fun DataHandover.validate(today: LocalDate): Set<DisclosureError>
fun CompanionAuthorization.validate(patient: PatientSummary, today: LocalDate): Set<DisclosureError>
enum class DisclosureError { FIELD_REQUIRED, FIELD_TOO_LONG, DATE_FUTURE, COUNT_INVALID, ACT_REQUIRED, ACT_INVALID, IDENTIFIED_NEEDS_PATIENTS, ORIGINAL_REQUIRED, REPRESENTATIVE_REQUIRED }
```

  Rutas:
  - `GET|POST /clinics/{id}/data-handovers`: solo el admin.
    - `identified = true` se rechaza (`IDENTIFIED_NEEDS_PATIENTS`) mientras no exista un flujo de autorización
      por paciente (art. 7). Pon un `ponytail:` con el techo.
  - `GET|POST /clinics/{id}/patients/{document}/companions`: cualquier rol. Es identificación y la recepción
    necesita saber a quién puede informar.
    - Crear registra `CREATE`.
    - Un menor exige `grantedByRepresentative = true` (art. 22).

- [ ] **Step 1: Write the failing tests**
  - `handoverNeedsSignedActAndIsAdminOnly`: sin acta da 400 y un no admin, 403.
  - `identifiedHandoverIsRefusedForNow`.
  - `companionAuthorizationCanBeRevoked`: VIGENTE y después REVOCADA con `replacesId`. La lista marca la original
    como reemplazada.
  - `minorCompanionNeedsRepresentativeGrant`.
- [ ] **Step 2: Run them to verify they fail**, **Step 3: implement**, **Step 4: run them to verify they pass.**
- [ ] **Step 5: UI.**
  - Grupo en `PatientPersonalScreen`: cambio en una superficie existente. Ejecuta
    `impeccable context --target .../PatientPersonalScreen.kt` y lee `craft-floor.md`.
  - Lista con «Revocar» en `OverflowMenu`. Diálogo de alta.
  - Después ejecuta `impeccable critique` y `audit`, y haz capturas.
  - Las entregas para investigación tienen su sitio en la pantalla de la Task 7.
- [ ] **Step 6: Run the global check and commit** — `git commit -m "Registers for research hand-overs and companion authorisations (F11, AM 5216 arts. 7, 12, 22-23)"`

---

### Task 7: Pendientes legales del administrador (UI de las tareas 4–6)

**Files:**
- Create: `core:patients/PendingRequests.kt`
- Modify: `server:patients/CopyRequestRoutes.kt` (`GET /clinics/{id}/pending-requests`: solo el admin; junta
  copias y derechos sin responder de la clínica)
- Create: `app:clinics/PendingRequestsScreen.kt` (registro, entrega y respuesta; lista de entregas para
  investigación con alta)
- Create: `app:ui/DueChip.kt` (fecha límite: «vence en 5 h», «vencida hace 2 días»). Lo usan copias, derechos y,
  después, F8 o F10. Añade su línea en *Patterns* de `DESIGN.md`.
- Modify: `app:patients/MainScreen.kt` (aviso arriba cuando hay vencidas, con el patrón de `IncidentNotice` /
  `permitNeedsRenewal`; abre la pantalla)
- Test: `ctest:PendingRequestsTest.kt`, `stest:CopyRequestRoutesTest.kt` (añadir)

**Interfaces:**
- Produces:

```kotlin
enum class PendingKind { COPY, RIGHTS }
@Serializable data class PendingRequest(val kind: PendingKind, val id: Long, val document: String, val label: String /* displayLabel, R-08 */, val requestedAt: Long, val dueAt: Long)
fun List<PendingRequest>.ordered(now: Long): List<PendingRequest>   // overdue first, then by dueAt
@Composable fun DueChip(dueAt: Long, now: Long, modifier: Modifier = Modifier)
```

- [ ] **Step 1: Write the failing tests**
  - `pendingListsOverdueFirst`.
  - En el servidor, `pendingRequestsAreAdminOnlyAndNameCatastrophicByDocument`: un no admin recibe 404. El
    `label` de un paciente catastrófico es su documento.
- [ ] **Step 2: Run them to verify they fail**, **Step 3: implement the route and `ordered`**, **Step 4: run them
  to verify they pass.**
- [ ] **Step 5: Design with impeccable** (superficie nueva)
  - Ejecuta `impeccable context --target .../PendingRequestsScreen.kt` y después
    `impeccable shape legal-pending-requests`. Define:
    - pestañas «Copias», «Derechos» y «Entregas»;
    - el orden por urgencia;
    - el uso de `error` solo para las vencidas;
    - los estados vacíos («Nada pendiente»), con `EmptyState`.
  - Guarda el resultado en `docs/superpowers/designs/F11-pending-requests.md`, apruébalo y lee `craft-floor.md`.
- [ ] **Step 6: Implement `DueChip`** (con `@Preview` y KDoc según CLAUDE.md) **and the screen.** Después ejecuta
  `impeccable critique`, `audit`, `clarify` (textos de vencimiento) y `polish`, y haz capturas en claro y oscuro,
  de escritorio y de teléfono.
- [ ] **Step 7: Run the global check and commit** — `git commit -m "Administrator sees pending copy and rights requests by deadline (F11, AM 5216 art. 30, LOPDP art. 13)"`

---

## Al cerrar la fase

- [ ] `docs/operacion/` no cambia. Si el usuario lo pide, añade a `contingencia.md` cómo registrar una solicitud
  en papel cuando el sistema está caído (R-26).
- [ ] Fuera de esta fase, y anótalo en el resumen: las **estadísticas anuales del RAS (INEC)**
  (`operacion-clinica §3` ✅) van con F7/F10.
- [ ] Marca F11 como hecha en [00-indice](2026-12-09-00-indice.md).
