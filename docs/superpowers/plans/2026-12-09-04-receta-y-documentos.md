# F3 · Receta completa y documentos: plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** que el PDF de la receta lleve todo lo que piden la LOS y el AM 0031-2020, que solo emita quien tiene el
perfil profesional completo, y que el representante legal pueda identificarse con pasaporte o carné de refugiado.

**Architecture:** los campos nuevos son opcionales en los modelos de `core` (`PrescriptionItem`, `Prescription`,
`PatientSummary`), así que las recetas, pacientes y copias de sync anteriores se siguen leyendo. La validación
compartida exige los campos nuevos solo en lo que se crea ahora. El PDF se arma en
`PrescriptionService.pdf` con los ayudantes de `PdfWriter` que ya existen, más uno para la línea de recorte.

**Tech Stack:** Kotlin Multiplatform (`core`), Ktor + Exposed + PDFBox (`server`), Compose Multiplatform (`app/shared`).

**Spec:** [00-indice](2026-12-09-00-indice.md) (fila F3) · `docs/legal/requisitos-producto.md` R-02, R-06, R-42, R-43,
R-44 · `docs/legal/recetas-y-certificados.md` §1.2 y §2.

> ⚠️ **Avisa al usuario antes de empezar:** el bloque de la receta general (AM 00031-2020, §1.2) está marcado ⚠️:
> se leyó en una reproducción, no en el PDF oficial, y la reforma de 2022 no se revisó. Se aplica como criterio
> prudente. La regla «DCI primero» y «solo prescriben medicina, odontología y obstetricia» sí están verificadas (✅).

## Global Constraints

- Todas las del [índice](2026-12-09-00-indice.md#global-constraints-valen-en-todas-las-fases), en especial R-12
  (la receta no se edita: anular o reemitir es una fila nueva), R-21 (solo la cadena sanitaria lee e imprime)
  y R-22 (imprimir es una línea PRINT).
- Los campos nuevos son **opcionales con valor por defecto** en los `@Serializable`: una receta guardada antes
  (JSON en `Prescriptions.items`) y una copia de sync deben decodificarse sin error.
- `numberToSpanishWords` solo cubre 0–999: la cantidad válida es **1..999**.
- Los ayudantes de test del servidor salen de `TestClients.kt` (F0): `signUp`, `postJson`, `putJson`.
- Textos nuevos en `values/strings.xml` y `values-en/strings.xml`.

## Review Focus

1. **Recetas anteriores a F3** (sin `quantityAmount`, sin indicaciones): se listan, se imprimen con su cantidad de
   texto libre y llegan por sync sin un 400. Lo fija `legacyPrescriptionPrintsItsFreeQuantity` (Task 2) y
   `syncedPrescriptionWithoutAmountIsAccepted` (Task 1).
2. **Paciente sin alergias registradas:** el PDF dice «Alergias: no registradas», nunca deja el campo vacío ni lo
   omite (el AM lo pide). Lo fija `prescriptionPdfSaysWhenNoAllergiesAreRecorded` (Task 2).
3. **Edad justo en 5 años:** quien cumple 5 hoy sale como «5 años». Quien tiene 4 años y 11 meses, en años y meses.
   Lo fija `ageTextShowsMonthsOnlyUnderFive` (Task 2).
4. **Anular con el perfil incompleto:** el administrador o el autor anulan aunque su perfil esté incompleto,
   porque anular no emite nada. Lo fija `voidingIsAllowedWithAnIncompleteProfile` (Task 4).
5. **Cantidad fuera de rango** (0, 1000) o una unidad en blanco: error de validación, nunca la excepción de
   `numberToSpanishWords`. Lo fija `quantityAmountMustBeOneTo999` (Task 1).

---

### Task 1: Modelo de receta con cantidad numérica, antimicrobiano e indicaciones

**Files:**
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/consultations/Prescription.kt`
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/consultations/PrescriptionRoutes.kt` (POST: `allowLegacy`)
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/PrescriptionTest.kt` (crea el archivo si no existe)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/PrescriptionRoutesTest.kt`

**Interfaces:**
- Produces:
  - `PrescriptionItem` gana `val quantityAmount: Int? = null` (unidades que se entregan) y
    `val antimicrobial: Boolean = false`. `quantity: String` se queda como **unidad o presentación**
    («cápsulas», «frasco de 120 ml»). En las filas antiguas es el texto libre completo («21 cápsulas»).
  - `Prescription` gana `val warningSigns: String? = null` y `val recommendations: String? = null`.
    `cleaned()` las recorta y deja en null las que están en blanco.
  - `PrescriptionError.QUANTITY_AMOUNT_INVALID`.
  - `fun Prescription.validate(patientDocumentType: DocumentType? = null, allowLegacy: Boolean = false): Set<PrescriptionError>`:
    si es EMITIDA y no `allowLegacy`, cada ítem necesita `quantityAmount in 1..999`.
  - `const val ANTIMICROBIAL_VALID_DAYS = 3`
  - `fun PrescriptionItem.quantityText(): String`: `"21 (veintiuno) cápsulas"` cuando hay `quantityAmount`;
    si no, `quantity` tal cual.
  - `const val MAX_PRESCRIPTION_NOTE = 1000` (largo máximo de `warningSigns` y `recommendations`) y
    `PrescriptionError.NOTE_TOO_LONG`.

- [ ] **Step 1: Write the failing tests** (core)

```kotlin
@Test fun quantityAmountMustBeOneTo999() {
    fun with(n: Int?) = Prescription(1, listOf(item.copy(quantityAmount = n))).validate()
    assertContains(with(null), PrescriptionError.QUANTITY_AMOUNT_INVALID)
    assertContains(with(0), PrescriptionError.QUANTITY_AMOUNT_INVALID)
    assertContains(with(1000), PrescriptionError.QUANTITY_AMOUNT_INVALID)
    assertTrue(with(21).isEmpty())
    assertTrue(Prescription(1, listOf(item.copy(quantityAmount = null))).validate(allowLegacy = true).isEmpty())
}
@Test fun quantityTextSpellsTheAmount() {
    assertEquals("21 (veintiuno) cápsulas", item.copy(quantity = "cápsulas", quantityAmount = 21).quantityText())
    assertEquals("21 cápsulas", item.copy(quantity = "21 cápsulas", quantityAmount = null).quantityText())
}
@Test fun notesAreTrimmedAndCapped() {
    assertNull(Prescription(1, listOf(item), warningSigns = "  ").cleaned().warningSigns)
    assertContains(Prescription(1, listOf(item.copy(quantityAmount = 1)), recommendations = "x".repeat(1001)).validate(), PrescriptionError.NOTE_TOO_LONG)
}
@Test fun prescriptionsStoredBeforeF3StillDecode() {
    val old = """[{"genericName":"Amoxicilina","concentration":"500 mg","form":"cápsula","route":"oral","quantity":"21 cápsulas","dose":"1","frequency":"c/8h","durationDays":7}]"""
    assertEquals(null, Json.decodeFromString<List<PrescriptionItem>>(old).single().quantityAmount)
}
```

(`item` = el `PrescriptionItem` de ejemplo del test, con `quantityAmount = 21`.)

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew :core:jvmTest --tests "com.luminesway.infinityclinic.PrescriptionTest"`
Expected: FAIL: no compila (`quantityAmount`, `quantityText`, `QUANTITY_AMOUNT_INVALID` no existen).

- [ ] **Step 3: Implement the fields, the validation and `quantityText()` in `Prescription.kt`**

`quantityText()` usa `numberToSpanishWords`. KDoc con R-43 y la marca ⚠️ del AM 0031-2020. Actualiza el KDoc de la
cabecera del archivo, que hoy dice «quantities in words … is left out».

- [ ] **Step 4: Write the failing server test**

```kotlin
@Test fun syncedPrescriptionWithoutAmountIsAccepted() = testApplication {
    // A desktop sync of the account's own prescription issued before F3 (X-Sync-Created-At) keeps its free quantity.
    ...
    val res = doc.post(url) { header(SYNC_CREATED_AT_HEADER, "$past"); contentType(ContentType.Application.Json)
        setBody(Prescription(consultationId, listOf(item.copy(quantityAmount = null)), authorEmail = "doc@clinica.com")) }
    assertEquals(HttpStatusCode.Created, res.status)
    assertEquals(HttpStatusCode.BadRequest, doc.postJson(url, Prescription(consultationId, listOf(item.copy(quantityAmount = null)))).status)
}
```

- [ ] **Step 5: In the POST of `prescriptionRoutes`, pass `allowLegacy = syncedAt != null` to `validate`**

- [ ] **Step 6: Run the tests to verify they pass**

Run: `./gradlew :core:jvmTest :server:test --tests "*Prescription*"`
Expected: PASS. Corrige los ítems de ejemplo de los tests que ya existían, añadiendo `quantityAmount`, hasta que
todo `:server:test` pase.

- [ ] **Step 7: Commit**

```bash
git add core/ server/
git commit -m "Prescriptions carry a numeric quantity, antimicrobial flag and patient indications (F3, R-43)"
```

---

### Task 2: El PDF de la receta completo

**Files:**
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/consultations/PrescriptionRoutes.kt:131-176` (`pdf`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/pdf/ConfidentialPdf.kt` (`PdfWriter.cutLine()`)
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/Patient.kt` (`ageText`)
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/PatientAgeTest.kt`
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/PrescriptionRoutesTest.kt`

**Interfaces:**
- Consumes: Task 1 (`quantityText()`, `antimicrobial`, `warningSigns`, `recommendations`, `ANTIMICROBIAL_VALID_DAYS`).
- Produces:
  - `fun ageText(birth: LocalDate, on: LocalDate): String` en `Patient.kt`: «3 años 4 meses» (o «1 año 1 mes»,
    «0 años 7 meses») si `completedYears < 5`; si no, «34 años».
  - `fun PdfWriter.cutLine()`: una línea de guiones con «Recortar por aquí» centrado, sin salto de página.

Contenido que tiene que tener el PDF, en este orden:

| Bloque | Qué se añade | Fuente del dato |
|---|---|---|
| Cabecera | `Ciudad: <ciudad>` y la fecha en dd/mm/aaaa | `Branches.city` de la sucursal del paciente; sin ciudad, `—` |
| Paciente | `Edad` con `ageText` · `Alergias` (o «no registradas») · `Diagnóstico` CIE-10 **en toda receta** | `patient.allergies` (ya viene en `toPatient`) · `ConsultationDiagnoses` de `p.consultationId` |
| Cada medicamento | `Cantidad: item.quantityText()` · si `antimicrobial`: «Antimicrobiano: válida por 3 días, hasta dd/mm/aaaa» | Task 1 |
| Indicaciones (desprendible) | `cutLine()`, heading «Indicaciones para el paciente», por ítem DCI primero + «dosis, frecuencia, vía, duración», «Signos de alarma», «Recomendaciones», y del profesional: nombre, registro ACESS y teléfono | `p.warningSigns`, `p.recommendations`, `issuer` |

La frase de la receta controlada («Registro de la prescripción. No sustituye al formato oficial…») sigue igual.

- [ ] **Step 1: Write the failing core test**

```kotlin
@Test fun ageTextShowsMonthsOnlyUnderFive() {
    val today = LocalDate(2026, 12, 9)
    assertEquals("5 años", ageText(LocalDate(2021, 12, 9), today))
    assertEquals("4 años 11 meses", ageText(LocalDate(2022, 1, 10), today))
    assertEquals("0 años 7 meses", ageText(LocalDate(2026, 5, 1), today))
    assertEquals("1 año 1 mes", ageText(LocalDate(2025, 11, 9), today))
    assertEquals("34 años", ageText(LocalDate(1992, 6, 1), today))
}
```

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :core:jvmTest --tests "com.luminesway.infinityclinic.PatientAgeTest"`
Expected: FAIL: `ageText` no existe.

- [ ] **Step 3: Implement `ageText` in `Patient.kt`** (months = completed months since the last birthday, using `completedYears`)

- [ ] **Step 4: Write the failing server tests** (extrae el texto con `PDFTextStripper`, como ya hace `issueVoidPrintAndExport`)

```kotlin
@Test fun prescriptionPdfHasEverythingTheAgreementAsks() = testApplication {
    // branch with city "Quito"; patient born 2 years 3 months ago with allergies "Penicilina";
    // non-controlled prescription on a consultation with J06.9; item antimicrobial, quantityAmount 21, quantity "cápsulas";
    // warningSigns "Fiebre de más de 3 días", recommendations "Abundantes líquidos"
    val text = pdfText(doc.get("$url/$id/pdf"))
    assertContains(text, "Ciudad: Quito")
    assertContains(text, "2 años 3 meses")
    assertContains(text, "Alergias: Penicilina")
    assertContains(text, "J06.9")
    assertContains(text, "21 (veintiuno) cápsulas")
    assertContains(text, "válida por 3 días")
    assertContains(text, "Recortar por aquí")
    assertContains(text, "Signos de alarma: Fiebre de más de 3 días")
    assertContains(text, "Recomendaciones: Abundantes líquidos")
    assertTrue(text.indexOf("Indicaciones para el paciente") < text.lastIndexOf("Registro ACESS"))
}
@Test fun prescriptionPdfSaysWhenNoAllergiesAreRecorded() = testApplication { ...; assertContains(pdfText(...), "Alergias: no registradas") }
@Test fun legacyPrescriptionPrintsItsFreeQuantity() = testApplication {
    // inserted through a sync copy with quantityAmount = null and quantity "21 cápsulas"
    assertContains(pdfText(...), "Cantidad: 21 cápsulas")
}
```

`pdfText(response)` es un ayudante privado del test: `Loader.loadPDF(response.readRawBytes()).use { PDFTextStripper().getText(it) }`.

- [ ] **Step 5: Run them to verify they fail**

Run: `./gradlew :server:test --tests "com.luminesway.infinityclinic.PrescriptionRoutesTest"`
Expected: FAIL en las aserciones de «Ciudad», «Alergias», «Recortar por aquí».

- [ ] **Step 6: Implement `cutLine()` and the new blocks in `PrescriptionService.pdf`**

El diagnóstico sale del mismo `ConsultationDiagnoses` que ya usa la receta controlada: saca ese `forEach` del
`if (p.controlled)`. La fecha de validez del antimicrobiano es `date(p.issuedAt + 3 días, time = false)`, en la
zona de la sucursal (`branchZone(row)`).

- [ ] **Step 7: Run the tests to verify they pass**

Run: `./gradlew :core:jvmTest :server:test`
Expected: PASS.

- [ ] **Step 8: Commit**

```bash
git commit -am "Prescription PDF: city, age in months under 5, allergies, CIE-10, quantity in words, tear-off indications (F3, R-43)"
```

---

### Task 3: Formulario de receta con los campos nuevos (UI, impeccable)

**Files:**
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/consultations/PrescriptionSection.kt`
  (`ItemDraft`, `PrescriptionDraft`, `PrescriptionDialog`, `PrescriptionCard`, `PrescriptionError.message`)
- Modify: `app/shared/src/commonMain/composeResources/values/strings.xml`, `values-en/strings.xml`
- Test: `app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/PrescriptionDraftTest.kt`

**Interfaces:**
- Consumes: Task 1.
- Produces: `ItemDraft` gana `amount: String = ""` y `antimicrobial: Boolean = false`. `PrescriptionDraft` gana
  `warningSigns: String = ""` y `recommendations: String = ""`. `toPrescription()` pasa `amount.toIntOrNull()`.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun draftCarriesTheNewFields() {
    val p = PrescriptionDraft(items = listOf(ItemDraft(generic = "Amoxicilina", amount = "21", quantity = "cápsulas", antimicrobial = true, days = "7")),
        warningSigns = "Fiebre", recommendations = "").toPrescription()
    assertEquals(21, p.items.single().quantityAmount)
    assertTrue(p.items.single().antimicrobial)
    assertEquals("Fiebre", p.cleaned().warningSigns)
    assertNull(p.cleaned().recommendations)
}
```

Si `PrescriptionDraft` e `ItemDraft` son `private`, pásalos a `internal` para el test.

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :app:shared:jvmTest --tests "*PrescriptionDraftTest*"`
Expected: FAIL: no compila.

- [ ] **Step 3: Impeccable: contexto.** Ejecuta
  `C:/Users/jonas/.claude/skills/impeccable/scripts/impeccable context --target app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/consultations/PrescriptionSection.kt`.
  Es una superficie existente en modo Operate: se extiende el diálogo actual, sin rediseñarlo.
- [ ] **Step 4: Lee `C:/Users/jonas/.claude/skills/impeccable/reference/craft-floor.md`.**
- [ ] **Step 5: Implement the draft fields and the dialog.** Por ítem: «Cantidad» numérica
  (`KeyboardType.Number`) junto a «Unidad» (el `quantity` de antes, con la etiqueta nueva `prescription_unit`) y la
  casilla «Antimicrobiano (válida 3 días)». Una vez por receta, debajo de los ítems: «Signos de alarma» y
  «Recomendaciones» (multilínea, opcionales). Muestra el error `QUANTITY_AMOUNT_INVALID` en el campo de cantidad.
  `PrescriptionCard` muestra `quantityText()`. Reutiliza el `Field` que ya usa el diálogo.
- [ ] **Step 6: Run the test to verify it passes**

Run: `./gradlew :app:shared:jvmTest --tests "*PrescriptionDraftTest*"`
Expected: PASS.

- [ ] **Step 7: Impeccable: revisión.** `impeccable critique` y `impeccable audit` (referencia
  `audit.native.md`) sobre `PrescriptionSection.kt`, corrige lo que salga, `impeccable clarify` para los textos de
  error nuevos y `impeccable polish`.
- [ ] **Step 8: Verificar mirando.** Abre la app de escritorio con `APPDATA` de prueba
  (`$env:APPDATA="$env:TEMP\ic-f3"; ./gradlew :app:desktopApp:run`). Emite una receta con antimicrobiano y haz
  capturas del diálogo en claro y oscuro, a 1280×800 y a ancho de teléfono.
- [ ] **Step 9: Run the global verification command (índice). Expected: BUILD SUCCESSFUL.**
- [ ] **Step 10: Commit**

```bash
git commit -am "Prescription form asks the quantity as a number, antimicrobial flag and indications (F3, R-43)"
```

---

### Task 4: Solo emite quien tiene el perfil profesional completo (R-42)

**Files:**
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/consultations/Issuer.kt`
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/consultations/PrescriptionRoutes.kt` (POST)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/consultations/RestCertificateRoutes.kt` (POST)
- Modify: `server/src/test/kotlin/com/luminesway/infinityclinic/TestClients.kt` (`completeProfile`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/consultations/ConsultationsScreen.kt`,
  `patients/MainScreen.kt` (le pasa el perfil)
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/IssuerTest.kt`
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/PrescriptionRoutesTest.kt`, `RestCertificateTest.kt`

**Interfaces:**
- Produces:
  - `enum class IssuerGap { NAME, CEDULA, ACESS_REGISTRATION, PROFESSION }`
  - `fun Issuer.gaps(): Set<IssuerGap>`: vacío = puede emitir. Una cédula que no pasa `isValidCedula` cuenta como gap.
  - `fun Profile.issuerGaps(): Set<IssuerGap>`: lo mismo desde el perfil, para la app.
  - Respuesta del servidor: `400` con cuerpo `["PROFILE_INCOMPLETE"]` al **emitir** (EMITIDA no sincronizada, o
    certificado nuevo). Anular (`ANULADA`) y las copias de sync (`syncedAt != null`, con su `Issuer` copiado) no
    se comprueban.
  - `suspend fun HttpClient.completeProfile(profession: Profession = Profession.MEDICINE)` en `TestClients.kt`.

- [ ] **Step 1: Write the failing tests**

```kotlin
// IssuerTest
@Test fun gapsListWhatIsMissing() {
    assertEquals(setOf(IssuerGap.CEDULA, IssuerGap.ACESS_REGISTRATION), Issuer("Ana", "MEDICINE", null, null, " ", null).gaps())
    assertEquals(setOf(IssuerGap.CEDULA), Issuer("Ana", "MEDICINE", null, "0102030401", "1005-2019-1", null).gaps()) // bad check digit
    assertTrue(Issuer("Ana", "MEDICINE", null, "0102030400", "1005-2019-1", null).gaps().isEmpty())
}
// PrescriptionRoutesTest
@Test fun issuingNeedsACompleteProfile() = testApplication {
    // signUp without completeProfile → POST EMITIDA: 400 ["PROFILE_INCOMPLETE"]; after completeProfile(): 201
}
@Test fun voidingIsAllowedWithAnIncompleteProfile() = testApplication {
    // doc issues with a complete profile; the clinic admin (profile empty) voids it: 201
}
// RestCertificateTest
@Test fun certificateNeedsACompleteProfile() = testApplication { /* 400 ["PROFILE_INCOMPLETE"], then 201 */ }
```

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew :core:jvmTest :server:test --tests "*Issuer*" --tests "*Prescription*" --tests "*RestCertificate*"`
Expected: FAIL.

- [ ] **Step 3: Implement `gaps()`/`issuerGaps()` in core and the server check.** El chequeo va en `create` de
  cada servicio, como un `Outcome.ProfileIncomplete` nuevo, con `issuerOf(by)` dentro de la transacción. La ruta
  lo traduce a `400 ["PROFILE_INCOMPLETE"]`. Añade `completeProfile()` a `TestClients.kt` y llámalo en los tests
  existentes que emiten recetas o certificados (`ExportTest`, `HistoryPdfTest`, `ConsentTest` si aplica), hasta
  que `:server:test` pase.
- [ ] **Step 4: Run the server tests. Expected: PASS.**
- [ ] **Step 5: Impeccable: contexto** con `--target .../consultations/ConsultationsScreen.kt`, y lee `craft-floor.md`.
- [ ] **Step 6: App.** `MainScreen` ya tiene `profile`. Pasa `issuerGaps = profile?.issuerGaps() ?: IssuerGap.entries.toSet()`
  a `ConsultationsScreen`. Si no está vacío y el usuario puede prescribir, los botones «Emitir receta» y
  «Certificado» quedan deshabilitados y sobre la lista aparece un aviso en línea: «Completa tu perfil profesional
  para emitir recetas y certificados: falta <lista>», con un botón «Ir al perfil» que navega a
  `Destination.PROFILE`. Antes de crear un banner nuevo, busca en `ui/` (`Hints`, `EmptyState`).
- [ ] **Step 7: Impeccable: revisión.** `critique`, `audit` y `clarify` (texto del aviso), `polish`. Haz capturas
  con un perfil incompleto y con uno completo.
- [ ] **Step 8: Run the global verification command. Expected: BUILD SUCCESSFUL.**
- [ ] **Step 9: Commit**

```bash
git commit -am "Issuing prescriptions and certificates needs a complete professional profile (F3, R-42)"
```

---

### Task 5: Qué cuenta como especialista para el reposo de 7 días (R-44). **Decisión del usuario.**

Hoy `maxRestDays` da 7 días a cualquiera que escriba algo en «especialidad» (`RestCertificate.kt:72`). Después de
la Task 4 todo emisor tiene registro ACESS, así que exigir el registro ya no distingue a nadie.

**Pregunta al usuario (D-F3-1)** con estas opciones:

| Opción | Qué hace | Coste |
|---|---|---|
| **A (por defecto)** | Se queda autodeclarada. El PDF del certificado imprime «Especialidad (declarada por el profesional)» y hay un `ponytail:` en `maxRestDays` | 1 línea en `RestCertificateRoutes.kt` + test |
| B | El administrador confirma la especialidad de cada miembro (`Members.specialistConfirmed`). Solo esa marca da los 7 días | Columna, ruta PUT de miembro, sync de equipo, UI de equipo |

**Files (opción A):**
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/consultations/RestCertificate.kt:72` (KDoc + `ponytail:`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/consultations/RestCertificateRoutes.kt` (etiqueta del PDF)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/RestCertificateTest.kt`

- [ ] **Step 1: Write the failing test** `certificatePdfSaysTheSpecialtyIsSelfDeclared`:
  `assertContains(pdfText, "Especialidad (declarada por el profesional): Pediatría")`
- [ ] **Step 2: Run it.** `./gradlew :server:test --tests "*RestCertificateTest*"`. Expected: FAIL.
- [ ] **Step 3: Implement.** Al llamar a `issuerSection` desde el certificado, cambia la etiqueta (añade un
  parámetro `specialtyLabel: String = "Especialidad"` a `issuerSection`). Pon el `ponytail:` en `maxRestDays`:
  «specialty is self-declared; add an admin-confirmed flag on Members if the IESS rejects certificates».
- [ ] **Step 4: Run it. Expected: PASS.**
- [ ] **Step 5: Commit** `"Rest certificates print the specialty as self-declared (F3, R-44)"`

Si el usuario elige B: es una tarea propia con este mismo formato. Añade la columna
`members.specialist_confirmed BOOLEAN NOT NULL DEFAULT 0` y `Member.specialistConfirmed: Boolean = false`.
`maxRestDays(staffType, specialistConfirmed: Boolean, typology, hospitalized)` reemplaza el parámetro `specialty`,
y el test es `onlyAConfirmedSpecialistGetsSevenDays`. La casilla va en `TeamUi.kt`, con el protocolo impeccable.

---

### Task 6: Representante con pasaporte o carné de refugiado (R-06, R-02)

**Files:**
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/Patient.kt` (campo + `validateNewPatient`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Database.kt` (`Patients.representativeDocumentType`, `Consents.representativeDocumentType`, `addMissing`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/patients/PatientRoutes.kt` (`toPatient`, escritura)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/consultations/ConsentRoutes.kt` (copia y etiqueta del PDF con `documentLabel`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/sync/SyncEngine.kt` (`PATIENT_FIELDS`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/NewPatientDialog.kt`
- Test: `app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/NewPatientTest.kt`, `server/src/test/kotlin/com/luminesway/infinityclinic/PatientTest.kt`

**Interfaces:**
- Produces:
  - `PatientSummary.representativeDocumentType: DocumentType? = null`. Con null se mantiene la regla de hoy
    (cédula), para no cambiar los registros anteriores.
  - Nuevo parámetro `representativeDocumentType: DocumentType? = null` en `validateNewPatient`, que `validate` pasa.
    Reglas: `CEDULA`/null → `isValidCedula` · `PASAPORTE`/`REFUGIADO` → no vacío, ≤ 32 caracteres ·
    `SIN_DOCUMENTO` → `REPRESENTATIVE_DOCUMENT_INVALID` (quien firma por otro debe identificarse).
  - Columnas `patients.representative_document_type VARCHAR(16) NULL` y `consents.representative_document_type VARCHAR(16) NULL`.

- [ ] **Step 1: Write the failing tests**

```kotlin
// NewPatientTest
@Test fun representativeMayUseAPassport() {
    fun errors(type: DocumentType?, doc: String) = minor.copy(representativeDocumentType = type, representativeDocument = doc).validate(emptySet(), today)
    assertTrue(errors(DocumentType.PASAPORTE, "AB123456").isEmpty())
    assertContains(errors(null, "AB123456"), PatientError.REPRESENTATIVE_DOCUMENT_INVALID)
    assertContains(errors(DocumentType.SIN_DOCUMENTO, "12345678901234567"), PatientError.REPRESENTATIVE_DOCUMENT_INVALID)
}
// PatientTest
@Test fun representativeDocumentTypeIsStoredAndVersioned() = testApplication { /* POST minor with PASAPORTE → GET returns it */ }
```

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew :app:shared:jvmTest --tests "*NewPatientTest*" :server:test --tests "*PatientTest*"`
Expected: FAIL.

- [ ] **Step 3: Implement core, DB, routes, consent copy and `PATIENT_FIELDS`.**
- [ ] **Step 4: Run the tests. Expected: PASS.**
- [ ] **Step 5: Impeccable: contexto** con `--target .../patients/NewPatientDialog.kt`, y lee `craft-floor.md`.
- [ ] **Step 6: UI.** Pon un selector de tipo junto al documento del representante. Reutiliza el mismo selector de
  `DocumentType` que ya usa el documento del paciente en ese diálogo (si no es un componente, este es el 2.º uso:
  no se extrae todavía), sin la opción «sin documento». El error dice qué falta según el tipo.
- [ ] **Step 7: Impeccable: revisión.** `critique`, `audit`, `clarify`, `polish`. Haz capturas del formulario de
  un menor.
- [ ] **Step 8: Run the global verification command. Expected: BUILD SUCCESSFUL.**
- [ ] **Step 9: Commit** `"A minor's representative may identify with a passport or refugee card (F3, R-06, R-02)"`

---

### Task 7: Estructura del código temporal de 17 dígitos (R-02). ⛔ BLOQUEADA

**Bloqueo:** falta el texto del AM 4934, que define la estructura del código. Sin él, cualquier regla sería
inventada. Deja la tarea en la tabla de la fase como ⬜ con «Bloqueo: texto del AM 4934».

Cuando haya texto:

**Files:** `core/.../patients/Patient.kt` (`isTemporaryCode`, quita su `ponytail:`), `core/src/commonTest/.../NewPatientTest.kt`

- [ ] **Step 1:** Copia en el KDoc de `isTemporaryCode` la regla literal del acuerdo y su artículo.
- [ ] **Step 2: Write the failing test** `temporaryCodeFollowsTheAgreementStructure`, con un código válido y uno
  inválido por cada parte que defina el acuerdo (por ejemplo, el código de provincia, la fecha de nacimiento o el
  dígito verificador, según el texto).
- [ ] **Step 3:** `./gradlew :core:jvmTest`. Expected: FAIL. Implementa sin cambiar la firma
  `fun isTemporaryCode(document: String): Boolean` y vuelve a correrlo. Expected: PASS.
- [ ] **Step 4:** Los pacientes ya guardados con un código que no cumpla no se tocan. Solo se valida al crear o
  editar, como hoy.
- [ ] **Step 5: Commit** `"Temporary 17-digit codes follow AM 4934 (F3, R-02)"`

---

## Cierre de la fase

- [ ] Run the global verification command (índice). Expected: BUILD SUCCESSFUL.
- [ ] Revisa con el usuario un PDF de receta real, abriéndolo, y recuérdale el ⚠️ del AM 0031-2020.
- [ ] Marca F3 como hecha en el índice (columna «Qué deja hecho»).
