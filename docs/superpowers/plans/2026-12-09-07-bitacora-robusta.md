# F6 · Bitácora de accesos robusta: plan de implementación

> **Revisado 2026-12-09 (revisión A):** el plan parte de [A03](../../tareas/A03-bitacora-por-clinica.md) ya integrada
> (una cadena por clínica, `hash_version` 1/2, `access_log_head`, `chainIntact`, `bitacora-cadena.json`). El HMAC pasa
> a `hash_version = 3`, por clínica y con subclave por clínica; el ancla, la verificación por tramos y la paginación
> son por clínica; el checkpoint corre en el `scheduleJob` de [A07](../../tareas/A07-base-central-postgres.md) y
> escribe `ops_checks` para [A12](../../tareas/A12-observabilidad.md). Se añaden la exportación v3 (Task 4), el encaje
> con las líneas importadas de A04 y la restauración con frase de A14, y se alinea la Task 5 con A02 y F1 Tarea 5.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** que quien pueda escribir en la base no consiga rehacer ni recortar la bitácora de una clínica sin que se
note, y que leerla siga siendo rápido cuando tenga cientos de miles de líneas.

**Architecture:** tras A03 cada clínica tiene su cadena (`hash_version = 2`, SHA-256 sin clave, génesis `""`, cabeza
en `access_log_head`). Las líneas nuevas pasan a **`hash_version = 3`**: el mismo texto de `hashOf`, firmado con
HMAC-SHA256 y una **subclave por clínica** derivada de una clave que no está en la base. Las v1 (tramo global
heredado) y las v2 se siguen verificando como hoy. Un **ancla** fuera de la base (archivo de *checkpoints*, una
línea por clínica y pasada: `clinic_id;last_id;hash;at;estado;mac`) detecta las líneas borradas al final de una
cadena y permite verificar solo el tramo desde el último checkpoint de esa clínica. `GET /clinics/{id}/access-log`
se pagina.

**Tech Stack:** Ktor + Exposed v1 (SQLite en el escritorio, PostgreSQL en el central, A07), `javax.crypto.Mac`
(HmacSHA256), Compose Multiplatform para la sección de bitácora.

**Spec:** [00-indice](2026-12-09-00-indice.md) (fila F6) · `docs/legal/requisitos-producto.md` R-22 («inalterable»),
R-33 (borrado al terminar y exportación previa), R-25 (incidente si la bitácora no verifica) · el análisis del
2026-12-09: «cadena SHA-256 sin clave ni ancla externa; quien escriba en la base puede rehacerla entera» ·
[A00](../../tareas/A00-revision-arquitectura.md) hallazgo #5.

## Dependencias

| Necesita | Qué usa F6 | Si falta |
|---|---|---|
| **A03** (obligatoria) | `AccessLogTable.hashVersion`, `AccessLogHeads` (`access_log_head(clinic_id, last_hash)`), constantes `LEGACY`/`PER_CLINIC`, `AccessLogLine`, `chainIntact`, `toLine`, `verifyAccessLog(db, clinicId)`, `accessChainOf`, `bitacora-cadena.json`, la ayuda de test `legacyLines` | No empieces F6 |
| **A07** (obligatoria) | `scheduleJob`/`runExclusive` (`Jobs.kt`, Paso 16), `OpsChecks` (`ops_checks`, Paso 17), `ConfigError` y `ServerConfig.kt` (Paso 14), `connectPostgres`, `requirePostgres()` y la regla «columna nueva = migración Flyway en los dos dialectos» | No empieces F6 |
| F1 Tarea 5 | `AccessAction.LIST` y `SYNC_PULL` con `document = ""` en `GET /clinics/{id}/patients` | El test de la Task 5 queda `@Ignore("needs F1 LIST")` |
| A02 | `logSyncPull` (una `SYNC_PULL` por cuenta, clínica, paciente y día) | El test correspondiente de la Task 5 queda `@Ignore("needs A02")` |
| A04 (opcional) | `importAccessLines`, `append`, columnas `origin_*` | La Task 1 se salta su paso de A04; A04 lo hereda (ver «Cambios en otras tareas») |
| A12 (opcional) | `verifyAccessLogs` y su clave `access_log:<id>` en `ops_checks` | F6 crea `verifyAccessLogs` con ese mismo nombre y clave |
| A14 (opcional) | `LocalBackups.importForeign` | F6 deja `AccessLogAnchor.writeAsIs`; A14 lo llama (ver «Cambios en otras tareas») |
| F2 | Volumen del central para `ACCESS_LOG_ANCHOR_DIR` en `deploy/docker-compose.yml` | Se apunta en el runbook (Task 5) |

Orden (índice y A07): F0 → F1 → A07 → F2 → A03 → F6.

## Global Constraints

- Todas las del [índice](2026-12-09-00-indice.md#global-constraints-valen-en-todas-las-fases).
- **Las líneas existentes no cambian de hash.** Las v1 (tramo heredado) y v2 (por clínica, A03) se verifican igual
  después de F6 (R-22). F6 no reescribe ninguna fila; solo `eraseAccessLogOf` reenlaza, y solo filas v1 (A03, R-33).
- **Sin columnas ni tablas nuevas.** `hash_version` y `access_log_head` ya las crea A03, y `ops_checks` A07. HMAC-SHA256
  en hex son 64 caracteres: caben en `hash`, `prev_hash` y `last_hash` (`varchar(64)`). Si al implementar hiciera
  falta un cambio de esquema, va como migración `V<n>__*.sql` en `db/migration/sqlite/` y `db/migration/postgres/`
  (regla de A07), nunca con `addMissing`.
- **La clave nunca se guarda en la base ni en los logs.**
  - Central: `ACCESS_LOG_KEY` (64 caracteres hex). Fuera de desarrollo es obligatoria: sin ella, `ConfigError` y el
    servidor no arranca (A07 Paso 14).
  - Escritorio: `deriveAccessLogKey(localDatabaseKey)`. No hay un secreto nuevo que perder: la frase de A14
    recupera la DEK y, con ella, la clave derivada.
  - Cada clínica firma con `clinicKey(master, clinicId)`, así se puede entregar la subclave de una clínica a un
    perito sin exponer las demás (Task 4).
- **Regla de versión** (global, por `id`): ninguna v1 después de la primera v2 o v3 (A03), y ninguna v2 después de la
  primera v3. Dentro de cada clínica, ninguna v2 después de una v3. Una v3 sin clave disponible = no íntegra.
- `eraseAccessLogOf` (R-33) y `carryOverAccessLog` (restauración) siguen pasando sus tests de `AccessLogTest.kt` y
  `LocalBackupsTest.kt`, incluidos los de A03 (`terminatingAClinicLeavesTheOtherChainsUntouched`,
  `terminatingAClinicWithLegacyLinesStillVerifies`, `restoringAPreA03BackupKeepsBothStretchesVerifiable`).

## Decisiones de diseño

1. **v3 = v2 + clave.** Mismo texto firmado (campos de `hashOf` unidos con `\u0000`), misma génesis `""` por
   clínica, misma cabeza. Ni `hash_version` ni los `origin_*` / `received_at` de A04 entran en el texto: así
   `chainIntact` y `bitacora-cadena.json` no cambian de formato. Cambiar una v3 a v2 no sirve (el hash no es un
   SHA-256 de su texto) y reescribir la cadena entera como v2 lo detectan la regla de versión y el ancla.
2. **Clave por base, no por proceso.** `SyncTest` arranca el servidor local y el central en la misma JVM: un
   `object` global les daría la misma clave. Registro `Database → clave` (`setAccessLogKey`).
3. **Subclave por clínica** `clinicKey(master, id) = HmacSHA256(master, "infinity-clinic/access-log/clinic/<id>")`.
   Una línea, y permite verificar una clínica (perito, clínica terminada) sin dar la clave maestra.
4. **Líneas importadas (A04).** El central no conoce la clave del escritorio: de un lote v3 solo comprueba el enlace
   `prevHash → hash` (`chainIntact` sin clave). Al guardarlas, `append` las encadena en la cadena de la clínica del
   central **re-firmadas como v3 con la subclave del central**. `origin_hash` conserva el hash del escritorio (cursor
   e idempotencia de A04) y no entra en el hash. Límite (ya anotado en A04): quien controle el equipo puede rehacer
   su bitácora antes de subirla; una vez subida, la protege la cadena del central.
5. **Exportación R-33 (Task 4).** `bitacora-cadena.json` lleva las líneas v2 **y v3** de la clínica y
   `bitacora-anclas.json` sus checkpoints firmados. **Tensión (señalada):** sin la clave, la clínica solo puede
   comprobar la **continuidad** de las v3 (cada `prevHash` es el `hash` anterior, desde `""`), no recalcularlas; el
   contenido lo verificó el servidor (`bitacora.json.intact`). Dar la subclave en el ZIP permitiría a quien la tenga
   rehacer la cadena de esa clínica mientras siga activa, así que **no va en el ZIP**: el operador la entrega a un
   perito, o a la clínica cuando ya está terminada, por el procedimiento de `docs/operacion/incidentes.md`.
6. **Restaurar en otro equipo con la frase (A14).** `importForeign` recifra el respaldo con la clave B del equipo
   nuevo, así que la clave derivada cambia (A → B) y las v3 del respaldo dejan de recalcularse. La frase recupera la
   DEK A: `importForeign` verifica el respaldo con `deriveAccessLogKey(A)` antes de recifrar y, tras restaurar, se
   escribe un checkpoint **tal cual** (`writeAsIs`) con ese resultado. Desde ahí todo se verifica **desde el
   checkpoint** con la clave B. Si se recupera la clave en el mismo equipo (A14 Paso 6), la DEK no cambia y todo
   verifica entero.
7. **Tramo heredado (v1) sin ancla.** Deja de crecer tras A03; se verifica entero en cada llamada (A03). Borrar su
   última línea no lo detecta el ancla. `ponytail:` anotado; un ancla `legacy` si hay bases antiguas con datos reales.

## Review Focus

1. **Base con A03 y sin clave** (v1 + v2): después de F6 y con clave, `verifyAccessLog` da `true` y las líneas nuevas
   son v3. Lo fija `perClinicAndLegacyLinesStillVerifyOnceKeyed` (Task 1).
2. **Servidor sin clave cuando ya hay v3:** la clínica sale no íntegra (`intact = false`), sin caerse, y escribir
   otra línea (v2) no lo arregla. Lo fijan `keyedLogWithoutTheKeyIsNotIntact` y `aDowngradeIsCaught` (Task 1). En el
   central, sin `ACCESS_LOG_KEY` fuera de desarrollo, no arranca (`accessLogKeyIsRequiredOutsideDevelopment`).
3. **Borrar las últimas N líneas de una clínica y su cabeza** (la cadena sigue cuadrando): lo detecta el ancla. Lo
   fija `deletingTheNewestLinesIsCaughtByTheAnchor` (Task 2).
4. **Restaurar un respaldo anterior al último checkpoint** y **terminar una clínica**: no se marcan como rotas por
   error. Lo fijan `restoreWritesAFreshCheckpoint` y `terminationWritesAFreshCheckpoint` (Task 2).
5. **Clave cambiada (A14):** verifica desde el checkpoint `writeAsIs`. Lo fija `aRekeyedDatabaseVerifiesFromItsCheckpoint` (Task 2).
6. **Carpeta del ancla inexistente o sin permiso:** el servidor arranca, lo registra (`warn`, sin datos) y la
   verificación usa solo la cadena. Lo fija `missingAnchorDirDoesNotStopTheServer` (Task 2).
7. **La exportación no se trunca** al paginar `accessLogOf`. Lo fija `exportCarriesTheWholeKeyedChainAndItsAnchors` (Task 4).

---

### Task 1: Cadena con clave por clínica (HMAC, versión 3)

**Files:**
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/audit/AccessLogStore.kt` (`hashOf`, `logAccess`, `chainIntact`, `verifyAccessLog`, registro de claves)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/ServerConfig.kt` (A07 Paso 14: `accessLogKey`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt` (`main`, `module`, `startLocalServer`)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/AccessLogTest.kt`, `ServerConfigTest.kt`
- Si A04 está integrada: `AccessLogStore.kt` (`importAccessLines`) y `server/src/test/kotlin/com/luminesway/infinityclinic/AccessLogImportTest.kt`

**Interfaces:**
- Consumes: A03 (`hashVersion`, `AccessLogHeads`, `LEGACY`, `PER_CLINIC`, `chainIntact`, `toLine`, `verifyAccessLog(db, clinicId)`); A07 (`ConfigError`).
- Produces:
  - `private const val KEYED = 3` junto a `LEGACY` y `PER_CLINIC`. Reescribe el KDoc de `AccessLogTable.hashVersion`
    (`Database.kt`): «… 2 one chain per clinic (A03), 3 the same, keyed with HMAC (F6)».
  - `internal fun hashOf(prev: String, e: AccessEntry, key: ByteArray? = null): String`: sin `key`, el SHA-256 de
    hoy, sin cambios (v1 y v2); con `key`, `HmacSHA256(key, mismo texto)` en hex (v3). Las llamadas de A03/A04
    (`hashOf(prev, e)`) siguen compilando.
  - Registro de claves, en `AccessLogStore.kt`:
    ```kotlin
    private val keys = java.util.concurrent.ConcurrentHashMap<Database, ByteArray>()
    /** R-22 (F6): the access-log key of [db] (null: unkeyed, lines stay v2). Never stored in the database. */
    fun setAccessLogKey(db: Database, key: ByteArray?) { if (key == null) keys.remove(db) else keys[db] = key }
    internal fun accessLogKeyOf(db: Database): ByteArray? = keys[db]
    /** One key per clinic, so one clinic's chain can be checked by an expert without the master key (F6). */
    internal fun clinicKey(master: ByteArray, clinicId: Long): ByteArray
    /** The desktop's key: derived from the local database key (R-23), so there is no new secret to lose (F6, A14). */
    fun deriveAccessLogKey(databaseKeyHex: String): ByteArray // HmacSHA256(hex→bytes, "infinity-clinic/access-log")
    ```
  - `logAccess(...)` (misma firma; si A04 extrajo `append`, el cambio va en `append`): toma la clave de
    `accessLogKeyOf(TransactionManager.current().db)` (paquete `org.jetbrains.exposed.v1.jdbc.transactions`, **sin
    verificar** en Exposed 1.6.1). Con clave: `hashVersion = KEYED` y `hash = hashOf(prev, entry, clinicKey(key, clinicId))`;
    sin clave, `PER_CLINIC` como en A03. La cabeza (`AccessLogHeads`, `forUpdate`) no cambia.
  - `fun chainIntact(lines: List<AccessLogLine>, genesis: String = "", key: ByteArray? = null): Boolean` (amplía la
    de A03; `key` es la subclave de la clínica): v1/v2 se recalculan con SHA-256; v3 con `key` se recalcula con HMAC
    y, **sin `key`, solo se comprueba el enlace** `prevHash == anterior` (lo usan A04 y quien recibe la exportación).
    Falla también si hay una v2 después de una v3.
  - `verifyAccessLog(db, clinicId)` (firma de A03): las cadenas por clínica pasan a ser las filas `hashVersion neq
    LEGACY` (no solo `eq PER_CLINIC`); falla si una clínica tiene v3 y no hay clave (aquí no vale «solo enlace»), y
    si hay una v2 con `id` mayor que la primera v3 de la tabla. Llama a `chainIntact(lines, "", key?.let { clinicKey(it, c) })`.
  - `fun accessLogKey(env: Map<String, String>, development: Boolean): ByteArray?` en `ServerConfig.kt`: lee
    `ACCESS_LOG_KEY`; null en desarrollo si falta; `ConfigError("ACCESS_LOG_KEY …")` si falta fuera de desarrollo o si
    no son 64 caracteres hex.
  - `Application.module(db, operatorToken, accessLogKey: ByteArray? = null)` llama a `setAccessLogKey(db, accessLogKey)`
    antes de las rutas. `main()` le pasa `accessLogKey(System.getenv(), development)` dentro del mismo `try` que
    `centralDb` (A07 Paso 14: `ConfigError` → stderr y `exitProcess(2)`). `startLocalServer(dbPath, port, key, …)`
    pasa `key?.let(::deriveAccessLogKey)` (conserva los parámetros que añaden A07 y F1).
  - `eraseAccessLogOf` y `carryOverAccessLog`: **sin cambios**. A03 ya borra las filas `neq LEGACY` de la clínica
    (v3 incluidas) y reenlaza solo v1; las líneas arrastradas pasan por `logAccess` y salen v3.

- [ ] **Step 1: Write the failing tests**

```kotlin
// AccessLogTest (legacyLines is A03's helper)
private val key = ByteArray(32) { 7 }

/** R-22 (F6): v1 and v2 lines keep their hashes and verify; new ones are keyed (v3). */
@Test fun perClinicAndLegacyLinesStillVerifyOnceKeyed() {
    val db = testDatabase()
    legacyLines(db, 1L to "a0")                                                            // v1
    transaction(db) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) }           // v2, no key yet
    setAccessLogKey(db, key)
    transaction(db) { logAccess("a@x.com", 1, "1700000001", AccessAction.UPDATE) }         // v3
    assertTrue(verifyAccessLog(db)); assertTrue(verifyAccessLog(db, 1))
    assertEquals(listOf(1, 2, 3), transaction(db) { AccessLogTable.selectAll().orderBy(AccessLogTable.id).map { it[AccessLogTable.hashVersion] } })
}

/** R-22 (F6): whoever can write the database but lacks the key can't redo a clinic's chain. */
@Test fun rewritingAClinicChainWithoutTheKeyIsDetected() {
    val db = testDatabase(); setAccessLogKey(db, key)
    transaction(db) { repeat(3) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) } }
    // attacker changes line 2's email and recomputes every hash of clinic 1 as v2 (SHA-256), head included
    transaction(db) { rechainAsV2(clinicId = 1, changeEmailOfLine = 2) } // private helper in the test
    assertFalse(verifyAccessLog(db, 1))
}

@Test fun keyedLogWithoutTheKeyIsNotIntact() {
    val db = testDatabase(); setAccessLogKey(db, key)
    transaction(db) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) }
    setAccessLogKey(db, null)
    assertFalse(verifyAccessLog(db, 1))
}

/** R-22 (F6): lines never drop back to v2 unnoticed, in that clinic or any other. */
@Test fun aDowngradeIsCaught() {
    val db = testDatabase(); setAccessLogKey(db, key)
    transaction(db) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) }
    setAccessLogKey(db, null)
    transaction(db) { logAccess("a@x.com", 2, "1700000002", AccessAction.READ) }            // v2 after a v3
    setAccessLogKey(db, key)
    assertFalse(verifyAccessLog(db))
}

/** R-33, R-22 (A03 + F6): terminating clinic 1 touches no keyed row of the others. */
@Test fun terminatingAClinicLeavesTheOtherKeyedChainsUntouched() {
    // A03's terminatingAClinicLeavesTheOtherChainsUntouched with setAccessLogKey(db, key) first:
    // same assertions, and every surviving row has hashVersion 3
}

/** F6: two servers in one process (desktop sync tests) don't share a key. */
@Test fun keysArePerDatabase() {
    val keyed = testDatabase(); val plain = testDatabase(); setAccessLogKey(keyed, key)
    for (db in listOf(keyed, plain)) transaction(db) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) }
    assertEquals(3, transaction(keyed) { AccessLogTable.selectAll().single()[AccessLogTable.hashVersion] })
    assertEquals(2, transaction(plain) { AccessLogTable.selectAll().single()[AccessLogTable.hashVersion] })
}
```

```kotlin
// ServerConfigTest
@Test fun accessLogKeyIsRequiredOutsideDevelopment() { assertContains(assertFailsWith<ConfigError> { accessLogKey(emptyMap(), development = false) }.message!!, "ACCESS_LOG_KEY") }
@Test fun developmentMayRunUnkeyed() = assertNull(accessLogKey(emptyMap(), development = true))
@Test fun accessLogKeyMustBe64Hex() {
    assertEquals(32, accessLogKey(mapOf("ACCESS_LOG_KEY" to "ab".repeat(32)), false)!!.size)
    assertFailsWith<ConfigError> { accessLogKey(mapOf("ACCESS_LOG_KEY" to "abc"), true) }
}
```

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew :server:test --tests "com.luminesway.infinityclinic.AccessLogTest" --tests "*ServerConfigTest*"`
Expected: FAIL: no compila (`setAccessLogKey`, `accessLogKey`).

- [ ] **Step 3: Implement `KEYED`, the key registry, `hashOf` with key, `logAccess`, `chainIntact` and
  `verifyAccessLog`.** Reescribe el comentario de cabecera de `AccessLogStore.kt`: R-22; v1 heredada, v2 por clínica,
  v3 por clínica con HMAC; la clave no está en la base; la regla de versión. Mantén el `ponytail:` de A03 sobre el
  tramo heredado (ver Decisión 7).
- [ ] **Step 4: Wire the key** en `ServerConfig.kt`, `main()`, `module` y `startLocalServer`. Añade
  `ACCESS_LOG_KEY` a `deploy/.env.example` si F2 ya lo creó (comentario: `openssl rand -hex 32`; no se rota sin una
  versión nueva de la cadena).
- [ ] **Step 5 (solo si A04 está integrada): líneas importadas v3.**
  - En `importAccessLines`, la génesis del nodo pasa de `originVersion eq PER_CLINIC` a `originVersion neq LEGACY`,
    y el KDoc dice: «v3 lines (keyed on the desktop) are checked by their links only; they are stored re-signed with
    this server's clinic key (F6)». `chainIntact(chained, genesis)` sin clave ya hace eso.
  - Test en `AccessLogImportTest`:
    ```kotlin
    /** R-22 (A04 + F6): a keyed desktop batch is checked by its links and re-signed here. */
    @Test fun aKeyedDesktopBatchIsReSignedInTheClinicChain() {
        val db = testDatabase(); setAccessLogKey(db, ByteArray(32) { 1 })
        val desktopKey = clinicKey(ByteArray(32) { 2 }, 99)
        var prev = ""
        val batch = listOf("a", "b").mapIndexed { i, d ->
            val e = AccessEntry(1_000L + i, "ana@clinica.com", 99, d, AccessAction.READ)
            AccessLogLine(e, prev, hashOf(prev, e, desktopKey), 3).also { prev = it.hash }
        }
        transaction(db) { importAccessLines(7, node, batch) }
        val rows = lines(db)
        assertEquals(listOf(3, 3), rows.map { it[AccessLogTable.hashVersion] })
        assertEquals(batch.map { it.hash }, rows.map { it[AccessLogTable.originHash] })
        assertTrue(verifyAccessLog(db, 7))
        transaction(db) { importAccessLines(7, node, listOf(batch[1].copy(prevHash = "x"))) } // already there: ignored
        assertEquals(2, lines(db).size)
    }
    ```
- [ ] **Step 6: Run the tests to verify they pass**

Run: `./gradlew :server:test`
Expected: PASS, también los anteriores de `AccessLogTest` (los de A03 incluidos), `LocalBackupsTest`, `ExportTest`
y, si existe, `AccessLogImportTest`.

- [ ] **Step 7: Commit**

```bash
git commit -am "Access log lines are chained per clinic with a keyed HMAC (v3); v1 and v2 keep verifying (F6, R-22)"
```

---

### Task 2: Ancla por clínica fuera de la base y verificación programada

**Files:**
- Create: `server/src/main/kotlin/com/luminesway/infinityclinic/audit/AccessLogAnchor.kt`
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/audit/AccessLogStore.kt` (`verifyAccessLog(db, clinicId, since)`, `verifyAccessLogs`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/Application.kt` (`module(…, anchorDir)`, `scheduleJob`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/clinics/ExportRoutes.kt` (`ExportService(db, anchor)`: checkpoint tras `terminate`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/LocalBackups.kt` (`anchor`: verificación previa y checkpoint tras la restauración)
- Modify: `app/desktopApp/src/main/kotlin/com/luminesway/infinityclinic/main.kt` (carpeta del ancla del escritorio)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/AccessLogAnchorTest.kt`

**Interfaces:**
- Consumes: Task 1; A03 (`AccessLogHeads`); A07 (`scheduleJob`, `OpsChecks`).
- Produces:
  - `@Serializable data class Checkpoint(val clinicId: Long, val lastId: Long, val hash: String, val at: Long, val intact: Boolean, val mac: String = "")`.
    `lastId = 0` y `hash = ""`: la clínica no tenía líneas.
  - `class AccessLogAnchor(private val dir: File, private val key: ByteArray?)`. Archivo `dir/access-log-anchor.txt`,
    una línea por checkpoint, `clinic_id;last_id;hash;at;ok|broken;mac`, con
    `mac = HmacSHA256(clinicKey(key, clinicId), "clinic_id;last_id;hash;at;estado")` en hex, o vacío sin clave.
    Solo *append*, nunca se reescribe. Métodos:
    - `fun latest(clinicId: Long): Checkpoint?`: la última línea de esa clínica; null si no hay o no se puede leer
      (registra un `warn` sin datos). Una línea cuyo `mac` no cuadra con la clave se devuelve con `intact = false`.
    - `fun all(clinicId: Long): List<Checkpoint>`: para la exportación (Task 4).
    - `fun write(db: Database, clinicId: Long, fromStart: Boolean = false, now: Long = System.currentTimeMillis()): Checkpoint?`:
      `intact = verifyAccessLog(db, clinicId, since = if (fromStart) null else latest(clinicId))` y añade la línea
      con la última fila de la cadena de la clínica (`hashVersion neq LEGACY`). `fromStart = true` después de
      `terminate` y de una restauración: los `id` y hashes de la clínica cambian legítimamente, así que no se exige
      la línea del checkpoint anterior, pero sí la cadena entera desde `""`. Devuelve null si no se puede escribir.
    - `fun writeAsIs(db: Database, clinicId: Long, intact: Boolean, now: Long = …): Checkpoint?`: sin recalcular, para
      cuando la clave cambió y la cadena anterior se verificó con la vieja (A14 `importForeign`, Decisión 6).
  - `fun verifyAccessLog(db: Database, clinicId: Long? = null, since: Checkpoint? = null): Boolean` (amplía la de
    Task 1). Con `since` (de `clinicId`): falso si `!since.intact`; exige la fila `since.lastId` con `since.hash` en
    esa clínica (salvo `lastId = 0`) y verifica solo las filas posteriores con `chainIntact(…, genesis = since.hash, key)`
    y la cabeza. Las reglas globales (tramo heredado, regla de versión) se comprueban siempre.
  - `fun verifyAccessLogs(db: Database, anchor: AccessLogAnchor? = null, now: Long = System.currentTimeMillis())`: para cada
    clínica con líneas o con cabeza, `val ok = anchor?.write(db, id, now = now)?.intact ?: verifyAccessLog(db, id)` y
    *upsert* de `OpsChecks("access_log:$id", ok, now)`. **Si A12 ya creó `verifyAccessLogs`**, se amplía esa función
    (mismo nombre, misma clave `access_log:<id>`, su test `logVerificationRecordsOneCheckPerClinic` sigue valiendo) y
    se quita su `ponytail: full chain each hour …`.
  - `Application.module(…, anchorDir: File? = null)`: `val anchor = anchorDir?.let { AccessLogAnchor(it, accessLogKey) }`;
    `scheduleJob(db, "verify-access-logs", 1.hours) { verifyAccessLogs(db, anchor) }` **siempre** (también en el
    escritorio: `runExclusive` en SQLite siempre corre). Si A12 lo programó solo con `metricsToken`, ese bloque se
    sustituye por este. `main()` pasa `System.getenv("ACCESS_LOG_ANCHOR_DIR")?.let(::File)`; si falta fuera de
    desarrollo, `warn` «access log anchor is off (R-22): set ACCESS_LOG_ANCHOR_DIR» sin cortar el arranque.
    `ExportService(db, anchor)` y `PatientService(db, anchor)` en las rutas (`Application.kt:94-96`).
  - `startLocalServer(dbPath, port, key, …, anchorDir: File? = null)`. `main.kt` del escritorio pasa
    `File(localDataDir, "anchor")` y construye `LocalBackups(db.path, key, File(localDataDir, "backups"), anchor = AccessLogAnchor(File(localDataDir, "anchor"), deriveAccessLogKey(key)))`.
  - `ExportService(private val db: Database, private val anchor: AccessLogAnchor? = null)`: después de que la
    transacción de `terminate` confirme con `Done`, `anchor?.write(db, id, fromStart = true)` (la cadena nueva de la
    clínica empieza en su línea `DELETE`). `purgeClosedAccounts` (`Database.kt:562`) sigue con `ExportService(db)`:
    solo exporta.
  - `LocalBackups(…, anchor: AccessLogAnchor? = null)`: en `restorePending`, `intact` deja de ser
    `verifyAccessLog(currentDb)` y pasa a ser «cada clínica verifica desde `anchor?.latest(id)`» (tras un cambio de
    clave la cadena entera ya no se recalcula). **Antes de arrastrar líneas** (`carryOverAccessLog`) y de escribir la
    `RESTORE`, registra la clave en la base restaurada: `setAccessLogKey(restoredDb, deriveAccessLogKey(key))`; si no,
    esas líneas salen v2 detrás de v3 y la regla de versión las marca como rotas (revisado 2026-12-09, A14). Después del `Files.move`, `anchor?.write(connectDatabase(dbPath, key), id, fromStart = true)`
    por cada clínica de la base restaurada.
  - `// ponytail: the anchor lives on this machine/volume; a copy sent off-site (operator e-mail, F13 C05) is the real external anchor`.
  - `// ponytail: one line per clinic and hour (~45k a year for 5 clinics); latest() reads the whole file, keep only the newest per clinic if it grows`.

- [ ] **Step 1: Write the failing tests**

```kotlin
class AccessLogAnchorTest {
    private val key = ByteArray(32) { 7 }

    @Test fun deletingTheNewestLinesIsCaughtByTheAnchor() {
        val db = testDatabase(); setAccessLogKey(db, key); val anchor = AccessLogAnchor(createTempDir(), key)
        transaction(db) { repeat(5) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) } }
        val cp = anchor.write(db, 1)!!
        transaction(db) {                                   // drop the last 2 lines and move the head back
            val kept = AccessLogTable.selectAll().orderBy(AccessLogTable.id).take(3)
            AccessLogTable.deleteWhere { AccessLogTable.id greater kept.last()[AccessLogTable.id] }
            AccessLogHeads.update({ AccessLogHeads.clinicId eq 1L }) { it[lastHash] = kept.last()[AccessLogTable.hash] }
        }
        assertTrue(verifyAccessLog(db, 1))                  // the chain alone can't tell
        assertFalse(verifyAccessLog(db, 1, since = cp))     // the anchor can
    }

    @Test fun aForgedAnchorLineIsNotTrusted() {
        // append "1;3;<hash of line 3>;<now>;ok;" by hand (no mac) → anchor.latest(1)!!.intact == false
    }

    @Test fun restoreWritesAFreshCheckpoint() {
        // LocalBackups with anchor: backup → 3 more lines → anchor.write(db, 1) → restore the backup
        // after applyPendingRestore: latest(1).at is newer and verifyAccessLog(db, 1, anchor.latest(1)) == true
    }

    @Test fun terminationWritesAFreshCheckpoint() {
        // ExportService(db, anchor): export, terminate clinic 1 → latest(1)!!.intact and verifyAccessLog(db, 1, latest(1));
        // clinic 2's latest() unchanged
    }

    /** A14 (F6): after the key changes, the clinic verifies from the checkpoint written as is. */
    @Test fun aRekeyedDatabaseVerifiesFromItsCheckpoint() {
        val db = testDatabase(); setAccessLogKey(db, key); val anchor = AccessLogAnchor(createTempDir(), ByteArray(32) { 9 })
        transaction(db) { repeat(2) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) } }
        setAccessLogKey(db, ByteArray(32) { 9 })            // the backup was re-encrypted with another computer's key
        assertFalse(verifyAccessLog(db, 1))
        anchor.writeAsIs(db, 1, intact = true)              // importForeign verified it with the old key
        transaction(db) { logAccess("a@x.com", 1, "1700000001", AccessAction.RESTORE) }
        assertTrue(verifyAccessLog(db, 1, anchor.latest(1)))
    }

    @Test fun logVerificationWritesOpsChecksAndCheckpoints() {
        val db = testDatabase(); setAccessLogKey(db, key); val anchor = AccessLogAnchor(createTempDir(), key)
        transaction(db) { logAccess("a@c.ec", 1, "1700000001", AccessAction.READ, 1); logAccess("a@c.ec", 2, "1700000002", AccessAction.READ, 2) }
        verifyAccessLogs(db, anchor, now = 10)
        assertEquals(mapOf("access_log:1" to true, "access_log:2" to true),
            transaction(db) { OpsChecks.selectAll().associate { it[OpsChecks.name] to it[OpsChecks.ok] } }.filterKeys { it.startsWith("access_log:") })
        assertEquals(10, anchor.latest(2)!!.at)
    }

    @Test fun missingAnchorDirDoesNotStopTheServer() = testApplication {
        application { module(testDatabase(), accessLogKey = key, anchorDir = File("Z:/does/not/exist/${System.nanoTime()}")) }
        assertEquals(HttpStatusCode.OK, client.get("/health").status)
    }
}
```

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew :server:test --tests "com.luminesway.infinityclinic.AccessLogAnchorTest"`
Expected: FAIL: `AccessLogAnchor` no existe.

- [ ] **Step 3: Implement `AccessLogAnchor`, `verifyAccessLog(db, clinicId, since)`, `verifyAccessLogs` and the
  calls** (`scheduleJob`, `ExportService.terminate`, `LocalBackups.restorePending`, `main.kt`). Abre el archivo en modo
  *append* y escribe `\n` al final de cada línea. KDoc de la clase: R-22, qué detecta (final borrado, cadena rehecha),
  qué no (Decisión 7, el ancla en el mismo volumen) y que las líneas no llevan datos personales (id de clínica, id de
  línea, hash, hora), así que no son una copia de la clínica a efectos de R-33.
- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :server:test :app:desktopApp:test`
Expected: PASS. Con Postgres (A07): `CLINIC_TEST_PG_URL=… ./gradlew :server:test --tests "*AccessLogAnchorTest*" --tests "*ConcurrencyTest*"` → PASS.

- [ ] **Step 5: Commit**

```bash
git commit -am "Per-clinic access log checkpoints outside the database, verified by a scheduled job (F6, R-22)"
```

---

### Task 3: Verificación por tramos y bitácora paginada por clínica

**Files:**
- Modify: `core/src/commonMain/kotlin/com/luminesway/infinityclinic/audit/AccessLog.kt` (`AccessLog.nextBefore`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/audit/AccessLogStore.kt` (`accessLogOf`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/patients/PatientRoutes.kt` (`GET /access-log` con `before` y `limit`; `PatientService(db, anchor)`, `PatientService.accessLog`)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/clinics/ExportRoutes.kt` (`bitacora.json` sin límite)
- Modify: `app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/clinics/ClinicApi.kt` (`accessLog`, `:78`), `clinics/AccessLogUi.kt`
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/AccessLogTest.kt`

**Interfaces:**
- Consumes: Task 2 (`AccessLogAnchor.latest(clinicId)`, `verifyAccessLog(db, clinicId, since)`).
- Produces:
  - `AccessLog(intact, entries, nextBefore: Long? = null)`: `nextBefore` es el `id` de fila que se pide para la
    página siguiente (`before`), o null si no hay más. **No se añade `id` a `AccessEntry`:** `carryOverAccessLog` y
    `terminatedSince` comparan entradas por contenido (C28) y el test de A04 compara entradas entre bases; un `id`
    las haría distintas.
  - `fun accessLogOf(db: Database, clinicId: Long, anchor: AccessLogAnchor? = null, before: Long? = null, limit: Int? = null): AccessLog`.
    Lee `limit + 1` filas de la clínica con `id < before`, más nuevas primero; `nextBefore` = `id` de la última
    devuelta si había una más. `limit = null` = todas (la exportación). `intact = verifyAccessLog(db, clinicId, anchor?.latest(clinicId))`:
    solo el tramo desde el checkpoint de esa clínica; el resto lo verificó el checkpoint y queda en su `intact`.
    Quita el `ponytail:` de paginar que dejó A03 en `accessLogOf`.
  - Ruta: `GET /clinics/{id}/access-log?before=<id>&limit=<1..500>` (por defecto 200). Un `limit` fuera de rango se
    ajusta al borde; un `before` o `limit` que no es número da 400. Sigue siendo solo del administrador (404 si no).
  - `PatientService(private val db: Database, private val anchor: AccessLogAnchor? = null)` y
    `fun accessLog(clinicId: Long, before: Long?, limit: Int): AccessLog`.
  - `ExportService.export`: `accessLogOf(db, id, anchor)` sin `limit`, así `bitacora.json` lleva todas las líneas.
  - `ClinicApi.accessLog(token: String, clinicId: Long, before: Long? = null): ApiResult<AccessLog>`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun pagesComeNewestFirstWithACursor() = testApplication {
    // admin opens 5 patients 1700000001..05, in that order → 5 READ lines (+ creation lines)
    val first = admin.get("/clinics/$id/access-log?limit=2").body<AccessLog>()
    assertEquals(listOf("1700000005", "1700000004"), first.entries.map { it.document })
    val second = admin.get("/clinics/$id/access-log?limit=2&before=${first.nextBefore}").body<AccessLog>()
    assertEquals(listOf("1700000003", "1700000002"), second.entries.map { it.document })
    assertEquals(HttpStatusCode.BadRequest, admin.get("/clinics/$id/access-log?before=abc").status)
    assertNull(admin.get("/clinics/$id/access-log?limit=500").body<AccessLog>().nextBefore)
}

@Test fun aBrokenCheckpointKeepsTheClinicMarkedNotIntact() {
    // anchor file whose last line for clinic 1 ends in ";broken;<valid mac>" → accessLogOf(db, 1, anchor).intact == false
    // even if the tail verifies; clinic 2 (ok checkpoint) stays intact
}
```

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew :server:test --tests "com.luminesway.infinityclinic.AccessLogTest"`
Expected: FAIL.

- [ ] **Step 3: Implement `accessLogOf` with paging, the route parameters, the export call and the client call.**
- [ ] **Step 4: Run the server tests.** `./gradlew :server:test`. Expected: PASS (`ExportTest` incluido).
- [ ] **Step 5: Impeccable: contexto.**
  `C:/Users/jonas/.claude/skills/impeccable/scripts/impeccable context --target app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/clinics/AccessLogUi.kt`.
  Superficie existente, modo Operate.
- [ ] **Step 6: Lee `C:/Users/jonas/.claude/skills/impeccable/reference/craft-floor.md`.**
- [ ] **Step 7: UI.** `AccessLogSection` carga la primera página. Al final de la lista hay un botón «Cargar más»
  mientras `nextBefore != null`, que añade la página siguiente y muestra que está cargando en el mismo botón.
  Antes de escribirlo, mira si `ui/Pagination` sirve. Si sirve, úsalo. El aviso de «bitácora alterada» sigue
  leyendo `intact` (de la primera página). Textos nuevos en `values/strings.xml` y `values-en/strings.xml`.
- [ ] **Step 8: Impeccable: revisión.** `impeccable critique` + `impeccable audit` (`audit.native.md`) sobre
  `AccessLogUi.kt`, después `polish`. Haz capturas con más de 200 líneas, en claro y oscuro.
- [ ] **Step 9: Run the global verification command. Expected: BUILD SUCCESSFUL.**
- [ ] **Step 10: Commit**

```bash
git commit -am "Access log is verified per clinic from its latest checkpoint and served in pages (F6, R-22)"
```

---

### Task 4: Exportación R-33 con la cadena v3 y sus anclas

**Files:**
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/audit/AccessLogStore.kt` (`accessChainOf`, A03)
- Modify: `server/src/main/kotlin/com/luminesway/infinityclinic/clinics/ExportRoutes.kt` (`export`, `README`)
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/ExportTest.kt`

**Interfaces:**
- Consumes: A03 (`accessChainOf`, `bitacora-cadena.json`, su test en `ExportTest`); Tasks 1–2.
- Produces:
  - `accessChainOf(clinicId)`: filas `hashVersion neq LEGACY` (v2 **y** v3) de la clínica en orden de `id`. Las v1
    siguen fuera (su cadena mezcla clínicas).
  - En `export`: `"bitacora-anclas.json" to json.encodeToString(anchor?.all(id).orEmpty())`.
  - Párrafo del `README` (`LEEME.txt`) que sustituye al de A03: las líneas versión 2 llevan `hash` = SHA-256 de los
    campos unidos con U+0000 y se pueden recalcular; las versión 3 llevan un HMAC-SHA256 con una clave del servidor
    propia de la clínica: sin ella se comprueba que cada `prevHash` sea el `hash` anterior (desde vacío), no el
    contenido; el servidor las verificó al exportar (`intact` de `bitacora.json`); `bitacora-anclas.json` son los
    puntos de control firmados; la clave de la clínica la puede pedir un perito, o la clínica una vez terminada, al
    operador del servicio.
  - El test de A03 en `ExportTest` pasa de `it.version == 2` a `it.version in 2..3`.

- [ ] **Step 1: Write the failing test** (junto al de A03 en `ExportTest`)

```kotlin
/** R-33, R-22 (F6): the export carries the whole keyed chain and its anchors; content checks need the clinic key. */
@Test fun exportCarriesTheWholeKeyedChainAndItsAnchors() {
    // server with setAccessLogKey(db, key) and an AccessLogAnchor; clinic with > 200 log lines; anchor.write(db, clinic.id); export
    val chain = Json.decodeFromString<List<AccessLogLine>>(files.getValue("bitacora-cadena.json"))
    val log = Json.decodeFromString<AccessLog>(files.getValue("bitacora.json"))
    assertTrue(log.entries.size > 200 && log.intact)                            // not cut by paging
    assertTrue(chain.all { it.version == 3 } && chainIntact(chain))             // links only, without the key
    val tampered = chain.mapIndexed { i, l -> if (i == 0) l.copy(entry = l.entry.copy(email = "x@y.z")) else l }
    assertTrue(chainIntact(tampered))                                           // the tension: links can't see it
    assertFalse(chainIntact(tampered, key = clinicKey(key, clinic.id)))         // the clinic key does
    val anchors = Json.decodeFromString<List<Checkpoint>>(files.getValue("bitacora-anclas.json"))
    assertTrue(anchors.isNotEmpty() && anchors.all { it.clinicId == clinic.id && it.mac.length == 64 })
}
```

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :server:test --tests "*ExportTest*"`
Expected: FAIL: `chain.all { it.version == 3 }` (A03 solo exporta v2) o falta `bitacora-anclas.json`.

- [ ] **Step 3: Implement** `accessChainOf` con v3, `bitacora-anclas.json` y el párrafo del `README`.
- [ ] **Step 4: Run the tests.** `./gradlew :server:test`. Expected: PASS (si A04 está, `exportCarriesImportedLines` también).
- [ ] **Step 5: Commit**

```bash
git commit -am "Clinic export carries its keyed access-log chain and signed checkpoints (F6, R-33, R-22)"
```

---

### Task 5: Las lecturas en bloque dejan línea con clave (F1 Tarea 5 y A02) y documentación

F1 Tarea 5 registra una línea `LIST` por cada `GET /clinics/{id}/patients` y una `SYNC_PULL` con `document = ""`
para `?full=1`. A02 registra, para los listados clínicos que pide la sync (`X-Sync-Pull: 1`), una `SYNC_PULL` por
cuenta, clínica, paciente y día (`logSyncPull`). Esta tarea no cambia nada de eso: fija con tests que esas líneas
van a la cadena v3 de su clínica y que la deduplicación de A02 no rompe la cadena.

**Files:**
- Test: `server/src/test/kotlin/com/luminesway/infinityclinic/AccessLogTest.kt`
- Modify: `docs/operacion/incidentes.md`

- [ ] **Step 1: Write the tests**

```kotlin
/** R-22 (F1 + F6): listing the patients leaves a keyed LIST line of that clinic. */
@Test fun listingPatientsLeavesAKeyedLine() = testApplication {
    // module(db, accessLogKey = key); admin GET /clinics/$id/patients
    val log = admin.get("/clinics/$id/access-log").body<AccessLog>()
    assertEquals(AccessAction.LIST, log.entries.first().action)
    assertEquals("", log.entries.first().document)
    assertTrue(log.intact)
    assertEquals(3, transaction(db) { AccessLogTable.selectAll().orderBy(AccessLogTable.id, SortOrder.DESC).first()[AccessLogTable.hashVersion] })
}

/** R-22 (A02 + F6): the sync's daily SYNC_PULL is keyed and deduplicated without breaking the chain. */
@Test fun syncPullsAreKeyedAndOncePerPatientAndDay() {
    val db = testDatabase(); setAccessLogKey(db, key)
    transaction(db) { repeat(2) { logSyncPull("doc@clinica.com", 1, "1700000001", at = 1_765_300_000_000) } }
    val rows = transaction(db) { AccessLogTable.selectAll().toList() }
    assertEquals(listOf("SYNC_PULL" to 3), rows.map { it[AccessLogTable.action] to it[AccessLogTable.hashVersion] })
    assertTrue(verifyAccessLog(db, 1))
}
```

Si F1 Tarea 5 no está integrada, marca el primero `@Ignore("needs F1 LIST")`; si A02 no lo está, el segundo
`@Ignore("needs A02")`. Apúntalo en el cierre de la fase.

- [ ] **Step 2: Run them.** `./gradlew :server:test --tests "*AccessLogTest*"`. Expected: PASS (o ignorados).
- [ ] **Step 3: Documenta la operación.** En `docs/operacion/incidentes.md` (no es `docs/legal`: se puede editar):
  - en «revocar o rotar»: `ACCESS_LOG_KEY` no se rota sin una versión 4 de la cadena; perderla deja las v3 sin
    verificar (incidente R-25);
  - `ACCESS_LOG_ANCHOR_DIR` en otro volumen que la base, incluido en los respaldos; en el escritorio es
    `anchor/` junto a `clinic.db`;
  - `access_log_verified{clinic} == 0` (A12) o una línea `broken` en el ancla → procedimiento R-25;
  - entrega de la subclave de una clínica (`clinicKey`) a un perito o a la clínica terminada: quién la autoriza y
    cómo se calcula sin sacar la clave maestra del servidor (**sin verificar** el procedimiento con el abogado,
    pregunta 9 de A00).
- [ ] **Step 4: Commit**

```bash
git commit -am "Bulk reads are logged in the keyed chain; key, anchor and clinic key documented for operators (F6, R-22)"
```

---

## Cambios en otras tareas (para el coordinador; F6 no los edita)

- **A04:** su Decisión 4 ya prevé v3 («solo comprueba el enlace»). Falta: la génesis por nodo debe filtrar
  `originVersion neq LEGACY` (no `eq PER_CLINIC`) y decir que las líneas importadas se re-firman como v3 con la clave
  del central. Si A04 entra antes que F6, lo hace la Task 1 Step 5.
- **A12:** su Paso 8 crea `verifyAccessLogs` con un `scheduleJob` solo en el central. Con F6 la función acepta el
  ancla, corre también en el escritorio y es el único job de verificación (no dos).
- **A14:** `importForeign`, con la DEK A ya desenvuelta y antes del `PRAGMA rekey`, debe verificar la bitácora del
  respaldo con `deriveAccessLogKey(A)` (cada clínica) y dejar el resultado para `restorePending`, que llama a
  `AccessLogAnchor.writeAsIs` en lugar de `write(fromStart = true)`. Sin eso, tras restaurar en otro equipo las
  clínicas con v3 salen no íntegras. Añadir a su test `aBackupOpensOnAnotherComputerWithThePhraseOnly` un
  `verifyAccessLog(…, clinicId, anchor.latest(clinicId))` true. Ojo: su aserción actual `verifyAccessLog(connectDatabase(target, keyB))`
  fallará con v3 (la clave derivada es la de B).
- **A07:** `centralDb` y `accessLogKey` comparten el `try` de `main()`. A12 dice que sin claves de bitácora el
  servidor no arranca «(F2/A07, ConfigError)»: lo implementa esta fase (Task 1), no F2 ni A07.
- **A03:** su «Impacto en F6» habla de `access_log_head` con `last_id`; la tabla real de A03 solo tiene
  `clinic_id, last_hash` y F6 no necesita más (`last_id` sale de la última fila de la clínica).

## Cierre de la fase

- [ ] Run the global verification command (índice) y, con Postgres, `CLINIC_TEST_PG_URL=… ./gradlew :server:test`.
  Expected: BUILD SUCCESSFUL.
- [ ] Dile al usuario:
  1. el ancla vive en la misma máquina o volumen; el ancla externa de verdad (mandar el checkpoint por correo al
     operador) llega con F13 (C05);
  2. rotar `ACCESS_LOG_KEY` exige una versión nueva de la cadena, y perderla deja las v3 sin verificar;
  3. la exportación solo permite a la clínica comprobar la continuidad de las v3; el contenido, con la subclave que
     entrega el operador (Decisión 5);
  4. qué tests quedaron `@Ignore` (F1, A02) y que A14 necesita el cambio de «Cambios en otras tareas».
