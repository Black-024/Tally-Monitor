"""Consulta pública de la última versión en GitHub. Solo GET, SIN API Key, cookies ni datos del usuario.

1) GET /repos/<repo>/releases/latest  2) GET de `update.json` y `update.json.sig` (assets de esa Release).
Las redirecciones se siguen a mano: solo hacia https y hosts de la lista blanca, máximo 3 saltos.
Este módulo NO verifica la firma (lo hace el servicio): solo trae bytes con límites de tamaño.
"""
from __future__ import annotations

import json
import re
import urllib.error
import urllib.request
from dataclasses import dataclass
from urllib.parse import urljoin, urlsplit

from .errors import ApiNetworkError, ApiUnexpectedError

_REPO_RE = re.compile(r"^[A-Za-z0-9_.-]{1,64}/[A-Za-z0-9_.-]{1,100}$")
MAX_API_BODY, MAX_MANIFEST_BODY, MAX_SIG_BODY = 262_144, 65_536, 2_048
MAX_REDIRECTS = 3
USER_AGENT = "TallyMonitor-update-check"
REDIRECT_HOSTS = ("github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")
MANIFEST_NAME, SIG_NAME = "update.json", "update.json.sig"
_REDIRECT_CODES = (301, 302, 303, 307, 308)


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):  # noqa: D401 - las redirecciones las decide UpdateClient
        return None


@dataclass(frozen=True)
class ReleaseFiles:
    tag: str
    manifest: bytes
    signature: bytes


class UpdateClient:
    """`redirect_hosts`, `asset_prefix` y `allow_insecure_test_redirects` existen SOLO para las pruebas (servidor falso
    local); en producción se usan los valores por defecto, que son los de la especificación."""

    def __init__(self, base_url: str = "https://api.github.com", *, timeout: float = 8.0,
                 redirect_hosts: tuple[str, ...] = REDIRECT_HOSTS, asset_prefix: str | None = None,
                 allow_insecure_test_redirects: bool = False) -> None:
        self._base, self._timeout = base_url.rstrip("/"), timeout
        self._hosts = tuple(h.lower() for h in redirect_hosts)
        self._asset_prefix = asset_prefix
        self._insecure_ok = allow_insecure_test_redirects
        self._opener = urllib.request.build_opener(_NoRedirect)

    # ---------- HTTP ----------
    def _redirect_allowed(self, url: str) -> bool:
        p = urlsplit(url)
        try:
            port = p.port
        except ValueError:
            return False
        if p.username is not None or p.password is not None or not p.hostname:
            return False
        host = p.hostname.lower()
        if p.scheme == "https":
            return host in self._hosts and port in (None, 443) or (self._insecure_ok and host in self._hosts)
        return self._insecure_ok and p.scheme == "http" and host in self._hosts       # nunca http en producción

    def _get(self, url: str, limit: int, accept: str) -> bytes:
        hops = 0
        while True:
            req = urllib.request.Request(url, method="GET", headers={"Accept": accept, "User-Agent": USER_AGENT})
            try:
                with self._opener.open(req, timeout=self._timeout) as resp:
                    body = resp.read(limit + 1)
                    status = resp.status
            except urllib.error.HTTPError as exc:
                status = exc.code
                location = exc.headers.get("Location") if exc.headers is not None else None
                exc.close()
                if status in _REDIRECT_CODES and location:
                    hops += 1
                    nxt = urljoin(url, location)
                    if hops > MAX_REDIRECTS or not self._redirect_allowed(nxt):
                        raise ApiUnexpectedError(status) from None
                    url = nxt
                    continue
                raise ApiUnexpectedError(status) from None
            except (urllib.error.URLError, TimeoutError, ConnectionError, OSError, ValueError) as exc:
                raise ApiNetworkError(type(exc).__name__) from None
            if status != 200 or len(body) > limit:
                raise ApiUnexpectedError(status)
            return body

    # ---------- consulta ----------
    def fetch_release_files(self, repo: str) -> ReleaseFiles:
        if not _REPO_RE.match(repo or ""):
            raise ValueError("Repositorio inválido")
        raw = self._get(f"{self._base}/repos/{repo}/releases/latest", MAX_API_BODY, "application/vnd.github+json")
        try:
            obj = json.loads(raw)
        except ValueError:
            raise ApiUnexpectedError(200) from None
        tag = obj.get("tag_name") if isinstance(obj, dict) else None
        assets = obj.get("assets") if isinstance(obj, dict) else None
        if not isinstance(tag, str) or not isinstance(assets, list) or not 0 < len(tag) <= 40:
            raise ApiUnexpectedError(200)
        prefix = self._asset_prefix or f"https://github.com/{repo}/releases/download/"
        urls: dict[str, str] = {}
        for a in assets:
            name = a.get("name") if isinstance(a, dict) else None
            link = a.get("browser_download_url") if isinstance(a, dict) else None
            if name in (MANIFEST_NAME, SIG_NAME) and name not in urls:
                if not isinstance(link, str) or not link.startswith(prefix):
                    raise ApiUnexpectedError(200)          # enlace fuera del repositorio: se descarta todo
                urls[name] = link
        if len(urls) != 2:
            raise ApiUnexpectedError(200)                  # sin manifiesto o sin firma
        manifest = self._get(urls[MANIFEST_NAME], MAX_MANIFEST_BODY, "application/octet-stream")
        signature = self._get(urls[SIG_NAME], MAX_SIG_BODY, "application/octet-stream")
        return ReleaseFiles(tag, manifest, signature)
