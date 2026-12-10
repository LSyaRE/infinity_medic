package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.auth.AuthApi
import com.luminesway.infinityclinic.auth.AuthResult
import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.auth.Profession
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ClinicApi
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Province
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.clinics.Typology
import com.luminesway.infinityclinic.consultations.*
import com.luminesway.infinityclinic.medications.Medication
import com.luminesway.infinityclinic.medications.MedicationApi
import com.luminesway.infinityclinic.patients.DocumentType
import com.luminesway.infinityclinic.patients.PatientApi
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import com.luminesway.infinityclinic.sync.NodeTelemetry
import com.luminesway.infinityclinic.sync.SyncController
import com.luminesway.infinityclinic.sync.SyncEngine
import com.luminesway.infinityclinic.sync.SyncError
import com.luminesway.infinityclinic.sync.SyncFailure
import com.luminesway.infinityclinic.sync.SyncState
import com.luminesway.infinityclinic.sync.SyncStorage
import com.luminesway.infinityclinic.sync.connectRemote
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import java.io.File
import java.net.ServerSocket
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.*

/** This computer's server and a remote one, both real, and the sync between them. */
class SyncTest {
    private val dbKey = "11".repeat(32)

    /** [path]: the database file, for tests that change it behind the server's back (a restore). */
    private fun startServer(
        path: String = File.createTempFile("sync-test", ".db").apply { deleteOnExit() }.path,
        minClientVersion: String = MIN_CLIENT_VERSION,
    ): String {
        val port = ServerSocket(0).use { it.localPort }
        // Encrypted like the desktop's (R-23), so sync is tested on the real setup.
        assertTrue(startLocalServer(path, port, dbKey, minClientVersion))
        return "http://127.0.0.1:$port"
    }

    private fun tempDb() = File.createTempFile("sync-test", ".db").apply { deleteOnExit() }.path

    /** A remote that asks for the second factor, like the central server (F4, D4). */
    private fun startMfaServer(): String {
        val port = ServerSocket(0).use { it.localPort }
        assertTrue(startLocalServer(tempDb(), port, dbKey, requireMfa = true))
        return "http://127.0.0.1:$port"
    }

    /** The TOTP of Base32 [secret] now, [offset] steps away (RFC 6238; the server's own is internal to it). */
    private fun totp(secret: String, offset: Int = 0): String {
        val key = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in secret) {
            buffer = (buffer shl 5) or "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(c)
            bits += 5
            if (bits >= 8) { key.write((buffer shr (bits - 8)) and 0xff); bits -= 8 }
        }
        val mac = javax.crypto.Mac.getInstance("HmacSHA1").apply { init(javax.crypto.spec.SecretKeySpec(key.toByteArray(), "HmacSHA1")) }
        val h = mac.doFinal(java.nio.ByteBuffer.allocate(8).putLong(System.currentTimeMillis() / 30_000 + offset).array())
        val o = h.last().toInt() and 15
        val n = ((h[o].toInt() and 0x7f) shl 24) or ((h[o + 1].toInt() and 0xff) shl 16) or ((h[o + 2].toInt() and 0xff) shl 8) or (h[o + 3].toInt() and 0xff)
        return (n % 1_000_000).toString().padStart(6, '0')
    }

    /** Registers [email] on [server] and enrolls its second factor with the current code: the secret. */
    private suspend fun enrollRemote(server: String, email: String): String {
        val api = AuthApi(server = { server })
        val token = (api.register(email, "secreto123") as AuthResult.Success).session.token
        val secret = api.setupMfa(token).value().secret
        api.enableMfa(token, totp(secret)).value()
        return secret
    }

    /** F4, R-24: a remote account with a second factor asks for its code; the password alone gets no session. */
    @Test
    fun remoteWithSecondFactorAsksForTheCode() = runBlocking {
        val there = startMfaServer()
        val secret = enrollRemote(there, "ana@clinica.com")
        assertEquals(SyncError.MFA_CODE_NEEDED, assertFailsWith<SyncFailure> { connectRemote(there, "ana@clinica.com", "secreto123") }.error)
        assertEquals(SyncError.WRONG_MFA_CODE, assertFailsWith<SyncFailure> { connectRemote(there, "ana@clinica.com", "secreto123", "000000") }.error)
        // The enrollment spent the current step: the next one signs in.
        assertTrue(connectRemote(there, "ana@clinica.com", "secreto123", code = totp(secret, 1)).isNotEmpty())
    }

    /** D4 per clinic: a health-chain member without MFA stops before writing; a reception member keeps syncing. */
    @Test
    fun aMemberWhoNeedsTheSecondFactorStopsBeforeWritingAnything() = runBlocking {
        val here = startServer()
        val there = startMfaServer()
        val files = mutableMapOf<String, String>()
        val storage = object : SyncStorage {
            override fun read(name: String) = files[name]
            override fun write(name: String, text: String) { files[name] = text }
        }
        suspend fun account(email: String) = (AuthApi(server = { here }).register(email, "secreto123") as AuthResult.Success).session.token
        val clinics = ClinicApi(server = { here })
        val owner = account("doc@clinica.com")
        val norte = clinics.save(owner, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val matriz = norte.branches.single().id
        clinics.addMember(owner, norte.id, Member("enfermera@clinica.com", Role.WORKER, matriz, staffType = StaffType.ENFERMERIA)).value()
        clinics.addMember(owner, norte.id, Member("recepcion@clinica.com", Role.WORKER, matriz, staffType = StaffType.RECEPCION)).value()
        // The owner (enrolled on the remote) syncs Norte and its team up first.
        val secret = enrollRemote(there, "doc@clinica.com")
        val ownerSync = SyncController(storage, there, "doc@clinica.com", owner, localUrl = { here })
        assertTrue(ownerSync.connect("secreto123", totp(secret, 1)))
        ownerSync.sync()
        assertNull(ownerSync.error)
        val ownerRemote = ownerSync.remoteToken!!

        val patients = PatientApi(server = { here })
        for ((email, document) in listOf("enfermera@clinica.com" to "1700000003", "recepcion@clinica.com" to "1700000004")) {
            val token = account(email)
            patients.create(token, norte.id, PatientSummary(firstSurname = "Torres", firstName = "Ana", document = document, birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = matriz)).value()
        }
        suspend fun syncAs(email: String) = SyncController(storage, there, email, (AuthApi(server = { here }).login(email, "secreto123") as AuthResult.Success).session.token, localUrl = { here }).apply {
            assertTrue(connect("secreto123"))
            sync()
        }
        suspend fun remotePatientsOfNorte() = ClinicApi(server = { there }).list(ownerRemote).value().single().let { rNorte ->
            PatientApi(server = { there }).list(ownerRemote, rNorte.id).value()
        }

        assertEquals(SyncError.MFA_SETUP_NEEDED, syncAs("enfermera@clinica.com").error)
        assertTrue(remotePatientsOfNorte().none { it.document == "1700000003" }) // nothing went up
        assertNull(syncAs("recepcion@clinica.com").error)
        assertTrue(remotePatientsOfNorte().any { it.document == "1700000004" })
    }

    @Test
    fun anOutdatedDesktopStopsBeforeWritingAnything() = runBlocking {
        val here = startServer()
        val there = startServer(minClientVersion = "99.0.0")
        val email = "doc@clinica.com"
        assertIs<AuthResult.Success>(AuthApi(server = { here }).register(email, "secreto123"))
        assertEquals(SyncError.CLIENT_OUTDATED, assertFailsWith<SyncFailure> { connectRemote(there, email, "secreto123") }.error)
        // Nothing reached the central: not even the account (register was refused too).
        assertEquals(AuthResult.ClientOutdated, AuthApi(server = { there }).login(email, "secreto123"))
        assertTrue(clientOutdated)
    }

    /**
     * A09 (R-12, R-33): after a backup is restored here (stood for by a deletion plus a new epoch), what the merge base
     * remembers and is missing here isn't deleted on the server: the sync starts over without a base, and it comes down.
     */
    @Test
    fun afterARestoreHereNothingIsDeletedOnTheServer() = runBlocking {
        val herePath = tempDb()
        val here = startServer(herePath)
        val there = startServer()
        val token = (AuthApi(server = { here }).register("doc@clinica.com", "secreto123") as AuthResult.Success).session.token
        val patients = PatientApi(server = { here })
        val clinic = ClinicApi(server = { here }).save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id)
        patients.create(token, clinic.id, ana).value()
        patients.create(token, clinic.id, ana.copy(firstSurname = "Pérez", firstName = "Luis", document = "1700000002")).value()
        val remoteToken = connectRemote(there, "doc@clinica.com", "secreto123")
        suspend fun sync(state: SyncState) = SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() }.state
        var state = sync(SyncState())

        patients.delete(token, clinic.id, "1700000002").value() // missing after the restore
        renewEpoch(connectDatabase(herePath, dbKey))
        state = sync(state)

        val rClinic = ClinicApi(server = { there }).list(remoteToken).value().single()
        assertEquals(setOf("1700000001", "1700000002"), PatientApi(server = { there }).list(remoteToken, rClinic.id).value().map { it.document }.toSet())
        assertEquals(state, sync(state).copy(lastSync = state.lastSync)) // the new epochs are remembered: no second reset
    }

    /** A09 (R-12): after the server is restored, what it lost but the merge base remembers as uploaded goes up again. */
    @Test
    fun afterARestoreOfTheServerWhatItLostGoesUpAgain() = runBlocking {
        val here = startServer()
        val therePath = tempDb()
        val there = startServer(therePath)
        val token = (AuthApi(server = { here }).register("doc@clinica.com", "secreto123") as AuthResult.Success).session.token
        val clinic = ClinicApi(server = { here }).save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id)
        PatientApi(server = { here }).create(token, clinic.id, ana).value()
        val remoteToken = connectRemote(there, "doc@clinica.com", "secreto123")
        suspend fun sync(state: SyncState) = SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() }.state
        val state = sync(SyncState())

        val thereDb = connectDatabase(therePath, dbKey)
        transaction(thereDb) { // a backup from before Ana
            for (t in listOf(Patients, PatientDocuments, PatientVersions, PatientClinical, PatientClinicalVersions)) exec("DELETE FROM ${t.tableName}")
        }
        renewEpoch(thereDb)
        sync(state)

        val rClinic = ClinicApi(server = { there }).list(remoteToken).value().single()
        assertEquals(listOf("1700000001"), PatientApi(server = { there }).list(remoteToken, rClinic.id).value().map { it.document })
    }

    /** F1 T5 (R-08): the list view hides a catastrophic patient's names; sync's full list keeps them on both sides. */
    @Test
    fun syncKeepsCatastrophicNames() = runBlocking {
        val here = startServer()
        val there = startServer()
        val token = (AuthApi(server = { here }).register("doc@clinica.com", "secreto123") as AuthResult.Success).session.token
        val clinic = ClinicApi(server = { here }).save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id)
        val patients = PatientApi(server = { here })
        patients.create(token, clinic.id, ana).value()
        patients.update(token, clinic.id, ana.copy(catastrophic = true)).value()
        val remoteToken = connectRemote(there, "doc@clinica.com", "secreto123")
        val state = SyncEngine(there, token, remoteToken, SyncState(), localUrl = { here }).apply { run() }.state
        SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() } // a second pass changes nothing

        val rClinic = ClinicApi(server = { there }).list(remoteToken).value().single()
        assertEquals("Torres", PatientApi(server = { there }).get(remoteToken, rClinic.id, "1700000001").value().firstSurname)
        assertEquals("Torres", patients.get(token, clinic.id, "1700000001").value().firstSurname)
    }

    private fun <T> ApiResult<T>.value(): T = (this as ApiResult.Ok).value

    /** A13: the logo isn't in the clinic list, so the sync merges its hash and copies the bytes to the side that lacks them. */
    @Test
    fun theLogoSyncsByItsHash() = runBlocking {
        val here = startServer()
        val there = startServer()
        val token = (AuthApi(server = { here }).register("doc@clinica.com", "secreto123") as AuthResult.Success).session.token
        val clinics = ClinicApi(server = { here })
        val rClinics = ClinicApi(server = { there })
        fun png(last: Byte) = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, last)
        val clinic = clinics.save(token, Clinic(name = "Norte", logo = kotlin.io.encoding.Base64.encode(png(1)), branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val remoteToken = connectRemote(there, "doc@clinica.com", "secreto123")
        suspend fun sync(state: SyncState) = SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() }.state
        var state = sync(SyncState())
        val rClinic = rClinics.list(remoteToken).value().single()
        assertEquals(clinic.logoHash, rClinic.logoHash)
        assertContentEquals(png(1), rClinics.logo(remoteToken, rClinic.id).value())

        // Changed on the central: comes down. A rename there (logo null) doesn't drop it.
        rClinics.save(remoteToken, rClinic.copy(logo = kotlin.io.encoding.Base64.encode(png(2)))).value()
        rClinics.save(remoteToken, rClinic.copy(name = "Norte 2")).value()
        state = sync(state)
        val synced = clinics.list(token).value().single()
        assertEquals("Norte 2", synced.name)
        assertEquals(rClinics.list(remoteToken).value().single().logoHash, synced.logoHash)
        assertContentEquals(png(2), clinics.logo(token, clinic.id).value())
        assertEquals(state, sync(state).copy(lastSync = state.lastSync)) // nothing new: nothing changes

        // Removed here: removed there.
        clinics.removeLogo(token, clinic.id).value()
        sync(state)
        assertNull(rClinics.list(remoteToken).value().single().logoHash)
    }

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
            val p = api.list(t, id, full = true).value().single()
            assertEquals("Torres Ana María", p.fullName)
            assertEquals("Penicilina", p.allergies)
            assertEquals("0991234567", p.phone)
        }

        // R-44 (C32): a province set on the server on an existing branch comes down, field by field.
        val provinced = rClinic.branches.map { it.copy(province = Province.PICHINCHA) }
        rClinics.save(remoteToken, rClinic.copy(branches = provinced)).value()
        state = sync(state)
        assertEquals(Province.PICHINCHA, clinics.list(token).value().single().branches.single().province)
        assertEquals(state, sync(state).copy(lastSync = state.lastSync)) // C33: the clinic's base already has the new branch

        // Created on the server from another device: a branch, a team member, a patient and a whole clinic come down.
        val rNorte = rClinics.save(remoteToken, rClinic.copy(branches = provinced + Branch(name = "Sur", address = "Av. 2", province = Province.GALAPAGOS))).value()
        val rSur = rNorte.branches.single { it.name == "Sur" }.id
        rClinics.addMember(remoteToken, rClinic.id, Member("enfermera@clinica.com", Role.WORKER, rSur)).value()
        rPatients.create(remoteToken, rClinic.id, ana.copy(firstSurname = "Vera", firstName = "Rosa", document = "1700000003", branchId = rSur)).value()
        val rCentro = rClinics.save(remoteToken, Clinic(name = "Centro", branches = listOf(Branch(name = "Única", address = "Av. 3")))).value()
        rPatients.create(remoteToken, rCentro.id, ana.copy(document = "1700000004", branchId = rCentro.branches.single().id)).value()
        state = sync(state)
        val norte = clinics.list(token).value().single { it.id == clinic.id }
        val sur = norte.branches.single { it.name == "Sur" }.id
        assertEquals(mapOf("Matriz" to Province.PICHINCHA, "Sur" to Province.GALAPAGOS), norte.branches.associate { it.name to it.province })
        assertEquals(setOf("ayudante@clinica.com", "enfermera@clinica.com"), clinics.members(token, clinic.id).value().map { it.email }.toSet())
        assertEquals(sur, patients.list(token, clinic.id).value().single { it.document == "1700000003" }.branchId) // this computer's branch id
        assertNull(patients.list(token, clinic.id).value().firstOrNull { it.document == "1700000002" }) // deleted here: not brought back
        val centro = clinics.list(token).value().single { it.name == "Centro" }
        assertEquals("Única", centro.branches.single().name)
        assertEquals(listOf("1700000004"), patients.list(token, centro.id).value().map { it.document })

        // Again: nothing new, nothing duplicated on either side. The lists read above are new log lines here, so only
        // the access-log cursors move (A04).
        assertEquals(state, sync(state).copy(lastSync = state.lastSync, logCursors = state.logCursors))
        assertEquals(2, clinics.list(token).value().size)
        assertEquals(2, rClinics.list(remoteToken).value().size)
        assertEquals(2, patients.list(token, clinic.id).value().size)
        assertEquals(2, rClinics.members(remoteToken, rClinic.id).value().size)
    }

    /**
     * Two accounts on one computer: the administrator syncs, then a reception worker (R-21, no clinical data) of one
     * branch registers and edits patients and syncs them into the same clinic on the server through the shared id map.
     */
    @Test
    fun memberSyncsItsBranchPatientsIntoTheClinicItsAdministratorMapped() = runBlocking {
        val here = startServer()
        val there = startServer()
        val files = mutableMapOf<String, String>()
        val storage = object : SyncStorage {
            override fun read(name: String) = files[name]
            override fun write(name: String, text: String) { files[name] = text }
        }
        suspend fun account(email: String) = (AuthApi(server = { here }).register(email, "secreto123") as AuthResult.Success).session.token
        val clinics = ClinicApi(server = { here })
        val patients = PatientApi(server = { here })
        val owner = account("doc@clinica.com")
        val worker = account("recepcion@clinica.com")
        val norte = clinics.save(owner, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1"), Branch(name = "Sur", address = "Av. 2")))).value()
        val matriz = norte.branches.single { it.name == "Matriz" }.id
        clinics.addMember(owner, norte.id, Member("recepcion@clinica.com", Role.WORKER, matriz, staffType = StaffType.RECEPCION)).value()
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = matriz, allergies = "Penicilina")
        patients.create(owner, norte.id, ana).value()
        // Another administrator's clinic, never synced from here: the worker is told it waits for them.
        val other = account("otra@clinica.com")
        val centro = clinics.save(other, Clinic(name = "Centro", branches = listOf(Branch(name = "Única", address = "Av. 3")))).value()
        clinics.addMember(other, centro.id, Member("recepcion@clinica.com", Role.WORKER, centro.branches.single().id)).value()

        suspend fun sync(email: String, token: String) = SyncController(storage, there, email, token, localUrl = { here }).apply {
            assertTrue(connect("secreto123"))
            sync()
            assertNull(error)
        }
        sync("doc@clinica.com", owner)
        val ownerRemote = connectRemote(there, "doc@clinica.com", "secreto123")

        // The worker registers a patient and changes Ana's phone, without seeing (or sending) her allergies.
        val luis = ana.copy(firstSurname = "Pérez", firstName = "Luis", document = "1700000002", allergies = null)
        patients.create(worker, norte.id, luis).value()
        patients.update(worker, norte.id, ana.withoutClinical().copy(phone = "0991234567")).value()
        val state = sync("recepcion@clinica.com", worker).state
        assertEquals(listOf("Centro"), state.pending)

        val rClinics = ClinicApi(server = { there })
        val rNorte = rClinics.list(ownerRemote).value().single()
        val rPatients = PatientApi(server = { there }).list(ownerRemote, rNorte.id, full = true).value().associateBy { it.document }
        assertEquals(rNorte.branches.single { it.name == "Matriz" }.id, rPatients.getValue("1700000002").branchId)
        assertEquals("0991234567", rPatients.getValue("1700000001").phone)
        // A10 (R-11): the member's own edit keeps its author and time on the server, marked as synced.
        val edited = patients.list(worker, norte.id).value().single { it.document == "1700000001" }.updatedAt
        val kept = PatientApi(server = { there }).versions(ownerRemote, rNorte.id, "1700000001").value().first { !it.clinical }
        assertEquals(Triple("recepcion@clinica.com", edited, true), Triple(kept.replacedBy, kept.replacedAt, kept.viaSync))
        assertEquals("Penicilina", rPatients.getValue("1700000001").allergies) // not lost on the server
        assertEquals("Penicilina", patients.list(owner, norte.id, full = true).value().single { it.document == "1700000001" }.allergies) // nor here
        assertEquals(1, rClinics.list(ownerRemote).value().size) // the worker created no clinic
    }

    /**
     * R-30, R-22 (C36): a member moved to another branch doesn't delete its old branch's patients on the server; a
     * patient really deleted here still is.
     */
    @Test
    fun aMemberMovedToAnotherBranchDoesntDeleteItsOldBranchOnTheServer() = runBlocking {
        val here = startServer()
        val there = startServer()
        val files = mutableMapOf<String, String>()
        val storage = object : SyncStorage {
            override fun read(name: String) = files[name]
            override fun write(name: String, text: String) { files[name] = text }
        }
        suspend fun account(email: String) = (AuthApi(server = { here }).register(email, "secreto123") as AuthResult.Success).session.token
        val clinics = ClinicApi(server = { here })
        val patients = PatientApi(server = { here })
        val owner = account("doc@clinica.com")
        val worker = account("recepcion@clinica.com")
        val norte = clinics.save(owner, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1"), Branch(name = "Sur", address = "Av. 2")))).value()
        val matriz = norte.branches.single { it.name == "Matriz" }.id
        clinics.addMember(owner, norte.id, Member("recepcion@clinica.com", Role.WORKER, matriz, staffType = StaffType.RECEPCION)).value()
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = matriz)
        patients.create(owner, norte.id, ana).value()
        patients.create(owner, norte.id, ana.copy(firstSurname = "Pérez", firstName = "Luis", document = "1700000002")).value()
        suspend fun sync(email: String, token: String) = SyncController(storage, there, email, token, localUrl = { here }).apply {
            assertTrue(connect("secreto123"))
            sync()
            assertNull(error)
        }
        sync("doc@clinica.com", owner)
        sync("recepcion@clinica.com", worker) // the worker's base now holds Ana and Luis

        patients.delete(owner, norte.id, "1700000002").value() // a real deletion here
        val sur = norte.branches.single { it.name == "Sur" }.id
        clinics.updateMember(owner, norte.id, Member("recepcion@clinica.com", Role.WORKER, sur, staffType = StaffType.RECEPCION)).value()
        sync("recepcion@clinica.com", worker)

        val ownerRemote = connectRemote(there, "doc@clinica.com", "secreto123")
        val rNorte = ClinicApi(server = { there }).list(ownerRemote).value().single()
        val alive = PatientApi(server = { there }).list(ownerRemote, rNorte.id).value().map { it.document }
        assertEquals(listOf("1700000001"), alive) // Ana left the worker's branch, not the clinic; Luis was deleted
        val deletes = ClinicApi(server = { there }).accessLog(ownerRemote, rNorte.id).value().entries.filter { it.action == AccessAction.DELETE }
        assertEquals(listOf("1700000002"), deletes.map { it.document })
    }

    /**
     * R-32: an erasure request answered on the server is answered here too on the next sync, even over a phone changed
     * here meanwhile, so the contact doesn't go back up; contact given again afterwards syncs as usual.
     */
    @Test
    fun anErasureRequestOnTheServerIsAnsweredHereAndTheContactDoesntComeBack() = runBlocking {
        val here = startServer()
        val there = startServer()
        val email = "doc@clinica.com"
        val token = (AuthApi(server = { here }).register(email, "secreto123") as AuthResult.Success).session.token
        val patients = PatientApi(server = { here })
        val clinic = ClinicApi(server = { here }).save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val ana = PatientSummary(
            firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE,
            branchId = clinic.branches.single().id, phone = "0991111111", emergencyName = "Luis Torres", allergies = "Penicilina",
        )
        patients.create(token, clinic.id, ana).value()
        val remoteToken = connectRemote(there, email, "secreto123")
        suspend fun sync(state: SyncState) = SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() }.state
        var state = sync(SyncState())
        val rPatients = PatientApi(server = { there })
        val rClinic = ClinicApi(server = { there }).list(remoteToken).value().single()

        patients.update(token, clinic.id, ana.copy(phone = "0992222222")).value() // here, before hearing of the request
        rPatients.eraseContact(remoteToken, rClinic.id, ana.document).value()
        state = sync(state)
        assertTrue(state.conflicts.isEmpty())
        val mine = patients.get(token, clinic.id, ana.document).value()
        assertEquals(mine.withoutContact(), mine)
        assertNotNull(mine.contactErasedAt) // answered here too, so this server's versions lost it as well
        assertEquals("Penicilina", mine.allergies)
        val theirs = rPatients.get(remoteToken, rClinic.id, ana.document).value()
        assertEquals(theirs.withoutContact(), theirs)
        assertFalse(state.base.values.any { "0991111111" in it.toString() || "0992222222" in it.toString() || "Luis Torres" in it.toString() }) // nor in the sync state

        // Given again afterwards: it syncs up like any edit, without erasing anything again.
        patients.update(token, clinic.id, mine.copy(phone = "0993333333")).value()
        state = sync(state)
        assertEquals("0993333333", rPatients.get(remoteToken, rClinic.id, ana.document).value().phone)
        assertEquals("0993333333", patients.get(token, clinic.id, ana.document).value().phone)
    }

    /** R-06 (C24): minors from before R-06, without a legal representative, still sync both ways and merge edits. */
    @Test
    fun minorsFromBeforeTheRepresentativeStillSync() = runBlocking {
        val here = startServer()
        val there = startServer()
        val email = "doc@clinica.com"
        val token = (AuthApi(server = { here }).register(email, "secreto123") as AuthResult.Success).session.token
        val patients = PatientApi(server = { here })
        val clinic = ClinicApi(server = { here }).save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val minor = PatientSummary(
            firstSurname = "Torres", firstName = "Ana", document = "1700000001", sex = Sex.FEMALE,
            birthDate = Clock.System.todayIn(TimeZone.currentSystemDefault()).minus(10, DateTimeUnit.YEAR), branchId = clinic.branches.single().id,
        )
        assertEquals(ApiResult.Rejected, patients.create(token, clinic.id, minor)) // a new one needs it...
        patients.create(token, clinic.id, minor, syncCopy = true).value() // ...one already on record (pre-R-06) doesn't
        val remoteToken = connectRemote(there, email, "secreto123")
        suspend fun sync(state: SyncState) = SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() }.state
        var state = sync(SyncState())
        val rPatients = PatientApi(server = { there })
        val rClinic = ClinicApi(server = { there }).list(remoteToken).value().single()
        assertTrue(rPatients.get(remoteToken, rClinic.id, minor.document).value().missingRepresentative(Clock.System.todayIn(TimeZone.currentSystemDefault())))

        // Edited on each side without filling it in: both edits merge, and one made on the server comes down.
        patients.update(token, clinic.id, minor.copy(phone = "0991111111")).value()
        rPatients.update(remoteToken, rClinic.id, minor.copy(address = "Av. 1")).value()
        rPatients.create(remoteToken, rClinic.id, minor.copy(document = "1700000002"), syncCopy = true).value()
        state = sync(state)
        assertTrue(state.conflicts.isEmpty())
        for ((api, t, id) in listOf(Triple(patients, token, clinic.id), Triple(rPatients, remoteToken, rClinic.id))) {
            val p = api.get(t, id, minor.document).value()
            assertEquals("0991111111" to "Av. 1", p.phone to p.address)
        }
        assertEquals(setOf("1700000001", "1700000002"), patients.list(token, clinic.id).value().map { it.document }.toSet())
    }

    /**
     * R-12, R-11 (S05): a consultation and its correction, a prescription, a rest certificate and a consent with its scan
     * go up with their links, original author, time and issuer copy; one made on the server comes down; a second sync
     * duplicates nothing. The server refuses a sync time for someone else's record or in the future.
     */
    @Test
    fun clinicalRecordsTravelBothWaysWithTheirAuthorAndTime() = runBlocking {
        val here = startServer()
        val there = startServer()
        val email = "doc@clinica.com"
        val token = (AuthApi(server = { here }).register(email, "secreto123") as AuthResult.Success).session.token
        AuthApi(server = { here }).saveProfile(token, Profile(name = "Dra. Ana", specialty = "Medicina general", cedula = "0102030400", profession = Profession.MEDICINE, acessRegistration = "1005-2019-123")).value()
        val clinic = ClinicApi(server = { here }).save(
            token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1", typology = Typology.HEALTH_CENTER_A))),
        ).value()
        val branch = clinic.branches.single().id
        val doc = "1700000001"
        // R-06: legally incapable, so her representative signs the consent and is copied into it.
        val ana = PatientSummary(
            firstSurname = "Torres", firstName = "Ana", document = doc, birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = branch,
            legallyIncapable = true, representativeName = "Luis Torres", representativeDocument = "1710034065",
            representativeRelation = "Padre", representativePhone = "0991234567",
        )
        PatientApi(server = { here }).create(token, clinic.id, ana).value()

        val consultations = ConsultationApi(server = { here })
        val flu = Diagnosis("J06.9", "", DiagnosisKind.DEFINITIVO)
        // R-26: typed in from paper; the correction (no visit time sent) keeps the mark, and so does the copy.
        val paperVisit = System.currentTimeMillis() - 86_400_000
        val first = consultations.create(token, clinic.id, doc, Consultation(reason = "Tos", branchId = branch, attendedAt = paperVisit, transcribedFromPaper = true, attendedDayOnly = true)).value()
        val fixed = consultations.create(token, clinic.id, doc, Consultation(reason = "Tos y fiebre", diagnoses = listOf(flu), replacesId = first.id, branchId = branch)).value()
        val item = PrescriptionItem("Paracetamol", null, "500 mg", "tableta", "oral", "tabletas", "1 tableta", "cada 8 horas", 3, quantityAmount = 10, antimicrobial = true)
        PrescriptionApi(server = { here }).create(token, clinic.id, doc, Prescription(fixed.id, listOf(item), warningSigns = "Fiebre alta")).value()
        // R-44: rest from the day of the visit (in Ecuador, as the server checks it), after a hospital stay.
        val seen = Clock.System.todayIn(TimeZone.of("America/Guayaquil"))
        val cert = RestCertificate(
            fixed.id, seen, seen.plus(1, DateTimeUnit.DAY), flu,
            hospitalizedFrom = seen.minus(2, DateTimeUnit.DAY), hospitalizedTo = seen,
        )
        RestCertificateApi(server = { here }).issue(token, clinic.id, doc, cert).value()
        val procedure = ConsentProcedure(
            title = "Lavado nasal", kind = ProcedureKind.TERAPEUTICO, description = "Limpiar las fosas nasales", howPerformed = "Con suero",
            duration = "5 minutos", benefits = "Respirar mejor", frequentRisks = "Molestia", rareRisks = "Sangrado", alternatives = "Ninguna",
            aftercare = "Reposo", consequences = "Congestión",
        )
        val consent = ConsentApi(server = { here }).create(token, clinic.id, doc, Consent(fixed.id, ConsentStatus.ACEPTADO, procedure)).value()
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
        ConsentApi(server = { here }).attach(token, clinic.id, doc, consent.id, png).value()
        // Edited after issuing: the documents keep the name they were issued with, on both servers (R-11), and the
        // consent the representative who signed it, though the record the server gets has another (R-06, R-12).
        AuthApi(server = { here }).saveProfile(token, Profile(name = "Dra. Ana Torres", specialty = "Medicina general")).value()
        PatientApi(server = { here }).update(token, clinic.id, ana.copy(representativeName = "Rosa Torres", representativeRelation = "Madre")).value()
        Thread.sleep(20) // so the server's clock at sync time can't pass for the original

        val remoteToken = connectRemote(there, email, "secreto123")
        suspend fun sync(state: SyncState) = SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() }.state
        var state = sync(SyncState())
        val rClinic = ClinicApi(server = { there }).list(remoteToken).value().single()

        /** Every clinical record of the patient on one side, its ids replaced by positions so both sides compare. */
        suspend fun records(url: String, t: String, clinicId: Long): List<Any> {
            val c = ConsultationApi(server = { url }).list(t, clinicId, doc).value()
            fun pos(id: Long?) = id?.let { i -> c.indexOfFirst { it.id == i } }
            val p = PrescriptionApi(server = { url }).list(t, clinicId, doc).value()
            val r = RestCertificateApi(server = { url }).list(t, clinicId, doc).value()
            val k = ConsentApi(server = { url }).list(t, clinicId, doc).value()
            return c.map { listOf(it.reason, it.authorEmail, it.createdAt, it.attendedAt, it.transcribedFromPaper, it.attendedDayOnly, pos(it.replacesId), it.diagnoses) } +
                p.map { listOf(it.authorEmail, it.issuedAt, pos(it.consultationId), it.items, it.warningSigns, it.issuer) } +
                r.map { listOf(it.authorEmail, it.createdAt, pos(it.consultationId), it.from, it.to, it.hospitalizedFrom, it.hospitalizedTo, it.issuer) } +
                k.map {
                    listOf(
                        it.authorEmail, it.createdAt, pos(it.consultationId), it.procedure, it.issuer, it.attachedBy, it.attachedAt,
                        it.representativeName, it.representativeDocument, it.representativeRelation, it.representativePhone,
                    )
                }
        }
        val local = records(here, token, clinic.id)
        assertEquals(2 + 1 + 1 + 1, local.size)
        assertTrue(ConsultationApi(server = { there }).list(remoteToken, rClinic.id, doc).value().all { it.transcribedFromPaper })
        assertEquals(local, records(there, remoteToken, rClinic.id)) // links, authors, times and issuer copies as here
        assertEquals("Dra. Ana", PrescriptionApi(server = { there }).list(remoteToken, rClinic.id, doc).value().single().issuer?.name)
        val rConsent = ConsentApi(server = { there }).list(remoteToken, rClinic.id, doc).value().single()
        assertEquals("Luis Torres" to "Padre", rConsent.representativeName to rConsent.representativeRelation)
        assertEquals("Rosa Torres", PatientApi(server = { there }).get(remoteToken, rClinic.id, doc).value().representativeName)
        assertContentEquals(png, ConsentApi(server = { there }).attachment(remoteToken, rClinic.id, doc, rConsent.id).value())

        // Made on the server (from the web, say), corrected there: comes down with its own time.
        val rApi = ConsultationApi(server = { there })
        val rFixed = rApi.list(remoteToken, rClinic.id, doc).value().single { it.replacesId != null }
        rApi.create(remoteToken, rClinic.id, doc, Consultation(reason = "Control", replacesId = rFixed.id)).value()
        PrescriptionApi(server = { there }).create(remoteToken, rClinic.id, doc, Prescription(rFixed.id, status = PrescriptionStatus.ANULADA, replacesId =
            PrescriptionApi(server = { there }).list(remoteToken, rClinic.id, doc).value().single().id)).value()
        state = sync(state)
        val both = records(here, token, clinic.id)
        assertEquals(local.size + 2, both.size)
        assertEquals(both, records(there, remoteToken, rClinic.id))

        // Again: nothing new on either side.
        sync(state)
        assertEquals(both, records(here, token, clinic.id))
        assertEquals(both, records(there, remoteToken, rClinic.id))

        // R-11: a sync time only for the account's own record, and never ahead.
        val now = System.currentTimeMillis()
        assertEquals(ApiResult.Rejected, rApi.create(remoteToken, rClinic.id, doc, Consultation(reason = "X", authorEmail = "otra@clinica.com"), now - 1000))
        assertEquals(ApiResult.Rejected, rApi.create(remoteToken, rClinic.id, doc, Consultation(reason = "X", authorEmail = email), now + 3_600_000))
        assertEquals(both, records(there, remoteToken, rClinic.id))
    }

    /** R-22 (A02): the sync's listings leave one SYNC_PULL per patient and day on each server, no READ, and a second pass nothing. */
    @Test
    fun syncListingsLeaveOneSyncPullADay() = runBlocking {
        val here = startServer()
        val there = startServer()
        val email = "doc@clinica.com"
        val token = (AuthApi(server = { here }).register(email, "secreto123") as AuthResult.Success).session.token
        val clinic = ClinicApi(server = { here }).save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val branch = clinic.branches.single().id
        PatientApi(server = { here }).create(
            token, clinic.id,
            PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = branch),
        ).value()
        ConsultationApi(server = { here }).create(token, clinic.id, "1700000001", Consultation(reason = "Tos", branchId = branch)).value()

        val remoteToken = connectRemote(there, email, "secreto123")
        suspend fun sync(state: SyncState) = SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() }.state
        val state = sync(SyncState())
        suspend fun log(url: String, t: String, id: Long) = ClinicApi(server = { url }).accessLog(t, id).value().entries
        val rid = ClinicApi(server = { there }).list(remoteToken).value().single().id
        val localBefore = log(here, token, clinic.id)
        val remoteBefore = log(there, remoteToken, rid)
        sync(state)
        assertEquals(localBefore, log(here, token, clinic.id)) // second pass, same day: no new line
        assertEquals(remoteBefore, log(there, remoteToken, rid))
        assertTrue(localBefore.none { it.action == AccessAction.READ })
        assertEquals(1, localBefore.count { it.action == AccessAction.SYNC_PULL && it.document == "1700000001" })
        // Its own and the desktop's, uploaded with the rest of its log (A04): two facts, on two servers.
        assertEquals(2, remoteBefore.count { it.action == AccessAction.SYNC_PULL && it.document == "1700000001" })
    }

    /** R-22 (A04): what a member did on this computer reaches the central log once, with its author and time. */
    @Test
    fun theDesktopLogReachesTheCentralServerOnce() = runBlocking {
        val here = startServer()
        val there = startServer()
        val token = (AuthApi(server = { here }).register("doc@clinica.com", "secreto123") as AuthResult.Success).session.token
        val clinics = ClinicApi(server = { here })
        val clinic = clinics.save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val branch = clinic.branches.single().id
        clinics.addMember(token, clinic.id, Member("ayudante@clinica.com", Role.WORKER, branch, staffType = StaffType.MEDICINA)).value()
        PatientApi(server = { here }).create(
            token, clinic.id,
            PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = branch),
        ).value()
        val helper = (AuthApi(server = { here }).register("ayudante@clinica.com", "secreto123") as AuthResult.Success).session.token
        PatientApi(server = { here }).get(helper, clinic.id, "1700000001").value()

        val remoteToken = connectRemote(there, "doc@clinica.com", "secreto123")
        suspend fun sync(state: SyncState) = SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() }.state
        var state = sync(SyncState())
        val rid = ClinicApi(server = { there }).list(remoteToken).value().single().id
        suspend fun central() = ClinicApi(server = { there }).accessLog(remoteToken, rid).value()
        val read = clinics.accessLog(token, clinic.id).value().entries.single { it.email == "ayudante@clinica.com" }
        assertEquals(1, central().entries.count { it == read.copy(clinicId = rid) }) // same author, patient, action and time
        assertTrue(central().intact)
        assertTrue(state.nodeId.isNotEmpty() && state.logCursors.containsKey(clinic.id))
        state = sync(state)
        assertEquals(1, central().entries.count { it == read.copy(clinicId = rid) }) // a second sync doesn't duplicate
    }

    /**
     * A05 (R-12): a pass cut halfway (this computer's server stops answering) finishes on the next one, from the state
     * saved after the failure, without duplicating patients or consultations on the server.
     */
    @Test
    fun aPassCutHalfwayFinishesNextTimeWithoutDuplicates() = runBlocking {
        suspend fun setUp(): List<String> {
            val here = startServer()
            val there = startServer()
            val token = (AuthApi(server = { here }).register("doc@clinica.com", "secreto123") as AuthResult.Success).session.token
            val clinic = ClinicApi(server = { here }).save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
            val branch = clinic.branches.single().id
            val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = branch)
            PatientApi(server = { here }).create(token, clinic.id, ana).value()
            PatientApi(server = { here }).create(token, clinic.id, ana.copy(firstName = "Luis", document = "1700000002")).value()
            ConsultationApi(server = { here }).create(token, clinic.id, "1700000001", Consultation(reason = "Tos", branchId = branch)).value()
            return listOf(here, there, token, connectRemote(there, "doc@clinica.com", "secreto123"))
        }
        // How many calls a whole pass makes to this computer's server, to cut the real one in the middle.
        var calls = 0
        setUp().let { (here, there, token, remoteToken) ->
            SyncEngine(there, token, remoteToken, SyncState(), localUrl = { calls++; here }).run()
        }
        val cutAfter = calls / 2
        val (here, there, token, remoteToken) = setUp()
        calls = 0
        val cut = SyncEngine(there, token, remoteToken, SyncState(), localUrl = { if (++calls > cutAfter) "http://127.0.0.1:1" else here })
        assertFailsWith<SyncFailure> { cut.run() } // NETWORK (CLIENT_OUTDATED once another test set clientOutdated)

        val done = SyncEngine(there, token, remoteToken, cut.state, localUrl = { here }).apply { run() }.state
        val rid = ClinicApi(server = { there }).list(remoteToken).value().single().id
        assertEquals(setOf("1700000001", "1700000002"), PatientApi(server = { there }).list(remoteToken, rid).value().map { it.document }.toSet())
        assertEquals(1, ConsultationApi(server = { there }).list(remoteToken, rid, "1700000001").value().size)
        assertEquals(done, SyncEngine(there, token, remoteToken, done, localUrl = { here }).apply { run() }.state.copy(lastSync = done.lastSync))
    }

    /** A12 (R-25, R-26): after each pass the desktop tells the central server how it is, with this computer's id. */
    @Test
    fun theDesktopReportsItsHealthAfterEachSync() = runBlocking {
        val here = startServer()
        val there = startServer()
        val token = (AuthApi(server = { here }).register("doc@clinica.com", "secreto123") as AuthResult.Success).session.token
        val clinic = ClinicApi(server = { here }).save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val remoteToken = connectRemote(there, "doc@clinica.com", "secreto123")
        val state = SyncEngine(there, token, remoteToken, SyncState(), localUrl = { here }) { lid, s ->
            assertEquals(clinic.id, lid)
            NodeTelemetry(s.nodeId, APP_VERSION, s.lastSync, null, s.conflicts.size, backupLastOkAt = null, localLogIntact = true)
        }.apply { run() }.state
        val rid = ClinicApi(server = { there }).list(remoteToken).value().single().id
        val node = ClinicApi(server = { there }).nodes(remoteToken, rid).value().single()
        assertEquals(state.nodeId, node.nodeId)
        assertNotNull(node.lastSyncOkAt)
        assertEquals(state.nodeId, SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() }.state.nodeId) // kept
    }

    /** A12: a report the server refuses (here, a bad node id) leaves the sync as good as it was. */
    @Test
    fun aRefusedReportDoesntFailTheSync() = runBlocking {
        val here = startServer()
        val there = startServer()
        val token = (AuthApi(server = { here }).register("doc@clinica.com", "secreto123") as AuthResult.Success).session.token
        ClinicApi(server = { here }).save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val remoteToken = connectRemote(there, "doc@clinica.com", "secreto123")
        val state = SyncEngine(there, token, remoteToken, SyncState(), localUrl = { here }) { _, s ->
            NodeTelemetry("Torres", APP_VERSION, s.lastSync, null, 0, null, null)
        }.apply { run() }.state
        assertNotNull(state.lastSync)
        assertEquals(1, ClinicApi(server = { there }).list(remoteToken).value().size)
    }

    /** A08 (R-03): two clinics with the same name are two clinics on the server too. */
    @Test
    fun twoClinicsWithTheSameNameStayTwo() = runBlocking {
        val here = startServer()
        val there = startServer()
        val token = (AuthApi(server = { here }).register("doc@clinica.com", "secreto123") as AuthResult.Success).session.token
        val clinics = ClinicApi(server = { here })
        repeat(2) { clinics.save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. $it")))).value() }
        val remoteToken = connectRemote(there, "doc@clinica.com", "secreto123")
        SyncEngine(there, token, remoteToken, SyncState(), localUrl = { here }).run()
        val remote = ClinicApi(server = { there }).list(remoteToken).value()
        assertEquals(clinics.list(token).value().map { it.uid }.toSet(), remote.map { it.uid }.toSet())
        assertEquals(listOf("Norte", "Norte"), remote.map { it.name })
    }

    /**
     * A08 (R-03): with the id file lost, a clinic and a branch renamed on the server still pair up by uid: nothing is
     * duplicated, and the rename comes down (a one-sided change, merged without a base as after a restore).
     */
    @Test
    fun losingTheIdFileDoesntDuplicateARenamedClinicOrBranch() = runBlocking {
        val here = startServer()
        val there = startServer()
        val token = (AuthApi(server = { here }).register("doc@clinica.com", "secreto123") as AuthResult.Success).session.token
        val clinics = ClinicApi(server = { here })
        clinics.save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val remoteToken = connectRemote(there, "doc@clinica.com", "secreto123")
        val state = SyncEngine(there, token, remoteToken, SyncState(), localUrl = { here }).apply { run() }.state
        val rClinics = ClinicApi(server = { there })
        val rClinic = rClinics.list(remoteToken).value().single()
        rClinics.save(remoteToken, rClinic.copy(name = "Norte Centro", branches = rClinic.branches.map { it.copy(name = "Principal") })).value()

        SyncEngine(there, token, remoteToken, SyncState(base = state.base), localUrl = { here }).run()
        val remote = rClinics.list(remoteToken).value().single()
        assertEquals("Norte Centro" to listOf("Principal"), remote.name to remote.branches.map { it.name })
        val local = clinics.list(token).value().single()
        assertEquals("Norte Centro" to listOf("Principal"), local.name to local.branches.map { it.name })
    }

    /**
     * A10 (R-11, R-12): an edit made on one side only reaches the other with who made it and when, marked as synced;
     * a merge of both sides is the syncer's, now.
     */
    @Test
    fun aDesktopEditKeepsItsAuthorAndTimeButAMergeIsTheSyncersNow() = runBlocking {
        val here = startServer()
        val there = startServer()
        val token = (AuthApi(server = { here }).register("doc@clinica.com", "secreto123") as AuthResult.Success).session.token
        val clinic = ClinicApi(server = { here }).save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val patients = PatientApi(server = { here })
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id)
        patients.create(token, clinic.id, ana).value()
        val remoteToken = connectRemote(there, "doc@clinica.com", "secreto123")
        suspend fun sync(state: SyncState) = SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() }.state
        var state = sync(SyncState())
        val rClinic = ClinicApi(server = { there }).list(remoteToken).value().single()
        val rPatients = PatientApi(server = { there })

        val edited = patients.update(token, clinic.id, ana.copy(phone = "0991234567")).value().updatedAt
        Thread.sleep(50)
        state = sync(state)
        val kept = rPatients.versions(remoteToken, rClinic.id, "1700000001").value().single()
        assertEquals(Triple("doc@clinica.com", edited, true), Triple(kept.replacedBy, kept.replacedAt, kept.viaSync))
        assertTrue(patients.versions(token, clinic.id, "1700000001").value().none { it.viaSync }) // nothing came back here

        // Both sides changed: the merge written on each is no one edit, so it isn't declared.
        patients.update(token, clinic.id, ana.copy(phone = "0990000000")).value()
        val rAna = rPatients.get(remoteToken, rClinic.id, "1700000001").value()
        rPatients.update(remoteToken, rClinic.id, rAna.copy(email = "ana@correo.com")).value()
        sync(state)
        assertFalse(rPatients.versions(remoteToken, rClinic.id, "1700000001").value().first().viaSync)
        assertFalse(patients.versions(token, clinic.id, "1700000001").value().first().viaSync)
    }

    /**
     * A16 (R-02, R-03, R-12): a document corrected on either side reaches the other: the patient pairs by uid, nobody
     * is duplicated, and the consultations stay with the patient on both sides, under the document they were written with.
     */
    @Test
    fun aCorrectedDocumentTravelsBothWays() = runBlocking {
        val here = startServer()
        val there = startServer()
        val token = (AuthApi(server = { here }).register("doc@clinica.com", "secreto123") as AuthResult.Success).session.token
        val clinic = ClinicApi(server = { here }).save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val patients = PatientApi(server = { here })
        val temporary = "76543210987654321"
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = temporary, birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, documentType = DocumentType.SIN_DOCUMENTO, branchId = clinic.branches.single().id)
        patients.create(token, clinic.id, ana).value()
        ConsultationApi(server = { here }).create(token, clinic.id, temporary, Consultation(reason = "Tos")).value()
        val remoteToken = connectRemote(there, "doc@clinica.com", "secreto123")
        suspend fun sync(state: SyncState) = SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() }.state
        var state = sync(SyncState())
        val rClinic = ClinicApi(server = { there }).list(remoteToken).value().single()
        val rPatients = PatientApi(server = { there })

        // Corrected on the server: comes down.
        val rAna = rPatients.get(remoteToken, rClinic.id, temporary).value()
        rPatients.update(remoteToken, rClinic.id, rAna.copy(document = "1710034065", documentType = DocumentType.CEDULA), temporary).value()
        state = sync(state)
        assertEquals(listOf("1710034065"), patients.list(token, clinic.id).value().map { it.document })
        assertEquals(listOf("Tos"), ConsultationApi(server = { here }).list(token, clinic.id, "1710034065").value().map { it.reason })

        // Corrected here (it was mistyped again, say): goes up.
        val local = patients.get(token, clinic.id, "1710034065").value()
        patients.update(token, clinic.id, local.copy(document = "0926687856"), "1710034065").value()
        sync(state)
        assertEquals(listOf("0926687856"), rPatients.list(remoteToken, rClinic.id).value().map { it.document })
        assertEquals(1, ConsultationApi(server = { there }).list(remoteToken, rClinic.id, "0926687856").value().size)
        assertEquals(1, ConsultationApi(server = { here }).list(token, clinic.id, temporary).value().size) // the old number still finds it
    }

    /** A08 (R-11, R-12): a clinical record pairs by uid, even when the two servers disagree on its creation time. */
    @Test
    fun clinicalRecordsPairByUid() = runBlocking {
        val here = startServer()
        val there = startServer()
        val token = (AuthApi(server = { here }).register("doc@clinica.com", "secreto123") as AuthResult.Success).session.token
        val clinic = ClinicApi(server = { here }).save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id)
        PatientApi(server = { here }).create(token, clinic.id, ana).value()
        val remoteToken = connectRemote(there, "doc@clinica.com", "secreto123")
        suspend fun sync(state: SyncState) = SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() }.state
        val state = sync(SyncState())
        val rClinic = ClinicApi(server = { there }).list(remoteToken).value().single()

        // The same consultation reached both servers with different clocks (a sync time declared on one of them).
        val sent = Consultation(reason = "Tos", uid = newUid(), authorEmail = "doc@clinica.com")
        ConsultationApi(server = { here }).create(token, clinic.id, ana.document, sent).value()
        ConsultationApi(server = { there }).create(remoteToken, rClinic.id, ana.document, sent, System.currentTimeMillis() - 60_000).value()
        sync(sync(state))
        assertEquals(listOf(sent.uid), ConsultationApi(server = { here }).list(token, clinic.id, ana.document).value().map { it.uid })
        assertEquals(listOf(sent.uid), ConsultationApi(server = { there }).list(remoteToken, rClinic.id, ana.document).value().map { it.uid })
    }

    /** F9 (R-10, R-12, R-11): an exam order with its result goes up with its time and links, once. */
    @Test
    fun examOrderAndResultReachTheOtherSide() = runBlocking {
        val here = startServer()
        val there = startServer()
        val email = "doc@clinica.com"
        val token = (AuthApi(server = { here }).register(email, "secreto123") as AuthResult.Success).session.token
        AuthApi(server = { here }).saveProfile(token, Profile(name = "Dra. Ana", cedula = "0102030400", profession = Profession.MEDICINE, acessRegistration = "1005-2019-123")).value()
        val clinic = ClinicApi(server = { here }).save(token, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value()
        val doc = "1700000001"
        PatientApi(server = { here }).create(token, clinic.id, PatientSummary(firstSurname = "Torres", firstName = "Ana", document = doc, birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id)).value()
        val consultations = ConsultationApi(server = { here })
        consultations.create(token, clinic.id, doc, Consultation(reason = "Tos")).value()
        val second = consultations.create(token, clinic.id, doc, Consultation(reason = "Control", diagnoses = listOf(Diagnosis("J06.9", "", DiagnosisKind.DEFINITIVO)))).value()
        val exams = ExamOrderApi(server = { here })
        val order = exams.create(token, clinic.id, doc, ExamOrder(second.id, items = listOf("Glucosa"), indication = "Control")).value()
        val pdf = "%PDF-1.4 resultado".toByteArray()
        exams.attach(token, clinic.id, doc, order.id, ExamResult(kotlin.io.encoding.Base64.encode(pdf))).value()
        Thread.sleep(20) // so the server's clock at sync time can't pass for the original

        val remoteToken = connectRemote(there, email, "secreto123")
        suspend fun sync(state: SyncState) = SyncEngine(there, token, remoteToken, state, localUrl = { here }).apply { run() }.state
        val state = sync(SyncState())
        val rClinic = ClinicApi(server = { there }).list(remoteToken).value().single()
        val rExams = ExamOrderApi(server = { there })
        val copy = rExams.list(remoteToken, rClinic.id, doc).value().single()
        val local = exams.list(token, clinic.id, doc).value().single()
        assertEquals(local.createdAt to local.items, copy.createdAt to copy.items)
        assertEquals(local.uid, copy.uid)
        assertEquals("Control", ConsultationApi(server = { there }).list(remoteToken, rClinic.id, doc).value().single { it.id == copy.consultationId }.reason)
        assertEquals("J06.9", copy.diagnosis?.code)
        assertEquals(local.resultAt, copy.resultAt)
        assertContentEquals(pdf, rExams.result(remoteToken, rClinic.id, doc, copy.id).value())

        sync(state)
        assertEquals(1, rExams.list(remoteToken, rClinic.id, doc).value().size)
        assertEquals(1, exams.list(token, clinic.id, doc).value().size)
    }

    private val paracetamol = Medication(genericName = "Zzmed", concentration = "10 mg", form = "Tableta", route = "Oral", unit = "tableta")

    /** Two servers, the clinic "Norte" created here by its administrator, and a syncer for any account. */
    private inner class MedicationSetup {
        val here = startServer()
        val there = startServer()
        val files = mutableMapOf<String, String>()
        val storage = object : SyncStorage {
            override fun read(name: String) = files[name]
            override fun write(name: String, text: String) { files[name] = text }
        }
        val clinics = ClinicApi(server = { here })
        val local = MedicationApi(server = { here })
        val central = MedicationApi(server = { there })
        suspend fun account(email: String) = (AuthApi(server = { here }).register(email, "secreto123") as AuthResult.Success).session.token
        val owner = runBlocking { account("doc@clinica.com") }
        val norte = runBlocking { clinics.save(owner, Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).value() }
        suspend fun sync(email: String, token: String) = SyncController(storage, there, email, token, localUrl = { here }).apply {
            assertTrue(connect("secreto123"))
            sync()
            assertNull(error)
        }
        suspend fun remoteNorte() = ClinicApi(server = { there }).list(connectRemote(there, "doc@clinica.com", "secreto123")).value().single()
        suspend fun remoteToken() = connectRemote(there, "doc@clinica.com", "secreto123")
    }

    /** The clinic seeded on creation here and again when it is uploaded: the same uids on both sides, nothing doubled. */
    @Test
    fun seededCatalogIsNotDuplicatedBySync() = runBlocking {
        val s = MedicationSetup()
        s.sync("doc@clinica.com", s.owner)
        val seeded = s.local.list(s.owner, s.norte.id, includeHidden = true).value()
        val onCentral = s.central.list(s.remoteToken(), s.remoteNorte().id, includeHidden = true).value()
        assertTrue(seeded.size >= 60)
        assertEquals(seeded.size, onCentral.size)
        assertEquals(seeded.map { it.uid }.toSet(), onCentral.map { it.uid }.toSet())
    }

    @Test
    fun newMedicationTravelsBothWays() = runBlocking {
        val s = MedicationSetup()
        s.sync("doc@clinica.com", s.owner)
        val token = s.remoteToken()
        val rid = s.remoteNorte().id
        s.local.create(s.owner, s.norte.id, paracetamol).value()
        s.central.create(token, rid, paracetamol.copy(genericName = "Yymed")).value()
        s.sync("doc@clinica.com", s.owner)
        assertEquals("10 mg", s.central.list(token, rid, "zzmed").value().single().concentration)
        assertEquals("Tableta", s.local.list(s.owner, s.norte.id, "yymed").value().single().form)
        assertEquals(s.local.list(s.owner, s.norte.id).value().size, s.central.list(token, rid).value().size)
    }

    @Test
    fun newerEditWins() = runBlocking {
        val s = MedicationSetup()
        s.sync("doc@clinica.com", s.owner)
        val token = s.remoteToken()
        val rid = s.remoteNorte().id
        val l = s.local.list(s.owner, s.norte.id).value().first()
        val r = s.central.list(token, rid).value().single { it.uid == l.uid }
        s.local.update(s.owner, s.norte.id, l.copy(brandName = "Local")).value()
        delay(20)
        s.central.update(token, rid, r.copy(brandName = "Central")).value()
        s.sync("doc@clinica.com", s.owner)
        assertEquals("Central", s.local.list(s.owner, s.norte.id).value().single { it.uid == l.uid }.brandName)
        assertEquals("Central", s.central.list(token, rid).value().single { it.uid == l.uid }.brandName)
        // Hiding travels too.
        s.local.update(s.owner, s.norte.id, s.local.list(s.owner, s.norte.id).value().single { it.uid == l.uid }.copy(hidden = true)).value()
        s.sync("doc@clinica.com", s.owner)
        assertTrue(s.central.list(token, rid, includeHidden = true).value().single { it.uid == l.uid }.hidden)
    }

    /** Edits made before the first sync must beat the central's untouched seed, which is created later. */
    @Test
    fun editsBeforeFirstSyncSurviveTheCentralSeed() = runBlocking {
        val s = MedicationSetup()
        val rows = s.local.list(s.owner, s.norte.id).value()
        val edited = rows[0]
        val hidden = rows[1]
        s.local.update(s.owner, s.norte.id, edited.copy(brandName = "Editada")).value()
        s.local.update(s.owner, s.norte.id, hidden.copy(hidden = true)).value()
        s.sync("doc@clinica.com", s.owner)
        val token = s.remoteToken()
        val rid = s.remoteNorte().id
        for (list in listOf(s.local.list(s.owner, s.norte.id, includeHidden = true).value(), s.central.list(token, rid, includeHidden = true).value())) {
            assertEquals("Editada", list.single { it.uid == edited.uid }.brandName)
            assertTrue(list.single { it.uid == hidden.uid }.hidden)
        }
    }

    /** A second desktop seeds the downloaded clinic locally; that untouched seed must not overwrite the central edit. */
    @Test
    fun secondDeviceKeepsCentralEditAndDoesNotRevertIt() = runBlocking {
        val s = MedicationSetup()
        s.sync("doc@clinica.com", s.owner)
        val token = s.remoteToken()
        val rid = s.remoteNorte().id
        val row = s.central.list(token, rid).value().first()
        s.central.update(token, rid, row.copy(brandName = "Central")).value()
        val here2 = startServer()
        val owner2 = (AuthApi(server = { here2 }).register("doc@clinica.com", "secreto123") as AuthResult.Success).session.token
        val files2 = mutableMapOf<String, String>()
        val storage2 = object : SyncStorage {
            override fun read(name: String) = files2[name]
            override fun write(name: String, text: String) { files2[name] = text }
        }
        SyncController(storage2, s.there, "doc@clinica.com", owner2, localUrl = { here2 }).apply {
            assertTrue(connect("secreto123"))
            sync()
            assertNull(error)
        }
        val clinic2 = ClinicApi(server = { here2 }).list(owner2).value().single()
        assertEquals("Central", MedicationApi(server = { here2 }).list(owner2, clinic2.id).value().single { it.uid == row.uid }.brandName)
        assertEquals("Central", s.central.list(token, rid).value().single { it.uid == row.uid }.brandName)
    }

    /** A member who prescribes uploads its additions; reception can't write the catalog and its sync still works. */
    @Test
    fun memberDoctorUploadsReceptionOnlyDownloads() = runBlocking {
        val s = MedicationSetup()
        val matriz = s.norte.branches.single().id
        s.clinics.addMember(s.owner, s.norte.id, Member("medico@clinica.com", Role.WORKER, matriz, staffType = StaffType.MEDICINA)).value()
        s.clinics.addMember(s.owner, s.norte.id, Member("recepcion@clinica.com", Role.WORKER, matriz, staffType = StaffType.RECEPCION)).value()
        val doctor = s.account("medico@clinica.com")
        val reception = s.account("recepcion@clinica.com")
        s.sync("doc@clinica.com", s.owner)
        val token = s.remoteToken()
        val rid = s.remoteNorte().id

        s.local.create(doctor, s.norte.id, paracetamol).value()
        assertTrue(s.central.list(token, rid, "zzmed").value().isEmpty())
        s.sync("medico@clinica.com", doctor)
        assertEquals(1, s.central.list(token, rid, "zzmed").value().size)

        // Reception can't create (403 here): its sync neither fails nor sends anything up.
        assertEquals(ApiResult.Rejected, s.local.create(reception, s.norte.id, paracetamol.copy(genericName = "Yymed")))
        val before = s.central.list(token, rid, includeHidden = true).value().size
        s.sync("recepcion@clinica.com", reception)
        assertEquals(before, s.central.list(token, rid, includeHidden = true).value().size)
    }
}
