# F8 · Agenda y citas: plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** que una clínica pueda definir los horarios de sus profesionales, reservar citas por disponibilidad real, llevar cada cita por sus estados y verla en una agenda diaria o semanal. Son los puntos 3 y 4 del MVP del README.

**Architecture:** el dominio puro va en `core/.../agenda/`: modelos, validación, transiciones de estado y cálculo de huecos libres, todo testeado sin servidor. El servidor guarda horarios, bloqueos, citas y un historial de eventos de solo inserción, y garantiza en una transacción que no haya dos citas en el mismo hueco. La app añade un destino `AGENDA`, un editor de horario por miembro, un diálogo de reserva y la sección *Citas* de la ficha. Las horas se guardan como **hora local de la sucursal** (`LocalDateTime`, texto ISO), así que no hace falta conversión de zonas en `core`. «Ahora» lo calcula el servidor con `branchZone(...)` (Galápagos UTC-6).

**Tech Stack:** Kotlin Multiplatform, kotlinx-datetime, kotlinx-serialization, Ktor server + Exposed (SQLite), Compose Multiplatform.

**Spec:** [00-indice](2026-12-09-00-indice.md) (F8) · `README.md` §2, §3 y MVP 3–4 · `docs/legal/requisitos-producto.md` (R-08, R-21, R-22, R-33, R-46).

## Global Constraints

- Todas las de [00-indice § Global Constraints](2026-12-09-00-indice.md#global-constraints-valen-en-todas-las-fases), más el protocolo de impeccable para cada tarea de UI.
- **La cita es un dato administrativo, no un registro clínico.** No se le aplica R-12 a la fila, pero **cada cambio de estado o de hora queda en `appointment_events`, de solo inserción, con quién y cuándo** (trazabilidad). Una cita no se borra nunca: se cancela con motivo.
- **R-21 (D7):** la cita lleva solo `note`, un texto corto **no clínico** (máximo `MAX_APPOINTMENT_NOTE = 120`). El motivo clínico va en la consulta. La etiqueta del campo dice «Nota para recepción (sin datos clínicos)».
- **R-08:** la cita muestra al paciente por `PatientSummary.displayLabel`, y el servidor envía solo esa etiqueta (`patientLabel`), nunca el nombre de un paciente catastrófico.
- **R-22:** reservar, reprogramar o cambiar el estado de una cita deja una línea `AccessAction.SCHEDULE` con el documento del paciente. Listar las citas **de un paciente** (sección *Citas*) deja una línea `READ`. La agenda del día no registra por paciente, igual que la lista de pacientes hoy (F6 lo revisa).
- **R-46:** en esta fase no hay recordatorios al paciente. Cuando existan (F13, correo), solo dirán fecha, hora, sucursal y profesional, nunca el motivo ni datos clínicos.
- **R-33:** las citas y sus eventos van en la exportación de la clínica y se borran en `eraseClinic`.
- Duración por defecto de un hueco: **20 min** (D6), configurable en cada franja de horario.
- Estados y transiciones, exactamente estos:

| Desde | Puede pasar a |
|---|---|
| `SCHEDULED` | `CONFIRMED`, `IN_PROGRESS`, `CANCELLED`, `NO_SHOW` |
| `CONFIRMED` | `IN_PROGRESS`, `CANCELLED`, `NO_SHOW` |
| `IN_PROGRESS` | `COMPLETED` |
| `COMPLETED`, `CANCELLED`, `NO_SHOW` | — (finales) |

  `NO_SHOW` solo cuando ya pasó la hora de inicio. `CANCELLED` exige `reason` (no en blanco, máximo 200). Reprogramar solo se puede desde `SCHEDULED` o `CONFIRMED`, y la cita vuelve a `SCHEDULED`.

- **Permisos:**

| Quién | Ve | Reserva / confirma / cancela / no asistió | Inicia / completa | Edita horarios |
|---|---|---|---|---|
| `ADMIN` | Toda la clínica | Sí | Solo si es el profesional de la cita | De cualquiera |
| `BRANCH_HEAD` | Su sucursal | Sí, en su sucursal | Solo si es el profesional de la cita | De los miembros de su sucursal |
| `WORKER` con `RECEPCION`/`ADMINISTRACION` | Su sucursal | Sí, en su sucursal | No | No |
| `WORKER` de la cadena sanitaria | **Solo sus citas** | Las suyas | Las suyas | El suyo |

## Review Focus

1. **Dos recepcionistas reservan el mismo hueco a la vez** → la segunda recibe `409` y la cita no se duplica. Test: `AppointmentRoutesTest.doubleBookingIsRefused` (Task 5).
2. **Sucursal de Galápagos cerca de medianoche** → «hoy» y «ya pasó la hora» se calculan en UTC-6, no con la hora del servidor. Test: `AppointmentRoutesTest.galapagosNowUsesItsOwnZone` (Task 5) y `AvailabilityTest.pastSlotsAreNotOffered` (Task 3).
3. **Cancelar libera el hueco** → se puede reservar otra vez a esa hora. Test: `AvailabilityTest.cancelledAppointmentsFreeTheirSlot` (Task 3) y `AppointmentRoutesTest.cancelledSlotCanBeBookedAgain` (Task 5).
4. **Un profesional que salió del equipo o un paciente borrado** → sus citas futuras siguen listadas (para avisar al paciente), pero no se pueden crear citas nuevas para ellos. Test: `AppointmentRoutesTest.removedMemberOrDeletedPatientCannotBeBooked` (Task 5).
5. **Reserva fuera del horario, en un bloqueo o con una duración que no encaja** → `400 SLOT_UNAVAILABLE`, sin escribir nada. Test: `AvailabilityTest.blockedAndOutOfHoursSlotsAreNotFree` (Task 3) y `AppointmentRoutesTest.outOfHoursBookingIsRejected` (Task 5).

---

## Parte A · Dominio en `core`

### Task 1: Horarios, bloqueos y especialidades

**Files:**
- Create: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/Schedule.kt`
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/agenda/ScheduleTest.kt`

**Interfaces:**
- Consumes: `StaffType` (`clinics/Clinic.kt`), `cleanName` (`patients/Patient.kt`).
- Produces:
  - `@Serializable data class Specialty(val id: Long = 0, val name: String)`
  - `@Serializable data class WorkingHours(val branchId: Long, val day: DayOfWeek, val start: LocalTime, val end: LocalTime, val slotMinutes: Int = DEFAULT_SLOT_MINUTES, val specialtyId: Long? = null)`
  - `@Serializable data class ScheduleBlock(val id: Long = 0, val from: LocalDateTime, val to: LocalDateTime, val reason: String? = null)` (vacaciones o ausencias; `reason` es administrativo, máximo 80)
  - `@Serializable data class ProfessionalSchedule(val email: String, val hours: List<WorkingHours> = emptyList(), val blocks: List<ScheduleBlock> = emptyList(), val name: String? = null, val staffType: StaffType? = null)` (`name` y `staffType` los rellena el servidor)
  - `const val DEFAULT_SLOT_MINUTES = 20`, `const val MAX_APPOINTMENT_NOTE = 120`
  - `val StaffType.attendsPatients: Boolean` (true para MEDICINA, ODONTOLOGIA, PSICOLOGIA, OBSTETRICIA, ENFERMERIA, TRABAJO_SOCIAL)
  - `enum class ScheduleError { HOURS_INVALID, SLOT_INVALID, HOURS_OVERLAP, BLOCK_INVALID, REASON_TOO_LONG, SPECIALTY_NAME_REQUIRED, SPECIALTY_NAME_TOO_LONG }`
  - `fun ProfessionalSchedule.validate(branchIds: Set<Long>): Set<ScheduleError>`
  - `fun Specialty.validate(): Set<ScheduleError>`

- [ ] **Step 1: Write the failing tests**

```kotlin
class ScheduleTest {
    private val mon = WorkingHours(1, DayOfWeek.MONDAY, LocalTime(8, 0), LocalTime(12, 0))

    @Test fun validScheduleHasNoErrors() =
        assertEquals(emptySet(), ProfessionalSchedule("a@b.c", listOf(mon)).validate(setOf(1)))

    @Test fun endMustBeAfterStartAndBranchMustExist() {
        assertEquals(setOf(ScheduleError.HOURS_INVALID), ProfessionalSchedule("a@b.c", listOf(mon.copy(end = LocalTime(8, 0)))).validate(setOf(1)))
        assertEquals(setOf(ScheduleError.HOURS_INVALID), ProfessionalSchedule("a@b.c", listOf(mon)).validate(setOf(2)))
    }

    @Test fun slotMustFitBetween5And240Minutes() {
        assertEquals(setOf(ScheduleError.SLOT_INVALID), ProfessionalSchedule("a@b.c", listOf(mon.copy(slotMinutes = 4))).validate(setOf(1)))
        assertEquals(setOf(ScheduleError.SLOT_INVALID), ProfessionalSchedule("a@b.c", listOf(mon.copy(slotMinutes = 241))).validate(setOf(1)))
    }

    @Test fun sameDayRangesMayNotOverlapEvenAcrossBranches() {
        val other = WorkingHours(2, DayOfWeek.MONDAY, LocalTime(11, 0), LocalTime(14, 0))
        assertEquals(setOf(ScheduleError.HOURS_OVERLAP), ProfessionalSchedule("a@b.c", listOf(mon, other)).validate(setOf(1, 2)))
    }

    @Test fun blockNeedsFromBeforeTo() {
        val block = ScheduleBlock(from = LocalDateTime(2027, 1, 5, 10, 0), to = LocalDateTime(2027, 1, 5, 9, 0))
        assertEquals(setOf(ScheduleError.BLOCK_INVALID), ProfessionalSchedule("a@b.c", blocks = listOf(block)).validate(setOf(1)))
    }

    @Test fun onlyTheHealthChainAttendsPatients() {
        assertTrue(StaffType.MEDICINA.attendsPatients)
        assertFalse(StaffType.RECEPCION.attendsPatients)
        assertFalse(StaffType.ESTADISTICA.attendsPatients)
    }
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:jvmTest --tests "*ScheduleTest*"`
Expected: FAIL. The build doesn't compile: `Unresolved reference: WorkingHours`.

- [ ] **Step 3: Implement `Schedule.kt`** with the interfaces above. A specialty name is cleaned with `cleanName` and is at most `MAX_CLINIC_NAME`. Rules for `slotMinutes`: within `5..240`, and `(end - start)` must be at least one slot long.

- [ ] **Step 4: Run them to see them pass**

Run: `./gradlew :core:jvmTest --tests "*ScheduleTest*"`
Expected: PASS (6 tests).

- [ ] **Step 5: Commit**

```bash
git add core/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/Schedule.kt core/src/commonTest/kotlin/com/luminesway/infinityclinic/agenda/ScheduleTest.kt
git commit -m "Agenda: professionals' working hours, blocks and specialties in core (F8)"
```

### Task 2: La cita y sus estados

**Files:**
- Create: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/Appointment.kt`
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/audit/AccessLog.kt:14` (add `SCHEDULE` at the end of `AccessAction`; the hash uses `action.name`, so old lines keep their hash)
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/agenda/AppointmentTest.kt`

**Interfaces:**
- Produces:
  - `@Serializable enum class AppointmentStatus { SCHEDULED, CONFIRMED, IN_PROGRESS, COMPLETED, CANCELLED, NO_SHOW }` with `val isFinal: Boolean`
  - `fun AppointmentStatus.canBecome(next: AppointmentStatus): Boolean` (the Global Constraints table)
  - `@Serializable data class Appointment(val branchId: Long, val document: String, val professionalEmail: String, val start: LocalDateTime, val end: LocalDateTime, val note: String? = null, val specialtyId: Long? = null, val status: AppointmentStatus = SCHEDULED, val cancelReason: String? = null, val id: Long = 0, val clinicId: Long = 0, val createdBy: String = "", val createdAt: Long = 0, val patientLabel: String? = null, val professionalName: String? = null)`. The server ignores and fills `status`, `id`, `clinicId`, `createdBy`, `createdAt`, `patientLabel` and `professionalName` when they are sent.
  - `@Serializable data class StatusChange(val status: AppointmentStatus, val reason: String? = null)`
  - `@Serializable data class Reschedule(val start: LocalDateTime, val end: LocalDateTime)`
  - `@Serializable data class AppointmentEvent(val at: Long, val by: String, val from: AppointmentStatus?, val to: AppointmentStatus, val oldStart: LocalDateTime? = null, val oldEnd: LocalDateTime? = null, val reason: String? = null)`
  - `enum class AppointmentError { TIMES_INVALID, NOTE_TOO_LONG, SLOT_UNAVAILABLE, TRANSITION_NOT_ALLOWED, REASON_REQUIRED, NOT_YET_STARTED, NOT_ALLOWED, PATIENT_NOT_FOUND, PROFESSIONAL_NOT_FOUND }`
  - `fun Appointment.validate(): Set<AppointmentError>` (shape only: `end > start`, the same day, note ≤ `MAX_APPOINTMENT_NOTE`)
  - `fun Appointment.checkChange(change: StatusChange, now: LocalDateTime): Set<AppointmentError>`
  - `fun Appointment.overlaps(other: Appointment): Boolean` (half-open intervals `[start, end)`; a `CANCELLED` appointment overlaps nothing)

- [ ] **Step 1: Write the failing tests**

```kotlin
class AppointmentTest {
    private val at10 = Appointment(1, "1700000001", "doc@c.com", LocalDateTime(2027, 1, 4, 10, 0), LocalDateTime(2027, 1, 4, 10, 20))

    @Test fun transitionsFollowTheTable() {
        assertTrue(AppointmentStatus.SCHEDULED.canBecome(AppointmentStatus.CONFIRMED))
        assertTrue(AppointmentStatus.CONFIRMED.canBecome(AppointmentStatus.IN_PROGRESS))
        assertTrue(AppointmentStatus.IN_PROGRESS.canBecome(AppointmentStatus.COMPLETED))
        assertFalse(AppointmentStatus.COMPLETED.canBecome(AppointmentStatus.CANCELLED))
        assertFalse(AppointmentStatus.IN_PROGRESS.canBecome(AppointmentStatus.CANCELLED))
        assertFalse(AppointmentStatus.CANCELLED.canBecome(AppointmentStatus.SCHEDULED))
    }

    @Test fun cancelNeedsAReason() =
        assertEquals(setOf(AppointmentError.REASON_REQUIRED), at10.checkChange(StatusChange(AppointmentStatus.CANCELLED, " "), at10.start))

    @Test fun noShowOnlyAfterTheStart() {
        assertEquals(setOf(AppointmentError.NOT_YET_STARTED), at10.checkChange(StatusChange(AppointmentStatus.NO_SHOW), LocalDateTime(2027, 1, 4, 9, 59)))
        assertEquals(emptySet(), at10.checkChange(StatusChange(AppointmentStatus.NO_SHOW), at10.start))
    }

    @Test fun touchingAppointmentsDoNotOverlapAndCancelledOnesNever() {
        val at1020 = at10.copy(start = at10.end, end = LocalDateTime(2027, 1, 4, 10, 40))
        assertFalse(at10.overlaps(at1020))
        assertTrue(at10.overlaps(at10.copy(start = LocalDateTime(2027, 1, 4, 10, 10), end = LocalDateTime(2027, 1, 4, 10, 30))))
        assertFalse(at10.overlaps(at10.copy(status = AppointmentStatus.CANCELLED)))
    }

    @Test fun shapeChecks() {
        assertEquals(setOf(AppointmentError.TIMES_INVALID), at10.copy(end = at10.start).validate())
        assertEquals(setOf(AppointmentError.NOTE_TOO_LONG), at10.copy(note = "x".repeat(121)).validate())
    }
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:jvmTest --tests "*AppointmentTest*"`
Expected: FAIL (`Unresolved reference: Appointment`).

- [ ] **Step 3: Implement `Appointment.kt`** and add `SCHEDULE` to `AccessAction`. The KDoc for `Appointment` cites R-21 (the note is not clinical), R-08 (`patientLabel`) and says why there is no `replacesId`: it is administrative, and its trace lives in `AppointmentEvent`.

- [ ] **Step 4: Run them to see them pass**

Run: `./gradlew :core:jvmTest --tests "*AppointmentTest*"`
Expected: PASS (5 tests).

- [ ] **Step 5: Commit**

```bash
git add core/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/Appointment.kt core/src/commonMain/kotlin/com/luminesway/infinityclinic/audit/AccessLog.kt core/src/commonTest/kotlin/com/luminesway/infinityclinic/agenda/AppointmentTest.kt
git commit -m "Agenda: appointments, their status rules and the SCHEDULE log action (F8, R-21, R-22)"
```

### Task 3: Huecos libres y zona de la sucursal

**Files:**
- Create: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/Availability.kt`
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/agenda/AvailabilityTest.kt`

**Interfaces:**
- Consumes: Task 1 and Task 2 types; `Province` (`clinics/Clinic.kt`).
- Produces:
  - `@Serializable data class Slot(val start: LocalDateTime, val end: LocalDateTime, val specialtyId: Long? = null)`
  - `fun freeSlots(date: LocalDate, branchId: Long, schedule: ProfessionalSchedule, booked: List<Appointment>, now: LocalDateTime): List<Slot>` (in order; consecutive slots of each matching `WorkingHours` range; leaves out the ones that overlap a block, a non-cancelled appointment, or start before `now`)
  - `fun isBookable(slot: Slot, branchId: Long, schedule: ProfessionalSchedule, booked: List<Appointment>, now: LocalDateTime): Boolean` (the server's check: `slot` must be **exactly** one of `freeSlots(slot.start.date, …)`)
  - `fun branchTimeZone(province: Province?): TimeZone` (`FixedOffsetTimeZone(UtcOffset(hours = -6))` for `GALAPAGOS`, `-5` otherwise; Ecuador has no daylight saving time, and a fixed offset works on JS/Wasm without a zone database). Its KDoc says the server keeps `branchZone(row)` as the source (it guesses the zone of branches without a province) and that this helper is only for the app.

- [ ] **Step 1: Write the failing tests**

```kotlin
class AvailabilityTest {
    private val monday = LocalDate(2027, 1, 4)
    private val schedule = ProfessionalSchedule("doc@c.com", listOf(WorkingHours(1, DayOfWeek.MONDAY, LocalTime(8, 0), LocalTime(9, 0))))
    private val early = LocalDateTime(2027, 1, 1, 0, 0)

    @Test fun anHourOf20MinuteSlotsGivesThree() =
        assertEquals(listOf(LocalTime(8, 0), LocalTime(8, 20), LocalTime(8, 40)), freeSlots(monday, 1, schedule, emptyList(), early).map { it.start.time })

    @Test fun blockedAndOutOfHoursSlotsAreNotFree() {
        val blocked = schedule.copy(blocks = listOf(ScheduleBlock(from = LocalDateTime(2027, 1, 4, 8, 15), to = LocalDateTime(2027, 1, 4, 8, 25))))
        assertEquals(listOf(LocalTime(8, 40)), freeSlots(monday, 1, blocked, emptyList(), early).map { it.start.time })
        assertEquals(emptyList(), freeSlots(monday.plus(1, DateTimeUnit.DAY), 1, schedule, emptyList(), early))
        assertEquals(emptyList(), freeSlots(monday, 2, schedule, emptyList(), early)) // other branch
        assertFalse(isBookable(Slot(LocalDateTime(2027, 1, 4, 8, 10), LocalDateTime(2027, 1, 4, 8, 30)), 1, schedule, emptyList(), early))
    }

    @Test fun cancelledAppointmentsFreeTheirSlot() {
        val booked = Appointment(1, "1", "doc@c.com", LocalDateTime(2027, 1, 4, 8, 0), LocalDateTime(2027, 1, 4, 8, 20))
        assertEquals(2, freeSlots(monday, 1, schedule, listOf(booked), early).size)
        assertEquals(3, freeSlots(monday, 1, schedule, listOf(booked.copy(status = AppointmentStatus.CANCELLED)), early).size)
    }

    @Test fun pastSlotsAreNotOffered() =
        assertEquals(listOf(LocalTime(8, 40)), freeSlots(monday, 1, schedule, emptyList(), LocalDateTime(2027, 1, 4, 8, 21)).map { it.start.time })

    @Test fun galapagosIsAnHourBehind() {
        val instant = Instant.parse("2027-01-05T05:30:00Z")
        assertEquals(LocalDateTime(2027, 1, 4, 23, 30), instant.toLocalDateTime(branchTimeZone(Province.GALAPAGOS)))
        assertEquals(LocalDateTime(2027, 1, 5, 0, 30), instant.toLocalDateTime(branchTimeZone(Province.PICHINCHA)))
        assertEquals(LocalDateTime(2027, 1, 5, 0, 30), instant.toLocalDateTime(branchTimeZone(null)))
    }
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:jvmTest --tests "*AvailabilityTest*"`
Expected: FAIL (`Unresolved reference: freeSlots`).

- [ ] **Step 3: Implement `Availability.kt`.** Pure functions, no clock inside: `now` always comes from the caller.

- [ ] **Step 4: Run all of `core` to see it pass**

Run: `./gradlew :core:jvmTest`
Expected: PASS, including the 5 new tests.

- [ ] **Step 5: Commit**

```bash
git add core/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/Availability.kt core/src/commonTest/kotlin/com/luminesway/infinityclinic/agenda/AvailabilityTest.kt
git commit -m "Agenda: free slots from hours, blocks and bookings; branch time zone (F8, R-44)"
```

---

## Parte B · Servidor

### Task 4: Tablas, especialidades y horarios

**Files:**
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Database.kt` (new tables and `SchemaUtils.create(...)`)
- Create: `server/src/main/kotlin/com/luminesway/infinityclinic/agenda/ScheduleRoutes.kt`
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt` (`scheduleRoutes(ScheduleService(db), ClinicService(db))`)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/ScheduleRoutesTest.kt` (use the shared test helper from F0 if it exists; otherwise the `signUp` pattern from `PrescriptionRoutesTest.kt:42`)

**Interfaces:**
- Consumes: Task 1; `ClinicService.get(owner, id)`; `call.owner`; `MemberService.list(clinicId)`.
- Produces (tables in `Database.kt`, no FK to `users`, following R-31):
  - `object Specialties : Table("specialties")`: `id` autoinc, `clinicId` → `Clinics.id`, `name` varchar(80), `deletedAt` long nullable.
  - `object WorkingHoursTable : Table("working_hours")`: `clinicId`, `email` varchar(320), `branchId` → `Branches.id`, `day` varchar(9) (`DayOfWeek.name`), `start` varchar(5), `end` varchar(5), `slotMinutes` int, `specialtyId` long nullable. PK `(clinicId, email, branchId, day, start)`.
  - `object ScheduleBlocks : Table("schedule_blocks")`: `id` autoinc, `clinicId`, `email`, `from` varchar(16), `to` varchar(16), `reason` varchar(80) nullable.
  - `class ScheduleService(db)` with `fun specialties(clinicId: Long): List<Specialty>`, `fun addSpecialty(clinicId: Long, s: Specialty): Specialty`, `fun removeSpecialty(clinicId: Long, id: Long): Boolean` (soft), `fun schedules(clinic: Clinic): List<ProfessionalSchedule>` (the owner, if `ownerStaffType.attendsPatients`, plus live members with `staffType.attendsPatients`, with `name` from `Users.name`), `fun schedule(clinicId: Long, email: String): ProfessionalSchedule?`, `fun replace(clinicId: Long, s: ProfessionalSchedule)` (replaces all of their hours and blocks in one transaction).
  - Routes: `GET/POST /clinics/{id}/specialties`, `DELETE /clinics/{id}/specialties/{sid}` (writes are ADMIN only), `GET /clinics/{id}/schedules`, `GET /clinics/{id}/schedules/{email}`, `PUT /clinics/{id}/schedules/{email}`.
  - `internal fun Clinic.mayEditSchedule(of: String, branchOf: Long?, me: String): Boolean`: the Global Constraints permissions table.

- [ ] **Step 1: Write the failing tests**

```kotlin
class ScheduleRoutesTest {
    @Test fun adminManagesSpecialtiesOthersOnlyRead() = testApplication { /* admin POST 201; worker POST 403; worker GET sees it; DELETE hides it */ }

    @Test fun schedulesListOnlyStaffWhoAttendPatients() = testApplication {
        // admin (MEDICINA) + member RECEPCION + member ENFERMERIA → GET /schedules emails == [admin, enfermera]
    }

    @Test fun whoMayEditASchedule() = testApplication {
        // PUT /schedules/doc: by doc himself 200; by RECEPCION worker 403; by admin 200; branch head of another branch 403
    }

    @Test fun invalidScheduleIsRejectedWithItsErrors() = testApplication {
        // PUT with end <= start → 400, body contains "HOURS_INVALID"; nothing stored (GET returns the previous hours)
    }
}
```

Each test asserts status codes and bodies as described in its comment. The implementer writes the HTTP calls following `PrescriptionRoutesTest`.

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :server:test --tests "*ScheduleRoutesTest*"`
Expected: FAIL (404 on `/clinics/1/specialties`).

- [ ] **Step 3: Implement the tables, `ScheduleService` and the routes.** Mount the routes like `prescriptionRoutes` (`authenticate(AUTH_BEARER)` + `clinics.get(call.owner, id)` → 404 if the account is not in the clinic). Times are stored as `"HH:mm"` and blocks as ISO `LocalDateTime` truncated to minutes, both as text that sorts correctly.

- [ ] **Step 4: Run them to see them pass, then the whole server**

Run: `./gradlew :server:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add server/src/main/kotlin/com/luminesway/infinityclinic/Database.kt server/src/main/kotlin/com/luminesway/infinityclinic/agenda/ScheduleRoutes.kt server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt server/src/test/kotlin/com/luminesway/infinityclinic/ScheduleRoutesTest.kt
git commit -m "Agenda: specialties and professionals' schedules on the server (F8, R-21)"
```

### Task 5: Citas en el servidor

**Files:**
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Database.kt` (`Appointments`, `AppointmentEvents`)
- Create: `server/src/main/kotlin/com/luminesway/infinityclinic/agenda/AppointmentRoutes.kt`
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt`
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/AppointmentRoutesTest.kt`

**Interfaces:**
- Consumes: Tasks 2–4; `PatientService.live`-style lookup of live patients (`Patients.deletedAt.isNull()`) among `clinics.visibleIds(clinic)`; `branchZone(row)` (`pdf/ConfidentialPdf.kt:77`); `logAccess(...)`.
- Produces:
  - `object Appointments : Table("appointments")`: `id` autoinc, `clinicId` → `Clinics.id`, `branchId` → `Branches.id`, `document` varchar(32), `professionalEmail` varchar(320), `specialtyId` long nullable, `start` varchar(16), `end` varchar(16), `status` varchar(12), `note` varchar(120) nullable, `cancelReason` varchar(200) nullable, `createdBy` varchar(320), `createdAt` long. Index `(clinicId, professionalEmail, start)`.
  - `object AppointmentEvents : Table("appointment_events")`: `id` autoinc, `appointmentId` → `Appointments.id`, `at`, `by`, `fromStatus` nullable, `toStatus`, `oldStart` nullable, `oldEnd` nullable, `reason` nullable. **Insert only**.
  - `class AppointmentService(db)` with:
    - `fun list(clinic: Clinic, me: String, from: LocalDate, to: LocalDate, professional: String? = null, document: String? = null): List<Appointment>` (applies the visibility rule from the permissions table; with `document` it logs one `READ`).
    - `fun availability(clinic: Clinic, professional: String, branchId: Long, date: LocalDate): List<Slot>`.
    - `fun book(clinic: Clinic, a: Appointment, by: String): Outcome<Appointment>`.
    - `fun change(clinic: Clinic, id: Long, change: StatusChange, by: String): Outcome<Appointment>`.
    - `fun reschedule(clinic: Clinic, id: Long, r: Reschedule, by: String): Outcome<Appointment>`.
    - `fun events(clinic: Clinic, id: Long, me: String): List<AppointmentEvent>?`.

    `Outcome` follows the existing pattern in `PrescriptionRoutes.kt` (`Created`/`Rejected(errors)`/`Conflict`/`NotFound`), or a local sealed interface if that one is private.
  - Routes under `/clinics/{id}`:
    - `GET /appointments?from=&to=&professional=&document=`. The range is at most 31 days, else 400.
    - `GET /availability?professional=&branchId=&date=`.
    - `POST /appointments` → 201 / 400 `[errors]` / 409 `SLOT_UNAVAILABLE` when it overlaps.
    - `POST /appointments/{aid}/status`.
    - `POST /appointments/{aid}/reschedule`.
    - `GET /appointments/{aid}/events`.

- [ ] **Step 1: Write the failing tests** (each asserts status codes and bodies)

```kotlin
class AppointmentRoutesTest {
    @Test fun receptionBooksAFreeSlotAndTheLogSaysSchedule() = testApplication {
        // admin MEDICINA with Monday 08:00–09:00; RECEPCION worker books 08:20 for patient P → 201, status SCHEDULED,
        // patientLabel == fullName; GET /access-log (admin) has a SCHEDULE line with P's document by the receptionist
    }
    @Test fun doubleBookingIsRefused() = testApplication { /* second POST with the same slot → 409; GET lists 1 */ }
    @Test fun cancelledSlotCanBeBookedAgain() = testApplication { /* cancel with reason → 200; same slot POST → 201 */ }
    @Test fun outOfHoursBookingIsRejected() = testApplication { /* 07:40 → 400 ["SLOT_UNAVAILABLE"]; inside a block → 400 */ }
    @Test fun removedMemberOrDeletedPatientCannotBeBooked() = testApplication {
        // book with a member, remove the member → their appointment is still in GET; new POST → 400 PROFESSIONAL_NOT_FOUND;
        // delete the patient → POST → 400 PATIENT_NOT_FOUND
    }
    @Test fun healthWorkersSeeOnlyTheirOwnAgenda() = testApplication { /* ENFERMERIA worker GET → only their appointments */ }
    @Test fun onlyTheProfessionalStartsAndCompletes() = testApplication {
        // receptionist → IN_PROGRESS 403; professional → IN_PROGRESS 200 → COMPLETED 200 → CANCELLED 400 TRANSITION_NOT_ALLOWED
    }
    @Test fun rescheduleKeepsTheTrail() = testApplication {
        // reschedule 08:00 → 08:40: status back to SCHEDULED; GET events has 2 rows, the second with oldStart 08:00
    }
    @Test fun catastrophicPatientIsLabelledByDocument() = testApplication { /* patientLabel == document; body lacks the name */ }
    @Test fun galapagosNowUsesItsOwnZone() {
        // service-level: Galápagos branch, now = 2027-01-05T05:30Z (23:30 on the 4th there) → NO_SHOW on a 23:00 appointment
        // of the 4th is allowed; on the mainland branch the 4th's 23:00 is "yesterday" and also allowed, but a 23:40 on the
        // 4th in Galápagos → 400 NOT_YET_STARTED. Pass `now: Instant` into the service to test it.
    }
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :server:test --tests "*AppointmentRoutesTest*"`
Expected: FAIL (404).

- [ ] **Step 3: Implement.** In `book`, everything goes in **one** `transaction(db)`: read the schedule and the professional's non-cancelled appointments that day, check `isBookable`, insert the row, insert the first event (`from = null, to = SCHEDULED`) and call `logAccess(by, clinic.id, document, AccessAction.SCHEDULE)`. Serializable isolation (already the default in `connectDatabase`) makes the second concurrent booking fail or see the first. If two `INSERT`s still race, the transaction catches `SQLITE_BUSY`, retries once, and then answers 409. «Now» is `Instant` → `LocalDateTime` in the appointment's branch `branchZone(row)`, and the service takes it as a parameter (`now: Instant = Clock.System.now()`) so it can be tested. `patientLabel` comes from `toPatient(row).displayLabel`. `professionalName` comes from `Users.name`.

- [ ] **Step 4: Run them to see them pass, then the whole server**

Run: `./gradlew :server:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add server/src/main/kotlin/com/luminesway/infinityclinic/Database.kt server/src/main/kotlin/com/luminesway/infinityclinic/agenda/AppointmentRoutes.kt server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt server/src/test/kotlin/com/luminesway/infinityclinic/AppointmentRoutesTest.kt
git commit -m "Agenda: book, reschedule and move appointments through their states; no double booking (F8, R-08, R-21, R-22)"
```

### Task 6: Exportación y terminación (R-33)

**Files:**
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/clinics/ExportRoutes.kt` (`export`: entries `citas.json` and `horarios.json`, plus their lines in the zip's README text; `eraseClinic`: delete `AppointmentEvents` → `Appointments` → `ScheduleBlocks` → `WorkingHoursTable` → `Specialties` **before** `Branches`)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/ExportTest.kt` (add one test)

**Interfaces:**
- Consumes: Tasks 4–5 tables.

- [ ] **Step 1: Write the failing test** `terminateErasesAppointmentsAndExportCarriesThem`: book one appointment, export, check the zip has `citas.json` with that appointment's `id`, then terminate → 200 (no FK error) and `Appointments` has no row with that `clinicId`.
- [ ] **Step 2: Run it to see it fail**

Run: `./gradlew :server:test --tests "*ExportTest*"`
Expected: FAIL (terminate answers 500 because of the foreign key, or the zip has no `citas.json`).

- [ ] **Step 3: Implement** the two changes above.
- [ ] **Step 4: Run it to see it pass**

Run: `./gradlew :server:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add server/src/main/kotlin/com/luminesway/infinityclinic/clinics/ExportRoutes.kt server/src/test/kotlin/com/luminesway/infinityclinic/ExportTest.kt
git commit -m "Clinic export carries appointments and schedules; terminating erases them (F8, R-33)"
```

---

## Parte C · App

### Task 7: Diseño con impeccable (sin código)

**Files:**
- Create: `docs/superpowers/designs/F8-agenda.md`

- [ ] **Step 1:** Run `C:/Users/jonas/.claude/skills/impeccable/scripts/impeccable context --target app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/MainScreen.kt`. It needs `PRODUCT.md` from F0. If it isn't there, stop and do F0 first.
- [ ] **Step 2:** `impeccable shape agenda` in **Operate** mode, covering these four surfaces:
  1. **Agenda screen** (day/week, filter by professional and branch; in week view, columns per day and rows per slot; on a phone, the day as a list).
  2. **Booking dialog** (from a free slot, or from the patient's file: patient → professional → day → slot → note).
  3. **Schedule editor** for a member (franjas per day of the week and branch, blocks with dates).
  4. **The patient file's *Citas* section** (upcoming and past, with their state).

  For each surface, define: hierarchy, the empty / loading / error / no-permission states, how each state looks (chip with icon + text, not color alone), the actions in each row (main action visible; the rest in `OverflowMenu`), keyboard shortcuts consistent with `ui/Hints.kt`, and the exact copy in Spanish and English. Reuse `DateField`, `EmptyState`, `ConfirmDialog`, `OverflowMenu`, `StepDialog` and `LoadingButton`. Decide `AppointmentRow` as a component in `ui/`, because it is used in the agenda, the *Citas* section and F10's dashboard.
- [ ] **Step 3:** Save the result in `docs/superpowers/designs/F8-agenda.md` and **ask the user to approve it**. Don't write UI until it is approved.
- [ ] **Step 4: Commit**

```bash
git add docs/superpowers/designs/F8-agenda.md
git commit -m "Design: agenda, booking, schedule editor and appointments section (F8)"
```

### Task 8: Cliente de la API y estado de la agenda

**Files:**
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/AgendaApi.kt`
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/AgendaState.kt`
- Test: `app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/AgendaStateTest.kt`

**Interfaces:**
- Consumes: `apiCall`, `ApiResult`, `defaultHttpClient`, `currentServerUrl` (same pattern as `clinics/ClinicApi.kt`).
- Produces:
  - `class AgendaApi(server: () -> String = { currentServerUrl }, client: HttpClient = defaultHttpClient)` with `suspend fun appointments(token, clinicId, from: LocalDate, to: LocalDate, professional: String? = null, document: String? = null): ApiResult<List<Appointment>>`, `availability(token, clinicId, professional, branchId, date): ApiResult<List<Slot>>`, `book(token, clinicId, a: Appointment): ApiResult<Appointment>`, `change(token, clinicId, id, c: StatusChange): ApiResult<Appointment>`, `reschedule(token, clinicId, id, r: Reschedule): ApiResult<Appointment>`, `events(token, clinicId, id): ApiResult<List<AppointmentEvent>>`, `schedules(token, clinicId): ApiResult<List<ProfessionalSchedule>>`, `saveSchedule(token, clinicId, s: ProfessionalSchedule): ApiResult<ProfessionalSchedule>`, `specialties(token, clinicId)`, `addSpecialty(...)`, `removeSpecialty(...)`.
  - `fun weekOf(date: LocalDate): List<LocalDate>` (Monday to Sunday).
  - `fun byDay(appointments: List<Appointment>, days: List<LocalDate>): Map<LocalDate, List<Appointment>>` (ordered by `start`; cancelled ones last).
  - `fun Appointment.actionsFor(clinic: Clinic, me: String, now: LocalDateTime): List<AppointmentStatus>` (what the UI offers: the same rule as the server, from `canBecome`, `checkChange` and the permissions table).

- [ ] **Step 1: Write the failing tests**

```kotlin
class AgendaStateTest {
    @Test fun weekStartsOnMonday() = assertEquals(LocalDate(2027, 1, 4), weekOf(LocalDate(2027, 1, 7)).first())
    @Test fun cancelledGoLastInTheDay() { /* two appointments 8:00 CANCELLED and 9:00 SCHEDULED → order [9:00, 8:00] */ }
    @Test fun receptionIsNotOfferedStartButIsOfferedConfirmAndCancel() { /* actionsFor(reception) == [CONFIRMED, CANCELLED] before start */ }
    @Test fun theProfessionalIsOfferedStart() { /* actionsFor(professional) contains IN_PROGRESS */ }
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :app:shared:jvmTest --tests "*AgendaStateTest*"`
Expected: FAIL (`Unresolved reference: weekOf`).

- [ ] **Step 3: Implement** both files.
- [ ] **Step 4: Run them to see them pass**

Run: `./gradlew :app:shared:jvmTest --tests "*AgendaStateTest*"`
Expected: PASS (4 tests).

- [ ] **Step 5: Commit**

```bash
git add app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/ app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/AgendaStateTest.kt
git commit -m "Agenda: API client and view helpers in the app (F8)"
```

### Task 9: Pantalla de agenda y `AppointmentRow`

**Files:**
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/ui/AppointmentRow.kt` (component with `@Preview` and KDoc)
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/AgendaScreen.kt`
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/AppDrawer.kt:18` (`AGENDA(Res.string.nav_agenda, Res.drawable.ic_event)` after `PATIENTS`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/MainScreen.kt` (`Destination.AGENDA` branch in the content; primary action «Nueva cita»)
- Modify: `app/shared/src/commonMain/composeResources/values/strings.xml`, `values-en/strings.xml`
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/clinics/AccessLogUi.kt` (label for `SCHEDULE`)
- Modify: `DESIGN.md` (*Patterns*: one line for `AppointmentRow`)

**Interfaces:**
- Consumes: Task 8; the design in `F8-agenda.md`.
- Produces:
  - `@Composable fun AppointmentRow(appointment: Appointment, modifier: Modifier = Modifier, showProfessional: Boolean = true, actions: List<MenuAction> = emptyList(), onClick: (() -> Unit)? = null)`
  - `@Composable fun AgendaScreen(token: String, clinic: Clinic, me: String, snackbar: SnackbarHostState, onSessionExpired: () -> Unit, onOpenConsultation: (Appointment) -> Unit, onBook: (Slot?, String?) -> Unit, modifier: Modifier = Modifier)` (`onBook(slot, professional)` opens the dialog from Task 10).

- [ ] **Step 1: Write the failing test** `destinationsIncludeAgendaForEveryone` in `app/shared/src/commonTest/.../AgendaStateTest.kt`: `destinationsFor(clinic)` contains `Destination.AGENDA` for ADMIN and for a WORKER with RECEPCION.
- [ ] **Step 2: Run it to see it fail**

Run: `./gradlew :app:shared:jvmTest --tests "*AgendaStateTest*"`
Expected: FAIL (`Unresolved reference: AGENDA`).

- [ ] **Step 3: Read `C:/Users/jonas/.claude/skills/impeccable/reference/craft-floor.md`**, then implement as the approved design says. Status actions go through `AgendaApi.change`. When cancelling, `ConfirmDialog` asks for the reason (required). When the professional picks `IN_PROGRESS`, `onOpenConsultation` is called. `Rejected`/`Conflict` show the copy defined in the design, and the list is reloaded.
- [ ] **Step 4: Run it to see it pass, plus the Wasm build**

Run: `./gradlew :app:shared:jvmTest :app:shared:compileKotlinWasmJs`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 5: Review with impeccable.** `impeccable critique app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/AgendaScreen.kt` and `impeccable audit` on the same file (native reference). Fix what they find. Then `impeccable polish`. Take screenshots in light and dark, at 1280×800 and at 390 px wide, using a test `APPDATA`.
- [ ] **Step 6: Commit**

```bash
git add app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/ui/AppointmentRow.kt app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/AgendaScreen.kt app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/AppDrawer.kt app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/MainScreen.kt app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/clinics/AccessLogUi.kt app/shared/src/commonMain/composeResources DESIGN.md app/shared/src/commonTest
git commit -m "Agenda: day and week view with status actions (F8, R-08, R-21)"
```

### Task 10: Diálogo de reserva, sección *Citas* e iniciar consulta

**Files:**
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/BookingDialog.kt`
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/PatientAppointments.kt`
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/MainScreen.kt:521-530` (`PatientSection.APPOINTMENTS` opens `PatientAppointments` instead of the «option_soon» snackbar; `onOpenConsultation` selects the patient and sets `consultationsOpen = true`)
- Modify: `strings.xml` (es/en)
- Test: `app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/AgendaStateTest.kt`

**Interfaces:**
- Consumes: Tasks 8–9.
- Produces:
  - `data class BookingDraft(val document: String? = null, val professional: String? = null, val branchId: Long? = null, val date: LocalDate? = null, val slot: Slot? = null, val note: String = "")` with `fun toAppointment(): Appointment?` (null while something is missing) and `fun errors(): Set<AppointmentError>` (delegates to `Appointment.validate()`).
  - `@Composable fun BookingDialog(token: String, clinic: Clinic, initial: BookingDraft, onDismiss: () -> Unit, onBooked: (Appointment) -> Unit)`
  - `@Composable fun PatientAppointments(token: String, clinic: Clinic, patient: PatientSummary, me: String, onBack: () -> Unit, onBook: () -> Unit, onOpenConsultation: (Appointment) -> Unit, onSessionExpired: () -> Unit, modifier: Modifier = Modifier)`

- [ ] **Step 1: Write the failing tests** `draftNeedsEveryStepBeforeItBecomesAnAppointment` (null until there is a slot; then an `Appointment` with `start == slot.start`) and `draftNoteOver120IsAnError` (`errors() == setOf(NOTE_TOO_LONG)`).
- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :app:shared:jvmTest --tests "*AgendaStateTest*"`
Expected: FAIL.

- [ ] **Step 3: Read `craft-floor.md`**, then implement as `F8-agenda.md` says. When the patient's file opens the dialog, the patient comes filled in. When a free slot in the agenda opens it, the professional, day and slot come filled in. A `409` reloads the slots and shows «Ese horario se acaba de ocupar».
- [ ] **Step 4: Run it to see it pass, plus the global command**

Run: `./gradlew :core:jvmTest :server:test :app:shared:jvmTest :app:desktopApp:test :app:shared:compileKotlinWasmJs`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 5: impeccable:** `critique` + `audit` on `BookingDialog.kt` and `PatientAppointments.kt`, then `clarify` for the error copy, then `polish`. Take screenshots of the full flow, from the patient to a booked appointment.
- [ ] **Step 6: Commit**

```bash
git add app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/ app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/MainScreen.kt app/shared/src/commonMain/composeResources app/shared/src/commonTest
git commit -m "Agenda: booking dialog, the patient's appointments and starting the consultation from one (F8)"
```

### Task 11: Editor de horarios y especialidades

**Files:**
- Create: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/ScheduleEditor.kt`
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/clinics/TeamUi.kt` («Horario» action in each member's ⋮ menu, shown when `mayEditSchedule`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/auth/ProfileScreen.kt` (link to «Mi horario» if `myStaffType.attendsPatients`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/clinics/ClinicUi.kt` (a «Especialidades» section in the clinic editor, admin only)
- Modify: `strings.xml` (es/en)

**Interfaces:**
- Consumes: Task 8; `core` `ProfessionalSchedule.validate(branchIds)`.
- Produces: `@Composable fun ScheduleEditor(schedule: ProfessionalSchedule, branches: List<Branch>, specialties: List<Specialty>, onSave: (ProfessionalSchedule) -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier, saving: Boolean = false)`. Its state lives with the caller (`value`/`onValueChange`, as CLAUDE.md asks); errors come from `validate`.

- [ ] **Step 1: Write the failing test** `editorErrorsComeFromCoreValidation` in `AgendaStateTest`: a pure helper `fun scheduleErrorsFor(s: ProfessionalSchedule, branches: List<Branch>): Set<ScheduleError>` returns `HOURS_OVERLAP` for two overlapping ranges.
- [ ] **Step 2: Run it to see it fail.** Run: `./gradlew :app:shared:jvmTest --tests "*AgendaStateTest*"` → FAIL.
- [ ] **Step 3: Read `craft-floor.md`**, then implement as the design says.
- [ ] **Step 4: Run the global command.** Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 5: impeccable:** `critique` + `audit` + `polish` on `ScheduleEditor.kt`.
- [ ] **Step 6: Commit**

```bash
git add app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/agenda/ScheduleEditor.kt app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/clinics/ app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/auth/ProfileScreen.kt app/shared/src/commonMain/composeResources app/shared/src/commonTest
git commit -m "Agenda: edit professionals' hours, blocks and the clinic's specialties (F8)"
```

---

## Parte D · Sync y documentación

### Task 12: Decisión de sync y README

**Files:**
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/sync/SyncEngine.kt` (KDoc of the class)
- Modify: `README.md` (§2 and §3 marked as done; new «Agenda» section in the reference part; remove `Appointment`/`Doctor` from the architecture table as models that don't exist, and describe the real ones)

**Decision:** **appointments are not synced** between the desktop and the central server. The agenda is shared among receptionists and professionals, so it must live on one server. Merging bookings made offline would create double bookings that nobody can resolve without calling the patient.

- [ ] **Step 1:** Add to the `SyncEngine` KDoc: `// ponytail: appointments and schedules are not synced (F8): the agenda lives on the server the app points at. Sync them only with a booking-conflict rule (refuse overlaps, notify the receptionist).`
- [ ] **Step 2:** Update the README as described above.
- [ ] **Step 3: Run the global command.** Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 4: Commit**

```bash
git add app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/sync/SyncEngine.kt README.md
git commit -m "Docs: the agenda is not synced; README describes appointments and schedules (F8)"
```

---

## Self-review (hecha al escribir el plan)

- Cobertura: modelo (T1–T3), servidor (T4–T6), UI (T7–T11), sync/doc (T12). README §2: horarios y bloqueos en T1/T4/T11, especialidades en T1/T4/T11. §3: reserva por disponibilidad en T3/T5/T10, estados en T2/T5/T9, reprogramar/cancelar con motivo en T2/T5/T9, agenda diaria/semanal en T9. Los reportes van en F10.
- Notificaciones al paciente: fuera de alcance (R-46, F13).
- Tipos consistentes: `Appointment`, `Slot`, `ProfessionalSchedule`, `StatusChange` y `Reschedule` se usan igual en T2–T10. `AppointmentRow` vive en `ui/` y la reutiliza F10.
