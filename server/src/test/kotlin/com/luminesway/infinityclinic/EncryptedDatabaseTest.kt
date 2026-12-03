package com.luminesway.infinityclinic

import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** R-23: the desktop database is unreadable without its key, and a plain one from before is encrypted on open. */
class EncryptedDatabaseTest {
    private val key = "11".repeat(32)
    private val path = File.createTempFile("clinic-enc", ".db").apply { deleteOnExit() }.path

    private fun addUser(email: String, k: String?) = transaction(connectDatabase(path, k)) {
        Users.insert { it[Users.email] = email; it[passwordHash] = "x" }
    }

    private fun emails(k: String?) = transaction(connectDatabase(path, k)) { Users.selectAll().map { it[Users.email] } }

    @Test
    fun readableOnlyWithTheKey() {
        addUser("a@b.c", key)
        assertEquals(listOf("a@b.c"), emails(key))
        assertFalse(File(path).readBytes().decodeToString().contains("a@b.c"))
        assertFailsWith<Exception> { emails(null) }
        assertFailsWith<Exception> { emails("22".repeat(32)) }
    }

    @Test
    fun plainDatabaseIsEncryptedOnce() {
        addUser("old@b.c", null)
        assertEquals(listOf("old@b.c"), emails(key)) // migrated, nothing lost
        assertFailsWith<Exception> { emails(null) }
        assertFalse(File("$path.plain-backup").exists())
        assertEquals(listOf("old@b.c"), emails(key)) // second open: already encrypted, left alone
    }
}
