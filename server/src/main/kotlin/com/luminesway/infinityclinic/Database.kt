package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.consultations.IssuerColumns
import com.luminesway.infinityclinic.auth.ACCOUNT_RETENTION_DAYS
import com.luminesway.infinityclinic.auth.AuthEvents
import com.luminesway.infinityclinic.auth.MfaRecoveryCodes
import com.luminesway.infinityclinic.auth.Sessions
import com.luminesway.infinityclinic.clinics.ClinicService
import com.luminesway.infinityclinic.clinics.ExportService
import org.jetbrains.exposed.v1.core.DatabaseConfig
import org.jetbrains.exposed.v1.core.inList
import org.flywaydb.core.Flyway
import org.sqlite.SQLiteConfig
import org.sqlite.SQLiteDataSource
import javax.sql.DataSource
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.statements.api.ExposedBlob
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert
import kotlin.time.Duration.Companion.days
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.sqlite.mc.SQLiteMCChacha20Config
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.HexFormat
import java.util.Properties

object Users : Table("users") {
    val email = varchar("email", 320)
    val passwordHash = varchar("password_hash", 255)
    /** When the account was closed; the account (not its clinics) is erased [ACCOUNT_RETENTION_DAYS] later (see [purgeClosedAccounts]). */
    val deletedAt = long("deleted_at").nullable()
    // The profile (see core Profile): all optional, so accounts from before it need nothing.
    val name = varchar("name", 80).nullable()
    val phone = varchar("phone", 80).nullable()
    val title = varchar("title", 80).nullable()
    // R-42: the ACESS registration keeps the old "license" column, so values typed before it was named are kept.
    val acessRegistration = varchar("license", 80).nullable()
    val photo = text("photo").nullable() // Base64 PNG/JPEG, at most ~1 MB decoded
    val cedula = varchar("cedula", 10).nullable()
    val profession = varchar("profession", 16).nullable() // Profession name
    val specialty = varchar("specialty", 80).nullable()
    // F4, R-24: the TOTP second factor (see auth/MfaService.kt). Account data, never synced: each server enrolls its own.
    val mfaSecret = varchar("mfa_secret", 64).nullable()
    val mfaPendingSecret = varchar("mfa_pending_secret", 64).nullable()
    val mfaEnabledAt = long("mfa_enabled_at").nullable()
    /** The last TOTP step accepted: a code is never accepted twice. */
    val mfaLastStep = long("mfa_last_step").nullable()
    override val primaryKey = PrimaryKey(email)
}

/** Clinics belong to the account that created them. */
object Clinics : Table("clinics") {
    val id = long("id").autoIncrement()
    /** A08: identity across servers, unique; the creating app's, or one made here. Never changes (R-03, R-12). */
    val uid = varchar("uid", UID_LENGTH).clientDefault { newUid() }.uniqueIndex()
    val ownerEmail = varchar("owner_email", 320).index()
    /** R-31: who owned it before their account was purged; [ownerEmail] then holds an unusable `purged:<id>` marker. */
    val formerOwnerEmail = varchar("former_owner_email", 320).nullable()
    val name = varchar("name", 80)
    val logo = text("logo").nullable() // Base64 PNG/JPEG, at most ~1 MB decoded
    val sharePatients = bool("share_patients").default(false)
    val taxId = varchar("tax_id", 80).nullable()
    val phone = varchar("phone", 80).nullable()
    val email = varchar("email", 320).nullable()
    /** R-21: the administrator's StaffType, picked when creating the clinic. */
    val ownerStaffType = varchar("owner_staff_type", 16).default("MEDICINA")
    val createdAt = long("created_at")
    /** Soft delete: a deleted clinic disappears with its branches and patients, but its rows stay and can be restored. */
    val deletedAt = long("deleted_at").nullable()
    /** R-33: when its administrator last downloaded the full export; an edit of the clinic clears it. Terminating needs it. */
    val exportedAt = long("exported_at").nullable()
    override val primaryKey = PrimaryKey(id)
}

/** Branches (sucursales) of a clinic. They share the clinic's patients. */
object Branches : Table("branches") {
    val id = long("id").autoIncrement()
    /** A08: identity across servers, unique; the creating app's, or one made here. Never changes (R-03, R-12). */
    val uid = varchar("uid", UID_LENGTH).clientDefault { newUid() }.uniqueIndex()
    val clinicId = long("clinic_id").references(Clinics.id).index()
    val name = varchar("name", 80)
    val address = varchar("address", 200).default("") // required by validation; "" only for branches made before addresses
    val city = varchar("city", 80).nullable()
    val phone = varchar("phone", 80).nullable()
    // R-50: Typology name, RUES Unicódigo and the ACESS permit's expiry as ISO yyyy-mm-dd.
    val typology = varchar("typology", 32).nullable()
    val ruesCode = varchar("rues_code", 80).nullable()
    val permitExpiresOn = varchar("permit_expires_on", 10).nullable()
    val province = varchar("province", 40).nullable() // R-44: Province name; null for branches made before it
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(id)
}

/**
 * People added to a clinic by e-mail (see Member in core): one [role] (BRANCH_HEAD or WORKER) in one branch.
 * Keyed by e-mail, not by account, so someone can be added before registering. The creator is not here: they are
 * the clinic's ADMIN through [Clinics.ownerEmail].
 */
object Members : Table("members") {
    val clinicId = long("clinic_id").references(Clinics.id)
    val email = varchar("email", 320).index()
    val role = varchar("role", 16)
    val branchId = long("branch_id").references(Branches.id)
    /** R-21: their StaffType. People added before it existed get RECEPCION, the least access, until re-added. */
    val staffType = varchar("staff_type", 16).default("RECEPCION")
    val createdAt = long("created_at")
    /** Removed from the team (soft): no access, but the record stays; adding the e-mail again revives the row. */
    val deletedAt = long("deleted_at").nullable()
    override val primaryKey = PrimaryKey(clinicId, email)
}

/**
 * Each patient belongs to one clinic; the same document may exist in two clinics that don't share patients (R-03).
 * [branchId] is the branch that registered it (null for clinics without branches, or patients from before them).
 */
object Patients : Table("patients") {
    val clinicId = long("clinic_id").references(Clinics.id)
    /** R-02: the current document; A16: an attribute that can be corrected, every one it had is in [PatientDocuments]. */
    val document = varchar("document", 32)
    /** A16 (R-03): the patient's identity, the same on every server; made like [Clinics.uid] (A08), never changes. */
    val uid = varchar("uid", UID_LENGTH).clientDefault { newUid() }.uniqueIndex()
    // R-01: names as on the cédula. 200, not MAX_NAME_PART: first_name holds whole names from before the split.
    val firstSurname = varchar("first_surname", 200)
    val secondSurname = varchar("second_surname", 200).nullable()
    val firstName = varchar("first_name", 200)
    val middleName = varchar("middle_name", 200).nullable()
    val nameNeedsReview = bool("name_needs_review").default(false)
    val documentType = varchar("document_type", 16).nullable() // R-02: DocumentType name; null = to be completed
    val birthDate = varchar("birth_date", 10) // ISO yyyy-mm-dd: sorts and compares correctly as text
    val sex = varchar("sex", 8).nullable()
    val phone = varchar("phone", 40).nullable()
    val email = varchar("email", 320).nullable()
    val address = varchar("address", 300).nullable()
    val emergencyName = varchar("emergency_name", 200).nullable()
    val emergencyRelation = varchar("emergency_relation", 80).nullable()
    val emergencyPhone = varchar("emergency_phone", 40).nullable()
    // R-06: legal representative of minors and the legally incapable; identification, not clinical (R-14).
    val legallyIncapable = bool("legally_incapable").default(false)
    val representativeName = varchar("representative_name", 200).nullable()
    val representativeDocument = varchar("representative_document", 32).nullable()
    val representativeRelation = varchar("representative_relation", 80).nullable()
    val representativePhone = varchar("representative_phone", 40).nullable()
    val representativeDocumentType = varchar("representative_document_type", 16).nullable() // DocumentType name; null = cédula (F3)
    val branchId = long("branch_id").references(Branches.id).nullable()
    val createdAt = long("created_at") // epoch millis, for "newest first"
    /** Soft delete: out of every list and search, still stored, and restorable. Its document stays taken in the clinic. */
    val deletedAt = long("deleted_at").nullable()
    /** Starts at 1 and goes up on every edit; earlier versions are kept in [PatientVersions] (R-12). */
    val version = integer("version").default(1)
    /** R-32: the latest [ErasureRequests] row's time, so lists carry it without a join. */
    val contactErasedAt = long("contact_erased_at").nullable()
    /** A10 (R-11): who last changed it and when; for an edit a sync brought, who made it and when (see PatientSummary). */
    val updatedBy = varchar("updated_by", 320).nullable()
    val updatedAt = long("updated_at").nullable()
    override val primaryKey = PrimaryKey(clinicId, document)
}

/**
 * R-02, R-03, R-12 (A16): every document a patient has had in its clinic, current or earlier, to its [Patients.uid].
 * A document stays reserved here for good, so the clinical rows keep the one they were written with and still find
 * their patient, and a paper record with an old number too. Insert-only; erased with the clinic (R-33).
 */
object PatientDocuments : Table("patient_documents") {
    val clinicId = long("clinic_id")
    val document = varchar("document", 32)
    val documentType = varchar("document_type", 16).nullable()
    val patientUid = varchar("patient_uid", UID_LENGTH).index()
    /** When it became the patient's document, and who gave it (R-11). */
    val since = long("since")
    val by = varchar("by", 320)
    override val primaryKey = PrimaryKey(clinicId, document)
}

/**
 * R-32 (LOPDP art. 15): every data erasure request answered, who answered it ([requestedBy], the account that ran it)
 * and when. Proof that it was handled; it holds no personal data beyond the document. No foreign keys, like the access
 * log, so it survives a clinic's purge.
 */
object ErasureRequests : Table("erasure_requests") {
    val id = long("id").autoIncrement()
    val clinicId = long("clinic_id").index()
    val document = varchar("document", 32)
    val requestedBy = varchar("requested_by", 320)
    val at = long("at")
    override val primaryKey = PrimaryKey(id)
}

/**
 * R-12: a patient is never overwritten in place without a trace. Before an edit, the version being replaced is kept
 * here whole (as PatientSummary JSON), with who replaced it and when (R-11). The live row is the newest version.
 * R-14: since clinical data moved to [PatientClinical] the JSON carries no clinical fields (older rows may still).
 */
object PatientVersions : Table("patient_versions") {
    val clinicId = long("clinic_id").references(Clinics.id)
    val document = varchar("document", 32)
    val version = integer("version")
    val data = text("data")
    val replacedBy = varchar("replaced_by", 320)
    val replacedAt = long("replaced_at")
    /** A10 (R-11): a sync brought this edit; [replacedBy]/[replacedAt] are then what it declared, [receivedAt] when it came. */
    val viaSync = bool("via_sync").default(false)
    val receivedAt = long("received_at").nullable()
    override val primaryKey = PrimaryKey(clinicId, document, version)
}

/**
 * R-14: a patient's clinical data, kept apart from the identification in [Patients] (same key). No row = none recorded.
 * [version] starts at 1 and goes up on every change; the replaced values go to [PatientClinicalVersions] (R-12).
 */
object PatientClinical : Table("patient_clinical") {
    val clinicId = long("clinic_id") // no foreign key: the old patients table had none, and its rows must all move
    val document = varchar("document", 32)
    val bloodType = varchar("blood_type", 3).nullable()
    val allergies = text("allergies").nullable()
    val conditions = text("conditions").nullable()
    val medications = text("medications").nullable()
    val catastrophic = bool("catastrophic").default(false) // R-08
    val noKnownAllergies = bool("no_known_allergies").default(false) // H17: asked, none known; not the same as no row
    val version = integer("version").default(1)
    override val primaryKey = PrimaryKey(clinicId, document)
}

/** R-12: each replaced version of a [PatientClinical] row, with who replaced it and when (R-11). Insert-only. */
object PatientClinicalVersions : Table("patient_clinical_versions") {
    val clinicId = long("clinic_id")
    val document = varchar("document", 32)
    val version = integer("version")
    val bloodType = varchar("blood_type", 3).nullable()
    val allergies = text("allergies").nullable()
    val conditions = text("conditions").nullable()
    val medications = text("medications").nullable()
    val catastrophic = bool("catastrophic").default(false) // R-08
    val noKnownAllergies = bool("no_known_allergies").default(false) // H17
    val replacedBy = varchar("replaced_by", 320)
    val replacedAt = long("replaced_at")
    /** A10 (R-11): a sync brought this edit; [replacedBy]/[replacedAt] are then what it declared, [receivedAt] when it came. */
    val viaSync = bool("via_sync").default(false)
    val receivedAt = long("received_at").nullable()
    override val primaryKey = PrimaryKey(clinicId, document, version)
}

/**
 * R-10: consultations (form 002), apart from the patient's identification (R-14). R-12: rows are only inserted, never
 * updated or deleted; a correction is a new row whose [replacesId] points at the one it corrects (unique, so a version
 * is corrected once and the history stays a single line). No foreign key to users: purging an account keeps them (R-31).
 */
object Consultations : Table("consultations") {
    val id = long("id").autoIncrement()
    /** A08: identity across servers, unique; the creating app's, or one made here. Never changes (R-03, R-12). */
    val uid = varchar("uid", UID_LENGTH).clientDefault { newUid() }.uniqueIndex()
    val clinicId = long("clinic_id").references(Clinics.id)
    val document = varchar("document", 32)
    val branchId = long("branch_id").references(Branches.id).nullable()
    val authorEmail = varchar("author_email", 320) // R-11: from the token
    val createdAt = long("created_at") // server clock, or the original one a sync declared (see receivedAt)
    val receivedAt = long("received_at").nullable() // S05, R-11: when a desktop sync brought it; null if made here
    val attendedAt = long("attended_at") // R-26: when the patient was seen; createdAt unless typed in from paper
    val transcribedFromPaper = bool("transcribed_from_paper").default(false)
    val attendedDayOnly = bool("attended_day_only").default(false) // R-11 (C26): attendedAt is a day's start, no time given
    val reason = text("reason")
    val history = text("history").nullable()
    val currentIllness = text("current_illness").nullable()
    val vitals = text("vitals") // Vitals JSON
    val exam = text("exam").nullable()
    val plan = text("plan").nullable()
    val replacesId = long("replaces_id").references(id).nullable().uniqueIndex()
    override val primaryKey = PrimaryKey(id)

    init {
        index(false, clinicId, document)
    }
}

/** R-13: each consultation's diagnoses, in the order given, with code system and version. Insert-only, like [Consultations]. */
object ConsultationDiagnoses : Table("consultation_diagnoses") {
    val consultationId = long("consultation_id").references(Consultations.id)
    val position = integer("position")
    val code = varchar("code", 16)
    val description = text("description")
    val system = varchar("system", 16)
    val version = varchar("version", 16)
    val kind = varchar("kind", 16)
    override val primaryKey = PrimaryKey(consultationId, position)
}

/**
 * R-44: rest certificates, each from one consultation. R-12: insert-only like [Consultations]; annulling one is a new
 * row whose [replacesId] points at it (unique: annulled once). Dates are ISO yyyy-mm-dd; the diagnosis is copied with
 * its code system and version (R-13), so the certificate reads the same whatever happens to the catalog.
 */
object RestCertificates : Table("rest_certificates") {
    val id = long("id").autoIncrement()
    /** A08: identity across servers, unique; the creating app's, or one made here. Never changes (R-03, R-12). */
    val uid = varchar("uid", UID_LENGTH).clientDefault { newUid() }.uniqueIndex()
    val consultationId = long("consultation_id").references(Consultations.id)
    val clinicId = long("clinic_id").references(Clinics.id)
    val document = varchar("document", 32)
    val authorEmail = varchar("author_email", 320) // R-11: from the token
    val createdAt = long("created_at")
    val receivedAt = long("received_at").nullable() // as in Consultations
    val fromDate = varchar("from_date", 10)
    val toDate = varchar("to_date", 10)
    val diagnosisCode = varchar("diagnosis_code", 16)
    val diagnosisDescription = text("diagnosis_description")
    val diagnosisKind = varchar("diagnosis_kind", 16)
    val diagnosisSystem = varchar("diagnosis_system", 16)
    val diagnosisVersion = varchar("diagnosis_version", 16)
    val hospitalizedFrom = varchar("hospitalized_from", 10).nullable()
    val hospitalizedTo = varchar("hospitalized_to", 10).nullable()
    val deliveredOn = varchar("delivered_on", 10).nullable()
    val symptomatic = bool("symptomatic").nullable()
    val employer = varchar("employer", 80).nullable()
    val jobTitle = varchar("job_title", 80).nullable()
    internal val issuer = IssuerColumns(this) // R-11, R-42: the author's profile when issued
    val replacesId = long("replaces_id").references(id).nullable().uniqueIndex()
    override val primaryKey = PrimaryKey(id)

    init {
        index(false, clinicId, document)
    }
}

/**
 * R-43: prescriptions, each tied to the consultation it was written in. R-12: insert-only, like [Consultations]; voiding
 * or reissuing is a new row whose [replacesId] points at the original (unique: a prescription is replaced once).
 */
object Prescriptions : Table("prescriptions") {
    val id = long("id").autoIncrement()
    /** A08: identity across servers, unique; the creating app's, or one made here. Never changes (R-03, R-12). */
    val uid = varchar("uid", UID_LENGTH).clientDefault { newUid() }.uniqueIndex()
    val clinicId = long("clinic_id").references(Clinics.id)
    val document = varchar("document", 32)
    val consultationId = long("consultation_id").references(Consultations.id)
    val authorEmail = varchar("author_email", 320) // R-11: from the token
    val issuedAt = long("issued_at") // server clock, or the original one a sync declared
    val receivedAt = long("received_at").nullable() // as in Consultations
    val status = varchar("status", 16) // PrescriptionStatus name
    val controlled = bool("controlled")
    val items = text("items") // List<PrescriptionItem> JSON
    val warningSigns = text("warning_signs").nullable() // R-43 (F3): tear-off indications
    val recommendations = text("recommendations").nullable()
    internal val issuer = IssuerColumns(this) // R-11, R-42: the author's profile when issued
    val replacesId = long("replaces_id").references(id).nullable().uniqueIndex()
    override val primaryKey = PrimaryKey(id)

    init {
        index(false, clinicId, document)
    }
}

/**
 * R-15: informed consents (form 024), each taken in one consultation. R-12: insert-only, like [Consultations]; revoking
 * is a new row whose [replacesId] points at the accepted one (unique: revoked once). [procedure] is the
 * ConsentProcedure JSON (sections a–f), null on a revocation. The representative who signed is copied from the patient
 * (R-06), and the professional's profile with [issuer] (R-11, R-42).
 */
object Consents : Table("consents") {
    val id = long("id").autoIncrement()
    /** A08: identity across servers, unique; the creating app's, or one made here. Never changes (R-03, R-12). */
    val uid = varchar("uid", UID_LENGTH).clientDefault { newUid() }.uniqueIndex()
    val consultationId = long("consultation_id").references(Consultations.id)
    val clinicId = long("clinic_id").references(Clinics.id)
    val document = varchar("document", 32)
    val authorEmail = varchar("author_email", 320) // R-11: from the token
    val createdAt = long("created_at") // server clock, or the original one a sync declared
    val receivedAt = long("received_at").nullable() // as in Consultations
    val status = varchar("status", 16) // ConsentStatus name
    val procedure = text("procedure").nullable()
    val refusedToSign = bool("refused_to_sign").default(false)
    val witnessName = varchar("witness_name", 80).nullable()
    val witnessDocument = varchar("witness_document", 80).nullable()
    val representativeName = varchar("representative_name", 200).nullable()
    val representativeDocument = varchar("representative_document", 32).nullable()
    val representativeRelation = varchar("representative_relation", 80).nullable()
    val representativePhone = varchar("representative_phone", 40).nullable()
    val representativeDocumentType = varchar("representative_document_type", 16).nullable() // DocumentType name; null = cédula (F3)
    internal val issuer = IssuerColumns(this)
    val replacesId = long("replaces_id").references(id).nullable().uniqueIndex()
    override val primaryKey = PrimaryKey(id)

    init {
        index(false, clinicId, document)
    }
}

/** R-15: the signed paper of a consent, scanned (PNG, JPEG or PDF in Base64). Added once per consent, never replaced (R-12). */
object ConsentAttachments : Table("consent_attachments") {
    val consentId = long("consent_id").references(Consents.id)
    val data = text("data")
    val uploadedBy = varchar("uploaded_by", 320)
    val uploadedAt = long("uploaded_at")
    val receivedAt = long("received_at").nullable() // as in Consultations
    override val primaryKey = PrimaryKey(consentId)
}

/**
 * F9: laboratory and imaging orders (forms 010 / 012), each written in one consultation. R-12: insert-only; annulling
 * is a new row whose [replacesId] points at the order (unique: annulled once). [items] is the List<String> JSON; the
 * diagnosis is the consultation's copy (R-13), null when it had none. The author's profile with [issuer] (R-11).
 */
object ExamOrders : Table("exam_orders") {
    val id = long("id").autoIncrement()
    /** A08: identity across servers, unique; the creating app's, or one made here. Never changes (R-03, R-12). */
    val uid = varchar("uid", UID_LENGTH).clientDefault { newUid() }.uniqueIndex()
    val clinicId = long("clinic_id").references(Clinics.id)
    val document = varchar("document", 32)
    val consultationId = long("consultation_id").references(Consultations.id)
    val authorEmail = varchar("author_email", 320) // R-11: from the token
    val createdAt = long("created_at") // server clock, or the original one a sync declared
    val receivedAt = long("received_at").nullable() // as in Consultations
    val kind = varchar("kind", 16) // ExamKind name
    val status = varchar("status", 16) // ExamOrderStatus name
    val items = text("items")
    val indication = text("indication")
    val diagnosisCode = varchar("diagnosis_code", 16).nullable()
    val diagnosisDescription = text("diagnosis_description").nullable()
    val diagnosisKind = varchar("diagnosis_kind", 16).nullable()
    val diagnosisSystem = varchar("diagnosis_system", 16).nullable()
    val diagnosisVersion = varchar("diagnosis_version", 16).nullable()
    internal val issuer = IssuerColumns(this)
    val replacesId = long("replaces_id").references(id).nullable().uniqueIndex()
    override val primaryKey = PrimaryKey(id)

    init {
        index(false, clinicId, document)
    }
}

/** F9: the scanned result of an exam order (PNG, JPEG or PDF in Base64). Added once per order, never replaced (R-12). */
object ExamResults : Table("exam_results") {
    val orderId = long("order_id").references(ExamOrders.id)
    val data = text("data")
    val uploadedBy = varchar("uploaded_by", 320)
    val uploadedAt = long("uploaded_at")
    val receivedAt = long("received_at").nullable() // as in Consultations
    override val primaryKey = PrimaryKey(orderId)
}

/** R-25: breach notices from the operator to the clinics they affect (see core Incident). */
object Incidents : Table("incidents") {
    val id = long("id").autoIncrement()
    val createdAt = long("created_at")
    val title = varchar("title", 200)
    val body = text("body")
    /** Comma-separated clinic ids. ponytail: scanned in Kotlin; a join table if incidents ever number in thousands. */
    val affectedClinicIds = text("affected_clinic_ids")
    override val primaryKey = PrimaryKey(id)
}

/** R-25: proof of when each clinic saw a notice, and who in it pressed «Entendido». */
object IncidentAcks : Table("incident_acks") {
    val incidentId = long("incident_id").references(Incidents.id)
    val clinicId = long("clinic_id") // no foreign key: the proof outlives a purged clinic
    val email = varchar("email", 320)
    val at = long("at")
    override val primaryKey = PrimaryKey(incidentId, clinicId)
}

/**
 * R-33 (C06): the export the account purge takes of each clinic before handing it to a `purged:<id>` owner, as nobody
 * is left who could download one. Inside the database so it is encrypted with it (R-23); erased when the clinic is
 * terminated. No foreign key, like the access log.
 */
object ClinicExports : Table("clinic_exports") {
    val id = long("id").autoIncrement()
    val clinicId = long("clinic_id").index()
    val createdAt = long("created_at")
    val zip = blob("zip")
    override val primaryKey = PrimaryKey(id)
}

/**
 * R-22: who did what with which patient's record, and when. Append-only and hash-chained: see
 * [com.luminesway.infinityclinic.audit.logAccess]. No foreign keys, so the account purge never has to touch it; a
 * terminated clinic's lines are erased with it (R-33, see [com.luminesway.infinityclinic.audit.eraseAccessLogOf]).
 */
object AccessLogTable : Table("access_log") {
    val id = long("id").autoIncrement()
    val at = long("at")
    val email = varchar("email", 320)
    val clinicId = long("clinic_id").index()
    val document = varchar("document", 32)
    val action = varchar("action", 16)
    /** The team member a MEMBER_ action was about; null on patient lines. */
    val member = varchar("member", 320).nullable()
    /** What a MEMBER_ action gave them (R-21), as JSON of [com.luminesway.infinityclinic.audit.MemberChange]; null otherwise. */
    val change = text("member_change").nullable()
    /** How [hash] is computed and chained (R-22): 2 = SHA-256, one chain per clinic (A03). F6 adds 3 (keyed). */
    val hashVersion = integer("hash_version")
    val prevHash = varchar("prev_hash", 64)
    val hash = varchar("hash", 64)
    /** A04: the desktop (node id) a line was uploaded from, its hash and chain version there; null for lines written here. */
    val originNode = varchar("origin_node", 36).nullable()
    val originHash = varchar("origin_hash", 64).nullable()
    val originVersion = integer("origin_version").nullable()
    /** A04: when an uploaded line reached this server ([at] stays the time it happened). */
    val receivedAt = long("received_at").nullable()
    override val primaryKey = PrimaryKey(id)

    init {
        // A02: the daily SYNC_PULL check looks lines up by clinic, patient and time.
        index("access_log_clinic_document_at", false, clinicId, document, at)
        // A04: a resent batch doesn't duplicate; several NULLs (lines written here) don't collide.
        uniqueIndex("access_log_origin", originNode, originHash)
    }
}

/**
 * R-22 (A03): the newest hash of each clinic's access-log chain, rewritten in the transaction that adds a line.
 * On PostgreSQL, SERIALIZABLE with retries (A07) keeps two writers of one clinic from forking its chain; the
 * FOR UPDATE read makes the second one wait and keeps it right under READ COMMITTED too. Other clinics don't
 * wait. Erased with the clinic's lines when it terminates (R-33).
 */
object AccessLogHeads : Table("access_log_head") {
    val clinicId = long("clinic_id")
    val lastHash = varchar("last_hash", 64)
    override val primaryKey = PrimaryKey(clinicId)
}

/** F8: a clinic's specialty catalog. Removing one is soft ([deletedAt]): hours and appointments may still point at it. */
object Specialties : Table("specialties") {
    val id = long("id").autoIncrement()
    val clinicId = long("clinic_id").references(Clinics.id).index()
    val name = varchar("name", 80)
    val deletedAt = long("deleted_at").nullable()
    override val primaryKey = PrimaryKey(id)
}

/**
 * A clinic's medication catalog. [hidden] instead of deleting. [updatedBy] is an e-mail with no foreign key to users,
 * like [Members] (R-31). The base list (CNMB, no controlled substances: R-43 §1.3) is copied in when the clinic is created.
 */
object Medications : Table("medications") {
    val id = long("id").autoIncrement()
    val uid = varchar("uid", UID_LENGTH).uniqueIndex()
    val clinicId = long("clinic_id").references(Clinics.id).index()
    val genericName = varchar("generic_name", 80)
    val brandName = varchar("brand_name", 80).nullable()
    val concentration = varchar("concentration", 80)
    val form = varchar("form", 80)
    val route = varchar("route", 80)
    val unit = varchar("unit", 80)
    val antimicrobial = bool("antimicrobial")
    val hidden = bool("hidden").default(false)
    val updatedAt = long("updated_at")
    val updatedBy = varchar("updated_by", 320)
    override val primaryKey = PrimaryKey(id)
}

/**
 * F8: a professional's weekly ranges (core WorkingHours), by e-mail like [Members]; no foreign key to users (R-31).
 * [day] is the DayOfWeek name; [start] and [end] are `HH:mm`, the branch's local time.
 */
object WorkingHoursTable : Table("working_hours") {
    val clinicId = long("clinic_id").references(Clinics.id)
    val email = varchar("email", 320)
    val branchId = long("branch_id").references(Branches.id)
    val day = varchar("day_of_week", 9)
    val start = varchar("start_time", 5)
    val end = varchar("end_time", 5)
    val slotMinutes = integer("slot_minutes")
    val specialtyId = long("specialty_id").nullable()
    override val primaryKey = PrimaryKey(clinicId, email, branchId, day, start)
}

/** F8: a professional's time off; [from] and [to] are ISO local date-times to the minute, which sort as text. */
object ScheduleBlocks : Table("schedule_blocks") {
    val id = long("id").autoIncrement()
    val clinicId = long("clinic_id").references(Clinics.id)
    val email = varchar("email", 320)
    val from = varchar("from_time", 16)
    val to = varchar("to_time", 16)
    val reason = varchar("reason", 80).nullable()
    override val primaryKey = PrimaryKey(id)

    init {
        index(false, clinicId, email)
    }
}

/**
 * F8: appointments (core Appointment). Administrative, not clinical: [status] and the times change in place, and every
 * change leaves a row in [AppointmentEvents] (insert-only). Never deleted, only cancelled; erased with the clinic (R-33).
 * [start] and [end] are ISO local date-times to the minute in the branch's time (R-44). No foreign key to users (R-31).
 */
object Appointments : Table("appointments") {
    val id = long("id").autoIncrement()
    val clinicId = long("clinic_id").references(Clinics.id)
    val branchId = long("branch_id").references(Branches.id)
    val document = varchar("document", 32)
    val professionalEmail = varchar("professional_email", 320)
    val specialtyId = long("specialty_id").nullable()
    val start = varchar("start_time", 16)
    val end = varchar("end_time", 16)
    val status = varchar("status", 12)
    val note = varchar("note", 120).nullable() // R-21: not clinical
    val cancelReason = varchar("cancel_reason", 200).nullable()
    val createdBy = varchar("created_by", 320)
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(id)

    init {
        index(false, clinicId, professionalEmail, start)
        index(false, clinicId, document)
    }
}

/** F8: the trail of each appointment (core AppointmentEvent): who moved it, when, from what. Insert-only. */
object AppointmentEvents : Table("appointment_events") {
    val id = long("id").autoIncrement()
    val appointmentId = long("appointment_id").references(Appointments.id).index()
    val at = long("event_at")
    val by = varchar("by_email", 320)
    val fromStatus = varchar("from_status", 12).nullable()
    val toStatus = varchar("to_status", 12)
    val oldStart = varchar("old_start", 16).nullable()
    val oldEnd = varchar("old_end", 16).nullable()
    val reason = varchar("reason", 200).nullable()
    override val primaryKey = PrimaryKey(id)
}

/** Settings of this database itself, one row per [key]. A09: holds [databaseEpoch]. */
object ServerMeta : Table("server_meta") {
    val key = varchar("key", 40)
    val value = text("value")
    override val primaryKey = PrimaryKey(key)
}

/**
 * A07/A12: results of operational checks (restore test, access-log verification), read by the metrics. One row per
 * check, overwritten each run ([recordCheck]). No personal data: [name] is a fixed name, with a clinic id at most.
 */
object OpsChecks : Table("ops_checks") {
    val name = varchar("name", 80)
    val ok = bool("ok")
    val at = long("at")
    override val primaryKey = PrimaryKey(name)
}

/**
 * A12, R-25, R-26: the latest [com.luminesway.infinityclinic.sync.NodeTelemetry] of each desktop ([nodeId], a UUID of
 * the computer) for each clinic it syncs; overwritten on each report, not a history. No personal data.
 */
object NodeStatus : Table("node_status") {
    val nodeId = varchar("node_id", 36)
    val clinicId = long("clinic_id")
    val updatedAt = long("updated_at")
    val appVersion = varchar("app_version", 20)
    val lastSyncOkAt = long("last_sync_ok_at").nullable()
    val lastSyncError = varchar("last_sync_error", 32).nullable()
    val openConflicts = integer("open_conflicts")
    val backupLastOkAt = long("backup_last_ok_at").nullable()
    val localLogIntact = bool("local_log_intact").nullable()
    override val primaryKey = PrimaryKey(nodeId, clinicId)
}

/** Stores the outcome of the operational check [name] at [now] in [db], replacing the previous one (A07, A12). */
fun recordCheck(db: Database, name: String, ok: Boolean, now: Long = System.currentTimeMillis()) {
    transaction(db) {
        OpsChecks.upsert {
            it[OpsChecks.name] = name
            it[OpsChecks.ok] = ok
            it[at] = now
        }
    }
}

/**
 * The outcome of the check [name] in the desktop's SQLite file at [path] (encrypted with [key], R-23), or null if it
 * never ran. Reads the file directly, without migrating: the desktop's telemetry asks after each sync (A12).
 */
fun opsCheck(path: String, key: String?, name: String): Boolean? =
    DriverManager.getConnection("jdbc:sqlite:$path", key?.let(::cipherProperties) ?: Properties()).use { c ->
        c.prepareStatement("SELECT ok FROM ops_checks WHERE name = ?").use { s ->
            s.setString(1, name)
            s.executeQuery().use { r -> if (r.next()) r.getBoolean(1) else null }
        }
    }

/**
 * Every table, parents before children. A07: each must match the Flyway migrations of both dialects (see SchemaTest);
 * a new table or column is a `V<n>__*.sql` in `db/migration/sqlite/` and in `db/migration/postgres/`.
 */
internal val ALL_TABLES: Array<Table> = arrayOf(
    Users, Clinics, Branches, Patients, PatientDocuments, Members, PatientVersions, PatientClinical, PatientClinicalVersions, Incidents,
    IncidentAcks, AccessLogTable, AccessLogHeads, Consultations, ConsultationDiagnoses, RestCertificates, Prescriptions, Consents,
    ConsentAttachments, ExamOrders, ExamResults, ErasureRequests, ClinicExports, ServerMeta, Sessions, OpsChecks, NodeStatus, MfaRecoveryCodes, AuthEvents,
    Specialties, Medications, WorkingHoursTable, ScheduleBlocks, Appointments, AppointmentEvents,
)

private const val EPOCH = "epoch"

/**
 * A09: a uid that changes whenever this database goes back in time (a backup restored). A sync that remembers
 * another epoch for it must forget its merge base and id maps, or it would take what the restore removed as
 * deleted here and delete it on the other side (R-12, R-33). [connectDatabase] gives every database one.
 */
fun databaseEpoch(db: Database): String =
    transaction(db) { ServerMeta.selectAll().where { ServerMeta.key eq EPOCH }.single()[ServerMeta.value] }

/** Gives [db] a new [databaseEpoch]. Call it on a restored copy before it replaces the database (A09). */
fun renewEpoch(db: Database) {
    transaction(db) { ServerMeta.update({ ServerMeta.key eq EPOCH }) { it[value] = newUid() } }
}

/** Flyway folder of the SQLite migrations: the desktop, tests and `gradlew :server:run` (A07). */
const val SQLITE_MIGRATIONS = "classpath:db/migration/sqlite"

/**
 * Opens (or creates) the SQLite file: the desktop, tests and `gradlew :server:run`; the central server uses
 * [connectPostgres]. Path comes from CLINIC_DB, default ./clinic.db.
 *
 * A07: the schema is Flyway's ([migrations], comma-separated locations; tests add their own). A new database gets V1;
 * an existing one only the migrations it lacks, after [beforeMigrating] (R-23: the desktop takes a verified backup
 * there). It runs outside any transaction and only when the file already has a schema, as a new one has nothing to
 * protect; if it throws, nothing is migrated and the database doesn't open. A failed migration is rolled back whole.
 * Migrations add tables, columns with defaults and indexes; they never UPDATE or DELETE clinical rows (R-12).
 *
 * R-23 (encryption at rest): with [key] (64 hex chars, 256 bits) the file is encrypted with ChaCha20 and can't be read
 * without it; a plain file found at [path] is encrypted once first (see [encryptPlainDatabase]). Without [key] the file
 * stays plain: tests need none.
 */
fun connectDatabase(
    path: String = System.getenv("CLINIC_DB") ?: "clinic.db",
    key: String? = null,
    migrations: String = SQLITE_MIGRATIONS,
    beforeMigrating: () -> Unit = {},
): Database {
    val url = "jdbc:sqlite:$path"
    val props = key?.let { cipherProperties(it).also { p -> encryptPlainDatabase(path, it, p) } } ?: Properties()
    migrate(SQLiteDataSource(SQLiteConfig(props)).apply { this.url = url }, migrations, beforeMigrating)
    val db = Database.connect(
        { DriverManager.getConnection(url, props) },
        // SQLite only supports serializable/read-uncommitted; Exposed's default would fail.
        databaseConfig = DatabaseConfig { defaultIsolationLevel = Connection.TRANSACTION_SERIALIZABLE },
    )
    ensureEpoch(db)
    return db
}

/** Runs the pending Flyway [migrations] on [dataSource]; [beforeMigrating] first if the database already had a schema. */
internal fun migrate(dataSource: DataSource, migrations: String, beforeMigrating: () -> Unit = {}) {
    val flyway = Flyway.configure().dataSource(dataSource).locations(*migrations.split(',').toTypedArray()).load()
    val info = flyway.info()
    if (info.pending().isNotEmpty() && info.applied().isNotEmpty()) beforeMigrating()
    flyway.migrate()
}

/** Gives a new database its [databaseEpoch] (A09). Random, so it can't come from a migration shared by every database. */
internal fun ensureEpoch(db: Database) = transaction(db) {
    if (ServerMeta.selectAll().where { ServerMeta.key eq EPOCH }.empty()) {
        ServerMeta.insert { it[ServerMeta.key] = EPOCH; it[ServerMeta.value] = newUid() }
    }
}

/** R-23: whether [file] holds data but not SQLite's plain header, i.e. it is encrypted. False if missing or empty. */
fun isEncryptedDatabase(file: File): Boolean {
    val header = "SQLite format 3\u0000".toByteArray()
    return file.length() > 0 && !file.inputStream().use { it.readNBytes(header.size) }.contentEquals(header)
}

/** Raw 256-bit key, no KDF: it is random already, and Exposed opens a connection per transaction. */
internal fun cipherProperties(key: String): Properties =
    SQLiteMCChacha20Config.getDefault().withRawUnsaltedKey(HexFormat.of().parseHex(key)).build().toProperties()

/**
 * R-23: encrypts in place, once, a database from before encryption (its file still starts with SQLite's plain header).
 * A plain copy is kept until the encrypted file opens with [key]; if anything fails the copy is put back, so no data
 * is lost and the next start tries again.
 */
private fun encryptPlainDatabase(path: String, key: String, props: Properties) {
    val file = File(path)
    if (file.length() == 0L || isEncryptedDatabase(file)) return
    val backup = File("$path.plain-backup")
    file.copyTo(backup, overwrite = true)
    try {
        DriverManager.getConnection("jdbc:sqlite:$path").use { c ->
            c.createStatement().use {
                it.execute("PRAGMA cipher = 'chacha20'")
                it.execute("PRAGMA rekey = 'raw:$key'")
            }
        }
        DriverManager.getConnection("jdbc:sqlite:$path", props).use { c ->
            c.createStatement().use { it.executeQuery("SELECT count(*) FROM sqlite_master").close() }
        }
    } catch (e: Exception) {
        backup.copyTo(file, overwrite = true)
        throw e
    } finally {
        backup.delete()
    }
}

/**
 * Erases the accounts closed more than [ACCOUNT_RETENTION_DAYS] ago: the account itself (credentials and profile),
 * which frees its e-mail, and its places in other clinics. Returns how many accounts went.
 *
 * R-31: its clinics, branches, teams, patients and their versions are kept: they belong to the clinic. The clinics
 * are soft-deleted and handed to a `purged:<id>` owner no one can sign in as (it is not an e-mail), with the old
 * e-mail in [Clinics.formerOwnerEmail], so whoever registers that e-mail later doesn't inherit them.
 *
 * R-33 (C06): with the owner gone nobody is the clinics' administrator, so nobody could export them any more. Each one
 * (deleted ones too) is exported first, logged by [PURGED_BY], and kept in [ClinicExports]; if that fails, nothing is
 * purged and the next run tries again.
 * ponytail: the team isn't told: no in-app notice reaches members of a clinic whose owner closed the account, and
 * there is no e-mail service yet (C05). Notify them from here when one exists, without clinical data (R-46).
 */
fun purgeClosedAccounts(db: Database, now: Long = System.currentTimeMillis()): Int = transaction(db) {
    val cutoff = now - ACCOUNT_RETENTION_DAYS.days.inWholeMilliseconds
    val emails = Users.selectAll().where { Users.deletedAt lessEq cutoff }.map { it[Users.email] }
    if (emails.isEmpty()) return@transaction 0
    val exports = ExportService(db)
    for (clinic in emails.flatMap { ClinicService(db).allOwnedBy(it) }) {
        val zip = exports.export(clinic, PURGED_BY, now)
        ClinicExports.insert {
            it[clinicId] = clinic.id
            it[createdAt] = now
            it[ClinicExports.zip] = ExposedBlob(zip)
        }
    }
    Clinics.update({ (Clinics.ownerEmail inList emails) and Clinics.deletedAt.isNull() }) { it[deletedAt] = now }
    for (row in Clinics.selectAll().where { Clinics.ownerEmail inList emails }.toList()) {
        val id = row[Clinics.id]
        Clinics.update({ Clinics.id eq id }) {
            it[formerOwnerEmail] = row[Clinics.ownerEmail]
            it[ownerEmail] = "purged:$id"
        }
    }
    Members.deleteWhere { Members.email inList emails } // its places in other clinics; its own clinics' teams stay
    MfaRecoveryCodes.deleteWhere { MfaRecoveryCodes.email inList emails } // F4: account data, not clinical (R-31)
    AuthEvents.deleteWhere { AuthEvents.email inList emails }
    Users.deleteWhere { Users.email inList emails }
}

/** Who the access log names for what [purgeClosedAccounts] does on its own, like a restore's `system`. */
const val PURGED_BY = "system"
