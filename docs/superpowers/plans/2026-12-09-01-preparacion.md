# F0 · Preparación Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Dejar listo lo que todas las fases siguientes dan por hecho: el `PRODUCT.md` que exige impeccable, un
ayudante de tests compartido en el servidor y un repositorio limpio.

**Architecture:** No cambia el comportamiento del producto. Se agrega `PRODUCT.md` en la raíz (lo escribe
`impeccable init` junto con el usuario). Las 8 copias de `signUp` de los tests del servidor se juntan en
`TestClients.kt`. Se ajusta `.gitignore`.

**Tech Stack:** Kotlin, Ktor `testApplication`, kotlin.test, impeccable.

**Spec:** [00-indice](2026-12-09-00-indice.md) (análisis del 2026-12-09) · `CLAUDE.md` (regla de las 3 copias).

## Global Constraints

- Todas las de [00-indice § Global Constraints](2026-12-09-00-indice.md#global-constraints-valen-en-todas-las-fases).
- Esta fase no cambia código de producción. Si algún test deja de pasar, es un error de la refactorización:
  no cambies las aserciones.

## Review Focus

1. **Un test usaba un `signUp` con otro cuerpo** (otra contraseña, sin `defaultRequest`). Esperado: el
   ayudante compartido se comporta igual que las copias. El test de la Tarea 2 lo fija comparando
   `GET /auth/me` y la contraseña `secreto123`.
2. **`PatientTest` e `IncidentTest` usan ayudantes con otra firma** (`Api`, `HttpClient.signUp`). Esperado: se
   quedan como están. La Tarea 2 solo reemplaza las 8 copias idénticas, y el paso 4 lo comprueba con `grep`.
3. **`PRODUCT.md` inventa datos del producto.** Esperado: solo lleva lo que el usuario respondió. La Tarea 1
   termina con un paso de revisión del usuario.
4. **Se versiona por error un archivo local** (`.mcp.json`, `.claude/settings.local.json`). Esperado:
   `git status` no los muestra. Lo comprueba la Tarea 3.
5. **El ayudante cambia el orden de las peticiones** y rompe los tests que cuentan líneas de bitácora.
   Esperado: el mismo número de peticiones por llamada (1 `register`). Se cubre corriendo `AccessLogTest`
   entero en la Tarea 2.

---

### Task 1: `PRODUCT.md` con impeccable init

**Files:**
- Create: `PRODUCT.md` (raíz)

**Interfaces:**
- Produces: `PRODUCT.md`, que leen todas las tareas de UI (`impeccable context`).

- [ ] **Step 1: Cargar impeccable y su referencia de init**

Run: `C:/Users/jonas/.claude/skills/impeccable/scripts/impeccable context`
Expected: `NO_PRODUCT_MD` / `BUILD_INIT_REQUIRED`. Después lee
`C:/Users/jonas/.claude/skills/impeccable/reference/init.md` y síguelo.

- [ ] **Step 2: Entrevista con el usuario** (no inventes respuestas)

Datos que hay que obtener, partiendo de lo que ya existe:
- Usuarios: personal de clínicas generales de Ecuador (médicos, odontología, enfermería, recepción, administración).
- Escenas reales de uso: consultorio con el paciente delante, recepción con cola de gente, escritorio sin red.
- Plataformas: escritorio (principal, Windows), web, Android e iOS.
- Tono: «clinical serene» (ver `DESIGN.md`).
- Anti-referencias.
- Restricciones legales que afectan a la UI: R-08 (nombre oculto), R-21 (la recepción no ve lo clínico),
  R-46 (nada clínico en avisos).

- [ ] **Step 3: Escribir `PRODUCT.md`** con el formato que indica `init.md`. Contiene la verdad del producto, no
decisiones visuales (esas viven en `DESIGN.md`).

- [ ] **Step 4: Verificar que impeccable lo lee**

Run: `C:/Users/jonas/.claude/skills/impeccable/scripts/impeccable context --target app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/MainScreen.kt`
Expected: ya no aparece `NO_PRODUCT_MD`. Si aparece `CONTEXT_STALE`, se informa al usuario y no se corrige.

- [ ] **Step 5: El usuario revisa `PRODUCT.md`.** Se espera un «ok» explícito antes del commit.

- [ ] **Step 6: Commit**

```bash
git add PRODUCT.md
git commit -m "Product context for design work: PRODUCT.md (F0)"
```

### Task 2: Ayudante compartido de tests del servidor

**Files:**
- Create: `server/src/test/kotlin/com/luminesway/infinityclinic/TestClients.kt`
- Create: `server/src/test/kotlin/com/luminesway/infinityclinic/TestClientsTest.kt`
- Modify (quitar el `signUp` privado y usar el compartido): `AccessLogTest.kt:35`, `ConsentTest.kt:51`,
  `ConsultationTest.kt:31`, `ExportTest.kt:50`, `HistoryPdfTest.kt:32`, `PatientVersionsTest.kt:31`,
  `PrescriptionRoutesTest.kt:42` (y su `json` de la línea 54), `RestCertificateTest.kt:55`

**Interfaces:**
- Produces (las usan F1–F13 en todos sus tests de servidor):
  - `const val TEST_PASSWORD = "secreto123"`
  - `fun ApplicationTestBuilder.jsonClient(): HttpClient`: cliente con `ContentNegotiation { json() }`.
  - `suspend fun ApplicationTestBuilder.signUp(email: String): HttpClient`: registra con `TEST_PASSWORD` y devuelve
    un cliente JSON con `defaultRequest { bearerAuth(token) }`.
  - `suspend fun HttpClient.postJson(url: String, body: Any): HttpResponse`
  - `suspend fun HttpClient.putJson(url: String, body: Any): HttpResponse`

- [ ] **Step 1: Escribir el test que falla** (`TestClientsTest.kt`)

```kotlin
class TestClientsTest {
    @Test
    fun signUpGivesAnAuthenticatedJsonClient() = testApplication {
        application { module(testDatabase()) }
        val ana = signUp("ana@clinica.com")
        assertEquals(UserResponse("ana@clinica.com"), ana.get("/auth/me").body<UserResponse>())
        val login = jsonClient().postJson("/auth/login", Credentials("ana@clinica.com", TEST_PASSWORD))
        assertEquals(HttpStatusCode.OK, login.status)
    }

    @Test
    fun postJsonSendsJson() = testApplication {
        application { module(testDatabase()) }
        val ana = signUp("ana@clinica.com")
        val created = ana.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        assertEquals(HttpStatusCode.Created, created.status)
    }
}
```

- [ ] **Step 2: Correrlo y ver que falla**

Run: `./gradlew :server:test --tests "com.luminesway.infinityclinic.TestClientsTest"`
Expected: FAIL al compilar (`Unresolved reference: postJson` / `TEST_PASSWORD`).

- [ ] **Step 3: Implementar `TestClients.kt`** con las firmas de *Interfaces*. El cuerpo de `signUp` es el de
`PrescriptionRoutesTest.kt:42-52`, con `TEST_PASSWORD` en lugar del literal.

- [ ] **Step 4: Reemplazar las 8 copias.** Borra cada `signUp` privado y los imports que queden sin usar. En
`PrescriptionRoutesTest`, cambia las llamadas `json(...)` por `postJson(...)`. No toques el `signUp(): Api` de
`PatientTest` ni el `HttpClient.signUp` de `IncidentTest`: tienen otra firma.

Comprobar: `grep -rn "private suspend fun ApplicationTestBuilder.signUp" server/src/test`
Expected: solo `PatientTest.kt`.

- [ ] **Step 5: Correr todos los tests del servidor**

Run: `./gradlew :server:test`
Expected: `BUILD SUCCESSFUL`, con los mismos tests que antes más 2.

- [ ] **Step 6: Commit**

```bash
git add server/src/test
git commit -m "Server tests share one signUp helper (F0)"
```

### Task 3: Higiene del repositorio

**Files:**
- Modify: `.gitignore`

- [ ] **Step 1: Añadir al final de `.gitignore`**, con su comentario:

```
# Local tools: per-machine configuration, never versioned
.mcp.json
.claude/settings.local.json
```

- [ ] **Step 2: Comprobar**

Run: `git status --short`
Expected: `.mcp.json` ya no aparece; solo `.gitignore` modificado.

- [ ] **Step 3: Nombre de la rama principal.** El repo tiene `master` y no `main`. Pregunta al usuario si quiere
renombrarla. Si no responde, se queda `master`, que es la que usa el índice.

- [ ] **Step 4: Correr la verificación global** (comando del índice). Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 5: Commit**

```bash
git add .gitignore
git commit -m "Ignore local tool configuration (F0)"
```
