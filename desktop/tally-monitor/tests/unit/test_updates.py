"""Aviso de versión nueva: cliente HTTP (servidor falso local), firma, manifiesto, enfriamiento y ventanas (lógica)."""
import base64
import json
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

import pytest

from support.fixtures import *  # noqa: F401,F403
from tally_monitor._version import RELEASES_REPO
from tally_monitor.api.errors import ApiNetworkError, ApiUnexpectedError
from tally_monitor.api.update_client import REDIRECT_HOSTS, UpdateClient
from tally_monitor.core.versioning import is_newer, parse_version
from tally_monitor.services.update_service import UpdateService

FIX = Path(__file__).resolve().parents[1] / "fixtures" / "update"
KEY = (FIX / "test_public_key.b64").read_text().strip()
MANIFEST = (FIX / "update.json").read_bytes()          # versión 1.0.1
SIG = (FIX / "update.json.sig").read_bytes()
TAG = "v1.0.1"


class Gh:
    """GitHub falso: API de releases + descargas, con redirecciones opcionales. `routes`: ruta -> (código, cuerpo, cabeceras)."""

    def __init__(self):
        self.hits, self.headers = [], []
        self.tag, self.manifest, self.sig = TAG, MANIFEST, SIG
        self.api_status, self.drop_assets, self.page_override = 200, (), None
        self.redirects = {}                      # ruta -> destino absoluto o ruta
        outer = self

        class H(BaseHTTPRequestHandler):
            def log_message(self, *a): pass

            def do_GET(self):
                outer.hits.append(self.path)
                outer.headers.append(dict(self.headers))
                if self.path in outer.redirects:
                    self.send_response(302); self.send_header("Location", outer.redirects[self.path]); self.end_headers(); return
                code, body = outer.route(self.path)
                self.send_response(code); self.send_header("Content-Length", str(len(body))); self.end_headers()
                self.wfile.write(body)

        self.srv = HTTPServer(("127.0.0.1", 0), H)
        self.url = f"http://127.0.0.1:{self.srv.server_port}"
        threading.Thread(target=self.srv.serve_forever, daemon=True).start()

    def route(self, path):
        if path == f"/repos/{RELEASES_REPO}/releases/latest":
            assets = [{"name": n, "browser_download_url": f"{self.url}/dl/{n}", "size": 1}
                      for n in ("update.json", "update.json.sig", "setup.exe") if n not in self.drop_assets]
            return self.api_status, json.dumps({"tag_name": self.tag, "assets": assets}).encode()
        if path in ("/dl/update.json", "/cdn/update.json"):
            return 200, self.manifest
        if path in ("/dl/update.json.sig", "/cdn/update.json.sig"):
            return 200, self.sig
        if path.startswith("/hop"):
            return 200, self.manifest
        return 404, b"{}"

    def client(self, **kw):
        return UpdateClient(self.url, asset_prefix=f"{self.url}/dl/", **kw)


@pytest.fixture
def gh():
    g = Gh()
    yield g
    g.srv.shutdown()


def make(core, gh, clock, *, key=KEY, current="1.0.0", client=None, notes_dirs=None):
    return UpdateService(client or gh.client(), core.settings, current, RELEASES_REPO, public_key_b64=key, clock=clock,
                         notes_dirs=notes_dirs)


@pytest.fixture
def svc(core, gh, clock):
    return make(core, gh, clock)


def sign(priv, data: bytes) -> bytes:
    from cryptography.hazmat.primitives import hashes
    from cryptography.hazmat.primitives.asymmetric import padding
    return base64.b64encode(priv.sign(data, padding.PKCS1v15(), hashes.SHA256()))


# ---------- versiones ----------
def test_version_compare():
    assert parse_version("v1.2.3") == (1, 2, 3) and parse_version("1.2") is None
    assert is_newer("v0.10.0", "0.9.9") and not is_newer("0.1.0", "0.1.0") and not is_newer("basura", "0.1.0")


# ---------- preferencia ----------
def test_enabled_by_default_and_explicit_off_is_respected(core, gh, svc):
    assert svc.enabled() and core.settings.get("update_check") == "1"
    svc.set_enabled(False)
    assert not svc.enabled()
    assert svc.check().state == "disabled" and gh.hits == []
    svc.set_enabled(True)
    assert svc.check().state == "available"


def test_manual_check_works_even_when_off(svc, gh):
    svc.set_enabled(False)
    st = svc.check(force=True)
    assert st.state == "available" and gh.hits


def test_not_configured_when_key_or_repo_missing(core, gh, clock):
    for kw in ({"key": ""},):
        s = make(core, gh, clock, **kw)
        assert s.check().state == "not_configured" and s.check(force=True).state == "not_configured" and gh.hits == []
    s = UpdateService(gh.client(), core.settings, "1.0.0", "", public_key_b64=KEY, clock=clock)
    assert s.check().state == "not_configured" and gh.hits == []


def test_default_key_from_module_is_unconfigured(core, gh, clock, monkeypatch):
    from tally_monitor import _update_key
    monkeypatch.setattr(_update_key, "PUBLIC_KEY_B64", "")                       # sin clave en el módulo = sin configurar
    s = UpdateService(gh.client(), core.settings, "1.0.0", RELEASES_REPO, clock=clock)
    assert s.check().state == "not_configured" and gh.hits == []


def test_default_key_is_taken_from_module(core, gh, clock, monkeypatch):
    from tally_monitor import _update_key
    monkeypatch.setattr(_update_key, "PUBLIC_KEY_B64", KEY)                      # la clave del módulo es la que se usa por defecto
    s = UpdateService(gh.client(), core.settings, "1.0.0", RELEASES_REPO, clock=clock)
    assert s.check().state == "available"


# ---------- camino feliz ----------
def test_available_with_notes_and_no_credentials(svc, gh):
    st = svc.check()
    assert st.state == "available" and st.latest == "1.0.1" and st.url.endswith("releases/tag/v1.0.1")
    assert st.notes["es"][0].startswith("Arreglamos un error con ñ") and st.notes["en"] == ("Fixed a bug", "Second item")
    assert st.released == "2026-12-01"
    assert gh.hits == [f"/repos/{RELEASES_REPO}/releases/latest", "/dl/update.json", "/dl/update.json.sig"]
    for h in gh.headers:
        assert h["User-Agent"] == "TallyMonitor-update-check"
        assert not {"Authorization", "Cookie"} & set(h)


def test_up_to_date_when_installed_is_equal_or_newer(core, gh, clock):
    for cur in ("1.0.1", "2.0.0"):
        assert make(core, gh, clock, current=cur).check(force=True).state == "up_to_date"


def test_result_is_stored_and_survives_restart_without_network(core, gh, svc, clock):
    svc.check()
    gh.srv.shutdown()
    again = make(core, gh, clock)                      # «reabrir la app» dentro de la hora: no usa la red
    st = again.check()
    assert st.state == "available" and st.from_cache and st.latest == "1.0.1" and st.notes["en"][0] == "Fixed a bug"
    assert make(core, gh, clock, current="1.0.1").known().state == "up_to_date"      # ya actualizó: desaparece


# ---------- enfriamiento ----------
def test_cooldown_one_hour(svc, gh, clock):
    assert svc.check().state == "available"
    n = len(gh.hits)
    clock.advance(minutes=59)
    assert svc.check().from_cache and len(gh.hits) == n
    clock.advance(minutes=2)
    assert not svc.check().from_cache and len(gh.hits) > n


def test_failed_attempt_also_counts_and_keeps_previous_result(core, gh, svc, clock):
    svc.check()
    clock.advance(hours=2)
    gh.api_status = 500
    assert svc.check().state == "error"
    n = len(gh.hits)
    clock.advance(minutes=10)
    st = svc.check()
    assert st.from_cache and st.state == "available" and len(gh.hits) == n        # no insiste y conserva lo último válido
    assert svc.check(force=True).state == "error"                                  # «Buscar ahora» ignora el enfriamiento


# ---------- firma y manifiesto ----------
def test_tampered_manifest_signature_and_missing_assets_are_silent_errors(core, gh, svc, clock):
    gh.manifest = MANIFEST.replace(b"1.0.1", b"9.9.9")
    assert svc.check(force=True).state == "error"
    gh.manifest, gh.sig = MANIFEST, SIG[:-12]
    assert svc.check(force=True).state == "error"
    gh.sig = b"no es base64 !!"
    assert svc.check(force=True).state == "error"
    gh.sig = b""
    assert svc.check(force=True).state == "error"
    gh.sig = SIG
    for missing in ("update.json", "update.json.sig"):
        gh.drop_assets = (missing,)
        assert svc.check(force=True).state == "error"
    gh.drop_assets = ()
    assert make(core, gh, clock, key="AAAA").check(force=True).state == "error"
    assert core.settings.get("update_known_version") == ""                         # nada de lo descartado se guarda


def test_tag_must_match_manifest_version(svc, gh):
    gh.tag = "v1.0.2"
    assert svc.check(force=True).state == "ignored"
    gh.tag = "1.0.1"                                                               # sin «v»: tolerado
    assert svc.check(force=True).state == "available"
    gh.tag = "basura"
    assert svc.check(force=True).state == "ignored"


def test_signed_manifests_with_schema_page_notes_rules(core, gh, clock):
    pytest.importorskip("cryptography")
    from cryptography.hazmat.primitives import serialization
    from cryptography.hazmat.primitives.asymmetric import rsa
    priv = rsa.generate_private_key(65537, 2048)
    key = base64.b64encode(priv.public_key().public_bytes(
        serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)).decode()
    good = {"schema": 1, "version": "1.0.1", "released": "2026-12-01", "unknown": {"assets": []},
            "notes": {"es": ["Uno"], "en": ["One"]}, "page": f"https://github.com/{RELEASES_REPO}/releases/tag/v1.0.1"}

    def run(**changes):
        obj = {**good, **changes}
        gh.manifest = json.dumps(obj).encode()
        gh.sig = sign(priv, gh.manifest)
        return make(core, gh, clock, key=key).check(force=True)

    st = run()
    assert st.state == "available" and st.notes == {"es": ("Uno",), "en": ("One",)}      # campo desconocido: se ignora
    assert run(schema=2).state == "ignored"                                              # app vieja: sin error
    assert run(schema=0).state == "error" and run(schema="1").state == "error"
    assert run(page="https://evil.example/x").state == "ignored"
    assert run(page=f"http://github.com/{RELEASES_REPO}/x").state == "ignored"
    assert run(page="https://github.com/Black-024/Tally-Monitor-fake/x").state == "ignored"
    assert run(version="v1.0.1").state == "ignored"
    assert run(notes={"es": [], "en": []}).state == "ignored"
    assert run(notes={"es": ["x" * 301]}).state == "ignored"
    assert run(notes={"es": ["x"] * 41}).state == "ignored"
    assert run(notes={"es": ["x"] * 40}).state == "available"
    assert run(notes={"en": ["Only English"]}).notes == {"en": ("Only English",)}
    gh.manifest = b"\xef\xbb\xbf" + json.dumps(good).encode()                            # BOM: no válido
    gh.sig = sign(priv, gh.manifest)
    assert make(core, gh, clock, key=key).check(force=True).state == "error"
    gh.manifest = b"x" * 70_000
    gh.sig = sign(priv, gh.manifest)
    assert make(core, gh, clock, key=key).check(force=True).state == "error"            # más de 64 KB


# ---------- red ----------
def test_network_and_http_errors_are_safe(core, gh, svc):
    gh.api_status = 500
    assert svc.check(force=True).state == "error"
    gh.api_status = 200
    gh.srv.shutdown()
    assert svc.check(force=True).state == "error"


def test_asset_url_outside_repo_is_rejected(core, gh, clock):
    c = UpdateClient(gh.url, asset_prefix="https://github.com/otro/repo/releases/download/")
    assert make(core, gh, clock, client=c).check(force=True).state == "error" and len(gh.hits) == 1


def test_bad_repo_name_is_rejected(gh):
    with pytest.raises(ValueError):
        UpdateClient(gh.url).fetch_release_files("../../etc")


def test_response_size_limits(gh):
    c = gh.client()
    gh.sig = b"A" * 2_049
    with pytest.raises(ApiUnexpectedError):
        c.fetch_release_files(RELEASES_REPO)
    gh.sig, gh.manifest = SIG, b"{" * 65_537
    with pytest.raises(ApiUnexpectedError):
        c.fetch_release_files(RELEASES_REPO)


# ---------- redirecciones ----------
def test_default_redirect_policy_is_the_spec_whitelist():
    c = UpdateClient()
    assert REDIRECT_HOSTS == ("github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")
    ok = ["https://github.com/Black-024/x", "https://objects.githubusercontent.com/a?b=1",
          "https://release-assets.githubusercontent.com/x", "https://GitHub.com/x"]
    bad = ["http://github.com/x", "http://objects.githubusercontent.com/x", "https://evil.example/x",
           "https://github.com.evil.example/x", "https://evilgithub.com/x", "https://user@github.com/x",
           "https://github.com:8443/x", "ftp://github.com/x", "file:///etc/passwd", "//github.com/x", "https:///x",
           "https://127.0.0.1/x", "https://raw.githubusercontent.com/x"]
    assert all(c._redirect_allowed(u) for u in ok) and not any(c._redirect_allowed(u) for u in bad)


def test_redirects_followed_within_whitelist_max_three_hops(gh):
    c = gh.client(redirect_hosts=("127.0.0.1",), allow_insecure_test_redirects=True)
    gh.redirects = {"/dl/update.json": f"{gh.url}/hop1", "/hop1": f"{gh.url}/hop2", "/hop2": f"{gh.url}/cdn/update.json"}
    got = c.fetch_release_files(RELEASES_REPO)
    assert got.manifest == MANIFEST and got.signature == SIG and got.tag == TAG
    gh.redirects = {"/dl/update.json": "/hop1", "/hop1": "/hop2", "/hop2": "/hop3", "/hop3": "/cdn/update.json"}   # 4 saltos
    with pytest.raises(ApiUnexpectedError):
        c.fetch_release_files(RELEASES_REPO)


def test_redirect_to_non_whitelisted_host_or_http_is_refused(core, gh, clock):
    gh.redirects = {"/dl/update.json": "http://localhost:1/x"}                                   # host fuera de la lista
    c = gh.client(redirect_hosts=("127.0.0.1",), allow_insecure_test_redirects=True)
    with pytest.raises(ApiUnexpectedError):
        c.fetch_release_files(RELEASES_REPO)
    gh.redirects = {"/dl/update.json": f"{gh.url}/cdn/update.json"}                              # http sin permiso de pruebas
    strict = gh.client(redirect_hosts=("127.0.0.1",))
    with pytest.raises(ApiUnexpectedError):
        strict.fetch_release_files(RELEASES_REPO)
    assert make(core, gh, clock, client=strict).check(force=True).state == "error"
    gh.redirects = {"/repos/%s/releases/latest" % RELEASES_REPO: "https://evil.example/"}        # también la API
    with pytest.raises(ApiUnexpectedError):
        strict.fetch_release_files(RELEASES_REPO)


def test_connection_failure_is_network_error():
    with pytest.raises(ApiNetworkError):
        UpdateClient("http://127.0.0.1:9", timeout=1).fetch_release_files(RELEASES_REPO)


# ---------- ventana «Versión nueva» ----------
def test_prompt_once_per_version_and_again_after_later_24h(svc, clock):
    assert svc.should_prompt("1.0.1")
    svc.mark_prompted("1.0.1")
    clock.advance(days=3)
    assert not svc.should_prompt("1.0.1")                       # una sola vez por versión
    assert svc.should_prompt("1.0.2")                           # otra versión: de nuevo
    svc.snooze("1.0.1")                                         # «Más tarde»
    clock.advance(hours=23, minutes=59)
    assert not svc.should_prompt("1.0.1")
    clock.advance(minutes=2)
    assert svc.should_prompt("1.0.1")
    svc.mark_prompted("1.0.1")                                  # se mostró otra vez y eligió «Actualizar»
    clock.advance(days=5)
    assert not svc.should_prompt("1.0.1")


# ---------- ventana «¿Qué hay de nuevo?» ----------
def test_whats_new_first_install_then_update_then_once(core, gh, clock, tmp_path):
    (tmp_path / "1.0.1.json").write_text(json.dumps({"version": "1.0.1", "es": ["Novedad"], "en": ["News"]}), encoding="utf-8")
    first = make(core, gh, clock, current="1.0.0", notes_dirs=[tmp_path])
    assert core.settings.get("last_seen_version") == ""
    assert first.whats_new_on_start() is None                    # primera instalación: no se muestra, solo se guarda
    assert core.settings.get("last_seen_version") == "1.0.0"
    assert first.whats_new_on_start() is None
    upd = make(core, gh, clock, current="1.0.1", notes_dirs=[tmp_path])
    wn = upd.whats_new_on_start()
    assert wn.version == "1.0.1" and wn.notes == {"es": ("Novedad",), "en": ("News",)}
    assert core.settings.get("last_seen_version") == "1.0.1"
    assert upd.whats_new_on_start() is None                      # no se repite


def test_whats_new_without_packaged_file_shows_nothing_but_saves(core, gh, clock, tmp_path):
    core.settings.set("last_seen_version", "1.0.0")
    s = make(core, gh, clock, current="1.0.5", notes_dirs=[tmp_path])
    assert s.whats_new_on_start() is None and core.settings.get("last_seen_version") == "1.0.5"


def test_whats_new_uses_real_packaged_notes(core, gh, clock):
    core.settings.set("last_seen_version", "0.9.0")
    wn = make(core, gh, clock, current="1.0.0").whats_new_on_start()
    assert wn is not None and wn.version == "1.0.0" and wn.notes["es"] and wn.notes["en"]


# ---------- ajustes internos validados ----------
def test_internal_settings_are_validated(core):
    s = core.settings
    for key, bad in [("update_last_check", "-1"), ("update_last_check", "abc"), ("update_known_version", "1.0"),
                     ("last_seen_version", "v1.0.0"), ("update_known_page", "https://evil.example/"),
                     ("update_known_notes", "no json"), ("update_known_notes", '{"es": []}'),
                     ("update_known_notes", '{"fr": ["x"]}'), ("update_snoozed", "2"), ("update_check", "si")]:
        with pytest.raises(ValueError):
            s.set(key, bad)
    s.set("update_known_page", f"https://github.com/{RELEASES_REPO}/releases/tag/v1.0.1")
    s.set("update_known_notes", '{"es": ["a"], "en": ["b"]}')
    s.set("last_seen_version", "1.2.3")
