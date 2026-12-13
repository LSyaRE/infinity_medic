# F13 · Bloqueados y legal: plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Cerrar lo que esperaba una decisión o un insumo externo:
- correo de brechas (C05) y aviso al equipo cuando se purga la cuenta dueña (C29);
- catálogo CIE-10 completo (C08);
- rutas de operador para las exportaciones guardadas (C30);
- firma de PDF fuera del escritorio (R-45);
- verificación manual (C10);
- checklist legal R-60–R-64.

**Architecture:** Cada tarea empieza con un paso **«Decisión / insumo»**: si el usuario no ha dado el insumo, la tarea
se detiene ahí y no se adivina nada.
- El correo es una cola en la base (`mail_outbox`), con reintentos, que despacha un bucle en `Application.module`,
  igual que `purgeClosedAccounts`.
- El CIE-10 completo entra con un script que regenera `Cie10Data.kt` en trozos de menos de 64 KB.
- Las rutas de operador reutilizan la comprobación de `OPERATOR_TOKEN` de `IncidentRoutes.kt`.

**Tech Stack:** Kotlin 2.4, Ktor 3.6, Exposed 1.6, `org.eclipse.angus:angus-mail` (nueva, solo en `server`), PDFBox 3 + Bouncy Castle (ya existen).

**Spec:**
- [2026-12-09-00-indice.md](2026-12-09-00-indice.md) (fila F13, decisión D5);
- `docs/tareas/C05`, `C07`, `C08`, `C10`;
- `docs/legal/requisitos-producto.md` (R-25, R-13, R-33, R-45, R-46, R-60–R-64);
- `docs/operacion/incidentes.md` § «Qué lleva el aviso».

## Global Constraints

- Todas las de [00-indice § Global Constraints](2026-12-09-00-indice.md#global-constraints-valen-en-todas-las-fases).
- **R-46:** ningún correo lleva nombres, documentos ni diagnósticos de pacientes, ni siquiera el que va a la
  clínica. La lista de afectados se entrega por un canal seguro aparte (`incidentes.md`).
- **Secretos:** solo por variables de entorno (`SMTP_HOST`, `SMTP_PORT`, `SMTP_USER`, `SMTP_PASSWORD`, `SMTP_FROM`,
  `OPERATOR_TOKEN`). Nunca en el repo, en los logs ni en una respuesta HTTP.
- **Sin correo configurado** (`SMTP_HOST` vacío), el servidor arranca igual: la cola guarda los mensajes y el aviso
  dentro de la app sigue funcionando.
- **C07 (CORS) no está aquí**: lo resuelve F2 ([03-despliegue-produccion](2026-12-09-03-despliegue-produccion.md)).
- Rama: `fase/F13-bloqueados`. Las tareas son independientes: cada una se fusiona cuando llega su insumo.

## Review Focus

1. **El SMTP falla o está caído al registrar un incidente.** Esperado: el incidente se crea igual (201), el correo
   queda en la cola con `lastError` y se reintenta. → Task 1, `failedSendIsRetriedAndRecorded`.
2. **Un correo de aviso podría llevar datos de pacientes.** Esperado: el cuerpo solo tiene lo que escribió el
   operador más el texto fijo, y nunca incluye el documento de un paciente de la clínica. → Task 1,
   `incidentMailCarriesNoPatientData`.
3. **La purga de una cuenta con equipo y clínica borrada.** Esperado: cada miembro activo recibe un solo aviso; no
   se envía nada a la dirección `purged:<id>` ni a miembros eliminados. → Task 2,
   `purgeNotifiesActiveMembersOnce`.
4. **El catálogo completo tiene códigos repetidos o fuera de orden, o rompe la búsqueda sin tildes.** Esperado:
   códigos únicos en orden, y «infeccion» encuentra «Infección». → Task 3, `fullCatalogIsSortedUniqueAndSearchable`.
5. **El operador termina una clínica purgada sin haber descargado su exportación.** Esperado: 409, y nada se
   borra. → Task 4, `operatorTerminateNeedsDownloadedExport`.

---

### Task 1: Breach notice by e-mail, with a queue and retries (C05, R-25)

**Files:**
- Modify: `gradle/libs.versions.toml` (`angus-mail = "2.0.x"`; check the latest 2.0 on Maven Central),
  `server/build.gradle.kts`
- Create: `server/src/main/kotlin/com/luminesway/infinityclinic/mail/MailOutbox.kt`
- Create: `server/src/main/kotlin/com/luminesway/infinityclinic/mail/SmtpSender.kt`
- Modify: `server/.../Database.kt` (table `MailOutbox`, in `SchemaUtils.create`)
- Modify: `server/.../incidents/IncidentRoutes.kt` (enqueue on create; `GET /admin/incidents/{id}/deliveries`)
- Modify: `server/.../Application.kt` (dispatch loop)
- Create: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/incidents/IncidentMail.kt`
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/MailOutboxTest.kt`, `IncidentTest.kt`

**Interfaces:**
- Produces, in `core`:
  - `@Serializable data class MailMessage(val to: String, val subject: String, val body: String)`
  - `fun incidentMail(incident: Incident, to: String, clinicName: String): MailMessage`
  - `@Serializable data class MailDelivery(val to: String, val attempts: Int, val sentAt: Long?, val lastError: String?)`
- Produces, in `server` (package `mail`):
  - `class MailOutbox(private val db: Database, private val send: (MailMessage) -> Unit)` with:
    - `fun enqueue(message: MailMessage, incidentId: Long? = null, now: Long = System.currentTimeMillis())`.
      It runs **inside** the caller's transaction, like `logAccess`.
    - `fun deliverDue(now: Long = System.currentTimeMillis()): Int` (how many it sent).
    - `fun deliveries(incidentId: Long): List<MailDelivery>`
  - `fun smtpSenderFromEnv(env: (String) -> String? = System::getenv): ((MailMessage) -> Unit)?`. Null if
    `SMTP_HOST` is empty.
  - Table `MailOutbox("mail_outbox")`: `id`, `to`, `subject`, `body`, `incidentId` (nullable, no FK), `createdAt`,
    `attempts` (int, default 0), `nextAttemptAt`, `sentAt` (nullable), `lastError` (nullable, varchar 500).
  - Retries: after failure n the next attempt waits `listOf(1, 5, 30, 120, 360)` minutes (the last value repeats),
    up to **10 attempts**; after that it stays with `lastError` and isn't tried again.
- Consumed by Task 2: `MailOutbox.enqueue`.

- [ ] **Step 1: Decision / insumo (D5)**

Ask the user for the provider (SES, Postmark, the company's own SMTP…) and the sender address. The plan's default:
generic SMTP over STARTTLS on port 587. The credentials go in the deploy's environment variables (F2), never in the
chat. **Without an answer, Steps 2–9 can still be done.** Only the real send in Step 10 waits.

- [ ] **Step 2: Write the tests**

```kotlin
class MailOutboxTest {
    @Test fun queuedMailIsSentOnce() {
        val sent = mutableListOf<MailMessage>()
        val db = testDatabase(); val outbox = MailOutbox(db) { sent += it }
        transaction(db) { outbox.enqueue(MailMessage("a@c.com", "S", "B"), now = 0) }
        assertEquals(1, outbox.deliverDue(now = 0))
        assertEquals(0, outbox.deliverDue(now = 60_000))
        assertEquals(listOf("a@c.com"), sent.map { it.to })
    }
    @Test fun failedSendIsRetriedAndRecorded() {
        var fail = true
        val db = testDatabase(); val outbox = MailOutbox(db) { if (fail) error("smtp down") }
        transaction(db) { outbox.enqueue(MailMessage("a@c.com", "S", "B"), incidentId = 7, now = 0) }
        assertEquals(0, outbox.deliverDue(now = 0))
        assertEquals("smtp down", outbox.deliveries(7).single().lastError)
        assertEquals(0, outbox.deliverDue(now = 59_000))   // before 1 min
        fail = false
        assertEquals(1, outbox.deliverDue(now = 60_000))
        assertNotNull(outbox.deliveries(7).single().sentAt)
    }
    @Test fun givesUpAfterTenAttempts() { /* always fails; deliverDue at every nextAttemptAt; attempts stays 10 */ }
}
```

In `IncidentTest`:

```kotlin
@Test fun incidentQueuesMailToEachAffectedClinicAdmin() // 2 clinics → 2 rows in deliveries(id), to = each owner
@Test fun incidentMailCarriesNoPatientData() {
    // clinic with patient "1700000001 Torres"; incident title "Acceso indebido", body "Detectado el 01/12"
    val m = incidentMail(incident, "admin@c.com", "Norte")
    assertFalse("1700000001" in m.body || "Torres" in m.body)
    assertContains(m.body, "Detectado el 01/12"); assertContains(m.body, "servicios.spdp.gob.ec")
}
@Test fun deliveriesNeedOperatorToken() // GET /admin/incidents/{id}/deliveries without the header → 401; without OPERATOR_TOKEN set → 404
```

- [ ] **Step 3: Run them**

Run: `./gradlew :server:test --tests "*MailOutboxTest" --tests "*IncidentTest"`
Expected: FAIL to compile (`MailOutbox` and `incidentMail` don't exist).

- [ ] **Step 4: Implement `incidentMail`**

The text is fixed in Spanish, the language of the clinics. Subject: `Aviso de seguridad de Infinity Clinic: <title>`.
The body, in order:
1. «Clínica: <clinicName>»
2. the incident's `title` and `body` as the operator wrote them
3. «Qué debe hacer la clínica: notificar en servicios.spdp.gob.ec en un plazo de 5 días y valorar el aviso a los pacientes.»
4. «El detalle y el botón «Entendido» están en la app. Por seguridad, este correo no incluye datos de pacientes.»

KDoc: cite R-25 and R-46.

- [ ] **Step 5: Implement `MailOutbox` and the table**

`deliverDue` reads the rows with `sentAt IS NULL AND attempts < 10 AND nextAttemptAt <= now`. It calls `send` **outside**
the transaction (network calls don't hold a SQLite lock) and writes the result in its own transaction.
`lastError` = `e.message?.take(500)`. Never write the message body into the server log.

- [ ] **Step 6: Implement `smtpSenderFromEnv` with Angus Mail**

Use `jakarta.mail.Session` with `mail.smtp.starttls.required=true`, auth with `SMTP_USER`/`SMTP_PASSWORD`, `From` =
`SMTP_FROM`, `text/plain; charset=UTF-8`. Licence: EPL-2.0 / GPL-2.0 with Classpath Exception. Note it next to the
entry in `libs.versions.toml`, the way `pdfbox` is noted.

- [ ] **Step 7: Wire it up**
  - `IncidentService.create` gets `outbox: MailOutbox`. In the same transaction, for each affected clinic whose
    `ownerEmail` doesn't start with `purged:`, it calls `outbox.enqueue(incidentMail(...), incidentId = id)`.
  - `Application.module(..., mailSender: ((MailMessage) -> Unit)? = smtpSenderFromEnv())` builds
    `MailOutbox(db, mailSender ?: { error("SMTP_HOST is not set") })` and starts
    `launch { while (true) { outbox.deliverDue(); delay(1.minutes) } }`.
  - The default is a sender that fails instead of one that does nothing: the queue keeps the message with
    `lastError` until someone configures it.
  - Add `GET /admin/incidents/{id}/deliveries`, behind the same token check as `post("/admin/incidents")`.
    Extract that check into `private suspend fun ApplicationCall.operatorAllowed(token: String?): Boolean`, which
    responds 404/401 itself. Task 4 reuses it.

- [ ] **Step 8: Run the tests.** Expected: PASS. Then the global verification.

- [ ] **Step 9: Documentation**

In `docs/operacion/incidentes.md` step 3, explain how to check the deliveries:
```bash
curl -H "X-Operator-Token: …" https://<servidor>/admin/incidents/<id>/deliveries
```
Use the real header name from `OPERATOR_TOKEN_HEADER`. Also: what to do if one stays with `lastError` (call the clinic).

- [ ] **Step 10: Real test (only with D5 answered)**

With the variables set on a test server, run `POST /admin/incidents` against a test clinic whose owner is an inbox
you control. Expected: the mail arrives in under 2 min, and `deliveries` shows `sentAt`.

- [ ] **Step 11: Commit**

```bash
git add gradle/libs.versions.toml server core docs/operacion/incidentes.md
git commit -m "Breach notices also go by e-mail, queued and retried, with no patient data (F13, C05, R-25, R-46)"
```

Mark C05 ✅ in `docs/tareas/README.md`.

---

### Task 2: The team is told when the owner account is purged (C29, R-33)

**Files:**
- Modify: `server/.../Database.kt:542-581` (`purgeClosedAccounts`: signature, and remove the C05 `ponytail:` comment)
- Modify: `core/.../incidents/IncidentMail.kt` (`ownerPurgedMail`)
- Modify: `server/.../Application.kt` (pass the outbox)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/ExportTest.kt` (where the purge tests already live; check with `rg -n purgeClosedAccounts server/src/test`)

**Interfaces:**
- Consumes: `MailOutbox.enqueue` (Task 1).
- Produces:
  - `fun purgeClosedAccounts(db: Database, now: Long = System.currentTimeMillis(), outbox: MailOutbox? = null): Int`
  - `fun ownerPurgedMail(to: String, clinicName: String): MailMessage`

- [ ] **Step 1: Decision / insumo.** Depends on Task 1 being merged. There is no other insumo.

- [ ] **Step 2: Write the test**

```kotlin
@Test fun purgeNotifiesActiveMembersOnce() {
    // owner with clinic A (team: m1 WORKER, m2 BRANCH_HEAD, m3 removed with DELETE) and clinic B already soft-deleted (team: m1)
    // close the owner's account; purgeClosedAccounts(db, now = closedAt + 366 days, outbox = MailOutbox(db) { sent += it })
    // outbox.deliverDue(...)
    assertEquals(setOf("m1@c.com", "m2@c.com"), sent.map { it.to }.toSet())
    assertEquals(sent.size, sent.map { it.to to it.subject }.distinct().size) // one per member and clinic
    assertTrue(sent.none { it.to.startsWith("purged:") || it.to == "m3@c.com" })
}
```

Decide in the test whether m1 gets one mail for A and another for B, or only for A. The plan says **only live
clinics** (B was already deleted by its owner; nobody works there).

- [ ] **Step 3: Run it.** Expected: FAIL (the `outbox` parameter doesn't exist).

- [ ] **Step 4: Implement**

Inside the same transaction, **before** handing the clinics over to `purged:<id>`: for each clinic of the owner with
`deletedAt == null` (read before the `update` that soft-deletes them), and each `Members` row with `deletedAt == null`,
`outbox?.enqueue(ownerPurgedMail(email, clinicName))`.

The text: «La cuenta que administraba la clínica <clinicName> en Infinity Clinic se cerró. Los datos de la
clínica y de sus pacientes se conservan (no se borran). Para recuperar el acceso, la clínica debe contactar con
Infinity Clinic.» No patient data (R-46).

- [ ] **Step 5: Run the tests.** Expected: PASS. Then the global verification.

- [ ] **Step 6: Commit**

```bash
git add server core
git commit -m "Purging an owner's account tells their clinic's team by e-mail (F13, C29, R-33, R-46)"
```

Mark C29 ✅.

---

### Task 3: Full CIE-10 2018 catalog (C08, R-13)

**Files:**
- Create: `scripts/cie10-import.main.kts` (Kotlin script, run with `kotlin scripts/cie10-import.main.kts <archivo>`)
- Regenerate: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/cie10/Cie10Data.kt`
- Modify: `core/.../cie10/Cie10.kt` (read several chunks), `cie10/LEEME.md` (source, date, licence)
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/Cie10Test.kt` (create it if missing; check with `rg -ln "Cie10" core/src/commonTest`)

**Interfaces:**
- Produces: `internal val CIE10_CHUNKS: List<String>`, a list of constants `CIE10_CSV_01 … CIE10_CSV_nn`, each under
  60,000 characters, in `code;title` format sorted by code. `Cie10.all` reads
  `CIE10_CHUNKS.asSequence().flatMap { it.lineSequence() }` instead of `CIE10_CSV`.
- `Cie10.find`, `Cie10.search`, `SYSTEM` and `VERSION` keep their signatures.

- [ ] **Step 1: Decision / insumo (licence)**

The user gets the 2018 catalog in Spanish **with a licence that allows including it in a paid product** (MSP, PAHO,
or a purchased licence). Without it, the task stops here: the README of `cie10/` already explains why. Record the
source, the date and the licence in `LEEME.md`. **Never generate, translate or complete codes by hand.**

- [ ] **Step 2: Write the tests**

```kotlin
@Test fun fullCatalogIsSortedUniqueAndSearchable() {
    val codes = Cie10.all.map { it.code }
    assertTrue(codes.size > 10_000, "only ${codes.size}")
    assertEquals(codes, codes.distinct())
    assertEquals(codes, codes.sortedWith(compareBy { it.replace(".", "") }))
    assertEquals("Diabetes mellitus tipo 2", Cie10.find("E11")?.title)   // the 2018 edition, see LEEME.md
    assertNotNull(Cie10.find("j069"))
    assertTrue(Cie10.search("infeccion respiratoria").isNotEmpty())
    assertTrue(Cie10.all.none { it.title.isBlank() || ';' in it.code })
}
@Test fun everyChunkFitsAJvmConstant() = assertTrue(CIE10_CHUNKS.all { it.length < 60_000 })
```

Check the exact title of E11 in the file you received, and copy it as it appears.

- [ ] **Step 3: Run them.** Run: `./gradlew :core:jvmTest --tests "*Cie10Test"`. Expected: FAIL (38 codes).

- [ ] **Step 4: Write the script**

- It reads the official file (CSV or XLSX converted to CSV; columns code and title, whatever name the source gives them).
- It keeps only **codes with a title** (categories and subcategories), and drops chapters and blocks.
- It trims spaces and validates `^[A-Z][0-9]{2}(\.[0-9A-Z]{1,2})?$`. It **stops with an error** on the first line
  that doesn't fit, so nothing is ever "fixed" by guessing.
- It writes `Cie10Data.kt`: the current header with the source, then the chunks, then `CIE10_CHUNKS`.
- The output is deterministic: run it twice and `git diff` is empty.

- [ ] **Step 5: Run the script and the tests**

Run:
- `kotlin scripts/cie10-import.main.kts <archivo-oficial>`
- `./gradlew :core:jvmTest :app:shared:compileKotlinWasmJs`

Expected: PASS, and Wasm compiles (big constants also have to pass on JS and Wasm).

- [ ] **Step 6: Performance**

`Cie10.search` scans the list linearly. With ~12,000 entries, measure one search on the desktop JVM in a throwaway
test. If it takes **more than 20 ms**, index by first letter. Otherwise leave
`// ponytail: linear scan of ~12k entries, index by letter if search lags` in the code.

- [ ] **Step 7: Commit**

```bash
git add scripts/cie10-import.main.kts core/src/commonMain/kotlin/com/luminesway/infinityclinic/cie10 core/src/commonTest
git commit -m "Full CIE-10 2018 catalog in Spanish from <fuente>, imported by script (F13, C08, R-13)"
```

Mark C08 ✅. The diagnoses already stored keep their copied title (R-12, R-13); nothing is migrated.

---

### Task 4: Operator routes for the stored exports (C30, R-33)

**Files:**
- Modify: `server/.../Database.kt` (`ClinicExports`: column `downloadedAt` long nullable, with `addMissing`)
- Modify: `server/.../clinics/ExportRoutes.kt` (three routes under `/admin`)
- Modify: `server/.../incidents/IncidentRoutes.kt` (move `operatorAllowed` to a shared spot; see the last step)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/OperatorExportTest.kt`

**Interfaces:**
- Consumes: `ApplicationCall.operatorAllowed(token: String?): Boolean` (Task 1), `eraseClinic(id)`, `logAccess`.
- Produces:
  - `GET /admin/clinic-exports` → `List<StoredExport>`
  - `GET /admin/clinic-exports/{exportId}` → the zip (`application/zip`, file name from
    `exportFileName(today())`); sets `downloadedAt`; logs `EXPORT` by `"operator"`.
  - `POST /admin/clinics/{clinicId}/terminate` → 204. Only for clinics whose `ownerEmail` starts with `purged:` and
    that have a `ClinicExports` row with `downloadedAt != null`. Otherwise 409 `["NOT_EXPORTED"]`, or 404 if it isn't
    a purged clinic. Logs `DELETE` by `"operator"` after `eraseClinic`, like `ExportService.terminate`.
- `@Serializable data class StoredExport(val id: Long, val clinicId: Long, val clinicName: String?, val createdAt: Long, val downloadedAt: Long?, val bytes: Long)`
  in `core/.../clinics/ClinicExport.kt`.

- [ ] **Step 1: Decision / insumo**

Ask the user to confirm:
- **(a)** who the operator is (the person in `docs/operacion/incidentes.md`);
- **(b)** that the zip is handed to the clinic through a secure channel outside the app;
- **(c)** that the operator may terminate once it is handed over, as R-33 requires ("exportarle todo y solo después
  eliminar").

Default: yes to all three. Without (c), implement only the two GET routes.

- [ ] **Step 2: Write the tests**

```kotlin
@Test fun operatorListsAndDownloadsStoredExports()   // purge an owner → 1 row; GET list with token → that row; GET zip → 200 application/zip, downloadedAt filled
@Test fun operatorTerminateNeedsDownloadedExport()   // terminate before downloading → 409 ["NOT_EXPORTED"]; the clinic still exists
@Test fun operatorTerminateErasesPurgedClinicOnly()  // download, terminate → 204, ClinicExports empty, last log line DELETE by "operator"; a normal (non-purged) clinic → 404
@Test fun operatorRoutesNeedToken()                  // every route: no header → 401; OPERATOR_TOKEN unset → 404
```

- [ ] **Step 3: Run them.** Expected: FAIL (404 on every route).

- [ ] **Step 4: Implement.** Use the same `transaction` + `eraseClinic` + `logAccess(..., AccessAction.DELETE)` as
  `ExportService.terminate`. Delete the `ClinicExports` row (`eraseClinic` already does it).

- [ ] **Step 5: Run them.** Expected: PASS. Then the global verification.

- [ ] **Step 6: Document** in `docs/operacion/incidentes.md`, or in a new section «Clínicas de cuentas purgadas» in
  `docs/operacion/contingencia.md`: the three `curl` commands, in order, and that the zip goes to the clinic through a
  secure channel.

- [ ] **Step 7: Commit**

```bash
git add server core docs/operacion
git commit -m "Operator can download and then terminate the stored exports of purged clinics (F13, C30, R-33, R-22)"
```

`operatorAllowed` now has two callers (incidents and exports). Move it to `server/.../auth/OperatorToken.kt` as
`internal` in this same commit. Mark C30 ✅.

---

### Task 5: PDF signing outside the desktop (R-45)

**Today:** `signPdf` (`app/shared/src/jvmMain/.../PdfSigner.kt:35`) signs PAdES-B-B with PDFBox and Bouncy Castle, and
only `PdfSaver.jvm.kt:64` calls it. Android, iOS and web save the PDF unsigned and say nothing about it.

**Options, for the user to decide:**

| Option | What it means | Cost | Risk |
|---|---|---|---|
| **A. Desktop only (recommended now)** | The app on other platforms says the PDF is unsigned and that it is signed from the desktop app | Small | None: honest to the user |
| B. Android with the same signer | `PdfSigner` moves to a JVM source set shared by `jvmMain` and `androidMain`. PDFBox doesn't officially support Android: needs `pdfbox-android` (a fork) or a test of PDFBox 3 on ART. BC works on Android | Medium | Fork with a slow release cycle; the `.p12` on the phone needs the Keystore |
| C. Signing on the server | The server would keep each professional's `.p12` | — | **Rejected:** the signing key is personal and nontransferable (LCE). Holding it centrally breaks the custody of the signature |
| D. iOS / web | No PDFBox; would need native signing (iOS) or WebCrypto with the key in the browser | High | The key in the browser can't be protected; not worth it |

**Files (option A):**
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/Platform.kt` (`val signsPdf: Boolean get() = false`)
- Modify: `app/shared/src/jvmMain/kotlin/com/luminesway/infinityclinic/Platform.jvm.kt` (`override val signsPdf = true`)
- Modify: the places that offer to download a PDF (`consultations/PrescriptionSection.kt`, `ConsentSection.kt`,
  `ConsultationsScreen.kt`, `patients/MainScreen.kt` for the history). Where `!platform.signsPdf`, show one line under
  the action: `pdf_unsigned_hint`.
- Modify: `strings.xml` es/en:
  - es: «Este PDF se guarda sin firma electrónica. Para firmarlo, descárguelo desde la app de escritorio.»
  - en: «This PDF is saved without an electronic signature. To sign it, download it from the desktop app.»
- Test: `app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/SharedCommonTest.kt`

**Interfaces:**
- Produces: `Platform.signsPdf: Boolean`.

- [ ] **Step 1: Decision / insumo.** The user picks A, or A now and B later. If they pick B, write a separate plan
  after a spike: build PDFBox 3 into `androidApp`, sign `PdfSignerTest`'s fixture on an emulator, and validate it in
  FirmaEC.
- [ ] **Step 2: Test.** `@Test fun onlyDesktopSignsPdf()` in `jvmTest` asserts `getPlatform().signsPdf`. In
  `webTest` (`SharedLogicWebTest.kt`), assert `!getPlatform().signsPdf`.
- [ ] **Step 3: Run it.** Run: `./gradlew :app:shared:jvmTest :app:shared:wasmJsTest`. Expected: FAIL (the property
  doesn't exist). Check the exact name of the web test task with `./gradlew :app:shared:tasks --all | rg -i test`.
- [ ] **Step 4: Implement the property and the hint.** It is repeated in 3 or more places, so it becomes a component
  (CLAUDE.md): `@Composable fun UnsignedPdfHint(modifier: Modifier = Modifier)` in `ui/UnsignedPdfHint.kt`. It draws
  nothing when `platform.signsPdf`. Give it KDoc and a `@Preview`, and add its line to *Patterns* in `DESIGN.md`.
- [ ] **Step 5: impeccable.** Follow the full protocol on `ui/UnsignedPdfHint.kt` and one of the screens: `context`,
  `craft-floor.md`, implement, `critique`, `audit` (`audit.native.md`), `clarify` on the text, `polish`. Take a
  capture of the web build at 390 px and 1280 px.
- [ ] **Step 6: Global verification.** Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 7: Commit**

```bash
git add app/shared DESIGN.md
git commit -m "Outside the desktop the app says PDFs are saved unsigned (F13, R-45)"
```

---

### Task 6: Manual verification (C10)

No code. A person does it with real equipment. Write the results in `docs/tareas/C10-verificacion-manual.md` (the
local list) and create one `Cxx` task per failure.

- [ ] **Step 1: Signature in FirmaEC**
  - On desktop, with a real `.p12` (Banco Central, Security Data or another accredited CA), download and sign one of
    each: history, prescription, rest certificate and consent.
  - Open each one in **FirmaEC** («Verificar documento»).
  - Expected: «Firma válida», signer's name and date. A failure is noted with FirmaEC's message and a screenshot.
- [ ] **Step 2: Visual review of each PDF**

Check against `docs/legal/recetas-y-certificados.md` and `historia-clinica.md`:
- professional's data (name, cédula, profession, ACESS registration, phone) (R-42);
- branch and province (R-44);
- serial number;
- «CONFIDENCIAL» on every page;
- file name with no patient data (R-40);
- a catastrophic patient appears by document, not by name (R-08).
- [ ] **Step 3: Platforms**

Install and log in on **macOS** (dmg), **Linux** (deb), **Android** (emulator and a real device) and **iOS** (simulator).
On each: create a patient, a consultation and a prescription, download its PDF, and sign out. On macOS and Linux,
also check that the database key goes to the Keychain / `secret-tool` (the app starts again without asking for
anything).
- [ ] **Step 4: Web with TLS**

Once F2 is deployed: open the web app at the production domain over `https://`, sign in, edit and delete a patient
(PUT/DELETE through CORS), and check in DevTools that no request goes over `http://`.
- [ ] **Step 5: Close**

If everything passes, mark C10 ✅. Otherwise, one `Cxx` per failure, with what you did, what you expected and what
happened.

---

### Task 7: Legal checklist R-60 – R-64 (not code)

Owner: **the user, with a lawyer.** The AI doesn't draft legal documents as if they were final. It can prepare
drafts marked «BORRADOR — revisión de abogado pendiente» if the user asks for them. Without these items, **real
patients are not seen**, even if the code is ready (R-60 and R-61 are P0).

| Req. | Deliverable | Source in the base | Done when |
|---|---|---|---|
| R-60 | Data-processing agreement Infinity Clinic ↔ each clinic, with the list of sub-processors (cloud from F2, mail provider from Task 1) | [proteccion-datos §1.4](../../legal/proteccion-datos.md#14-obligaciones-del-responsable-y-del-encargado), [§5](../../legal/proteccion-datos.md#5-transferencias-y-nube-spdp20260004r-) | Signed template; a copy per clinic |
| R-61 | Privacy policy and patient notice (what is processed, legal basis, rights, contact) | [proteccion-datos §1.2](../../legal/proteccion-datos.md#12-base-legal-para-tratar-datos-de-salud), [§1.3](../../legal/proteccion-datos.md#13-derechos-del-titular) | Published, and linked from the app's login screen (a small task afterwards) |
| R-62 | DPO appointed and registered with the SPDP | [proteccion-datos §4](../../legal/proteccion-datos.md#4-delegado-de-protección-de-datos-spdp20250028r-) | Registration certificate |
| R-63 | Data protection impact assessment | [proteccion-datos §6](../../legal/proteccion-datos.md#6-gran-escala-y-brechas-) | Signed document; revisit when F8 (agenda) or F13 (mail) changes the processing |
| R-64 | Special attorney (LOPDP) and address (telehealth) if the company isn't domiciled in Ecuador | [proteccion-datos §2](../../legal/proteccion-datos.md#2-reglamento-general-de-la-lopdp-) | Power of attorney granted, or a record that it doesn't apply |

- [ ] **Step 1:** check the anchors: open each link in a Markdown preview. If one fails, use the section name, and
  **don't edit `docs/legal/`**.
- [ ] **Step 2:** the user assigns an owner and a date to each row. Copy the table into `docs/tareas/README.md`,
  with a «Responsable» and a «Fecha» column.
- [ ] **Step 3:** ask the lawyer for a review of `docs/legal/requisitos-producto.md`. Its README recommends it before
  real patients.
- [ ] **Step 4:** when R-61 has a URL, open a small task: a «Política de privacidad» link on `auth/AuthScreen.kt`
  (with the impeccable protocol).

---

## Phase checklist

- [ ] C05, C29, C08, C30 marked ✅ in `docs/tareas/README.md`, or left with their blocker noted.
- [ ] R-45: the user's decision recorded and option A merged.
- [ ] C10 done, or its failures turned into tasks.
- [ ] R-60–R-64 table with owner and date.
- [ ] Global verification green on `fase/F13-bloqueados`.
