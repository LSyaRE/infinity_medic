package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.TerminateRequest
import com.luminesway.infinityclinic.medications.BASE_MEDICATIONS
import com.luminesway.infinityclinic.medications.Medication
import com.luminesway.infinityclinic.medications.SeedRow
import com.luminesway.infinityclinic.medications.matchKey
import com.luminesway.infinityclinic.medications.seedAllClinics
import com.luminesway.infinityclinic.medications.seedUid
import com.luminesway.infinityclinic.medications.validate
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.*

/** The base medication list and how it reaches clinics: new ones, existing ones (V4) and their erasure (R-33). */
class MedicationSeedTest {
    private val row = SeedRow("Paracetamol", "500 mg", "Tableta", "Oral", "tableta", false)

    private fun count(db: org.jetbrains.exposed.v1.jdbc.Database, clinicId: Long) =
        transaction(db) { Medications.selectAll().where { Medications.clinicId eq clinicId }.count() }

    @Test
    fun baseListIsValidAndHasNoDuplicates() {
        val meds = BASE_MEDICATIONS.map {
            Medication(it.generic, null, it.concentration, it.form, it.route, it.unit, it.antimicrobial).cleaned()
        }
        meds.forEach { assertEquals(emptySet(), it.validate(), it.genericName) }
        assertEquals(meds.size, meds.map { it.matchKey() }.toSet().size)
        assertTrue(BASE_MEDICATIONS.size in 60..80)
        assertTrue(BASE_MEDICATIONS.any { it.antimicrobial })
    }

    @Test
    fun seedUidsDependOnlyOnClinicUidAndRow() {
        assertEquals(seedUid("u1", row), seedUid("u1", row))
        assertNotEquals(seedUid("u1", row), seedUid("u2", row))
        assertTrue(isValidUid(seedUid("u1", row)))
    }

    @Test
    fun newClinicGetsTheBaseList() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.post("/clinics") {
            contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1"))))
        }.body<Clinic>()
        assertEquals(BASE_MEDICATIONS.size.toLong(), count(db, clinic.id))
    }

    @Test
    fun migrationSeedsExistingClinics() {
        val path = java.io.File.createTempFile("seed", ".db").apply { deleteOnExit() }.path
        val db = connectDatabase(path)
        val (id, uid) = transaction(db) {
            val uid = newUid()
            val id = Clinics.insert { it[Clinics.uid] = uid; it[ownerEmail] = "a@b.com"; it[name] = "Norte"; it[createdAt] = 0 }[Clinics.id]
            id to uid
        }
        java.sql.DriverManager.getConnection("jdbc:sqlite:$path").use { c ->
            // Flyway found the code migration through its location, and it ran.
            c.createStatement().use { st -> st.executeQuery("SELECT description FROM flyway_schema_history WHERE version = '4'").use { assertTrue(it.next()); assertEquals("seed medications", it.getString(1)) } }
            c.createStatement().use { it.execute("DELETE FROM medications") }
            seedAllClinics(c, 0)
        }
        val uids = transaction(db) { Medications.selectAll().where { Medications.clinicId eq id }.map { it[Medications.uid] } }
        assertEquals(BASE_MEDICATIONS.map { seedUid(uid, it) }.toSet(), uids.toSet())
        assertEquals(BASE_MEDICATIONS.size, uids.size)
    }

    @Test
    fun terminatedClinicLosesItsCatalog() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.post("/clinics") {
            contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1"))))
        }.body<Clinic>()
        admin.get("/clinics/${clinic.id}/export")
        assertEquals(HttpStatusCode.OK, admin.post("/clinics/${clinic.id}/terminate") {
            contentType(ContentType.Application.Json); setBody(TerminateRequest("Norte"))
        }.status)
        assertEquals(0, count(db, clinic.id))
    }
}
