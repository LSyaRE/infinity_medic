package com.luminesway.infinityclinic

import kotlin.random.Random

/**
 * R-40 (AM 5216, Disp. Gen. 1.ª): the file name of a file with a patient's information, `<kind>-<random>.<extension>`
 * (e.g. `historia-k3f9x0q2ab.pdf`, or `paciente-…json` for an R-41 export). Random on purpose: never the patient's
 * name or document. The server names its downloads with it and the app the files it saves.
 */
fun confidentialFileName(kind: String, extension: String = "pdf"): String =
    "$kind-${Random.nextLong().toULong().toString(36)}.$extension"
