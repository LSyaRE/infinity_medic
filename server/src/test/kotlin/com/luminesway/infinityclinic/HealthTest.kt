package com.luminesway.infinityclinic

import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.jdbc.Database
import kotlin.test.*

class HealthTest {
    @Test
    fun openDatabaseIsReady() = runBlocking { assertTrue(databaseReady(testDatabase())) }

    @Test
    fun unreachableDatabaseIsNotReady() = runBlocking {
        val down = Database.connect({ throw java.sql.SQLException("down") })
        assertFalse(databaseReady(down))
    }

    @Test
    fun liveAndReadyAnswerWithoutAppVersion() = testApplication {
        application { module(testDatabase()); requireClientVersion() }
        assertEquals(HttpStatusCode.OK, client.get("/health/live").status)
        assertEquals(HttpStatusCode.OK, client.get("/health/ready").status)
    }
}
