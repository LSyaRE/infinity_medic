package com.luminesway.infinityclinic.auth

import org.jetbrains.exposed.v1.core.Table
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** A session ends after this long without a request (D1, R-24). */
val SESSION_IDLE: Duration = 30.minutes

/** A session never lasts longer than this from sign-in, however active (D1, R-24). */
val SESSION_MAX: Duration = 12.hours

/**
 * Signed-in sessions. Only the token's SHA-256 is stored ([hashToken]), so a copy of the database can't be used to
 * sign in (R-24). Kept in the database so a server restart signs nobody out.
 */
object Sessions : Table("sessions") {
    val tokenHash = varchar("token_hash", 64)
    val email = varchar("email", 320).index()
    val createdAt = long("created_at")
    val lastSeenAt = long("last_seen_at")
    override val primaryKey = PrimaryKey(tokenHash)
}

/** SHA-256 of [token] in lowercase hex (64 characters): what [Sessions] stores instead of the token. */
internal fun hashToken(token: String): String =
    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.toByteArray()))
