# S01 · Sincronización: bajar lo creado en el servidor

## Objetivo
Lo que se crea en el servidor desde otro dispositivo (pacientes, sucursales, personas del equipo, clínicas del
mismo dueño) también llega a la computadora. Hoy solo baja lo que cambió en registros que ya existen en los dos
lados.

## Estado actual
`SyncEngine` (`app:sync/SyncEngine.kt`) sube lo local y une campo por campo con base de tres vías. Lo que solo
existe en el servidor y no está en la base (`SyncState.base`) se ignora.

## Qué hacer
- Una pasada de bajada después de la subida. Lo que existe en el servidor, no localmente y **no está en la base**
  se crea localmente (con la API local), se mapea (`clinics` y `branches` de `SyncState`) y entra en la base.
- Lo que está en la base pero falta localmente se borró aquí: **no** se baja de nuevo; la subida ya lo borra allá.
- Pacientes: la sucursal remota se traduce a la local con el mapa inverso. Ojo: `create` local exige sucursal si
  la clínica tiene sucursales.
- Mantén el comportamiento actual de los conflictos.
- Amplía `app/desktopApp/src/test/.../SyncTest.kt`: crea un paciente en el servidor remoto, sincroniza y lo
  encuentra en local; sincronizar otra vez no lo duplica.

## Toca
`app:sync/SyncEngine.kt`, `SyncTest.kt`, README (sección de sincronización).

## Hecho cuando
`./gradlew :app:desktopApp:test` pasa con los casos nuevos.
