package com.luminesway.infinityclinic

import io.ktor.server.testing.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** A07: a scheduled job runs on one central instance at a time, and a failing run doesn't stop the next ones. */
class JobsTest {
    @Test
    fun sqliteAlwaysRuns() {
        var runs = 0
        assertTrue(runExclusive(testDatabaseSqlite(), "purge") { runs++ })
        assertEquals(1, runs)
    }

    @Test
    fun onPostgresOnlyOneRunsAtATime() {
        requirePostgres()
        val db = testDatabase()
        val pool = Executors.newFixedThreadPool(2)
        val ran = List(2) { pool.submit<Boolean> { runExclusive(db, "purge") { Thread.sleep(500) } } }.map { it.get() }
        pool.shutdown()
        assertEquals(1, ran.count { it })
    }

    @Test
    fun aFailingRunIsLoggedAndTheLoopGoesOn() = testApplication {
        val db = testDatabaseSqlite()
        val second = CompletableDeferred<Unit>()
        var runs = 0
        application {
            scheduleJob(db, "flaky", every = 10.milliseconds) {
                runs++
                if (runs == 1) error("first run fails") else second.complete(Unit)
            }
        }
        startApplication()
        withTimeout(5.seconds) { second.await() }
    }
}
