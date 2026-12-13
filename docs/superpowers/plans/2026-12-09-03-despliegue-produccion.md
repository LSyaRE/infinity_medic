# F2 · Despliegue y producción: plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

> **Alojamiento híbrido (2026-12-09, usuario):** según la clínica, el central corre en AWS (RDS PostgreSQL, KMS, PITR)
> o en un servidor propio de la clínica alcanzable por VPN o túnel. T3 (Docker + Caddy) es el despliegue del servidor
> propio y debe funcionar también detrás de un túnel (TLS terminado en el túnel o en Caddy; `trustProxy` acorde);
> T5/T7 documentan los dos caminos de respaldo (PITR de RDS / `pg_dump` + WAL con copia fuera del equipo, 35 días).
> Logs operativos: 30 días.

> **Revisado 2026-12-09 (revisión A):** el servidor central usa **PostgreSQL** (HikariCP, pool de 5, Flyway por
> dialecto, una instancia, 1–5 clínicas) y SQLite se queda en el escritorio ([A07](../../tareas/A07-base-central-postgres.md),
> decisión del usuario). Las tareas de base, migraciones y respaldos del central pasan a A07; el resto se ajusta a
> A05, A06, A09 (bloque A = C35), A12 y F6. **Orden:** F0 → F1 → A07 (Bloques A–C, luego D–F) → F2 T2, T3, T6, T7 → F6.
>
> | Tarea | Estado | Fuente |
> |---|---|---|
> | T1 Base central cifrada | **Sustituida** por A07 Bloque C | A07 |
> | T2 CORS | **Modificada** (líneas, `X-Client-Version`, el entorno se lee en `main`) | A05, A06 |
> | T3 Docker + Caddy | **Modificada** (Postgres en compose, `/health/ready`, `/metrics` cerrado) | A07, A12 |
> | T4 Migraciones | **Sustituida** por A07 Bloques A y B | A07 |
> | T5 Respaldos centrales | **Sustituida** por A07 Bloque F; **queda** la adopción de una restauración (época, bitácora, borrados) y el volcado diario | A07, A09, R-22/R-32/R-33 |
> | T6 URL y release | **Modificada** (versión desde `clinic.version`, sin `getOrElse`) | A06 |
> | T7 Runbook y CI | **Modificada** (Postgres en CI y runbook, criterios extra de A05) | A07, A05, A12, A01 |

**Goal:** que el servidor central pueda correr en una máquina real sobre PostgreSQL, con TLS, CORS restringido,
respaldos probados fuera del equipo y migraciones versionadas (A07), y que las apps publicadas apunten a él.

**Architecture:**
- **Ktor** queda detrás de **Caddy** (D3), que termina TLS, pone las cabeceras de seguridad y es lo único que se
  expone a internet. Ktor escucha en `127.0.0.1`, o en la red interna de Docker.
- **Base del central:** PostgreSQL (servicio gestionado o contenedor `postgres:17`), abierta con `connectPostgres`
  de A07. El escritorio sigue con su SQLite cifrado y `LocalBackups`.
- **Configuración**: solo variables de entorno, leídas por funciones puras con test y **solo en `main()`**: un
  `ConfigError` corta el arranque con `exitProcess(2)`. `module(...)` recibe valores, así los tests y el servidor
  local del escritorio no dependen del entorno.
- **Respaldos y migraciones del central:** A07 (Flyway, PITR o `pg_dump`, prueba de restauración semanal).

**Tech Stack:** Ktor 3.6.2 (cors, forwarded-header), Exposed 1.6.1, PostgreSQL 17 + HikariCP + Flyway (A07), SQLite
multiple-ciphers (escritorio), Docker (eclipse-temurin 21 JRE), Caddy 2, Gradle (Kotlin DSL), GitHub Actions.

**Spec:** [00-indice](2026-12-09-00-indice.md) (fila F2, decisión D3), análisis del 2026-12-09 (§1 filas 2–4 y 10,
§4 «Distribución, operación y calidad»), tarea local C07, tareas A05, A06, A07, A09, A12 y
`docs/legal/requisitos-producto.md` (R-22, R-23, R-32, R-33).

## Global Constraints

- Todas las de [00-indice § Global Constraints](2026-12-09-00-indice.md#global-constraints-valen-en-todas-las-fases).
- Requiere F1 terminada (sesiones en tabla, `installObservability()`, `LoginThrottle`) y A07 Bloques A–C
  (`connectPostgres`, `centralDb`, `ConfigError`). T5 y T7 usan además A07 Bloque F, y T5 el bloque A de A09.
- **D3:** TLS en Caddy. Ktor nunca sirve TLS ni escucha en una interfaz pública fuera de Docker.
- Variables de entorno, con estos nombres exactos.

**Servidor central** (`deploy/.env`):

| Variable | Uso | Valor por defecto | Lo define |
|---|---|---|---|
| `HOST` | Interfaz de escucha | `127.0.0.1` (`0.0.0.0` en la imagen Docker) | T3 |
| `PORT` | Puerto | `9090` (ya existe) | — |
| `CLINIC_DB_URL` | `jdbc:postgresql://…`; fuera de `localhost`/`127.0.0.1`/`postgres` exige `sslmode=require\|verify-ca\|verify-full` | Obligatoria fuera de modo desarrollo | A07 Paso 14 |
| `CLINIC_DB_USER`, `CLINIC_DB_PASSWORD` | Credenciales de Postgres | — | A07 Paso 14 |
| `CLINIC_DB_POOL` | Conexiones del pool, `1..50` | `5` | A07 Paso 14 |
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | Solo con el contenedor `postgres` del compose; iguales a las de arriba | — | T3 |
| `CLINIC_WEB_ORIGINS` | Orígenes web permitidos, separados por comas, `https://…` | Obligatoria fuera de modo desarrollo | T2 |
| `TRUST_PROXY` | Usar `X-Forwarded-*` | `false` (`true` en la imagen Docker) | T3 |
| `OPERATOR_TOKEN` | Token del operador | Ya existe | — |
| `METRICS_TOKEN` | Bearer de `/metrics`; sin él no hay métricas | Sin métricas | A12 Paso 6 |
| `ACCESS_LOG_KEY` | Clave HMAC de la bitácora, 64 hex | Aviso en el log (F6 Task 2) | F6 |
| `ACCESS_LOG_ANCHOR_DIR` | Carpeta del ancla de la bitácora, en otro volumen | Sin ancla | F6 |
| `CLINIC_DOMAIN` | Dominio que sirve Caddy | — | T3 |
| `BACKUP_COPY_HOST_DIR` | Copia de los volcados fuera del equipo (solo Postgres autogestionado) | Sin copia, con aviso | T5 |

**Escritorio** (sin cambios en esta fase): `CLINIC_DB` (ruta del SQLite local, ya existe) y la clave local que ya
usa `connectDatabase(path, key)` (R-23). `LocalBackups` hace sus respaldos y restauraciones. `CLINIC_DB_KEY` y
`CLINIC_BACKUP_*` **no existen** en el central.

**CI y desarrollo:** `CLINIC_TEST_PG_URL` (A07 Paso 4): con ella, `:server:test` corre contra Postgres; sin ella,
contra SQLite y los tests `requirePostgres()` se saltan (JUnit 4 + `Assume`).

- El modo desarrollo (`-Dio.ktor.development=true`, `gradlew :server:run`) mantiene `anyHost()` y, sin
  `CLINIC_DB_URL`, el SQLite de `connectDatabase()` (A07 Paso 14), para que el flujo de hoy no se rompa.
- `OPERATOR_TOKEN_HEADER` (`X-Operator-Token`) **no** se añade a CORS: solo lo usa el operador desde `curl`, nunca
  el navegador (lo confirma `grep` en `app/`). `X-Client-Version` (A06) **sí**.

## Review Focus

1. **El navegador de un sitio ajeno llama a la API con el token de un usuario.** El preflight se rechaza. →
   test `foreignOriginGetsNoCorsHeaders` (Task 2).
2. **Alguien despliega sin `CLINIC_WEB_ORIGINS`.** El servidor no arranca (`ConfigError` → `exitProcess(2)`), pero
   los tests y el servidor local del escritorio, que no leen el entorno, siguen funcionando. → tests
   `productionNeedsOrigins` y la suite completa (Task 2).
3. **`/metrics` o la base quedan a la vista de internet.** Caddy responde 404 a `/metrics` y Postgres no publica
   puertos. → comprobación con `curl` de Task 3, Step 4.
4. **Se restaura un respaldo del central anterior a un borrado de contacto o a una terminación.** El contacto y la
   clínica no vuelven, la bitácora no retrocede, queda la línea `RESTORE` y la época cambia (la sync de los
   escritorios no borra en el central lo que la restauración quitó). → `CentralRestoreTest` (Task 5).
5. **La compilación release de Android con R8 rompe kotlinx.serialization** (minify activado por primera vez). La
   app debe poder iniciar sesión. → verificación `assembleRelease` + login manual en el emulador (Task 6, Step 4).

La base sin URL, la migración que falla a mitad y la base cifrada son ahora Review Focus de A07.

---

### Task 1: Base central cifrada con `CLINIC_DB_KEY` — **Sustituida por A07 Bloque C**

Sustituida por A07 (central en PostgreSQL, 2026-12-09). El central ya no abre SQLite: `CLINIC_DB_KEY` y
`centralDatabaseKey` no se crean. En su lugar, A07 **Pasos 13–14** (`centralDb`, `ConfigError`, `main()` con
`exitProcess(2)` y el KDoc de `connectDatabase`).
- El cifrado en reposo del central lo da el servicio gestionado o el volumen cifrado del host (R-23). Quién guarda
  esa clave se documenta en el runbook (Task 7, Step 1, sección 2).
- El escritorio no cambia: su SQLite ya va cifrado (`connectDatabase(path, key)`, `EncryptedDatabaseTest`).
- No queda ningún paso propio de esta tarea.

---

### Task 2: CORS desde `CLINIC_WEB_ORIGINS` (C07)

**Files:**
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/ServerConfig.kt` (lo crea A07 Paso 14)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt:76-84` (bloque `install(CORS)`; quitar el `ponytail:` de «any origin allowed») y `main()`
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/ApplicationTest.kt`, `ServerConfigTest.kt`

**Interfaces:**
- Produces:
  - `fun webOrigins(env: Map<String, String>, development: Boolean): List<String>?`: en desarrollo devuelve `null`
    (= `anyHost()`). Fuera de desarrollo separa por comas, recorta y lanza `ConfigError` si la lista está vacía o
    si algún origen no empieza por `https://`.
  - `fun Application.module(db: Database = …, operatorToken: String? = …, origins: List<String>? = null, …)`:
    `null` → `anyHost()` (tests, servidor local del escritorio y desarrollo); una lista →
    `allowHost(origin.removePrefix("https://"), schemes = listOf("https"))` por cada origen. Conserva los demás
    parámetros que añadan F1, A12 (`metricsToken`) y F6 (`accessLogKey`, `anchorDir`).
  - `main()` llama a `webOrigins(System.getenv(), development)` junto a `centralDb(...)`, dentro del mismo
    `try { … } catch (e: ConfigError)` de A07 Paso 14, y pasa `origins` a `module`.
  - **No** se lee el entorno en el valor por defecto de `module`: los ~50 `module(testDatabase())` de los tests y
    `startLocalServer` correrían sin `developmentMode` y lanzarían `ConfigError`.
  - El bloque conserva `allowMethod(Put/Delete)`, `allowHeader(ContentType)`, `allowHeader(Authorization)` y, si A06
    Paso 6 ya está integrado, `allowHeader(CLIENT_VERSION_HEADER)`. Sin esa línea el navegador bloquea toda la app web.
- Consumes: `ConfigError` (A07 Paso 14; créala aquí si A07 no está), `CLIENT_VERSION_HEADER` (A06).

- [ ] **Step 1: Escribir los tests que fallan**

```kotlin
// ServerConfigTest
@Test fun originsAreSplitAndTrimmed() = assertEquals(listOf("https://app.clinica.ec", "https://www.clinica.ec"),
    webOrigins(mapOf("CLINIC_WEB_ORIGINS" to " https://app.clinica.ec ,https://www.clinica.ec"), false))
@Test fun plainHttpOriginIsRefused() { assertFailsWith<ConfigError> { webOrigins(mapOf("CLINIC_WEB_ORIGINS" to "http://app.clinica.ec"), false) } }
@Test fun productionNeedsOrigins() { assertContains(assertFailsWith<ConfigError> { webOrigins(emptyMap(), false) }.message!!, "CLINIC_WEB_ORIGINS") }
@Test fun developmentAllowsAnyOrigin() = assertNull(webOrigins(emptyMap(), development = true))

// ApplicationTest
@Test fun foreignOriginGetsNoCorsHeaders() = testApplication {
    application { module(testDatabase(), origins = listOf("https://app.clinica.ec")) }
    val r = client.options("/clinics/1/patients/x") {
        header(HttpHeaders.Origin, "https://evil.example"); header(HttpHeaders.AccessControlRequestMethod, "PUT")
    }
    assertNull(r.headers[HttpHeaders.AccessControlAllowOrigin])
}
@Test fun allowedOriginMayEditAndDelete() // as theWebAppMayEditAndDelete, with origins = listOf("https://app.clinica.ec") and that Origin → 200, PUT/DELETE allowed,
                                          // and (with A06) AccessControlAllowHeaders contains CLIENT_VERSION_HEADER
```

`theWebAppMayEditAndDelete` y la prueba de preflight de A06 (`healthRootAdminAndPreflightNeedNoVersion`) siguen
igual: llaman a `module(testDatabase())`, que con `origins = null` mantiene `anyHost()`.

- [ ] **Step 2: Ejecutar y ver que fallan**

Run: `./gradlew :server:test --tests "*ServerConfigTest*" --tests "*ApplicationTest*"`
Expected: FAIL (`webOrigins` no existe; `module` no tiene `origins`).

- [ ] **Step 3: Implementar `webOrigins`, el bloque `install(CORS)` condicional y la lectura en `main()`**

- [ ] **Step 4: Ejecutar y ver que pasan**

Run: `./gradlew :server:test`
Expected: PASS.

- [ ] **Step 5: Commit** (cierra C07: márcala ✅ en `docs/tareas/README.md`, que es local y no se versiona; en A05 marca la fila #9)

```bash
git add server/src/main/kotlin/com/luminesway/infinityclinic/ServerConfig.kt server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt server/src/test/kotlin/com/luminesway/infinityclinic/ServerConfigTest.kt server/src/test/kotlin/com/luminesway/infinityclinic/ApplicationTest.kt
git commit -m "CORS allows only CLINIC_WEB_ORIGINS outside development (F2, C07, R-23)"
```

---

### Task 3: Escucha en `HOST`, proxy de confianza y empaquetado (Docker + Caddy + Postgres, D3)

> Modificada por A07 y A12: servicio `postgres:17` en el compose, healthchecks con `/health/ready` y `/metrics`
> cerrado en Caddy.

**Files:**
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/ServerConfig.kt`, `Application.kt` (`main` y `module`)
- Modify: `gradle/libs.versions.toml`, `server/build.gradle.kts` (`io.ktor:ktor-server-forwarded-header`, `version.ref = "ktor"`)
- Create: `server/Dockerfile`, `deploy/docker-compose.yml`, `deploy/Caddyfile`, `deploy/.env.example`
- Modify: `.gitignore` (añadir `deploy/.env`)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/ServerConfigTest.kt`, `ApplicationTest.kt`

**Interfaces:**
- Produces:
  - `fun serverHost(env: String?): String`: devuelve `env` recortado, o `"127.0.0.1"`.
  - `fun trustProxy(env: String?): Boolean`: `env == "true"`.
  - `module(..., trustProxy: Boolean = false)` instala `XForwardedHeaders` solo si `trustProxy`. `main()` pasa
    `trustProxy(System.getenv("TRUST_PROXY"))` y `host = serverHost(System.getenv("HOST"))` (sustituye el
    `"0.0.0.0"` de A07 Paso 14). `startLocalServer` no cambia: el escritorio nunca confía en un proxy.
- Consumes: `LoginThrottle` de F1 usa `call.request.origin.remoteHost`, que con el plugin pasa a ser la IP real.
  `/health/ready` de A12 Paso 3 (si A12 no está, los healthchecks usan `/health`). `centralDb` de A07, que deja ir
  sin TLS al host `postgres`.

- [ ] **Step 1: Escribir los tests que fallan**

```kotlin
@Test fun hostDefaultsToLoopback() { assertEquals("127.0.0.1", serverHost(null)); assertEquals("0.0.0.0", serverHost(" 0.0.0.0 ")) }
@Test fun forwardedForIsIgnoredUnlessProxyIsTrusted() = testApplication {
    application { module(testDatabase(), trustProxy = false); routing { get("/ip") { call.respondText(call.request.origin.remoteHost) } } }
    assertNotEquals("9.9.9.9", client.get("/ip") { header("X-Forwarded-For", "9.9.9.9") }.bodyAsText())
}
@Test fun forwardedForIsUsedBehindTrustedProxy() // same with trustProxy = true → "9.9.9.9"
```

- [ ] **Step 2: Ejecutar y ver que fallan**

Run: `./gradlew :server:test --tests "*ServerConfigTest*" --tests "*ApplicationTest*"`
Expected: FAIL.

- [ ] **Step 3: Implementar las funciones y escribir los archivos de despliegue**

  - **`server/Dockerfile`** (multi-stage):
    1. `gradle:jdk21` ejecuta `./gradlew :server:buildFatJar` (lo da el plugin `io.ktor.plugin`).
    2. `eclipse-temurin:21-jre` con el usuario `clinic` (uid 10001, sin root), `ENV HOST=0.0.0.0 TRUST_PROXY=true`,
       `EXPOSE 9090` y `HEALTHCHECK CMD curl -fsS http://127.0.0.1:9090/health/ready || exit 1`. Sin `VOLUME`: el
       central no guarda archivos (la base está en Postgres). Sin verificar que la imagen traiga `curl`; si no, se
       instala con `apt-get` en esa etapa.
  - **`deploy/docker-compose.yml`**, todo en la red `internal` salvo Caddy:
    - Servicio `postgres` (`postgres:17`): volumen `pg_data:/var/lib/postgresql/data`, `POSTGRES_DB`,
      `POSTGRES_USER` y `POSTGRES_PASSWORD` desde `.env`, `healthcheck` con `pg_isready -U $${POSTGRES_USER}` y
      **sin `ports:`**. Comentario arriba: «Con un servicio gestionado, borra este servicio y pon su URL en
      `CLINIC_DB_URL` con `sslmode=verify-full` (A07)».
    - Servicio `server`: sin `ports:`. `env_file: .env`, `CLINIC_DB_URL=jdbc:postgresql://postgres:5432/${POSTGRES_DB}`,
      `depends_on: { postgres: { condition: service_healthy } }`. `healthcheck` con el mismo `curl` a
      `/health/ready`. F6 añade aquí el volumen de `ACCESS_LOG_ANCHOR_DIR`.
    - Servicio `caddy` (`caddy:2`): `ports: ["443:443", "80:80"]`, volúmenes `caddy_data` y `./Caddyfile`, redes
      `internal` y la de por defecto, `depends_on: { server: { condition: service_healthy } }`.
  - **`deploy/Caddyfile`**:
    ```
    {$CLINIC_DOMAIN} {
        header {
            Strict-Transport-Security "max-age=31536000; includeSubDomains"
            X-Content-Type-Options nosniff
            Referrer-Policy no-referrer
            X-Frame-Options DENY
            -Server
        }
        # A12: metrics are read from the internal network only, never through the proxy.
        handle /metrics* {
            respond 404
        }
        handle {
            reverse_proxy server:9090
        }
    }
    ```
  - **`deploy/.env.example`**: cada variable de la tabla «Servidor central» de Global Constraints, con marcadores
    (nunca valores reales) y un comentario por línea. Las de F6 van comentadas hasta que F6 esté integrada.

- [ ] **Step 4: Ejecutar los tests y probar el despliegue en local**

Run: `./gradlew :server:test`
Expected: PASS.

Run (con Docker instalado):

```bash
cp deploy/.env.example deploy/.env   # POSTGRES_PASSWORD=CLINIC_DB_PASSWORD=$(openssl rand -base64 32), METRICS_TOKEN=$(openssl rand -hex 32), CLINIC_DOMAIN=localhost, CLINIC_WEB_ORIGINS=https://localhost
docker compose -f deploy/docker-compose.yml up -d --build
docker compose -f deploy/docker-compose.yml ps        # postgres, server y caddy "healthy"
curl -k https://localhost/health
curl -k -o /dev/null -w "%{http_code}\n" https://localhost/metrics
docker compose -f deploy/docker-compose.yml exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "SELECT version, success FROM flyway_schema_history"'
```

Expected:
- `/health` devuelve `{"service":"…"}`, y `curl -kI https://localhost/health` muestra `strict-transport-security`;
- `/metrics` → `404`;
- `flyway_schema_history` muestra `1` (y las siguientes) con `success = t`;
- `docker compose port postgres 5432` no devuelve nada (no se publica).

- [ ] **Step 5: Commit**

```bash
git add server/src/main/kotlin/com/luminesway/infinityclinic/ServerConfig.kt server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt gradle/libs.versions.toml server/build.gradle.kts server/Dockerfile deploy/docker-compose.yml deploy/Caddyfile deploy/.env.example .gitignore server/src/test/kotlin/com/luminesway/infinityclinic/
git commit -m "Server runs behind Caddy with TLS and HSTS next to PostgreSQL; binds HOST, trusts X-Forwarded-For only behind the proxy (F2, D3, A07, R-23)"
```

---

### Task 4: Migraciones versionadas con respaldo previo — **Sustituida por A07 Bloques A y B**

Sustituida por A07 (central en PostgreSQL, 2026-12-09). `Migration`, `MIGRATIONS` y `SchemaVersion` no se crean: el
esquema lo lleva Flyway en `db/migration/postgres/` y `db/migration/sqlite/`. Ejecuta A07 **Pasos 2–12**; sus tests
(`MigrationsTest`, `SchemaTest`) son los de esta tarea reescritos sobre Flyway.
- `beforeMigrating` se conserva en el escritorio (A07 Paso 12, respaldo verificado de `LocalBackups`). En el central,
  la copia previa a una actualización es el PITR o un volcado manual (runbook, Task 7, sección 3).
- Lo que queda de esta tarea: la convención nueva. Añade a `CLAUDE.md`, o pídeselo al usuario si prefiere no
  tocarlo: «Columnas o tablas nuevas: una migración `V<n>__*.sql` en `db/migration/sqlite/` y en
  `db/migration/postgres/`, más la tabla de Exposed; no otro `addMissing` (A07)».

---

### Task 5: Respaldos del central y restauración — **Sustituida por A07 Bloque F**; queda la adopción de la copia restaurada

Sustituida por A07 (central en PostgreSQL, 2026-12-09). `LocalBackups` sigue **solo en el escritorio**:
`copyLatestTo`, `backupDir` y `CLINIC_BACKUP_*` no se crean. Ejecuta A07 **Paso 17** (`ops_checks`,
`verify-restore`, `deploy/restore-test.sh` semanal, PITR o `pg_dump`).

A07 no cubre dos cosas que la tarea original sí hacía, y siguen haciendo falta:
- **El volcado diario** autogestionado que `restore-test.sh` restaura (A07 solo lo nombra).
- **Adoptar la copia restaurada.** Un `pg_restore` o un PITR vuelve atrás la base entera. Sin este paso:
  - reaparecen los contactos borrados (R-32) y las clínicas terminadas (R-33) después de la copia;
  - la bitácora pierde líneas y no queda la línea `RESTORE` (R-22, C27);
  - los escritorios conservan la época vieja, así que su sync borra en el central lo que la restauración quitó
    (A09 bloque A, C35: «debe llamar a `renewEpoch`»).

  En el escritorio, `LocalBackups.restorePending` ya hace todo esto (`LocalBackups.kt:99-127`). Aquí se reutilizan
  las mismas funciones.

**Files:**
- Create: `server/src/main/kotlin/com/luminesway/infinityclinic/CentralRestore.kt`
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt` (`main(args)`: orden `adopt-restore`)
- Create: `deploy/backup.sh`
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/CentralRestoreTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  /**
   * Makes a restored copy of the central database fit to replace the live one (F2, R-22, R-32, R-33, A09), like
   * LocalBackups does on the desktop: erasure requests and clinic terminations of [current] are applied again, the
   * access-log lines the copy lacks are carried over with one RESTORE line by [by], and the copy gets a new epoch so
   * desktops drop their merge base. [current] null (the live database is lost): only the epoch and the RESTORE line.
   */
  internal fun adoptRestore(restored: Database, current: Database?, by: String)
  ```
  - Con `current`: lee `ErasureRequests` y `AccessLogTable` de `current`; `reapplyErasures(restored, …)`
    (`PatientRoutes.kt:68`); `terminatedSince(log).forEach(::eraseClinic)` dentro de `transaction(restored)`;
    `carryOverAccessLog(restored, log, by, brokenCopy = <nombre de la base sustituida>.takeUnless { verifyAccessLog(current) })`;
    y al final `renewEpoch(restored)` (A09 Paso A1).
  - `main(args)`: `adopt-restore <jdbcUrlRestaurada> <quién> [--without-current]`.
    - Abre la copia con `connectPostgres(PGSimpleDataSource(url))`, **migrando**: las funciones de arriba usan las
      tablas de Exposed de hoy.
    - Abre la base viva desde el entorno (`centralDb`).
    - Si la viva no responde, sale con 1 y explica que `--without-current` pierde R-32/R-33 desde la copia. Con
      la opción, pasa `current = null`.
    - No cambia `CLINIC_DB_URL`: eso lo hace el operador (runbook).
  - `deploy/backup.sh` (solo Postgres autogestionado; `cron` diario del host):
    - `docker compose exec -T postgres pg_dump -Fc` a `/var/backups/clinic/clinic-<fecha>.dump`, a través de un `.tmp`;
    - copia a `$BACKUP_COPY_HOST_DIR`, o aviso en stderr si falta;
    - borra los volcados más viejos que la retención (R-33, por defecto 35 días: ver dudas).
    - Volcados y copia van en discos cifrados (R-23). El script no cifra: lo comprueba el runbook.
- Consumes: `renewEpoch` (A09 bloque A, que debe ir antes: es C35), `connectPostgres` y `centralDb` (A07), y
  `reapplyErasures`, `terminatedSince`, `carryOverAccessLog`, `eraseClinic` y `verifyAccessLog` (ya existen). Usa
  las firmas reales cuando se ejecute: A03 y F6 pueden cambiar las de la bitácora.

- [ ] **Step 1: Escribir los tests que fallan** (mismo montaje que `LocalBackupsTest:62-136`, con dos `testDatabase()`: la «copia» y la «viva»)

```kotlin
class CentralRestoreTest {
    @Test fun adoptedRestoreGetsANewEpochAndARestoreLine() {
        val restored = testDatabase(); val current = testDatabase() // same clinic and patient in both
        val before = databaseEpoch(restored)
        adoptRestore(restored, current, "operador@empresa")
        assertNotEquals(before, databaseEpoch(restored))
        assertTrue(transaction(restored) { AccessLogTable.selectAll().any { it[AccessLogTable.action] == AccessAction.RESTORE && it[AccessLogTable.email] == "operador@empresa" } })
        assertTrue(verifyAccessLog(restored))
    }
    @Test fun aContactErasedAfterTheBackupStaysErased() // R-32: erasure request only in current → restored patient has no contact
    @Test fun aClinicTerminatedAfterTheBackupStaysErased() // R-33, C28: terminated only in current → gone from restored, its DELETE line kept
    @Test fun logLinesWrittenAfterTheBackupAreCarriedOver() // R-22: a READ only in current → present in restored
    @Test fun withoutTheLiveDatabaseOnlyEpochAndRestoreLine() // current = null
}
```

Ajusta los nombres de columna a los reales de `AccessLogTable`.

- [ ] **Step 2: Ejecutar y ver que fallan**

Run: `./gradlew :server:test --tests "*CentralRestoreTest*"`
Expected: FAIL (`adoptRestore` no existe).

- [ ] **Step 3: Implementar `adoptRestore`, la orden `adopt-restore` y `deploy/backup.sh`**

- [ ] **Step 4: Ejecutar y ver que pasan; ensayar una restauración en Docker**

Run: `./gradlew :server:test --tests "*CentralRestoreTest*"` y `CLINIC_TEST_PG_URL=… ./gradlew :server:test --tests "*CentralRestoreTest*"`
Expected: PASS en los dos. `bash -n deploy/backup.sh` → sin errores.

Run (con el despliegue de Task 3 levantado):

```bash
bash deploy/backup.sh && ls /var/backups/clinic
docker compose -f deploy/docker-compose.yml exec -T postgres sh -c 'createdb -U "$POSTGRES_USER" clinic_restored && pg_restore -U "$POSTGRES_USER" -d clinic_restored' < /var/backups/clinic/<volcado>.dump
docker compose -f deploy/docker-compose.yml run --rm server adopt-restore jdbc:postgresql://postgres:5432/clinic_restored operador@empresa
# CLINIC_DB_URL → …/clinic_restored en deploy/.env (o renombrar las bases), y:
docker compose -f deploy/docker-compose.yml up -d server
```

Expected: el servidor arranca. `GET /clinics/{id}/access-log` (como administrador) muestra la línea `RESTORE` con
`operador@empresa` (R-22, C27). `/health` trae una `epoch` distinta de la de antes (A09 Paso A3).

- [ ] **Step 5: Commit**

```bash
git add server/src/main/kotlin/com/luminesway/infinityclinic/CentralRestore.kt server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt deploy/backup.sh server/src/test/kotlin/com/luminesway/infinityclinic/CentralRestoreTest.kt
git commit -m "A restored central database answers erasures and terminations again, keeps its log and gets a new epoch (F2, A09, R-22, R-32, R-33)"
```

---

### Task 6: URL de producción en las apps y release de Android y escritorio

> Modificada por A06: la versión sale de la propiedad `clinic.version` de `gradle.properties` (A06 Paso 3), y A06
> Paso 4 ya pone `packageVersion` y `versionName` desde ella. Esta tarea no repite eso ni añade `getOrElse("1.0.0")`.

**Files:**
- Modify: `app/shared/build.gradle.kts`: tarea `generateBuildServer` que escribe
  `build/generated/buildServer/commonMain/kotlin/.../BuildServer.kt`, añadido a `commonMain.kotlin.srcDir(...)`
  (mismo patrón que `APP_VERSION` de A06 en `core`)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/Platform.kt` (`serverUrl` por defecto)
- Modify: `app/shared/src/androidMain/kotlin/com/luminesway/infinityclinic/Platform.android.kt:9`
- Modify: `app/androidApp/build.gradle.kts` (`signingConfigs`, `isMinifyEnabled = true`, `isShrinkResources = true`, `versionCode` desde una propiedad)
- Modify: `app/androidApp/proguard-rules.pro` (reglas de kotlinx.serialization y Ktor)
- Modify: `app/androidApp/src/main/AndroidManifest.xml:7` (`android:allowBackup="false"`)
- Modify: `app/desktopApp/build.gradle.kts:26-30` (`upgradeUuid`, iconos, firma; `packageVersion` ya lo pone A06)
- Modify: `brand/build_logo.py` (si faltan `brand/out/icon.ico`, `icon.icns`, `icon.png`)
- Test: `app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/ServerUrlTest.kt`

**Interfaces:**
- Produces:
  - `internal const val BUILD_SERVER_URL: String` (`""` si no se pasó la propiedad) en el archivo generado.
  - `internal fun defaultServerUrl(built: String, fallback: String): String = built.ifEmpty { fallback }`. La usan
    `Platform.serverUrl`, con fallback `http://localhost:$SERVER_PORT`, y Android, con `http://10.0.2.2:$SERVER_PORT`.
    Escritorio no la usa: siempre es su servidor local.
  - Propiedades de Gradle: `-Pclinic.serverUrl=https://api.clinica.ec` y `-Pclinic.versionCode=2`.
    `clinic.version` está en `gradle.properties` (A06) y se sobrescribe con `-Pclinic.version=1.0.1`. Si
    `clinic.serverUrl` no empieza por `https://`, la tarea falla con `error("clinic.serverUrl must be https://")`.
  - Firma de Android desde el entorno: `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` y
    `ANDROID_KEY_PASSWORD`. Sin ellas, el release sale sin firmar (para CI).
- Consumes: `clinic.version` y la versión mínima de cliente de A06 (sube `MIN_CLIENT_VERSION` según su runbook).

- [ ] **Step 1: Escribir el test que falla**

```kotlin
@Test fun builtUrlWinsOverPlatformFallback() {
    assertEquals("https://api.clinica.ec", defaultServerUrl("https://api.clinica.ec", "http://localhost:9090"))
    assertEquals("http://localhost:9090", defaultServerUrl("", "http://localhost:9090"))
}
```

- [ ] **Step 2: Ejecutar y ver que falla**

Run: `./gradlew :app:shared:jvmTest --tests "*ServerUrlTest*"`
Expected: FAIL (`defaultServerUrl` no existe).

- [ ] **Step 3: Implementar la generación, `defaultServerUrl` y los cambios de release**

Escritorio, en `nativeDistributions` (sin tocar el `packageVersion = providers.gradleProperty("clinic.version").get()` de A06):
- `windows { upgradeUuid = "<UUID fijo, generado una vez con [guid]::NewGuid() y versionado>"; iconFile.set(...) }`
- `macOS { iconFile.set(...); signing { sign.set(providers.environmentVariable("MAC_SIGN_IDENTITY").isPresent); identity.set(providers.environmentVariable("MAC_SIGN_IDENTITY")) } }`
- `linux { iconFile.set(...) }`

Si A06 aún no está integrada, haz antes su Paso 3 (`clinic.version=1.0.0` en `gradle.properties`); no metas un
`getOrElse`.

La firma de Windows con `signtool` se documenta en el runbook de Task 7. No se automatiza.

- [ ] **Step 4: Ejecutar y verificar los builds**

Run: `./gradlew :app:shared:jvmTest --tests "*ServerUrlTest*"` → PASS.
Run: `./gradlew :app:shared:generateBuildServer -Pclinic.serverUrl=http://x.ec` → FAIL con «clinic.serverUrl must be https://».
Run: `./gradlew :app:androidApp:assembleRelease -Pclinic.serverUrl=https://api.clinica.ec` → `BUILD SUCCESSFUL`.

Instala el APK en un emulador apuntando a un servidor de prueba e **inicia sesión** (Review Focus 5). Si R8 rompe
la serialización, el login falla con `NetworkError`: añade las reglas que falten a `proguard-rules.pro`.

Run: `./gradlew :app:desktopApp:packageMsi -Pclinic.version=1.0.1` (en Windows) → genera el `.msi` con icono.

- [ ] **Step 5: Commit**

```bash
git add app/shared/build.gradle.kts app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/Platform.kt app/shared/src/androidMain/kotlin/com/luminesway/infinityclinic/Platform.android.kt app/androidApp/ app/desktopApp/build.gradle.kts brand/ app/shared/src/commonTest/kotlin/com/luminesway/infinityclinic/ServerUrlTest.kt
git commit -m "Release builds bake an https server URL; Android release is minified, signed from env, no backup; desktop installers get icons and upgrade id (F2, R-23)"
```

---

### Task 7: Runbook de despliegue y CI

> Modificada por A07 (respaldo y restauración de Postgres en el runbook, trabajo de CI con Postgres) y por A05
> (pasos extra del CI). Integra también A12 Paso 15 y A01.

**Files:**
- Create: `docs/operacion/despliegue.md`
- Modify: `docs/operacion/contingencia.md` (enlazar el runbook para cuando cae el servidor central)
- Create: `.github/workflows/ci.yml`

**Interfaces:**
- Consumes: los comandos de Tasks 3 y 5, A07 Pasos 17–18, A05 Pasos 11, 13 y 15, A12 Paso 15 y las variables de
  Global Constraints.

- [ ] **Step 1: Escribir `docs/operacion/despliegue.md`**

En español, con estas secciones, cada una con comandos exactos que se puedan copiar:
1. **Requisitos:** Docker, un dominio que apunte al servidor y los puertos 80 y 443 abiertos. Base: un Postgres
   gestionado con PITR (recomendado; proveedor pendiente, pregunta 2 de A00) o el contenedor `postgres` del compose.
2. **Primer despliegue:**
   - `.env` desde `.env.example`; contraseñas con `openssl rand -base64 32`; `METRICS_TOKEN`, `OPERATOR_TOKEN` y
     `ACCESS_LOG_KEY` (F6) con `openssl rand -hex 32`. Todo va al gestor de secretos.
   - **Cifrado en reposo (R-23) y quién guarda la clave:**
     - gestionado: el proveedor cifra (nombre del servicio de claves, sin verificar hasta elegir proveedor);
     - autogestionado: el disco del host, el volumen `pg_data` y el de volcados van cifrados, y el operador guarda la
       frase de paso en el gestor de secretos.
     - Sin esa clave no se recuperan ni la base ni los volcados.
   - `docker compose up -d --build`.
3. **Actualizar:** antes, una copia: anota la hora para el PITR o ejecuta `deploy/backup.sh`. Después, `git pull` y
   `docker compose up -d --build`. Flyway migra al arrancar, y en Postgres cada migración es transaccional. Los
   escritorios migran solos tras su respaldo verificado (A07 Paso 12).
4. **Reiniciar:** `docker compose restart server`. Desde F1 las sesiones sobreviven al reinicio.
5. **Respaldos (A07 Paso 17):**
   - PITR o `deploy/backup.sh` diario por `cron`, con la copia fuera del equipo;
   - `deploy/restore-test.sh` semanal: su resultado queda en `ops_checks` y A12 avisa si falta o falla;
   - retención máxima por escrito (R-33: ver dudas).
6. **Restaurar:** PITR a una instancia nueva, o los comandos de Task 5, Step 4. **Siempre** `adopt-restore` antes de
   apuntar `CLINIC_DB_URL` a la copia: renueva la época y reaplica borrados y terminaciones.
7. **Rotar secretos:** `OPERATOR_TOKEN`, `METRICS_TOKEN` y `CLINIC_DB_PASSWORD` (este también con `ALTER ROLE … PASSWORD`
   en Postgres): editar `.env` y `docker compose up -d server`. `ACCESS_LOG_KEY` no se rota (F6, `incidentes.md`).
8. **Revocar todas las sesiones ante un incidente:** el procedimiento de `incidentes.md` (F1, Task 3).
9. **Firmar instaladores:** `signtool sign /fd SHA256 /tr <TSA> /td SHA256 <msi>` en Windows, y la variable
   `MAC_SIGN_IDENTITY` en macOS.
10. **Logs (A01):** `LOG_LEVEL=DEBUG` y `LOG_SQL_LEVEL=DEBUG` vuelven a imprimir datos. Solo en desarrollo, con
    datos de prueba; nunca en el `.env` de producción.
11. **Monitorización:** enlace a `docs/operacion/monitorizacion.md` (A12 Paso 15). `/metrics` solo se lee desde la
    red interna (Caddy responde 404).

- [ ] **Step 2: Escribir `.github/workflows/ci.yml`**

  - Dispara en `push` y `pull_request` sobre `master` (la rama del repo hoy, D13).
  - Trabajo `verify`: `runs-on: ubuntu-latest`, `actions/checkout@v4`, `actions/setup-java@v4` con `temurin` 21 y
    `gradle/actions/setup-gradle@v4`.
    1. **Antes de Gradle** (A05 Paso 15):
       ```yaml
       - name: No database files in the repository (R-23)
         run: test -z "$(git ls-files '*.db' '*.db.enc' '*.sqlite')"
       ```
    2. El comando de verificación global del índice. Contra SQLite incluye:
       - la pasada de sync cortada (`SyncTest.aPassCutHalfwayFinishesNextTimeWithoutDuplicates`, A05 Paso 11);
       - el *fixture* de migración (`MigrationFixtureTest`, A05 Paso 13), que es SQL de texto en
         `server/src/test/resources/fixtures/` porque `*.db` está en `.gitignore`;
       - la matriz de A11.

       Los tests con `requirePostgres()` se saltan aquí (JUnit 4 + `Assume`, no `@Tag`).
    3. `docker build -f server/Dockerfile .` para comprobar que la imagen se construye.
  - Trabajo `server-postgres` (A07 Paso 18): servicio `postgres:17` con `pg_isready` de healthcheck y
    `./gradlew :server:test` con
    `CLINIC_TEST_PG_URL: "jdbc:postgresql://localhost:5432/postgres?user=postgres&password=postgres"`. Copia el YAML
    de A07 Paso 18 tal cual.
  - iOS queda fuera: necesita macOS. Anótalo en un comentario.

- [ ] **Step 3: Verificar**

  - Run: `docker run --rm -v "$PWD:/repo" rhysd/actionlint:latest -color /repo/.github/workflows/ci.yml` (o
    `actionlint` si está instalado). Expected: sin errores.
  - Run: `git ls-files '*.db'` → vacío.
  - El repo no tiene remoto todavía (análisis §4): el CI se activa cuando el usuario lo suba a GitHub. Díselo al
    terminar.

- [ ] **Step 4: Commit**

```bash
git add docs/operacion/despliegue.md docs/operacion/contingencia.md .github/workflows/ci.yml
git commit -m "Deployment runbook for PostgreSQL and CI running the full verification on SQLite and PostgreSQL, refusing versioned databases (F2, A05, A07)"
```

---

## Dudas abiertas (revisión A)

- **R-33 y retención de copias:** tras terminar una clínica, sus datos siguen en el PITR y en los volcados hasta que
  caducan. El plan pone 35 días como máximo. Falta confirmarlo con el abogado y decirlo en la terminación (A07,
  Revisión).
- **CORS del servidor local del escritorio:** sigue en `anyHost()` (`origins = null`), como hoy. Escucha en
  `127.0.0.1`, pero una web abierta en ese equipo puede llamarlo con un token robado. Cerrarlo pide confirmar cómo
  se comporta el plugin CORS de Ktor sin ningún host (sin verificar).
- **Proveedor gestionado y cifrado en reposo:** sin elegir (pregunta 2 de A00). Hasta entonces, el runbook
  documenta solo la opción autogestionada con disco cifrado.
- **Prometheus/alertas:** quién lo aloja y quién recibe las alertas, sin decidir (A12). Por eso el compose no lo
  incluye.
