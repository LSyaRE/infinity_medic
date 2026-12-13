# F10 · Panel de inicio y reportes: plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** cambiar el «Dashboard» vacío por un panel de trabajo (mi agenda de hoy, avisos de permisos y métricas de la clínica) y dar a la administración los reportes del README §5 (citas por día y por profesional, tasa de inasistencia), con exportación CSV.

**Architecture:** los conteos se calculan en el servidor, en una sola ruta `GET /clinics/{id}/reports`. Devuelve **solo números y nombres de profesionales, nunca identificadores de pacientes**. Las cifras clínicas (consultas) solo llegan a la cadena sanitaria (R-21). La app pinta el panel con componentes del tema: `StatTile` en `ui/`, un gráfico de barras propio en Compose `Canvas` con una tabla equivalente debajo, y `AppointmentRow` de F8. No se añade ninguna librería de gráficos.

**Tech Stack:** Kotlin Multiplatform, Ktor + Exposed, Compose Multiplatform (Canvas), kotlinx-datetime.

**Spec:** [00-indice](2026-12-09-00-indice.md) (F10) · `README.md` §5 («Basic reports: appointments per day, per doctor, no-show rate») · R-21, R-22, R-40, R-50 en `docs/legal/requisitos-producto.md` · la skill `dataviz` (forma, color y accesibilidad de gráficos).

## Global Constraints

- Todas las de [00-indice § Global Constraints](2026-12-09-00-indice.md#global-constraints-valen-en-todas-las-fases), más el protocolo de impeccable para cada tarea de UI.
- **Depende de F8** (tablas `Appointments`, `AppointmentRow`, `AgendaApi`). No empieces sin F8 integrada.
- **R-21:** el reporte no lleva documentos, nombres de pacientes ni diagnósticos. `consultations` es `null` para quien no tiene `seesClinical`.
- **Alcance por rol:**

| Rol | Reportes | Panel |
|---|---|---|
| `ADMIN` | Toda la clínica | Métricas, avisos de permisos, mi agenda |
| `BRANCH_HEAD` | Su sucursal | Métricas de su sucursal, mi agenda |
| `WORKER` | `403` | Solo mi agenda de hoy |

- **R-22:** descargar el CSV deja una línea `EXPORT` con documento `""` (línea de toda la clínica). Ver el panel no deja línea: no abre ningún registro.
- **Días:** cada consulta o cita cuenta en el día local de **su sucursal** (`branchZone(row)`, Galápagos UTC-6). Las citas ya guardan la hora local (F8). Las consultas se convierten desde `attendedAt`.
- **Rango:** `from` ≤ `to`, como máximo **366 días**; si no, `400 RANGE_INVALID`. Por defecto en la app: los últimos 30 días.
- **Tasa de inasistencia** = `noShow / (completed + noShow)`. Es `null` cuando el denominador es 0; la app muestra «—», nunca 0 %.
- **Gráficos** (skill `dataviz`): barras para conteos por día, tabla para «por profesional», colores de `MaterialTheme.colorScheme` (`primary` para completadas, `error` solo para inasistencias, `outlineVariant` para la rejilla), cada barra con su valor accesible y la tabla equivalente siempre visible.
- **Sin aviso duplicado:** `IncidentNotice` ya aparece bajo la cabecera en todas las páginas (`MainScreen.kt:409`), así que el panel no repite los incidentes.

## Review Focus

1. **Clínica nueva sin datos** → todo en 0, la tasa de inasistencia «—», el gráfico muestra su estado vacío y nada falla. Test: `ReportRoutesTest.emptyClinicReportsZerosAndNoRate` (Task 2) y `ReportTest.noShowRateIsNullWithoutFinishedAppointments` (Task 1).
2. **Consulta a las 23:30 en Galápagos** → cuenta en ese día, no en el siguiente. Test: `ReportRoutesTest.galapagosConsultationCountsOnItsLocalDay` (Task 2).
3. **Un paciente catastrófico, o cualquier paciente** → su documento y su nombre no aparecen en el JSON ni en el CSV. Test: `ReportRoutesTest.reportCarriesNoPatientIdentifiers` (Task 2).
4. **Rango invertido o de más de un año** → `400 RANGE_INVALID` y no se calcula nada. Test: `ReportTest.rangeChecks` (Task 1) y `ReportRoutesTest.badRangeIsRejected` (Task 2).
5. **La recepción pide el reporte o el CSV** → un `WORKER` recibe `403`; un jefe de sucursal ve solo su sucursal y `consultations == null` si no es de la cadena sanitaria. Test: `ReportRoutesTest.scopeFollowsRole` (Task 2).

---

### Task 1: Modelo del reporte en `core`

**Files:**
- Create: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/reports/Report.kt`
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/reports/ReportTest.kt`

**Interfaces:**
- Produces:
  - `@Serializable data class DayCount(val date: LocalDate, val scheduled: Int = 0, val completed: Int = 0, val cancelled: Int = 0, val noShow: Int = 0)` (`scheduled` counts the ones still open: `SCHEDULED`, `CONFIRMED` and `IN_PROGRESS`)
  - `@Serializable data class ProfessionalCount(val email: String, val name: String? = null, val total: Int, val completed: Int, val noShow: Int)` with `val noShowRate: Double?`
  - `@Serializable data class ClinicReport(val from: LocalDate, val to: LocalDate, val branchId: Long? = null, val patientsRegistered: Int, val consultations: Int?, val days: List<DayCount>, val professionals: List<ProfessionalCount>)` with `val noShowRate: Double?` (over the whole range) and `val totalAppointments: Int`
  - `const val MAX_REPORT_DAYS = 366`
  - `enum class ReportError { RANGE_INVALID }`
  - `fun reportRangeErrors(from: LocalDate, to: LocalDate): Set<ReportError>`
  - `fun noShowRate(completed: Int, noShow: Int): Double?`
  - `fun ClinicReport.toCsv(): String` (UTF-8 with a BOM so Excel opens accents correctly; `;` as separator, as Spanish-locale Excel expects; a first block with the totals, then one row per day, then one per professional; Spanish headers fixed in code, because the CSV is a document and not UI)

- [ ] **Step 1: Write the failing tests**

```kotlin
class ReportTest {
    @Test fun noShowRateIsNullWithoutFinishedAppointments() {
        assertNull(noShowRate(0, 0))
        assertEquals(0.25, noShowRate(3, 1))
    }

    @Test fun rangeChecks() {
        val d = LocalDate(2027, 1, 10)
        assertEquals(emptySet(), reportRangeErrors(d, d))
        assertEquals(setOf(ReportError.RANGE_INVALID), reportRangeErrors(d, d.minus(1, DateTimeUnit.DAY)))
        assertEquals(setOf(ReportError.RANGE_INVALID), reportRangeErrors(d, d.plus(366, DateTimeUnit.DAY)))
        assertEquals(emptySet(), reportRangeErrors(d, d.plus(365, DateTimeUnit.DAY)))
    }

    @Test fun csvHasBomTotalsDaysAndProfessionals() {
        val r = ClinicReport(LocalDate(2027, 1, 4), LocalDate(2027, 1, 4), null, 2, 5,
            listOf(DayCount(LocalDate(2027, 1, 4), completed = 3, noShow = 1)), listOf(ProfessionalCount("a@c.com", "Dra. Ruiz", 4, 3, 1)))
        val csv = r.toCsv()
        assertTrue(csv.startsWith("\uFEFF"))
        assertContains(csv, "2027-01-04;0;3;0;1")
        assertContains(csv, "Dra. Ruiz;4;3;1;25%")
    }

    @Test fun csvLeavesConsultationsOutWhenNull() =
        assertFalse(ClinicReport(LocalDate(2027, 1, 4), LocalDate(2027, 1, 4), null, 0, null, emptyList(), emptyList()).toCsv().contains("Consultas"))
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:jvmTest --tests "*ReportTest*"`
Expected: FAIL (`Unresolved reference: noShowRate`).

- [ ] **Step 3: Implement `Report.kt`.** The rate in the CSV is rounded to a whole number (`25%`), and an empty rate is written as `—`.
- [ ] **Step 4: Run them to see them pass**

Run: `./gradlew :core:jvmTest --tests "*ReportTest*"`
Expected: PASS (4 tests).

- [ ] **Step 5: Commit**

```bash
git add core/src/commonMain/kotlin/com/luminesway/infinityclinic/reports/Report.kt core/src/commonTest/kotlin/com/luminesway/infinityclinic/reports/ReportTest.kt
git commit -m "Reports: counts, no-show rate and CSV in core (F10, R-21)"
```

### Task 2: Ruta de reportes en el servidor

**Files:**
- Create: `server/src/main/kotlin/com/luminesway/infinityclinic/reports/ReportRoutes.kt`
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt` (`reportRoutes(ReportService(db), ClinicService(db))`)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/ReportRoutesTest.kt`

**Interfaces:**
- Consumes: Task 1; F8 tables `Appointments`; `Patients.createdAt`/`Patients.branchId`; `Consultations.attendedAt`/`Consultations.branchId`; `branchZone(row)`; `logAccess`; `ClinicService.get`.
- Produces:
  - `class ReportService(db: Database)` with `fun report(clinic: Clinic, from: LocalDate, to: LocalDate): ClinicReport` (branch head → `branchId = clinic.myBranchId` and only rows of that branch; `consultations = null` if `!clinic.seesClinical`; `days` has one entry per day of the range, even with zeros, so the chart doesn't skip days) and `fun csv(clinic: Clinic, from: LocalDate, to: LocalDate, by: String): String` (the same report, `toCsv()`, and `logAccess(by, clinic.id, "", AccessAction.EXPORT)` in the same transaction).
  - Routes: `GET /clinics/{id}/reports?from=yyyy-mm-dd&to=yyyy-mm-dd` → 200 `ClinicReport`. `GET /clinics/{id}/reports.csv?from&to` → 200 `text/csv; charset=utf-8`, with `Content-Disposition: attachment; filename="reporte-<from>-<to>.csv"` (no identifiers, R-40). Either one answers 400 `["RANGE_INVALID"]` for a bad range, 403 for a `WORKER`, and 404 for a clinic the account is not in.

- [ ] **Step 1: Write the failing tests** (each asserts what its comment says)

```kotlin
class ReportRoutesTest {
    @Test fun emptyClinicReportsZerosAndNoRate() = testApplication { /* new clinic → patientsRegistered 0, totalAppointments 0, noShowRate null, days.size == range length */ }
    @Test fun countsPerDayAndPerProfessional() = testApplication {
        // 2 appointments for doc A on Monday: one COMPLETED, one NO_SHOW; 1 for doc B CANCELLED → days[Monday] (0,1,1,1);
        // professionals A total 2 completed 1 noShow 1 rate 0.5; B total 1
    }
    @Test fun galapagosConsultationCountsOnItsLocalDay() {
        // service-level: Galápagos branch, consultation attendedAt = 2027-01-05T05:30Z → counted on 2027-01-04
    }
    @Test fun reportCarriesNoPatientIdentifiers() = testApplication {
        // catastrophic patient "1700000001" with an appointment → JSON and CSV bodies don't contain "1700000001" nor the patient's names
    }
    @Test fun badRangeIsRejected() = testApplication { /* from > to → 400 body contains RANGE_INVALID; 400 days → 400 */ }
    @Test fun scopeFollowsRole() = testApplication {
        // WORKER (RECEPCION) → 403 on both routes; BRANCH_HEAD with RECEPCION of branch 2 → branchId == 2, counts only branch 2,
        // consultations == null; ADMIN MEDICINA → branchId null, consultations == count
    }
    @Test fun csvDownloadIsLoggedAsExport() = testApplication { /* GET reports.csv → access log has EXPORT with document "" by the admin */ }
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :server:test --tests "*ReportRoutesTest*"`
Expected: FAIL (404 on `/clinics/1/reports`).

- [ ] **Step 3: Implement.** Count appointments by grouping on the date part of `Appointments.start` (`substr(start, 1, 10)` or in Kotlin: the range is at most 366 days per clinic). Count consultations without the `replacesId` corrections (a correction is not a new visit): `Consultations.replacesId.isNull()` and the id is not replaced; equivalently, count the originals, those with `replacesId == null`. Count patients with `deletedAt` null whose `createdAt` falls in the range, in the zone of their branch.

  `// ponytail: counted in Kotlin over the range's rows; move to SQL GROUP BY if a clinic passes ~100k appointments a year.`

- [ ] **Step 4: Run them to see them pass, then the whole server**

Run: `./gradlew :server:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add server/src/main/kotlin/com/luminesway/infinityclinic/reports/ReportRoutes.kt server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt server/src/test/kotlin/com/luminesway/infinityclinic/ReportRoutesTest.kt
git commit -m "Reports: per-day and per-professional counts and CSV export, without patient identifiers (F10, R-21, R-22)"
```

### Task 3: Diseño del panel con impeccable (sin código)

**Files:**
- Create: `docs/superpowers/designs/F10-panel.md`

- [ ] **Step 1:** Run `C:/Users/jonas/.claude/skills/impeccable/scripts/impeccable context --target app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/MainScreen.kt`.
- [ ] **Step 2:** Run `impeccable shape dashboard` in **Operate** mode, and read the `dataviz` skill before deciding the chart. The design defines:
  - The panel for each role (the Global Constraints table).
  - The order: mi agenda de hoy (with `AppointmentRow`) → avisos de permisos ACESS (`permitNeedsRenewal`, admin only; a persistent card that **replaces** the snackbar from `MainScreen.kt:176-180`) → `StatTile`s (pacientes nuevos, consultas, citas, inasistencia) → citas por día (bars) → por profesional (table).
  - The date range selector (two `DateField`s plus shortcuts «7 días», «30 días», «Este mes»).
  - The empty, loading and error states.
  - The «Descargar CSV» action.
  - The behavior at a phone's width.
  - The exact copy in es/en.
- [ ] **Step 3:** Save it in `docs/superpowers/designs/F10-panel.md` and **ask the user to approve it**.
- [ ] **Step 4: Commit**

```bash
git add docs/superpowers/designs/F10-panel.md
git commit -m "Design: home dashboard and reports (F10)"
```

### Task 4: Componentes `StatTile` y gráfico de barras

**Files:**
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/ui/StatTile.kt` (KDoc + `@Preview`; used 4 times on the panel)
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/dashboard/DailyBars.kt` (`internal`: only the panel uses it)
- Modify: `DESIGN.md` (*Patterns*: one line for `StatTile`; a short «Charts» note with the colors listed under Global Constraints)
- Test: `app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/DashboardTest.kt`

**Interfaces:**
- Produces:
  - `@Composable fun StatTile(label: String, value: String, modifier: Modifier = Modifier, supporting: String? = null)`. The `value` is already formatted; «—» means no data.
  - `internal fun barHeights(days: List<DayCount>, maxHeight: Float): List<Float>` (proportional to the day's total, 0 for an empty day; when every day is empty, all 0 with no division by zero).
  - `internal fun formatRate(rate: Double?): String` («—» for null, otherwise a whole percentage).
  - `@Composable internal fun DailyBars(days: List<DayCount>, modifier: Modifier = Modifier)`: `Canvas` with stacked bars (completed / open / no-show), plus `Modifier.semantics { contentDescription = … }` summing up the range. With no data at all, it shows `EmptyState`.

- [ ] **Step 1: Write the failing tests**

```kotlin
class DashboardTest {
    @Test fun barsAreProportionalAndEmptyDaysAreZero() =
        assertEquals(listOf(100f, 50f, 0f), barHeights(listOf(day(total = 4), day(total = 2), day(total = 0)), 100f))
    @Test fun allEmptyDaysDoNotDivideByZero() = assertEquals(listOf(0f, 0f), barHeights(listOf(day(0), day(0)), 100f))
    @Test fun rateFormatting() { assertEquals("—", formatRate(null)); assertEquals("25 %", formatRate(0.25)) }
}
```

  (`day(total)` is a local helper that builds a `DayCount` whose `completed` equals `total`.)

- [ ] **Step 2: Run them to see them fail.** Run: `./gradlew :app:shared:jvmTest --tests "*DashboardTest*"` → FAIL.
- [ ] **Step 3: Read `C:/Users/jonas/.claude/skills/impeccable/reference/craft-floor.md`** and the `dataviz` skill, then implement it as `F10-panel.md` says. Colors come only from `MaterialTheme.colorScheme`.
- [ ] **Step 4: Run them to see them pass.** Run: `./gradlew :app:shared:jvmTest --tests "*DashboardTest*" :app:shared:compileKotlinWasmJs` → `BUILD SUCCESSFUL`.
- [ ] **Step 5: impeccable:** `audit` on `StatTile.kt` and `DailyBars.kt` (check contrast in light and dark, and that the screen reader reads the summary).
- [ ] **Step 6: Commit**

```bash
git add app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/ui/StatTile.kt app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/dashboard/DailyBars.kt DESIGN.md app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/DashboardTest.kt
git commit -m "Dashboard: StatTile component and accessible daily bars from the theme (F10)"
```

### Task 5: Pantalla del panel

**Files:**
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/dashboard/DashboardScreen.kt`
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/dashboard/ReportApi.kt`
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/MainScreen.kt`:
  - `:507-508`: when `destination == Destination.DASHBOARD` and there is no patient, show `DashboardScreen` instead of `NoPatientSelected`.
  - `:176-180`: remove the permit snackbar; the panel shows it now.
  - `:218`: no primary action on DASHBOARD.
- Modify: `app/shared/src/commonMain/composeResources/values/strings.xml`, `values-en/strings.xml`
- Test: `app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/DashboardTest.kt`

**Interfaces:**
- Consumes: Task 2 routes; Task 4 components; F8 `AgendaApi.appointments(token, clinicId, today, today, professional = me)` and `AppointmentRow`; `Branch.permitNeedsRenewal(today)`; `saveFile`/`FileSaver` (as `exportPatient` does in `MainScreen`).
- Produces:
  - `class ReportApi(server: () -> String = { currentServerUrl }, client: HttpClient = defaultHttpClient)` with `suspend fun report(token: String, clinicId: Long, from: LocalDate, to: LocalDate): ApiResult<ClinicReport>` and `suspend fun csv(token: String, clinicId: Long, from: LocalDate, to: LocalDate): ApiResult<ByteArray>`.
  - `internal fun dashboardSections(clinic: Clinic, today: LocalDate): List<DashboardSection>`, with `enum class DashboardSection { MY_DAY, PERMITS, METRICS }` (WORKER → `[MY_DAY]`; admin with a permit expiring → `[MY_DAY, PERMITS, METRICS]`; `MY_DAY` only if `myStaffType.attendsPatients`, and for reception their branch's agenda for the day).
  - `@Composable fun DashboardScreen(token: String, clinic: Clinic, me: String, snackbar: SnackbarHostState, onSessionExpired: () -> Unit, onOpenAppointment: (Appointment) -> Unit, modifier: Modifier = Modifier)`.

- [ ] **Step 1: Write the failing tests** `workerSeesOnlyTheirDay`, `adminWithExpiringPermitSeesPermits` and `receptionHeadSeesMetricsButNotMyDay` on `dashboardSections`.
- [ ] **Step 2: Run them to see them fail.** Run: `./gradlew :app:shared:jvmTest --tests "*DashboardTest*"` → FAIL.
- [ ] **Step 3: Read `craft-floor.md`**, then implement as the design says. Changing the range reloads the report. A `403` (old role) shows only `MY_DAY`. The CSV is saved with the name the server sent. `onOpenAppointment` opens the agenda on that day (F8).
- [ ] **Step 4: Run the global command**

Run: `./gradlew :core:jvmTest :server:test :app:shared:jvmTest :app:desktopApp:test :app:shared:compileKotlinWasmJs`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 5: impeccable:** `critique` + `audit` on `DashboardScreen.kt`, then `clarify` (empty and error copy), then `polish`. Take screenshots in light and dark, at 1280×800 and at 390 px, for an admin with data, an empty clinic and a receptionist.
- [ ] **Step 6: Commit**

```bash
git add app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/dashboard/ app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/MainScreen.kt app/shared/src/commonMain/composeResources app/shared/src/commonTest
git commit -m "Dashboard: my day, ACESS permit warnings and clinic metrics replace the empty home (F10, R-50, R-21)"
```

### Task 6: README

**Files:**
- Modify: `README.md` (§5 «Basic reports» marked as done; the reference part explains what each role sees and that the CSV carries no patient data)

- [ ] **Step 1:** Write the changes.
- [ ] **Step 2: Commit**

```bash
git add README.md
git commit -m "Docs: dashboard and reports in the README (F10)"
```

---

## Self-review (hecha al escribir el plan)

- Cobertura del pedido: mi agenda de hoy (T5), pacientes de la semana / consultas / citas por día y por profesional / inasistencia (T1–T2, T4–T5), avisos de permisos (T5), incidentes (ya cubiertos por `IncidentNotice`, decisión explícita), CSV registrado como EXPORT (T2), gráficos sin librería nueva (T4).
- Tipos: `ClinicReport`, `DayCount` y `ProfessionalCount` de T1 se usan igual en T2, T4 y T5. `AppointmentRow` y `AgendaApi` vienen de F8.
