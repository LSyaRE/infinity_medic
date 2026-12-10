# Monitorización del servidor central (A12)

Qué se mide, dónde se lee y cuándo avisar. Pensado para **1–5 clínicas** con una instancia del central: umbrales
absolutos, no porcentajes. Sin trazas. Requisitos: R-23 (seguridad), R-25 (incidentes), R-26, R-46 (sin datos de
pacientes).

## 1. Qué se mide y dónde

| Punto | Qué responde | Quién lo usa |
|---|---|---|
| `GET /health/live` | 200 si el proceso atiende | Proxy / orquestador (reinicio) |
| `GET /health/ready` | 200 si además la base responde a `SELECT 1` en 1 s; 503 si no | Proxy (sacar de rotación) y alerta |
| `GET /health` | `service`, `version`, `epoch` | Las apps instaladas (no cambiar su forma) |
| `GET /metrics` | Métricas Prometheus (texto) | Prometheus, por la red interna |

- `/metrics` solo existe si el servidor arranca con `METRICS_TOKEN`; Prometheus envía
  `Authorization: Bearer <METRICS_TOKEN>`. Sin la variable responde 404. El servidor que va dentro del escritorio
  nunca lo expone. Caddy (F2 Tarea 3) debe responder 404 a `/metrics` desde fuera.
- `/health*` y `/metrics` no piden la cabecera de versión de la app (A06).

**Lista blanca de etiquetas.** Ninguna métrica lleva documento, nombre, e-mail, diagnóstico ni texto libre. Solo:
la ruta **con plantilla** (`/clinics/{id}/patients/{document}`, pasada por `redactedPath`), el método y el estado
HTTP, `clinic` (id interno), `node` (UUID del equipo) y nombres de `enum`. Las llamadas a rutas que no existen
comparten la serie `route="n/a"`. La bitácora de accesos (R-22) **no** es observabilidad: nunca va a Prometheus.

Métricas disponibles hoy:

- `ktor_http_server_requests_seconds{route,method,status}` (latencia y número de respuestas);
- `login_failures_total` (contraseña o cuenta incorrecta en `/auth/login`) y `rate_limited_total` (intentos
  bloqueados con 429, F1);
- `access_log_verified{clinic}` (1 si la bitácora de la clínica verificó en la última pasada; la escribe cada hora
  el job `verify-access-logs`), `backup_restore_test_ok` (1 si la última prueba de restauración pasó:
  `verify-restore`, ver [despliegue.md](despliegue.md) sección 5) y `ops_check_age_seconds{check}` (tiempo desde
  la última ejecución de cada comprobación). Se leen de la tabla `ops_checks` en cada lectura de `/metrics`;
- `node_last_sync_age_seconds{clinic,node}` y `node_backup_age_seconds{clinic,node}`: lo que cada escritorio
  informa al terminar su sync (`POST /clinics/{id}/telemetry`; el administrador lo ve en `GET /clinics/{id}/nodes`).
  Un escritorio que nunca informó no aparece: compara con la lista de equipos de la clínica;
- las de la JVM que añade Micrometer.

Pendientes: `sync_import_lines_total`, `sync_import_broken_total` (A04).

## 2. SLO supuesto (A17)

- Disponibilidad: **99,5 %** mensual de `/health/ready`.
- Latencia: **p95 < 300 ms** en lecturas (`GET`).

## 3. Alertas (umbrales absolutos)

| Condición | Gravedad | Qué hacer |
|---|---|---|
| `/health/ready` ≠ 200 durante 5 min | Alta | Revisar la base y el proceso |
| ≥ 5 respuestas 5xx en 10 min | Alta | Logs del servidor (sin datos de pacientes, A01) |
| `node_last_sync_age_seconds > 86400` en día laborable | Media | Llamar a la sucursal: lleva un día sin subir datos (R-26) |
| `ops_check_age_seconds{check="backup_restore_test"} > 8 días`, o `backup_restore_test_ok == 0` | Alta | La prueba de restauración no corre o falla |
| `access_log_verified == 0` | **Incidente R-25** | La bitácora de esa clínica está rota: seguir [incidentes.md](incidentes.md) (aviso a la clínica en 2 días) |

Ejemplo de regla para 5xx:

```yaml
- alert: Errores5xx
  expr: sum(increase(ktor_http_server_requests_seconds_count{status=~"5.."}[10m])) >= 5
```

## 4. Retención de los logs operativos

**30 días** (decidido el 2026-12-09). El servidor escribe sus logs solo en la salida estándar; los guarda y borra
quien los recoge (por ejemplo, journald con `MaxRetentionSec=30day`, o el colector del alojamiento). Estos logs no
llevan datos de pacientes (A01), pero igual no se guardan más. La bitácora de accesos (R-22) no es un log
operativo y tiene su propia conservación.

## 5. Quién recibe las alertas

**Pendiente.** Depende del alojamiento (pregunta 2 de A00): hay que decir quién aloja Prometheus/Grafana y a quién
llegan los avisos. Una alerta R-25 debe llegar a alguien que pueda avisar a la clínica en 2 días.
