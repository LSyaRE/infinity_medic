package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ClinicService
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.clinics.Province
import com.luminesway.infinityclinic.clinics.Typology
import com.luminesway.infinityclinic.patients.DocumentType
import com.luminesway.infinityclinic.patients.PatientService
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.SYNC_COPY_HEADER
import com.luminesway.infinityclinic.patients.Sex
import com.luminesway.infinityclinic.patients.today
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import kotlin.io.encoding.Base64
import com.luminesway.infinityclinic.auth.Profile
import kotlin.test.*
import kotlin.time.Duration.Companion.days
import com.luminesway.infinityclinic.auth.PasswordConfirmation
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

/** Clinics per account, patients per clinic, and opt-in sharing between an account's clinics. */
class PatientTest {
    private val ana = PatientSummary(
        firstSurname = "  Torres ", firstName = " Ana ", document = " 1700000001 ", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE,
        phone = "  ", allergies = "Penicilina", bloodType = "O+",
    )
    private val tinyPng = Base64.encode(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0))

    private class Api(val client: HttpClient, val token: String?) {
        suspend fun send(method: HttpMethod, path: String, body: Any? = null) = client.request(path) {
            this.method = method
            token?.let(::bearerAuth)
            if (body != null) { contentType(ContentType.Application.Json); setBody(body) }
        }
        suspend fun clinics() = send(HttpMethod.Get, "/clinics").body<List<Clinic>>()
        suspend fun newClinic(c: Clinic) = send(HttpMethod.Post, "/clinics", c)
        /** The list; [full] for sync's whole records (F1 T5), the list view has no clinical data. */
        suspend fun patients(clinic: Long, full: Boolean = false) = send(HttpMethod.Get, "/clinics/$clinic/patients" + if (full) "?full=1" else "")
        suspend fun newPatient(clinic: Long, p: PatientSummary) = send(HttpMethod.Post, "/clinics/$clinic/patients", p)
    }

    private fun ApplicationTestBuilder.jsonClient() = createClient { install(ContentNegotiation) { json() } }

    private suspend fun ApplicationTestBuilder.signUp(email: String): Api {
        val client = jsonClient()
        val token = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(Credentials(email, "secreto123"))
        }.body<AuthResponse>().token
        return Api(client, token)
    }

    @Test
    fun editingAPatientKeepsTheReplacedVersion() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val norte = doc.newClinic(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        val ana = ana.copy(branchId = norte.branches.single().id)
        doc.newPatient(norte.id, ana)
        val path = "/clinics/${norte.id}/patients/1700000001"

        val edited = doc.send(HttpMethod.Put, path, ana.copy(middleName = "María", allergies = "Penicilina, látex"))
        assertEquals(HttpStatusCode.OK, edited.status)
        val now = edited.body<PatientSummary>()
        assertEquals("Torres Ana María", now.fullName)
        assertEquals("1700000001", now.document) // A16: a correction of the document is DocumentChangeTest's
        assertEquals("Penicilina, látex", doc.patients(norte.id, full = true).body<List<PatientSummary>>().single().allergies)
        // R-12: version 1 is kept whole, with who replaced it (R-11).
        val kept = transaction(db) { PatientVersions.selectAll().single() }
        assertEquals(1, kept[PatientVersions.version])
        assertEquals("doc@clinica.com", kept[PatientVersions.replacedBy])
        assertTrue("Torres" in kept[PatientVersions.data])
        assertEquals(2, transaction(db) { Patients.selectAll().single()[Patients.version] })
        // R-14: the clinical data lives apart, in patient_clinical, with its own versions; none of it in patient_versions.
        assertFalse("Penicilina" in kept[PatientVersions.data])
        val clinical = transaction(db) { PatientClinical.selectAll().single() }
        assertEquals("Penicilina, látex" to 2, clinical[PatientClinical.allergies] to clinical[PatientClinical.version])
        val keptClinical = transaction(db) { PatientClinicalVersions.selectAll().single() }
        assertEquals("Penicilina" to "O+", keptClinical[PatientClinicalVersions.allergies] to keptClinical[PatientClinicalVersions.bloodType])
        assertEquals(1 to "doc@clinica.com", keptClinical[PatientClinicalVersions.version] to keptClinical[PatientClinicalVersions.replacedBy])
        // An edit that leaves the clinical data as it is adds no clinical version.
        doc.send(HttpMethod.Put, path, ana.copy(middleName = "Luisa", allergies = "Penicilina, látex"))
        assertEquals(1, transaction(db) { PatientClinicalVersions.selectAll().count() })

        assertEquals(HttpStatusCode.BadRequest, doc.send(HttpMethod.Put, path, ana.copy(firstSurname = " ")).status)
        assertEquals(HttpStatusCode.NotFound, doc.send(HttpMethod.Put, "/clinics/${norte.id}/patients/nadie", ana).status)
        assertEquals(HttpStatusCode.NotFound, signUp("otro@clinica.com").send(HttpMethod.Put, path, ana).status)
    }

    /** H17 (R-14, R-12, R-43): «Sin alergias conocidas» is stored and versioned with the clinical data, never with allergies. */
    @Test
    fun noKnownAllergiesRoundTripsAndIsVersioned() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val norte = doc.newClinic(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        val none = ana.copy(allergies = null, noKnownAllergies = true, branchId = norte.branches.single().id)
        assertEquals(HttpStatusCode.Created, doc.newPatient(norte.id, none).status)
        assertTrue(doc.patients(norte.id, full = true).body<List<PatientSummary>>().single().noKnownAllergies)
        assertFalse(doc.patients(norte.id).body<List<PatientSummary>>().single().noKnownAllergies) // the list has no clinical data
        val path = "/clinics/${norte.id}/patients/1700000001"
        assertEquals(HttpStatusCode.BadRequest, doc.send(HttpMethod.Put, path, none.copy(allergies = "Látex")).status)
        val edited = doc.send(HttpMethod.Put, path, none.copy(allergies = "Látex", noKnownAllergies = false)).body<PatientSummary>()
        assertEquals("Látex" to false, edited.allergies to edited.noKnownAllergies)
        assertTrue(transaction(db) { PatientClinicalVersions.selectAll().single()[PatientClinicalVersions.noKnownAllergies] })
    }

    @Test
    fun representativeDocumentTypeIsStoredAndVersioned() = testApplication {
        // R-06, R-02 (F3): a minor's representative may identify with a passport; the type is kept and versioned.
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val norte = doc.newClinic(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        val minor = PatientSummary(
            firstSurname = "Torres", firstName = "Luis", document = "1710034065", birthDate = LocalDate(2020, 1, 1), sex = Sex.MALE,
            documentType = DocumentType.CEDULA, representativeName = "Rosa Torres", representativeRelation = "Madre",
            representativePhone = "0991234567", representativeDocumentType = DocumentType.PASAPORTE, representativeDocument = "AB123456",
            branchId = norte.branches.single().id,
        )
        assertEquals(HttpStatusCode.Created, doc.newPatient(norte.id, minor).status)
        assertEquals(HttpStatusCode.BadRequest, doc.newPatient(norte.id, minor.copy(document = "1700000001", representativeDocumentType = null)).status)
        val path = "/clinics/${norte.id}/patients/1710034065"
        assertEquals(DocumentType.PASAPORTE, doc.send(HttpMethod.Get, path).body<PatientSummary>().representativeDocumentType)
        doc.send(HttpMethod.Put, path, minor.copy(representativeDocumentType = DocumentType.CEDULA, representativeDocument = "1710034065"))
        assertEquals(DocumentType.CEDULA, doc.send(HttpMethod.Get, path).body<PatientSummary>().representativeDocumentType)
        assertTrue("PASAPORTE" in transaction(db) { PatientVersions.selectAll().single()[PatientVersions.data] })
    }

    @Test
    fun deletedClinicsDisappearWithTheirPatientsButStayStoredAndCanBeRestored() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val norte = doc.newClinic(Clinic(name = "Norte", sharePatients = true, branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        val sur = doc.newClinic(Clinic(name = "Sur", sharePatients = true, branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        assertEquals(HttpStatusCode.Created, doc.newPatient(norte.id, ana.copy(branchId = norte.branches.single().id)).status)
        assertEquals(1, doc.patients(sur.id).body<List<PatientSummary>>().size) // shared

        assertEquals(HttpStatusCode.NotFound, signUp("otro@clinica.com").send(HttpMethod.Delete, "/clinics/${norte.id}").status)
        assertEquals("Norte", doc.send(HttpMethod.Delete, "/clinics/${norte.id}").body<Clinic>().name)
        assertEquals(listOf("Sur"), doc.clinics().map { it.name })
        assertEquals(HttpStatusCode.NotFound, doc.patients(norte.id).status)
        assertEquals(emptyList(), doc.patients(sur.id).body<List<PatientSummary>>()) // its patients leave shared lists too
        assertEquals(HttpStatusCode.NotFound, doc.send(HttpMethod.Delete, "/clinics/${norte.id}").status) // already deleted
        // Logical: the rows are still there.
        assertEquals(1L, transaction(db) { Clinics.selectAll().where { Clinics.id eq norte.id }.single()[Clinics.deletedAt]?.let { 1L } })
        assertEquals(1L, transaction(db) { Patients.selectAll().where { Patients.clinicId eq norte.id }.count() })

        assertEquals(norte, doc.send(HttpMethod.Post, "/clinics/${norte.id}/restore").body<Clinic>())
        assertEquals(listOf("Norte", "Sur"), doc.clinics().map { it.name })
        assertEquals(1, doc.patients(norte.id).body<List<PatientSummary>>().size)
        assertEquals(HttpStatusCode.NotFound, doc.send(HttpMethod.Post, "/clinics/${norte.id}/restore").status) // not deleted
    }

    @Test
    fun closedAccountsCantSignInAndAreErasedAYearLaterKeepingTheirClinics() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val keep = signUp("otro@clinica.com")
        val norte = doc.newClinic(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        doc.newPatient(norte.id, ana.copy(branchId = norte.branches.single().id))
        doc.send(HttpMethod.Delete, "/clinics/${doc.newClinic(Clinic(name = "Vieja", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>().id}") // deleted ones are kept too
        val other = keep.newClinic(Clinic(name = "Ajena", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()

        suspend fun close(password: String) = doc.send(HttpMethod.Post, "/auth/delete-account", PasswordConfirmation(password)).status
        assertEquals(HttpStatusCode.Forbidden, close("equivocada")) // wrong password: nothing changes, still signed in
        assertEquals(HttpStatusCode.OK, doc.send(HttpMethod.Get, "/clinics").status)
        assertEquals(HttpStatusCode.OK, close("secreto123"))
        assertEquals(HttpStatusCode.Unauthorized, doc.send(HttpMethod.Get, "/clinics").status) // its sessions ended
        val wrong = doc.client.post("/auth/login") { contentType(ContentType.Application.Json); setBody(Credentials("doc@clinica.com", "otra-clave")) }
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)

        fun stored() = transaction(db) {
            listOf(
                Users.selectAll().where { Users.email eq "doc@clinica.com" }.count(),
                Clinics.selectAll().where { Clinics.ownerEmail eq "doc@clinica.com" }.count(),
                Clinics.selectAll().where { Clinics.formerOwnerEmail eq "doc@clinica.com" }.count(),
                Branches.selectAll().where { Branches.clinicId eq norte.id }.count(),
                Patients.selectAll().where { Patients.clinicId eq norte.id }.count(),
            )
        }
        val now = System.currentTimeMillis()
        assertEquals(0, purgeClosedAccounts(db, now + 364.days.inWholeMilliseconds)) // kept for a year...
        assertEquals(listOf(1L, 2L, 0L, 1L, 1L), stored())
        assertEquals(1, purgeClosedAccounts(db, now + 366.days.inWholeMilliseconds)) // ...then the account goes
        // R-31: the clinics, their branches and patients stay, under an owner no one can sign in as.
        assertEquals(listOf(0L, 0L, 2L, 1L, 1L), stored())
        assertEquals(listOf(other), keep.clinics()) // other accounts untouched
        // The e-mail is free again, but whoever takes it doesn't inherit the old clinics.
        val again = doc.client.post("/auth/register") { contentType(ContentType.Application.Json); setBody(Credentials("doc@clinica.com", "secreto123")) }
        assertEquals(HttpStatusCode.Created, again.status)
        val newcomer = Api(doc.client, again.body<AuthResponse>().token)
        assertEquals(emptyList(), newcomer.clinics())
        assertEquals(HttpStatusCode.NotFound, newcomer.send(HttpMethod.Post, "/clinics/${norte.id}/restore").status)
    }

    @Test
    fun signingInWithinTheYearReopensAClosedAccountWithItsData() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val norte = doc.newClinic(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        doc.send(HttpMethod.Post, "/auth/delete-account", PasswordConfirmation("secreto123"))

        suspend fun login() = doc.client.post("/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(Credentials("doc@clinica.com", "secreto123"))
        }.body<AuthResponse>()
        val back = login()
        assertTrue(back.restored)
        assertEquals(listOf(norte), Api(doc.client, back.token).clinics())
        assertFalse(login().restored) // only the sign-in that reopened it says so
        assertEquals(0, purgeClosedAccounts(db, System.currentTimeMillis() + 366.days.inWholeMilliseconds)) // no longer erased
        assertEquals(listOf(norte), Api(doc.client, back.token).clinics())
    }

    @Test
    fun adminRunsTheClinicHeadsManageTheirBranchsWorkersAndWorkersWorkWithPatients() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.newClinic(
            Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"), Branch(name = "Valle", address = "Av. 2"))),
        ).body<Clinic>()
        val (centro, valle) = clinic.branches
        suspend fun Api.members() = send(HttpMethod.Get, "/clinics/${clinic.id}/members")
        suspend fun Api.addMember(email: String, role: Role, branch: Branch) =
            send(HttpMethod.Post, "/clinics/${clinic.id}/members", Member(email, role, branch.id, staffType = StaffType.MEDICINA))
        suspend fun Api.removeMember(email: String) = send(HttpMethod.Delete, "/clinics/${clinic.id}/members/$email")

        // The administrator adds by e-mail, even before the person has an account.
        assertEquals(HttpStatusCode.Created, admin.addMember(" Jefe@Clinica.com ", Role.BRANCH_HEAD, centro).status)
        assertEquals(HttpStatusCode.Created, admin.addMember("lejos@clinica.com", Role.WORKER, valle).status)
        assertEquals(HttpStatusCode.Conflict, admin.addMember("jefe@clinica.com", Role.WORKER, valle).status) // one place per clinic
        assertEquals(listOf("IS_ADMIN"), admin.addMember("admin@clinica.com", Role.WORKER, centro).body<List<String>>())
        assertEquals(listOf("EMAIL_INVALID"), admin.addMember("jefe", Role.WORKER, centro).body<List<String>>())
        assertEquals(HttpStatusCode.Forbidden, admin.addMember("otro@clinica.com", Role.ADMIN, centro).status)
        assertEquals(listOf(false, false), admin.members().body<List<Member>>().map { it.registered })

        val head = signUp("jefe@clinica.com")
        assertEquals(Role.BRANCH_HEAD, head.clinics().single().role)
        assertEquals(centro.id, head.clinics().single().myBranchId)
        assertEquals(listOf("jefe@clinica.com"), head.members().body<List<Member>>().map { it.email }) // only their branch
        assertTrue(admin.members().body<List<Member>>().first { it.email == "jefe@clinica.com" }.registered)
        // Their profile's name and job title show in the team.
        head.send(HttpMethod.Put, "/auth/profile", Profile(name = "Carlos Mendoza", title = "Odontólogo"))
        val shown = admin.members().body<List<Member>>().first { it.email == "jefe@clinica.com" }
        assertEquals("Carlos Mendoza" to "Odontólogo", shown.name to shown.title)
        // A head adds and removes only workers of their own branch.
        assertEquals(HttpStatusCode.Created, head.addMember("ana@clinica.com", Role.WORKER, centro).status)
        assertEquals(HttpStatusCode.Forbidden, head.addMember("x@clinica.com", Role.WORKER, valle).status)
        assertEquals(HttpStatusCode.Forbidden, head.addMember("x@clinica.com", Role.BRANCH_HEAD, centro).status)
        assertEquals(HttpStatusCode.NotFound, head.removeMember("lejos@clinica.com").status) // another branch
        assertEquals(HttpStatusCode.NotFound, head.removeMember("jefe@clinica.com").status) // not themselves
        // Neither heads nor workers edit or delete the clinic.
        assertEquals(HttpStatusCode.NotFound, head.send(HttpMethod.Put, "/clinics/${clinic.id}", clinic.copy(name = "Mía")).status)
        assertEquals(HttpStatusCode.NotFound, head.send(HttpMethod.Delete, "/clinics/${clinic.id}").status)

        // A worker works with every patient of the clinic; theirs are recorded in their branch, whatever they send.
        val worker = signUp("ana@clinica.com")
        assertEquals(Role.WORKER, worker.clinics().single().role)
        assertEquals(HttpStatusCode.Forbidden, worker.members().status)
        assertEquals(HttpStatusCode.Created, admin.newPatient(clinic.id, ana.copy(branchId = valle.id)).status)
        val luis = ana.copy(firstSurname = "Paz", firstName = "Luis", document = "1700000002", branchId = valle.id)
        assertEquals(centro.id, worker.newPatient(clinic.id, luis).body<PatientSummary>().branchId)
        assertEquals(listOf("Centro", "Valle"), worker.patients(clinic.id).body<List<PatientSummary>>().map { it.branchName })
        assertEquals(HttpStatusCode.NotFound, worker.send(HttpMethod.Put, "/clinics/${clinic.id}", clinic).status)

        // Removed: the clinic is gone for them, patients included.
        assertEquals(HttpStatusCode.OK, head.removeMember("ana@clinica.com").status)
        assertEquals(emptyList(), worker.clinics())
        assertEquals(HttpStatusCode.NotFound, worker.patients(clinic.id).status)
        // A deleted clinic is gone for its team too.
        admin.send(HttpMethod.Delete, "/clinics/${clinic.id}")
        assertEquals(emptyList(), head.clinics())
    }

    /** C01: a member's staff type (R-21), role and branch change; only within what the caller may manage. */
    @Test
    fun aMemberIsEditedWithinWhatTheCallerManages() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.newClinic(
            Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"), Branch(name = "Valle", address = "Av. 2"))),
        ).body<Clinic>()
        val (centro, valle) = clinic.branches
        val members = "/clinics/${clinic.id}/members"
        admin.send(HttpMethod.Post, members, Member("jefe@clinica.com", Role.BRANCH_HEAD, centro.id, staffType = StaffType.MEDICINA))
        admin.send(HttpMethod.Post, members, Member("ana@clinica.com", Role.WORKER, centro.id, staffType = StaffType.RECEPCION))
        admin.send(HttpMethod.Post, members, Member("lejos@clinica.com", Role.WORKER, valle.id, staffType = StaffType.RECEPCION))

        // R-21: reception becomes nursing, so she now sees clinical data.
        val head = signUp("jefe@clinica.com")
        val ana = head.send(HttpMethod.Put, "$members/ana@clinica.com", Member("ana@clinica.com", Role.WORKER, centro.id, staffType = StaffType.ENFERMERIA))
        assertEquals(StaffType.ENFERMERIA, ana.body<Member>().staffType)
        assertEquals(StaffType.ENFERMERIA, signUp("ana@clinica.com").clinics().single().myStaffType)
        // A head can't promote, move to another branch, or touch someone outside their branch.
        assertEquals(HttpStatusCode.Forbidden, head.send(HttpMethod.Put, "$members/ana@clinica.com", Member("ana@clinica.com", Role.BRANCH_HEAD, centro.id)).status)
        assertEquals(HttpStatusCode.Forbidden, head.send(HttpMethod.Put, "$members/ana@clinica.com", Member("ana@clinica.com", Role.WORKER, valle.id)).status)
        assertEquals(HttpStatusCode.NotFound, head.send(HttpMethod.Put, "$members/lejos@clinica.com", Member("lejos@clinica.com", Role.WORKER, valle.id)).status)
        // The administrator moves and promotes; the e-mail in the path decides who, whatever the body says.
        val moved = admin.send(HttpMethod.Put, "$members/lejos@clinica.com", Member("otro@clinica.com", Role.BRANCH_HEAD, centro.id, staffType = StaffType.MEDICINA))
        assertEquals(Triple("lejos@clinica.com", Role.BRANCH_HEAD, centro.id), moved.body<Member>().let { Triple(it.email, it.role, it.branchId) })
        assertEquals(HttpStatusCode.NotFound, admin.send(HttpMethod.Put, "$members/nadie@clinica.com", Member("nadie@clinica.com", Role.WORKER, centro.id)).status)
    }

    @Test
    fun receptionSeesOnlyIdentificationWhileTheHealthChainSeesClinicalData() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.newClinic(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1")))).body<Clinic>()
        val centro = clinic.branches.single()
        assertEquals(StaffType.MEDICINA, clinic.myStaffType) // R-21: the administrator's own, picked on creation
        for ((email, type) in listOf("recepcion@clinica.com" to StaffType.RECEPCION, "medico@clinica.com" to StaffType.MEDICINA)) {
            admin.send(HttpMethod.Post, "/clinics/${clinic.id}/members", Member(email, Role.WORKER, centro.id, staffType = type))
        }
        admin.newPatient(clinic.id, ana.copy(branchId = centro.id))
        val path = "/clinics/${clinic.id}/patients/1700000001"

        // Reception: identification only, in the list and the record, and no clinical writes.
        val reception = signUp("recepcion@clinica.com")
        assertEquals(StaffType.RECEPCION, reception.clinics().single().myStaffType)
        assertNull(reception.patients(clinic.id).body<List<PatientSummary>>().single().allergies)
        val seen = reception.send(HttpMethod.Get, path).body<PatientSummary>()
        assertEquals(null to null, seen.allergies to seen.bloodType)
        assertEquals(HttpStatusCode.Forbidden, reception.send(HttpMethod.Put, path, seen.copy(allergies = "Látex")).status)
        assertEquals(HttpStatusCode.Forbidden, reception.newPatient(clinic.id, ana.copy(document = "1700000002")).status)
        // Editing the contact data leaves the clinical data it never saw untouched.
        assertEquals(HttpStatusCode.OK, reception.send(HttpMethod.Put, path, seen.copy(phone = "0999999999")).status)

        // Medicine sees and writes it.
        val doctor = signUp("medico@clinica.com")
        val record = doctor.send(HttpMethod.Get, path).body<PatientSummary>()
        assertEquals("Penicilina" to "0999999999", record.allergies to record.phone)
        assertEquals("Látex", doctor.send(HttpMethod.Put, path, record.copy(allergies = "Látex")).body<PatientSummary>().allergies)
    }

    @Test
    fun aCatastrophicPatientIsShownByDocumentOnlyTheHealthChainMarksItAndRevealingTheNameIsLogged() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.newClinic(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1")))).body<Clinic>()
        val centro = clinic.branches.single()
        admin.send(HttpMethod.Post, "/clinics/${clinic.id}/members", Member("recepcion@clinica.com", Role.WORKER, centro.id, staffType = StaffType.RECEPCION))
        admin.newPatient(clinic.id, ana.copy(branchId = centro.id, catastrophic = true))
        val path = "/clinics/${clinic.id}/patients/1700000001"

        // R-08: reception's list hides the name too, though it gets no other clinical data (R-21).
        val reception = signUp("recepcion@clinica.com")
        val listed = reception.patients(clinic.id).body<List<PatientSummary>>().single()
        assertEquals("1700000001" to null, listed.displayLabel to listed.allergies)
        // Only the health chain sets the mark: reception's is dropped, on creation and on edits.
        val created = reception.newPatient(clinic.id, PatientSummary("Pérez", "Luis", "1700000002", LocalDate(1990, 1, 1), sex = Sex.MALE, catastrophic = true))
        assertFalse(created.body<PatientSummary>().catastrophic)
        // The list row has no names (F1 T5): edits start from the record, as the app does.
        assertEquals("", listed.firstSurname)
        val opened = reception.send(HttpMethod.Get, path).body<PatientSummary>()
        assertTrue(reception.send(HttpMethod.Put, path, opened.copy(catastrophic = false)).body<PatientSummary>().catastrophic)

        // «Show name» is logged as REVEAL_NAME, by whom (R-22).
        assertEquals("Torres Ana", reception.send(HttpMethod.Post, "$path/reveal-name").body<PatientSummary>().fullName)
        assertEquals(HttpStatusCode.NotFound, reception.send(HttpMethod.Post, "/clinics/${clinic.id}/patients/nadie/reveal-name").status)
        val revealed = admin.send(HttpMethod.Get, "/clinics/${clinic.id}/access-log").body<AccessLog>().entries.first()
        assertEquals(Triple(AccessAction.REVEAL_NAME, "recepcion@clinica.com", "1700000001"), Triple(revealed.action, revealed.email, revealed.document))

        // Printed documents carry the document instead of the name.
        Loader.loadPDF(admin.send(HttpMethod.Get, "$path/pdf").body<ByteArray>()).use { pdf ->
            val text = PDFTextStripper().getText(pdf)
            assertTrue("1700000001" in text)
            assertFalse("Torres" in text, text)
        }
        // The health chain unmarks it; the replaced value is kept (R-12).
        val record = admin.send(HttpMethod.Get, path).body<PatientSummary>()
        assertFalse(admin.send(HttpMethod.Put, path, record.copy(catastrophic = false)).body<PatientSummary>().catastrophic)
        assertEquals("Torres Ana", reception.patients(clinic.id).body<List<PatientSummary>>().first { it.document == "1700000001" }.displayLabel)
    }

    /** R-32: an erasure request removes the contact everywhere, history and exports included, but no identification or clinical data. */
    @Test
    fun anErasureRequestRemovesTheContactEvenFromOldVersionsButKeepsIdentificationAndClinicalData() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.newClinic(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1")))).body<Clinic>()
        admin.send(HttpMethod.Post, "/clinics/${clinic.id}/members", Member("recepcion@clinica.com", Role.WORKER, clinic.branches.single().id, staffType = StaffType.RECEPCION))
        val withContact = ana.copy(
            branchId = clinic.branches.single().id, phone = "0991111111", email = "ana@correo.com", address = "Calle 1",
            emergencyName = "Luis Torres", emergencyRelation = "Hermano", emergencyPhone = "0992222222",
        )
        admin.newPatient(clinic.id, withContact)
        val path = "/clinics/${clinic.id}/patients/1700000001"
        admin.send(HttpMethod.Put, path, withContact.copy(phone = "0993333333", allergies = "Látex")) // version 1 keeps the first phone
        admin.send(HttpMethod.Put, path, withContact.copy(phone = "0994444444", allergies = "Látex")) // version 2, the second

        // Only the administrator answers it (403 for the rest); unknown patients are 404.
        assertEquals(HttpStatusCode.Forbidden, signUp("recepcion@clinica.com").send(HttpMethod.Post, "$path/erase-contact").status)
        assertEquals(HttpStatusCode.NotFound, admin.send(HttpMethod.Post, "/clinics/${clinic.id}/patients/nadie/erase-contact").status)
        val erased = admin.send(HttpMethod.Post, "$path/erase-contact").body<PatientSummary>()
        assertEquals(erased.withoutContact(), erased)
        assertNotNull(erased.contactErasedAt)
        // Identification and clinical data stay.
        assertEquals("Torres Ana" to "Látex", erased.fullName to erased.allergies)
        assertEquals("Penicilina", transaction(db) { PatientClinicalVersions.selectAll().single()[PatientClinicalVersions.allergies] })

        // No contact left in the stored versions (none added, none lost), nor in the patient's export.
        val versions = transaction(db) { PatientVersions.selectAll().map { it[PatientVersions.data] } }
        assertEquals(2, versions.size)
        val gone = listOf("0991111111", "0992222222", "0993333333", "0994444444", "ana@correo.com", "Calle 1", "Luis Torres", "Hermano")
        for (data in versions) {
            assertTrue("Torres" in data, data)
            for (value in gone) assertFalse(value in data, data)
        }
        val export = admin.send(HttpMethod.Get, "$path/export").bodyAsText()
        for (value in gone) assertFalse(value in export, export)

        // The request is recorded, and logged (R-22).
        val request = transaction(db) { ErasureRequests.selectAll().single() }
        assertEquals("1700000001" to "admin@clinica.com", request[ErasureRequests.document] to request[ErasureRequests.requestedBy])
        val logged = admin.send(HttpMethod.Get, "/clinics/${clinic.id}/access-log").body<AccessLog>().entries.single { it.action == AccessAction.ERASE_CONTACT }
        assertEquals("admin@clinica.com" to "1700000001", logged.email to logged.document)
    }

        @Test
    fun patientsAndTeamMembersAreDeletedLogicallyAndComeBack() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("admin@clinica.com")
        val norte = admin.newClinic(Clinic(name = "Norte", sharePatients = true, branches = listOf(Branch(name = "Centro", address = "Av. 1")))).body<Clinic>()
        val sur = admin.newClinic(Clinic(name = "Sur", sharePatients = true, branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        val centro = norte.branches.single()
        val stored = admin.newPatient(norte.id, ana.copy(branchId = centro.id)).body<PatientSummary>()
        assertEquals(norte.id, stored.clinicId)
        assertEquals(norte.id, admin.patients(sur.id).body<List<PatientSummary>>().single().clinicId) // shared: says whose it is

        // A worker may delete, only from the patient's own clinic.
        admin.send(HttpMethod.Post, "/clinics/${norte.id}/members", Member("ana@clinica.com", Role.WORKER, centro.id, staffType = StaffType.ENFERMERIA))
        val worker = signUp("ana@clinica.com")
        val path = "/clinics/${norte.id}/patients/${stored.document}"
        assertEquals(HttpStatusCode.NotFound, admin.send(HttpMethod.Delete, "/clinics/${sur.id}/patients/${stored.document}").status)
        assertEquals(stored.fullName, worker.send(HttpMethod.Delete, path).body<PatientSummary>().fullName)
        assertEquals(emptyList(), admin.patients(norte.id).body<List<PatientSummary>>())
        assertEquals(emptyList(), admin.patients(sur.id).body<List<PatientSummary>>())
        assertEquals(1L, transaction(db) { Patients.selectAll().where { Patients.document eq stored.document }.count() }) // still stored
        assertEquals(HttpStatusCode.Conflict, admin.newPatient(norte.id, ana.copy(branchId = centro.id)).status) // its document stays taken
        assertEquals(stored, worker.send(HttpMethod.Post, "$path/restore").body<PatientSummary>())
        assertEquals(listOf(stored), admin.patients(norte.id, full = true).body<List<PatientSummary>>())

        // Removing someone from the team is logical too, and adding them again revives them (with the new role).
        assertEquals(HttpStatusCode.OK, admin.send(HttpMethod.Delete, "/clinics/${norte.id}/members/ana@clinica.com").status)
        assertEquals(emptyList(), worker.clinics())
        assertEquals(emptyList(), admin.send(HttpMethod.Get, "/clinics/${norte.id}/members").body<List<Member>>())
        assertEquals(1L, transaction(db) { Members.selectAll().where { Members.email eq "ana@clinica.com" }.count() })
        val back = admin.send(HttpMethod.Post, "/clinics/${norte.id}/members", Member("ana@clinica.com", Role.BRANCH_HEAD, centro.id))
        assertEquals(HttpStatusCode.Created, back.status)
        assertEquals(Role.BRANCH_HEAD, worker.clinics().single().role)
    }

    @Test
    fun clinicsBelongToTheirAccount() = testApplication {
        application { module(testDatabase()) }
        assertEquals(HttpStatusCode.Unauthorized, Api(jsonClient(), null).send(HttpMethod.Get, "/clinics").status)

        val doc = signUp("doc@clinica.com")
        assertEquals(emptyList(), doc.clinics()) // a new account has none: the app asks to create one

        assertEquals(HttpStatusCode.BadRequest, doc.newClinic(Clinic(name = "  ", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).status)
        val badLogo = doc.newClinic(Clinic(name = "Sur", logo = Base64.encode("<svg/>".encodeToByteArray()), branches = listOf(Branch(name = "Matriz", address = "Av. 1"))))
        assertEquals(listOf("LOGO_NOT_IMAGE"), badLogo.body<List<String>>())

        val created = doc.newClinic(Clinic(name = "  Clínica   Norte ", logo = tinyPng, branches = listOf(Branch(name = "Matriz", address = "Av. 1"))))
        assertEquals(HttpStatusCode.Created, created.status)
        val norte = created.body<Clinic>()
        assertEquals("Clínica Norte", norte.name)
        assertEquals(listOf(norte), doc.clinics())

        assertNull(norte.logo) // A13: the list carries its hash; the bytes come from /logo
        val edited = doc.send(HttpMethod.Put, "/clinics/${norte.id}", norte.copy(name = "Norte"))
        assertEquals("Norte", edited.body<Clinic>().name)
        assertNotNull(doc.clinics().single().logoHash) // a null logo keeps it
        doc.send(HttpMethod.Delete, "/clinics/${norte.id}/logo")
        assertNull(doc.clinics().single().logoHash)

        // Another account can't see, edit or use it: 404, as if it didn't exist.
        val other = signUp("otro@clinica.com")
        assertEquals(emptyList(), other.clinics())
        assertEquals(HttpStatusCode.NotFound, other.send(HttpMethod.Put, "/clinics/${norte.id}", norte).status)
        assertEquals(HttpStatusCode.NotFound, other.patients(norte.id).status)
        assertEquals(HttpStatusCode.NotFound, other.newPatient(norte.id, ana).status)
    }

    @Test
    fun patientsAreValidatedAndStayInTheirClinicUnlessBothShare() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val norte = doc.newClinic(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        val sur = doc.newClinic(Clinic(name = "Sur", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()

        val atNorte = ana.copy(branchId = norte.branches.single().id)
        val created = doc.newPatient(norte.id, atNorte)
        assertEquals(HttpStatusCode.Created, created.status)
        val stored = created.body<PatientSummary>()
        assertEquals("Torres Ana", stored.fullName) // cleaned by the server
        assertNull(stored.phone) // blank becomes null

        assertEquals(HttpStatusCode.Conflict, doc.newPatient(norte.id, atNorte).status)
        assertEquals(HttpStatusCode.Created, doc.newPatient(sur.id, ana.copy(branchId = sur.branches.single().id)).status) // same document, other clinic
        val invalid = doc.newPatient(norte.id, atNorte.copy(document = "2", sex = null, bloodType = "Z+"))
        assertEquals(setOf("SEX_REQUIRED", "BLOOD_TYPE_INVALID"), invalid.body<List<String>>().toSet())

        doc.newPatient(norte.id, atNorte.copy(firstSurname = "Paz", firstName = "Luis", document = "1700000002"))
        suspend fun documents(clinic: Long) = doc.patients(clinic).body<List<PatientSummary>>().map { it.document }
        assertEquals(listOf("1700000002", "1700000001"), documents(norte.id)) // newest first
        assertEquals(listOf("1700000001"), documents(sur.id))

        // Only Norte shares: it still sees only its own, and so does Sur. Sharing needs both sides.
        doc.send(HttpMethod.Put, "/clinics/${norte.id}", norte.copy(sharePatients = true))
        assertEquals(2, documents(norte.id).size)
        assertEquals(1, documents(sur.id).size)

        doc.send(HttpMethod.Put, "/clinics/${sur.id}", sur.copy(sharePatients = true))
        assertEquals(3, documents(norte.id).size)
        assertEquals(3, documents(sur.id).size)
    }

    @Test
    fun theDocumentIsOneRecordNumberAcrossSharingClinicsAndACedulaIsChecked() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val norte = doc.newClinic(Clinic(name = "Norte", sharePatients = true, branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        val sur = doc.newClinic(Clinic(name = "Sur", sharePatients = true, branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        val valle = doc.newClinic(Clinic(name = "Valle", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        val cedula = ana.copy(documentType = DocumentType.CEDULA)
        fun Clinic.branch() = branches.single().id

        // R-02: a cédula must pass its check digit; a passport has none.
        val bad = doc.newPatient(norte.id, cedula.copy(document = "1700000002", branchId = norte.branch()))
        assertEquals(listOf("DOCUMENT_INVALID"), bad.body<List<String>>())
        val passport = doc.newPatient(norte.id, ana.copy(document = "AB123", documentType = DocumentType.PASAPORTE, branchId = norte.branch()))
        assertEquals(DocumentType.PASAPORTE, passport.body<PatientSummary>().documentType)

        // R-03: the same document can't be registered again in a clinic that shares with Norte, only in one that doesn't.
        assertEquals(DocumentType.CEDULA, doc.newPatient(norte.id, cedula.copy(branchId = norte.branch())).body<PatientSummary>().documentType)
        val again = doc.newPatient(sur.id, cedula.copy(branchId = sur.branch()))
        assertEquals(HttpStatusCode.Conflict, again.status)
        assertEquals(listOf("DOCUMENT_TAKEN"), again.body<List<String>>())
        assertEquals(HttpStatusCode.Created, doc.newPatient(valle.id, cedula.copy(branchId = valle.branch())).status)
    }

    @Test
    fun aMinorIsRegisteredOnlyWithALegalRepresentative() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val norte = doc.newClinic(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        val minor = ana.copy(birthDate = today().minus(10, DateTimeUnit.YEAR), branchId = norte.branches.single().id)

        // R-06: a minor without representative is rejected; with one, it is stored and sent back.
        val bad = doc.newPatient(norte.id, minor)
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        assertEquals(listOf("REPRESENTATIVE_REQUIRED"), bad.body<List<String>>())
        val withRep = minor.copy(
            representativeName = " Luis  Torres ", representativeDocument = "1710034065",
            representativeRelation = "Padre", representativePhone = "0991234567",
        )
        assertEquals(HttpStatusCode.Created, doc.newPatient(norte.id, withRep).status)
        val stored = doc.patients(norte.id).body<List<PatientSummary>>().single()
        assertEquals("Luis Torres", stored.representativeName)
        assertEquals("1710034065", stored.representativeDocument)
        assertFalse(stored.missingRepresentative(today()))

        // C24: an update can't take the representative away, nor make an adult incapable without one.
        val path = "/clinics/${norte.id}/patients/${stored.document}"
        assertEquals(listOf("REPRESENTATIVE_REQUIRED"), doc.send(HttpMethod.Put, path, stored.copy(representativePhone = null)).body<List<String>>())
        val adult = doc.newPatient(norte.id, ana.copy(document = "1700000002", branchId = norte.branches.single().id)).body<PatientSummary>()
        val incapable = doc.send(HttpMethod.Put, "/clinics/${norte.id}/patients/${adult.document}", adult.copy(legallyIncapable = true))
        assertEquals(HttpStatusCode.BadRequest, incapable.status)

        // A record from before R-06 is not new: a sync copy of it goes in, and it stays saveable without one.
        val legacy = minor.copy(document = "1700000003")
        val copy = doc.client.post("/clinics/${norte.id}/patients") {
            bearerAuth(doc.token!!); header(SYNC_COPY_HEADER, "1"); contentType(ContentType.Application.Json); setBody(legacy)
        }
        assertEquals(HttpStatusCode.Created, copy.status)
        val saved = doc.send(HttpMethod.Put, "/clinics/${norte.id}/patients/1700000003", legacy.copy(phone = "0990000000"))
        assertEquals(HttpStatusCode.OK, saved.status)
        assertTrue(saved.body<PatientSummary>().missingRepresentative(today())) // still shown as missing
    }

    @Test
    fun branchesShareTheClinicsPatientsAndEachPatientRecordsItsBranch() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        // Branches can come with the new clinic...
        val dup = doc.newClinic(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "A"), Branch(name = " centro ", address = "B"))))
        assertEquals(listOf("BRANCH_DUPLICATE"), dup.body<List<String>>())
        val norte = doc.newClinic(Clinic(name = "Norte", branches = listOf(Branch(name = "  Centro ", address = "Av. 6 de Diciembre"), Branch(name = "Valle", address = "Av. Ilaló", city = "Quito")))).body<Clinic>()
        assertEquals(listOf("Centro", "Valle"), norte.branches.map { it.name })
        assertEquals("Quito", norte.branches[1].city)
        val contact = doc.newClinic(Clinic(name = "Sur", taxId = " 1790012345001 ", phone = "02 222 3333", email = "sur@clinica.com", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        assertEquals(contact, doc.clinics().single { it.id == contact.id })
        assertEquals("1790012345001", contact.taxId)
        assertEquals(listOf("BRANCH_ADDRESS_REQUIRED"), doc.newClinic(Clinic(name = "X", branches = listOf(Branch(name = "Y")))).body<List<String>>())
        doc.newClinic(Clinic(name = "X", taxId = "179001234500", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).let { // a RUC is 13 digits
            assertEquals(HttpStatusCode.BadRequest, it.status)
            assertEquals(listOf("TAX_ID_INVALID"), it.body<List<String>>())
        }
        val (centro, valle) = norte.branches

        // ...or be added later; one left out of the edit is kept, since patients may point at it.
        val edited = doc.send(HttpMethod.Put, "/clinics/${norte.id}", norte.copy(branches = listOf(valle, Branch(name = "Cumbayá", address = "Av. Interoceánica"))))
        assertEquals(listOf("Centro", "Valle", "Cumbayá"), edited.body<Clinic>().branches.map { it.name })
        assertEquals(edited.body<Clinic>(), doc.clinics().single { it.id == norte.id })

        // R-50: each branch keeps its typology, RUES Unicódigo and ACESS permit expiry; R-44: and its province (C32).
        val legal = valle.copy(typology = Typology.SPECIALTY_PRACTICE, ruesCode = " 0012345 ", permitExpiresOn = LocalDate(2027, 3, 31), province = Province.PICHINCHA)
        doc.send(HttpMethod.Put, "/clinics/${norte.id}", norte.copy(branches = listOf(legal)))
        val reread = doc.clinics().single { it.id == norte.id }.branches.single { it.id == valle.id }
        assertEquals(legal.copy(ruesCode = "0012345"), reread)

        // With branches, the patient must say which one registers it, and it must be this clinic's.
        assertEquals(listOf("BRANCH_REQUIRED"), doc.newPatient(norte.id, ana).body<List<String>>())
        assertEquals(listOf("BRANCH_REQUIRED"), doc.newPatient(norte.id, ana.copy(branchId = 999)).body<List<String>>())
        val created = doc.newPatient(norte.id, ana.copy(branchId = valle.id)).body<PatientSummary>()
        assertEquals(valle.id to "Valle", created.branchId to created.branchName)
        doc.newPatient(norte.id, ana.copy(document = "1700000002", branchId = centro.id))

        // Every branch sees all of the clinic's patients, each labeled with where it was registered.
        val list = doc.patients(norte.id).body<List<PatientSummary>>()
        assertEquals(listOf("Centro", "Valle"), list.map { it.branchName })

        // A clinic without branches (stored before every clinic needed one) ignores a branch id: there is nothing to record.
        val sur = (ClinicService(db).create("doc@clinica.com", Clinic(name = "Vieja")) as ClinicService.Created.New).clinic
        assertNull(doc.newPatient(sur.id, ana.copy(branchId = valle.id)).body<PatientSummary>().branchId)
    }

    @Test
    fun dataSurvivesRestart() {
        val db = testDatabase()
        var clinicId = 0L
        testApplication {
            application { module(db) }
            val doc = signUp("doc@clinica.com")
            val norte = doc.newClinic(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
            clinicId = norte.id
            doc.newPatient(clinicId, ana.copy(branchId = norte.branches.single().id))
        }
        testApplication {
            application { module(db) }
            val client = jsonClient()
            val token = client.post("/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(Credentials("doc@clinica.com", "secreto123"))
            }.body<AuthResponse>().token
            val api = Api(client, token)
            assertEquals("Norte", api.clinics().single().name)
            val list = api.patients(clinicId, full = true).body<List<PatientSummary>>()
            assertEquals("Penicilina", list.single().allergies)
        }
    }
}
