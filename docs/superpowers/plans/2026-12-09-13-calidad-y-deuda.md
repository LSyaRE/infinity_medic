# F12 · Calidad y deuda: plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

> **Revisado 2026-12-09 (revisión A):** la Tarea 6 (sync incremental) queda sustituida por
> [A09](../../tareas/A09-sync-incremental.md) (P3) y su bloque A, la tarea C35 (P1). La Tarea 1 complementa el test
> de matriz de [A11](../../tareas/A11-autorizacion-centralizada.md) sin repetirlo. La Tarea 5 incluye los documentos
> nuevos de operación de [A17](../../tareas/A17-requisitos-no-funcionales.md) y [A12](../../tareas/A12-observabilidad.md).

**Goal:** Cerrar la deuda que dejó el análisis del 2026-12-09:
- tests de permisos negados en clínicas y equipo;
- la terminación de una clínica que comparte pacientes deja de fallar con un 500 (R-33);
- los componentes repetidos pasan a `ui/` y los diálogos sí/no usan `ConfirmDialog`;
- `DESIGN.md`, `README.md` y `docs/operacion/` dicen la verdad.

**Architecture:** No hay módulos nuevos:
- los tests van en `server/src/test` con los ayudantes compartidos de F0;
- el arreglo de R-33 es una comprobación previa en `ExportService.terminate` que devuelve un resultado nuevo de `Termination`;
- la extracción de UI mueve código existente a `ui/` sin cambiar su aspecto;
- el resto es documentación.

**Tech Stack:** Kotlin 2.4, Ktor 3.6 (`testApplication`), Exposed 1.6, Compose Multiplatform 1.13, Material 3.

**Spec:** [2026-12-09-00-indice.md](2026-12-09-00-indice.md) (fila F12), `CLAUDE.md` (componentes reutilizables), `DESIGN.md`.

## Global Constraints

- Todas las de [00-indice § Global Constraints](2026-12-09-00-indice.md#global-constraints-valen-en-todas-las-fases).
- Toda tarea de UI sigue el [protocolo impeccable](2026-12-09-00-indice.md#protocolo-de-diseño-con-impeccable-toda-tarea-que-toque-ui). Aquí es **refinamiento**: se conserva el aspecto actual, sin rediseñar.
- Extraer un componente **no cambia píxeles**. Cualquier diferencia visual antes/después es un fallo de la tarea.
- Al extraer, se reemplazan **todas** las copias en el mismo commit (CLAUDE.md).
- Rama: `fase/F12-calidad`.

## Review Focus

1. **Una cuenta que no es dueña de la clínica intenta editarla, borrarla o restaurarla.** Esperado: 404, y la
   clínica sigue igual. → Task 1, `nonOwnerCannotUpdateDeleteOrRestoreClinic`.
2. **Un jefe de sucursal añade o cambia a alguien de otra sucursal.** Esperado: 403 `NOT_ALLOWED` al añadir y 404 al
   editar o borrar a quien no gestiona. → Task 1, `branchHeadCannotManageAnotherBranch`.
3. **Un miembro eliminado del equipo usa su token, que todavía es válido.** Esperado: 404 en pacientes y
   consultas de esa clínica. → Task 1, `removedMemberLosesAccess`.
4. **Se termina una clínica cuyas sucursales aparecen en registros de otra clínica que comparte pacientes.**
   Esperado: 409 `SHARED_RECORDS`, nada se borra y la app explica por qué. → Task 2,
   `terminateRefusesWhenAnotherClinicReferencesItsBranches`.
5. **Un diálogo sí/no que pasa a `ConfirmDialog`.** Esperado: Esc o un clic fuera lo cierran sin confirmar, igual
   que antes. → Task 4, revisión manual del paso 4.

---

### Task 1: Tests de permisos negados en clínicas y equipo

**Files:**
- Create: `server/src/test/kotlin/com/luminesway/infinityclinic/ClinicAuthorizationTest.kt`
- Read only: `server/src/main/kotlin/com/luminesway/infinityclinic/clinics/ClinicRoutes.kt:196-217`, `clinics/MemberRoutes.kt:120-164`, `core/.../clinics/Clinic.kt:36-46` (`managesTeam`, `canManage`)

**Interfaces:**
- Consumes (F0): `suspend fun ApplicationTestBuilder.signUp(email: String): HttpClient` and
  `suspend fun HttpClient.postJson(url: String, body: Any): HttpResponse` in `TestClients.kt`.
- Produces: nothing new in production code. If a test fails, it found a real bug: fix it in the route, cite the
  `R-xx` and note it in the commit.

**Relación con A11 (complementarios, no duplicados):** el `AuthorizationMatrixTest` de A11 recorre todas las rutas y
comprueba dos reglas generales: lo clínico da 403 a quien no es de la cadena sanitaria (R-21) y todo
`/clinics/{id}…` da 404 a una cuenta **ajena** a la clínica. Esta tarea cubre lo que la matriz no mira: las reglas
por **rol dentro** de la clínica que se quedan en cada ruta (`managesTeam`, `canManage`, `MemberRoutes.kt:125`;
`ClinicService.update`/`delete`, solo el dueño) y el miembro eliminado con token válido (A11 lo menciona en su
decisión, pero no lo prueba).
- Si A11 **ya está integrada** (`ls server/src/main/kotlin/com/luminesway/infinityclinic/clinics/ClinicAccess.kt`):
  quita `signUp("ajeno@c.com")` del bucle de `nonOwnerCannotUpdateDeleteOrRestoreClinic` (la matriz ya cubre al ajeno)
  y no añadas casos de 403 clínico por tipo de personal.
- Si A11 **no** está integrada: deja el test como está; cuando A11 llegue, quien la integre quita el ajeno de aquí.
- Con A11, `PUT /clinics/{id}` de un miembro sigue dando 404 (lo resuelve `clinicScope` y `update` devuelve null al
  que no es dueño), así que las aserciones no cambian en ninguno de los dos órdenes.

- [ ] **Step 1: Write the four tests**

Common setup in a `private suspend fun ApplicationTestBuilder.clinicWithTeam()`:
- the owner `admin@c.com` creates `Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"), Branch(name = "Sur", address = "Av. 2")))`;
- adds `jefe@c.com` as `Role.BRANCH_HEAD` in Centro and `trabajador@c.com` as `Role.WORKER` in Centro (`StaffType.MEDICINA`);
- each one signs up with `signUp`;
- it returns the clients and the branch ids.

```kotlin
@Test fun nonOwnerCannotUpdateDeleteOrRestoreClinic() = testApplication {
    application { module(testDatabase()) }
    val t = clinicWithTeam()
    for (who in listOf(t.head, t.worker, signUp("ajeno@c.com"))) {
        assertEquals(HttpStatusCode.NotFound, who.put("/clinics/${t.id}") { contentType(ContentType.Application.Json); setBody(t.clinic.copy(name = "Hack")) }.status)
        assertEquals(HttpStatusCode.NotFound, who.delete("/clinics/${t.id}").status)
        assertEquals(HttpStatusCode.NotFound, who.post("/clinics/${t.id}/restore").status)
    }
    assertEquals("Norte", t.admin.get("/clinics").body<List<Clinic>>().single().name)
}

@Test fun branchHeadCannotManageAnotherBranch() = testApplication {
    // POST a WORKER in Sur → 403 with body ["NOT_ALLOWED"]
    // POST a BRANCH_HEAD in Centro → 403 ["NOT_ALLOWED"] (a head only adds workers)
    // the admin adds otro@c.com as WORKER in Sur; the head's PUT and DELETE on /members/otro@c.com → 404
    // the head's GET /members lists only Centro members (none with branchId == Sur)
}

@Test fun workerCannotSeeOrManageTeam() = testApplication {
    // the worker's GET /clinics/{id}/members → 403; POST of a WORKER in Centro → 403 ["NOT_ALLOWED"]
}

@Test fun removedMemberLosesAccess() = testApplication {
    // the admin creates a patient; the worker's GET /clinics/{id}/patients → 200
    // the admin does DELETE /clinics/{id}/members/trabajador@c.com → 200
    // with the same client: GET /clinics/{id}/patients → 404, GET .../patients/{doc}/consultations → 404
    // GET /clinics no longer includes the clinic
}
```

- [ ] **Step 2: Run them**

Run: `./gradlew :server:test --tests "com.luminesway.infinityclinic.ClinicAuthorizationTest"`
Expected: PASS. A test that fails is a real bug. Fix the route (one guard where every caller goes through), re-run, and
name the bug in the commit.

- [ ] **Step 3: Global verification** (command from the index). Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 4: Commit**

```bash
git add server/src/test/kotlin/com/luminesway/infinityclinic/ClinicAuthorizationTest.kt
git commit -m "Tests: clinics and team refuse whoever may not manage them (F12, R-21)"
```

---

### Task 2: Terminating a clinic that shares patients answers 409 instead of 500 (R-33)

**Files:**
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/clinics/ExportRoutes.kt:59-64` (`Termination`), `:106-114` (`terminate`), `:291-295` (ponytail comment), route `post("/terminate")`
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/clinics/ClinicDangerZone.kt` (show the new error)
- Modify: `composeResources/values/strings.xml` and `values-en/strings.xml` (key `clinic_terminate_shared_records`)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/ExportTest.kt`

**Interfaces:**
- Produces: `ExportService.Termination.SharedRecords` (a new `data object`). The route answers it with
  `409 listOf("SHARED_RECORDS")`. `NotExported` keeps answering `409 listOf("NOT_EXPORTED")`, so the app tells the
  two apart by the body.

- [ ] **Step 1: Write the test that reproduces it**

```kotlin
@Test fun terminateRefusesWhenAnotherClinicReferencesItsBranches() = testApplication {
    application { module(testDatabase()) }
    // same owner, two clinics with sharePatients = true: A (branch "Centro") and B
    // a patient of A; from B, a consultation on that patient whose row stores A's branchId
    //   (see how ConsultationRoutes picks branchId; if no path stores another clinic's branch, the test shows that
    //   and the task is closed as "not needed", keeping the test as a guard)
    // A: GET /export, then POST /terminate with TerminateRequest("A")
    assertEquals(HttpStatusCode.Conflict, response.status)
    assertEquals(listOf("SHARED_RECORDS"), response.body<List<String>>())
    // A is still listed and its patient still opens (200)
}
```

- [ ] **Step 2: Run it**

Run: `./gradlew :server:test --tests "*ExportTest.terminateRefusesWhenAnotherClinicReferencesItsBranches"`
Expected: FAIL, with `500 Internal Server Error` instead of 409.

- [ ] **Step 3: Implement**

In `terminate`, after the `NotExported` check and before `eraseClinic(id)`: if any row of `Consultations` has
`branchId inList <ids of A's branches>` and `clinicId neq id`, return `Termination.SharedRecords`. The comment above
`Branches.deleteWhere` in `eraseClinic` changes:
- `terminate` now checks first;
- a restore (C28) can still fail there and leaves the database as it was.

Keep the `ponytail:` comment for that restore path only.

- [ ] **Step 4: The app explains it**

In `ClinicDangerZone.kt`, a body `["SHARED_RECORDS"]` shows the text `clinic_terminate_shared_records`:
- es: «Otra clínica que comparte pacientes tiene registros en las sucursales de esta. No se puede terminar sola: deje de compartir pacientes o termine ambas.»
- en: «Another clinic that shares patients has records in this clinic's branches. It can't be terminated on its own: stop sharing patients or terminate both.»

UI protocol: `impeccable context --target .../ClinicDangerZone.kt`, read `craft-floor.md`, then
`impeccable clarify .../ClinicDangerZone.kt` on that text.

- [ ] **Step 5: Run it**

Run: `./gradlew :server:test --tests "*ExportTest*"`. Expected: PASS. Then run the global verification.

- [ ] **Step 6: Commit**

```bash
git add server/src/main/kotlin/com/luminesway/infinityclinic/clinics/ExportRoutes.kt server/src/test/kotlin/com/luminesway/infinityclinic/ExportTest.kt app/shared/src/commonMain
git commit -m "Terminating a clinic whose branches another sharing clinic uses answers 409, not 500 (F12, R-33)"
```

---

### Task 3: Shared components into `ui/`: `RoleTag`, `ProfileAvatar`, `FormSection`

**Files:**
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/ui/RoleTag.kt` (from `clinics/TeamUi.kt:80-102`)
- Create: `ui/ProfileAvatar.kt` (from `auth/ProfileScreen.kt:37-55`)
- Create: `ui/FormSection.kt` (from `clinics/ClinicUi.kt:286-302`, plus the private `Section` in `settings/SettingsScreen.kt:135-146`)
- Modify, every use:
  - `auth/ProfileScreen.kt:167,181,194,222,277,283`
  - `clinics/ClinicDangerZone.kt:53`
  - `clinics/ClinicUi.kt:388,422,447,497`
  - `clinics/TeamUi.kt:422`
  - `patients/MainScreen.kt:755,761,767`
  - `settings/SettingsScreen.kt:54,63,72,75,100`
- Modify: `DESIGN.md` (*Patterns*, the line "Shared components (`ui/`)")

**Interfaces:**
- Produces, `public`, in `com.luminesway.infinityclinic.ui`:
  - `@Composable fun RoleTag(role: Role, modifier: Modifier = Modifier)`
  - `@Composable fun ProfileAvatar(profile: Profile, size: Dp, modifier: Modifier = Modifier)`
  - `@Composable fun FormSection(title: StringResource, modifier: Modifier = Modifier, hint: StringResource? = null, divider: Boolean = true, content: @Composable () -> Unit)`

  `divider` replaces `first` (`first = true` → `divider = false`), with the same meaning and a name that says what it
  does. `modifier` goes on the root `Column`, which the current function lacks.

- [ ] **Step 1: Two `FormSection` styles or one?**

The settings `Section` has a 4dp gap between title and text, 12dp before the content, no hairline, and
`bodyMedium`. `FormSection` has 2dp, 16dp, a hairline and `bodySmall`. Run
`impeccable extract .../settings/SettingsScreen.kt` and `impeccable critique` on both screens, and decide:
- **(a)** Settings adopts `FormSection` with `divider = false`;
- **(b)** they stay as two components.

The plan recommends (a): one section rhythm per app (DESIGN.md: "Same form language as the clinic editor"). Show
the user the before/after captures of Settings before applying (a). If the user picks (b), `Section` stays private and
this task only moves `FormSection`.

- [ ] **Step 2: Move the code without changing it**

Cut and paste. Keep the current KDoc and complete it per CLAUDE.md: first sentence, when to use it, non-obvious
behaviour, and `@param` for `content`. Add one `@Preview` per file inside `ClinicTheme`:
- `RoleTag` with the three roles;
- `ProfileAvatar` with a photo and with initials;
- `FormSection` with and without a hint.

- [ ] **Step 3: Replace every use and remove the originals**

Run: `rg -n "fun RoleTag|fun ProfileAvatar|fun FormSection|private fun Section" app/shared/src`
Expected: only the three lines under `ui/`.

- [ ] **Step 4: Compile and test**

Run: the global verification. Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 5: Check by looking**

Take captures of Mi perfil, Equipo, Clinic form, the account menu and Settings, light and dark, at 1280×800.
Compare them with captures from before the task: they must be identical, or match option (a) in Settings. Then run
`impeccable polish` on `ui/RoleTag.kt`, `ui/ProfileAvatar.kt` and `ui/FormSection.kt`.

- [ ] **Step 6: DESIGN.md**

Add to the "Shared components (`ui/`)" list:
- `RoleTag` (role pill: administrator in `primaryContainer`, the rest in `secondaryContainer`);
- `ProfileAvatar` (photo or initials on a neutral circle; decorative);
- `FormSection` (titled form group with a hairline above it, more room above the title than below).

In the same task, also add what is already in `ui/` but missing from the list:
- `OverflowMenu` (⋮ with secondary and destructive actions; draws nothing without actions);
- `WithTooltip` / `KeyHint` / `ShortcutsDialog` (`ui/Hints.kt`: shortcut hints, hidden without a keyboard);
- `logoPainter` (`ui/Logo.kt`: the mark for the window and the header).

Confirm the real names with `rg -n "^fun |^@Composable" app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/ui/`.

- [ ] **Step 7: Commit**

```bash
git add app/shared/src/commonMain DESIGN.md
git commit -m "RoleTag, ProfileAvatar and FormSection move to ui/; DESIGN.md lists every shared component (F12)"
```

---

### Task 4: Yes/no dialogs use `ConfirmDialog`

**Files:**
- Review, each one: the 11 direct `AlertDialog(` calls outside `ui/`
  - `auth/CloseAccountDialog.kt:46`
  - `auth/ProfileScreen.kt:361`
  - `clinics/ClinicDangerZone.kt:111`
  - `clinics/TeamUi.kt:358`
  - `consultations/ConsentSection.kt:233`
  - `consultations/PrescriptionSection.kt:228`
  - `consultations/RestCertificateUi.kt:105`
  - `patients/PatientVersionsDialog.kt:75`
  - `settings/BackupSection.kt:100`
  - `sync/SyncUi.kt:132,165`
- Reuse: `ui/ConfirmDialog.kt:27` (`ConfirmDialog(title, body, confirmLabel, onConfirm, onDismiss, dismissLabel)`)

**Interfaces:**
- Consumes: `ConfirmDialog` as it is. **No parameters are added to it**: a dialog that needs fields, a list or three
  buttons isn't a yes/no and stays an `AlertDialog`.

- [ ] **Step 1: Classify**

For each call, write down in the PR description: «sí/no → ConfirmDialog» or «se queda: <motivo>». Valid reasons:
- it has a text field (password, clinic name);
- it shows a list or a table (versions, conflicts);
- it has more than two actions.

Expected, after reading them: `CloseAccountDialog` and the terminate dialog in `ClinicDangerZone` stay (they ask for a
password or a name), and so do `PatientVersionsDialog` and `SyncUi` (lists). Check the rest.

- [ ] **Step 2: Replace the yes/no ones**

`confirmLabel` is the current confirm text, and `onDismiss` keeps the current behaviour.

- [ ] **Step 3: Global verification.** Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 4: Check it**

Open each replaced dialog in the desktop app:
- Esc closes without confirming;
- a click outside closes without confirming;
- the confirm button is in `error` when the action is destructive.

Run `impeccable audit` on each changed file (keyboard focus and the dialog's role).

- [ ] **Step 5: Commit**

```bash
git add app/shared/src/commonMain
git commit -m "Plain yes/no dialogs use ConfirmDialog (F12)"
```

---

### Task 5: README and operations docs up to date

**Files:**
- Modify: `README.md`, from "> Status: early stage" to the end of "MVP scope", plus the *Architecture* table
- Modify: `docs/operacion/contingencia.md:47-49` (§3 step 3)
- Modify: `docs/operacion/incidentes.md:23` (step 2, «revoca tokens»)
- Link from `README.md` (only the ones that exist when this task runs; check with `ls docs/operacion/`):
  - `docs/operacion/requisitos-no-funcionales.md` (created by [A17](../../tareas/A17-requisitos-no-funcionales.md); A17
    Paso 5 already adds its line in *Non-functional requirements*: check it is there, don't add a second one);
  - `docs/operacion/monitorizacion.md` (created by [A12](../../tareas/A12-observabilidad.md), Paso 15);
  - the API compatibility rule of [A06](../../tareas/A06-version-minima-cliente.md) Paso 11 in *Architecture*: keep it as A06 wrote it.

**Interfaces:**
- Consumes (F1): the session revocation F1 delivers (see the *Interfaces* of its sessions task in
  [02-endurecer-servidor](2026-12-09-02-endurecer-servidor.md)).

- [ ] **Step 1: README**
  - Replace "Status: early stage…" with a table **Módulo | Estado | Dónde**. Built: patients, consultations,
    prescriptions, certificates, consents, team and roles R-21, access log, backups, sync, PDF and signature,
    export/termination, incidents. Planned: agenda (F8), patient record (F9), panel (F10). Each planned row links
    to its plan in `docs/superpowers/plans/`.
  - Remove `Appointment` and `Doctor` from the domain models in `core` (they don't exist), and "appointments" from
    what the server handles.
  - Remove "no delete endpoints". DELETE plus restore exist for clinics, patients and members.
  - Keep the reference sections (auth, clinics, backup, sync, signature), which are already accurate.
  - Add a short **Operations** list linking every file in `docs/operacion/`: `contingencia.md`, `incidentes.md` and,
    if they exist, `requisitos-no-funcionales.md` (A17) and `monitorizacion.md` (A12). If A17 or A12 isn't merged yet,
    leave it out and say so in the commit.
  - Sync: don't describe it as incremental. Today it compares full lists every 5 minutes; the incremental feed is
    [A09](../../tareas/A09-sync-incremental.md) (P3).
- [ ] **Step 2: contingencia.md §3**

Replace the italic text («Las consultas aún no existen…T19…») with the real procedure, in the document's own style:
- when creating the consultation, mark **«Transcrita de papel»**;
- enter the **date and, if known, the time** of the visit on paper (`attendedAt`; without a time it doesn't print 00:00, C26);
- the system keeps the transcription date as well (`createdAt`).
- [ ] **Step 3: incidentes.md step 2**

Write the exact way to revoke sessions with what F1 delivers. If F1 hasn't been merged yet, write «reiniciar el
servidor cierra todas las sesiones (las sesiones viven en memoria)» and leave an HTML comment `<!-- F1: reemplazar
por la revocación por cuenta -->`.
- [ ] **Step 4: Check links**

Run: `rg -n "\]\(" README.md docs/operacion/*.md`
Expected: every relative link points to a file that exists (`ls` on each path), and every file in `docs/operacion/`
is linked from `README.md`.

- [ ] **Step 5: Commit**

```bash
git add README.md docs/operacion/contingencia.md docs/operacion/incidentes.md
git commit -m "README and operations docs describe what the app does today (F12, R-25, R-26)"
```

---

### Task 6: incremental sync → sustituida por A09 / C35

**Sustituida (revisión A, 2026-12-09)** por [A09](../../tareas/A09-sync-incremental.md) (P3; disparador: una
pasada de más de 30 s, una clínica > 2.000 pacientes o > ~10 equipos sincronizando). Su bloque A (época de la base: restaurar un
respaldo no borra nada en el otro lado) es la tarea **C35** (P1) y va antes del primer escritorio repartido
(`docs/tareas/README.md`). Esta fase no hace nada de sync: no crees `2026-xx-xx-sync-incremental.md` ni la fila de
`docs/tareas/README.md` (A09 ya está en la tabla; su Paso D7 marca esta tarea como cubierta).

---

## Phase checklist

- [ ] Tasks 1–5 merged into `fase/F12-calidad`, global verification green.
- [ ] `rg -n "AlertDialog\(" app/shared/src/commonMain` shows only the dialogs Task 4 justified.
- [ ] `DESIGN.md` lists every public component in `ui/`. Compare with `rg -n "^fun [A-Z]" app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/ui/`.
