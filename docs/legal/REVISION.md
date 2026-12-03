# Revisión periódica de la normativa

La ejecuta cada mes la tarea de Windows **InfinityClinic-RevisarLeyes**, que corre
`scripts/revisar-leyes.ps1`. También se puede pedir a mano ("revisa las leyes").

**Próxima revisión: 2027-01-01.**

Configuración de la tarea:

- Se ejecuta el día 1 de cada mes a las 10:00. Si el PC estaba apagado, corre en cuanto se enciende
  y hay red.
- Necesita el token de larga duración de `claude setup-token`, guardado en la variable de usuario
  `CLAUDE_CODE_OAUTH_TOKEN`.
- Solo puede editar `docs/legal/`.
- Registro de cada ejecución: `%LOCALAPPDATA%\InfinityClinic\legal-review\AAAA-MM-DD.log`.
- Ejecutar a mano: `pwsh scripts/revisar-leyes.ps1`.

---

## Instrucciones para la IA que hace la revisión

Eres el revisor. Solo puedes editar archivos dentro de `docs/legal/`. **No toques el código. No hagas
commits.**

### 1. Prepárate

1. Lee [README.md](README.md) y [fuentes.md](fuentes.md).
2. Anota la fecha de la última revisión (la última entrada de la bitácora, al final de este archivo).

### 2. Busca cambios

Revisa cada fuente con WebSearch y WebFetch. Si un PDF llega en binario, extrae el texto con
`pdftotext -enc UTF-8 -layout <archivo> <salida>`. Puedes repartir el trabajo en 2 o 3 agentes.

1. **Páginas que hay que vigilar** (tabla al final de [fuentes.md](fuentes.md)): busca normas
   publicadas **después de la última revisión** que traten de:
   - historia clínica;
   - datos de salud o datos personales;
   - consentimiento;
   - recetas;
   - certificados;
   - telesalud;
   - firma electrónica;
   - establecimientos y profesionales de salud;
   - notificación epidemiológica;
   - facturación de servicios de salud;
   - dispositivos médicos o software.
2. **Cada fila de la tabla de normas**: comprueba si fue reformada, derogada o sustituida, o si entró
   en vigencia. Fíjate sobre todo en estas:
   - las de estado `proyecto` (SPDP-SALUD, COS, LOS-DIGITAL): ¿se aprobaron o publicaron?
   - las de estado `por entrar` (ARCSA-DM-2026): ¿ya rigen?
   - las `no leída` (AM-0457, AM-4934, ACESS-2023-0030, ACESS-2025-0044): intenta conseguir el texto.
   - las que la bitácora tiene marcadas como pendientes.
3. Usa preferiblemente fuentes oficiales: Registro Oficial, gob.ec y los sitios de cada organismo.
   Una noticia o un blog solo vale como pista: confirma en la norma antes de marcar ✅.

### 3. Actualiza los documentos

- **Si no hay cambios**: cambia solo la columna "Revisado" de [fuentes.md](fuentes.md) a la fecha de
  hoy y añade la entrada en la bitácora.
- **Si hay una norma nueva o un cambio**:
  1. Añade o modifica su fila en [fuentes.md](fuentes.md).
  2. Actualiza el documento temático que corresponde (historia-clinica, proteccion-datos,
     consentimiento-informado, recetas-y-certificados, software-clinico, operacion-clinica).
     Escribe en el mismo estilo: regla, artículo, cita corta y marca ✅ o ⚠️.
  3. Si cambia lo que la app debe hacer, actualiza [requisitos-producto.md](requisitos-producto.md)
     (nuevo `R-xx`, o cambio de prioridad o de texto) y márcalo con `🆕 AAAA-MM-DD`.
  4. Cambia la línea "Última revisión" de los archivos que tocaste.
- **Nunca borres información sin dejar rastro.** Si una norma se deroga, márcala como `derogada` en
  fuentes.md e indica qué la reemplaza.
- **No inventes.** Si no puedes verificar algo, déjalo marcado como ⚠️ o como pendiente.

### 4. Cierra

1. Actualiza "Próxima revisión" (arriba) a dentro de un mes.
2. Añade una entrada al principio de la bitácora con este formato:

   ```
   ### AAAA-MM-DD
   - **Resultado:** sin cambios | N cambios
   - **Cambios:** norma → qué cambió → archivos tocados → R-xx afectados
   - **Acción requerida en la app:** sí/no, con los R-xx
   - **Pendientes:** lo que no se pudo verificar
   ```
3. Si hay **acción requerida en la app**, crea también el archivo
   `docs/legal/ALERTA.md` con el resumen. Así el desarrollador lo ve en `git status`. Bórralo solo
   cuando una persona lo haya leído; tú no lo borras nunca.

---

## Bitácora

### 2026-12-02
- **Resultado:** creación de la base legal.
- **Cambios:** primera versión de todos los documentos de `docs/legal/`.
- **Acción requerida en la app:** sí. Ver la tabla "Estado actual de la app" en
  [requisitos-producto.md](requisitos-producto.md); lo más urgente es **R-31** (la purga de cuentas
  cerradas no debe borrar pacientes).
- **Pendientes:**
  - Campos oficiales de los formularios HCU 001 y 002 (el instructivo del MSP da 404).
  - AM 0457 y la norma de conservación de la Transitoria 1.ª del AM 115.
  - Texto oficial del AM 00031‑2020 y del AM 00052‑2022.
  - ACESS‑2023‑0030 y ACESS‑2025‑0044 (el sitio de ACESS rechaza conexiones).
  - Si el RDACAA aplica a los privados.
  - Lista de entidades de certificación de ARCOTEL.
  - Publicación final de la norma de salud de la SPDP (y si resuelve el tema de la nube fuera del país).
  - Entrada en vigencia de ARCSA‑DE‑2026‑003‑DASP (~28‑ene‑2027).
