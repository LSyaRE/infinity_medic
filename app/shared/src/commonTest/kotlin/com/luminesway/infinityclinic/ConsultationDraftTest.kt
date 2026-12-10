package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.cie10.Cie10
import com.luminesway.infinityclinic.consultations.*
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The consultation form's logic: instant validation, corrections (R-12) and the version list. */
class ConsultationDraftTest {
    private val now = 1_800_000_000_000

    @Test
    fun validatesLikeTheServerPlusUnreadableVitals() {
        assertEquals(setOf(ConsultationError.REASON_REQUIRED), ConsultationDraft(reason = "  ").errors(now))
        assertEquals(setOf(ConsultationError.VITALS_INVALID), ConsultationDraft(reason = "Tos", vitals = mapOf(Vital.HEART_RATE to "8o")).errors(now))
        assertEquals(setOf(ConsultationError.VITALS_INVALID), ConsultationDraft(reason = "Tos", vitals = mapOf(Vital.HEART_RATE to "800")).errors(now))
        val ok = ConsultationDraft(reason = "Tos", vitals = mapOf(Vital.TEMPERATURE to "38,5", Vital.SYSTOLIC to "120", Vital.WEIGHT to ""))
        assertEquals(emptySet(), ok.errors(now))
        assertEquals(Vitals(systolic = 120, temperature = 38.5), ok.toConsultation().vitals)
    }

    /** A08: a double click or a retry sends the same uid, so the server stores one consultation. */
    @Test
    fun sameDraftSavesWithTheSameUid() {
        val d = ConsultationDraft(reason = "Tos")
        assertTrue(isValidUid(d.toConsultation().uid!!))
        assertEquals(d.toConsultation().uid, d.copy(plan = "Reposo").toConsultation().uid)
        assertTrue(ConsultationDraft(reason = "Tos").uid != d.uid)
    }

    @Test
    fun addsEachCatalogDiagnosisOnceAsPresumptive() {
        val entry = Cie10.find("J06.9")!!
        val draft = ConsultationDraft(reason = "Tos").withDiagnosis(entry).withDiagnosis(entry)
        assertEquals(listOf(Diagnosis("J06.9", entry.title, DiagnosisKind.PRESUNTIVO)), draft.diagnoses)
        assertEquals(emptySet(), draft.errors(now))
    }

    @Test
    fun aCorrectionReplacesTheOriginalAndKeepsWhenThePatientWasSeen() {
        val original = Consultation(
            reason = "Tos", vitals = Vitals(temperature = 38.0, heartRate = 90), id = 7,
            attendedAt = now - 86_400_000, transcribedFromPaper = true, authorEmail = "doc@clinica.com", createdAt = now,
        )
        val draft = original.toDraft()
        assertEquals("38", draft.vitals[Vital.TEMPERATURE])
        val sent = draft.copy(reason = "Tos seca").toConsultation()
        assertEquals(7, sent.replacesId)
        assertEquals(original.attendedAt, sent.attendedAt)
        assertTrue(sent.transcribedFromPaper)
        assertEquals(original.vitals, sent.vitals)
        assertEquals("Tos seca", sent.reason)
        // A new one replaces nothing and leaves the date to the server.
        assertEquals(null, ConsultationDraft(reason = "Fiebre").toConsultation().replacesId)
        assertEquals(null, ConsultationDraft(reason = "Fiebre").toConsultation().attendedAt)
        // R-26: the form's paper mark is what is sent, on a new one and on a correction that unticks it.
        assertTrue(ConsultationDraft(reason = "Fiebre", transcribedFromPaper = true).toConsultation().transcribedFromPaper)
        assertEquals(false, draft.copy(transcribedFromPaper = false).toConsultation().transcribedFromPaper)
    }

    @Test
    fun groupsVersionsUnderTheCurrentOne() {
        val a = Consultation(reason = "A", id = 1, replacedById = 3)
        val b = Consultation(reason = "B", id = 2)
        val a2 = Consultation(reason = "A2", id = 3, replacesId = 1, replacedById = 4)
        val a3 = Consultation(reason = "A3", id = 4, replacesId = 3)
        assertEquals(listOf(listOf(b), listOf(a3, a2, a)), versionChains(listOf(a, b, a2, a3)))
    }

    @Test
    fun aPastVisitIsStoredAtTheStartOfItsDayAndTodayIsNow() {
        val zone = TimeZone.of("America/Guayaquil")
        val today = localDay(now, zone)
        val yesterday = today.minus(1, DateTimeUnit.DAY)
        val past = ConsultationDraft(reason = "Tos").withAttendedOn(yesterday, now, zone)
        assertEquals(yesterday.atStartOfDayIn(zone).toEpochMilliseconds(), past.toConsultation().attendedAt)
        assertEquals(null, past.withAttendedOn(today, now, zone).attendedAt) // new: the server's clock
        val fix = Consultation(reason = "Tos", id = 7, attendedAt = now - 86_400_000).toDraft()
        assertEquals(now, fix.withAttendedOn(today, now, zone).attendedAt) // a correction moved to today says so
        assertEquals(setOf(ConsultationError.ATTENDED_IN_FUTURE), past.copy(attendedAt = now + 86_400_000).errors(now))
    }

    @Test
    fun aPastVisitsTimeIsOptional() {
        // R-11 (C26): without a time the day alone is sent, flagged, so nothing shows 00:00; with one, it is that time.
        val zone = TimeZone.of("America/Guayaquil")
        val yesterday = localDay(now, zone).minus(1, DateTimeUnit.DAY)
        val past = ConsultationDraft(reason = "Tos").withAttendedOn(yesterday, now, zone)
        assertTrue(past.toConsultation(zone).attendedDayOnly)
        val timed = past.copy(attendedTime = "9:30").toConsultation(zone)
        assertEquals(yesterday.atTime(9, 30).toInstant(zone).toEpochMilliseconds() to false, timed.attendedAt to timed.attendedDayOnly)
        assertEquals(setOf(ConsultationError.ATTENDED_TIME_INVALID), past.copy(attendedTime = "25:00").errors(now))
        // Back to today: now again, with a time of its own.
        val today = past.copy(attendedTime = "9:30").withAttendedOn(localDay(now, zone), now, zone).toConsultation(zone)
        assertEquals(null to false, today.attendedAt to today.attendedDayOnly)
        // A correction keeps the original's day-only mark (R-12: the same visit).
        assertTrue(Consultation(reason = "Tos", id = 7, attendedAt = past.attendedAt, attendedDayOnly = true).toDraft().toConsultation(zone).attendedDayOnly)
    }
}
