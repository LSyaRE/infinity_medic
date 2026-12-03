# Catálogo CIE‑10 (R-13)

El AM 115 exige la **CIE‑10 versión 2018** en español. `Cie10Data.kt` guarda el catálogo como texto
`código;título`, una línea por código, ordenado por código. `Cie10.kt` lo lee una sola vez.

## Estado: subconjunto, no el catálogo completo

No se encontró una edición en español de la CIE‑10 2018 en formato de datos (CSV/JSON) con una licencia que
permita incluirla en la app. La edición 2018 de la OPS (Publicación Científica 554) circula en PDF; las
publicaciones de la OPS suelen llevar licencias no comerciales, lo que no basta para un producto de pago.
**Por eso no se cargó el catálogo completo ni se generó ningún código.**

Mientras tanto hay **38 códigos de atención primaria**, copiados uno a uno del texto oficial:

- Fuente: OPS, *Clasificación estadística internacional de enfermedades y problemas relacionados con la
  salud, 10.ª revisión, Volumen 1* (Publicación Científica 554, ISBN 92 75 31554 X), copia en PDF publicada
  por el Instituto Nacional de Rehabilitación del Perú: <https://app.inr.gob.pe/cajaherramientas/download/51253>.
- Esa copia es la **edición de 1995**, no la de 2018 (la copia de 2018 del MINSA del Perú,
  <https://www.minsa.gob.pe/reunis/data/volumen1-2018.pdf>, no se pudo descargar). Antes de usarlos con
  pacientes, compara cada título con la edición 2018: entre ediciones la OMS cambió algunos títulos (por
  ejemplo, E11 pasó a «Diabetes mellitus tipo 2», y por eso E11 no está en la lista).

## Cómo cargar el catálogo completo

1. Conseguir el catálogo 2018 en español con licencia clara (pedirlo al MSP o a la OPS, o comprar la licencia).
2. Anotar aquí la fuente, la fecha y la licencia.
3. Reemplazar `CIE10_CSV` con el contenido `código;título` (repartido en varias constantes o en un archivo de
   recursos: la JVM no admite una constante de texto de más de 64 KB).
