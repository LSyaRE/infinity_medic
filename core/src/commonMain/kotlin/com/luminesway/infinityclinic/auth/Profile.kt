package com.luminesway.infinityclinic.auth

import com.luminesway.infinityclinic.clinics.MAX_CONTACT
import com.luminesway.infinityclinic.clinics.MAX_LOGO_BYTES
import com.luminesway.infinityclinic.clinics.isPngOrJpeg
import com.luminesway.infinityclinic.isValidCedula
import kotlinx.serialization.Serializable
import kotlin.io.encoding.Base64

/**
 * The person behind an account, as the team sees them. Everything but [email] is optional: accounts from before
 * profiles have none of it. [title] is the job ("Recepción", "Directora"). [photo] is Base64 PNG/JPEG, like a clinic logo.
 *
 * R-42: health staff identify themselves on prescriptions, certificates and PDFs with [cedula], [profession],
 * [specialty], [acessRegistration] (their degree's registration in ACESS) and [phone]. The ACESS number has no
 * verified public format, so it is free text.
 */
@Serializable
data class Profile(
    val email: String = "",
    val name: String = "",
    val phone: String? = null,
    val title: String? = null,
    val acessRegistration: String? = null,
    val photo: String? = null,
    val cedula: String? = null,
    val profession: Profession? = null,
    val specialty: String? = null,
) {
    fun photoBytes(): ByteArray? = photo?.let { runCatching { Base64.decode(it) }.getOrNull() }

    /** Up to two initials of the name, or the e-mail's first letter while there is no name. */
    val initials: String
        get() = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
            .ifEmpty { email.take(1).uppercase() }

    /** What to call them: the name, or the e-mail while there is none. */
    val displayName: String get() = name.trim().ifEmpty { email }
}

/** Body for `POST /auth/password`: the current password proves it's them, as for closing the account. */
@Serializable
data class PasswordChange(val current: String, val new: String)

const val MAX_PERSON_NAME = 80

/** The health profession of a [Profile] (R-42). */
enum class Profession { MEDICINE, DENTISTRY, OBSTETRICS, NURSING, PSYCHOLOGY, OTHER }

enum class ProfileError { NAME_TOO_LONG, FIELD_TOO_LONG, PHOTO_NOT_IMAGE, PHOTO_TOO_BIG, CEDULA_INVALID }

/** Shared by the profile form and the server. Empty means valid. */
fun Profile.validate(): Set<ProfileError> = buildSet {
    if (name.trim().length > MAX_PERSON_NAME) add(ProfileError.NAME_TOO_LONG)
    if (listOf(phone, title, acessRegistration, specialty).any { (it?.trim()?.length ?: 0) > MAX_CONTACT }) add(ProfileError.FIELD_TOO_LONG)
    if (!cedula.isNullOrBlank() && !isValidCedula(cedula.trim())) add(ProfileError.CEDULA_INVALID)
    if (photo != null) {
        val bytes = photoBytes()
        when {
            bytes == null || !isPngOrJpeg(bytes) -> add(ProfileError.PHOTO_NOT_IMAGE)
            bytes.size > MAX_LOGO_BYTES -> add(ProfileError.PHOTO_TOO_BIG)
        }
    }
}

/** Trimmed, with inner runs of spaces collapsed in the name and empty optional fields as null. */
fun Profile.cleaned(): Profile = copy(
    name = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" "),
    phone = phone?.trim()?.ifEmpty { null },
    title = title?.trim()?.ifEmpty { null },
    acessRegistration = acessRegistration?.trim()?.ifEmpty { null },
    cedula = cedula?.trim()?.ifEmpty { null },
    specialty = specialty?.trim()?.ifEmpty { null },
)
