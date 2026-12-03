# S02 · Sincronización: clínicas donde la cuenta es miembro

## Objetivo
Un jefe de sucursal o un trabajador que registra pacientes en la computadora también los sube, aunque la clínica
no sea suya.

## Estado actual
`SyncEngine` solo sincroniza las clínicas donde la cuenta es administradora (`ownClinics()` filtra por
`isAdmin`). El mapa de ids local→remoto vive en el estado de cada cuenta
(`sync-<servidor>-<correo>.json`), así que un miembro no sabe qué clínica remota corresponde a la local.

## Qué hacer
- Separa el mapa de ids de clínicas y sucursales en un archivo **por servidor** (compartido por todas las cuentas
  de la computadora), y deja en el archivo de cada cuenta solo su base y sus conflictos. Migra el formato actual.
- Para las clínicas donde la cuenta es miembro: si la clínica está mapeada (porque el dueño ya sincronizó desde
  esta computadora), sube y une los pacientes de **su** sucursal. No toques la clínica, las sucursales ni el equipo:
  el servidor no le deja.
- Si no está mapeada, muéstralo en la sección de sincronización: «La clínica X se sincronizará cuando su
  administrador la sincronice desde esta computadora».

## Toca
`app:sync/SyncEngine.kt`, `app:sync/SyncController.kt`, `app:sync/SyncUi.kt`, strings, `SyncTest.kt`.

## Hecho cuando
Un test con dos cuentas (dueño y trabajador): el dueño sincroniza, el trabajador registra un paciente,
sincroniza, y el paciente aparece en el servidor en la clínica correcta.
