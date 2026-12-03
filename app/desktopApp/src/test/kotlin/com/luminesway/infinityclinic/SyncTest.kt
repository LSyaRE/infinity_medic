package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.AuthApi
import com.luminesway.infinityclinic.auth.AuthResult
import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ClinicApi
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.patients.PatientApi
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import com.luminesway.infinityclinic.sync.SyncEngine
import com.luminesway.infinityclinic.sync.SyncError
import com.luminesway.infinityclinic.sync.SyncFailure
import com.luminesway.infinityclinic.sync.SyncState
import com.luminesway.infinityclinic.sync.connectRemote
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import java.io.File
import java.net.ServerSocket
import kotlin.test.*

/** This computer's server and a remote one, both real, and the sync between them. */
class SyncTest {
    private fun startServer(): String {
        val port = ServerSocket(0).use { it.localPort }
        // Encrypted like the desktop's (R-23), so sync is tested on the real setup.
        assertTrue(startLocalServer(File.createTempFile("sync-test", ".db").apply { deleteOnExit() }.path, port, "11".repeat(32)))
        return "http://127.0.0.1:$port"
    }

    private fun <T> ApiResult<T>.value(): T = (this as ApiResult.Ok).value

    @Test
    fun uploadsEverythingMergesOneSidedChangesAndAsksAboutTheRest() = runBlocking {
        val here = startServer()
        val there = startServer()
        val email = "doc@clinica.com"
        val token = (AuthApi(server = { here }).register(email, "secreto123") as AuthResult.Success).session.token
        val clinics = ClinicApi(server = { here })
        val patients = PatientApi(server = { here })
        AuthApi(server = { here }).saveProfile(token, Profile(name = "Dra. Ana")).value()
        val clinic = clinics.save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val branch = clinic.branches.single().id
        clinics.addMember(token, clinic.id, Member("ayudante@clinica.com", Role.WORKER, branch)).value()
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = branch)
        patients.create(token, clinic.id, ana).value()
        patients.create(token, clinic.id, ana.copy(firstSurname = "Pérez", firstName = "Luis", document = "1700000002")).value()

        // The account exists on the server once connected: a wrong password then is refused.
        val remoteToken = connectRemote(there, email, "secreto123")
        assertEquals(SyncError.WRONG_PASSWORD, assertFailsWith<SyncFailure> { connectRemote(there, email, "otra-clave") }.error)

        suspend fun sync(state: SyncState) = SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() }.state
        var state = sync(SyncState())
        val rClinics = ClinicApi(server = { there })
        val rPatients = PatientApi(server = { there })
        val rClinic = rClinics.list(remoteToken).value().single()
        assertEquals("Norte", rClinic.name)
        assertEquals("Matriz", rClinic.branches.single().name)
        assertEquals("Dra. Ana", AuthApi(server = { there }).profile(remoteToken).value().name)
        assertEquals(listOf("ayudante@clinica.com"), rClinics.members(remoteToken, rClinic.id).value().map { it.email })
        val uploaded = rPatients.list(remoteToken, rClinic.id).value()
        assertEquals(setOf("Torres Ana", "Pérez Luis"), uploaded.map { it.fullName }.toSet())
        assertEquals(setOf(rClinic.branches.single().id), uploaded.map { it.branchId }.toSet()) // the server's branch id
        assertEquals(state, sync(state).copy(lastSync = state.lastSync)) // nothing new: nothing changes

        // Allergies changed here, phone there: both kept on both sides. The middle name changed on both: a conflict.
        patients.update(token, clinic.id, ana.copy(allergies = "Penicilina", middleName = "M.")).value()
        rPatients.update(remoteToken, rClinic.id, ana.copy(phone = "0991234567", middleName = "María")).value()
        patients.delete(token, clinic.id, "1700000002").value()
        state = sync(state)
        val conflict = state.conflicts.single()
        assertEquals(listOf("middleName"), conflict.fields.map { it.field })
        assertNull(rPatients.list(remoteToken, rClinic.id).value().firstOrNull { it.document == "1700000002" }) // deleted here, deleted there

        val engine = SyncEngine(there, token, remoteToken, state, localUrl = { here })
        engine.resolve(conflict, mapOf("middleName" to false))
        state = engine.state
        assertTrue(state.conflicts.isEmpty())
        for ((api, t, id) in listOf(Triple(patients, token, clinic.id), Triple(rPatients, remoteToken, rClinic.id))) {
            val p = api.list(t, id).value().single()
            assertEquals("Torres Ana María", p.fullName)
            assertEquals("Penicilina", p.allergies)
            assertEquals("0991234567", p.phone)
        }
    }
}
