package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.isValidCedula

// Its own file: the server already has an Issuer.kt (IssuerKt) in this package.

/** R-42 (F3): what an issuer's profile lacks to issue a prescription or a certificate. */
enum class IssuerGap { NAME, CEDULA, ACESS_REGISTRATION, PROFESSION }

/**
 * R-42 (AM 0031‑2020; ACESS‑2022‑0046): what this issuer lacks to sign a new prescription or rest certificate; empty
 * means they may issue. A cédula that fails its check digit ([isValidCedula]) counts as missing. Specialty and phone
 * are optional: not every professional has a specialty, and the plan (F3) leaves the phone out of the gate.
 */
fun Issuer.gaps(): Set<IssuerGap> = buildSet {
    if (name.isNullOrBlank()) add(IssuerGap.NAME)
    if (cedula.isNullOrBlank() || !isValidCedula(cedula.trim())) add(IssuerGap.CEDULA)
    if (acessRegistration.isNullOrBlank()) add(IssuerGap.ACESS_REGISTRATION)
    if (profession.isNullOrBlank()) add(IssuerGap.PROFESSION)
}

/** R-42 (F3): the server's 400 body (`["PROFILE_INCOMPLETE"]`) when someone with [gaps] tries to issue. */
const val PROFILE_INCOMPLETE = "PROFILE_INCOMPLETE"

/** [gaps] of the signed-in account's [Profile], so the app disables issuing before the server refuses it. */
fun Profile.issuerGaps(): Set<IssuerGap> = Issuer(name, profession?.name, specialty, cedula, acessRegistration, phone).gaps()
