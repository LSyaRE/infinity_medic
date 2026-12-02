# Infinity Clinic — Design system

Direction: **clinical serene**. Calm, precise, generous whitespace. Cool neutrals tinted toward teal and a
single teal accent reserved for actions, focus and selection. The source of truth is
[`theme/Theme.kt`](app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/theme/Theme.kt); wrap every
screen in `ClinicTheme` and read colors, type and shapes from `MaterialTheme`, never hardcode them.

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

- **Empty state:** icon in a 72dp `primaryContainer` disc, `titleLarge` title, one line of guidance. No dead
  sentences.
- **Search palette (documentation-style):** the header shows an input-like trigger ("Buscar paciente…" + `Ctrl K`;
  an icon button below 600dp). It opens a full-window overlay: 50% black backdrop over everything, panel max 640dp
  near the top, options below. When nothing matches, the highlighted option is "Agregar nuevo paciente «…»".
  ↑/↓ move, Enter picks, Esc or a backdrop click closes. The trigger and the panel are one shared element
  (`sharedBounds`): opening lifts the control out of the header and morphs it into the panel, closing morphs it
  back. Search is never visible twice.
- **Selected patient:** picking a patient in search replaces the empty state with the patient overview: initials
  avatar, name, document · age, then one button per record section (personal details, medical history,
  appointments, prescriptions, tests, allergies) in a 3/2/1-column grid by width. Sample data carries a
  "Datos de ejemplo" badge. Search ignores accents and case.
- **Side menu:** a ☰ button left of the brand opens a modal navigation drawer (`AppDrawer.kt`): Dashboard,
  Pacientes, Clínicas, a divider, then Configuración; the current destination is highlighted. Esc or a backdrop
  click closes it. `MainScreen` is the shell (header, search, menu); only the body changes per destination.
- **Patients table:** outlined container, header row in `labelMedium`, rows with initials avatar, divider between
  rows, whole row clickable (opens the patient overview; ✕ returns to the table). ≥560dp: Nombre | Documento | Edad;
  narrower, the document moves under the name.
- **Session:** signed out shows a text button "Iniciar sesión"; signed in shows an initials avatar with a menu.
- **Server status:** snackbar on state change only; "disconnected" persists with a "Reintentar" action.
- **Desktop shortcuts:** `/` or `Ctrl/⌘+K` open search, `Ctrl/⌘+N` new patient.
- **Icons:** Material Symbols paths as vector drawables in `composeResources/drawable` (`ic_*`), one style.
