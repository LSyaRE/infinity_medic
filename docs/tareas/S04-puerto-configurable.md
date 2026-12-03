# S04 · Puerto del servidor configurable

## Objetivo
Poder levantar el servidor central y la app de escritorio en la misma computadora, para probar la sincronización.
Hoy los dos usan el puerto 9090 (`SERVER_PORT` en `core:Server.kt`).

## Qué hacer
- `server:Application.kt` (`main`): el puerto sale de la variable de entorno `PORT`, y si no existe, de
  `SERVER_PORT`.
- La app de escritorio sigue en 9090; no cambies su comportamiento.
- README: cómo probar la sincronización en local. Por ejemplo, `PORT=9091 CLINIC_DB=central.db ./gradlew :server:run`
  y luego, en la app de escritorio, *Ajustes › Servidor* → `http://127.0.0.1:9091`.

## Toca
`server:Application.kt`, README.

## Hecho cuando
Con `PORT=9091`, `GET http://127.0.0.1:9091/health` responde con la app de escritorio abierta en 9090.
