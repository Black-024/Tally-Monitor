"""Aviso de versión nueva (activado por defecto, se apaga en Ajustes). Nunca descarga ni instala nada.

Flujo: releases/latest -> update.json + update.json.sig -> firma RSA estricta -> manifiesto -> comparar con la instalada.
Cualquier fallo de red o de firma es silencioso (estado «error»). Enfriamiento de 1 hora entre consultas automáticas.
"""
from __future__ import annotations

import json
from dataclasses import dataclass, field
from pathlib import Path

from .. import _update_key
from ..api.update_client import UpdateClient
from ..core import rsa_verify
from ..core.clock import Clock
from ..core.release_notes import load_release_notes
from ..core.update_manifest import Manifest, ManifestError, ManifestIgnored, parse_manifest, tag_to_version
from ..core.versioning import is_newer
from .settings_service import SettingsService

COOLDOWN_SECONDS = 3600          # entre consultas automáticas
REMIND_SECONDS = 24 * 3600       # «Más tarde» vuelve a avisar después de 24 h


@dataclass(frozen=True)
class UpdateStatus:
    state: str                     # disabled | not_configured | up_to_date | available | ignored | error
    latest: str | None = None
    url: str | None = None
    notes: dict = field(default_factory=dict)      # {"es": (...), "en": (...)}
    released: str = ""
    from_cache: bool = False       # True = salió del resultado guardado (enfriamiento), sin red


@dataclass(frozen=True)
class WhatsNew:
    version: str
    notes: dict


class UpdateService:
    def __init__(self, client: UpdateClient, settings: SettingsService, current_version: str, repo: str, *,
                 public_key_b64: str | None = None, clock: Clock | None = None, notes_dirs: list[Path] | None = None) -> None:
        self._client, self._settings, self._current, self._repo = client, settings, current_version, repo
        self._key_b64 = _update_key.PUBLIC_KEY_B64 if public_key_b64 is None else public_key_b64
        self._clock, self._notes_dirs = clock or Clock(), notes_dirs

    # ---------- preferencia ----------
    def enabled(self) -> bool:
        return self._settings.get("update_check") == "1"

    def set_enabled(self, on: bool) -> None:
        self._settings.set("update_check", "1" if on else "0")

    def _now(self) -> int:
        return int(self._clock.now().timestamp())

    # ---------- resultado guardado ----------
    def known(self) -> UpdateStatus:
        """Último resultado válido guardado (sin red). `available` solo si sigue siendo más nuevo que lo instalado."""
        g = self._settings.get
        version, page = g("update_known_version"), g("update_known_page")
        if version and page and is_newer(version, self._current):
            try:
                notes = {k: tuple(v) for k, v in json.loads(g("update_known_notes") or "{}").items()}
            except ValueError:
                notes = {}
            return UpdateStatus("available", version, page, notes, g("update_known_released"), from_cache=True)
        return UpdateStatus("up_to_date", from_cache=True)

    def _store(self, m: Manifest | None) -> None:
        s = self._settings
        s.set("update_known_version", m.version if m else "")
        s.set("update_known_page", m.page if m else "")
        s.set("update_known_notes", json.dumps({k: list(v) for k, v in m.notes.items()}, ensure_ascii=False) if m else "")
        s.set("update_known_released", m.released if m else "")

    # ---------- consulta ----------
    def check(self, *, force: bool = False) -> UpdateStatus:
        """`force` = «Buscar ahora»: consulta aunque esté apagado y sin enfriamiento."""
        if not force:
            if not self.enabled():
                return UpdateStatus("disabled")
            if not self._key_b64 or not self._repo:
                return UpdateStatus("not_configured")
            try:
                if self._now() - int(self._settings.get("update_last_check")) < COOLDOWN_SECONDS:
                    return self.known()
            except Exception:  # noqa: BLE001 - un valor ilegible nunca debe impedir consultar
                pass
        elif not self._key_b64 or not self._repo:
            return UpdateStatus("not_configured")
        try:
            self._settings.set("update_last_check", str(self._now()))      # el intento cuenta aunque falle
        except Exception:  # noqa: BLE001
            pass
        try:
            files = self._client.fetch_release_files(self._repo)
        except Exception:  # noqa: BLE001 - un aviso nunca debe romper ni molestar
            return UpdateStatus("error")
        if not rsa_verify.verify_b64(self._key_b64, files.manifest, files.signature):
            return UpdateStatus("error")                    # sin firma válida se descarta TODO, sin mostrar nada
        try:
            manifest = parse_manifest(files.manifest, tag=files.tag, repo=self._repo)
        except ManifestIgnored:
            return UpdateStatus("ignored")
        except ManifestError:
            return UpdateStatus("error")
        try:
            self._store(manifest if is_newer(manifest.version, self._current) else None)
        except Exception:  # noqa: BLE001 - no poder guardar el resultado no debe ocultar el aviso
            pass
        if is_newer(manifest.version, self._current):
            return UpdateStatus("available", manifest.version, manifest.page, manifest.notes, manifest.released)
        return UpdateStatus("up_to_date", manifest.version)

    # ---------- ventana «Versión nueva» ----------
    def should_prompt(self, version: str) -> bool:
        """Una vez por versión; si el usuario eligió «Más tarde», de nuevo pasadas 24 h."""
        g = self._settings.get
        if g("update_prompted_version") != version:
            return True
        try:
            return g("update_snoozed") == "1" and self._now() - int(g("update_prompted_at")) >= REMIND_SECONDS
        except ValueError:
            return False

    def mark_prompted(self, version: str) -> None:
        s = self._settings
        s.set("update_prompted_version", version)
        s.set("update_prompted_at", str(self._now()))
        s.set("update_snoozed", "0")

    def snooze(self, version: str) -> None:
        """«Más tarde»: vuelve a mostrarse dentro de 24 h."""
        s = self._settings
        s.set("update_prompted_version", version)
        s.set("update_prompted_at", str(self._now()))
        s.set("update_snoozed", "1")

    # ---------- ventana «¿Qué hay de nuevo?» ----------
    def whats_new_on_start(self) -> WhatsNew | None:
        """Tras actualizar: novedades EMPAQUETADAS de la versión instalada. Primera instalación (vacío): solo guarda.
        Siempre deja guardada la versión actual."""
        if tag_to_version(self._current) is None:
            return None
        last = self._settings.get("last_seen_version")
        if last == self._current:
            return None
        self._settings.set("last_seen_version", self._current)
        if last == "":
            return None
        notes = load_release_notes(self._current, self._notes_dirs)
        return WhatsNew(self._current, notes) if notes else None
