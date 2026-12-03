# S05 · Sincronizar consultas y documentos clínicos

**Requisito:** R-12 · Los registros clínicos son inmutables, así que se sincronizan **solo agregando**, sin
conflictos.

## Objetivo
Las consultas (T19) y, cuando existan, los consentimientos (T22), las recetas (T23) y los certificados (T24)
creados en la computadora se suben al servidor.

## Qué hacer
- En `SyncEngine`, después de los pacientes: cada registro clínico local que no esté en la base se crea en el
  servidor, con su paciente y su clínica mapeados, y entra en la base (clave `consultation:<idLocal>` → id remoto).
  Un mapa de ids `consultations` en `SyncState`.
- Las correcciones (`replacesId`) se suben después de la original, traduciendo `replacesId` al id remoto.
- **El servidor debe aceptar el autor y la fecha originales** cuando quien sube es la propia cuenta autora.
  Añade un campo opcional para eso, validado: solo el mismo correo que el token, y con una fecha no futura. Si no,
  la sincronización falsearía quién lo hizo y cuándo (R-11).
- Nunca se editan ni se borran registros clínicos en el servidor por sincronizar.

## Toca
`app:sync/SyncEngine.kt`, las rutas de consultas del servidor (T19), `SyncTest.kt`.

## Hecho cuando
Un test crea una consulta y su corrección en local, sincroniza, y el servidor tiene las dos, enlazadas, con el
autor y la fecha originales.
