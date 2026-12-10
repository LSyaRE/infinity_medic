package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.*

/** A08 (R-03): clinics and branches keep the uid their creator gave them, and a create sent twice stores one. */
class ClinicUidTest {
    private val norte = Clinic(name = "Norte", uid = newUid(), branches = listOf(Branch(name = "Matriz", address = "A", uid = newUid())))

    @Test
    fun uidSentOnCreateIsKeptAndAMissingOneIsMade() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val stored = doc.postJson("/clinics", norte).also { assertEquals(HttpStatusCode.Created, it.status) }.body<Clinic>()
        assertEquals(norte.uid, stored.uid)
        assertEquals(norte.branches.single().uid, stored.branches.single().uid)
        val listed = doc.get("/clinics").body<List<Clinic>>().single()
        assertEquals(norte.uid to norte.branches.single().uid, listed.uid to listed.branches.single().uid)

        val made = doc.postJson("/clinics", Clinic(name = "Sur", branches = listOf(Branch(name = "Única", address = "B")))).body<Clinic>()
        assertTrue(isValidUid(made.uid!!))
        assertTrue(isValidUid(made.branches.single().uid!!))
    }

    @Test
    fun aStoredUidNeverChanges() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val stored = doc.postJson("/clinics", norte).body<Clinic>()
        val renamed = doc.putJson("/clinics/${stored.id}", stored.copy(name = "Norte 2", uid = newUid(), branches = stored.branches.map { it.copy(uid = newUid()) }))
            .body<Clinic>()
        assertEquals(norte.uid, renamed.uid)
        assertEquals(norte.branches.single().uid, renamed.branches.single().uid)
    }

    @Test
    fun malformedUidIs400() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        assertEquals(HttpStatusCode.BadRequest, doc.postJson("/clinics", norte.copy(uid = "x")).status)
        assertEquals(HttpStatusCode.BadRequest, doc.postJson("/clinics", norte.copy(branches = listOf(Branch(name = "M", address = "A", uid = "1")))).status)
        assertTrue(doc.get("/clinics").body<List<Clinic>>().isEmpty())
    }

    @Test
    fun retriedCreateReturnsTheSameClinic() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val first = doc.postJson("/clinics", norte)
        val second = doc.postJson("/clinics", norte)
        assertEquals(HttpStatusCode.Created, first.status)
        assertEquals(HttpStatusCode.OK, second.status)
        assertEquals(first.body<Clinic>().id, second.body<Clinic>().id)
        assertEquals(1, doc.get("/clinics").body<List<Clinic>>().size)
    }

    @Test
    fun uidOfADeletedOrForeignClinicIs409() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val stored = doc.postJson("/clinics", norte).body<Clinic>()
        assertEquals(HttpStatusCode.Conflict, signUp("otro@clinica.com").postJson("/clinics", norte).status)
        // A new clinic carrying the uid of someone else's branch is refused too.
        val stolenBranch = Clinic(name = "Otra", branches = norte.branches)
        assertEquals(HttpStatusCode.Conflict, signUp("otra@clinica.com").postJson("/clinics", stolenBranch).status)
        doc.delete("/clinics/${stored.id}")
        assertEquals(HttpStatusCode.Conflict, doc.postJson("/clinics", norte).status)
    }

    @Test
    fun retriedBranchAdditionDoesntDuplicate() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val stored = doc.postJson("/clinics", norte).body<Clinic>()
        val sur = Branch(name = "Sur", address = "B", uid = newUid())
        val withSur = stored.copy(branches = stored.branches + sur)
        assertEquals(HttpStatusCode.OK, doc.putJson("/clinics/${stored.id}", withSur).status)
        val again = doc.putJson("/clinics/${stored.id}", withSur)
        assertEquals(HttpStatusCode.OK, again.status)
        assertEquals(listOf("Matriz", "Sur"), again.body<Clinic>().branches.map { it.name })

        // The uid of another clinic's branch: refused.
        val other = doc.postJson("/clinics", Clinic(name = "Centro", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        assertEquals(HttpStatusCode.Conflict, doc.putJson("/clinics/${other.id}", other.copy(branches = listOf(sur))).status)
    }
}
