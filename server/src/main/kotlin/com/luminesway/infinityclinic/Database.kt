package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.ACCOUNT_RETENTION_DAYS
import org.jetbrains.exposed.v1.core.DatabaseConfig
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.selectAll
import kotlin.time.Duration.Companion.days
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.sql.Connection

object Users : Table("users") {
    val email = varchar("email", 320)
    val passwordHash = varchar("password_hash", 255)
    /** When the account was closed; its data is erased [ACCOUNT_RETENTION_DAYS] later (see [purgeClosedAccounts]). */
    val deletedAt = long("deleted_at").nullable()
    // The profile (see core Profile): all optional, so accounts from before it need nothing.
    val name = varchar("name", 80).nullable()
    val phone = varchar("phone", 80).nullable()
    val title = varchar("title", 80).nullable()
    val license = varchar("license", 80).nullable()
    val photo = text("photo").nullable() // Base64 PNG/JPEG, at most ~1 MB decoded
    override val primaryKey = PrimaryKey(email)
}

/** Clinics belong to the account that created them. */
object Clinics : Table("clinics") {
    val id = long("id").autoIncrement()
    val ownerEmail = varchar("owner_email", 320).index()
    val name = varchar("name", 80)
    val logo = text("logo").nullable() // Base64 PNG/JPEG, at most ~1 MB decoded
    val sharePatients = bool("share_patients").default(false)
    val taxId = varchar("tax_id", 80).nullable()
    val phone = varchar("phone", 80).nullable()
    val email = varchar("email", 320).nullable()
    val createdAt = long("created_at")
    /** Soft delete: a deleted clinic disappears with its branches and patients, but its rows stay and can be restored. */
    val deletedAt = long("deleted_at").nullable()
    override val primaryKey = PrimaryKey(id)
}

/** Branches (sucursales) of a clinic. They share the clinic's patients. */
object Branches : Table("branches") {
    val id = long("id").autoIncrement()
    val clinicId = long("clinic_id").references(Clinics.id).index()
    val name = varchar("name", 80)
    val address = varchar("address", 200).default("") // required by validation; "" only for branches made before addresses
    val city = varchar("city", 80).nullable()
    val phone = varchar("phone", 80).nullable()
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
    val createdAt = long("created_at")
    /** Removed from the team (soft): no access, but the record stays; adding the e-mail again revives the row. */
    val deletedAt = long("deleted_at").nullable()
    override val primaryKey = PrimaryKey(clinicId, email)
}

/**
 * Each patient belongs to one clinic; the same document may exist in two clinics.
 * [branchId] is the branch that registered it (null for clinics without branches, or patients from before them).
 */
object Patients : Table("patients") {
    val clinicId = long("clinic_id").references(Clinics.id)
    val document = varchar("document", 32)
    // R-01: names as on the cédula. 200, not MAX_NAME_PART: first_name holds whole names from before the split.
    val firstSurname = varchar("first_surname", 200)
    val secondSurname = varchar("second_surname", 200).nullable()
    val firstName = varchar("first_name", 200)
    val middleName = varchar("middle_name", 200).nullable()
    val nameNeedsReview = bool("name_needs_review").default(false)
    val birthDate = varchar("birth_date", 10) // ISO yyyy-mm-dd: sorts and compares correctly as text
    val sex = varchar("sex", 8).nullable()
    val phone = varchar("phone", 40).nullable()
    val email = varchar("email", 320).nullable()
    val address = varchar("address", 300).nullable()
    val emergencyName = varchar("emergency_name", 200).nullable()
    val emergencyRelation = varchar("emergency_relation", 80).nullable()
    val emergencyPhone = varchar("emergency_phone", 40).nullable()
    val bloodType = varchar("blood_type", 3).nullable()
    val allergies = text("allergies").nullable()
    val conditions = text("conditions").nullable()
    val medications = text("medications").nullable()
    val branchId = long("branch_id").references(Branches.id).nullable()
    val createdAt = long("created_at") // epoch millis, for "newest first"
    /** Soft delete: out of every list and search, still stored, and restorable. Its document stays taken in the clinic. */
    val deletedAt = long("deleted_at").nullable()
    /** Starts at 1 and goes up on every edit; earlier versions are kept in [PatientVersions] (R-12). */
    val version = integer("version").default(1)
    override val primaryKey = PrimaryKey(clinicId, document)
}

/**
 * R-12: a patient is never overwritten in place without a trace. Before an edit, the version being replaced is kept
 * here whole (as PatientSummary JSON), with who replaced it and when (R-11). The live row is the newest version.
 */
object PatientVersions : Table("patient_versions") {
    val clinicId = long("clinic_id").references(Clinics.id)
    val document = varchar("document", 32)
    val version = integer("version")
    val data = text("data")
    val replacedBy = varchar("replaced_by", 320)
    val replacedAt = long("replaced_at")
    override val primaryKey = PrimaryKey(clinicId, document, version)
}

/**
 * Opens (or creates) the SQLite file and its tables. Path comes from CLINIC_DB, default ./clinic.db.
 * ponytail: tables are created if missing, no migrations. Add a migration tool before changing a column.
 */
fun connectDatabase(path: String = System.getenv("CLINIC_DB") ?: "clinic.db"): Database {
    val db = Database.connect(
        "jdbc:sqlite:$path",
        driver = "org.sqlite.JDBC",
        // SQLite only supports serializable/read-uncommitted; Exposed's default would fail.
        databaseConfig = DatabaseConfig { defaultIsolationLevel = Connection.TRANSACTION_SERIALIZABLE },
    )
    transaction(db) {
        fun columnsOf(table: String) = mutableListOf<String>().also { cols ->
            exec("PRAGMA table_info($table)") { rs -> while (rs.next()) cols += rs.getString("name") }
        }
        // Adds what a database from an older version lacks; existing rows get the default.
        fun addMissing(table: String, vararg columns: Pair<String, String>) {
            val existing = columnsOf(table)
            if (existing.isEmpty()) return // created below with every column
            for ((name, ddl) in columns) if (name !in existing) exec("ALTER TABLE $table ADD COLUMN $name $ddl")
        }
        // Patients created before clinics existed have no clinic: keep them aside instead of deleting them.
        val patientColumns = columnsOf("patients")
        if (patientColumns.isNotEmpty() && "clinic_id" !in patientColumns) exec("ALTER TABLE patients RENAME TO patients_before_clinics")
        SchemaUtils.create(Users, Clinics, Branches, Patients, Members, PatientVersions)
        // Patients from before branches keep an unknown (null) branch.
        addMissing(
            "patients",
            "branch_id" to "BIGINT NULL REFERENCES branches(id)", "deleted_at" to "BIGINT NULL", "version" to "INT NOT NULL DEFAULT 1",
            "first_surname" to "VARCHAR(200) NOT NULL DEFAULT ''", "second_surname" to "VARCHAR(200) NULL",
            "first_name" to "VARCHAR(200) NOT NULL DEFAULT ''", "middle_name" to "VARCHAR(200) NULL",
            "name_needs_review" to "BOOLEAN NOT NULL DEFAULT 0",
        )
        // R-01: the old single name goes whole into first_name, flagged for review. Never guess where to split it.
        if ("name" in columnsOf("patients")) {
            exec("UPDATE patients SET first_name = COALESCE(name, ''), name_needs_review = 1")
            exec("ALTER TABLE patients DROP COLUMN name")
        }
        addMissing("members", "deleted_at" to "BIGINT NULL")
        addMissing(
            "users",
            "name" to "VARCHAR(80) NULL", "phone" to "VARCHAR(80) NULL", "title" to "VARCHAR(80) NULL",
            "license" to "VARCHAR(80) NULL", "photo" to "TEXT NULL",
        )
        addMissing(
            "clinics",
            "tax_id" to "VARCHAR(80) NULL", "phone" to "VARCHAR(80) NULL", "email" to "VARCHAR(320) NULL", "deleted_at" to "BIGINT NULL",
        )
        addMissing("users", "deleted_at" to "BIGINT NULL")
        addMissing("branches", "address" to "VARCHAR(200) NOT NULL DEFAULT ''", "city" to "VARCHAR(80) NULL", "phone" to "VARCHAR(80) NULL")
    }
    return db
}

/**
 * Erases for good everything of the accounts closed more than [ACCOUNT_RETENTION_DAYS] ago: patients, branches,
 * teams, clinics (deleted ones too), the places they had in other clinics, and the account itself, which frees its e-mail. Returns how many accounts went.
 */
fun purgeClosedAccounts(db: Database, now: Long = System.currentTimeMillis()): Int = transaction(db) {
    val cutoff = now - ACCOUNT_RETENTION_DAYS.days.inWholeMilliseconds
    val emails = Users.selectAll().where { Users.deletedAt lessEq cutoff }.map { it[Users.email] }
    if (emails.isEmpty()) return@transaction 0
    val clinicIds = Clinics.selectAll().where { Clinics.ownerEmail inList emails }.map { it[Clinics.id] }
    // Children first: patients and members point at branches and clinics, branches at clinics.
    PatientVersions.deleteWhere { PatientVersions.clinicId inList clinicIds }
    Patients.deleteWhere { Patients.clinicId inList clinicIds }
    Members.deleteWhere { (Members.clinicId inList clinicIds) or (Members.email inList emails) } // their teams, and their own places
    Branches.deleteWhere { Branches.clinicId inList clinicIds }
    Clinics.deleteWhere { Clinics.ownerEmail inList emails }
    Users.deleteWhere { Users.email inList emails }
}
