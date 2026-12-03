# T10 · Exigir TLS fuera de la computadora

**Requisito:** R-23 (P0, cifrado en tránsito) · LOPDP art. 37 ✅; norma de telesalud §7.2 ✅

## Objetivo
Los datos solo viajan cifrados. Una dirección `http://` se acepta solo hacia la propia computadora (`127.0.0.1`,
`localhost`) o hacia el emulador de Android (`10.0.2.2`).

## Estado actual
*Ajustes › Servidor* (`app:settings/SettingsScreen.kt`) solo **avisa** si la URL es `http://`. La
sincronización (`app:sync/`) la usa igual.

## Qué hacer
- En `core` o `app:settings/Settings.kt`, `isAllowedServerUrl(url)`: `https://`, o `http://` solo a loopback o al
  emulador.
- *Ajustes › Servidor* no deja guardar otra cosa: el aviso pasa a ser un error.
- `SyncController.connect` y `SyncEngine` rechazan una URL no permitida (defensa en profundidad), y
  `normalizeServerUrl` mantiene su test.
- Servidor central: permite servir HTTPS con variables de entorno (`TLS_KEYSTORE`, `TLS_PASSWORD`, puerto) usando
  un `sslConnector` de Ktor, o documenta en el README que va detrás de un proxy con TLS. Lo más simple que funcione.

## Toca
`app:settings/*`, `app:sync/SyncController.kt`, `server:Application.kt`, README, strings, tests
(`app/shared/src/commonTest/.../ServerUrlTest.kt`).

## Hecho cuando
Hay tests de las URLs permitidas y rechazadas, y la sincronización con una URL `http://` remota falla con un
mensaje claro.
