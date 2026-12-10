# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

Material 3 everywhere: one design language on desktop (the main platform, works offline), Android, iOS and web
(Wasm/JS), all drawn by Compose Multiplatform from `app/shared`. iOS does not switch to Cupertino controls.

## Users

People who run and work in **general-medicine clinics in Ecuador**, often in a hurry and sometimes with the patient
in front of them; many are not technology experts.

- **Health chain** (`StaffType.seesClinical`): medicine, dentistry, psychology, obstetrics, nursing, statistics,
  social work. They record consultations, prescriptions, rest certificates, consents and exam orders, and sign them.
- **Reception and administration:** register and find patients, book appointments. They see identification only,
  never clinical data (R-21).
- **Roles per clinic** on top of the staff type: `ADMIN` (created the clinic), `BRANCH_HEAD`, `WORKER`. One person
  can work in several clinics and branches and switches between them.

Patients do not sign in.

## Product Purpose

Manage a general clinic's patients, appointments and clinical records end to end: identification, consultations
(form 002, CIE-10), prescriptions, rest certificates, informed consents (form 024), lab and imaging orders, signed
PDFs, dashboard and basic reports. Success: a professional finishes the record of a short consultation without
hunting for a button or wondering what one does, and the record is legally sound.

## Positioning

- **Built for Ecuadorian regulation:** MSP forms, ACESS permits, CIE-10, PAdES signatures that validate in FirmaEC,
  the `R-xx` requirements in `docs/legal/requisitos-producto.md`.
- **Desktop works offline** in the practice and syncs with the central server every 5 minutes.
- **Speed with the patient in front:** fewer clicks per task than the alternatives; every extra click counts.
- **Multi-clinic and branches:** one account works across clinics and branches that can share patients.

## Operating Context

- Consulting room or reception desk; desktop with keyboard and mouse is the main setting, phones and tablets
  secondary. Desktop shortcuts exist (`Ctrl/⌘+K` search, `Ctrl/⌘+N` new patient, `?`/`F1` shortcut list).
- The desktop may be offline; it keeps working locally and syncs later, so pending changes and conflicts are real
  states the person must be able to see.
- Paper still exists: consultations can be transcribed from paper records.
- Signed and saved clinical documents (prescriptions, certificates, consents, history PDF) leave the app and are
  used by patients, pharmacies and the IESS.

## Capabilities and Constraints

Legal requirements live in `docs/legal/requisitos-producto.md`; the ones that shape the interface:

- **R-12:** clinical records are never edited or deleted after saving; a correction is a new version referencing
  the original. Saving and signing have consequences the person must understand before confirming.
- **R-21:** only the health chain sees clinical data; others must not see clinical sections or buttons at all.
- **R-46:** notifications and e-mails never contain diagnoses or clinical data.
- **R-30/R-31:** deleting a patient or closing an account never purges clinical history (logical delete only).
- **R-40:** exported PDFs say "CONFIDENCIAL" and carry no identifying data in the file name.
- **R-22:** every access to a record is logged.
- **R-24:** second factor for administrators and the health chain.
- **R-65:** no AI diagnosis or dosing suggestions.

Out of scope for now: billing, telemedicine, push/SMS notifications, lab integrations. The product is still in
testing, not deployed.

## Brand Commitments

- Name **Infinity Clinic**; logo master in `brand/logo.svg`. The active clinic's own logo and name replace the brand
  in the header.
- Voice: calm, plain, precise ("clinical serene"). Spanish first, English second; every text through
  `stringResource` in both languages.
- Colors, type and shapes come only from `MaterialTheme` (`theme/Theme.kt`); details in `DESIGN.md`.

## Evidence on Hand

- Real legal base: `docs/legal/` (reviewed monthly, last 2026-12-02).
- Operations docs: `docs/operacion/`.
- No real patients, customers or testimonials yet; do not invent any. Development uses a seeded test database
  (`demo@clinica.com`), never real data.

## Product Principles

1. **The record must be right the first time.** Before saving or signing anything that cannot be edited, show what
   will be stored and say it cannot be changed; corrections are explicit new versions.
2. **Every click is paid by a patient waiting.** Common tasks take the fewest steps and screen changes possible.
3. **Show only what this person may use.** Hidden beats disabled for anything a role cannot see (R-21).
4. **Predictable over clever.** The same action has the same name, style and place on every screen.
5. **Offline is normal, not an error.** Connection, sync, pending changes and conflicts are always discoverable and
   calm.

## Accessibility & Inclusion

WCAG 2.2 AA: contrast, screen-reader labels, visible keyboard focus, text scaled to 200% without loss. Touch targets
at least 48dp. Nothing communicates a state or error by color alone.
