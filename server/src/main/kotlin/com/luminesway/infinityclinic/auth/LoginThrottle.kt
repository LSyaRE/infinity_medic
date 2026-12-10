package com.luminesway.infinityclinic.auth

import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * Brute-force limits for sign-in and sign-up (R-24, D2): [maxFailures] wrong passwords within [window] for the same
 * e-mail and address lock that pair for [lockout]; an address may register at most [maxRegistrations] accounts per
 * [registrationWindow]. Locking the pair, not the e-mail, means an attacker can't lock the real person out.
 *
 * ponytail: in memory, per server process; a shared store (table or Redis) if the server ever runs as several instances.
 * Keys are never swept (one small entry per e-mail and address tried), which a restart clears.
 */
class LoginThrottle(
    private val maxFailures: Int = 5,
    private val window: Duration = 15.minutes,
    private val lockout: Duration = 15.minutes,
    private val maxRegistrations: Int = 10,
    private val registrationWindow: Duration = 1.hours,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val failures = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val registrations = ConcurrentHashMap<String, ArrayDeque<Long>>()

    /** True while [email] from [address] has [maxFailures] failures within [window], the last less than [lockout] ago. */
    fun isLocked(email: String, address: String): Boolean {
        val times = failures["$email|$address"] ?: return false
        return synchronized(times) { times.size >= maxFailures && now() - times.last() <= lockout.inWholeMilliseconds }
    }

    fun recordFailure(email: String, address: String) {
        val times = failures.computeIfAbsent("$email|$address") { ArrayDeque() }
        synchronized(times) { times.addRecent(now(), window, keep = maxFailures) }
    }

    /** A right password clears that pair's failures. */
    fun recordSuccess(email: String, address: String) {
        failures.remove("$email|$address")
    }

    /** False once [address] created [maxRegistrations] accounts within [registrationWindow]. */
    fun mayRegister(address: String): Boolean {
        val times = registrations[address] ?: return true
        return synchronized(times) { times.dropOlder(now(), registrationWindow); times.size < maxRegistrations }
    }

    /**
     * Counts an account created from [address]. Only created ones count: desktop sync calls register on every pass and
     * signs in when the e-mail is taken, so counting attempts would cut its sync after ten passes.
     */
    fun recordRegistration(address: String) {
        val times = registrations.computeIfAbsent(address) { ArrayDeque() }
        synchronized(times) { times.addRecent(now(), registrationWindow, keep = maxRegistrations) }
    }

    private fun ArrayDeque<Long>.addRecent(at: Long, window: Duration, keep: Int) {
        dropOlder(at, window)
        addLast(at)
        while (size > keep) removeFirst()
    }

    private fun ArrayDeque<Long>.dropOlder(at: Long, window: Duration) {
        while (isNotEmpty() && at - first() > window.inWholeMilliseconds) removeFirst()
    }
}
