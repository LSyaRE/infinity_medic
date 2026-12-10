package com.luminesway.infinityclinic.patients

import com.luminesway.infinityclinic.PatientDocuments
import com.luminesway.infinityclinic.Patients
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll

/**
 * A16 (R-02, R-03): a patient as the routes see it: its clinic, its identity, its current [document] and every one it
 * has had ([documents], current included). Immutable rows (consultations, versions...) keep the document they were
 * written with (R-12), so they are read with [documents]; new rows are written with [document].
 */
data class PatientKey(val clinicId: Long, val uid: String, val document: String, val documents: List<String>)

/**
 * A16: the patient among [clinicIds] whose current or earlier [document] it is, through [PatientDocuments]: live ones
 * with [deleted] false (the default), soft-deleted ones with true, either with null. Null if there is none. Runs in
 * the caller's transaction.
 */
internal fun patientKey(clinicIds: List<Long>, document: String, deleted: Boolean? = false): PatientKey? {
    val uid = PatientDocuments.selectAll()
        .where { (PatientDocuments.clinicId inList clinicIds) and (PatientDocuments.document eq document) }
        .firstOrNull()?.get(PatientDocuments.patientUid)
    // A row written straight into patients (tests, restored test fixtures) has no bridge row: found by its document.
    val row = (if (uid != null) Patients.selectAll().where { Patients.uid eq uid }
    else Patients.selectAll().where { (Patients.clinicId inList clinicIds) and (Patients.document eq document) }).firstOrNull() ?: return null
    if (deleted != null && (row[Patients.deletedAt] != null) != deleted) return null
    val documents = PatientDocuments.selectAll().where { PatientDocuments.patientUid eq row[Patients.uid] }.map { it[PatientDocuments.document] }
    return PatientKey(row[Patients.clinicId], row[Patients.uid], row[Patients.document], (documents + row[Patients.document]).distinct())
}

/** A16: every document of the patient of [clinicId] with current or earlier [document], deleted or not; just it if none. */
internal fun documentsOf(clinicId: Long, document: String): List<String> =
    patientKey(listOf(clinicId), document, deleted = null)?.documents ?: listOf(document)

/** A16 (R-03): whether [document] was ever any patient's among [clinicIds]: it stays reserved for good. */
internal fun isDocumentTaken(clinicIds: List<Long>, document: String): Boolean =
    !PatientDocuments.selectAll().where { (PatientDocuments.clinicId inList clinicIds) and (PatientDocuments.document eq document) }.empty() ||
        !Patients.selectAll().where { (Patients.clinicId inList clinicIds) and (Patients.document eq document) }.empty()

/** A16 (R-11): [document] becomes patient [uid]'s in [clinicId], given by [by] at [at]. */
internal fun reserveDocument(clinicId: Long, document: String, type: DocumentType?, uid: String, by: String, at: Long) {
    PatientDocuments.insert {
        it[PatientDocuments.clinicId] = clinicId
        it[PatientDocuments.document] = document
        it[documentType] = type?.name
        it[patientUid] = uid
        it[since] = at
        it[PatientDocuments.by] = by
    }
}
