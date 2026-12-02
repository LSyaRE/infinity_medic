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

### 2. Doctors and schedules
- Doctor registry with specialty (general medicine, pediatrics, gynecology, etc.).
- Working hours per day and consultation length.
- Schedule blocking (vacations, absences).

### 3. Appointments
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
| [`core`](./core/src/commonMain/kotlin)          | Domain models (Patient, Doctor, Appointment, Consultation) and rules shared between clients and server. |
| [`app/shared`](./app/shared/src)                | Compose Multiplatform UI and presentation logic shared by all apps.             |
| [`app/androidApp`](./app/androidApp)            | Android entry point.                                                            |
| [`app/iosApp`](./app/iosApp/iosApp)             | iOS entry point (Xcode / SwiftUI).                                              |
| [`app/desktopApp`](./app/desktopApp)            | Desktop (JVM) entry point.                                                      |
| [`app/webApp`](./app/webApp)                    | Web entry point (Wasm / JS).                                                    |
| [`server`](./server/src/main/kotlin)            | Ktor REST API: authentication, appointments, patients, medical records.         |

Inside `app/shared/src`, `commonMain` holds the common code, and the `androidMain`, `iosMain`, `jvmMain`, `jsMain`
and `wasmJsMain` folders hold platform-specific code.

Base package: `com.luminesway.infinityclinic`.

## Authentication

Email + password, implemented in [`server/.../auth`](./server/src/main/kotlin/com/luminesway/infinityclinic/auth)
with shared models and validation in [`core/.../auth`](./core/src/commonMain/kotlin/com/luminesway/infinityclinic/auth).

| Endpoint              | Description                                                        |
|-----------------------|--------------------------------------------------------------------|
| `POST /auth/register` | `{email, password}` → `201` with `{token, email}`; `409` if taken. |
| `POST /auth/login`    | `{email, password}` → `200` with `{token, email}`; `401` if wrong. |
| `GET /auth/me`        | Requires `Authorization: Bearer <token>`.                          |
| `POST /auth/logout`   | Invalidates the token.                                             |

- Passwords are never stored in plain text: they are hashed with **PBKDF2-HMAC-SHA256** (600,000 iterations,
  random salt per password) and compared in constant time.
- Passwords must be at least 8 characters; emails are stored lowercased.
- **Current limitation:** users and sessions live in memory and are lost when the server restarts, until a
  database is added. Use HTTPS in production.
- During development the apps point to `http://localhost:8080` (`http://10.0.2.2:8080` on the Android emulator).
  Start the server first with `./gradlew :server:run`.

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
