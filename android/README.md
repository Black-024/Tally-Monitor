# Tally Monitor para Android

Versión Android de Tally Monitor: ver, analizar y exportar tus encuestas de Tally. **Solo lectura**, sin servidores propios, instalación directa por APK. **Requisito: Android 10 o superior.** En Android 8 y 9 la app puede instalarse, pero no está soportada y algunas funciones pueden fallar.

- Idioma: Español e Inglés, se elige en Ajustes (por defecto el del teléfono).
- 7 widgets: Resumen, Semáforo, Meta (elegís la encuesta al agregarlo y podés crear la meta ahí mismo), Ranking, Novedades, Acceso directo y Lista de encuestas. Se quitó el widget Saludo.
- Misma lógica que la versión de Windows (verificada contra vectores generados por la referencia Python: `golden/`).
- La API Key se cifra con el almacén seguro de Android (Keystore, AES-256-GCM) y no se muestra, ni se registra, ni se copia a ningún archivo.
- Permiso de Internet y, solo si activás los avisos, el de notificaciones (`POST_NOTIFICATIONS`). `allowBackup=false`. HTTPS únicamente. Redirecciones solo con lista blanca (solo al descargar el manifiesto de actualización).

## Estructura
| Módulo | Tipo | Qué contiene |
|---|---|---|
| `core` | Kotlin puro | `Secret`, errores, reloj, JSON, modelos, registro con redacción |
| `credentials` | Kotlin puro | `CredentialStore` (archivo cifrado) |
| `security` | Android | `KeystoreProtector` (único uso de criptografía) |
| `api` | Kotlin puro | `TallyClient` y `UpdateClient` (único módulo con red, solo GET); `Versioning`, `ReleaseParser`, `UpdateManifest`, `UpdateVerifier` (firma RSA SHA256withRSA) y `RedirectPolicy` (aviso de versión nueva firmado, con pruebas JUnit: `./gradlew :api:test`) |
| `storage` | Android | SQLite (mismo esquema que Windows), migraciones, copias de seguridad |
| `sync` | Kotlin puro | sanitizador, normalizador, numeración, `SyncEngine` |
| `analysis` | Kotlin puro | estadísticas, filtros de tiempo, control de coherencia, metas, ritmo, cruce de preguntas, lógica de avisos (con pruebas JUnit: `./gradlew :analysis:test :services:testDebugUnitTest`) |
| `export` | Kotlin puro | enmascarado, Excel y PDF propios (sin librerías) |
| `services` | Android | fachada para la UI (`docs/CONTRATO_BACKEND.md`) |
| `testing` | Android | backend de ejemplo para la UI |
| `verify` | Kotlin puro | comprobaciones contra Python, servidor Tally falso, arquitectura |
| `app` | Android | interfaz Jetpack Compose |

## Compilar
Ver `Pruebas.txt` (sección Android) para el paso a paso completo. Resumen: abrir la carpeta en Android Studio, esperar la sincronización de Gradle, `Build > Build APK`, o `./gradlew :verify:run` para las comprobaciones sin teléfono.

## Licencia
MIT (ver `LICENSE`). Dependencias: ver `THIRD_PARTY_LICENSES.md`.

## Actualizaciones (aviso de versión nueva)
Según `ACTUALIZACIONES_SPEC.md` (igual que en Windows). Cada Release de GitHub (`vX.Y.Z`) lleva `update.json` (manifiesto con versión, novedades ES/EN y página) y `update.json.sig` (firma RSA, `SHA256withRSA`, en base64, de los bytes exactos del manifiesto). La app trae la clave PÚBLICA (`api/.../UpdateKey.kt`, base64 del DER X.509; vacía = «sin configurar»); la clave privada vive solo en la PC de quien publica, nunca en el repositorio.

- **Activado por defecto** (Ajustes › «Avisarme si hay una versión nueva»; quien lo apagó sigue apagado). Al abrir la app consulta `releases/latest` como mucho una vez por hora, descarga los dos archivos (redirecciones solo a `https://` y `github.com`, `objects.githubusercontent.com` y `release-assets.githubusercontent.com`, máximo 3 saltos), verifica la firma y solo entonces lee el manifiesto. Sin API Key, cookies ni Authorization; GitHub ve tu IP; no se envía ningún dato tuyo. «Buscar ahora» consulta aunque esté apagado.
- Ventana «Versión nueva» con las novedades y los botones «Actualizar» (abre la página de la Release en el navegador) y «Más tarde» (reaparece a las 24 h). Tras actualizar, «¿Qué hay de nuevo?» muestra las novedades empaquetadas en la app (`app/src/main/assets/novedades/<versión>.json`; hay que agregar el archivo de cada versión nueva).
- En la 1.0 no se instala nada automáticamente (llega en la 1.1.0).
- Pruebas: `./gradlew :api:test :services:test` y `./gradlew :verify:run` (usa fixtures de PRUEBA en `api/src/test/resources/update-fixtures/`, con una clave de prueba que NO es la real).
