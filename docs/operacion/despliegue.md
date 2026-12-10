# Despliegue y operación del servidor central (F2, A07)

Cómo poner en marcha, actualizar, respaldar y restaurar el servidor central. Requisitos: R-22 (bitácora), R-23
(seguridad), R-32 (borrado de contacto), R-33 (terminación y conservación). Monitorización y alertas:
[monitorizacion.md](monitorizacion.md). Incidentes: [incidentes.md](incidentes.md). Si el central se cae, las
clínicas siguen [contingencia.md](contingencia.md).

**Alojamiento híbrido** (decisión del 2026-12-09). Cada clínica usa uno de estos dos caminos, y nada de lo que
sigue es exclusivo de un proveedor:

| | Servicio gestionado (p. ej. AWS RDS PostgreSQL) | Servidor propio de la clínica |
|---|---|---|
| Base | PostgreSQL gestionado, `sslmode=verify-full` | Contenedor `postgres:17` del compose |
| Acceso | Caddy con dominio, o túnel/VPN | Caddy con dominio, o túnel/VPN |
| Cifrado en reposo (R-23) | El del proveedor (p. ej. KMS) | Disco del host cifrado (LUKS/BitLocker) |
| Respaldo | PITR del proveedor, 7–35 días | `deploy/backup.sh` diario + copia fuera del equipo |
| Prueba de restauración | Instancia temporal + `verify-restore` | `deploy/restore-test.sh` semanal |

Todos los comandos se ejecutan desde la raíz del repositorio, en el equipo del servidor.

## 1. Requisitos

- Linux con Docker Engine y el plugin `docker compose`, y `systemd-journald` (logs, sección 10).
- **Con dominio:** un nombre (p. ej. `api.clinica.ec`) que apunte al servidor y los puertos 80 y 443 abiertos.
  Caddy obtiene y renueva el certificado.
- **Detrás de un túnel o VPN** (sin puertos abiertos): el túnel termina TLS y llega a `caddy:80`. En `.env`:
  `CLINIC_DOMAIN=:80` y `CADDY_TRUSTED_PROXIES` con el rango del túnel (p. ej. `private_ranges`), para que la IP
  real del cliente llegue al límite de intentos de inicio de sesión.
- Base: un PostgreSQL gestionado con PITR (recomendado; proveedor pendiente, pregunta 2 de A00) o el contenedor
  `postgres` del compose.

## 2. Primer despliegue

```bash
cp deploy/.env.example deploy/.env
chmod 600 deploy/.env
openssl rand -base64 32   # POSTGRES_PASSWORD y CLINIC_DB_PASSWORD (el mismo valor)
openssl rand -hex 32      # OPERATOR_TOKEN
openssl rand -hex 32      # METRICS_TOKEN
# Edita deploy/.env: CLINIC_WEB_ORIGINS, CLINIC_DOMAIN, BACKUP_COPY_HOST_DIR y los valores de arriba.
docker compose -f deploy/docker-compose.yml up -d --build
docker compose -f deploy/docker-compose.yml ps    # postgres, server y caddy "healthy"
```

- Todos los secretos van también al gestor de secretos de la empresa. `deploy/.env` nunca se versiona.
- **Servicio gestionado:** borra el servicio `postgres` y la línea `CLINIC_DB_URL` de `server` en
  `deploy/docker-compose.yml`, y pon en `.env`
  `CLINIC_DB_URL=jdbc:postgresql://<host>:5432/<base>?sslmode=verify-full`. Sin `sslmode` el servidor no arranca
  (R-23, en tránsito).
- Sin `CLINIC_WEB_ORIGINS` (orígenes `https://…` de la app web, separados por comas) el servidor no arranca: así
  nunca queda abierto a cualquier web (R-23).
- **Cifrado en reposo (R-23) y quién guarda la clave:**
  - gestionado: lo cifra el proveedor con su servicio de claves (en AWS, KMS); la clave la administra la cuenta
    del proveedor de la empresa;
  - servidor propio: el disco del host, el volumen `pg_data` y la carpeta de volcados (`/var/backups/clinic`)
    van en discos cifrados, y el operador guarda la frase de paso en el gestor de secretos;
  - sin esa clave no se recuperan ni la base ni los volcados.

Comprobación:

```bash
curl -I https://<dominio>/health                                   # 200 y strict-transport-security
curl -o /dev/null -w "%{http_code}\n" https://<dominio>/metrics    # 404: solo se lee por la red interna
docker compose -f deploy/docker-compose.yml port postgres 5432     # nada: la base no se publica
docker compose -f deploy/docker-compose.yml exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "SELECT version, success FROM flyway_schema_history"'
```

## 3. Actualizar

1. Copia previa: con PITR, anota la hora (UTC); en servidor propio, `deploy/backup.sh`.
2. `git pull`
3. `docker compose -f deploy/docker-compose.yml up -d --build`

Flyway migra al arrancar; en PostgreSQL cada migración es transaccional, y si falla el servidor no arranca y la
base queda como estaba. Los escritorios migran solos tras su respaldo verificado (A07). Si la versión nueva sube
`MIN_CLIENT_VERSION` (A06), publica antes los instaladores nuevos.

**Segundo factor (F4, R-24).** El central exige MFA a la cadena sanitaria y a los administradores salvo con
`CLINIC_REQUIRE_MFA=false`. Orden: (1) apps con A06 instaladas en todos los equipos; (2) apps con F4; (3) central
con F4 y `MIN_CLIENT_VERSION` subida a la versión del punto 2; (4) por último, quitar `CLINIC_REQUIRE_MFA=false`
cuando el personal sepa que se le pedirá activarlo. Reiniciar el MFA de una cuenta: `docs/operacion/incidentes.md`.

## 4. Reiniciar

```bash
docker compose -f deploy/docker-compose.yml restart server
```

Las sesiones están en la base (F1): nadie tiene que volver a iniciar sesión.

## 5. Respaldos (A07)

**Retención máxima: 35 días** (R-33; pendiente de confirmar con el abogado). Tras terminar una clínica, sus datos
siguen en las copias hasta que caducan; se dice en la terminación.

### Servicio gestionado

- PITR activado, retención entre 7 y 35 días, RPO de minutos. Copias cifradas con la clave del proveedor.
- **Prueba mensual** (como mínimo): restaura el PITR en una instancia temporal y ejecuta

  ```bash
  docker compose -f deploy/docker-compose.yml run --rm server verify-restore "jdbc:postgresql://<instancia-temporal>:5432/<base>?sslmode=verify-full"
  ```

  El resultado queda en `ops_checks` de la base viva y la alerta de [monitorizacion.md](monitorizacion.md)
  salta si falla o si pasan más de 8 días sin prueba (con prueba mensual, ajusta ese umbral). Borra la instancia
  temporal después.

### Servidor propio

`cron` del host (`crontab -e` como un usuario del grupo `docker`):

```cron
30 2 * * * /opt/infinity-clinic/deploy/backup.sh >> /var/log/clinic-backup.log 2>&1
0 4 * * 0 /opt/infinity-clinic/deploy/restore-test.sh >> /var/log/clinic-restore-test.log 2>&1
```

- `backup.sh`: `pg_dump -Fc` a `/var/backups/clinic/clinic-<fecha>.dump` (comprobado con `pg_restore --list`),
  copia a `BACKUP_COPY_HOST_DIR` (un disco remoto montado: otro equipo, NAS o almacenamiento de objetos), y borra
  los volcados de más de `BACKUP_RETENTION_DAYS` (35) en los dos sitios. Sin `BACKUP_COPY_HOST_DIR` avisa en el
  log: una copia solo en el mismo equipo no sirve si el equipo se pierde.
- `restore-test.sh`: restaura el último volcado en `clinic_restore_test`, ejecuta `verify-restore` (hay
  pacientes y la bitácora verifica) y borra la base de prueba. Siempre registra el resultado en `ops_checks`,
  también si no hay volcado o `pg_restore` falla.
- Para un RPO menor que un día, añade archivado de WAL (`archive_mode`, `archive_command` hacia la copia fuera
  del equipo). No va en el compose por defecto.
- El script no cifra: los discos de `/var/backups/clinic` y de `BACKUP_COPY_HOST_DIR` deben estarlo (R-23).
  Compruébalo al instalar (`lsblk -f`, `cryptsetup status`).

## 6. Restaurar

**Siempre** `adopt-restore` antes de apuntar `CLINIC_DB_URL` a la copia: reaplica los borrados de contacto
(R-32) y las terminaciones (R-33) hechos después de la copia, trae las líneas de bitácora que le faltan con una
línea `RESTORE` de quien restaura (R-22) y renueva la época, para que la sync de los escritorios no borre en el
central lo que la restauración quitó (A09).

Servidor propio:

```bash
docker compose -f deploy/docker-compose.yml exec -T postgres sh -c 'createdb -U "$POSTGRES_USER" clinic_restored'
docker compose -f deploy/docker-compose.yml exec -T postgres sh -c 'pg_restore --no-owner -U "$POSTGRES_USER" -d clinic_restored' < /var/backups/clinic/<volcado>.dump
docker compose -f deploy/docker-compose.yml run --rm server adopt-restore jdbc:postgresql://postgres:5432/clinic_restored <tu-email>
docker compose -f deploy/docker-compose.yml stop server
docker compose -f deploy/docker-compose.yml exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d postgres -c "ALTER DATABASE \"$POSTGRES_DB\" RENAME TO before_restore_$(date +%Y%m%d)" -c "ALTER DATABASE clinic_restored RENAME TO \"$POSTGRES_DB\""'
docker compose -f deploy/docker-compose.yml up -d server
```

Servicio gestionado: restaura el PITR en una instancia nueva, ejecuta `adopt-restore` con su URL
(`…?sslmode=verify-full`) y después cambia `CLINIC_DB_URL` en `.env` y `docker compose … up -d server`.

- La base sustituida se conserva como `before_restore_<fecha>` y se borra a los 30 días (R-32: guarda contactos
  borrados desde entonces). Si su bitácora no verificaba, la copia lleva una línea `LOG_BROKEN` que la nombra
  `before-restore-<fecha>`.
- Si la base viva no responde, `adopt-restore` se niega. `--without-current` sigue sin ella y **pierde** los
  borrados, terminaciones y líneas de bitácora posteriores a la copia: úsalo solo si la base viva se perdió del
  todo, y anótalo como incidente ([incidentes.md](incidentes.md)).
- Comprobación: `GET /clinics/{id}/access-log` (como administrador) muestra la línea `RESTORE`, y `/health`
  trae una `epoch` distinta de la anterior.

## 7. Rotar secretos

`OPERATOR_TOKEN`, `METRICS_TOKEN` y `CLINIC_DB_PASSWORD`: edita `deploy/.env` y

```bash
docker compose -f deploy/docker-compose.yml up -d server
```

`CLINIC_DB_PASSWORD` antes también en PostgreSQL:
`docker compose -f deploy/docker-compose.yml exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "ALTER ROLE \"$POSTGRES_USER\" PASSWORD '"'"'<nueva>'"'"'"'`
(y `POSTGRES_PASSWORD` con el mismo valor). `ACCESS_LOG_KEY` (F6) no se rota: ver [incidentes.md](incidentes.md).

## 8. Revocar todas las sesiones ante un incidente

El procedimiento de [incidentes.md](incidentes.md) (F1): las sesiones están en la tabla `sessions` y se revocan
sin reiniciar.

## 9. Publicar las apps (F2 T6)

- Versión: `clinic.version` en `gradle.properties` (A06), o `-Pclinic.version=1.0.1`.
- URL del central: `-Pclinic.serverUrl=https://<dominio>` (solo `https://`; sin ella, la app apunta a su servidor
  local de desarrollo). El escritorio siempre usa su servidor local.
- **Android:** `./gradlew :app:androidApp:assembleRelease -Pclinic.serverUrl=https://<dominio> -Pclinic.versionCode=<n>`,
  con `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` y `ANDROID_KEY_PASSWORD` en el
  entorno (sin ellas sale sin firmar). Sube `versionCode` en cada publicación. Antes de publicar, instala el APK y
  **inicia sesión**: el release va minificado con R8.
- **Windows:** `./gradlew :app:desktopApp:packageMsi -Pclinic.version=<versión>` y firma el `.msi`:
  `signtool sign /fd SHA256 /tr <URL de la TSA> /td SHA256 /a <msi>`. El `upgradeUuid` fijo hace que el MSI
  nuevo sustituya al instalado.
- **macOS:** `MAC_SIGN_IDENTITY="Developer ID Application: …" ./gradlew :app:desktopApp:packageDmg`.
- Iconos: `python brand/build_logo.py` regenera `brand/out/`.

## 10. Logs (A01)

- El servidor escribe solo en la salida estándar, sin datos de pacientes. El compose los manda a journald
  (`journalctl CONTAINER_TAG=infinity-clinic-server`). **Retención: 30 días**: en `/etc/systemd/journald.conf`,
  `MaxRetentionSec=30day`, y `systemctl restart systemd-journald`.
- `LOG_LEVEL=DEBUG` y `LOG_SQL_LEVEL=DEBUG` vuelven a imprimir datos. Solo en desarrollo, con datos de prueba;
  **nunca** en el `.env` de producción.

## 11. Monitorización

[monitorizacion.md](monitorizacion.md) (A12). `/metrics` solo se lee desde la red interna, con
`Authorization: Bearer <METRICS_TOKEN>` (Caddy responde 404 desde fuera): por ejemplo, un Prometheus en la misma
red de Docker que lea `http://server:9090/metrics`.
