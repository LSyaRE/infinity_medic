# Operación de la clínica: establecimientos, profesionales, reportes y facturación

> Parte de la [base legal](README.md). Última revisión: **2026-12-02**.
> Fuentes: `LOS`, `AM-0030-2020`, `ACESS-PERMISO`, `ACESS-2025-0044`, `ACESS-REGISTRO`, `SIVE`, `RDACAA`, `INEC-RAS`, `LORTI`, `RCV`, `COD-TRIB`, `SRI-2025-0017` en [fuentes.md](fuentes.md).

## 1. Establecimientos de salud

### 1.1 Permiso de funcionamiento (ACESS) ✅

- La autoridad sanitaria "regulará, licenciará y controlará" los servicios de salud públicos y
  privados según su tipología (LOS art. 180, reformado en 2023).
- **El permiso vale un año calendario** (LOS art. 130) y se **renueva cada año**.
- Requisitos del trámite en ACESS:
  - RUC activo.
  - **Unicódigo del RUES** (registro de establecimientos del MSP).
  - Títulos registrados en SENESCYT y en ACESS.
  - Cartera de servicios.
  - Nómina de profesionales.
  - Responsable técnico.
  - Tasa (solo establecimientos privados), fijada por la Res. ACESS‑2025‑0050‑R.
- **Nueva norma técnica de permisos**: Res. ACESS‑ACESS‑2025‑0044‑R (RO 200, 9‑ene‑2026). Texto no
  leído ⚠️.

### 1.2 Tipología: AM 00030‑2020 (RO 248, 17‑jul‑2020) ✅

Deroga el AM 5212.

| Nivel | Tipos (código) |
|---|---|
| Primero | Puesto de salud (1‑1), **consultorio general (1‑2)**, centro de salud A, B y C (1‑3 a 1‑5), centro de salud en centros de privación de libertad (1‑6) |
| Segundo, ambulatorio | **Consultorio de especialidad (II‑1)**, **centro de especialidades (II‑2)**, hospital del día (II‑3), centro ambulatorio de salud mental (II‑4) |
| Segundo, con internación | Hospital básico (II‑5), hospital general (II‑6) |
| Tercero | Centro especializado (III‑1), hospital especializado (III‑2), hospital de especialidades (III‑3) |

**Para el software**: cada sucursal debería guardar su **tipología**, su **Unicódigo RUES** y la
**vigencia de su permiso ACESS**. La tipología determina, por ejemplo, el máximo de días de reposo
(ver [recetas-y-certificados.md](recetas-y-certificados.md)) y el plazo de conservación de historias.

## 2. Profesionales de salud ✅

- Para ejercer se necesita un título de tercer nivel registrado en la **SENESCYT** y en la autoridad
  sanitaria (LOS arts. 194 y 197; AM 64‑2017).
- **Registro en ACESS** ("certificado de registro de títulos para profesionales de la salud"):
  - Requisitos: título en SENESCYT, **año de salud rural** (medicina, odontología, enfermería y
    obstetricia; los extranjeros presentan la convalidación del MSP) y examen de habilitación del
    CACES cuando corresponda.
  - Tasa: USD 18,12.
- **El número que va en recetas y documentos es el registro de ACESS**, no el de SENESCYT. No hay un
  formato público definido; en ejemplos coincide con la cédula ⚠️.
- **Solo prescriben** médicos, odontólogos y obstetrices (LOS art. 168).

## 3. Reportes obligatorios

| Reporte | Quién | Plazo | Verif. |
|---|---|---|---|
| **Enfermedades de notificación obligatoria** (LOS arts. 61–62; norma técnica SIVE, RO 107‑3S, 21‑ago‑2025) | "Las instituciones públicas y privadas, los profesionales de salud" | **Caso sospechoso: en las primeras 24 h**, con el formulario EPI 1 individual, sin esperar la confirmación. **Semanal**: EPI 1 grupal el lunes siguiente; carga en VIEPI hasta el martes a las 14h00 | ✅ (la norma técnica SIVE no se leyó ⚠️) |
| **RDACAA / PRAS** (registro de cada atención ambulatoria) | Obligatorio en la red pública. **No se encontró una norma que obligue expresamente a los privados** | — | ⚠️ |
| **INEC, Registro de Recursos y Actividades de Salud (RAS)** | Establecimientos públicos y privados, con y sin internación | **Anual** | ✅ |

**Para el software**:

- Una lista de CIE‑10 de notificación obligatoria que dispare un aviso al registrar ese diagnóstico.
- Una exportación de los casos de la semana con los datos del EPI 1.
- Estadísticas anuales para el RAS.

## 4. Facturación (SRI)

- **IVA 0 % en servicios de salud**: LORTI art. 56 num. 2: "Los de salud, y los servicios de
  fabricación de medicamentos". ✅ La tarifa general es 15 % desde abr‑2024; la salud sigue en 0 %.
  La cirugía estética no está exenta ⚠️.
- **Facturación electrónica obligatoria** para todos los contribuyentes. ⚠️ Las bases son las Res.
  NAC‑DGERCGC14‑00157, 18‑00000233 y 22‑00000024; no se leyeron.
- **Datos de la factura** (Reglamento de comprobantes de venta, art. 19): ✅
  - Identificación del comprador (nombre o razón social; RUC, cédula o pasaporte). Hasta **USD 50**
    se puede poner "CONSUMIDOR FINAL".
  - Descripción y cantidad.
  - Precio unitario.
  - Subtotal.
  - Descuentos.
  - IVA con su tarifa.
- **Transmisión inmediata** de comprobantes al SRI desde el 1‑ene‑2026 (Res. NAC‑DGERCGC25‑00000014)
  ⚠️.
- **Anulación**: hasta el día **7** del mes siguiente (Res. NAC‑DGERCGC25‑00000017). Las notas de
  crédito solo en los casos del Reglamento. ✅
- **Conservación: mínimo 7 años**, incluidos los comprobantes anulados y en archivo electrónico
  (Reglamento de comprobantes, arts. 41 y 50). ✅
- **Régimen**: los servicios profesionales, los laboratorios médicos y las farmacéuticas están
  **excluidos del RIMPE** (LORTI art. 97.4 b y d) y van al régimen general. ✅
- **La factura no lleva diagnóstico.** Es un documento tributario que ve gente fuera de la cadena
  sanitaria; poner el diagnóstico en la descripción violaría la confidencialidad (AM 5216).
  Descripción genérica: "Consulta médica".

**Para el software**: si se factura, integrar con un proveedor de facturación electrónica autorizado
o con los servicios web del SRI. Es un módulo grande y no hace falta hasta que se cobre desde la app.
