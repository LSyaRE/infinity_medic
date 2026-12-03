package com.luminesway.infinityclinic.consultations

import kotlinx.serialization.Serializable

/**
 * R-11, R-42: the professional details of whoever issued a document (prescription, rest certificate, consent), copied
 * from their profile when it was issued, so the document reads the same after they edit it. [profession] is a
 * `Profession` name. The server fills it when listing; a desktop sync sends it back with the record (S05), so the
 * copy travels instead of being taken again from the other server's profile.
 */
@Serializable
data class Issuer(
    val name: String?,
    val profession: String?,
    val specialty: String?,
    val cedula: String?,
    val acessRegistration: String?,
    val phone: String?,
)
