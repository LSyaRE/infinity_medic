# F1 · Endurecer el servidor: plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

> **Revisado 2026-12-09 (revisión A):** las Tareas 5 y 6 daban por hecho que solo el administrador sincroniza, y los
> miembros también lo hacen (`SyncEngine.kt:212-218`): `full=1` y las cabeceras de sync quedaban vetadas para ellos
> y su pasada acababa en `REJECTED`. Ahora T5 abre `full=1` a todo miembro, acotado a lo que ve (sucursal, R-21) y
> anotado con la `SYNC_PULL` diaria de A02; T6 ata las cabeceras al permiso de la acción, sin regla de administrador.
> Tarea 1 remite a A01 (e-mails de `/members/{email}` y excepción sin mensaje). Ver A02, A05, A10, A11.

**Goal:** que el servidor no filtre datos de pacientes por logs, sesiones eternas, fuerza bruta, la lista de
pacientes, archivos de sync sin cifrar o un proceso ajeno en el puerto 9090.

**Architecture:** todo el cambio vive en `server/` (plugins de Ktor, `AuthService`, `PatientRoutes`), salvo dos
piezas de escritorio en `app/shared/src/jvmMain` y `app/desktopApp`. No hay pantallas nuevas: solo un mensaje de
error nuevo en el login. Las sesiones pasan de un mapa en memoria a una tabla. La lista de pacientes se vuelve una
vista "de lista" (sin clínico, nombres catastróficos ocultos) y la sync pide la vista completa de forma explícita,
acotada a lo que cada rol ve.

**Tech Stack:** Kotlin 2 / Ktor 3.6.2 (server-core, auth, cors, status-pages, call-logging, body-limit), Exposed
1.6.1 + SQLite (sqlite-jdbc multiple-ciphers), logback 1.6.8, `javax.crypto` (AES-GCM) en escritorio.

**Spec:** [00-indice](2026-12-09-00-indice.md) (fila F1 y decisiones D1–D2), más el análisis del 2026-12-09
(§1 «Antes de usar el servidor central…», filas 1, 5–9) y `docs/legal/requisitos-producto.md` (R-06, R-08, R-11, R-21, R-22,
R-23, R-24).

## Global Constraints

- Todas las de [00-indice § Global Constraints](2026-12-09-00-indice.md#global-constraints-valen-en-todas-las-fases).
- **D1:** sesión válida mientras haya actividad en los últimos **30 min**, y nunca más de **12 h** desde el login.
  Constantes `SESSION_IDLE = 30.minutes` y `SESSION_MAX = 12.hours` en `server/.../auth/Sessions.kt`.
- **D2:** **5** fallos de login en **15 min** para el mismo e-mail + IP → **429** durante **15 min**. Registro:
  **10** por IP por hora → 429.
- El token nunca se guarda en claro: en la tabla va `sha256(token)` en hex (64 caracteres).
- Tamaño máximo de petición: **8 MiB** (`MAX_REQUEST_BYTES = 8L * 1024 * 1024`). El adjunto de consentimiento
  (5 MB, `Consent.kt:144`) en Base64 ocupa ~6,7 MB y debe seguir entrando.
- Ninguna línea de log lleva cuerpos de petición, documentos de paciente ni e-mails. Las rutas se registran con el
  segmento que sigue a `/patients/` o `/members/` sustituido por `*` (A01).
- No cambia ningún hash existente de la bitácora (R-22): las acciones nuevas se añaden al final del enum
  `AccessAction`. `SYNC_PULL` la añade A02 (Bloque A); esta fase solo añade `LIST`.
- **Sync de miembros:** los miembros (no administradores) también sincronizan los pacientes de su sucursal y sus
  registros clínicos (`SyncEngine.kt:212-218`, `syncPatients` → `syncClinical`). Ningún cambio de esta fase puede
  responder 403/400 a una petición de su sync que hoy funciona: un 403 en un listado acaba la pasada en
  `SyncFailure(REJECTED)` (`SyncEngine.kt:108-113`), y en un `create` de registro clínico se pierde en silencio
  (`createdOrNull`, `:119-120`). `memberSyncsItsBranchPatientsIntoTheClinicItsAdministratorMapped` (`SyncTest.kt:140`)
  debe seguir en verde.

## Review Focus

1. **Un atacante falla 5 veces con el e-mail de otra persona.** Lo esperable es que solo quede bloqueado ese par
   e-mail + IP, y que la persona real entre desde su equipo. → test `lockoutIsPerEmailAndAddress` (Task 4).
2. **Una consulta larga, con la app en uso durante más de 30 minutos.** La sesión no debe caer mientras haya
   actividad, pero sí a las 12 h. → test `activeSessionSlidesUntilAbsoluteLimit` (Task 3).
3. **El servidor se reinicia a mitad de la jornada.** Nadie pierde la sesión (hoy se pierde). → test
   `sessionSurvivesANewAuthService` (Task 3).
4. **La sync de escritorio trae un paciente con enfermedad catastrófica.** Ocultar el nombre en la lista no debe
   borrar sus apellidos en la otra base. → test `adminFullListKeepsNamesAndIsLogged` (Task 5) y
   `syncKeepsCatastrophicNames` (Task 5, `SyncTest`).
6. **Una enfermera de la sucursal Sur sincroniza desde su escritorio.** Su pasada debe terminar sin error y traer
   solo los pacientes de Sur; con `?full=1` no ve los de Matriz, y recepción nunca recibe lo clínico. → tests
   `memberFullListIsItsBranchOnly`, `receptionFullListHasNoClinicalData` (Task 5) y
   `memberSyncsItsBranchPatientsIntoTheClinicItsAdministratorMapped` (`SyncTest`, existente).
7. **Un trabajador clínico sube sus propias consultas por la sync.** Deben llegar con su hora original; recepción y
   cualquiera que declare otro autor siguen fuera. → `SyncHeadersTest` (Task 6).
5. **Alguien actualiza la app de escritorio con un `sync-*.json` en claro de la versión anterior.** El archivo debe
   leerse y reescribirse cifrado, sin perder el estado de sync. → test
   `plainLegacyFileIsReadThenRewrittenEncrypted` (Task 7).

---

### Task 1: Logs sin datos de pacientes, errores uniformes y registro de llamadas

> **Ampliada por [A01](../../tareas/A01-logs-sin-datos.md)** (P0, se adelanta): A01 ejecuta esta tarea como su Paso 1
> y le añade, sin repetirlos aquí, los e-mails de `/members/{email}` en `redactedPath` (Pasos 2–3), la excepción
> registrada **sin mensaje** (`cause.redacted()`, Pasos 5–6), la comprobación de query y cabeceras (Paso 7) y los
> avisos de Exposed (Pasos 8–9). Si A01 ya está integrada, esta tarea está hecha: sáltala. Si se ejecuta sola, los
> dos puntos del Step 3 marcados «(A01)» ya van con la versión de A01.

**Files:**
- Modify: `server/src/main/resources/logback.xml` (hoy `<root level="trace">`)
- Modify: `server/build.gradle.kts` (añadir `ktor-server-status-pages` y `ktor-server-call-logging`)
- Modify: `gradle/libs.versions.toml` (`ktor-serverStatusPages`, `ktor-serverCallLogging`, con `version.ref = "ktor"`)
- Create: `server/src/main/kotlin/com/luminesway/infinityclinic/Observability.kt`
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt` (`module`: instalar ambos plugins)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/ObservabilityTest.kt`

**Interfaces:**
- Produces: `internal fun redactedPath(path: String): String`, `fun Application.installObservability()`.
- **Hueco para F4 (MFA):** el `StatusPages` de `installObservability()` es el único del servidor (no instales otro
  en `Application.module`). F4 Tarea 5 le añadirá `exception<MfaRequiredException>` → 403 con cuerpo `MFA_REQUIRED`
  (y A11 lo da por hecho: la excepción sale de `ClinicService.get` dentro de su hook). Ese mapeo debe ganar al de
  `Throwable` → 500. En Ktor, `StatusPages` elige el manejador de la clase registrada **más cercana** en la jerarquía
  de la excepción, no el primero registrado (`selectNearestParentClass` en el código del plugin); sin verificar en
  3.6.2 dentro de este repo, porque el plugin aún no está en el classpath. Por eso: deja los manejadores en un
  bloque fácil de ampliar, no conviertas `Throwable` en un `when` sobre el tipo, y F4 Tarea 5 debe incluir un test
  que lance `MfaRequiredException` con `installObservability()` instalado y espere 403 `MFA_REQUIRED`, no 500.
  Esta tarea no implementa nada de MFA.

- [ ] **Step 1: Escribir los tests que fallan**

```kotlin
class ObservabilityTest {
    @Test
    fun patientDocumentsNeverReachTheLog() {
        assertEquals("/clinics/3/patients/*", redactedPath("/clinics/3/patients/1712345678"))
        assertEquals("/clinics/3/patients/*/consultations", redactedPath("/clinics/3/patients/1712345678/consultations"))
        assertEquals("/clinics/3/patients", redactedPath("/clinics/3/patients"))
        assertEquals("/auth/login", redactedPath("/auth/login"))
    }

    @Test
    fun sqlIsNotLoggedByDefault() {
        assertFalse(LoggerFactory.getLogger("Exposed").isDebugEnabled)
        assertFalse(LoggerFactory.getLogger("ROOT").isTraceEnabled)
    }

    @Test
    fun anUnexpectedErrorAnswers500WithoutDetails() = testApplication {
        application {
            installObservability()
            routing { get("/boom") { error("secret 1712345678") } }
        }
        val response = client.get("/boom")
        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertFalse("1712345678" in response.bodyAsText())
    }
}
```

- [ ] **Step 2: Ejecutarlos y ver que fallan**

Run: `./gradlew :server:test --tests "*ObservabilityTest*"`
Expected: FAIL (`redactedPath` y `installObservability` no existen; `isTraceEnabled` es true).

- [ ] **Step 3: Implementar**

  - En `logback.xml`, `<root level="${LOG_LEVEL:-INFO}">` y `<logger name="Exposed" level="${LOG_SQL_LEVEL:-WARN}"/>`.
    Añade un comentario: `LOG_SQL_LEVEL=DEBUG` solo en desarrollo, porque imprime valores de pacientes (R-23).
  - En `Observability.kt`:
    - `redactedPath` sustituye por `*` el segmento que sigue a `patients` o a `members` (A01, Paso 3).
    - `installObservability()` instala `StatusPages`: `BadRequestException` → 400 sin cuerpo y sin log, y
      `Throwable` → 500 sin cuerpo, registrando `log.error("Unhandled {} {}", method, redactedPath(path),
      cause.redacted())`: tipo y traza, **nunca el mensaje de `cause`**, que en los errores de SQL y JSON lleva datos
      del paciente (A01, Pasos 5–6).
    - También instala `CallLogging` a nivel INFO con el formato `"$status $method ${redactedPath(path)} ${ms}ms"`,
      con `call.request.path()` (sin query, nunca `uri`), sin cabeceras ni cuerpo.
  - Llama a `installObservability()` en `Application.module`, antes de `ContentNegotiation`.

- [ ] **Step 4: Ejecutar y ver que pasan**

Run: `./gradlew :server:test --tests "*ObservabilityTest*"`
Expected: PASS (3 tests).

- [ ] **Step 5: Verificación global y commit**

Run: el comando de verificación global del índice. Expected: `BUILD SUCCESSFUL`.

```bash
git add server/src/main/resources/logback.xml server/build.gradle.kts gradle/libs.versions.toml server/src/main/kotlin/com/luminesway/infinityclinic/Observability.kt server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt server/src/test/kotlin/com/luminesway/infinityclinic/ObservabilityTest.kt
git commit -m "Server logs keep patient data out: no SQL, redacted paths, bare 500s (F1, R-23)"
```

---

### Task 2: Límite de tamaño de petición

**Files:**
- Modify: `gradle/libs.versions.toml`, `server/build.gradle.kts` (`io.ktor:ktor-server-body-limit`, `version.ref = "ktor"`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Observability.kt` (constante e instalación)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/ObservabilityTest.kt`

**Interfaces:**
- Produces: `const val MAX_REQUEST_BYTES = 8L * 1024 * 1024`; `installObservability()` instala también `RequestBodyLimit`.

- [ ] **Step 1: Escribir los tests que fallan**

```kotlin
@Test
fun anOversizedBodyIsRefusedBeforeItIsRead() = testApplication {
    application { module(testDatabase()) }
    val response = client.post("/auth/login") {
        contentType(ContentType.Application.Json)
        setBody("x".repeat((MAX_REQUEST_BYTES + 1).toInt()))
    }
    assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
}

@Test
fun aFiveMegabyteConsentScanStillFits() {
    // Consent.kt: 5 MB decoded, Base64 grows it by 4/3, plus the JSON around it.
    assertTrue(5L * 1024 * 1024 * 4 / 3 + 64 * 1024 < MAX_REQUEST_BYTES)
}
```

- [ ] **Step 2: Ejecutar y ver que falla**

Run: `./gradlew :server:test --tests "*ObservabilityTest*"`
Expected: FAIL (`MAX_REQUEST_BYTES` no existe).

- [ ] **Step 3: Instalar `RequestBodyLimit { bodyLimit { MAX_REQUEST_BYTES } }` en `installObservability()`**

Si la versión de Ktor no publica `ktor-server-body-limit`, usa un interceptor `ApplicationCallPipeline.Plugins`
que compare `Content-Length` y responda 413, con `// ponytail: Content-Length only; chunked bodies pass`.

- [ ] **Step 4: Ejecutar y ver que pasan**

Run: `./gradlew :server:test --tests "*ObservabilityTest*" --tests "*ConsentTest*"`
Expected: PASS (`ConsentTest` sigue subiendo adjuntos).

- [ ] **Step 5: Commit**

```bash
git add gradle/libs.versions.toml server/build.gradle.kts server/src/main/kotlin/com/luminesway/infinityclinic/Observability.kt server/src/test/kotlin/com/luminesway/infinityclinic/ObservabilityTest.kt
git commit -m "Requests over 8 MiB get a 413 before they are read (F1, R-23)"
```

---

### Task 3: Sesiones guardadas que caducan (D1)

**Files:**
- Create: `server/src/main/kotlin/com/luminesway/infinityclinic/auth/Sessions.kt` (tabla + constantes + `hashToken`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Database.kt` (`SchemaUtils.create(..., Sessions)`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/auth/AuthRoutes.kt` (`AuthService`: quitar `ConcurrentHashMap`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt` (purga diaria junto a `purgeClosedAccounts`)
- Modify: `docs/operacion/incidentes.md` (paso 2, «revocar tokens»: ahora es `DELETE FROM sessions`, sin reiniciar)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/SessionTest.kt`

**Interfaces:**
- Produces:
  - `object Sessions : Table("sessions") { tokenHash varchar(64) PK; email varchar(320) index; createdAt long; lastSeenAt long }`
  - `val SESSION_IDLE: Duration = 30.minutes`, `val SESSION_MAX: Duration = 12.hours`
  - `internal fun hashToken(token: String): String` (SHA-256 en hex)
  - `class AuthService(db: Database, private val now: () -> Long = System::currentTimeMillis)`
  - Mismas firmas públicas que hoy: `createSession(email): String`, `emailForToken(token): String?`, `logout(token)`.
  - `fun endSessions(email: String, except: String? = null)`: borra las sesiones de la cuenta menos `except`; la usan `closeAccount`, `changePassword(keepToken)` y F4 (MFA).
  - `fun purgeExpiredSessions(): Int`
- Consumes: los mismos lugares que hoy invalidan sesiones (`closeAccount`, `changePassword(keepToken)`), que pasan a
  borrar filas de `Sessions`.

- [ ] **Step 1: Escribir los tests que fallan**

```kotlin
class SessionTest {
    private var clock = 1_000_000L
    private fun service(db: Database = testDatabase()) = AuthService(db) { clock }

    @Test
    fun tokenIsStoredHashed() {
        val db = testDatabase()
        val token = service(db).createSession("ana@clinica.com")
        val stored = transaction(db) { Sessions.selectAll().single()[Sessions.tokenHash] }
        assertNotEquals(token, stored)
        assertEquals(hashToken(token), stored)
    }

    @Test
    fun sessionSurvivesANewAuthService() {
        val db = testDatabase()
        val token = service(db).createSession("ana@clinica.com")
        assertEquals("ana@clinica.com", service(db).emailForToken(token))
    }

    @Test
    fun idleSessionExpires() {
        val auth = service()
        val token = auth.createSession("ana@clinica.com")
        clock += SESSION_IDLE.inWholeMilliseconds + 1
        assertNull(auth.emailForToken(token))
    }

    @Test
    fun activeSessionSlidesUntilAbsoluteLimit() {
        val auth = service()
        val token = auth.createSession("ana@clinica.com")
        repeat(23) { clock += 29.minutes.inWholeMilliseconds; assertNotNull(auth.emailForToken(token)) } // 11 h 7 min
        clock += 1.hours.inWholeMilliseconds
        assertNull(auth.emailForToken(token)) // past 12 h even though it was active
    }

    @Test
    fun logoutPasswordChangeAndClosingEndSessions() = testApplication {
        application { module(testDatabase()) }
        // register → token A; login → token B; POST /auth/password with A → B gets 401 on /auth/me, A doesn't;
        // POST /auth/logout with A → A gets 401.
    }

    @Test
    fun purgeDropsOnlyExpiredRows() {
        val auth = service()
        auth.createSession("old@clinica.com")
        clock += SESSION_MAX.inWholeMilliseconds + 1
        auth.createSession("new@clinica.com")
        assertEquals(1, auth.purgeExpiredSessions())
    }
}
```

`logoutPasswordChangeAndClosingEndSessions` lleva el cuerpo descrito en el comentario: tres asserts de
`HttpStatusCode.Unauthorized` / `OK` sobre `GET /auth/me`.

- [ ] **Step 2: Ejecutar y ver que fallan**

Run: `./gradlew :server:test --tests "*SessionTest*"`
Expected: FAIL (`Sessions`, `hashToken`, el constructor con reloj y `purgeExpiredSessions` no existen).

- [ ] **Step 3: Implementar**

  - `emailForToken` busca por `hashToken(token)` y devuelve null si `now - lastSeenAt > SESSION_IDLE` o
    `now - createdAt > SESSION_MAX`.
  - Para no escribir en cada petición, actualiza `lastSeenAt` solo si han pasado más de 60 s desde la última vez.
    Deja un comentario `ponytail:` sobre ese margen.
  - `purgeExpiredSessions` borra las filas caducadas por cualquiera de los dos límites. Se llama en el bucle diario
    de `Application.module`.
  - Actualiza el KDoc de `AuthService`: quita el `ponytail:` de «sessions stay in memory» y cita R-24 y D1.

- [ ] **Step 4: Ejecutar y ver que pasan**

Run: `./gradlew :server:test --tests "*SessionTest*" --tests "*AuthTest*"`
Expected: PASS.

- [ ] **Step 5: Verificación global y commit**

Run: el comando de verificación global. Expected: `BUILD SUCCESSFUL`. `SyncTest` (desktopApp) usa dos servidores
reales: comprueba que sigue verde.

```bash
git add server/src/main/kotlin/com/luminesway/infinityclinic/auth/Sessions.kt server/src/main/kotlin/com/luminesway/infinityclinic/auth/AuthRoutes.kt server/src/main/kotlin/com/luminesway/infinityclinic/Database.kt server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt docs/operacion/incidentes.md server/src/test/kotlin/com/luminesway/infinityclinic/SessionTest.kt
git commit -m "Sessions are stored hashed and expire after 30 min idle or 12 h (F1, R-24)"
```

---

### Task 4: Límite de intentos en login y registro (D2)

**Files:**
- Create: `server/src/main/kotlin/com/luminesway/infinityclinic/auth/LoginThrottle.kt`
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/auth/AuthRoutes.kt` (`authRoutes(service, throttle)`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt`
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/auth/AuthApi.kt` (`AuthResult.TooManyAttempts`, 429)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/auth/AuthScreen.kt` (mensaje)
- Modify: `app/shared/src/commonMain/composeResources/values/strings.xml`, `values-en/strings.xml` (`auth_too_many_attempts`)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/LoginThrottleTest.kt`

**Interfaces:**
- Produces:
  - `class LoginThrottle(maxFailures: Int = 5, window: Duration = 15.minutes, lockout: Duration = 15.minutes, maxRegistrations: Int = 10, registrationWindow: Duration = 1.hours, now: () -> Long = System::currentTimeMillis)`
  - `fun isLocked(email: String, address: String): Boolean`
  - `fun recordFailure(email: String, address: String)`
  - `fun recordSuccess(email: String, address: String)` (limpia los fallos de ese par)
  - `fun tryRegister(address: String): Boolean`
  - `fun Route.authRoutes(service: AuthService, throttle: LoginThrottle = LoginThrottle())`
  - `AuthResult.TooManyAttempts` en la app.
- La dirección es `call.request.origin.remoteHost`. Detrás del proxy de F2 es real gracias a `XForwardedHeaders` (F2, Task 3).

- [ ] **Step 1: Escribir los tests que fallan**

```kotlin
class LoginThrottleTest {
    private var clock = 0L
    private val throttle = LoginThrottle { clock }

    @Test
    fun fiveFailuresLockForFifteenMinutes() {
        repeat(5) { throttle.recordFailure("ana@clinica.com", "1.2.3.4") }
        assertTrue(throttle.isLocked("ana@clinica.com", "1.2.3.4"))
        clock += 15.minutes.inWholeMilliseconds + 1
        assertFalse(throttle.isLocked("ana@clinica.com", "1.2.3.4"))
    }

    @Test
    fun lockoutIsPerEmailAndAddress() {
        repeat(5) { throttle.recordFailure("ana@clinica.com", "6.6.6.6") }
        assertFalse(throttle.isLocked("ana@clinica.com", "1.2.3.4"))
        assertFalse(throttle.isLocked("luis@clinica.com", "6.6.6.6"))
    }

    @Test
    fun failuresOutsideTheWindowDontCount() {
        repeat(4) { throttle.recordFailure("ana@clinica.com", "1.2.3.4") }
        clock += 16.minutes.inWholeMilliseconds
        throttle.recordFailure("ana@clinica.com", "1.2.3.4")
        assertFalse(throttle.isLocked("ana@clinica.com", "1.2.3.4"))
    }

    @Test
    fun lockedLoginAnswers429EvenWithTheRightPassword() = testApplication {
        application { module(testDatabase()) }
        // register ana/secreto123; 5 × POST /auth/login with a wrong password → 401;
        // 6th with the right password → 429 (TooManyRequests).
    }

    @Test
    fun eleventhRegistrationFromOneAddressIn1HourIs429() {
        repeat(10) { assertTrue(throttle.tryRegister("1.2.3.4")) }
        assertFalse(throttle.tryRegister("1.2.3.4"))
    }
}
```

- [ ] **Step 2: Ejecutar y ver que fallan**

Run: `./gradlew :server:test --tests "*LoginThrottleTest*"`
Expected: FAIL (`LoginThrottle` no existe).

- [ ] **Step 3: Implementar**

  - `LoginThrottle` guarda en `ConcurrentHashMap<String, ArrayDeque<Long>>` las marcas de tiempo por clave
    `"$email|$address"`.
  - Añade `// ponytail: in memory, per server process; a shared store (table or Redis) if the server ever runs as several instances`.
  - En `/auth/login`: si `isLocked`, 429 **antes** de verificar la contraseña (así no gasta PBKDF2). Si falla,
    `recordFailure`; si entra, `recordSuccess`.
  - En `/auth/register`: si `!tryRegister(address)`, 429.
  - En la app, `AuthApi.send` mapea `HttpStatusCode.TooManyRequests` → `AuthResult.TooManyAttempts`, y
    `AuthScreen` muestra `auth_too_many_attempts`. Texto es: «Demasiados intentos. Espera 15 minutos y vuelve a
    intentarlo.». En: «Too many attempts. Wait 15 minutes and try again.».

- [ ] **Step 4: Ejecutar y ver que pasan**

Run: `./gradlew :server:test --tests "*LoginThrottleTest*" --tests "*AuthTest*"`
Expected: PASS.

- [ ] **Step 5: Revisión del texto con impeccable**

Sigue el protocolo del índice, pasos 1, 5 y 6, con `impeccable clarify app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/auth/AuthScreen.kt`.
Solo se revisa el mensaje nuevo (modo Operate). No se cambia la pantalla.

- [ ] **Step 6: Verificación global y commit**

```bash
git add server/src/main/kotlin/com/luminesway/infinityclinic/auth/LoginThrottle.kt server/src/main/kotlin/com/luminesway/infinityclinic/auth/AuthRoutes.kt server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/auth/AuthApi.kt app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/auth/AuthScreen.kt app/shared/src/commonMain/composeResources/values/strings.xml app/shared/src/commonMain/composeResources/values-en/strings.xml server/src/test/kotlin/com/luminesway/infinityclinic/LoginThrottleTest.kt
git commit -m "Login locks for 15 min after 5 failures per e-mail and address; sign-ups are capped (F1, R-24)"
```

---

### Task 5: Lista de pacientes sin fugas, registrada en la bitácora; la sync pide la completa, acotada a lo que cada rol ve

**Depende de:** [A02](../../tareas/A02-sync-sin-lecturas-falsas.md) Bloque A, Pasos 1–5 (`SYNC_PULL` al final del
enum, etiqueta «Sincronizó» / «Synced», `logSyncPull` e índice `access_log_clinic_document_at`). Si A02 no ha
entrado, ejecuta antes esos pasos tal cual; esta tarea **no** vuelve a añadir `SYNC_PULL` ni su etiqueta. A05
(Pasos 3–5) añade después la paginación opcional sobre la firma de aquí. No la ejecutes a la vez que A11: las dos
tocan el `get` de `/patients` y la resolución de `scope`.

**Decisión, tomada tras leer el código:**
- La app abre cada paciente con `GET /patients/{document}` (`MainScreen.kt:209`), y busca y pinta las filas por
  `displayLabel` (`PatientsTable.kt:95`, `PatientSearch.kt:58`). La lista (`MainScreen.kt:338`) **no necesita**
  datos clínicos ni el nombre de un paciente catastrófico.
- La sync (`SyncEngine.patientsOf`, `SyncEngine.kt:544-545`) necesita el registro entero para mezclar
  `PATIENT_FIELDS` y para escribir la mezcla (`write`, `:477-478`). **No es solo del administrador:** la usan
  `syncClinic` para las clínicas propias (`ownClinics()`, `:541`) y, para las clínicas donde la cuenta es miembro,
  `syncPatients(lc.id, rc.id, onlyBranch = lc.myBranchId)` (`:212-218`), que llama a `patientsOf` en los dos lados
  (`:313-314`, `:369`), además del `total` (`:194`). Un 403 ahí pasa por `.ok()` y acaba la pasada del miembro en
  `SyncFailure(REJECTED)`. Por eso `?full=1` vale para **cualquier miembro** de la clínica.
- Qué ve hoy cada rol (verificado): `scope` = `ClinicService.get` + `visibleIds` (`ClinicRoutes.kt:211-214`,
  `ClinicRoutes.kt:57`, `:69-73`). `GET /patients` devuelve `service.list(visible)` **sin filtrar por sucursal**
  (`PatientRoutes.kt:445-448`), y `GET /{document}` tampoco (`:449-453`): hoy un jefe o trabajador ve toda la
  clínica (y el pool, si comparte) y puede abrir cualquier ficha. Su sync, en cambio, solo usa su sucursal
  (`SyncEngine.kt:313` filtra `mine`, `:348` salta los demás de `theirs`). Decisión:
  - **administrador** → `full=1` sobre `visible` (la clínica y el pool compartido), como la lista de hoy;
    `patientsOf` ya se queda con los de su clínica (`:545`);
  - **jefe o trabajador** → `full=1` solo sobre su clínica y `branchId == clinic.myBranchId`. Es **menos** de lo
    que ve hoy y justo lo que su sync usa: no amplía nada. Los pacientes sin sucursal (`branchId` nulo) tampoco
    entran, igual que hoy en su sync. Un no administrador sin sucursal (no debería existir: `Member.branchId` no es
    nulo, `Clinic.kt:211`) recibe la lista vacía, nunca la clínica entera;
  - la lista normal (sin `full`) conserva el alcance de hoy, solo que en vista de lista. Acotarla por sucursal es
    otra decisión (cambia lo que ven en la tabla), fuera de esta tarea.
- Lo clínico solo si `seesClinical` (`clinic.shown`, R-21), también con `full=1`: recepción y administración lo
  reciben vacío, como hoy, y su sync ya lo trata como «sin cambios» (KDoc de `syncPatients`, `:307-311`).
- Con `full=1` los nombres de los catastróficos se conservan: si llegaran vacíos, la mezcla los vería como un cambio
  y los mandaría en un `PUT` (400 `FIRST_SURNAME_REQUIRED` → `REJECTED`, o apellidos borrados en la otra base).
- **Bitácora (R-22), sin duplicar acciones:**
  - lista normal → **una `LIST` por llamada**, con `document = ""` (es una acción humana: abrir la pantalla);
  - `full=1` → `logSyncPull(by, clinic.id, "")` de A02: **como mucho una `SYNC_PULL` con documento vacío por cuenta,
    clínica y día**, la «de la lista». No una por llamada (una pasada llama a `patientsOf` 3–4 veces por clínica,
    288 pasadas al día) ni una por paciente (las de paciente ya las dejan los listados clínicos de A02, solo para
    quien ve lo clínico). El KDoc de `SYNC_PULL` de A02 ya prevé el documento vacío.
- **Tensión R-08/R-22 (señalada):** cualquier miembro con token puede pedir `full=1` a mano y obtener en bloque los
  nombres de los catastróficos de su sucursal con una sola línea al día, en vez de un `REVEAL_NAME` por paciente. No
  amplía lo de hoy (la lista actual da esos nombres de toda la clínica, sin línea). Si la clínica no lo acepta, la
  alternativa es que la sync no fusione los nombres de los catastróficos y `full=1` también los oculte: otra tarea.

**Files:**
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/audit/AccessLog.kt` (añadir `LIST` **al final** del enum, después del `SYNC_PULL` de A02)
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/Patient.kt` (`fun PatientSummary.listed(): PatientSummary`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/patients/PatientRoutes.kt` (`get` de `/patients`, `:444-448`, y `PatientService.list`, `:87-94`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/PatientApi.kt` (`list(token, clinicId, full = false)`, `:19`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/sync/SyncEngine.kt:544-545` (`full = true`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/clinics/AccessLogUi.kt` (etiqueta de `LIST`)
- Modify: `values/strings.xml`, `values-en/strings.xml` (`access_action_list` «Vio la lista de pacientes» / «Viewed the patient list»; `access_action_sync_pull` ya existe por A02: «Sincronizó» / «Synced»)
- Revisar (sin verificar si hace falta cambio): `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/MainScreen.kt:205-213` (ver Step 3)
- Test: `core/src/commonTest/kotlin/com/luminesway/infinityclinic/PatientListedTest.kt` (crear), `server/src/test/kotlin/com/luminesway/infinityclinic/PatientListTest.kt` (crear), `server/src/test/kotlin/com/luminesway/infinityclinic/AccessLogTest.kt` (modificar), `app/desktopApp/src/test/kotlin/com/luminesway/infinityclinic/SyncTest.kt` (modificar)

**Interfaces:**
- Consumes (A02): `fun logSyncPull(email: String, clinicId: Long, document: String, at: Long = System.currentTimeMillis())`.
- Produces:
  - `fun PatientSummary.listed(): PatientSummary`: `withoutClinical()`; y si `catastrophic`, además
    `firstSurname = ""`, `firstName = ""`, `secondSurname = null`, `middleName = null`. `catastrophic` y `document`
    se conservan, así que `displayLabel` sigue siendo el documento.
  - `PatientService.list(clinicIds: List<Long>, by: String, clinicId: Long, full: Boolean, branchId: Long? = null): List<PatientSummary>`.
    Con `branchId`, solo los pacientes de esa sucursal (`Patients.branchId eq branchId`). Registra, en la misma
    transacción, una `LIST` (`logAccess(by, clinicId, "", LIST)`) o, si `full`, `logSyncPull(by, clinicId, "")`.
    A05 añade `offset` y `limit` detrás.
  - `PatientApi.list(token: String, clinicId: Long, full: Boolean = false)` → `GET /clinics/{id}/patients?full=1`.
- Regla de la ruta (`full = call.request.queryParameters["full"] == "1"`):
  - sin `full`: `service.list(visible, call.owner, clinic.id, full = false).map { clinic.shown(it).listed() }`;
  - con `full` y `clinic.isAdmin`: `service.list(visible, call.owner, clinic.id, full = true).map(clinic::shown)`;
  - con `full` y sin `isAdmin`: si `clinic.myBranchId == null`, lista vacía; si no,
    `service.list(listOf(clinic.id), call.owner, clinic.id, full = true, branchId = clinic.myBranchId).map(clinic::shown)`.
  - Nunca 403 por `full`: la sync de un miembro no debe cortarse (ver Global Constraints).

- [ ] **Step 1: Escribir los tests que fallan**

```kotlin
// core: PatientListedTest
@Test
fun listedHidesClinicalAndCatastrophicNames() {
    val p = PatientSummary(firstSurname = "Torres", firstName = "Luis", document = "1700000001",
        birthDate = LocalDate(1990, 1, 1), allergies = "Penicilina", catastrophic = true, secondSurname = "Paz")
    val l = p.listed()
    assertEquals("", l.firstSurname); assertEquals("", l.firstName); assertNull(l.secondSurname)
    assertNull(l.allergies); assertTrue(l.catastrophic); assertEquals("1700000001", l.displayLabel)
}

@Test
fun listedKeepsOrdinaryNames() {
    val p = PatientSummary(firstSurname = "Torres", firstName = "Luis", document = "1700000001", birthDate = LocalDate(1990, 1, 1))
    assertEquals("Torres Luis", p.listed().fullName)
}
```

```kotlin
// server: PatientListTest. Clinic "Norte" with branches Matriz and Sur; doctor = admin MEDICINA;
// nurse = WORKER ENFERMERIA in Matriz; south = WORKER ENFERMERIA in Sur; desk = WORKER RECEPCION in Matriz.
// Patient 1700000001 "Torres", catastrophic, allergies "Penicilina", in Matriz.
@Test fun listNeverCarriesCatastrophicNamesOrClinicalData()  // GET /patients as nurse → names "" for the catastrophic one, allergies null for all
@Test fun eachListCallLeavesOneListLine()                    // 2 GETs → access log has exactly 2 LIST lines, document ""
@Test fun adminFullListKeepsNamesAndIsLogged()               // admin GET ?full=1 twice → "Torres" and allergies present;
                                                             // exactly one SYNC_PULL line, document "", by doctor (A02: one a day)
@Test fun memberFullListIsItsBranchOnly()                    // nurse ?full=1 → 200 with "Torres" and allergies;
                                                             // south ?full=1 → 200 without 1700000001; south's plain GET still lists it,
                                                             // in list view (today's scope, not widened nor narrowed here)
@Test fun receptionFullListHasNoClinicalData()               // desk ?full=1 → 200, "Torres" present, allergies null, catastrophic true;
                                                             // one SYNC_PULL line by desk
@Test fun existingLogStillVerifiesAfterNewActions()          // write lines, GET access-log → intact = true
```

Cada test hace tres cosas: crea la clínica, el paciente catastrófico (PUT con `catastrophic = true`) y los
miembros, igual que `PrescriptionRoutesTest`, con el `signUp` compartido de F0. Las aserciones son las de los
comentarios.

```kotlin
// server: AccessLogTest.openingARecordAndWritesAreLoggedAndTamperingIsDetected (:47), which GETs the list at :55.
// The list now leaves a LIST line: expected actions become RESTORE, DELETE, READ, LIST, CREATE, and the
// "all lines are about 1700000001" check skips the LIST one (document ""). Update its comment: the list is logged.
```

```kotlin
// desktopApp: SyncTest
@Test fun syncKeepsCatastrophicNames() // catastrophic patient on local → run() → remote GET /patients/{doc} has firstSurname "Torres"
// memberSyncsItsBranchPatientsIntoTheClinicItsAdministratorMapped (:140) stays as it is, except the two asserts
// that read allergies from the list (:180 and :184): they ask for list(..., full = true), because the list view
// no longer carries them. What they check (Penicilina not lost on either side) doesn't change.
```

- [ ] **Step 2: Ejecutar y ver que fallan**

Run: `./gradlew :core:jvmTest --tests "*PatientListedTest*" :server:test --tests "*PatientListTest*" --tests "*AccessLogTest*"`
Expected: FAIL (`listed` y `LIST` no existen; la lista trae nombres; un trabajador de Sur recibe el paciente de
Matriz con `full=1`).

- [ ] **Step 3: Implementar**

  - `listed()` va en `Patient.kt`, junto a `withoutClinical`, con KDoc que cite R-08 y R-21.
  - La ruta y el servicio, según «Regla de la ruta». Cambia el comentario de la ruta («The list is not a read…»,
    `PatientRoutes.kt:444`) por el nuevo contrato: lista en vista de lista y una `LIST` por llamada; `full=1` para
    la sync, acotado a la sucursal de quien no administra, con una `SYNC_PULL` al día (R-08, R-21, R-22). Quita el
    `ponytail:` de «returns every patient» solo si entra A05; si no, se queda.
  - `SyncEngine.patientsOf` llama a `patients.list(token, clinicId, full = true)`. Añade a su KDoc: «for a member,
    the server answers only its branch's patients».
  - `AccessLogUi.label` cubre `LIST`.
  - **Comprueba `MainScreen.kt:205-213`:** si `get` falla, el `else` deja seleccionada la fila de lista. Si se
    puede editar desde ahí, una edición mandaría `allergies = null` (el `PUT` de quien ve lo clínico sobrescribe lo
    clínico: `keepClinical = !clinic.seesClinical`, `PatientRoutes.kt:488`) o apellidos vacíos. Sin verificar si el
    formulario de edición parte de `selectedPatient`. Si es así, en ese `else` deselecciona (`selectedPatient =
    null`) y muestra el snackbar de error que ya existe; añade el archivo al commit.
  - Busca otros tests que lean nombres o clínico de la lista o cuenten líneas de la bitácora tras un `GET` de la
    lista: `grep -rn 'patients")' server/src/test app/desktopApp/src/test`. Los que leen nombres o clínico pasan a
    `?full=1` (o a `GET /{document}`); los que cuentan líneas suman la `LIST`.

- [ ] **Step 4: Ejecutar y ver que pasan**

Run: `./gradlew :core:jvmTest :server:test :app:desktopApp:test`
Expected: PASS (también `PatientTest`, `AccessLogTest` y `SyncTest`, incluido
`memberSyncsItsBranchPatientsIntoTheClinicItsAdministratorMapped` sin otro cambio que sus dos `full = true`).

- [ ] **Step 5: Verificación global y commit**

```bash
git add core/src/commonMain/kotlin/com/luminesway/infinityclinic/audit/AccessLog.kt core/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/Patient.kt server/src/main/kotlin/com/luminesway/infinityclinic/patients/PatientRoutes.kt app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/PatientApi.kt app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/sync/SyncEngine.kt app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/clinics/AccessLogUi.kt app/shared/src/commonMain/composeResources/values/strings.xml app/shared/src/commonMain/composeResources/values-en/strings.xml core/src/commonTest/kotlin/com/luminesway/infinityclinic/PatientListedTest.kt server/src/test/kotlin/com/luminesway/infinityclinic/PatientListTest.kt server/src/test/kotlin/com/luminesway/infinityclinic/AccessLogTest.kt app/desktopApp/src/test/kotlin/com/luminesway/infinityclinic/SyncTest.kt
git commit -m "Patient list hides catastrophic names and clinical data server-side and is logged; sync asks for the full list, a member only its branch (F1, R-08, R-21, R-22)"
```

---

### Task 6: Las cabeceras de sync valen para quien puede hacer la acción

**Decisión, tomada tras leer el código:**
- La versión anterior («solo el administrador, porque solo él sincroniza») rompía la sync de los miembros: su
  `syncClinical` → `syncInserts` sube sus propios registros con `X-Sync-Created-At` (`SyncEngine.kt:431-441`) y sus
  pacientes nuevos con `X-Sync-Copy` (`:336`, `:352`). Un 403 ahí se pierde en silencio en los registros
  (`createdOrNull`: se reintenta en cada pasada y nunca sube) y corta la pasada en los pacientes (`else ->
  result.ok(true)` → `REJECTED`). Regla nueva: **una cabecera de sync vale para quien tiene el permiso de la acción
  que acompaña, y nada más.** No hay regla de administrador ni `SyncHeaderForbidden`.
- **`X-Sync-Created-At`** (consulta, receta, certificado, consentimiento y su escaneo). Ya está acotada, y se
  mantiene:
  - el permiso de la acción lo pone la ruta **antes** de leer la cabecera: `seesClinical`
    (`ConsultationRoutes.kt:183`, `RestCertificateRoutes.kt:270`, `ConsentRoutes.kt:386` para el escaneo),
    `seesClinical` + `prescribes` (`PrescriptionRoutes.kt:237`), `recordsConsents` (`ConsentRoutes.kt:355`);
  - `syncedCreatedAt` (`Issuer.kt:23-29`) exige `author == owner` (solo registros propios), hora no futura
    (`ATTENDED_AT_CLOCK_SKEW`) y la fila guarda `received_at`; la línea `CREATE` de la bitácora lleva la hora real.
  - **Riesgo que queda:** un profesional puede antedatar **sus propios** registros a cualquier fecha pasada. Ni la
    regla de administrador lo cerraba (el administrador también puede). No se puede negar sin romper la copia
    legítima de registros antiguos del escritorio; se cierra **dejándolo a la vista**: `received_at` + la nota
    «sincronizada el…» de la historia PDF (A05, Pasos 7–9).
- **`X-Sync-Copy`** (alta de paciente sin representante legal, R-06). Vale para quien puede dar de alta al
  paciente: cualquier miembro, en su propia sucursal (la ruta fuerza `branchId = clinic.myBranchId` a quien no
  administra, `PatientRoutes.kt:460`); solo en `POST`, y solo exime del representante *obligatorio*: un
  documento de representante dado sigue validándose.
  - El servidor **no puede comprobar** que el paciente exista en otro nodo, y limitarlo al administrador corta la
    pasada del miembro que sube un menor anterior a R-06 (ver arriba).
  - **Tensión R-06 que queda (señalada):** cualquier miembro con token puede dar de alta a mano un menor sin
    representante mandando la cabecera. Lo atenúan: la línea `CREATE` con su e-mail (R-22), que la app nunca la
    manda fuera de la sync y que la primera edición en la app exige el representante
    (`lacksRepresentative`, C24, `PatientRoutes.kt:482-485`). Si no basta, hace falta una prueba de origen (que la
    copia traiga algo que el servidor pueda verificar), que hoy no existe.
- **Cabeceras de A02 y A10**, con la misma regla:
  - `X-Sync-Pull` (A02): no exime de nada, solo cambia cómo se anota la lectura; vale para quien ya pasó
    `seesClinical`. Esta tarea no la toca.
  - `X-Sync-Edited-By` / `X-Sync-Edited-At` (A10): valdrían para quien puede editar al paciente, con autor = quien
    llama y hora no futura ni anterior al historial, y lo clínico solo si `seesClinical` (el `PUT` ya lo conserva
    para quien no lo ve). **A10 dice hoy «solo el administrador, como propone F1 Tarea 6»** y su test
    `aMemberCannotDeclare` espera 403 «por la regla de F1 T6»: hay que actualizar A10 (ver «Fuera de esta fase»).
- No se firma nada: el techo es que quien puede crear un registro puede antedatar los suyos, y eso queda en
  `received_at`.

**Files:**
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/consultations/Issuer.kt` (solo el KDoc de `syncedCreatedAt`: la regla de arriba, R-11)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/patients/PatientRoutes.kt` (comentario y `ponytail:` de `:465-467`; sin cambio de lógica)
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/Patient.kt` (KDoc de `SYNC_COPY_HEADER`, `:175-181`: quién puede mandarla)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/SyncHeadersTest.kt` (crear)

**Interfaces:**
- Sin firmas nuevas: `internal fun ApplicationCall.syncedCreatedAt(author: String?): Long?` se queda como está.
- Contrato (lo que fija `SyncHeadersTest`): una cabecera de sync nunca da un permiso que la acción no tenga, y
  nunca quita uno que tenga.

- [ ] **Step 1: Escribir los tests (caracterizan el contrato)**

```kotlin
// SyncHeadersTest. Clinic "Norte" with branches Matriz and Sur; doctor = admin MEDICINA;
// nurse = WORKER ENFERMERIA in Matriz; desk = WORKER RECEPCION in Matriz. Patient 1700000001 in Matriz.
@Test fun memberSyncsItsOwnConsultationWithItsTime()   // nurse POST consultation, authorEmail = nurse, X-Sync-Created-At = now - 3 days
                                                       // → 201, createdAt = declared; access log CREATE line at the server's time
@Test fun nobodyDeclaresSomeoneElsesRecord()           // nurse, authorEmail = doctor + header → 400
@Test fun aFutureTimeIs400()                           // nurse, now + 1 h → 400
@Test fun receptionCannotUseTheHeaderToWriteClinical() // desk POST consultation with header → 403 (seesClinical gate first)
@Test fun memberCopiesAPreR06MinorIntoItsBranch()      // desk POST minor without representative + X-Sync-Copy: 1, branchId = Sur
                                                       // → 201 in Matriz (its own branch, whatever it sent)
@Test fun withoutTheHeaderAMinorNeedsItsRepresentative() // desk, same minor without header → 400 REPRESENTATIVE_REQUIRED
@Test fun aCopyStillChecksTheRepresentativeDocument()  // desk, X-Sync-Copy + representativeDocument "123" → 400 REPRESENTATIVE_DOCUMENT_INVALID
```

- [ ] **Step 2: Ejecutarlos**

Run: `./gradlew :server:test --tests "*SyncHeadersTest*"`
Expected: PASS. Son tests de caracterización: fijan lo que el código ya hace para que nadie lo «arregle» a solo
administrador. Si alguno falla, es un fallo real de la ruta: corrígelo en ella (no en el test) y anótalo en el
commit.

- [ ] **Step 3: Escribir el contrato en el código**

  - KDoc de `syncedCreatedAt`: «Honoured for whoever may create the record (the route checks that first): members
    sync their own records too. Only the caller's own records, never in the future; a back-dated one stays visible
    through received_at (R-11, R-22).»
  - `PatientRoutes.kt:465-467`: sustituye el `ponytail:` por «R-06 (C24): honoured for whoever may register the
    patient here, members included, since their sync copies too. ponytail: the server can't prove the patient exists
    elsewhere; the CREATE line keeps who sent it, and the app asks for the representative on the first edit.»
  - KDoc de `SYNC_COPY_HEADER`: «Any member that may register the patient may send it (F1 T6).»

- [ ] **Step 4: Ejecutar y ver que pasan**

Run: `./gradlew :server:test :app:desktopApp:test`
Expected: PASS (`SyncTest` sigue verde, incluidos `memberSyncsItsBranchPatientsIntoTheClinicItsAdministratorMapped`
y `minorsFromBeforeTheRepresentativeStillSync`).

- [ ] **Step 5: Commit**

```bash
git add server/src/main/kotlin/com/luminesway/infinityclinic/consultations/Issuer.kt server/src/main/kotlin/com/luminesway/infinityclinic/patients/PatientRoutes.kt core/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/Patient.kt server/src/test/kotlin/com/luminesway/infinityclinic/SyncHeadersTest.kt
git commit -m "Sync headers follow the permission of the action they come with; members keep syncing (F1, R-06, R-11)"
```

> **A11:** no la ejecutes a la vez que esta tarea (tocan las mismas rutas). Si A11 entra antes, añade los casos de
> `SyncHeadersTest` a su matriz de permisos en vez de un archivo aparte.

---

### Task 7: Estado de sync cifrado en escritorio

**Files:**
- Create: `app/shared/src/jvmMain/kotlin/com/luminesway/infinityclinic/EncryptedSyncStorage.kt`
- Modify: `app/shared/src/jvmMain/kotlin/com/luminesway/infinityclinic/Platform.jvm.kt:22-29` (usar la nueva clase)
- Modify: `app/desktopApp/src/main/kotlin/com/luminesway/infinityclinic/main.kt` (`desktopSyncKey = key` antes de `runApp()`, como `desktopBackups`)
- Test: `app/shared/src/jvmTest/kotlin/com/luminesway/infinityclinic/EncryptedSyncStorageTest.kt`

**Interfaces:**
- Produces:
  - `class EncryptedSyncStorage(private val dir: File, databaseKey: String) : SyncStorage`
  - `var desktopSyncKey: String?` en `Platform.jvm.kt`. `syncStorage` devuelve null mientras no esté puesta, así
    que no se escribe nada en claro.
  - Formato de archivo: `ICSYNC1:` + Base64(iv de 12 bytes ‖ texto cifrado AES-256-GCM).
  - Clave: `HMAC-SHA256(hex(databaseKey), "infinityclinic-sync-storage")`. Es distinta de la clave de la base, para
    no usar la misma clave en dos cifrados.

- [ ] **Step 1: Escribir los tests que fallan**

```kotlin
class EncryptedSyncStorageTest {
    private val key = "ab".repeat(32)
    private val dir = createTempDirectory().toFile()

    @Test fun roundTrip() { EncryptedSyncStorage(dir, key).write("sync-1.json", """{"a":1}"""); assertEquals("""{"a":1}""", EncryptedSyncStorage(dir, key).read("sync-1.json")) }
    @Test fun fileOnDiskIsNotPlain() { EncryptedSyncStorage(dir, key).write("s.json", "Torres"); val raw = File(dir, "s.json").readText(); assertTrue(raw.startsWith("ICSYNC1:")); assertFalse("Torres" in raw) }
    @Test fun plainLegacyFileIsReadThenRewrittenEncrypted() { File(dir, "s.json").writeText("""{"base":{}}"""); assertEquals("""{"base":{}}""", EncryptedSyncStorage(dir, key).read("s.json")); assertTrue(File(dir, "s.json").readText().startsWith("ICSYNC1:")) }
    @Test fun wrongKeyFailsLoudly() { EncryptedSyncStorage(dir, key).write("s.json", "x"); assertFailsWith<IllegalStateException> { EncryptedSyncStorage(dir, "cd".repeat(32)).read("s.json") } }
    @Test fun missingFileIsNull() = assertNull(EncryptedSyncStorage(dir, key).read("nope.json"))
}
```

- [ ] **Step 2: Ejecutar y ver que fallan**

Run: `./gradlew :app:shared:jvmTest --tests "*EncryptedSyncStorageTest*"`
Expected: FAIL (la clase no existe).

- [ ] **Step 3: Implementar con `javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")`**

  - Escribe con el mismo patrón `tmp` + `Files.move` que ya existe, para que un corte no deje un archivo a medias.
  - Un archivo sin el prefijo se considera heredado: se devuelve su texto y se reescribe cifrado.
  - Si falla el descifrado, `IllegalStateException`. Nunca se devuelve null en ese caso: borraría el estado de sync.

- [ ] **Step 4: Ejecutar y ver que pasan**

Run: `./gradlew :app:shared:jvmTest :app:desktopApp:test`
Expected: PASS (`SyncOfflineTest` y `SyncTest` incluidos).

- [ ] **Step 5: Commit**

```bash
git add app/shared/src/jvmMain/kotlin/com/luminesway/infinityclinic/EncryptedSyncStorage.kt app/shared/src/jvmMain/kotlin/com/luminesway/infinityclinic/Platform.jvm.kt app/desktopApp/src/main/kotlin/com/luminesway/infinityclinic/main.kt app/shared/src/jvmTest/kotlin/com/luminesway/infinityclinic/EncryptedSyncStorageTest.kt
git commit -m "Desktop sync state is encrypted with a key derived from the database key; plain files are migrated (F1, R-23)"
```

---

### Task 8: El escritorio solo usa su propio servidor local

**Problema:** `main.kt:36` sigue adelante aunque el puerto 9090 esté ocupado («the app uses it»). Cualquier proceso
local en ese puerto recibiría la contraseña y los pacientes.

**Solución:**
1. Al arrancar el servidor local, se genera un secreto aleatorio y se escribe en `localDataDir/server.identity`. El
   archivo queda dentro del perfil del usuario.
2. El servidor responde `GET /local/identity` con ese secreto. La ruta solo se monta en el servidor local.
3. Si el puerto está ocupado, la ventana nueva lee el archivo y llama a la ruta. Si coinciden, es otra ventana de
   la app y se usa. Si no, se muestra un diálogo de error y se sale.

**Files:**
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt` (`startLocalServer(..., identity: String? = null)`, ruta montada solo con `identity`)
- Create: `app/desktopApp/src/main/kotlin/com/luminesway/infinityclinic/LocalServerIdentity.kt`
- Modify: `app/desktopApp/src/main/kotlin/com/luminesway/infinityclinic/main.kt`
- Modify: `values/strings.xml`, `values-en/strings.xml` (`local_port_taken_title`, `local_port_taken_body`)
- Test: `app/desktopApp/src/test/kotlin/com/luminesway/infinityclinic/LocalServerIdentityTest.kt`, `server/src/test/kotlin/com/luminesway/infinityclinic/ApplicationTest.kt`

**Interfaces:**
- Produces:
  - `fun startLocalServer(dbPath: String, port: Int = SERVER_PORT, key: String? = null, identity: String? = null): Boolean`
  - `const val LOCAL_IDENTITY_PATH = "/local/identity"` (en `core/.../Server.kt`)
  - `fun newLocalIdentity(dir: File): String`: genera 32 bytes aleatorios en Base64url y los escribe en
    `server.identity`.
  - `fun isOwnLocalServer(dir: File, port: Int, fetch: (String) -> String?): Boolean`. `fetch` es inyectable para el
    test. La implementación real usa `java.net.http.HttpClient` con un tiempo de espera de 2 s.

- [ ] **Step 1: Escribir los tests que fallan**

```kotlin
// desktopApp
@Test fun matchingIdentityIsOurs() { val dir = tmp(); val id = newLocalIdentity(dir); assertTrue(isOwnLocalServer(dir, 9090) { id }) }
@Test fun foreignServerIsRefused() { val dir = tmp(); newLocalIdentity(dir); assertFalse(isOwnLocalServer(dir, 9090) { "other" }) }
@Test fun silentPortIsRefused() { val dir = tmp(); newLocalIdentity(dir); assertFalse(isOwnLocalServer(dir, 9090) { null }) }
@Test fun noIdentityFileIsRefused() = assertFalse(isOwnLocalServer(tmp(), 9090) { "x" })

// server ApplicationTest
@Test fun centralServerHasNoLocalIdentityRoute() = testApplication { application { module(testDatabase()) }; assertEquals(HttpStatusCode.NotFound, client.get(LOCAL_IDENTITY_PATH).status) }
```

- [ ] **Step 2: Ejecutar y ver que fallan**

Run: `./gradlew :app:desktopApp:test --tests "*LocalServerIdentityTest*" :server:test --tests "*ApplicationTest*"`
Expected: FAIL (no existen).

- [ ] **Step 3: Implementar**

En `main.kt`: `val identity = newLocalIdentity(localDataDir)` **solo** si el puerto está libre. Si
`startLocalServer(...)` devuelve false y `!isOwnLocalServer(localDataDir, SERVER_PORT, ::httpGet)`, muestra el
diálogo con `JOptionPane`, como `keyErrorMessage`, y llama a `exitProcess(1)`.

Textos del diálogo:
- Título (es): «El puerto 9090 está ocupado»
- Cuerpo (es): «Otro programa usa el puerto que necesita Infinity Clinic. Ciérralo y abre la app de nuevo.»
- En: «Port 9090 is in use» / «Another program is using the port Infinity Clinic needs. Close it and open the app again.»

- [ ] **Step 4: Ejecutar y ver que pasan**

Run: `./gradlew :app:desktopApp:test :server:test`
Expected: PASS.

- [ ] **Step 5: Verificación manual con un `APPDATA` de prueba (nunca el real)**

```powershell
$env:APPDATA="$env:TEMP\ic-f1"; python -m http.server 9090   # en otra terminal
$env:APPDATA="$env:TEMP\ic-f1"; ./gradlew :app:desktopApp:run
```

Expected: aparece el diálogo «El puerto 9090 está ocupado» y la app se cierra. Sin el `http.server`, la app abre
con normalidad, y una segunda ventana también.

- [ ] **Step 6: Verificación global y commit**

```bash
git add server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt core/src/commonMain/kotlin/com/luminesway/infinityclinic/Server.kt app/desktopApp/src/main/kotlin/com/luminesway/infinityclinic/LocalServerIdentity.kt app/desktopApp/src/main/kotlin/com/luminesway/infinityclinic/main.kt app/shared/src/commonMain/composeResources/values/strings.xml app/shared/src/commonMain/composeResources/values-en/strings.xml app/desktopApp/src/test/kotlin/com/luminesway/infinityclinic/LocalServerIdentityTest.kt server/src/test/kotlin/com/luminesway/infinityclinic/ApplicationTest.kt
git commit -m "Desktop refuses a foreign server on its local port instead of sending it credentials (F1, R-23)"
```

---

## Fuera de esta fase (anotado)

- `AuthApi.send` captura `Exception` y no `Throwable`, así que en Wasm/JS un fetch fallido puede tumbar la app web
  (el mismo fallo que `apiCall` ya corrige). Es pequeño y cae en F12.
- Las IP reales detrás del proxy (`XForwardedHeaders`) llegan en F2, Task 3. Hasta entonces, el bloqueo de Task 4
  usa la IP del proxy.
- **Documentos que dependen de la regla vieja de Task 6 («solo el administrador») y hay que actualizar fuera de este
  plan** (revisión A, 2026-12-09):
  - A10: «solo el administrador, como propone F1 Tarea 6» y el test `aMemberCannotDeclare` (403 «por la regla de
    F1 T6»). Con la regla nueva, las cabeceras `X-Sync-Edited-*` valen para quien puede editar al paciente, con autor
    = quien llama; A10 decide si mantiene su propia restricción a administrador o la alinea.
  - A01, «Dependencias»: «F1 Tarea 6 añade `SyncHeaderForbidden` al mismo `StatusPages`»: ya no existe.
  - A05, tabla (fila #18): «Sí: solo el administrador puede mandarlas». Ahora: siguen el permiso de la acción; el
    extra de A05 (nota «sincronizada el…» en la historia PDF) pasa a ser la medida que cierra el antedatado.
- **Riesgo previo, sin verificar, no lo introduce esta fase:** en la sync de un miembro, un paciente que sale de su
  sucursal en local deja de estar en `mine`, y el bucle de borrados (`SyncEngine.kt:361-368`) lo borra en el central
  si allí sigue en su sucursal. Con `full=1` acotado a la sucursal pasa en menos casos que hoy, pero sigue pasando.
- **Terminación (R-33):** `ExportService.lastChange` cuenta cualquier línea; la `LIST` de Task 5 (una por apertura
  de la lista) también deja «vieja» una exportación, como ya señala A02 para la `SYNC_PULL`.
