# Instrucciones para Claude

## Normativa (Ecuador)

Antes de tocar pacientes, historias clínicas, consultas, documentos (recetas, certificados,
consentimientos, PDF), permisos/roles, borrados, exportaciones, notificaciones, sucursales o
facturación, lee `docs/legal/README.md` y sigue sus instrucciones: requisitos `R-xx` en
`docs/legal/requisitos-producto.md`, cítalos cuando decidan algo, y avisa si una petición choca con
uno. Si existe `docs/legal/ALERTA.md`, menciónalo. Esos archivos solo se editan en la revisión
mensual (`docs/legal/REVISION.md`) o si el usuario lo pide.

## Componentes reutilizables

Si un trozo de UI (o de lógica) aparece **3 o más veces**, o lo vas a copiar por segunda vez, conviértelo
en un componente reutilizable en vez de duplicarlo. Antes de escribir uno nuevo, busca en
`app/shared/src/commonMain/kotlin/com/luminesway/infinityclinic/ui/`: puede que ya exista
(`OverflowMenu`, `EmptyState`, `Pagination`, `Hints`, `Logo`).

- **Dónde:** compartido entre pantallas → `ui/`, un archivo por componente. Usado solo dentro de una
  sección → archivo de esa sección (`patients/`, `clinics/`…), `private` o `internal`.
- **No abstraigas de más:** dos usos parecidos no son un componente. Sin parámetros "por si acaso":
  solo los que los usos reales necesitan.
- Al extraerlo, reemplaza **todas** las copias en el mismo cambio.

### API del componente (guías de Compose de Android)

- Nombre en PascalCase y sustantivo (`PatientCard`, no `ShowPatient`). No devuelve nada.
- Orden de parámetros: obligatorios → `modifier: Modifier = Modifier` (primer opcional) → opcionales
  → lambda de contenido (`content: @Composable () -> Unit`) al final.
- `modifier` se aplica una sola vez, al elemento raíz.
- El estado lo pasa quien llama (`value` + `onValueChange`), el componente no lo guarda por su cuenta.
- Colores, tipografía y formas salen de `MaterialTheme` / `DESIGN.md`, nunca valores fijos.
- Textos con `stringResource`, en `values/strings.xml` (es) y `values-en/strings.xml` (en).

### Cómo documentarlo (KDoc)

Cada componente público lleva KDoc, en inglés como el resto del código:

1. **Primera frase:** qué es y para qué sirve. Es el resumen que muestra el IDE.
2. **Cuándo usarlo** (y cuándo no, si hay una alternativa parecida en `ui/`).
3. **Comportamiento poco evidente:** qué pasa con listas vacías, estados deshabilitados, etc.
4. **`@param`** por cada parámetro que no sea evidente por su nombre; siempre para los lambdas
   (cuándo se llaman) y los slots (qué se espera dentro). `modifier` puede omitirse.
5. Enlaza tipos relacionados con `[Nombre]`.
6. Añade un `@Preview` en el mismo archivo si el componente es visual.

Documenta el *por qué* y el contrato, no repitas la firma.

```kotlin
/**
 * The ⋮ button of a row or header: its options in a menu instead of a row of buttons.
 *
 * Use it for secondary or destructive actions; keep the main action visible as a button.
 * Nothing is drawn when [actions] is empty, so rows without options still line up.
 *
 * @param actions the menu options, in display order. [MenuAction.destructive] ones use the error color.
 */
@Composable
fun OverflowMenu(actions: List<MenuAction>, modifier: Modifier = Modifier)
```

Si añades un componente a `ui/`, añádelo también en una línea a la sección *Patterns* de `DESIGN.md`.
