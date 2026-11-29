# Contrato del backend (módulo `:services`)

La interfaz (módulo `:app`) solo habla con `TallyMonitorBackend` (ver `services/.../Contract.kt`, con KDoc de cada método).

## Convenciones
- Todo `suspend` es seguro de llamar desde el hilo principal (trabaja en `Dispatchers.IO`).
- Errores: siempre `TallyMonitorException` con un `code` tipado (`ErrorCode`); los de red de Tally son `ApiException` (con `status` y `retryAfterSeconds`). La UI los traduce con `errorText()`. Ningún mensaje contiene la clave, la URL ni el cuerpo de la respuesta.
- La clave entra como `Secret` (su `toString()` es «***») y **nunca sale**: no existe `getKey()`.
- Operaciones largas (`sync.*`) son `Flow<SyncEvent>`; cancelar la corrutina detiene la sincronización en la siguiente página.
- Paginación por `offset/limit` (no Paging).
- Fechas: ISO-8601 UTC con milisegundos; la UI las muestra en hora local.

## Servicios
| Servicio | Qué hace |
|---|---|
| `accounts` | alta (valida con `GET /users/me` antes de guardar), cambio de clave (si falla se conserva la anterior), renombrar, baja (borra datos y credencial), verificar |
| `surveys` | listado observable con búsqueda (nombre, nota, etiquetas), favoritas, filtro por etiqueta y archivadas, detalle con preguntas, recientes; `setSurveyMeta` (meta, nota, etiquetas; atómico, reglas en `SurveyMetaRules`) y `setArchived` |
| `sync` | `syncForms`, `syncForm(full)`; eventos `Progress`, `FormsDone`, `FormDone` |
| `analysis` | `analyze(filtro, cruce?)` (incluye ritmo), `recentCounts` (últimos 7 días por encuesta), `crosscheck`, `responses(offset, limit)`, `findByLabel("Usuario 012")`, `response(n)` |
| `export` | `exportXlsx`, `exportPdf`, `savePng`, `individualCards` — escriben en el `OutputStream` que abre la UI con el selector de archivos (SAF), de forma atómica |
| `backups` | listar / crear / restaurar / eliminar copias (sin claves) |
| `settings` | `theme`, `auto_backup`, `sync_mode`, `log_level`, `update_check` (**activado por defecto** en instalaciones nuevas; solo queda apagado si la persona lo apagó), `last_seen_version` (X.Y.Z o vacío; la usa la interfaz para «¿Qué hay de nuevo?»), `notify_mode`, `notify_interval_min`, `notified_new_total`. Internas del aviso de versión (las escribe `updates`, la interfaz no las toca): `update_last_check`, `update_latest_tag`, `update_latest_url`, `update_latest_notes_es`, `update_latest_notes_en`, `update_prompt_version`, `update_prompt_later_at` |
| `updates` | aviso de versión nueva firmado (`ACTUALIZACIONES_SPEC.md`): `check(versionActual)` («Buscar ahora», consulta siempre salvo `unconfigured`), `checkIfDue(versionActual)` (al abrir la app: solo si `update_check` = 1 y pasó 1 hora desde el último intento, fallido o no; si no, devuelve lo último que se supo —versión, novedades ES/EN y página— sin usar la red), `shouldPrompt(version)` (¿abrir la ventana «Versión nueva»? una vez por versión y, tras «Más tarde», cada 24 h; si devuelve true ya la anota) y `promptAnswered(later)`. `UpdateStatus.state`: `disabled`, `unconfigured` (la app no trae clave pública), `up_to_date`, `available` (con `latest`, `url`, `notesEs`, `notesEn`) o `error`. Hasta 3 GET públicos a GitHub (última Release, `update.json`, `update.json.sig`; redirecciones con lista blanca, máximo 3 saltos), sin API Key, cookies ni Authorization; el contenido solo se acepta si la firma RSA SHA256withRSA verifica con la clave pública de la app; nunca descarga ni instala nada más; solo acepta una página de `https://github.com/Black-024/Tally-Monitor/`. No lanza por fallos de red o de firma: devuelve `UpdateStatus("error")` |
| `diagnostics` | solo conteos y estados; jamás claves, textos ni nombres |

## Para desarrollar la UI sin backend real
`:testing` trae `FakeTallyMonitorBackend` (datos inventados, sin red ni disco). La app de depuración lo incluye (`debugImplementation`).
