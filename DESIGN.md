# Infinity Clinic — Design system

Direction: **clinical serene**. Calm, precise, generous whitespace. Cool neutrals tinted toward teal and a
single teal accent reserved for actions, focus and selection. The source of truth is
[`theme/Theme.kt`](app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/theme/Theme.kt); wrap every
screen in `ClinicTheme` and read colors, type and shapes from `MaterialTheme`, never hardcode them.

## Logo

An infinity sign whose two white loops meet at a mint (`#7FD3CC`) medical cross, on a `primary` teal rounded
square: continuous care + clinic. Master: `brand/logo.svg` (48×48, corner radius 12, stroke 3.4, round caps).
Copies: `composeResources/drawable/ic_logo.xml` (header at 28dp, desktop window icon via `ui/logoPainter()`),
web `favicon.svg`, Android adaptive icon (teal background + mark inside the 66dp safe zone) and legacy mipmaps,
iOS `app-icon-1024.png` (full-bleed square; iOS masks it). Change the geometry in `brand/build_logo.py` and run it: it rewrites every copy.
Keep the mark on teal; it is decorative next to the brand name (`contentDescription = null`).

## Color roles

| Role | Light | Dark | Use |
|---|---|---|---|
| `primary` | `#0F6E6A` | `#7FD3CC` | Primary buttons, links, focus. Use sparingly: one primary action per view. |
| `primaryContainer` | `#CDEBE7` | `#00504C` | Soft emphasis (empty-state icon disc). |
| `surface` | `#F6F8F8` | `#0F1514` | Screen canvas. |
| `surfaceContainerLowest` | `#FFFFFF` | `#0A0F0F` | Inputs and raised content on the canvas. |
| `onSurface` | `#161D1D` | `#DDE4E3` | Primary text. |
| `onSurfaceVariant` | `#3F4948` | `#BEC9C7` | Secondary text, icons. |
| `outlineVariant` | `#C7D0CF` | `#3F4948` | Dividers, resting input borders. |
| `error` | `#B3261E` | `#F2B8B5` | Errors only. |

Dark mode follows the system (`isSystemInDarkTheme()`) and is composed on its own: raised surfaces get lighter,
it is not an inversion of light.

## Typography

**Manrope** (OFL, bundled in `composeResources/font`, license in `composeResources/files/licenses`).
Headlines and titles SemiBold with slight negative tracking (-0.2 to -0.6sp); body Regular; labels SemiBold.
Hierarchy per screen: `titleLarge` brand in the top bar → `headlineMedium` page title → `titleLarge` section or
state title → `bodyMedium` supporting text.

## Shape & layout

- Corners: 8dp small (chips, hints), 12dp medium, 16dp large (inputs, cards). Pills only for small controls.
- Content lives in a centered column, max **960dp**, 24dp gutters. The top bar uses the same column, so brand and
  content share one axis.
- **≥600dp:** the primary action sits beside the page title. **<600dp:** it becomes an extended FAB (thumb zone).
- Elevation is declared once: a 1dp `outlineVariant` divider under the top bar, no shadows on content.

## Patterns

- **Shared components (`ui/`):** `LoadingButton` (filled button; a spinner in the label's place while it waits,
  disabled meanwhile), `ConfirmDialog` (yes/no before delete, remove or discard; confirm in `error`, "Cancelar" or
  "Seguir editando" beside it), `PasswordField` (masked, full width, password keyboard; an eye button shows or hides each field on its own),
  `DiagnosisPicker` (CIE‑10 search field by code or words, up to 8 matches below it; the only way to enter a diagnosis, R-13),
  `DateField` (read-only dd/mm/yyyy field with a calendar button; a click opens the Material date picker, limited to `min`..`max`; every date the user enters),
  `SettingRow` (label and one-line hint on the left, its button at the end; label in `error` when destructive),
  `CheckboxRow` (checkbox and its label as one toggle target; every yes/no option of a form),
  `StepDialog` (long form in steps: progress bar, "Paso n de m · …" and hint, Cancelar / Volver / Siguiente; new patient, consultation),
  `LabeledValue` (muted `labelMedium` label above its `bodyMedium` value; every read-only field, drops out when blank),
  `SectionHeader` (back arrow, `headlineSmall` title and the main action at the end; every screen that replaces the patient overview),
  `MfaCodeField` (second-factor code: number keyboard and sent on the sixth digit, or any keyboard when recovery codes are accepted; sign-in, enrolling, sync),
  `OverflowMenu` (⋮ with a row's secondary and destructive actions; draws nothing without actions),
  `WithTooltip` / `KeyHint` / `ShortcutsDialog` (`ui/Hints.kt`: shortcut hints, hidden without a keyboard),
  `logoPainter` (`ui/Logo.kt`: the mark for the window and the header),
  `ChoiceField` (read-only outlined field opening a menu of a few fixed options: branch, province, professional, day),
  `AppointmentRow` (time, patient by `displayLabel`, professional · note, status as icon + word in a small chip, ⋮ actions; cancelled and no-show struck through; agenda, a patient's «Citas», dashboard),
  `StatTile` (one headline figure: `labelLarge` label, `headlineMedium` value, optional one-line hint, outlined card; «—» for no data, never 0; the dashboard's counts). Use these instead of
  rebuilding them; see `CLAUDE.md` for when to extract a new one.
- **Empty state:** `ui/EmptyState.kt` — icon in a 72dp `primaryContainer` disc, `titleLarge` title, one line of
  guidance. No dead sentences. Inicio shows the dashboard (F10) until a patient is picked;
  the Patients screen shows `EmptyPatients` ("Aún no hay pacientes") when the list is empty.
- **Charts (F10, `dashboard/DailyBars.kt`):** drawn with Compose `Canvas`, no chart library. Colors only from
  `MaterialTheme.colorScheme`: `primary` completed, `secondary` pending, `error` only for no-shows, `outlineVariant`
  for the grid. Stacked bars with a 2dp surface gap between segments and a 4dp rounded top; a legend above; one
  `contentDescription` summing up the range; the same numbers in a table, always visible, below the chart.
- **Search palette (documentation-style):** the header shows an input-like trigger ("Buscar paciente…" + the shortcut:
  `⌘K` on Apple keyboards, `Ctrl K` elsewhere, no hint on phones/tablets; an icon button below 600dp). It opens a full-window overlay: 50% black backdrop over everything, panel max 640dp
  near the top, options below. When nothing matches, the highlighted option is "Agregar nuevo paciente «…»".
  ↑/↓ move, Enter picks, Esc or a backdrop click closes. The trigger and the panel are one shared element
  (`sharedBounds`): opening lifts the control out of the header and morphs it into the panel, closing morphs it
  back. Search is never visible twice.
- **Selected patient:** picking a patient in search replaces the empty state with the patient overview: initials
  avatar, name, document · age, then one button per record section (personal details, medical history,
  appointments, prescriptions, tests, allergies) in a 3/2/1-column grid by width. Search ignores accents and case.
- **Side menu:** a ☰ button left of the brand opens a modal navigation drawer (`AppDrawer.kt`): Inicio,
  Pacientes, Agenda, Clínicas, a divider, then Configuración; the current destination is highlighted. Esc or a backdrop
  click closes it. `MainScreen` is the shell (header, search, menu); only the body changes per destination.
- **Patients table:** outlined container, header row in `labelMedium`, rows with initials avatar, divider between
  rows, whole row clickable (opens the patient overview; ✕ returns to the table). ≥560dp: Nombre | Documento | Edad;
  narrower, the document moves under the name. Footer: "Mostrando 1–5 de 12 registros" on the left, "Página [n] de 3"
  plus previous/next icon buttons on the right (disabled at the ends); 5 rows per page. The page number is an
  editable field: Enter or leaving it jumps there; a page beyond the last goes to the last.
- **Consultations (`consultations/ConsultationsScreen.kt`):** "Historia clínica" in the overview opens them (health
  chain only, R-21). One card per current consultation (reason, author · date, details); ⋮ → "Corregir" opens the
  5-step form (motivo → signos vitales → examen → diagnósticos with `DiagnosisPicker` → plan) on its data and saves a
  new version (R-12). "Ver versiones anteriores (n)" lists the replaced ones, muted and marked "Reemplazada el …".
- **New patient modal (`NewPatientDialog.kt`):** opened by "Nuevo paciente", `Ctrl/⌘+N` or "Agregar nuevo paciente «…»"
  in search (prefills the name). A 4-step `StepDialog` (progress bar + "Paso n de 4 · título" + one-line hint) so it
  never shows more than ~4 fields at once: 1 Identificación (full name*, ID document*, date of birth* with picker
  and live age, biological sex* as chips), 2 Contacto (phone, email, address), 3 Contacto de emergencia (name,
  relationship, phone), 4 Salud (blood type chips, tap again to clear; allergies, chronic conditions, current
  medication). Only step 1 is required; the rest can be passed with "Siguiente". A step's errors appear when the
  user tries to leave it, then update live; space for the message is always reserved so fields don't jump.
  Vitals (weight, height, pressure) are not asked here: they belong to each consultation. Clicking outside doesn't close it (no lost typing); Esc
  and "Cancelar" do. On save the patient goes first in the list and their overview opens.
- **Pagination (reusable, `ui/Pagination.kt`):** hidden until the list fills one page. any paged list uses
  `val p = rememberPagination(items, pageSize)`, renders `p.pageItems` and ends with `PaginationBar(p)`.
- **Login first:** the app opens on the sign-in screen (logo, name, form centered and capped at 400dp, scrolls
  when space runs out); nothing else is reachable without a session. Signing out, or a token the server rejects
  ("Tu sesión terminó"), returns to it. Signed in, the header shows the person's photo, or a **neutral** initials
  avatar (`surfaceContainerHigh`, so the clinic stays the only colored mark), with a menu: photo, name and e-mail on
  top with the `RoleTag` of the active clinic under them, then "Mi perfil", "Atajos de teclado", "Cerrar sesión".
- **Mi perfil** (account menu → its own page, not in the side menu): a live header (avatar 72dp, name with a role pill (`RoleTag`: administrator in `primaryContainer`, head and worker in `secondaryContainer`), "cargo ·
  sucursal · clínica"), then the clinic form's sections: *Datos personales* (photo, name, phone), *Datos
  profesionales* (job/specialty, professional registration no.) with one "Guardar cambios" (Ctrl/⌘+S, discard guard
  like the clinic editor); *Seguridad* (Cambiar contraseña: current + new twice, signs out other devices) and *Cuenta*
  (sign-in e-mail, read only; Eliminar cuenta). Everything is optional. The team list shows the name, e-mail and job.
- **Clinics:** after sign-in, an account with no clinic sees "Crea tu clínica" (same centered layout as the login,
  capped at 640dp) with the clinic form, "Crear clínica" and "Cerrar sesión".
- **Clinic form (`ClinicForm`):** titled sections separated by a hairline, more room above a title than below:
  **Identidad** (logo picker, name*; its hint is the legend "Los campos con * son obligatorios."), **Contacto** (RUC |
  Teléfono, then Correo; optional; the RUC takes 13 digits, phones only digits, spaces and + - ( ), filtered as typed),
  **Sucursales** (one outlined 16dp block per branch, no title row: name* | phone, address* (teal location icon
  inside the field) | city; ✕ inside the name field, only on unsaved branches; "Agregar sucursal" is a full-width outlined button with 12dp corners,
  not a pill, and focuses the new name), **Pacientes** (the sharing switch; the whole row toggles it). Two columns from 560dp, stacked below.
  Supporting lines are always reserved so fields don't jump. Errors appear on the first save attempt (a branch with
  an error gets a red outline) and the form scrolls to the first one. New/edit clinic is a **page** of Clínicas
  (‹ back + "Nueva clínica"/"Editar clínica" as the title, no page action), not a modal. "Cambios sin guardar" sits
  beside "Guardar", which stays disabled until something changes. Ctrl/⌘+S saves, Esc goes back; leaving with
  changes by any path (‹, Cancelar, Esc, menu, rail, clinic switch) asks "¿Descartar los cambios?". Deleting is not
  in the editor: it is in the row's ⋮ menu (confirm, then a snackbar "Se eliminó «X»" with Deshacer; the delete is logical). Deleting the active clinic opens the first
  remaining one, or "Crea tu clínica" if none is left.
- **Row options live behind ⋮** (`OverflowMenu`), never as a row of buttons: Clínicas (Usar esta clínica, Editar,
  Eliminar), patients (Eliminar paciente, also in the patient header), team (Quitar). Destructive items in `error`,
  always confirmed, then undoable from the snackbar. A row without options keeps an empty 48dp slot so columns align.
- **Equipo** (drawer/rail, between Pacientes and Clínicas; only for the administrator and branch heads): an intro
  line, an outlined "Agregar al equipo" block (e-mail; Rol and Sucursal chips only when there is a choice; the hint
  that people without an account get access on sign-up; "Agregar"), then each branch's people under a teal location
  icon and its name, in one outlined list: initial, e-mail, "role · Tú / Aún no tiene cuenta", "Quitar" where the
  account may (confirm, then a snackbar with Deshacer). No branches → an empty state pointing to "Editar clínica".
  In Clínicas, someone else's clinic shows "Trabajador en Centro" in `primary` under its name and its ⋮ has only "Usar esta clínica".
- **Eliminar cuenta:** last row of Mi perfil → Cuenta, outlined in `error`. Its dialog says the data is kept a
  year and then erased, and asks for the password; the login screen then shows the date the data will be erased.
  Signing in before that date reopens the account and says so ("Recuperamos tu cuenta…").
- **Clínicas list:** one outlined container, a row per clinic (the whole row opens the editor): logo, name + "Activa" badge, a meta line
  (RUC · phone · e-mail · sharing), then its branches one per line (location icon, name, "address · city · phone";
  "Falta la dirección" in `error` for branches made before addresses). "Usar esta clínica" / "Editar" on the right,
  under the row below 600dp. The logo slot is 96dp only when some clinic has a logo image. With
  clinics, the app opens on the first one. The header and the drawer title show the **active clinic's logo and
  name** instead of Infinity Clinic (no logo → its initials on a `primary` rounded square). Logos are bound by height:
  wide ones keep their proportions (header: 28dp tall, up to 112dp wide, 64dp on phones), square ones get a frame.
  In the header, logo + name + chevron is the **clinic switcher**: a menu with every clinic (✓ on the active one),
  "Nueva clínica" and "Administrar clínicas" — same menu with a single clinic. The name gives way before the search
  and shows whole in a tooltip when cut. Below 600dp a wide logo stands alone (no name beside it; name in the tooltip). The window/tab title reads "<Clínica> — Infinity Clinic".
- **Header, the rest:** from 1200dp a **navigation rail** (Inicio, Pacientes, Clínicas; Configuración at the bottom; 96dp wide)
  replaces the ☰ button. Switching clinic (switcher, list or `Ctrl/⌘+1–9`; `Alt/⌥` on the web, where browsers keep Ctrl+N and Ctrl+1–9) shows "Ahora trabajas en «X»" with
  **Deshacer**. A red "Sin conexión" pill sits left of the avatar while the server is unreachable. Icon-only
  controls have tooltips; header and navigation controls draw a 2dp `primary` **focus ring** only after Tab/arrow keys, never after a click
  (`ui/Hints.kt: focusRing`). `?` / `F1` or "Atajos de teclado" in the account menu list every shortcut.
- **Errors:** patients that fail to load show an empty state with "Reintentar" (plus a snackbar with the same
  action). Cancelling the new-patient wizard with anything typed asks "¿Descartar este paciente?" first. In "Clínicas" the page action
  becomes "Nueva clínica" (a new clinic becomes the active one). Logos are picked with FileKit and shrunk to 256 px PNG in the app.
- **Patients:** load from the server for the active clinic (spinner while loading; switching clinics reloads). Saving keeps the modal open (button
  disabled) until the server answers; on failure it stays open with the data and a snackbar explains.
- **Server status:** snackbar on state change only; "disconnected" persists with a "Reintentar" action.
- **Desktop shortcuts:** `/` or `Ctrl/⌘+K` open search, `Ctrl/⌘+N` new patient.
- **Icons:** Material Symbols paths as vector drawables in `composeResources/drawable` (`ic_*`), one style.

## Settings (Configuración)

`settings/SettingsScreen.kt`, saved per device (`SettingsStore`: SharedPreferences, java.util.prefs, NSUserDefaults,
localStorage); unset values follow the system.

- **Idioma:** Español / English (each named in its own language). Applies at once: a static `CompositionLocal`
  recomposes the tree without resetting state, so the open page and session stay. iOS applies it on next launch;
  web relies on the `navigator.languages` override in `index.html`.
- **Estilo:** Claro / Oscuro / Personalizado. Personalizado shows a color picker (saturation/brightness square, hue
  bar, hex field, 8 presets) and a Fondo (Claro/Oscuro) choice. The palette is derived from the color's hue
  (`customColorScheme` in `theme/Theme.kt`); primary's lightness is adjusted until its text reaches 4.5:1
  (`CustomThemeTest`). No primary page action on this page.
