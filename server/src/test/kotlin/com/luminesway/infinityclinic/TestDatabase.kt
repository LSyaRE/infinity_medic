package com.luminesway.infinityclinic

import java.io.File

/** A fresh SQLite file per test, deleted when the JVM exits, so tests never touch ./clinic.db. */
fun testDatabase() = connectDatabase(File.createTempFile("clinic-test", ".db").apply { deleteOnExit() }.path)
