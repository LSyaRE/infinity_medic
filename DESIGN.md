---
name: Infinity Clinic
description: Clinical records for general-medicine clinics in Ecuador. Calm, precise, one teal accent.
colors:
  primary: "#0F6E6A"
  on-primary: "#FFFFFF"
  primary-container: "#CDEBE7"
  on-primary-container: "#00201E"
  secondary: "#4A6361"
  secondary-container: "#DCE8E6"
  surface: "#F6F8F8"
  surface-container-lowest: "#FFFFFF"
  surface-container-low: "#F0F4F4"
  surface-container: "#EAF0EF"
  surface-container-high: "#E4EAE9"
  on-surface: "#161D1D"
  on-surface-variant: "#3F4948"
  outline: "#6F7978"
  outline-variant: "#C7D0CF"
  error: "#B3261E"
  error-container: "#F9DEDC"
  primary-dark: "#7FD3CC"
  on-primary-dark: "#003734"
  primary-container-dark: "#00504C"
  surface-dark: "#0F1514"
  surface-container-lowest-dark: "#0A0F0F"
  surface-container-high-dark: "#252B2A"
  on-surface-dark: "#DDE4E3"
  on-surface-variant-dark: "#BEC9C7"
  outline-variant-dark: "#3F4948"
  error-dark: "#F2B8B5"
  logo-mint: "#7FD3CC"
typography:
  headline-medium:
    fontFamily: "Manrope"
    fontSize: "28px"
    fontWeight: 600
    lineHeight: "36px"
    letterSpacing: "-0.5px"
  headline-small:
    fontFamily: "Manrope"
    fontSize: "24px"
    fontWeight: 600
    lineHeight: "32px"
    letterSpacing: "-0.3px"
  title-large:
    fontFamily: "Manrope"
    fontSize: "22px"
    fontWeight: 600
    lineHeight: "28px"
    letterSpacing: "-0.2px"
  title-medium:
    fontFamily: "Manrope"
    fontSize: "16px"
    fontWeight: 600
    lineHeight: "24px"
  body-large:
    fontFamily: "Manrope"
    fontSize: "16px"
    fontWeight: 400
    lineHeight: "24px"
  body-medium:
    fontFamily: "Manrope"
    fontSize: "14px"
    fontWeight: 400
    lineHeight: "20px"
  label-large:
    fontFamily: "Manrope"
    fontSize: "14px"
    fontWeight: 600
    lineHeight: "20px"
    letterSpacing: "0.1px"
  label-medium:
    fontFamily: "Manrope"
    fontSize: "12px"
    fontWeight: 600
    lineHeight: "16px"
rounded:
  sm: "8px"
  md: "12px"
  lg: "16px"
spacing:
  xs: "4px"
  sm: "8px"
  md: "12px"
  lg: "16px"
  xl: "24px"
  xxl: "32px"
components:
  button-primary:
    backgroundColor: "{colors.primary}"
    textColor: "{colors.on-primary}"
    typography: "{typography.label-large}"
    height: "48px"
  input:
    backgroundColor: "{colors.surface-container-lowest}"
    textColor: "{colors.on-surface}"
    rounded: "{rounded.lg}"
  card-outlined:
    backgroundColor: "{colors.surface}"
    rounded: "{rounded.lg}"
    padding: "16px"
  empty-state-disc:
    backgroundColor: "{colors.primary-container}"
    size: "72px"
  role-tag-admin:
    backgroundColor: "{colors.primary-container}"
    textColor: "{colors.on-primary-container}"
    rounded: "{rounded.sm}"
---

# Design System: Infinity Clinic

Values in px in the frontmatter are **dp** (sizes) and **sp** (text) in Compose. The source of truth is
[`theme/Theme.kt`](app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/theme/Theme.kt): wrap every screen
in `ClinicTheme` and read colors, type and shapes from `MaterialTheme`, never hardcode them. Product context and users:
[`PRODUCT.md`](PRODUCT.md).

## Overview

**Creative North Star: "The Quiet Consulting Room"**

Everything is where you expect it and nothing raises its voice; the patient is the centre of the room. The interface
is a calm, well-ordered consulting room for someone working in a hurry with a patient in front of them: cool neutrals
tinted toward teal, generous whitespace, one teal accent reserved for what you can do (actions, focus, selection).

Density is moderate: forms show a few fields at a time (long ones become steps), lists are tables you can scan, and
secondary actions hide behind ⋮. Calm is not decoration: motion and color appear only when they carry meaning. The
system rejects loud dashboards, gradients, shadows on content and alarm colors used for emphasis.

**Key Characteristics:**
- One teal accent; everything else is tinted neutral.
- Flat, outlined surfaces; depth by tone, not shadow.
- Manrope, SemiBold titles with slight negative tracking.
- Same action, same name, same place, on every screen.
- Light and dark composed separately; a custom accent derived from one color keeps 4.5:1.

### Logo

An infinity sign whose two white loops meet at a mint (`logo-mint`) medical cross, on a `primary` teal rounded
square: continuous care + clinic. Master: `brand/logo.svg` (48×48, corner radius 12, stroke 3.4, round caps).
Copies: `composeResources/drawable/ic_logo.xml` (header at 28dp, desktop window icon via `ui/logoPainter()`),
web `favicon.svg`, Android adaptive icon (teal background + mark inside the 66dp safe zone) and legacy mipmaps,
iOS `app-icon-1024.png` (full-bleed square; iOS masks it). Change the geometry in `brand/build_logo.py` and run it: it rewrites every copy.
Keep the mark on teal; it is decorative next to the brand name (`contentDescription = null`).

## Colors

Cool, low-chroma neutrals leaning teal, with a single deep teal for action.

### Primary
- **Consulting-Room Teal** (`primary`): filled buttons, links, focus rings, selection. Dark: `primary-dark`.
- **Soft Teal Wash** (`primary-container`): soft emphasis only (empty-state disc, administrator role tag).

### Secondary
- **Muted Sage** (`secondary`, `secondary-container`): pending/secondary data in charts, head and worker role tags.

### Neutral
- **Clinic Air** (`surface`): screen canvas. `surface-container-lowest` for inputs and raised content.
- **Ink** (`on-surface`): primary text. **Slate** (`on-surface-variant`): secondary text and icons.
- **Hairline** (`outline-variant`): dividers, card and block borders, decorative hairlines. `surface-container-high`: neutral avatars.
- **Field edge** (`outline`): the resting border of anything input-like (text fields, the search trigger, the page
  field, the color swatch), so a control's edge reaches 3:1 on the canvas; a hairline would hide it.

### Error
- **Clinical Red** (`error`, `error-container`): errors and destructive actions only.

| Role | Light | Dark | Use |
|---|---|---|---|
| `primary` | `#0F6E6A` | `#7FD3CC` | Primary buttons, links, focus. Use sparingly: one primary action per view. |
| `primaryContainer` | `#CDEBE7` | `#00504C` | Soft emphasis (empty-state icon disc). |
| `surface` | `#F6F8F8` | `#0F1514` | Screen canvas. |
| `surfaceContainerLowest` | `#FFFFFF` | `#0A0F0F` | Inputs and raised content on the canvas. |
| `onSurface` | `#161D1D` | `#DDE4E3` | Primary text. |
| `onSurfaceVariant` | `#3F4948` | `#BEC9C7` | Secondary text, icons. |
| `outline` | `#6F7978` | `#899392` | Resting borders of input-like controls (P8). |
| `outlineVariant` | `#C7D0CF` | `#3F4948` | Dividers, card borders, decorative hairlines; never an input's edge. |
| `error` | `#B3261E` | `#F2B8B5` | Errors only. |

Dark mode follows the system (`isSystemInDarkTheme()`) unless Settings picks one, and is composed on its own: raised
surfaces get lighter, it is not an inversion of light. "Personalizado" derives the whole scheme from one hue
(`customColorScheme`); primary's lightness moves until its text reaches 4.5:1 and, as text itself (links, text
buttons), 4.5:1 on white and on the tinted canvas (`CustomThemeTest`).

**The One Voice Rule.** Teal marks what you can act on. If it is teal and you cannot click it, it is wrong.

**The Red Means Danger Rule.** `error` is for errors, destructive actions, no-shows and the patient's allergies
(`errorContainer` in the `AllergyStrip`, with its icon and «Alergias:»); never for emphasis or decoration.

**The Not Color Alone Rule.** Every state carried by color (error, status, sync, selection) also has an icon or a
word.

## Typography

**Font:** Manrope (OFL, bundled in `composeResources/font`, license in `composeResources/files/licenses`), Regular,
Medium, SemiBold, Bold.

**Character:** a geometric-humanist sans that reads clinical without feeling cold; SemiBold titles carry hierarchy so
weight, not size, does most of the work.

### Hierarchy
- **Headline** (SemiBold, 28sp `headlineMedium` / 24sp `headlineSmall`, tracking -0.5 / -0.3sp): page title; section
  title on screens that replace the patient overview (`SectionHeader`).
- **Title** (SemiBold, 22sp `titleLarge`, -0.2sp): brand in the top bar, section or state title. `titleMedium` 16sp
  for card titles.
- **Body** (Regular, 16sp `bodyLarge` / 14sp `bodyMedium`): content and supporting text.
- **Label** (SemiBold, 14sp `labelLarge` / 12sp `labelMedium`): buttons, chips, table headers, field labels.

Per screen: `titleLarge` brand in the top bar → `headlineMedium` page title → `titleLarge` section or state title →
`bodyMedium` supporting text.

**Headings for screen readers (P7):** the page title, the `PatientBand` name, `SectionHeader`'s title and dialog
titles (`StepDialog`, `ConfirmDialog`) carry `semantics { heading() }`, so heading navigation jumps between them.

## Layout

- Content lives in a centered column, max **960dp**, 24dp gutters. The top bar uses the same column, so brand and
  content share one axis. Pacientes on a Large window is the one exception: **1280dp**, header included (A3). Sign-in and "Crea tu clínica" are centered and capped at 400dp and 640dp.
- Spacing steps 4 · 8 · 12 · 16 · 24 · 32dp; 8, 12 and 16 do most of the work.
- **Window classes** (`ui/WindowSize.kt`, Material 3, A2): **Compact <600dp**, **Medium 600–839**, **Expanded
  840–1199**, **Large ≥1200**, from the width the shell gets, never the device. Compact gets the bottom navigation bar,
  Medium and up the rail. The header and the page lay out by the width left beside the rail: below 600dp of it, FAB,
  icon-only search, compact clinic switcher. Components that measure their own container keep their own thresholds:
  two-column forms and the patients table at 560dp, `AppointmentRow` in two lines below 600dp, the step dialog's
  buttons stacked below 480dp, the patient overview grid at 440/720dp.
- **Insets (A5):** the shell's content takes `safeDrawing` (system bars, cutouts) and the keyboard (`imePadding`
  past the bottom bar), so the focused field of an inline form (clinic editor, Mi perfil, Configuración) stays above
  the keyboard; `StepDialog` pads for it too where the dialog doesn't resize (iOS). Desktop and web have no insets.
- **The Fixed Primary Action Rule.** Each screen has **at most one filled button**, its main action, always in the
  same place: **≥600dp** at the end of the page-title row (inside a patient, of the `PatientBand`); **<600dp** an extended FAB in
  the thumb zone. Every page that can show the FAB ends its scroll with 96dp of room (FAB 56 + margins), so the last
  row scrolls clear of it. Same verb for the same action everywhere. Secondary actions are outlined or text buttons;
  row-level ones go behind ⋮.

## Elevation & Depth

Flat by default: no shadows on content. Depth comes from tone (`surface` canvas, `surface-container-lowest` inputs)
and 1dp `outline-variant` borders. The only declared elevation is a 1dp divider under the top bar. Overlays
(dialogs, menus, the search palette over a 50% black backdrop) are the only things that float.

**The Flat Room Rule.** If you reach for a shadow, use a hairline or a tonal step instead.

## Shapes

Gently rounded: 8dp small (chips, hints, tags), 12dp medium (outlined buttons like "Agregar sucursal"), 16dp large
(inputs, cards, outlined blocks). Pills only for small controls (status chips, the "Sin conexión" pill). Avatars are
circles.

## Components

The full catalog with behavior is in **Patterns** below; shared components live in `ui/`, one per file. Rules every
screen follows:

### Buttons
- **Primary:** filled `primary`, at most one per screen, in the fixed place (Layout). `LoadingButton` while it waits:
  spinner in place of the label, disabled meanwhile, so it cannot be sent twice.
- **Secondary:** outlined or text. **Destructive:** text in `error`, separated from the main action (behind ⋮ or at
  the end of the form, never next to "Guardar").
- **Touch targets** at least **48dp**, including icon buttons; an empty 48dp slot keeps rows aligned when a row has
  no ⋮.

### Dialogs
- Actions at the bottom end: **"Cancelar" on the left, main action on the right** (Material order). The confirm of a
  destructive dialog is in `error`.
- Clicking outside does not close a dialog with typed data; Esc and "Cancelar" do, asking «¿Descartar …?» first
  (`DiscardDialog`) when something was typed or chosen; a dialog with nothing typed closes at once. Signing out with
  unsaved edits in the clinic editor or Mi perfil asks the same.
- While a dialog saves, only its spinner moves: Cancelar, Volver, the stepper and Esc wait. A failed save says why
  inside the dialog, above its buttons (`DialogError`), never only in a snackbar behind the scrim.
- **Confirm only where it matters:** destructive or irreversible acts. Reversible ones get a snackbar with
  "Deshacer" instead of a question.

### Clinical records (R-12)
- **Before saving or signing** a consultation, prescription, certificate or consent: show a **summary of what will
  be stored** and say plainly that it **cannot be edited afterwards**, only corrected with a new version. The button
  names the consequence ("Guardar consulta", "Emitir receta"; the sign dialog names the document and says "Firmar y
  descargar"), not a generic "Aceptar".
- Corrections are "Corregir" on the record's ⋮ and open the same form on a copy of its data.

### Words (one per concept)
Every text goes through `stringResource` in both languages; the same action keeps the same word on every screen.
- **Guardar + noun** saves something new ("Guardar paciente", "Guardar consulta", "Guardar clínica"); **Guardar
  cambios** saves an edit; **Guardar corrección** saves a consultation's new version (R-12).
- **Emitir + noun** for documents that leave the app (receta, certificado, orden de exámenes); **Registrar** only for
  the consent, which the patient signs on paper.
- **Corregir** a consultation; **Reemplazar** / **Anular** an issued prescription or order; **Anular y reemplazar** a
  certificate. These are legal states: don't unify them without the legal review.
- **Descargar + document (PDF)** ("Descargar receta (PDF)"); its failure is "No se pudo descargar …".
- **Eliminar** hides and can be undone (logical delete, R-30); **Borrar** is permanent (contact data, ending a
  clinic); **Quitar** takes something out of a list (a diagnosis, a person from the team, a logo).
- **Agregar**, never "Añadir"; **Cancelar** closes without doing; **Descartar** drops what was typed; **Reintentar**
  on buttons, "inténtalo de nuevo" in text; **Recuperar** undoes an Eliminar, **Restaurar** is for backups.
- **horario** for a professional's week (the Agenda tab «Horario»); **franja** for one of its ranges («08:00–12:00»);
  **ausencia** for time off, «Ausencias y vacaciones» (never "bloqueo").
- **sucursal** (never "sede"); **esta computadora** for the device ("equipo" is the team); **el servidor** for the
  connection; **Configuración** for settings; **historia clínica** for the clinical record, **ficha** for the
  patient's data, **historial** for versions.
- Required fields end in « *» (a space before the asterisk).
- Errors say what failed and how to fix it. Every save splits "Sin conexión: no se guardó…" (`save_failed_offline`)
  from "El servidor no aceptó estos datos…" (`save_rejected`). A disabled action says why (tooltip and screen-reader
  text), and a confirmation names its action, never "Sí" / "Aceptar".

### Inputs / Fields
- Outlined, 16dp corners, `surface-container-lowest` fill; supporting-text space always reserved so fields don't
  jump. Errors appear on the first attempt to leave or save, then update live, with text that says how to fix it.

### Navigation
- **Compact (<600dp):** bottom navigation bar Inicio · Pacientes · Agenda · Más; «Más» opens a bottom sheet with the
  rest (Equipo when the account sees it, Clínicas, a divider, Configuración). **Medium and up:** navigation rail with
  every destination, Configuración at the bottom. Labels always visible (icons without a description), the current
  destination highlighted («Más» while one of its pages or Mi perfil is open), 48dp targets. Header: clinic switcher,
  search trigger, connection pill, account menu. Focus ring 2dp `primary` only after keyboard navigation.
- **System back (A4, Android button and predictive gesture, iOS edge swipe; `ui/SystemBack.kt`):** the innermost
  thing first: a dialog or sheet (through its own dismiss, so discard guards ask as with Esc) → the search palette →
  an open patient section (back to the overview) → the open patient (back to the list) → a sub-page (Bitácora de
  accesos, the clinic editor with its «¿Descartar…?», Mi perfil's) → Agenda's «Horario» tab (back to «Citas», with the same question) → the previous destination (each one once, Inicio
  at the end) → at Inicio the system takes it and the app leaves. Desktop and web keep Esc's own paths: Compose would
  turn an unhandled Esc into back there, so the handler is off; the browser's back button isn't bound.

### Visibility by role (R-21)
- People without `StaffType.seesClinical` do not see clinical sections or buttons at all: hide, don't disable.

### Connection and sync
- **One status pill** in the header, left of the avatar (`sync/SyncStatus.kt`, H6), for the connection and the sync:
  always an icon and a word (below 840dp of header the icon alone, so the clinic name keeps its room; the word in its tooltip and for screen readers), never color
  alone, a 48dp target. Screen readers hear the word and its explanation (the tooltip's text, e.g. «Sin conexión.
  Trabajando sin el servidor central…»), so nothing needs the tooltip; only moving into a problem (offline, conflicts,
  failed, outdated, server down) is announced, politely and once, not each «Sincronizando»/«Sincronizado» or retry (P11). Most urgent first: «Actualiza la app» (update icon) and
  «Sin conexión» (cloud-off; «Sin servidor local» with a warning on the desktop) on `errorContainer`; then, on the
  desktop with sync: «Conectar sincronización» (key, `primary`: the sync session lives in memory, so after a restart
  or once the server ends it, clicking asks for the password right there), «Sincronizando» (spinner), «Sin conexión»
  (cloud-off: working on this computer), «N conflictos» (warning, `error`; opens the conflicts), «Sin sincronizar»
  (warning, `error`; the reason in the tooltip), «N pendientes» (clock; word, tooltip and spoken text give the count
  only, «N clínicas se sincronizarán…», never the names, which are in Configuración › Servidor), «Sincronizado» (cloud with ✓, tooltip
  «Última vez: HH:mm»), all but the first two in `onSurfaceVariant` or as said. Anything else opens Configuración ›
  Servidor. Without sync (web, mobile) a healthy server shows nothing.

## Do's and Don'ts

### Do:
- **Do** read every color, type style and shape from `MaterialTheme`; texts from `stringResource` in `values/` (es)
  and `values-en/` (en).
- **Do** keep one filled button per screen, in the fixed place, with the same verb for the same action.
- **Do** put "Cancelar" left and the main action right in dialogs.
- **Do** separate destructive actions, color them `error` and confirm them (or offer "Deshacer").
- **Do** keep touch targets ≥ 48dp and text/UI contrast at WCAG AA (4.5:1 text, 3:1 UI); verify at 200% text: rows and bars grow with it (`heightIn(min = …)`, never a fixed height around text), nav
  labels stay on one line with an ellipsis, numbers (documents) never break mid-number.
- **Do** show a summary and the "no se podrá editar" warning before saving or signing a clinical record (R-12).

### Don't:
- **Don't** add shadows, gradients or a second accent color.
- **Don't** use `error` for emphasis, or color alone for any state.
- **Don't** show clinical sections or buttons to people who can't use them (R-21), or diagnoses in notifications (R-46).
- **Don't** ask "¿Está seguro?" for reversible actions.

## Patterns

- **Shared components (`ui/`):** `LoadingButton` (filled button; a spinner in the label's place while it waits,
  disabled meanwhile), `ConfirmDialog` (yes/no before delete, remove, void or discard; confirm in `error`, "Cancelar" or
  "Seguir editando" beside it; `loading` puts a spinner in the confirm and disables both buttons and Esc while the
  server answers (anular, revocar), `error` keeps a failure inside it),
  `DiscardDialog` (the «¿Descartar …?» of every form with typed data: Descartar in `error`, «Seguir editando»),
  `DialogError` (a failed save inside its dialog, above the buttons: warning icon + `error` text, announced as a live
  region; takes no space without an error), `PasswordField` (masked, full width, password keyboard; an eye button shows or hides each field on its own),
  `DiagnosisPicker` (CIE‑10 search field by code or words, up to 8 matches below it; the only way to enter a diagnosis, R-13),
  `DateField` (dd/mm/yyyy typed as digits, slashes added on their own, or picked from the calendar button; only real days in `min`..`max` reach the caller, a wrong one says why in the supporting line; a half-typed day stays as typed, says «Fecha incompleta» once left (or once a save was tried) and reports itself invalid through `onValidityChange`, so the form blocks saving instead of storing the previous day; `required` dates also block when emptied, an emptied optional one comes back on leaving; every date the user enters),
  `SettingRow` (label and one-line hint on the left, its button at the end; label in `error` when destructive),
  `CheckboxRow` (checkbox and its label as one toggle target; every yes/no option of a form),
  `StepDialog` + `StepFlow` (long form in steps: one height on every step (the window's, up to 720dp) so the buttons never jump, only the fields scroll; a stepper of numbered circles joined by short lines (where 48dp per step doesn't fit, or below 300dp of content, a `LinearProgressIndicator` instead, named «Paso n de m», with «Paso n de m · …» under it and, when left steps have errors, «· ⚠ N pasos con errores» in `error` (P12); current filled primary, ✓ / ⚠ in the error color once left; 48dp targets with «Paso n: título, estado» and a tooltip) that jumps to any step before the first invalid one, "Paso n de m · …" and hint («Opcional · …» on optional steps); Cancelar left, Volver / Siguiente / save right; below 480dp stacked: the filled button full width on top, then Cancelar at the start and Volver as a text button at the end; exactly one filled button, the step's way forward (Siguiente / Revisar, the save on the last step); where the height is short for the text size (landscape phone, 200% text) the title, stepper and hint scroll with the fields, the `header` (allergies, R-43) and buttons stay; a hairline marks where fields scroll under the fixed parts; a step's errors show when leaving it; while saving everything but the save spinner is disabled and Esc waits; `error` shows a failed save above the buttons; new patient, consultation, prescription, consent),
  `DialogTitle` (`headlineSmall` dialog title read as a heading; every `AlertDialog` title, `ConfirmDialog` and `StepDialog`),
  `ReviewStep` (last step before storing a clinical record, R-12: an icon note, one complete string per kind of record (`review_note_*`, or for a correction what happens to the original), that it can't be edited once saved and which verb corrects it, then the non-blank values as `LabeledValue`s; its button names the consequence, the one before it reads «Revisar»),
  `LabeledValue` (muted `labelMedium` label above its `bodyMedium` value; every read-only field, drops out when blank),
  `SectionHeader` (back arrow, `headlineSmall` title named like its overview tile, secondary controls at the end; every screen that replaces the patient overview),
  `PatientBand` (the open patient's title row: «Pacientes ›» breadcrumb to the list, initials avatar, name in `headlineSmall` (document instead under R-08), "Doc. · edad · sucursal", the page action / ⋮ / ✕ at the end, `AllergyStrip` below for the health chain only, drawn only once the record is loaded (the list row has no allergies, so never a false «Alergias no registradas»); picking the open patient again keeps the record and returns to the overview; pinned above the overview and every patient section),
  `AllergyStrip` (three states, never color alone: allergies in `errorContainer` with a warning icon and the word «Alergias:»; «Sin alergias conocidas» on neutral `surfaceContainerHigh` with a check icon, when someone asked (H17: the «Sin alergias conocidas» checkbox of the Salud step, which clears the allergies; typing allergies unchecks it); neither → muted "Alergias no registradas"; band, new-prescription dialog, consultation form, always in sight),
  `MfaCodeField` (second-factor code: number keyboard and sent on the sixth digit, or any keyboard when recovery codes are accepted; sign-in, enrolling, sync),
  `OverflowMenu` (⋮ with a row's secondary and destructive actions; draws nothing without actions; a divider between
  `MenuAction.group`s, e.g. the patient's: documents · data · destructive, D4),
  `SuggestionList` (`ui/SuggestionList.kt`: the clickable matches under a search field, or one «no results» line; nothing for a blank query; diagnosis picker, the prescription's «Genérico» field),
  `WindowSize` (`ui/WindowSize.kt`: the Compact/Medium/Expanded/Large window classes the shell lays out by),
  `SystemBackHandler` (`ui/SystemBack.kt`: answers Android/iOS back while enabled; off on desktop and web),
  `WithTooltip` / `KeyHint` / `ShortcutsDialog` / `onSubmitShortcut` (`ui/Hints.kt`: shortcut hints, hidden without a keyboard; Ctrl/⌘+Enter on a form dialog),
  `logoPainter` (`ui/Logo.kt`: the mark for the window and the header),
  `ChoiceField` (read-only outlined field opening a menu of a few fixed options: branch, province, professional, day),
  `AppointmentRow` (time in a column as wide as the widest «HH:mm–HH:mm» at the current font scale, so patients line up, patient by `displayLabel`, professional · note, status as icon + word in a small chip, ⋮ actions; cancelled and no-show struck through; narrower than 600dp in two lines: time · chip · ⋮, then patient and professional · note; agenda, a patient's «Citas», dashboard),
  `ActionNotice` (`ui/ActionNotice.kt`: one outlined line, a missing setup step of the person's own + the text button that goes to do it; `ProfileIncompleteNotice` is its R-42 case, what the profile lacks to prescribe and certify + «Completar perfil», in Historia clínica and on Inicio for non-administrator health staff; on Inicio also «Configura tu horario para recibir citas…» + «Configurar horario» for non-administrator staff who see patients and have no hours),
  `StatTile` (one headline figure: `labelLarge` label, `headlineMedium` value, optional one-line hint, outlined card; «—» for no data, never 0; the dashboard's counts),
  `InitialsAvatar` (initials in a circle, or the clinic's rounded square; text sized from the circle, not the font scale, so 200% text never spills; `primaryContainer` patient rows, `primary` band, neutral `surfaceContainerHigh` people, `primary` clinic without logo),
  `Modifier.clickableRow` (`ui/ClickableRow.kt`: a whole row as one button: ≥48dp, role Button, optional click label, keyboard focus ring and ripple in the row's shape, `selected` read out where one row is current; every row, result and tile that opens or picks something; a fold row (Datos regulatorios, the recovery phrase) is a `clickableRow` read as «Desplegado/Plegado» with expand/collapse actions, never an on/off switch; radio, switch and checkbox rows are ≥48dp with the same focus ring, P10),
  `PatientRow` / `AddPatientOption` / `Modifier.optionKeys` (`ui/PatientRow.kt`: avatar, `displayLabel` (R-08) and a muted line, optional selected state on `secondaryContainer`, trailing slot; the patients table, the list pane, the search palette and the booking picker, which share ↑/↓ + Enter and end in «Agregar nuevo paciente «…»»),
  `DocumentActions` (the consultation's verbs Recetar · Certificado · Consentimiento · Exámenes as icon + text buttons; the caller leaves out what the role never uses (R-21) and disables with a reason what the profile can't use yet (R-42); the card and its «Consulta guardada · ¿Qué sigue?» line). Use these instead of
  rebuilding them; see `CLAUDE.md` for when to extract a new one.
- **Empty state:** `ui/EmptyState.kt` — icon in a 72dp `primaryContainer` disc, `titleLarge` title, one line of
  guidance. No dead sentences: the body leads somewhere. Its optional `action` (an **outlined** button under the body) is
  only for pages with **no primary action of their own** (errors: `RetryEmptyState` with «Reintentar»; Equipo without
  branches: «Editar clínica»; Alergias without a baseline: «Registrar»; the one exception: the agenda of a professional
  without hours, «Sin horario de atención» + «Configurar horario» when the viewer may edit it, since «Nueva cita» has
  no slot to book there), so the page's filled button stays the only one.
  When the page already has the action, the body names it instead («Usa «Nueva consulta» para registrar la primera.»).
  Where the viewer can't act (reception, a clinic that doesn't own the patient), no action and a body that says why. Inicio shows the dashboard (F10) until a patient is picked;
  the Patients screen shows `EmptyPatients` ("Aún no hay pacientes") when the list is empty.
- **Enrolling the second factor (`auth/MfaSetupFlow.kt`, R-24):** step 1 shows the `otpauth://` URI as a ~200dp QR code
  (qrose; dark modules `onSurface` on `surfaceContainerLowest`, 16dp quiet zone, hairline border, described as «Código
  QR para tu app de autenticación»), then the secret in groups of four (letter-spaced) with «Copiar» and an inline,
  politely announced «Copiado», and «Abrir en la app autenticadora». The URI holds the secret: drawn, never logged.
- **Primeros pasos (O3, `dashboard/FirstSteps.kt`):** top of Inicio, the clinic **administrator** only, while a step
  is pending. Outlined card (no shadow): «Primeros pasos · n de 5» (`titleMedium`) + text button «Ocultar» (remembered
  per clinic on this device), then five rows, each ticked from data the app already has: perfil profesional (R-42) →
  Mi perfil; sucursales with address and ACESS permit date (R-50) → clinic editor; someone else in the team → Equipo;
  a schedule with hours → Agenda › Horario; a patient → «Nuevo paciente». Row = filled check / empty circle,
  label, chevron; the whole row a 48dp button with focus ring, read as «label: hecho/pendiente». Waits for all its data,
  so no step flashes undone; gone once all five are done. Other health staff who issue documents get only a
  `ProfileIncompleteNotice` line there (O4).
- **Charts (F10, `dashboard/DailyBars.kt`):** drawn with Compose `Canvas`, no chart library. Colors only from
  `MaterialTheme.colorScheme`, told apart without hue (H15): `primary` completed (dark), `primaryContainer` with an
  `outline` edge pending (light), `error` with a surface hatch only for no-shows; adjacent series and the surface at
  3:1 or more (`ChartColorsTest`), `outlineVariant` for the grid. Stacked bars with a 2dp surface gap between segments
  and a 4dp rounded top; a legend above with the same swatches; one `contentDescription` summing up the range that
  points to the table; the same numbers per day in that table, always visible, below the chart. The dashboard's 5-column tables stay tables
  from 600dp; narrower, each row is two lines: its first cell, then «Completadas 3 · Pendientes 1 · …» muted (D5).
- **Search palette (documentation-style):** the header shows an input-like trigger ("Buscar paciente…" + the shortcut:
  `⌘K` on Apple keyboards, `Ctrl K` elsewhere, no hint on phones/tablets; an icon button below 600dp). It opens a full-window overlay: 50% black backdrop over everything, panel max 640dp
  near the top, options below. Options are `PatientRow`s (avatar, name, «Doc. · edad»); the highlighted one on `secondaryContainer`. When nothing matches, the highlighted option is "Agregar nuevo paciente «…»".
  ↑/↓ move, Enter picks, Esc, the «Esc» button (48dp, «Cerrar búsqueda») or a backdrop click closes. The backdrop is
  `scrim` at 50%. It is a modal (H14): focus can't leave the panel, everything behind it is hidden from screen
  readers, the field is named by its hint and the highlighted option is announced as selected. A muted count under
  the options («14 pacientes») is a polite live region: it says the count while typing and the highlighted option
  after ↑/↓ («Mora Lucía, 2 de 14»). It stays in the
  window instead of a Dialog/Popup so the morph keeps working. The trigger and the panel are one shared element
  (`sharedBounds`): opening lifts the control out of the header and morphs it into the panel, closing morphs it
  back. Search is never visible twice.
- **Selected patient:** picking a patient (search, table, agenda) replaces the page with the patient: the
  `PatientBand` takes the page title's place (no "Pacientes" title above it) and stays pinned over the overview and
  every section. The overview shows what needs fixing in the record (name to review, document type, representative;
  the catastrophic-disease note only for the health chain, R-21), then one button per record section (personal
  details, medical history, appointments, prescriptions, tests, allergies) in a 3/2/1-column grid by width. The page
  action is the open section's: overview → "Nueva consulta" (health chain who attends patients) or "Nueva cita"
  (everyone else); Historia clínica → "Nueva consulta"; Exámenes → "Nueva orden"; Citas → "Nueva cita"; Datos
  personales and Alergias → "Editar"; Recetas → none. Never "Nuevo paciente" inside a patient. Search ignores
  accents and case. **Large (≥1200dp window), in Pacientes (A3):** the patient doesn't replace the list, it opens
  beside it: a 340dp list pane (`PatientsListPane`: initials avatar, name, document; the open patient in
  `secondaryContainer`; the table's page and pagination), a 24dp gutter with a hairline `outlineVariant` divider, then
  the band and the overview or section. A row swaps the record (dialogs are modal, so their discard guards come
  first); ✕, the breadcrumb, Esc or back close it and the full table returns on the same page. Without a patient,
  Large keeps the full table: an empty right pane would only push the age and ⋮ columns out. A patient opened from
  Inicio or Agenda still replaces that page.
- **Bar and rail (`AppNavigation.kt`):** `AppNavigationBar` below 600dp (Inicio, Pacientes, Agenda, «Más» → bottom
  sheet with the rest), `AppNavigationRail` (96dp) from 600dp; see Navigation. `MainScreen` is the shell (header,
  search, navigation); only the body changes per destination. The FAB sits above the bottom bar.
- **Patients table:** outlined container, header row in `labelMedium`, rows with initials avatar, divider between
  rows, whole row clickable (opens the patient overview; ✕ returns to the table). ≥560dp: Nombre | Documento | Edad;
  narrower, the document moves under the name. Footer: "Mostrando 1–20 de 45 registros" on the left, "Página [n] de 3"
  plus previous/next icon buttons on the right (disabled at the ends); 20 rows per page. The page number is an
  editable field: Enter or leaving it jumps there; a page beyond the last goes to the last.
- **Consultations (`consultations/ConsultationsScreen.kt`):** "Historia clínica" in the overview opens a screen of
  the same name (health chain only, R-21), newest consultation first. One card per current consultation (reason,
  author · date, diagnoses; antecedentes, enfermedad actual, signos vitales, examen and plan folded behind a «Ver
  detalle» / «Ocultar detalle» text toggle with a chevron, its state read out, D1) with a row of icon + verb text buttons for what the viewer may do from it: "Recetar",
  "Certificado" (R-44), "Consentimiento", "Exámenes" (opens a new order on that
  consultation in Exámenes). A verb the profile can't use yet stays in place, disabled, with its reason in a tooltip and
  for screen readers (Recetar and Certificado with an incomplete profile, R-42; Certificado without a diagnosis). What was issued from it sits collapsed behind one summary line ("› 1 receta ·
  1 certificado · 1 consentimiento", none when nothing was issued); expanded, each document has its own ⋮. The
  card's ⋮ → "Corregir" opens the same form (motivo → signos vitales, two columns from a 600dp window → examen →
  diagnósticos with `DiagnosisPicker` → plan → revisar) on its data, every step reachable from the stepper, and saves a
  new version (R-12). Every clinical record ends on a `ReviewStep` before "Guardar consulta" / "Emitir receta" /
  "Registrar consentimiento" (step dialogs; "Guardar corrección" for a correction) or "Emitir certificado" /
  "Emitir orden" (a short dialog whose
  "Revisar" swaps the form for the review, "Volver" back). The prescription is a `StepDialog` (Medicamentos: one
  outlined block per medicine, concentration · form and dose · frequency · duration on one row from a 600dp window →
  Indicaciones → Revisar); the consent follows form 024 (Tipo y estado, with the chip groups «Decisión», «Tipo de
  procedimiento», «Tipo de atención» → Procedimiento → Beneficios y riesgos → Alternativas y cuidados posteriores,
  with the witness and the fixed text → Revisar). Right after "Guardar consulta" (or a correction) the saved card scrolls into view with «Consulta guardada · ¿Qué
  sigue?» (check icon, announced, ✕ to dismiss) above its verbs, so the prescription or certificate is one click away
  (E4). "Ver versiones anteriores (n)" lists the
  replaced ones, muted and marked "Reemplazada el …". The consultation form and the new-prescription dialog keep the
  `AllergyStrip` on top, outside their scroll (R-43). "Recetas" in the overview is a read-only list with one muted
  line saying prescriptions are issued from a consultation in Historia clínica.
- **New patient modal (`NewPatientDialog.kt`):** opened by "Nuevo paciente", `Ctrl/⌘+N` or "Agregar nuevo paciente «…»"
  in search or in the booking dialog's patient picker (prefills the name; from booking, the saved patient is picked in
  the booking instead of opening). A 4-step `StepDialog` (progress bar + "Paso n de 4 · título" + one-line hint) so it
  never shows more than ~4 fields at once: 1 Identificación (full name*, ID document*, date of birth* with picker
  and live age, biological sex* as chips), 2 Contacto (phone, email, address), 3 Contacto de emergencia (name,
  relationship, phone), 4 Salud (blood type chips, tap again to clear; allergies, chronic conditions, current
  medication). Only step 1 is required: the filled button is "Siguiente" (on step 4 "Guardar paciente"); once step 1 is valid a
  text "Guardar paciente" beside it saves early; steps 2–4 say «Opcional · …» and are reached with "Siguiente" or the stepper. A step's
  errors appear when the user tries to leave it, then update live; space for the message is always reserved so fields don't jump.
  Vitals (weight, height, pressure) are not asked here: they belong to each consultation. Clicking outside doesn't close it (no lost typing); Esc
  and "Cancelar" do. On save the patient goes first in the list and their overview opens.
- **Pagination (reusable, `ui/Pagination.kt`):** hidden until the list fills one page. any paged list uses
  `val p = rememberPagination(items, pageSize)`, renders `p.pageItems` and ends with `PaginationBar(p)`.
- **Login first:** the app opens on the sign-in screen (logo, name, form centered and capped at 400dp, scrolls
  when space runs out); nothing else is reachable without a session. Focus starts on the e-mail; Next goes to the
  password and Done / Enter signs in (H12). An error marks the field(s) it is about and is announced; the second
  factor's step goes back to the password with the reason when the server can't use it. No «forgot password» yet. Signing out, or a token the server rejects
  ("Tu sesión terminó"), returns to it. Signed in, the header shows the person's photo, or a **neutral** initials
  avatar (`surfaceContainerHigh`, so the clinic stays the only colored mark), with a menu: photo, name and e-mail on
  top with the `RoleTag` of the active clinic under them, then "Mi perfil", "Atajos de teclado", "Cerrar sesión".
- **Mi perfil** (account menu → its own page, not in the bar or rail): a live header (avatar 72dp, name with a role pill (`RoleTag`: administrator in `primaryContainer`, head and worker in `secondaryContainer`), "cargo ·
  sucursal · clínica"), then the clinic form's sections: *Datos personales* (photo, name, phone), *Datos
  profesionales* (job/specialty, professional registration no.) with one "Guardar cambios" at the end of the page's
  title row, "Cambios sin guardar" beside it (Ctrl/⌘+S, discard guard like the clinic editor); *Seguridad* (Cambiar contraseña: current + new twice, signs out other devices) and *Cuenta*
  (sign-in e-mail, read only; Eliminar cuenta). Everything is optional. The team list shows the name, e-mail and job.
- **Clinics:** after sign-in, an account with no clinic sees "Crea tu clínica" (same centered layout as the login,
  capped at 640dp) with the clinic form, "Crear clínica" and "Cerrar sesión".
- **Clinic form (`ClinicForm`):** titled sections separated by a hairline, more room above a title than below:
  **Identidad** (logo picker, name*; its hint is the legend "Los campos con * son obligatorios."), **Contacto** (RUC |
  Teléfono, then Correo; optional; the RUC takes 13 digits, phones only digits, spaces and + - ( ), filtered as typed),
  **Sucursales** (one outlined 16dp block per branch, no title row: name* | phone, address* (teal location icon
  inside the field), city | province*; then a «Datos regulatorios» row (chevron, label, one-line hint) folding
  tipología, Unicódigo RUES | vigencia del permiso ACESS (R-50): it opens by itself when one of them has an error, and
  an expiring permit puts its warning in `error` on the folded row; ✕ inside the name field, only on unsaved branches; "Agregar sucursal" is a full-width outlined button with 12dp corners,
  not a pill, and focuses the new name), **Pacientes** (the sharing switch; the whole row toggles it). Two columns from 560dp, stacked below.
  A new clinic starts with one open, empty branch block, and a clinic can't be saved without a branch (O2,
  `ClinicError.BRANCH_REQUIRED`, also enforced by the server): its message sits in the Sucursales section, and the last
  branch has no ✕. Supporting lines are always reserved so fields don't jump. Errors appear on the first save attempt (a branch with
  an error gets a red outline) and the form scrolls to the first one. Editing a saved clinic, its administrator also gets **Especialidades** above the danger zone (the catalog
  offered when booking and on each franja: a row per specialty with ✕ «Quitar», then a field and an outlined «Agregar»;
  these go to the server at once, as its hint says, not with «Guardar»).
  New/edit clinic is a **page** of Clínicas
  (‹ back + "Nueva clínica"/"Editar clínica" as the title, "Guardar" at the end of that title row), not a modal.
  "Cambios sin guardar" sits beside "Guardar" (under the title below 600dp), which stays disabled until something changes. Ctrl/⌘+S saves, Esc goes back; leaving with
  changes by any path (‹, Esc, system back, bar, rail, clinic switch) asks "¿Descartar los cambios?". Deleting is not
  in the editor: it is in the row's ⋮ menu (confirm, then a snackbar "Se eliminó «X»" with Deshacer; the delete is logical). Deleting the active clinic opens the first
  remaining one, or "Crea tu clínica" if none is left.
- **Row options live behind ⋮** (`OverflowMenu`), never as a row of buttons: Clínicas (Usar esta clínica, Editar,
  Eliminar), patients (Eliminar paciente, also in the patient header), team (Quitar). Destructive items in `error`,
  always confirmed, then undoable from the snackbar. A row without options keeps an empty 48dp slot so columns align.
- **Equipo** (rail, or «Más» on phones, between Agenda and Clínicas; only for the administrator and branch heads): an intro
  line, then each branch's people under a teal location
  icon and its name, in one outlined list: initial, e-mail, "role · Tú / Aún no tiene cuenta", "Quitar" where the
  account may (confirm, then a snackbar with Deshacer). Under the list an outlined «Agregar persona» opens, in place, the
  "Agregar al equipo" block (e-mail, focused; Rol and Sucursal chips only when there is a choice; the hint that people
  without an account get access on sign-up; Cancelar · "Agregar"), which folds back once someone is added or on
  Cancelar (D2). No branches → an empty state pointing to "Editar clínica".
  For the administrator, a «Bitácora de accesos» line (`SettingRow` + outlined "Ver bitácora") at the end opens the
  access log (R-22) as a sub-page of Equipo: `SectionHeader` with ‹ back, its intro, the entries and "Cargar más".
  In Clínicas, someone else's clinic shows "Trabajador en Centro" in `primary` under its name and its ⋮ has only "Usar esta clínica".
- **Agenda › Horario (F8, `agenda/ScheduleEditor.kt`):** the agenda has two `SecondaryTabRow` tabs under its title,
  «Citas | Horario», the second only for accounts that may edit a schedule (R-21: administrator, branch heads, staff
  who see patients). «Horario» is a page, not a dialog: «Profesional» (only with more than one editable, own first),
  «Sucursal» (only with several branches: one branch's week at a time, the others' kept and saved with it) and «Citas
  de [20 min]» (the length new franjas get; changing it moves every franja that used the old one), then «Horario
  semanal»: an outlined block of seven day rows, Monday first. A row is the day, «Atiende» (a ≥48dp switch row; off
  drops the day's franjas, on brings them back), the franjas as `InputChip`s «08:00–12:00» (plus «· 30 min» when its
  length isn't the common one, and its specialty; click edits, ✕ removes, «Quitar» also as a screen-reader action),
  «+ Franja» and «Copiar a…» (Días laborables · Todos los días · Elegir días…). Below 600dp the chips flow under the
  day and its switch. A franja is edited in a small dialog: Desde / Hasta typed as «8», «830», «14:30» (`parseTime`,
  quarter-hour suggestions under the field, HH:mm once left) and, folded behind «Más opciones», its own length and
  specialty. Core's errors sit on the franja that causes them (`rangeIssues`): chip outlined in `error` with a warning
  icon, and a sentence under the day («08:00–12:00 se cruza con 10:00–13:00.»); a problem in another branch is named
  under the week. Under the block, one muted line per run of identical days («Lun–Vie 08:00–12:00 · 14:00–18:00 · 24
  citas por día», `weekSummary`). With no hours at all, a hint and an outlined «Usar horario típico» (Lun–Vie
  08:00–12:00 and 14:00–18:00) fill the week as unsaved changes. Then «Ausencias y vacaciones»: «20/12/2026 –
  03/01/2027 · Vacaciones» rows with ✕, and «Agregar ausencia» (dialog: Desde, Hasta (incluido), Motivo optional and
  never clinical). The page's one filled button is «Guardar horario» at the end of the title row at every width (as in
  the clinic editor; no FAB on this tab), disabled until something changed and nothing is wrong, with «Cambios sin
  guardar»; Ctrl/⌘+S saves; a failed save shows `DialogError` above the page; success says «Horario guardado» and
  reloads the agenda. Leaving with changes (the «Citas» tab, Esc, system back, another professional, destination,
  clinic, sign-out) asks «¿Descartar los cambios?». Ways in: the tab; Primeros pasos; Inicio's `ActionNotice`; the
  agenda's empty state for a professional without hours; Equipo's ⋮ «Horario» on people who see patients.
- **Eliminar cuenta:** last row of Mi perfil → Cuenta, outlined in `error`. Its dialog says the data is kept a
  year and then erased, and asks for the password; the login screen then shows the date the data will be erased.
  Signing in before that date reopens the account and says so ("Recuperamos tu cuenta…").
- **Clínicas list:** one outlined container, a row per clinic (the whole row opens the editor): logo, name + "Activa" badge, a meta line
  (RUC · phone · e-mail · sharing), then its branches one per line (location icon, name, "address · city · phone";
  "Falta la dirección" in `error` for branches made before addresses). "Usar esta clínica" / "Editar" on the right,
  under the row below 600dp. The logo slot is 96dp only when some clinic has a logo image. With
  clinics, the app opens on the first one. The header shows the **active clinic's logo and
  name** instead of Infinity Clinic (no logo → its initials on a `primary` rounded square). Logos are bound by height:
  wide ones keep their proportions (header: 28dp tall, up to 112dp wide, 64dp on phones), square ones get a frame.
  In the header, logo + "Clínica · Sucursal" (the branch muted) + chevron is the **clinic switcher**: a menu with every clinic (✓ on the active one),
  "Nueva clínica" and "Administrar clínicas" — same menu with a single clinic. For the administrator of a clinic with
  several branches, the active clinic lists "Todas las sucursales" and its branches under it (location icon, ✓ on the
  active one); heads and workers see their branch in the label only. The active branch is remembered per clinic on
  the device (the administrator starts on «Todas», a branch that no longer exists goes back to it): Agenda and the
  dashboard's day list show only its appointments, and a new patient or booking starts in it (still changeable);
  with «Todas» they ask. The text gives way before the search, the branch first, and shows whole in a tooltip when
  cut. **Below 600dp (A6)** the switcher names only where the person works: logo + the active **branch** (the clinic's
  name when there is no branch, or with «Todas»), so it isn't cut to «Centro Médico…»; the whole «Clínica · Sucursal»
  is in its tooltip, its accessibility label and the menu's first line. A wide logo without a branch stands alone.
  Search stays an icon button, the status pill icon-only, then the avatar. The window/tab title reads "<Clínica> — Infinity Clinic".
- **Header, the rest:** navigation is the bar or the rail (see Navigation); the header has no menu button. Switching clinic (switcher, list or `Ctrl/⌘+1–9`; `Alt/⌥` on the web, where browsers keep Ctrl+N and Ctrl+1–9) or branch (switcher only) shows "Ahora trabajas en «X»" with
  **Deshacer**. The status pill (Connection and sync) sits left of the avatar. Icon-only
  controls have tooltips; header and navigation controls draw a 2dp `primary` **focus ring** only after Tab/arrow keys, never after a click
  (`ui/Hints.kt: focusRing`). `?` / `F1` or "Atajos de teclado" in the account menu list every shortcut.
- **Errors:** patients that fail to load show an empty state with an outlined "Reintentar" (plus a snackbar with the same
  action). Cancelling the new-patient wizard with anything typed asks "¿Descartar este paciente?" first. In "Clínicas" the page action
  becomes "Nueva clínica" (a new clinic becomes the active one). Logos are picked with FileKit and shrunk to 256 px PNG in the app.
- **Patients:** load from the server for the active clinic (spinner while loading; switching clinics reloads). Saving keeps the modal open (button
  disabled) until the server answers; on failure it stays open with the data and a snackbar explains.
- **Server status:** "Sin conexión" as a snackbar when the server stops answering, persistent with "Reintentar";
  «Conectado con la clínica» only when the connection comes back after being lost in this session, never on start or
  sign-in.
- **Local drafts (H16):** the new-consultation and new-prescription forms keep a draft a second after the last change,
  per account, clinic and patient (and consultation, for prescriptions); corrections and reissues don't. Opening the
  form with one shows «Tienes un borrador de las HH:mm · Recuperar · Descartar» at the top of step 1. Saving or
  discarding the form drops it, and one older than 7 days is dropped unseen (H18). Drafts never leave the device and aren't clinical records (R-12); on the desktop they
  are written to its encrypted store (R-23), elsewhere they stay in memory and end with the app.
- **Clinical documents that fail to load** (prescriptions, certificates, consents in Historia clínica): one error line
  above the consultations with an outlined "Reintentar", never an empty list that reads as "none issued".
- **Desktop shortcuts:** `/` or `Ctrl/⌘+K` open search, `Ctrl/⌘+N` new patient, `Ctrl/⌘+Shift+N` the page's
  main action (whatever the filled title-row button or FAB is; its tooltip shows the keys; none → nothing),
  `Ctrl/⌘+Enter` the filled button of a step dialog's current step (Siguiente / Revisar / the save) or of the
  certificate and exam order forms (Revisar, then Emitir / Ordenar), only when enabled; `Esc` on a patient with no
  dialog open closes it (= ✕), on Agenda › Horario goes back to «Citas»; `Alt/⌥+1–6` the navigation destinations in rail order (those the account sees),
  desktop only. On the web the app's modifier is `Alt` (`Alt+N`, `Alt+Shift+N`, `Alt+1–9` clinics), so there are no
  destination digits. `Ctrl+Alt` is AltGr and never a shortcut. `/` and `?` act only when no field
  has focus (in a field they are typed; so is `⌥+digit` on Apple keyboards), `Ctrl/⌘` shortcuts and `F1` work everywhere. Picking a patient in search, or
  saving a new one, opens them from any page (pages that can't show a patient hand over to Pacientes).
- **Recovery phrase:** its dialog closes only with «Ya la guardé» once two groups are typed back: no Cancelar, Esc or
  click outside.
- **Icons:** Material Symbols paths as vector drawables in `composeResources/drawable` (`ic_*`), one style.

## Settings (Configuración)

`settings/SettingsScreen.kt`, saved per device (`SettingsStore`: SharedPreferences, java.util.prefs, NSUserDefaults,
localStorage); unset values follow the system.

- **Idioma:** Español / English (each named in its own language). Applies at once: a static `CompositionLocal`
  recomposes the tree without resetting state, so the open page and session stay. iOS applies it on next launch;
  web relies on the `navigator.languages` override in `index.html`.
- **Estilo:** Claro / Oscuro / Personalizado. Personalizado shows a color picker (saturation/brightness square, hue
  bar, hex field, 8 presets) and a Fondo (Claro/Oscuro) choice. Presets are 48dp radio buttons named by color («Azul»,
  never a hex code); the square reads its saturation and brightness and the hue bar (a 48dp target) works as a slider. The palette is derived from the color's hue
  (`customColorScheme` in `theme/Theme.kt`); primary's lightness is adjusted until its text reaches 4.5:1
  (`CustomThemeTest`). No primary page action on this page.
- **Servidor (D3):** on the desktop three titled groups with a hairline between them: **Servidor central** (the
  address; outlined «Guardar»), **Sincronización** (status, conflicts, the page's one filled button «Sincronizar
  ahora») and **Respaldos** («Respaldar ahora», «Restaurar…», then a folded «Frase de recuperación» row whose hint keeps
  a missing phrase in `error`; open, it holds the phrase button and «Restaurar desde otra computadora…»). Web and
  mobile only have the address.
