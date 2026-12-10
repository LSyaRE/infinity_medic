package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.isPngOrJpeg
import com.luminesway.infinityclinic.consultations.isPdf

/** Why a scanned paper was refused: not a PNG, JPEG or PDF, or bigger than allowed. */
enum class ScanProblem { INVALID, TOO_BIG }

/**
 * Checks a scanned paper (signed consent, exam result): PNG, JPEG or PDF by its magic bytes, never by the name, and at
 * most [maxBytes]. Null when it's fine.
 */
fun scannedFileProblem(bytes: ByteArray?, maxBytes: Int): ScanProblem? = when {
    bytes == null || !(isPngOrJpeg(bytes) || isPdf(bytes)) -> ScanProblem.INVALID
    bytes.size > maxBytes -> ScanProblem.TOO_BIG
    else -> null
}
