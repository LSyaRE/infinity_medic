package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.Profession
import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.consultations.Consultation
import com.luminesway.infinityclinic.consultations.Diagnosis
import com.luminesway.infinityclinic.consultations.DiagnosisKind
import com.luminesway.infinityclinic.consultations.Prescription
import com.luminesway.infinityclinic.consultations.PrescriptionItem
import com.luminesway.infinityclinic.medications.Medication
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** R-21: everyone in the clinic reads the catalog; only prescribers and the administrator write. R-43/R-12: issued prescriptions keep their copy. */
class MedicationRoutesTest {
    private class Team(val admin: HttpClient, val clinic: Clinic, val people: Map<String, HttpClient>) {
        val base = "/clinics/${clinic.id}/medications"
    }

    /** Admin (MEDICINA); reception and a doctor in Centro. */
    private suspend fun ApplicationTestBuilder.team(): Team {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        admin.put("/auth/profile") {
            contentType(ContentType.Application.Json)
            setBody(Profile(name = "Dra. Ana Ruiz", cedula = "0102030400", profession = Profession.MEDICINE, acessRegistration = "1005-2019-123"))
        }
        val clinic = admin.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1")))).body<Clinic>()
        val centro = clinic.branches.single().id
        val members = listOf(
            Member("recepcion@clinica.com", Role.WORKER, centro, staffType = StaffType.RECEPCION),
            Member("medico@clinica.com", Role.WORKER, centro, staffType = StaffType.MEDICINA),
        )
        for (m in members) assertEquals(HttpStatusCode.Created, admin.postJson("/clinics/${clinic.id}/members", m).status)
        return Team(admin, clinic, members.associate { it.email to signUp(it.email) })
    }

    private val own = Medication("Medicamento propio", "Marca", "10 mg", "tableta", "oral", "tabletas")

    @Test
    fun onlyPrescribersAndAdminWrite() = testApplication {
        val t = team()
        val reception = t.people.getValue("recepcion@clinica.com")
        val doctor = t.people.getValue("medico@clinica.com")
        assertEquals(HttpStatusCode.Forbidden, reception.postJson(t.base, own).status)
        assertEquals(HttpStatusCode.Forbidden, reception.putJson("${t.base}/1", own).status)
        val list = reception.get(t.base)
        assertEquals(HttpStatusCode.OK, list.status)
        assertTrue(list.body<List<Medication>>().isNotEmpty())
        assertEquals(HttpStatusCode.Created, doctor.postJson(t.base, own).status)
    }

    @Test
    fun searchIgnoresAccentsAndCase() = testApplication {
        val t = team()
        val found = t.admin.get("${t.base}?q=ACIDO").body<List<Medication>>()
        assertTrue(found.any { it.genericName.startsWith("Ácido") })
    }

    @Test
    fun hiddenIsExcludedByDefault() = testApplication {
        val t = team()
        val first = t.admin.get(t.base).body<List<Medication>>().first()
        val put = t.admin.putJson("${t.base}/${first.id}", first.copy(hidden = true))
        assertEquals(HttpStatusCode.OK, put.status)
        assertTrue(t.admin.get(t.base).body<List<Medication>>().none { it.id == first.id })
        assertTrue(t.admin.get("${t.base}?hidden=true").body<List<Medication>>().any { it.id == first.id && it.hidden })
    }

    @Test
    fun duplicateIsRejected() = testApplication {
        val t = team()
        val base = t.admin.get(t.base).body<List<Medication>>().first()
        val copy = t.admin.postJson(t.base, base.copy(id = 0, uid = newUid(), genericName = base.genericName.uppercase()))
        assertEquals(HttpStatusCode.Conflict, copy.status)
        assertEquals(listOf("DUPLICATE"), copy.body<List<String>>())
        assertEquals(listOf("INCOMPLETE"), t.admin.postJson(t.base, own.copy(unit = " ")).body<List<String>>())
        assertEquals(HttpStatusCode.BadRequest, t.admin.postJson(t.base, own.copy(uid = "no-es-uid")).status)
    }

    @Test
    fun sameUidTwiceStoresOnce() = testApplication {
        val t = team()
        val before = t.admin.get(t.base).body<List<Medication>>().size
        val sent = own.copy(uid = newUid())
        assertEquals(HttpStatusCode.Created, t.admin.postJson(t.base, sent).status)
        assertEquals(HttpStatusCode.OK, t.admin.postJson(t.base, sent).status)
        assertEquals(before + 1, t.admin.get(t.base).body<List<Medication>>().size)
        // Another clinic can't claim it.
        val other = signUp("otra@clinica.com")
        val clinic = other.postJson("/clinics", Clinic(name = "Sur", branches = listOf(Branch(name = "Centro", address = "Av. 1")))).body<Clinic>()
        val taken = other.postJson("/clinics/${clinic.id}/medications", sent)
        assertEquals(HttpStatusCode.Conflict, taken.status)
        assertEquals(listOf("UID_TAKEN"), taken.body<List<String>>())
    }

    @Test
    fun editingDoesNotChangeIssuedPrescription() = testApplication {
        val t = team()
        val row = t.admin.get("${t.base}?q=amoxicilina").body<List<Medication>>().first()
        val clinicUrl = "/clinics/${t.clinic.id}"
        t.admin.postJson("$clinicUrl/patients", PatientSummary(firstSurname = "Torres", firstName = "Luis", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.MALE, branchId = t.clinic.branches.single().id))
        val patient = "$clinicUrl/patients/1700000001"
        val consultation = t.admin.postJson("$patient/consultations", Consultation(reason = "Tos", diagnoses = listOf(Diagnosis("J06.9", "", DiagnosisKind.DEFINITIVO)))).body<Consultation>()
        val item = PrescriptionItem(row.genericName, row.brandName, row.concentration, row.form, row.route, row.unit, "1 cápsula", "cada 8 horas", 7, quantityAmount = 21)
        assertEquals(HttpStatusCode.Created, t.admin.postJson("$patient/prescriptions", Prescription(consultation.id, listOf(item))).status)

        val edited = t.admin.putJson("${t.base}/${row.id}", row.copy(concentration = "999 mg"))
        assertEquals(HttpStatusCode.OK, edited.status)
        assertEquals("999 mg", edited.body<Medication>().concentration)
        assertEquals(row.concentration, t.admin.get("$patient/prescriptions").body<List<Prescription>>().single().items.single().concentration)
    }
}
