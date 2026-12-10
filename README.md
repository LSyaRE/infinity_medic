# Infinity Clinic

Multiplatform application for managing a **general health clinic**: patients, doctors, appointments and medical
records, available on Android, iOS, Web and Desktop, backed by a central server.

> Status: early stage. This document describes the planned scope; features will be checked off as they are
> implemented.

## Goal

Centralize the day-to-day operation of a general medicine clinic:

- Patients can book and check their appointments from mobile or web.
- Reception manages doctors' schedules and patient registration.
- Doctors view and update medical records during the consultation.
- Administration has visibility into clinic activity.

## Users and roles

| Role          | What they can do                                                          |
|---------------|---------------------------------------------------------------------------|
| Patient       | Sign up, book/cancel appointments, view appointment and prescription history. |
| Receptionist  | Register patients, manage the schedule, check patients in on arrival.     |
| Doctor        | View the daily schedule, record consultations, diagnoses and prescriptions. |
| Administrator | Manage doctors, specialties, schedules and system users.                  |

## Functional modules

### 1. Patients
- Patient profile: personal data, ID document, contact info, emergency contact.
- Baseline medical data: blood type, allergies, chronic conditions, regular medication.
- Search by name or ID document.

### 2. Doctors and schedules ✅ (F8)
- Doctor registry with specialty (general medicine, pediatrics, gynecology, etc.).
- Working hours per day and consultation length.
- Schedule blocking (vacations, absences).

### 3. Appointments ✅ (F8)
- Booking based on the doctor's actual availability.
- States: `SCHEDULED` → `CONFIRMED` → `IN_PROGRESS` → `COMPLETED` (or `CANCELLED` / `NO_SHOW`).
- Rescheduling and cancellation with a reason.
- Daily/weekly schedule view per doctor.

### 4. Medical records
- Record of each consultation: reason for visit, vital signs (blood pressure, temperature, weight, height),
  physical exam, diagnosis and treatment plan.
- Prescriptions linked to the consultation.
- Lab and imaging test orders.
- Chronological history per patient (read-only for the patient, editable only by the treating doctor).

### 5. Administration
- User and role management.
- Specialty catalog.
- Basic reports: appointments per day, per doctor, no-show rate.

## Non-functional requirements

- **Privacy and security:** health data is sensitive. Mandatory authentication, role-based access control,
  encrypted communication (HTTPS) and an audit log of who views or modifies a medical record.
- **Multiplatform availability:** the same logic and shared UI across all platforms.
- **Traceability:** recorded consultations are never deleted; corrections are versioned.

Figures (scale, latency, availability, RPO/RTO, size at 15 years): [docs/operacion/requisitos-no-funcionales.md](docs/operacion/requisitos-no-funcionales.md).

## MVP scope

1. Login with roles.
2. Patient registration and search.
3. Doctor and schedule management.
4. Appointment booking and cancellation.
5. Basic consultation record (reason, vital signs, diagnosis, prescription).

Out of MVP: billing, telemedicine, push/SMS notifications, lab integrations.

## Architecture

**Kotlin Multiplatform** project with **Compose Multiplatform** for the UI and **Ktor** for the server.

```
Clients (Android · iOS · Web · Desktop)  ──HTTP/JSON──▶  Ktor server  ──▶  Database
            └── app/shared (UI + logic) ──┐                    │
                                          └── core (shared models and rules) ◀──┘
```

| Module                                          | Responsibility                                                                  |
|-------------------------------------------------|---------------------------------------------------------------------------------|
| [`core`](./core/src/commonMain/kotlin)          | Domain models (PatientSummary, Clinic and Member, Consultation, Prescription, Appointment, ProfessionalSchedule) and rules shared between clients and server. |
| [`app/shared`](./app/shared/src)                | Compose Multiplatform UI and presentation logic shared by all apps.             |
| [`app/androidApp`](./app/androidApp)            | Android entry point.                                                            |
| [`app/iosApp`](./app/iosApp/iosApp)             | iOS entry point (Xcode / SwiftUI).                                              |
| [`app/desktopApp`](./app/desktopApp)            | Desktop (JVM) entry point.                                                      |
| [`app/webApp`](./app/webApp)                    | Web entry point (Wasm / JS).                                                    |
| [`server`](./server/src/main/kotlin)            | Ktor REST API: authentication, appointments, patients, medical records.         |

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
- Users are stored in the database; **sessions live in memory**, so restarting the server signs everyone out.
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

Stored in **SQLite** through **Exposed** ([`server/.../Database.kt`](./server/src/main/kotlin/com/luminesway/infinityclinic/Database.kt)).
Editing a patient (`PUT /clinics/{id}/patients/{document}`) keeps the replaced version in `patient_versions`,
with who replaced it and when (R-12, R-11).

The file is `./clinic.db` (override with the `CLINIC_DB` environment variable); tables are created on startup.
`*.db` is git-ignored: it holds health data. The central server's file is not encrypted by the app: its encryption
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
- **Limitations:** no migrations yet (tables are only created if missing); no paging, no delete endpoints.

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
      there (profile, owned clinics with branches and team, patients) on *Sync now* and every 5 minutes, then brings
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
