# F5 · Dirección INEC y datos sociodemográficos Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** La dirección del paciente pasa a tener provincia, cantón y parroquia (códigos DPA del INEC) más el detalle libre (R-04). Se añaden, como opcionales, la autoidentificación étnica, el estado civil, la instrucción, la ocupación y el seguro del formulario 001 (R-05).

**Architecture:** Un catálogo DPA en `core` (`places/Dpa.kt`) lee un texto `código;nombre` igual que `Cie10Data.kt`, para que lo usen todas las plataformas sin cargar recursos. El paciente gana columnas en `patients`: es identificación y no dato clínico (R-14), y se queda en `withoutClinical`. El campo `address` existente **se conserva** como detalle (calle, número, barrio). No se renombra a `addressDetail` porque su nombre JSON aparece en `PatientVersions`, en la base de sync y en `CONTACT_FIELDS` (R-32): renombrarlo rompería las tres. Un paciente antiguo queda con `province == null`, y eso basta para saber que tiene la dirección por completar, sin bandera nueva.

**Tech Stack:** Kotlin Multiplatform (`core` commonMain), Exposed + SQLite, Compose Multiplatform, kotlinx.serialization.

**Spec:** [00-indice.md](2026-12-09-00-indice.md) (fase F5) · R-04 (P1, ⚠️) y R-05 (P1, ⚠️) en `docs/legal/requisitos-producto.md` · tabla «Datos demográficos (formulario 001)» de `docs/legal/historia-clinica.md` (⚠️: el instructivo oficial del MSP da 404) · `docs/legal/proteccion-datos.md` (datos sensibles, LOPDP art. 4).

> **Aviso para el usuario (obligatorio, regla 3 de la base legal):** R-04 y R-05 vienen de fuentes ⚠️. Las listas de
> valores de esta fase (etnia, instrucción) **no están verificadas** contra el formulario 001 oficial. Se aplican
> como criterio prudente. Confirma las listas antes de la tarea 3.

## Global Constraints

- Todas las del [índice](2026-12-09-00-indice.md#global-constraints-valen-en-todas-las-fases), incluido el protocolo de impeccable para UI.
- **No se inventan códigos DPA.** El catálogo de producción sale solo del *Clasificador Geográfico Estadístico (DPA)* oficial del INEC (tarea 6, bloqueada hasta tener el archivo). Hasta entonces `DPA_CSV` está vacío y la app pide solo la provincia. Los tests usan datos de prueba marcados como tales.
- Formato DPA: provincia de 2 dígitos, cantón de 4 (empieza por los 2 de su provincia) y parroquia de 6 (empieza por los 4 de su cantón).
- Se reutiliza `Province` (`core/.../clinics/Clinic.kt`). El código INEC de cada provincia **no** se escribe en el enum: sale de las líneas de 2 dígitos del archivo oficial, emparejadas por nombre sin tildes (`foldForSearch`).
- **Todo lo nuevo es opcional.** Ningún paciente antiguo deja de validar. No hay campo obligatorio nuevo (R-05 dice «opcionales»).
- **Ubicación (R-14) y acceso (R-21):** son datos de admisión (formulario 001), así que son identificación. Van en `patients`, los ve y los registra la recepción, y **no** van en `PatientClinical`.
- **Sensibles (LOPDP art. 4):** la etnia es un dato sensible. Lleva su KDoc con `// LOPDP art. 4: sensitive`, no sale en listas, búsquedas ni PDF de receta o certificado, y solo aparece en la ficha, en el PDF de historia y en la exportación (R-41, portabilidad).
- Decisión abierta (pregúntala, no la implementes por tu cuenta): ¿una solicitud de eliminación (R-32) borra también los datos R-05 opcionales? Por defecto, **no**: `CONTACT_FIELDS` no cambia.
- Columnas nuevas con la migración versionada de F2 si ya existe; si no, con `addMissing("patients", …)`.
- Fuera de alcance (YAGNI, no están en R-05): lugar de nacimiento, nacionalidad, identidad de género, orientación sexual, barrio como campo propio (va en el detalle) y empresa.

## Review Focus

1. **Paciente antiguo con dirección en texto libre**: se sigue viendo, se edita sin que se exija provincia, y el formulario conserva el texto como detalle. Test: `PatientAddressTest.oldPatientKeepsFreeTextAndStillValidates` (tarea 2).
2. **Cantón de otra provincia o parroquia de otro cantón** (sync manipulada o error de la app) → el servidor responde 400 `ADDRESS_PLACE_INVALID`. Test: `PatientAddressTest.placeMustNestInsideItsParent` (tarea 2) y `PatientSocialRoutesTest.serverRejectsAMismatchedPlace` (tarea 4).
3. **Versión antigua del historial (JSON sin los campos nuevos)**: se sigue leyendo. Test: `PatientSocialRoutesTest.oldVersionsStillRead` (tarea 4).
4. **Recepción (sin acceso clínico) registra la etnia**: está permitido, porque es identificación, y `withoutClinical()` conserva los campos. Test: `PatientSocialRoutesTest.receptionRecordsAdmissionData` (tarea 4).
5. **Catálogo vacío (antes de tener el archivo INEC)**: el formulario pide solo la provincia y un cantón cualquiera se rechaza. Test: `DpaTest.emptyCatalogHasNoCantons` (tarea 1).

---

### Task 1: Catálogo DPA en `core`

**Files:**
- Create: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/places/Dpa.kt`
- Create: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/places/DpaData.kt` (`internal const val DPA_CSV = """"""`, vacío, con un comentario que remite a `LEEME.md`)
- Create: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/places/LEEME.md` (fuente, fecha, licencia y cómo cargarlo; mismo esquema que `cie10/LEEME.md`)
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/DpaTest.kt`

**Interfaces:**
- Produces:
  - `data class Canton(val code: String, val name: String, val province: Province)`
  - `data class Parish(val code: String, val name: String, val cantonCode: String)`
  - `class DpaCatalog(csv: String)`:
    - `val cantons: List<Canton>` y `val parishes: List<Parish>`, ambos ordenados por nombre.
    - `fun cantonsOf(province: Province): List<Canton>` y `fun parishesOf(cantonCode: String): List<Parish>`
    - `fun canton(code: String): Canton?` y `fun parish(code: String): Parish?`
    - `fun provinceCode(province: Province): String?`
  - `val Dpa: DpaCatalog by lazy { DpaCatalog(DPA_CSV) }`: el catálogo de la app.
  - El analizador ignora líneas vacías y las que empiezan por `#`. Una línea de 2 dígitos se empareja con un `Province` por nombre plegado (`foldForSearch`, de `Search.kt`). Si no encuentra una provincia, o un cantón o una parroquia apunta a un padre inexistente, lanza `IllegalArgumentException`: un archivo mal convertido tiene que fallar en el test, no en manos del usuario.

- [ ] **Step 1: Write the failing test**

```kotlin
/** Test fixture only: made-up places, NOT INEC data. */
private val FIXTURE = """
    # test data
    17;PICHINCHA
    1701;CANTÓN DE PRUEBA
    170150;PARROQUIA URBANA DE PRUEBA
    170151;PARROQUIA RURAL DE PRUEBA
    09;GUAYAS
    0901;OTRO CANTÓN DE PRUEBA
""".trimIndent()

class DpaTest {
    private val dpa = DpaCatalog(FIXTURE)

    @Test fun nestsCantonsAndParishes() {
        assertEquals("17", dpa.provinceCode(Province.PICHINCHA))
        assertEquals(listOf("1701"), dpa.cantonsOf(Province.PICHINCHA).map { it.code })
        assertEquals(Province.GUAYAS, dpa.canton("0901")?.province)
        assertEquals(2, dpa.parishesOf("1701").size)
        assertEquals("1701", dpa.parish("170151")?.cantonCode)
    }

    @Test fun aBrokenFileFailsLoudly() {
        assertFailsWith<IllegalArgumentException> { DpaCatalog("99;NO EXISTE") }
        assertFailsWith<IllegalArgumentException> { DpaCatalog("17;PICHINCHA\n180150;HUÉRFANA") }
    }

    @Test fun emptyCatalogHasNoCantons() {
        val empty = DpaCatalog("")
        assertTrue(empty.cantonsOf(Province.PICHINCHA).isEmpty())
        assertNull(empty.canton("1701"))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :core:jvmTest --tests "*DpaTest*"`
Expected: FAIL (`DpaCatalog` sin resolver).

- [ ] **Step 3: Implement `Dpa.kt` with the signatures above; `DpaData.kt` empty; `LEEME.md`**

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :core:jvmTest --tests "*DpaTest*"`
Expected: PASS (3 tests).

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "INEC DPA catalog reader, empty until the official file arrives (F5, R-04)"
```

---

### Task 2: Campos del paciente y validación compartida

**Files:**
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/Patient.kt`
- Create: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/Admission.kt` (enums R-05 y `fullAddress`)
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/PatientAddressTest.kt`

**Interfaces:**
- Consumes: Task 1 (`DpaCatalog`, `Dpa`).
- Produces:
  - Campos nuevos en `PatientSummary`, todos con valor por defecto `null` y añadidos **al final** del constructor:
    `province: Province?`, `cantonCode: String?`, `parishCode: String?`, `ethnicity: Ethnicity?`, `maritalStatus: MaritalStatus?`, `education: Education?`, `occupation: String?`, `insurance: Insurance?`
  - En `Admission.kt`:
    - `enum class MaritalStatus { SOLTERO, CASADO, DIVORCIADO, VIUDO, UNION_DE_HECHO }` (estados civiles del Código Civil).
    - `enum class Insurance { IESS, ISSFA, ISSPOL, PRIVADO, NINGUNO }`: copiado de `historia-clinica.md`, tabla del 001.
    - `enum class Education { NINGUNA, BASICA, BACHILLERATO, SUPERIOR, POSGRADO }` ⚠️: confírmalo con el usuario.
    - `enum class Ethnicity { INDIGENA, AFROECUATORIANO, NEGRO, MULATO, MONTUBIO, MESTIZO, BLANCO, OTRO }` ⚠️: son las categorías del censo INEC. Confírmalas con el usuario y anota en el KDoc `LOPDP art. 4: sensitive`.
    - `const val MAX_OCCUPATION = 80`
    - `fun PatientSummary.fullAddress(dpa: DpaCatalog = Dpa): String?`: «detalle, parroquia, cantón, provincia», omitiendo lo que falte, con los nombres del catálogo en formato título. Si no hay nada, devuelve `null`. La usan los PDF y la ficha, en vez de `address` a secas.
    - `val PatientSummary.addressIncomplete: Boolean get() = province == null`
  - `PatientError.ADDRESS_PLACE_INVALID`, `PatientError.OCCUPATION_TOO_LONG`
  - `validateNewPatient(...)` añade, **al final**, los parámetros `province: Province? = null, cantonCode: String? = null, parishCode: String? = null, occupation: String = "", dpa: DpaCatalog = Dpa`. Reglas:
    - Un cantón que no existe o no es de esa provincia → `ADDRESS_PLACE_INVALID`.
    - Una parroquia sin cantón, que no existe o que no es de ese cantón → `ADDRESS_PLACE_INVALID`.
    - Un cantón sin provincia → `ADDRESS_PLACE_INVALID`.
    - Una ocupación de más de `MAX_OCCUPATION` caracteres → `OCCUPATION_TOO_LONG`.
  - `PatientSummary.validate(...)` pasa los campos nuevos y acepta `dpa: DpaCatalog = Dpa`, para poder probar con datos de prueba. `cleaned()` recorta `occupation`, y los códigos en blanco pasan a `null`.

- [ ] **Step 1: Write the failing tests**

```kotlin
class PatientAddressTest {
    private val dpa = DpaCatalog(FIXTURE) // same fixture text as DpaTest, copy it into this file
    private val today = LocalDate(2026, 12, 9)
    private val base = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001",
        birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, documentType = DocumentType.CEDULA)

    @Test fun placeMustNestInsideItsParent() {
        assertTrue(base.copy(province = Province.PICHINCHA, cantonCode = "1701", parishCode = "170150").validate(emptySet(), today, dpa = dpa).isEmpty())
        assertContains(base.copy(province = Province.GUAYAS, cantonCode = "1701").validate(emptySet(), today, dpa = dpa), PatientError.ADDRESS_PLACE_INVALID)
        assertContains(base.copy(province = Province.PICHINCHA, cantonCode = "1701", parishCode = "090150").validate(emptySet(), today, dpa = dpa), PatientError.ADDRESS_PLACE_INVALID)
        assertContains(base.copy(cantonCode = "1701").validate(emptySet(), today, dpa = dpa), PatientError.ADDRESS_PLACE_INVALID)
    }

    @Test fun oldPatientKeepsFreeTextAndStillValidates() {
        val old = base.copy(address = "Av. Amazonas N24-03, La Mariscal")
        assertTrue(old.validate(emptySet(), today, dpa = dpa).isEmpty())
        assertTrue(old.addressIncomplete)
        assertEquals("Av. Amazonas N24-03, La Mariscal", old.fullAddress(dpa))
    }

    @Test fun fullAddressReadsFromDetailToProvince() {
        val p = base.copy(address = "Calle 1", province = Province.PICHINCHA, cantonCode = "1701", parishCode = "170150")
        assertEquals("Calle 1, Parroquia Urbana De Prueba, Cantón De Prueba, Pichincha", p.fullAddress(dpa))
    }

    @Test fun occupationHasACap() {
        assertContains(base.copy(occupation = "x".repeat(81)).validate(emptySet(), today, dpa = dpa), PatientError.OCCUPATION_TOO_LONG)
    }
}
```

(Si el formato título de los nombres del INEC queda mejor con otra regla, por ejemplo «de» en minúscula, ajusta la aserción y la función juntas. Decide una regla y documéntala en el KDoc).

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :core:jvmTest --tests "*PatientAddressTest*"`
Expected: FAIL (campos sin resolver).

- [ ] **Step 3: Implement the fields, enums, `fullAddress`, errors and validation as specified**

- [ ] **Step 4: Run the core suite**

Run: `./gradlew :core:jvmTest`
Expected: PASS (los tests de paciente que ya existían siguen en verde).

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Patients get province, canton, parish and form 001 admission data, all optional (F5, R-04, R-05)"
```

---

### Task 3: Confirmar las listas con el usuario (bloqueante para el texto visible)

- [ ] **Step 1:** Enséñale al usuario los valores de `Ethnicity` y `Education` (y si quiere los demás) y recuérdale que son ⚠️, sin verificar contra el 001 oficial.
- [ ] **Step 2:** Si cambia alguno, cámbialo en `Admission.kt` y en `PatientAddressTest`. Ninguna base guarda aún estos valores, así que se pueden cambiar sin migración.
- [ ] **Step 3:** Pregúntale la decisión abierta de R-32 (*Global Constraints*) y anota la respuesta en el KDoc de `CONTACT_FIELDS` si la cambia.
- [ ] **Step 4:** Commit solo si hubo cambios: `"Admission lists as confirmed by the clinic (F5, R-05)"`.

---

### Task 4: Servidor — columnas, rutas, versiones y exportación

**Files:**
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Database.kt` (columnas de `Patients` + migración)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/patients/PatientRoutes.kt` (insert, `update` y `toPatient`, líneas ~170–235 y ~360–392; validación en POST y PUT)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/PatientSocialRoutesTest.kt`

**Interfaces:**
- Consumes: Task 2.
- Produces:
  - Columnas de `Patients`:
    - `province = varchar("province", 40).nullable()` (nombre del `Province`, como en `Branches.province`)
    - `cantonCode = varchar("canton_code", 4).nullable()`
    - `parishCode = varchar("parish_code", 6).nullable()`
    - `ethnicity = varchar("ethnicity", 24).nullable()`
    - `maritalStatus = varchar("marital_status", 24).nullable()`
    - `education = varchar("education", 24).nullable()`
    - `occupation = varchar("occupation", 80).nullable()`
    - `insurance = varchar("insurance", 16).nullable()`
  - Se escriben en el insert y en el update junto a `address`, y se leen en `toPatient`, con `entries.find { it.name == … }`. Un nombre desconocido de un enum pasa a `null` y no hace fallar la lectura.
  - POST y PUT ya llaman a `validate(...)`: con eso se aplica `ADDRESS_PLACE_INVALID`. **No** se añaden a `receivePatient` ni a `hasClinical`, porque no son clínicos.
  - La exportación (`ExportedPatient.patient`) y las versiones (`PatientVersions.data`) los incluyen solos, porque guardan el `PatientSummary` entero.

- [ ] **Step 1: Write the failing tests**

```kotlin
class PatientSocialRoutesTest {
    @Test fun receptionRecordsAdmissionData() = testApplication {
        application { module(testDatabase()) }
        val (admin, clinic, branch) = clinicWithBranch()
        admin.postJson("/clinics/${clinic.id}/members", Member("recepcion@clinica.com", Role.WORKER, branch, staffType = StaffType.RECEPCION))
        val rec = signUp("recepcion@clinica.com")
        val sent = patient().copy(province = Province.PICHINCHA, ethnicity = Ethnicity.MESTIZO, maritalStatus = MaritalStatus.CASADO,
            education = Education.SUPERIOR, occupation = "Docente", insurance = Insurance.IESS, branchId = branch)
        assertEquals(HttpStatusCode.Created, rec.postJson("/clinics/${clinic.id}/patients", sent).status)
        val back = rec.get("/clinics/${clinic.id}/patients/${sent.document}").body<PatientSummary>()
        assertEquals(Ethnicity.MESTIZO, back.ethnicity)
        assertEquals(Insurance.IESS, back.insurance)
    }

    @Test fun serverRejectsAMismatchedPlace() = testApplication {
        application { module(testDatabase()) }
        val (admin, clinic, branch) = clinicWithBranch()
        // production catalog is empty until task 6: any canton code is invalid
        val r = admin.postJson("/clinics/${clinic.id}/patients", patient().copy(province = Province.PICHINCHA, cantonCode = "1701", branchId = branch))
        assertEquals(HttpStatusCode.BadRequest, r.status)
        assertContains(r.bodyAsText(), "ADDRESS_PLACE_INVALID")
    }

    @Test fun oldVersionsStillRead() {
        val json = """{"firstSurname":"Torres","firstName":"Ana","document":"1700000001","birthDate":"1990-01-01","address":"Calle 1"}"""
        val p = storedVersion(json)
        assertNull(p.province)
        assertEquals("Calle 1", p.address)
    }

    @Test fun exportCarriesTheNewFields() = testApplication {
        application { module(testDatabase()) }
        val (admin, clinic, branch) = clinicWithBranch()
        admin.postJson("/clinics/${clinic.id}/patients", patient().copy(insurance = Insurance.ISSFA, branchId = branch))
        val record = admin.get("/clinics/${clinic.id}/patients/1700000001/export").body<ExportedPatientRecord>()
        assertEquals(Insurance.ISSFA, record.patient.patient.insurance)
    }
}
```

`clinicWithBranch()` y `patient()` son ayudantes locales (cédula válida `1700000001`, adulto). Si ya existen en `TestClients.kt` (F0), úsalos de ahí.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :server:test --tests "*PatientSocialRoutesTest*"`
Expected: FAIL (`ethnicity` es null al leerlo).

- [ ] **Step 3: Implement columns, migration, write and read paths as specified**

- [ ] **Step 4: Run the server suite**

Run: `./gradlew :server:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add server/src
git commit -m "Server stores and validates the INEC address and admission data (F5, R-04, R-05)"
```

---

### Task 5: PDF, sync y formulario de la app

**Files:**
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/patients/HistoryPdf.kt:109` (`field("Dirección", p.fullAddress())` y los campos R-05)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/consultations/RestCertificateRoutes.kt:159` (`fullAddress()`; **sin** los R-05)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/sync/SyncEngine.kt` (`PATIENT_FIELDS` + `"province", "cantonCode", "parishCode", "ethnicity", "maritalStatus", "education", "occupation", "insurance"`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/sync/SyncUi.kt:~270` (etiqueta de cada campo nuevo en los conflictos)
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/ui/ChoiceField.kt` (se mueve `ChoiceField` desde `clinics/ClinicUi.kt:655-683`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/clinics/ClinicUi.kt` (usa `ui/ChoiceField`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/NewPatientDialog.kt` (paso de residencia y datos sociales; `patientSteps`)
- Modify: `strings.xml` (es/en) y `DESIGN.md` (*Patterns*: `ChoiceField`)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/HistoryPdfTest.kt` (caso nuevo), `app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/NewPatientTest.kt` (caso nuevo)

**Interfaces:**
- Consumes: Task 2 (`fullAddress`, enums), Task 4.
- Produces:
  - `@Composable fun <T> ChoiceField(value: T?, options: List<T>, text: @Composable (T) -> String, onValueChange: (T?) -> Unit, label: String, modifier: Modifier = Modifier, error: String? = null, searchable: Boolean = false, clearable: Boolean = false)`. Va a `ui/` porque se usa en sucursal (provincia), paciente (provincia, cantón, parroquia) y en los cuatro enums de R-05: más de 3 usos (CLAUDE.md).
    - `searchable` filtra las opciones con `foldForSearch` mientras se escribe. Sirve para las parroquias, que en Quito son unas 65.
    - `clearable` añade la opción «Sin especificar», que devuelve `null` porque los campos son opcionales.
    - El texto de `label` pasa a ser un `String` ya resuelto, para no atar el componente a `StringResource`. Cambia las llamadas de `ClinicUi`.
    - KDoc + `@Preview`, y una línea en *Patterns* de `DESIGN.md`.
  - `NewPatientDialog`: un paso nuevo, «Residencia y datos sociales», que siempre se puede saltar. Al cambiar la provincia se vacían el cantón y la parroquia; al cambiar el cantón se vacía la parroquia. Con el catálogo vacío no se muestran los selectores de cantón ni de parroquia. Los enums usan `ChoiceField(clearable = true)`. La ocupación es un campo de texto. La etnia lleva un texto de ayuda que dice que es opcional y para qué se pide.
  - `internal fun cascadeOnProvinceChange(draft: AddressDraft, province: Province?): AddressDraft` (vacía lo que dependa de la provincia), con `internal data class AddressDraft(val province: Province?, val cantonCode: String?, val parishCode: String?)` en `NewPatientDialog.kt`.

- [ ] **Step 1: Write the failing tests**

```kotlin
// NewPatientTest (commonTest)
@Test fun changingProvinceClearsCantonAndParish() {
    val d = AddressDraft(Province.PICHINCHA, "1701", "170150")
    assertEquals(AddressDraft(Province.GUAYAS, null, null), cascadeOnProvinceChange(d, Province.GUAYAS))
    assertEquals(d, cascadeOnProvinceChange(d, Province.PICHINCHA))
}

// HistoryPdfTest (server)
@Test fun historyPdfPrintsTheAddressAndAdmissionData() = testApplication {
    // patient with address "Calle 1", province PICHINCHA, insurance IESS, ethnicity MESTIZO
    val text = pdfText(/* GET …/pdf */)
    assertContains(text, "Calle 1, Pichincha")
    assertContains(text, "IESS")
}
```

Añade también una aserción en el test del certificado de reposo que ya existe: `assertFalse(text.contains("Mestizo"))`. La etnia no se imprime en el certificado.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :app:shared:jvmTest --tests "*NewPatientTest*" ; ./gradlew :server:test --tests "*HistoryPdfTest*"`
Expected: FAIL.

- [ ] **Step 3: Implement the PDF changes, `PATIENT_FIELDS`, sync labels, `cascadeOnProvinceChange`**

- [ ] **Step 4: Diseñar el paso con impeccable (patrón nuevo en una superficie existente)**
  1. `impeccable context --target app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/NewPatientDialog.kt`
  2. `impeccable shape "paso Residencia y datos sociales del alta de paciente: provincia→cantón→parroquia en cascada con búsqueda, y 5 campos opcionales del formulario 001"`. Modo **Operate**. Tiene que cubrir:
     - El orden de los campos.
     - Cómo se ve que todo es opcional.
     - El estado con el catálogo vacío.
     - El paciente antiguo con texto libre (el detalle se rellena con su `address`, y un aviso de «dirección por completar» si `addressIncomplete`).
     - La etiqueta y la ayuda de la etnia, que debe ser respetuosa y decir que es opcional.
     - El ancho de teléfono.

     Guarda el resultado en `docs/superpowers/designs/F5-residencia-y-datos-sociales.md` y apruébalo.
  3. Lee `craft-floor.md`.

- [ ] **Step 5: Move `ChoiceField` to `ui/` (all callers in the same change), implement the step per the approved design, add strings (es/en) and the DESIGN.md line**

- [ ] **Step 6: Revisión impeccable**

`impeccable critique NewPatientDialog.kt` → `audit` (nativo) → corrige → `clarify` (ayuda de la etnia, «sin especificar») → `polish`, y también `audit ui/ChoiceField.kt`. Captura en claro y oscuro, en escritorio y a 390 px.

- [ ] **Step 7: Run the global verification command (índice)**

Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 8: Commit**

```bash
git add server/src app/shared DESIGN.md docs/superpowers/designs/F5-residencia-y-datos-sociales.md
git commit -m "Admission step: cascaded INEC address and optional form 001 data; shared ChoiceField (F5, R-04, R-05)"
```

---

### Task 6 (bloqueada: archivo oficial del INEC): cargar el catálogo DPA real

**Bloqueo:** hace falta el *Clasificador Geográfico Estadístico (DPA)* vigente del INEC (se publica en ecuadorencifras.gob.ec como xlsx). Antes de usarlo, anota en `places/LEEME.md` la URL, la fecha, la versión y la licencia (datos públicos del INEC).

**Files:**
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/places/DpaData.kt`
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/places/LEEME.md`
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/DpaTest.kt` (caso nuevo sobre el catálogo real)

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun realCatalogCoversEveryProvince() {
    for (p in Province.entries) {
        assertNotNull(Dpa.provinceCode(p), p.name)
        assertTrue(Dpa.cantonsOf(p).isNotEmpty(), p.name)
    }
    assertTrue(Dpa.parishes.all { Dpa.canton(it.cantonCode) != null })
}
```

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :core:jvmTest --tests "*DpaTest*realCatalog*"`
Expected: FAIL (catálogo vacío).

- [ ] **Step 3: Convert the official file to `código;NOMBRE` lines**

Una línea por provincia, por cantón y por parroquia. Conviértelo con una hoja de cálculo o con un script de un solo uso que **no** se guarda en el repo; escribe en `LEEME.md` los pasos para repetirlo. El archivo tiene unas 1 260 líneas, así que cabe en una constante de menos de 64 KB. Si no cabe, repártelo en `DPA_CSV_1`, `DPA_CSV_2`, … y concaténalas en `Dpa`. **No escribas ningún código a mano.**

- [ ] **Step 4: Run the core suite**

Run: `./gradlew :core:jvmTest`
Expected: PASS. `Province` tiene que coincidir con las 24 líneas de 2 dígitos; si no coincide, el analizador falla y lo dice.

- [ ] **Step 5:** Abre el formulario con un `APPDATA` de prueba, elige Pichincha → Quito → una parroquia, y haz una captura.

- [ ] **Step 6: Commit**

```bash
git add core/src
git commit -m "Load the official INEC DPA catalog (F5, R-04)"
```

---

## Self-review (hecho al escribir el plan)

- **Cobertura:** R-04 (T1, T2, T4, T5, T6) · R-05 (T2, T3, T4, T5) · PDF (T5) · sync (T5) · exportación y versiones (T4) · aviso ⚠️ (cabecera, T3).
- **Tipos coherentes:** `DpaCatalog`, `Dpa`, `Canton`, `Parish`, `fullAddress`, `addressIncomplete`, `AddressDraft`, `cascadeOnProvinceChange`, `ChoiceField`, y los enums `Ethnicity`, `MaritalStatus`, `Education` e `Insurance` se definen una vez y se usan con ese nombre.
- **Desviación consciente del encargo:** el texto libre conserva el nombre `address` (no `addressDetail`) para no romper las versiones, el sync ni R-32.
