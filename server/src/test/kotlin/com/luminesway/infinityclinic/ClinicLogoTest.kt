package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Province
import com.luminesway.infinityclinic.clinics.Role
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** A13: the clinic logo travels apart from `/clinics`, by its hash, and a null logo on update keeps it. */
class ClinicLogoTest {
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0)
    private val branch = Branch(name = "Centro", address = "Av. 1", province = Province.PICHINCHA)

    private suspend fun HttpClient.clinics() = get("/clinics").body<List<Clinic>>()

    @Test
    fun theLogoTravelsApartWithAnETagAndANullLogoKeepsIt() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val created = admin.postJson("/clinics", Clinic(name = "Norte", logo = Base64.encode(png), branches = listOf(branch))).body<Clinic>()
        assertNull(created.logo)
        val listed = admin.clinics().single()
        assertNull(listed.logo)
        val hash = assertNotNull(listed.logoHash)
        assertEquals(hash, created.logoHash)

        val logo = admin.get("/clinics/${created.id}/logo")
        assertContentEquals(png, logo.readRawBytes())
        assertEquals(ContentType.Image.PNG, logo.contentType())
        assertEquals("\"$hash\"", logo.headers[HttpHeaders.ETag])
        val again = admin.get("/clinics/${created.id}/logo") { header(HttpHeaders.IfNoneMatch, "\"$hash\"") }
        assertEquals(HttpStatusCode.NotModified, again.status)

        // Editing the name without the logo keeps it.
        val renamed = admin.putJson("/clinics/${created.id}", listed.copy(name = "Norte 2")).body<Clinic>()
        assertEquals(hash, renamed.logoHash)
        assertEquals(hash, admin.clinics().single().logoHash)

        // Removing it is explicit.
        val removed = admin.delete("/clinics/${created.id}/logo")
        assertEquals(HttpStatusCode.OK, removed.status)
        assertNull(removed.body<Clinic>().logoHash)
        assertEquals(HttpStatusCode.NotFound, admin.get("/clinics/${created.id}/logo").status)
        assertNull(admin.clinics().single().logoHash)
    }

    @Test
    fun outsidersDontGetTheLogoAndMembersCantRemoveIt() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.postJson("/clinics", Clinic(name = "Norte", logo = Base64.encode(png), branches = listOf(branch))).body<Clinic>()
        admin.postJson("/clinics/${clinic.id}/members", Member("ana@clinica.com", Role.WORKER, clinic.branches.single().id))
        val ana = signUp("ana@clinica.com")
        assertEquals(HttpStatusCode.OK, ana.get("/clinics/${clinic.id}/logo").status)
        assertEquals(HttpStatusCode.NotFound, ana.delete("/clinics/${clinic.id}/logo").status)
        assertEquals(HttpStatusCode.NotFound, signUp("otro@clinica.com").get("/clinics/${clinic.id}/logo").status)
        assertNotNull(admin.clinics().single().logoHash)
    }
}
