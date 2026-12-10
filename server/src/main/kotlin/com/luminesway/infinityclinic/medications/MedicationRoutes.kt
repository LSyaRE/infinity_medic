package com.luminesway.infinityclinic.medications

import com.luminesway.infinityclinic.Medications
import com.luminesway.infinityclinic.clinics.clinic
import com.luminesway.infinityclinic.clinics.owner
import com.luminesway.infinityclinic.newUid
import com.luminesway.infinityclinic.requireValidUids
import com.luminesway.infinityclinic.retryingUidRace
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update

/**
 * A clinic's medication catalog. R-43/R-12: a prescription copies an entry's data into its own item, so editing or
 * hiding an entry here never changes a prescription already issued. Nothing is ever deleted: [Medication.hidden].
 */
class MedicationService(private val db: Database) {

    sealed interface Outcome {
        /** The stored entry: new from [create], or the same uid sent again (retry or sync) by this clinic. */
        data class Created(val medication: Medication) : Outcome
        data class Existing(val medication: Medication) : Outcome
        data class Saved(val medication: Medication) : Outcome
        /** The uid belongs to another clinic's entry. */
        data object UidTaken : Outcome
        /** Another visible entry has the same [matchKey]. */
        data object Duplicate : Outcome
        data object NotFound : Outcome
    }

    /** Ordered by generic name; hidden ones only with [includeHidden]; [query] filters with [matches]. */
    fun list(clinicId: Long, query: String? = null, includeHidden: Boolean = false): List<Medication> = transaction(db) {
        // ponytail: filtro en memoria, pasar a SQL si un catálogo supera miles
        Medications.selectAll().where { Medications.clinicId eq clinicId }.orderBy(Medications.genericName)
            .map { it.toMedication() }
            .filter { (includeHidden || !it.hidden) && (query.isNullOrBlank() || it.matches(query)) }
    }

    /** [m] is already cleaned and valid. */
    fun create(clinicId: Long, m: Medication, by: String): Outcome = transaction(db) {
        m.uid?.let { uid ->
            Medications.selectAll().where { Medications.uid eq uid }.singleOrNull()?.let {
                return@transaction if (it[Medications.clinicId] == clinicId) Outcome.Existing(it.toMedication()) else Outcome.UidTaken
            }
        }
        if (!m.hidden && isDuplicate(clinicId, m, except = null)) return@transaction Outcome.Duplicate
        val id = Medications.insert {
            it[uid] = m.uid ?: newUid()
            it[Medications.clinicId] = clinicId
            write(it, m, by)
        }[Medications.id]
        Outcome.Created(read(clinicId, id)!!)
    }

    /** Replaces the editable content of entry [id] ([m] is already cleaned and valid); the uid never changes. */
    fun update(clinicId: Long, id: Long, m: Medication, by: String): Outcome = transaction(db) {
        read(clinicId, id) ?: return@transaction Outcome.NotFound
        if (!m.hidden && isDuplicate(clinicId, m, except = id)) return@transaction Outcome.Duplicate
        Medications.update({ (Medications.id eq id) and (Medications.clinicId eq clinicId) }) { write(it, m, by) }
        Outcome.Saved(read(clinicId, id)!!)
    }

    private fun read(clinicId: Long, id: Long) =
        Medications.selectAll().where { (Medications.id eq id) and (Medications.clinicId eq clinicId) }.singleOrNull()?.toMedication()

    private fun isDuplicate(clinicId: Long, m: Medication, except: Long?): Boolean {
        val key = m.matchKey()
        return list(clinicId).any { it.id != except && it.matchKey() == key }
    }

    /** The server's fields: when and by whom (R-11). */
    private fun write(it: UpdateBuilder<*>, m: Medication, by: String) {
        it[Medications.genericName] = m.genericName
        it[Medications.brandName] = m.brandName
        it[Medications.concentration] = m.concentration
        it[Medications.form] = m.form
        it[Medications.route] = m.route
        it[Medications.unit] = m.unit
        it[Medications.antimicrobial] = m.antimicrobial
        it[Medications.hidden] = m.hidden
        it[Medications.updatedAt] = System.currentTimeMillis()
        it[Medications.updatedBy] = by
    }

    private fun ResultRow.toMedication() = Medication(
        this[Medications.genericName], this[Medications.brandName], this[Medications.concentration], this[Medications.form],
        this[Medications.route], this[Medications.unit], this[Medications.antimicrobial], this[Medications.id],
        this[Medications.clinicId], this[Medications.hidden], this[Medications.updatedAt], this[Medications.uid],
    )
}

/**
 * `GET|POST /clinics/{id}/medications` and `PUT …/medications/{mid}`. R-21: the catalog is administrative, not
 * patient data, so everyone in the clinic reads it and it is mounted outside `clinical { }` (no clinical access log).
 * Writes need [editsMedications] (prescribers and the administrator), else 403; [validate] errors are a 400, another
 * visible entry with the same [matchKey] a 409 `["DUPLICATE"]`, a uid of another clinic a 409 `["UID_TAKEN"]`, the
 * same uid of this clinic the stored entry with 200. R-43/R-12: see [MedicationService].
 */
fun Route.medicationRoutes(service: MedicationService) {
    route("/medications") {
        get {
            call.respond(service.list(call.clinic.id, call.parameters["q"], call.parameters["hidden"] == "true"))
        }
        post {
            val clinic = call.clinic
            if (!clinic.editsMedications) return@post call.respond(HttpStatusCode.Forbidden)
            val sent = call.receive<Medication>().cleaned()
            requireValidUids(sent.uid)
            val errors = sent.validate()
            if (errors.isNotEmpty()) return@post call.respond(HttpStatusCode.BadRequest, errors.map { it.name })
            when (val outcome = retryingUidRace { service.create(clinic.id, sent, call.owner) }) {
                is MedicationService.Outcome.Created -> call.respond(HttpStatusCode.Created, outcome.medication)
                is MedicationService.Outcome.Existing -> call.respond(outcome.medication)
                MedicationService.Outcome.UidTaken -> call.respond(HttpStatusCode.Conflict, listOf("UID_TAKEN"))
                MedicationService.Outcome.Duplicate -> call.respond(HttpStatusCode.Conflict, listOf(MedicationError.DUPLICATE.name))
                else -> call.respond(HttpStatusCode.InternalServerError)
            }
        }
        put("/{mid}") {
            val clinic = call.clinic
            if (!clinic.editsMedications) return@put call.respond(HttpStatusCode.Forbidden)
            val id = call.parameters["mid"]?.toLongOrNull() ?: return@put call.respond(HttpStatusCode.NotFound)
            val sent = call.receive<Medication>().cleaned()
            val errors = sent.validate()
            if (errors.isNotEmpty()) return@put call.respond(HttpStatusCode.BadRequest, errors.map { it.name })
            when (val outcome = service.update(clinic.id, id, sent, call.owner)) {
                is MedicationService.Outcome.Saved -> call.respond(outcome.medication)
                MedicationService.Outcome.NotFound -> call.respond(HttpStatusCode.NotFound)
                MedicationService.Outcome.Duplicate -> call.respond(HttpStatusCode.Conflict, listOf(MedicationError.DUPLICATE.name))
                else -> call.respond(HttpStatusCode.InternalServerError)
            }
        }
    }
}
