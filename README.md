# Infinity Clinic

Multiplatform application for managing a **general health clinic** in Ecuador: patients, consultations and
medical records, available on Android, iOS, Web and Desktop, backed by a central server. It is clinical software
under Ecuadorian regulation: the requirements (`R-xx`) are in [`docs/legal/`](docs/legal/README.md).

## Status

| Module | Status | Where |
|---|---|---|
| Patients (identification, clinical data apart, versions, document correction) | Built | `core/.../patients`, `server/.../patients`, `app/.../patients` |
| Consultations (CIE-10 diagnoses, corrections as new versions, transcribed from paper) | Built | `consultations/` |
| Prescriptions, rest certificates, informed consents | Built | `consultations/` |
| PDF (history, prescription, certificate) and electronic signature (PAdES) | Built | `server/.../pdf`, `app/shared/src/jvmMain/.../PdfSigner.kt` |
| Clinics, branches, team and roles (R-21) | Built | `clinics/` |
| Access log (signed chain per clinic, R-22) | Built | `audit/` |
| Desktop backups and recovery phrase | Built | `server/.../LocalBackups.kt`, `RecoveryKey.kt` |
| Desktop ↔ central sync | Built | `app/shared/.../sync/` |
| Clinic export and termination (R-33) | Built | `clinics/ExportRoutes.kt` |
| Data-breach notices (R-25) | Built | `incidents/` |
| Appointments and schedule (agenda, schedules, specialties) | Built (F8) | `agenda/`, `app/.../agenda/` |
| Full patient record: personal data, baseline, prescriptions, lab and imaging orders (forms 010/012) with their result, appointments | Built (F9) | `app/.../patients`, `consultations/ExamOrder*` |
| Dashboard and basic reports (per day, per professional, no-show rate, CSV) | Built (F10) | `reports/`, `app/.../dashboard/` |

Out of scope for now: billing, telemedicine, push/SMS notifications, lab integrations.

## Users and roles

Each clinic has one **administrator** (who created it), **branch heads** and **workers** (`Role` in `core`). Each
member also has a **staff type** (medicine, nursing, reception, administration…): only the health chain sees
clinical data (R-21). Patients don't sign in.

## Non-functional requirements

- **Privacy and security:** health data is sensitive. Mandatory authentication, role-based access control,
  encrypted communication (HTTPS) and an audit log of who views or modifies a medical record.
- **Multiplatform availability:** the same logic and shared UI across all platforms.
- **Traceability:** recorded consultations are never deleted; corrections are versioned.

Figures (scale, latency, availability, RPO/RTO, size at 15 years): [docs/operacion/requisitos-no-funcionales.md](docs/operacion/requisitos-no-funcionales.md).

## Architecture

**Kotlin Multiplatform** project with **Compose Multiplatform** for the UI and **Ktor** for the server.

```
Clients (Android · iOS · Web · Desktop)  ──HTTP/JSON──▶  Ktor server  ──▶  Database
            └── app/shared (UI + logic) ──┐                    │
                                          └── core (shared models and rules) ◀──┘
```

| Module                                          | Responsibility                                                                  |
|-------------------------------------------------|---------------------------------------------------------------------------------|
| [`core`](./core/src/commonMain/kotlin)          | Domain models (Patient, Clinic, Consultation, Prescription, Appointment…) and validation shared between clients and server. |
| [`app/shared`](./app/shared/src)                | Compose Multiplatform UI and presentation logic shared by all apps.             |
| [`app/androidApp`](./app/androidApp)            | Android entry point.                                                            |
| [`app/iosApp`](./app/iosApp/iosApp)             | iOS entry point (Xcode / SwiftUI).                                              |
| [`app/desktopApp`](./app/desktopApp)            | Desktop (JVM) entry point.                                                      |
| [`app/webApp`](./app/webApp)                    | Web entry point (Wasm / JS).                                                    |
| [`server`](./server/src/main/kotlin)            | Ktor REST API: authentication, clinics and team, patients, medical records, sync, access log.         |

Inside `app/shared/src`, `commonMain` holds the common code, and the `androidMain`, `iosMain`, `jvmMain`, `jsMain`
and `wasmJsMain` folders hold platform-specific code.

Base package: `com.luminesway.infinityclinic`.

### API compatibility and app version

Every app sends its version (`clinic.version` in `gradle.properties`, `APP_VERSION` in `core`) in the
`X-Client-Version` header; the server answers **426 Upgrade Required** below `MIN_CLIENT_VERSION`
([`core/.../Version.kt`](./core/src/commonMain/kotlin/com/luminesway/infinityclinic/Version.kt)) and the app asks to
be updated. `GET /health` reports the server's version.

- Within a major version, only additive changes: new fields **with a default value**, new endpoints. Both sides skip
  unknown JSON keys (`WireJson`), so an older peer ignores what it doesn't know.
- Raise `MIN_CLIENT_VERSION` when every client must understand a change: a new required field, a check sync must not
  skip, or a new field an older app's `PUT` would reset to null.
- Deploy the **central server first**, then the clients. Bump `clinic.version` on every release.

## Authentication

Email + password, implemented in [`server/.../auth`](./server/src/main/kotlin/com/luminesway/infinityclinic/auth)
with shared models and validation in [`core/.../auth`](./core/src/commonMain/kotlin/com/luminesway/infinityclinic/auth).

| Endpoint              | Description                                                        |
|-----------------------|--------------------------------------------------------------------|
| `POST /auth/register` | `{email, password}` → `201` with `{token, email}`; `409` if taken. |
| `POST /auth/login`    | `{email, password}` → `200` with `{token, email}`; `401` if wrong. |
| `GET /auth/me`        | Requires `Authorization: Bearer <token>`.                          |
| `POST /auth/logout`   | Invalidates the token.                                             |
| `GET /auth/profile` / `PUT /auth/profile` | The signed-in person's profile `{email, name, phone, title, acessRegistration, photo, cedula, profession, specialty}` (all but e-mail optional; photo Base64 PNG/JPEG ≤ 1 MB; cédula checked with modulo 10; profession one of `MEDICINE`, `DENTISTRY`, `OBSTETRICS`, `NURSING`, `PSYCHOLOGY`, `OTHER`). `PUT` → `200` with what was stored, `400` if invalid; the e-mail can't change. |
| `POST /auth/password` | `{current, new}` → `200` and the account's other sessions end; `403` wrong current password, `400` new one too short. |
| `POST /auth/delete-account` | `{password}` → `200`: closes the account and ends its sessions; `403` if the password is wrong. |

- Passwords are never stored in plain text: they are hashed with **PBKDF2-HMAC-SHA256** (600,000 iterations,
  random salt per password) and compared in constant time.
- Passwords must be at least 8 characters; emails are stored lowercased.
- Users and sessions are stored in the database (the `sessions` table keeps a hash of each token), so a restart
  signs no one out. Revoking: [`docs/operacion/incidentes.md`](./docs/operacion/incidentes.md), step 2.
- **HTTPS (R-23):** the server speaks plain HTTP on port `9090`; in production put it behind a reverse proxy
  that terminates TLS (Caddy, nginx, a cloud load balancer) and expose only the `https://` address. The apps
  refuse any `http://` server that isn't this computer (`localhost`, `127.0.0.1`) or the Android emulator's
  `10.0.2.2`: Settings › Server won't save it and sync stops with an error.
- During development the apps point to `http://localhost:9090` (`http://10.0.2.2:9090` on the Android emulator).
  Start the server first with `./gradlew :server:run`.
- The server listens on the `PORT` environment variable, or 9090 if it isn't set. The desktop app always uses 9090,
  so to **try sync on one computer** run a central server on another port and database:
  `PORT=9091 CLINIC_DB=central.db ./gradlew :server:run`, then in the desktop app go to
  *Settings › Server* → `http://127.0.0.1:9091`.
- **Test account (development only):** `demo@clinica.com` / `demo12345`. Created on startup when the server runs
  in development mode (`./gradlew :server:run` or IntelliJ with `-Dio.ktor.development=true`), never otherwise.
- **Closing an account** ends its sessions at once. Signing in again within **365 days** (`ACCOUNT_RETENTION_DAYS`)
  reopens it with everything (`restored: true` in the login response); otherwise the account (credentials, profile and
  its places in other clinics) is erased, which frees the e-mail. Its clinics, branches and patients are **kept**
  (R-31): they are soft-deleted and handed to a `purged:<id>` owner no one can sign in as, with the old e-mail in
  `former_owner_email`, so whoever registers that e-mail later doesn't inherit them.
  The server checks at start-up and once a day (`purgeClosedAccounts`).

## Clinics and patients

Stored through **Exposed**: **PostgreSQL** on the central server (`CLINIC_DB_URL`, see
[`docs/operacion/despliegue.md`](./docs/operacion/despliegue.md)), encrypted **SQLite** on the desktop ([`server/.../Database.kt`](./server/src/main/kotlin/com/luminesway/infinityclinic/Database.kt)).
Editing a patient (`PUT /clinics/{id}/patients/{document}`) keeps the replaced version in `patient_versions`,
with who replaced it and when (R-12, R-11).

The schema is created by **Flyway** migrations (`server/src/main/resources/db/migration/{postgres,sqlite}`). Without
`CLINIC_DB_URL` the server uses the SQLite file `./clinic.db` (override with `CLINIC_DB`). `*.db` is git-ignored: it holds health data. The central server's file is not encrypted by the app: its encryption
at rest is the hosting disk's (R-23); only the desktop's local database is encrypted (see *Desktop* below). Models and validation, shared by the app and the server:
[`core/.../clinics/Clinic.kt`](./core/src/commonMain/kotlin/com/luminesway/infinityclinic/clinics/Clinic.kt) and
[`core/.../patients/Patient.kt`](./core/src/commonMain/kotlin/com/luminesway/infinityclinic/patients/Patient.kt).

| Endpoint                      | Description                                                                          |
|-------------------------------|--------------------------------------------------------------------------------------|
| `GET /clinics`                | The account's clinics, oldest first. Empty for a new account.                        |
| `POST /clinics`               | `{name, logo?, sharePatients, taxId?, phone?, email?, branches?}` → `201` with the clinic; `400` with error codes. |
| `PUT /clinics/{id}`           | Same body; updates it and returns it as stored. `404` if it isn't the account's.     |
| `DELETE /clinics/{id}`        | **Logical delete** → `200` with the clinic as it was. It leaves every list, with its branches and patients (shared ones too), but nothing is erased. |
| `POST /clinics/{id}/restore`  | Undoes the delete → `200` with the clinic; `404` if it isn't deleted or isn't the account's. |
| `GET /clinics/{id}/members`   | The team: everyone for the administrator, their branch for a head; `403` for a worker. |
| `POST /clinics/{id}/members`  | `{email, role, branchId}` → `201`; `403` if the caller can't add that role there; `400` (`EMAIL_INVALID`, `IS_ADMIN`); `409` if already in the clinic. |
| `DELETE /clinics/{id}/members/{email}` | **Logical** removal → `200` with the member; `404` if the caller can't manage them. Adding the e-mail again brings them back. |
| `GET /clinics/{id}/patients`  | The clinic's patients, newest first (plus the shared pool, see below).               |
| `DELETE /clinics/{id}/patients/{document}` | **Logical delete** of a patient of that clinic (any role) → `200` with it; `404` otherwise. Its document stays taken. |
| `POST /clinics/{id}/patients/{document}/restore` | Undoes it → `200` with the patient. |
| `POST /clinics/{id}/patients` | Patient JSON → `201` with the stored (cleaned) patient; `400`; `409` if the document exists in that clinic. |

- Everything requires `Authorization: Bearer <token>`. Another account's clinic answers `404`, like one that
  doesn't exist.
- **Roles** (`Role` in core): the creator is the clinic's **ADMIN** (edits and deletes it, its branches and the
  whole team). A **BRANCH_HEAD** adds and removes the **WORKER**s of their own branch. Heads and workers work with
  every patient of the clinic and the patients they register are recorded in their branch; they can't edit the
  clinic. People are added **by e-mail**, before or after they register; `GET /clinics` lists the account's own
  clinics and those it was added to, each with its `role` and `myBranchId`.
- **Clinics** belong to the account that created them. `logo` is a PNG or JPEG in Base64, at most 1 MB (the app
  shrinks it to 256 px before uploading).
- **Patients** belong to one clinic; the same document may exist in two clinics. **Sharing is opt-in on both
  sides:** a clinic with `sharePatients` on sees the patients of the account's other clinics that also have it on.
- Required patient fields: name, ID document, birth date (not in the future), biological sex. Everything else
  (contact, emergency contact, blood type, allergies, conditions, medication) is optional.
- **Branches** (sucursales): `branches: [{id?, name, address, city?, phone?}]` on the clinic; name and address
  required, names at most 80 characters and distinct. `taxId` (RUC), `phone` and `email` are the clinic's own,
  optional contact data (`taxId` is 13 digits, `TAX_ID_INVALID` otherwise). A branch without `id` is added, one with an `id` is renamed; branches are never removed (their patients
  point at them). Every branch sees all of the clinic's patients.
- When the clinic has branches, a new patient must carry the `branchId` of one of them (`400 BRANCH_REQUIRED`
  otherwise); the server returns it with `branchName`, so every patient shows where it was registered. Clinics
  without branches ignore `branchId`. Patients from before branches keep `branchId` null.
- Patients from before clinics existed are kept, untouched, in the `patients_before_clinics` table.
- The patient list pages with `offset` and `limit` (optional). Clinics, patients and members are deleted
  **logically** and can be restored; only terminating a clinic (R-33) erases it.

## Medications

- **Catalog:** each clinic has a medication catalog (generic name, concentration, form, route, unit, antimicrobial flag) seeded from the CNMB; everyone reads it, prescribers and the administrator add, edit and hide entries. Found under «Medicamentos» in the app.

## Operations

- [`docs/operacion/despliegue.md`](./docs/operacion/despliegue.md): deploy, update, back up and restore the central server.
- [`docs/operacion/monitorizacion.md`](./docs/operacion/monitorizacion.md): health checks, metrics and alerts.
- [`docs/operacion/incidentes.md`](./docs/operacion/incidentes.md): data-breach procedure (R-25).
- [`docs/operacion/contingencia.md`](./docs/operacion/contingencia.md): what clinics do when the system is down (R-26).
- [`docs/operacion/requisitos-no-funcionales.md`](./docs/operacion/requisitos-no-funcionales.md): scale, latency, availability, RPO/RTO.

## Agenda (F8)

- **Who has an agenda:** the clinic's administrator and team members whose staff type sees patients themselves
  (`StaffType.attendsPatients`: medicine, dentistry, psychology, obstetrics, nursing, social work). Specialties are
  a per-clinic catalog the administrator keeps (`/clinics/{id}/specialties`).
- **Schedules:** weekly ranges per day and branch, cut into slots (20 min by default), plus time off. Times are the
  branch's local time; "now" is computed in the branch's zone (Galápagos is UTC-6). Edited from the agenda's
  «Horarios»: the administrator anyone's, a branch head their branch's, a professional their own.
- **Appointments:** booked only on an exact free slot (`freeSlots` in `core/agenda`); a slot taken in the meantime
  answers 409. States `SCHEDULED → CONFIRMED → IN_PROGRESS → COMPLETED`, or `CANCELLED` (with a reason) / `NO_SHOW`
  (only after the start). Reschedule from `SCHEDULED`/`CONFIRMED`, back to `SCHEDULED`. Never deleted; every change is
  a row of `appointment_events` with who and when. The note is for reception and never clinical (R-21); the patient
  shows by `displayLabel` (R-08). Booking or moving one logs `SCHEDULE`, a patient's appointments `READ` (R-22).
  Reception and administration see and book their branch; health staff only their own agenda; only the
  appointment's professional starts and completes it.
- **Not synced** between the desktop and the central server: the agenda lives on the server the app points at.
- Exported in `citas.json` and `horarios.json` and erased with the clinic (R-33). No reminders to patients yet (R-46).

## Dashboard and reports (F10)

- **Inicio** shows, by role: today's appointments (a professional's own; reception's and administration's, their
  branch's), a card per branch whose ACESS permit expires within 30 days or already did (administrator, R-50), and
  the activity over a range (last 30 days by default, up to 366): new patients, consultations, appointments, no-show
  rate, appointments per day as bars with the same numbers in a table, and a table per professional.
- **Who sees the activity:** the administrator the whole clinic, a branch head their branch, a worker nothing
  (`GET /clinics/{id}/reports` answers 403). Consultations only reach the health chain (R-21). Each row counts on its
  branch's local day (Galápagos is UTC-6). No-show rate = no-shows / (completed + no-shows); «—» when nothing finished.
- **No patient data:** the report and its CSV carry counts and professionals only, never a document, a name or a
  diagnosis (R-21). «Descargar CSV» (`/reports.csv`, `;`-separated UTF-8 for Excel) logs an `EXPORT` of the whole
  clinic in the access log (R-22); viewing the dashboard logs nothing.

## Localization

The app supports **Spanish (default)** and **English**, using Compose Multiplatform resources:

- [`values/strings.xml`](./app/shared/src/commonMain/composeResources/values/strings.xml): Spanish, used as the fallback.
- [`values-en/strings.xml`](./app/shared/src/commonMain/composeResources/values-en/strings.xml): English.

The language follows the device/browser locale. Never hardcode UI text: add the key to both files and use
`stringResource(Res.string.<key>)`.

## Running the apps

Use the run configurations in your IDE or these commands:

- Android: `./gradlew :app:androidApp:assembleDebug`
- Desktop:
    - Hot reload: `./gradlew :app:desktopApp:hotRun --auto`
    - Standard run: `./gradlew :app:desktopApp:run`
    - Runs the server inside the app on `127.0.0.1:9090`, with its data in `%APPDATA%\InfinityClinic\clinic.db`
      (`~/.infinityclinic/clinic.db` on macOS/Linux). If the port is taken (e.g. `:server:run` is open), it uses
      that server instead.
    - That `clinic.db` is encrypted (R-23, SQLite3MultipleCiphers/ChaCha20 via `io.github.willena:sqlite-jdbc`) with a
      random 256-bit key made on first start and kept by the OS: DPAPI-protected `clinic.key` on Windows, the
      keychain on macOS, Secret Service (`secret-tool`) on Linux. Without a key store the app shows an error and
      doesn't start. A plain `clinic.db` from an older version is encrypted on the first start.
    - **Backups** (R-23): once a day on start, and from *Settings › Server › Backups*, the app copies `clinic.db` to
      `backups/clinic-<date>_<time>.db.enc` next to it, encrypted with the same key, and tests each copy (integrity
      check and patient count on a temporary restore); a failure shows a notice. The newest 30 are kept.
      *Restore* applies on the next start and first keeps the current database as `backups/before-restore-*.db.enc`.
      By hand, with the app closed: copy `clinic.db` aside, then copy the backup over `clinic.db`. It opens with the
      key from the OS store, and on another computer only with the recovery phrase (A14): *Create recovery phrase*
      writes `clinic.recovery` (the key wrapped with the phrase) next to `clinic.db` and in `backups/`; *Restore from
      another computer* re-encrypts a backup with this computer's key; without its key the app asks for the phrase on
      start. Code: `server/.../LocalBackups.kt`, `server/.../RecoveryKey.kt`.
    - *Settings › Server* sets the **sync server**: the app keeps working on this computer and uploads the data
      there (profile, owned clinics with branches and team, patients) on *Sync now* and every 5 minutes, comparing the
      full lists on both sides (not incremental), then brings
      down what was created there from another device. Something deleted on one side isn't brought back. The first
      time it asks for the account's password on that server (creating the account if it doesn't exist).
      A record changed on both sides becomes a conflict: a notice, then a dialog to pick each field's value.
      State per server and account: `sync-*.json` next to `clinic.db`. Code: `app/shared/.../sync/`.
      While the sync server doesn't answer, the header shows *Sin servidor central*. What to do when the system
      is down: [`docs/operacion/contingencia.md`](./docs/operacion/contingencia.md) (R-26).
    - **Electronic signature** (R-45): saving a PDF (history, prescription, rest certificate) first asks
      *¿Firmar el PDF?*. *Firmar y guardar* signs it on this computer with the professional's `.p12` and its
      password, as PAdES-B-B (`ETSI.CAdES.detached`, incremental, so the server's bytes are untouched); *Guardar sin
      firmar* saves it as it is. The certificate and password never go to the server; only the `.p12`'s path is
      remembered (Java user preferences). Code: `app/shared/src/jvmMain/.../PdfSigner.kt`, test `PdfSignerTest`.
      **Checking it in FirmaEC** (manual): install FirmaEC from <https://www.firmadigital.gob.ec>, open
      *Validar documento*, choose the signed PDF and run it. It must list one signature with the professional's
      name, *Firma válida* and the document *sin modificaciones*. A self-signed test certificate shows the
      signature as intact but the certificate as untrusted; use a certificate from an accredited entity (Banco
      Central, Security Data, etc.) for the real check. Adobe Reader's signature panel gives the same check.
    - On the other platforms *Settings › Server* is the server the app talks to.
- Server: `./gradlew :server:run`
- Web:
    - Wasm (faster, modern browsers): `./gradlew :app:webApp:wasmJsBrowserDevelopmentRun`
    - JS (supports older browsers): `./gradlew :app:webApp:jsBrowserDevelopmentRun`
- iOS: open [`app/iosApp`](./app/iosApp) in Xcode and run it from there.

## Running tests

- Android: `./gradlew :app:shared:testAndroidHostTest`
- Desktop: `./gradlew :app:shared:jvmTest`
- Server: `./gradlew :server:test`
- Web:
    - Wasm: `./gradlew :app:shared:wasmJsTest`
    - JS: `./gradlew :app:shared:jsTest`
- iOS: `./gradlew :app:shared:iosSimulatorArm64Test`

## References

- [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html)
- [Compose Multiplatform](https://kotlinlang.org/compose-multiplatform/)
- [Ktor](https://ktor.io/docs/)
