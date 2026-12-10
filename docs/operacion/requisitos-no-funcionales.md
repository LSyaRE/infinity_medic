# Requisitos no funcionales (cifras)

Supuestos de capacidad y servicio del servidor central y del escritorio. `supuesto` = sin confirmar; revísalo al pasar
de 5 clínicas. `confirmado (2026-12-09)` = respuesta del usuario de esa fecha. Lo que depende de la normativa no se
decide aquí: queda como pregunta para el **abogado**, citando el requisito (`docs/legal/requisitos-producto.md`).

## Cifras

| Métrica | Valor | Estado | De qué depende |
|---|---|---|---|
| Clínicas a 12 meses | 1–5 | confirmado (2026-12-09) | A07, A09, A13 |
| Pacientes por clínica | < 2.000 (< 10.000 en total) | confirmado (2026-12-09) | A09, F1 Tarea 5 (paginación) |
| Escritorios que sincronizan | 1–2 PCs por clínica (≤ 10 nodos) | confirmado (2026-12-09) | A09, A12 |
| Móvil y web | siempre conectados; solo el escritorio trabaja sin conexión (R-26) | confirmado (2026-12-09) | A09 |
| Alojamiento del central | híbrido según la clínica: AWS (RDS PostgreSQL, KMS, PITR) o servidor propio alcanzable por VPN/túnel, con el mismo servidor y `docker compose` | confirmado (2026-12-09) | A07, F2 |
| Base del central | PostgreSQL | confirmado (2026-12-09) | A07 |
| Modelo de la bitácora | una cadena por clínica | confirmado (2026-12-09) | A03, F6 |
| Retención de logs operativos | 30 días | confirmado (2026-12-09) | A12 |
| Copias del central | caducan a los 35 días como máximo | confirmado (2026-12-09); **abogado**: ¿es compatible con exportar y luego borrar todas las copias (R-33)? | A07, F2 |
| Sucursales por clínica | 1–5 (≤ 25 en total); con 1–2 PCs por clínica, en la práctica 1–2 sucursales con escritorio | supuesto | A09, A12 |
| Usuarios por clínica | 10–30 (≤ 150 en total); ~50 concurrentes en pico | supuesto | A07 (pool), F1 (límite de intentos) |
| Latencia del central | p95 < 300 ms lectura, < 800 ms escritura (por VPN/túnel, medir aparte) | supuesto | A12 (alertas) |
| Duración de una sync | < 10 s con < 500 cambios (< 2.000 pacientes: una pasada completa cabe) | supuesto | A09 |
| Disponibilidad del central | 99,5 % mensual (el escritorio cubre caídas, R-26) | supuesto | A12, F2 |
| RPO / RTO del central | 15 min / 4 h. En AWS, con PITR de RDS; en servidor propio, `pg_dump` + WAL archivado y copia fuera del equipo, a cargo de la clínica u operador | supuesto | A07, F2 |
| RPO del escritorio | intervalo de sync (5 min, `SyncUi.kt`) para lo sincronizado; respaldo diario para lo demás | supuesto | A14 |
| Consultas | ~25.000/año por clínica (~5 KB): ~125.000/año y ~0,6 GB/año con 5 clínicas (techo alto: ~12 por paciente y año con < 2.000 pacientes) | supuesto | A07 (índices) |
| Bitácora | ~250.000 líneas/año por clínica (sin lecturas de sync, A02): ~1,25 M/año, ~0,4 GB/año | supuesto | A03, F6 |
| Escaneos de consentimientos | ~5.000/año de ~0,5 MB por clínica: ~12,5 GB/año con 5 clínicas (~17 GB en Base64, como se guardan hoy). Con < 2.000 pacientes es probablemente un techo alto: medir en la primera clínica | supuesto | A13 |
| Tamaño a 15 años (5 clínicas) | ~15 GB de base sin escaneos + ~190 GB de escaneos (~250 GB si siguen en Base64 dentro de la base) | supuesto | A07, A13 |
| Respaldos del escritorio | 30 copias completas de la base (`LocalBackups.KEEP`) | hecho | A13, A14 |
| Retención de la bitácora R-22 | desconocida; al menos lo que dure la historia (15 años desde la última atención, R-30) | **abogado** | A03 |
| Residencia de datos y contrato de encargo (AWS y servidores propios) | sin decidir | **abogado** (R-60, R-64) | A07, F2 |

## Techos del código

Techos `ponytail:` que dependen de volumen (los de UI o idioma no), frente a las cifras de arriba. Estado a 2026-12-09.

| Techo | Dónde | ¿Lo supera la cifra? | Qué lo resuelve |
|---|---|---|---|
| La sync recorre todo en cada pasada («unos pocos miles») | `app/shared/.../sync/SyncEngine.kt:153`, `:424` | No: < 2.000 pacientes por clínica (confirmado) | A09 (sigue en P3) |
| Verificar y devolver toda la bitácora («~100k filas») | `server/.../audit/AccessLogStore.kt:143` | Sí: ~250.000 líneas/año por clínica lo pasa en ~5 meses | A03, F6 (paginar y puntos de control) |
| Reencadenar al terminar una clínica («~100k líneas») | `server/.../audit/AccessLogStore.kt:181` | Sí, por la misma razón | A03 (una cadena por clínica lo elimina) |
| Lista de pacientes sin paginar («unos pocos miles») | `server/.../patients/PatientRoutes.kt:90` | No por clínica (< 2.000); conviene igual para la web | F1 Tarea 5 |
| Sesiones en memoria | `server/.../auth/AuthRoutes.kt:21` | No por volumen (una instancia basta para 5 clínicas); sí cierra sesiones al reiniciar | F1/F2 si hay varias instancias |
| Sin migraciones | `server/.../Database.kt:430` | No es de volumen; bloquea cambiar columnas | A07 (Flyway) |
| Incidentes escaneados en Kotlin | `server/.../Database.kt:355` | No | — |
| Binarios en la base | `server/.../Database.kt:340` (`ConsentAttachments`), `:374` (`ClinicExports`) | Probablemente en 1–2 años si el supuesto de escaneos es real (techo de A13: central > 20 GB o `backups/` > 50 GB) | A13 bloque O |
| Logo en cada respuesta de `/clinics` | `server/.../clinics/ClinicRoutes.kt` (`answered`, `logoHash`) | Resuelto: viaja aparte por su hash, con `ETag` | A13 bloque L |

## Qué tarea usa cada fila

- A07 → «Base del central», «Alojamiento», «RPO / RTO», «Copias del central», «Tamaño a 15 años».
- A09 → «Pacientes por clínica», «Duración de una sync», «Escritorios».
- A12 → «Latencia», «Disponibilidad», «Retención de logs».
- A13 → «Escaneos», «Tamaño a 15 años».
