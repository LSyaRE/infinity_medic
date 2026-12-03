# T09 · Cifrar la base de datos de escritorio

**Requisito:** R-23 (P0, cifrado en reposo) · LOPDP art. 37 ✅

## Objetivo
`%APPDATA%\InfinityClinic\clinic.db` (`~/.infinityclinic/clinic.db` fuera de Windows) queda cifrada. Si
alguien copia el archivo, no puede leer los pacientes.

## Estado actual
`app/desktopApp/.../main.kt` arranca el servidor con `startLocalServer(path)`, y `server:Database.kt` abre SQLite
sin cifrar (`org.xerial:sqlite-jdbc`).

## Qué hacer
- Usa un driver SQLite con cifrado compatible con la API JDBC (por ejemplo `io.github.willena:sqlite-jdbc`, con
  SQLite3MultipleCiphers). Revisa su licencia antes de añadirlo a `gradle/libs.versions.toml`.
- La clave: aleatoria de 256 bits, creada al primer arranque y guardada protegida por el sistema operativo (Windows
  DPAPI, llavero de macOS, Secret Service en Linux), nunca en texto plano junto a la base. Si el sistema no ofrece
  un almacén, la app no arranca en silencio: lo avisa.
- `connectDatabase(path, key: String? = null)`: sin clave, igual que hoy (el servidor central y los tests).
- Migración: si existe una `clinic.db` sin cifrar, se cifra una sola vez (`sqlite3mc` permite rekey). Se guarda
  una copia hasta confirmar que la nueva abre, y luego se borra.
- El servidor central queda fuera: allí el cifrado en reposo lo da el disco del hosting. Anótalo en el README.

## Toca
`gradle/libs.versions.toml`, `server/build.gradle.kts`, `server:Database.kt`, `server:Application.kt`
(`startLocalServer`), `app/desktopApp/.../main.kt`, `app/shared/src/jvmMain/.../Platform.jvm.kt`, README.

## Hecho cuando
- Un test abre una base cifrada con la clave y comprueba que, sin la clave, no se lee.
- La app de escritorio arranca, migra una base vieja y la sincronización sigue funcionando.
