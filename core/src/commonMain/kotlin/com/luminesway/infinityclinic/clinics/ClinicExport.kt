package com.luminesway.infinityclinic.clinics

import com.luminesway.infinityclinic.agenda.Appointment
import com.luminesway.infinityclinic.agenda.AppointmentEvent
import com.luminesway.infinityclinic.agenda.ProfessionalSchedule
import com.luminesway.infinityclinic.audit.AccessEntry
import com.luminesway.infinityclinic.consultations.Consent
import com.luminesway.infinityclinic.consultations.ConsentAttachment
import com.luminesway.infinityclinic.consultations.Consultation
import com.luminesway.infinityclinic.consultations.ExamOrder
import com.luminesway.infinityclinic.consultations.ExamResult
import com.luminesway.infinityclinic.consultations.RestCertificate
import com.luminesway.infinityclinic.consultations.Prescription
import com.luminesway.infinityclinic.patients.PatientSummary
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * R-33: body of `POST /clinics/{id}/terminate`, the clinic's name typed again to confirm that every copy of its data
 * goes. The server accepts it only after an export newer than the clinic's last change.
 */
@Serializable
data class TerminateRequest(val clinicName: String)

/**
 * What terminating a clinic answers (R-33): the clinic as it was and the access-log lines written after its last
 * export (only ones that change no data can be, C37), oldest first, which the app saves next to the export: the log
 * is erased with the clinic (C20, R-22).
 */
@Serializable
data class TerminationReceipt(val clinic: Clinic, val accessLogTail: List<AccessEntry>)

/** R-33, like R-40: the export's file name carries only the date, nothing that identifies the clinic or its patients. */
fun exportFileName(date: LocalDate): String = "infinity-clinic-export-$date.zip"

/** C37: the file of [TerminationReceipt.accessLogTail], saved next to the export; like it, only the date. */
fun finalAccessLogFileName(date: LocalDate): String = "infinity-clinic-bitacora-final-$date.json"

/**
 * R-41 (LOPDP art. 17, portability): body of `GET /clinics/{id}/patients/{document}/export`, one patient's data in the
 * shapes of the clinic export (R-33): the record with its clinical data, every replaced version (R-12) and the
 * consultations, corrections included, and the documents issued from them: [prescriptions] (R-43) and
 * [restCertificates] (R-44), voided and annulled ones too, the informed [consents] (R-15) with their scans, and the
 * lab and imaging [examOrders] (F9) with their results.
 */
@Serializable
data class ExportedPatientRecord(
    val patient: ExportedPatient,
    val versions: List<ExportedPatientVersion>,
    val clinicalVersions: List<ExportedClinicalVersion>,
    val consultations: List<Consultation>,
    val exportedAt: Long,
    val restCertificates: List<RestCertificate> = emptyList(),
    val prescriptions: List<Prescription> = emptyList(),
    val consents: List<Consent> = emptyList(),
    val consentAttachments: List<ConsentAttachment> = emptyList(),
    /** A16 (R-02): every document the patient has had, current included. */
    val documents: List<ExportedPatientDocument> = emptyList(),
    val examOrders: List<ExamOrder> = emptyList(),
    val examResults: List<ExportedExamResult> = emptyList(),
)

/** One entry of examenes-resultados.json (F9): the scanned result of order [orderId] (R-12, R-11). */
@Serializable
data class ExportedExamResult(val orderId: Long, val result: ExamResult)

/** A16 (R-02, R-11): one entry of documentos-pacientes.json: [document] is (or was) patient [patientUid]'s since [since], given by [by]. */
@Serializable
data class ExportedPatientDocument(val patientUid: String, val document: String, val documentType: String?, val since: Long, val by: String)

// R-33: entries of the clinic export's JSON files (see the server's ExportService and the LEEME.txt it writes).

/** clinica.json: the clinic as its administrator sees it (branches in their own file), with what [Clinic] leaves out. */
@Serializable
data class ExportedClinic(val clinic: Clinic, val adminEmail: String, val createdAt: Long, val exportedAt: Long)

/** One entry of pacientes.json: the live version of a patient, deleted ones included ([deletedAt] set). */
@Serializable
data class ExportedPatient(val patient: PatientSummary, val version: Int, val createdAt: Long, val deletedAt: Long?)

/**
 * One entry of versiones-pacientes.json (R-12): a replaced version, as stored then ([data] is that day's
 * [PatientSummary] JSON, kept as is so older shapes still read), with who replaced it and when (R-11).
 */
@Serializable
data class ExportedPatientVersion(
    val document: String, val version: Int, val replacedBy: String, val replacedAt: Long, val data: JsonElement,
)

/**
 * One entry of versiones-clinicas.json (R-12, R-14): replaced values of a patient's clinical data, kept apart from the
 * identification versions, with who replaced them and when (R-11). The live values are in pacientes.json.
 */
@Serializable
data class ExportedClinicalVersion(
    val document: String, val version: Int,
    val bloodType: String?, val allergies: String?, val conditions: String?, val medications: String?,
    val replacedBy: String, val replacedAt: Long,
    val catastrophic: Boolean = false, // R-08
    val noKnownAllergies: Boolean = false, // H17
)

/** F8: an appointment as the clinic export's `citas.json` carries it (R-33): the row and its whole trail. */
@Serializable
data class ExportedAppointment(val appointment: Appointment, val events: List<AppointmentEvent>)

/** F8: one entry of the specialty catalog in `horarios.json`, removed ones too ([deletedAt]). */
@Serializable
data class ExportedSpecialty(val id: Long, val name: String, val deletedAt: Long?)

/** F8: `horarios.json` of the clinic export (R-33): the specialty catalog and every stored schedule. */
@Serializable
data class ExportedAgenda(val specialties: List<ExportedSpecialty>, val schedules: List<ProfessionalSchedule>)
