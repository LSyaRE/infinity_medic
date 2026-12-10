package com.luminesway.infinityclinic.clinics

import com.luminesway.infinityclinic.auth.EMAIL_REGEX
import com.luminesway.infinityclinic.patients.cleanName
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.serialization.Serializable
import kotlin.io.encoding.Base64

/**
 * A clinic of the signed-in account. [logo] is a PNG or JPEG in Base64 (the app shrinks it before upload).
 * With [sharePatients] on, it sees the patients of the account's other clinics that also share, and they see its own.
 * Its [branches] (sucursales) all see the clinic's patients; each patient records the branch that registered it.
 * [taxId] (RUC), [phone] and [email] are the clinic's own contact data; addresses belong to each branch.
 * [role] and [myBranchId] are the signed-in account's place in it, filled in by the server and ignored when sent.
 * [myStaffType] is the account's kind of staff here (R-21); sent on creation, it is the administrator's own.
 *
 * A13: [logoHash] is filled by the server (SHA-256 of the stored logo); [logo] comes back null in its answers, so the
 * list stays small: fetch the bytes from `GET /clinics/{id}/logo` when the hash changes. On update a null [logo] keeps
 * the stored one; `DELETE /clinics/{id}/logo` removes it. The export still carries the logo (R-33).
 */
@Serializable
data class Clinic(
    val id: Long = 0,
    val name: String,
    val logo: String? = null,
    val sharePatients: Boolean = false,
    val branches: List<Branch> = emptyList(),
    val taxId: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val role: Role = Role.ADMIN,
    val myBranchId: Long? = null,
    val myStaffType: StaffType = StaffType.MEDICINA,
    val logoHash: String? = null,
    /** A08: identity across servers (R-03, R-12): made by the creating app, or by the server if missing; never changed once stored. */
    val uid: String? = null,
    /**
     * R-24, D4: the central server requires a second factor of the signed-in account here and it hasn't enabled one,
     * so every `/clinics/{id}/…` call answers 403 MFA_REQUIRED. Filled by the server for the caller; not stored, not
     * synced (not in CLINIC_FIELDS), ignored when sent.
     */
    val mfaSetupRequired: Boolean = false,
) {
    /** Whether the signed-in account may edit or delete the clinic and its branches: only its administrator. */
    val isAdmin: Boolean get() = role == Role.ADMIN

    /** Whether it has a team to manage here: the administrator (everyone) and branch heads (their branch's workers). */
    val managesTeam: Boolean get() = role != Role.WORKER

    /**
     * Whether the signed-in account may add or remove someone with [role] in [branchId]: the administrator adds heads
     * and workers to any branch; a branch head only workers of their own branch; a worker nobody.
     */
    fun canManage(role: Role, branchId: Long): Boolean = when (this.role) {
        Role.ADMIN -> role != Role.ADMIN && branches.any { it.id == branchId }
        Role.BRANCH_HEAD -> role == Role.WORKER && branchId == myBranchId
        Role.WORKER -> false
    }

    /** Logo bytes, or null if there is none or it isn't valid Base64. */
    fun logoBytes(): ByteArray? = logo?.let { runCatching { Base64.decode(it) }.getOrNull() }

    val initials: String
        get() = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
}

/**
 * A branch (sucursal) of a clinic: where patients are seen, so [address] is required.
 * Branches are never deleted: patients keep pointing at the one that registered them.
 *
 * R-50: each branch is an establishment with its own [typology] (AM 00030-2020), its RUES Unicódigo [ruesCode]
 * (free text: its format isn't verified) and the day its yearly ACESS operating permit expires ([permitExpiresOn]).
 *
 * R-44: [province] sets the time zone of the dates on its documents (Galápagos is an hour behind the mainland). Null
 * for branches made before it existed; the app's form asks new branches for it, the server doesn't (see [validate]).
 */
@Serializable
data class Branch(
    val id: Long = 0,
    val name: String,
    val address: String = "",
    val city: String? = null,
    val phone: String? = null,
    val typology: Typology? = null,
    val ruesCode: String? = null,
    val permitExpiresOn: LocalDate? = null,
    val province: Province? = null,
    /** A08: identity across servers (R-03, R-12): made by the creating app, or by the server if missing; never changed once stored. */
    val uid: String? = null,
) {
    /**
     * R-50: whether the administrator should be warned about the ACESS permit, which lasts one year (LOS art. 130):
     * it expires in [PERMIT_WARNING_DAYS] days or less, or already did. False when no date is recorded.
     */
    fun permitNeedsRenewal(today: LocalDate): Boolean =
        permitExpiresOn?.let { today.daysUntil(it) <= PERMIT_WARNING_DAYS } ?: false
}

/** How many days before the ACESS permit expires the app starts warning (R-50). */
const val PERMIT_WARNING_DAYS = 30

/**
 * Establishment typology of AM 00030-2020 (R-50), with [code] as the norm writes it. T24 uses it for the maximum
 * days of a sick-leave certificate.
 */
@Serializable
enum class Typology(val code: String) {
    HEALTH_POST("1-1"), GENERAL_PRACTICE("1-2"), HEALTH_CENTER_A("1-3"), HEALTH_CENTER_B("1-4"), HEALTH_CENTER_C("1-5"),
    PRISON_HEALTH_CENTER("1-6"),
    SPECIALTY_PRACTICE("II-1"), SPECIALTY_CENTER("II-2"), DAY_HOSPITAL("II-3"), MENTAL_HEALTH_CENTER("II-4"),
    BASIC_HOSPITAL("II-5"), GENERAL_HOSPITAL("II-6"),
    SPECIALIZED_CENTER("III-1"), SPECIALIZED_HOSPITAL("III-2"), SPECIALTIES_HOSPITAL("III-3"),
}

/** The 24 provinces of Ecuador, with [label] as written in Spanish (proper names: the same in every language). */
@Serializable
enum class Province(val label: String) {
    AZUAY("Azuay"), BOLIVAR("Bolívar"), CANAR("Cañar"), CARCHI("Carchi"), CHIMBORAZO("Chimborazo"), COTOPAXI("Cotopaxi"),
    EL_ORO("El Oro"), ESMERALDAS("Esmeraldas"), GALAPAGOS("Galápagos"), GUAYAS("Guayas"), IMBABURA("Imbabura"), LOJA("Loja"),
    LOS_RIOS("Los Ríos"), MANABI("Manabí"), MORONA_SANTIAGO("Morona Santiago"), NAPO("Napo"), ORELLANA("Orellana"),
    PASTAZA("Pastaza"), PICHINCHA("Pichincha"), SANTA_ELENA("Santa Elena"),
    SANTO_DOMINGO_DE_LOS_TSACHILAS("Santo Domingo de los Tsáchilas"), SUCUMBIOS("Sucumbíos"), TUNGURAHUA("Tungurahua"),
    ZAMORA_CHINCHIPE("Zamora Chinchipe"),
}

const val MAX_CLINIC_NAME = 80
const val MAX_ADDRESS = 200
/** Phone, e-mail and city: generous caps that still fit the database columns. */
const val MAX_CONTACT = 80
/** An Ecuadorian RUC: 13 digits (the cédula or company number plus the establishment code). */
const val TAX_ID_DIGITS = 13

/** What a phone field accepts as it is typed: digits, spaces and + - ( ). */
fun phoneChars(typed: String): String = typed.filter { it.isDigit() || it in " +-()" }.take(MAX_CONTACT)

/** What the RUC field accepts as it is typed: digits only, at most 13. */
fun taxIdChars(typed: String): String = typed.filter { it.isDigit() }.take(TAX_ID_DIGITS)
const val MAX_LOGO_BYTES = 1_000_000

enum class ClinicError {
    NAME_REQUIRED, NAME_TOO_LONG, LOGO_TOO_BIG, LOGO_NOT_IMAGE, EMAIL_INVALID, CONTACT_TOO_LONG, TAX_ID_INVALID,
    BRANCH_NAME_REQUIRED, BRANCH_NAME_TOO_LONG, BRANCH_DUPLICATE, BRANCH_ADDRESS_REQUIRED, BRANCH_FIELD_TOO_LONG, BRANCH_PROVINCE_REQUIRED,
    /** No branch at all: patients are seen, and the team works, in branches (R-50), so a clinic starts with one. */
    BRANCH_REQUIRED,
}

/** PNG or JPEG by their magic bytes: the only formats every platform's image decoder handles. */
fun isPngOrJpeg(bytes: ByteArray): Boolean {
    val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    fun startsWith(prefix: ByteArray) = bytes.size >= prefix.size && prefix.indices.all { bytes[it] == prefix[it] }
    return startsWith(png) || startsWith(jpeg)
}

/**
 * Shared by the app (instant feedback) and the server (the real gate). [requireProvince]: see [Branch.validate].
 * At least one branch is required (O2): the server keeps branches forever, so an update can't drop the last one either.
 */
fun Clinic.validate(requireProvince: Boolean = false): Set<ClinicError> = buildSet {
    val cleaned = cleanName(name)
    if (cleaned.isEmpty()) add(ClinicError.NAME_REQUIRED)
    if (cleaned.length > MAX_CLINIC_NAME) add(ClinicError.NAME_TOO_LONG)
    if (logo != null) {
        val bytes = logoBytes()
        when {
            bytes == null || !isPngOrJpeg(bytes) -> add(ClinicError.LOGO_NOT_IMAGE)
            bytes.size > MAX_LOGO_BYTES -> add(ClinicError.LOGO_TOO_BIG)
        }
    }
    if (listOfNotNull(phone, email).any { it.trim().length > MAX_CONTACT }) add(ClinicError.CONTACT_TOO_LONG)
    taxId?.trim()?.takeIf { it.isNotEmpty() }?.let { if (it.length != TAX_ID_DIGITS || !it.all(Char::isDigit)) add(ClinicError.TAX_ID_INVALID) }
    if (!email.isNullOrBlank() && !EMAIL_REGEX.matches(email.trim())) add(ClinicError.EMAIL_INVALID)
    if (branches.isEmpty()) add(ClinicError.BRANCH_REQUIRED)
    branches.forEach { addAll(it.validate(requireProvince)) }
    if (branches.map { cleanName(it.name).lowercase() }.let { it.size != it.toSet().size }) add(ClinicError.BRANCH_DUPLICATE)
}

/**
 * One branch's own problems; duplicates are a clinic-level check. With [requireProvince] (the app's form), a branch
 * without [Branch.province] is [ClinicError.BRANCH_PROVINCE_REQUIRED] (R-44), old ones too: editing the clinic asks
 * for it, so the zone stops being guessed. The server leaves it optional: older apps, and branches synced from
 * before the field existed, send none.
 */
fun Branch.validate(requireProvince: Boolean = false): Set<ClinicError> = buildSet {
    if (requireProvince && province == null) add(ClinicError.BRANCH_PROVINCE_REQUIRED)
    val cleaned = cleanName(name)
    if (cleaned.isEmpty()) add(ClinicError.BRANCH_NAME_REQUIRED)
    if (cleaned.length > MAX_CLINIC_NAME) add(ClinicError.BRANCH_NAME_TOO_LONG)
    if (address.isBlank()) add(ClinicError.BRANCH_ADDRESS_REQUIRED)
    if (address.trim().length > MAX_ADDRESS || listOfNotNull(city, phone, ruesCode).any { it.trim().length > MAX_CONTACT }) {
        add(ClinicError.BRANCH_FIELD_TOO_LONG)
    }
}

private fun String?.orNull(): String? = this?.trim()?.ifEmpty { null }

/** What gets stored: names single-spaced, everything trimmed, blank optional fields null. */
fun Clinic.cleaned(): Clinic = copy(
    name = cleanName(name), taxId = taxId.orNull(), phone = phone.orNull(), email = email.orNull(),
    branches = branches.map { it.copy(name = cleanName(it.name), address = it.address.trim(), city = it.city.orNull(), phone = it.phone.orNull(), ruesCode = it.ruesCode.orNull()) },
)

/**
 * What an account may do in a clinic. The clinic's creator is its [ADMIN]: everything, including the team.
 * A [BRANCH_HEAD] adds and removes the workers of their branch; a [WORKER] works with patients. Both work with
 * every patient of the clinic (data is shared), and the patients they register are recorded in their branch.
 */
@Serializable
enum class Role { ADMIN, BRANCH_HEAD, WORKER }

/**
 * R-21 (AM 5216 arts. 14 and 27): the kind of staff someone is in a clinic, on top of their [Role]. The health chain
 * ([seesClinical]) sees and writes clinical data; reception and administration only the patient's identification.
 */
@Serializable
enum class StaffType(val seesClinical: Boolean) {
    MEDICINA(true), ODONTOLOGIA(true), PSICOLOGIA(true), OBSTETRICIA(true), ENFERMERIA(true), ESTADISTICA(true),
    TRABAJO_SOCIAL(true), RECEPCION(false), ADMINISTRACION(false),
}

/**
 * R-24, D4: whether the central server asks the signed-in account for a second factor in this clinic: its
 * administrator and the health chain do; reception and administration staff don't. Per clinic, not per account.
 */
val Clinic.requiresMfa: Boolean get() = isAdmin || myStaffType.seesClinical

/**
 * Someone added to a clinic by e-mail, with their [role] in one branch and their [staffType] (R-21). [registered] is
 * false while nobody has an account with that e-mail: they get access as soon as they register with it.
 */
@Serializable
data class Member(
    val email: String,
    val role: Role,
    val branchId: Long,
    val branchName: String? = null,
    val registered: Boolean = false,
    val name: String? = null, // name and job title from their profile, filled by the server
    val title: String? = null,
    val staffType: StaffType = StaffType.RECEPCION, // least access when unsaid
)

enum class MemberError { EMAIL_INVALID, NOT_ALLOWED, ALREADY_MEMBER, IS_ADMIN }

/** Problems with adding [this] to [clinic], as seen by the account in it. ALREADY_MEMBER and IS_ADMIN are the server's. */
fun Member.validate(clinic: Clinic): Set<MemberError> = buildSet {
    if (!EMAIL_REGEX.matches(email.trim())) add(MemberError.EMAIL_INVALID)
    if (!clinic.canManage(role, branchId)) add(MemberError.NOT_ALLOWED)
}
