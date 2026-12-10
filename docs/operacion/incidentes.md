# Procedimiento ante una vulneración de datos (R-25)

Infinity Clinic es **encargado** del tratamiento; cada clínica es **responsable**. Ante una vulneración,
Infinity Clinic avisa a cada clínica afectada en **2 días** (LOPDP art. 43; SPDP‑2026‑0040‑R art. 11) y es la
clínica quien notifica a la autoridad y a los pacientes. Base legal: `docs/legal/proteccion-datos.md` §6.

## Plazos

| Quién | A quién | Plazo | Cómo |
|---|---|---|---|
| Infinity Clinic | Cada clínica afectada | **2 días** desde que se conoce | **Correo** al administrador de la clínica (medio que fija el art. 11, salvo que el contrato diga otro) **y** aviso en la app |
| La clínica | SPDP, ARCOTEL, organismo de control y CSIRT | 5 días (término) | Portal **servicios.spdp.gob.ec** |
| La clínica | Pacientes, si hay riesgo para sus derechos | 3 días | Medio de la clínica |

Infinity Clinic **no** avisa a los pacientes: el aviso va a la clínica (R-46: ningún correo o notificación al
paciente lleva datos clínicos).

## Pasos

1. **Detectar.** Cualquier persona del equipo que vea un indicio (acceso indebido, fuga, pérdida de un equipo o
   respaldo, error que expone datos de otra clínica) lo comunica de inmediato al **responsable de operaciones**.
   Se anota la hora: desde ahí corren los 2 días.
2. **Contener.** Operaciones corta el acceso (revoca tokens, cierra el puerto, cambia credenciales) y conserva las
   evidencias (registros, copias) sin alterarlas. Revocar tokens no pide reiniciar: las sesiones están en la tabla
   `sessions` (`DELETE FROM sessions;` cierra todas; `... WHERE email = '...'`, las de una cuenta).
3. **Decidir.** El responsable de operaciones, con quien lleve la protección de datos, confirma si es una
   vulneración, qué clínicas afecta (sus `id`) y qué datos. Ante la duda, se avisa.
4. **Avisar a las clínicas** (antes de 2 días):
   - Correo al administrador de cada clínica afectada con la plantilla de abajo.
   - El mismo texto en la app, con el token de operador:

     ```sh
     curl -X POST https://<servidor>/admin/incidents \
       -H "X-Operator-Token: $OPERATOR_TOKEN" -H "Content-Type: application/json" \
       -d '{"title":"…","body":"…","affectedClinicIds":[12,34]}'
     ```

     El administrador de cada clínica ve un aviso fijo en la cabecera hasta pulsar «Entendido». El servidor
     guarda cuándo se creó el aviso (`incidents.created_at`) y cuándo y quién lo leyó en cada clínica
     (`incident_acks`): es la constancia del plazo.
   - `OPERATOR_TOKEN` es una variable de entorno del servidor, larga y aleatoria, que solo conoce operaciones. Sin
     ella la ruta no existe (404).
5. **Seguir.** Si una clínica no ha dado «Entendido» en 24 horas, se la llama por teléfono. Cuando se sepa más, se
   envía un aviso nuevo (los avisos no se editan).
6. **Cerrar.** Informe interno: causa, alcance, medidas tomadas y qué se cambia para que no se repita.

## Reiniciar el segundo factor de una cuenta (F4, R-24)

Para quien perdió el móvil **y** sus códigos de recuperación. No es una vulneración, pero el reinicio abre la cuenta
con solo la contraseña, así que:

1. **Verificar la identidad fuera del sistema** antes de nada: llamada al número que la clínica tiene registrado
   para esa persona y confirmación del administrador de su clínica (por correo). Nunca por un correo o mensaje
   que llegue sin más: es el camino típico de quien roba cuentas.
2. Reiniciar:

   ```sh
   curl -X POST https://<servidor>/admin/mfa-reset \
     -H "X-Operator-Token: $OPERATOR_TOKEN" -H "Content-Type: application/json" \
     -d '{"email":"persona@clinica.com"}'
   ```

   `204`: hecho; se cierran todas sus sesiones y queda anotado (`auth_events`, `MFA_RESET`). `404`: no existe esa
   cuenta.
3. Pedirle que vuelva a activarlo al entrar: si su clínica lo exige, la app no le deja seguir sin él.

## Bitácora de accesos (R-22)

La bitácora de cada clínica es una cadena firmada con `ACCESS_LOG_KEY` (64 caracteres hex, `openssl rand -hex 32`),
obligatoria en el servidor central fuera de desarrollo. En el escritorio la clave sale de la clave de la base de
datos, así que la frase de recuperación también la recupera.

- **No se rota** sin una versión nueva de la cadena (versión 4): cambiarla deja todas las líneas anteriores sin
  verificar. **Perderla** también: es un incidente R-25 (la bitácora deja de poder probarse íntegra).
- **Ancla:** `ACCESS_LOG_ANCHOR_DIR` apunta a una carpeta en **otro volumen** que la base, incluida en los respaldos.
  Ahí van los puntos de control de cada clínica (`access-log-anchor.txt`). En el escritorio es `anchor/` junto a
  `clinic.db`. Sin ella el servidor arranca, avisa en el registro y verifica solo con la cadena.
- **Alarma:** `access_log_verified{clinic} == 0` (métricas), una fila `access_log:<id>` con `ok = false` en
  `ops_checks` o una línea `broken` en el ancla → alguien alteró o recortó la bitácora de esa clínica: seguir los
  pasos de arriba (R-25).
- **Clave de una clínica.** La exportación de una clínica (R-33) no lleva su clave: sin ella la clínica solo
  comprueba la continuidad de la cadena. Un perito, o la clínica ya terminada, puede pedirla. La autoriza quien lleve
  la protección de datos, se calcula **en el propio servidor** sin sacar la clave maestra y se entrega por un canal
  seguro:

  ```sh
  printf 'infinity-clinic/access-log/clinic/<id>' | openssl dgst -sha256 -mac HMAC -macopt hexkey:$ACCESS_LOG_KEY
  ```

  Con esa clave se recalculan las líneas `version 3` de `bitacora-cadena.json` y las firmas (`mac`) de
  `bitacora-anclas.json`. Mientras la clínica siga activa, quien tenga su clave podría rehacer su cadena: no se
  entrega a la clínica activa. **Sin verificar** con el abogado (pregunta 9 de A00).

## Qué lleva el aviso

- **Qué pasó** (breve, sin tecnicismos) y **cuándo** se detectó.
- **Qué datos** se vieron afectados (identificación, datos clínicos, credenciales…) y de cuántos pacientes, si se sabe.
- **Desde cuándo** pudo ocurrir.
- **Qué se hizo** ya y qué se hará.
- **Qué debe hacer la clínica**: notificar en servicios.spdp.gob.ec en 5 días y valorar el aviso a pacientes.
- **Contacto** de Infinity Clinic para dudas.

No incluir nombres, documentos ni diagnósticos de pacientes en el aviso: si la clínica necesita la lista, se le
entrega por un canal seguro aparte.

## Plantilla

> **Asunto:** Aviso de vulneración de datos — Infinity Clinic
>
> Estimado/a administrador/a de *[clínica]*:
>
> Como encargado del tratamiento de los datos de su clínica, le informamos que el *[fecha y hora]* detectamos
> *[qué pasó]*.
>
> - **Datos afectados:** *[tipos de datos; número aproximado de pacientes]*.
> - **Periodo:** desde *[fecha]* hasta *[fecha o «en curso»]*.
> - **Medidas tomadas:** *[contención y corrección]*.
> - **Próximos pasos:** *[lo que haremos y cuándo informaremos de nuevo]*.
>
> Como responsable, su clínica debe notificar esta vulneración en **servicios.spdp.gob.ec** en un máximo de
> 5 días y, si hay riesgo para los pacientes, avisarles en 3 días. Podemos ayudarle con la información técnica.
>
> Contacto: *[nombre, correo, teléfono]*.
