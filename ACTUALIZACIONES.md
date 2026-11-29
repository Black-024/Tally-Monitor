# Actualizaciones de Tally Monitor — especificación (versión 1.0)

Aplica a escritorio (Python) y Android (Kotlin). Debe comportarse igual en las dos. Lo de instalar automáticamente NO está en la 1.0 (llega en la 1.1.0): en la 1.0 el botón «Actualizar» abre la página de la Release en el navegador.

## 1. Archivos de cada Release de GitHub
Cada Release (etiqueta `vX.Y.Z`) lleva dos archivos extra, además de los instaladores:
- `update.json` — manifiesto (UTF-8, sin BOM).
- `update.json.sig` — firma, en base64 (una sola línea de texto), de los BYTES EXACTOS de `update.json`.

```json
{"schema":1,"app":"tally-monitor","version":"1.0.1","released":"2026-12-01",
 "notes":{"es":["Texto…","Texto…"],"en":["Text…","Text…"]},
 "page":"https://github.com/Black-024/Tally-Monitor/releases/tag/v1.0.1"}
```
- `schema` = 1. Si es mayor que el que entiende la app → se ignora el aviso sin error (la app es vieja y no sabe leerlo).
- `version` = «X.Y.Z» exacto (sin «v»); debe coincidir con la etiqueta de la Release (`tag_name` sin la «v»), si no se ignora.
- `notes.es` / `notes.en`: listas de 1 a 40 textos de hasta 300 caracteres. Se muestra el idioma activo; si falta, el otro.
- `page`: debe empezar con `https://github.com/Black-024/Tally-Monitor/`; si no, se ignora.
- Campos desconocidos se ignoran (en 1.1.0 se agregará `assets` con archivos, tamaños y SHA-256 por plataforma).
- Tamaño máximo: 64 KB.

## 2. Firma
- RSA 3072, PKCS#1 v1.5 con SHA-256 (`SHA256withRSA`). La clave privada vive SOLO en la PC de Valentín, en un `.p12` protegido con contraseña, fuera de los proyectos. Nunca en GitHub.
- La clave PÚBLICA va dentro de cada app como base64 del DER «SubjectPublicKeyInfo» (X.509): constante `PUBLIC_KEY_B64` (escritorio: `src/tally_monitor/_update_key.py`; Android: `api/src/main/kotlin/ar/tallymonitor/api/UpdateKey.kt`). Si está vacía → el aviso queda «sin configurar» (no consulta nada).
- Verificación: debe ser ESTRICTA. Sin firma, firma mal formada o inválida → se descarta TODO, silenciosamente (estado «error»), jamás se muestra el contenido.
- Escritorio: sin dependencias nuevas, verificación RSA en Python puro (`pow(sig, e, n)` y comparar con el bloque PKCS#1 v1.5 esperado en tiempo constante; longitud de firma == longitud del módulo).
- Android: `java.security.Signature` «SHA256withRSA» + `KeyFactory`/`X509EncodedKeySpec`.

## 3. Cómo se consulta (un solo origen: GitHub)
1. `GET https://api.github.com/repos/Black-024/Tally-Monitor/releases/latest` (excluye borradores y pre-lanzamientos). Se leen `tag_name` y `assets[]` (name, browser_download_url, size).
2. Se buscan los assets llamados exactamente `update.json` y `update.json.sig`; su URL debe empezar con `https://github.com/Black-024/Tally-Monitor/releases/download/`.
3. `GET` de ambos. GitHub responde con redirecciones: se permiten SOLO hacia `https://` y hosts `github.com`, `objects.githubusercontent.com` o `release-assets.githubusercontent.com`, máximo 3 saltos, nunca a `http://`. (La integridad la garantiza la firma, no el canal.)
4. Sin API Key, sin cookies, sin Authorization, User-Agent «TallyMonitor-update-check», timeout 8 s por pedido, límite de cuerpo (API 256 KB, update.json 64 KB, sig 2 KB).
5. Verificar firma → parsear → comprobar `version` == `tag_name` sin «v» → comparar con la versión instalada (`is_newer`). Si no es mayor: no pasa nada.
6. Nunca se descarga ni se ejecuta nada más en la 1.0.

## 4. Cuándo y con qué preferencia
- Opción «Avisarme si hay una versión nueva»: **ACTIVADA por defecto** (instalaciones nuevas). Quien ya la apagó explícitamente sigue apagada. Ajustes tiene la nota de privacidad (consulta la lista pública de versiones en GitHub; GitHub ve tu IP; no se envían datos tuyos; podés apagarla) y el botón «Buscar ahora» (que consulta aunque esté apagada).
- Con la opción activa: se consulta cada vez que se abre la app, con un enfriamiento de 1 hora entre consultas (guardar la hora del último intento; si falló, también cuenta). El resultado se guarda para no depender de la red entre aperturas (versión, notas, página).
- Segundo plano: no hay.

## 5. Ventanas
- **Versión nueva** (al detectarla, una vez por versión y cada 24 h si el usuario eligió «Más tarde»): título «Tally Monitor X.Y.Z disponible», lista de novedades, botones «Actualizar» (abre `page` en el navegador), «Más tarde». Si hay una versión nueva conocida, además queda un aviso discreto permanente (escritorio: ya existe la «pill»; Android: tarjeta en Inicio) hasta actualizar.
- **¿Qué hay de nuevo?** (después de actualizar): la app guarda `last_seen_version`. Al abrirse, si `last_seen_version` no está vacío y es distinta de la versión instalada, muestra «Versión nueva. Tally Monitor X.Y.Z — ¿Qué hay de nuevo?» con las novedades de ESA versión tomadas del archivo EMPAQUETADO en la app (`novedades/<versión>.json`: `{"version","es":[…],"en":[…]}`; no necesita red). Luego guarda la versión actual. En la primera instalación (vacío) NO se muestra: solo se guarda. Si el archivo de esa versión no existe, no se muestra nada.
- Los textos de ambas ventanas, bilingües (ES/EN).

## 6. Qué nunca pasa
Nada se borra de los datos del usuario, la base ni las credenciales. Nunca se muestra ni registra la API Key. Los errores de red/firma son silenciosos (solo «Buscar ahora» muestra un texto suave de error).
