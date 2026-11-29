"""Preferencias simples (tabla state_setting)."""
from __future__ import annotations

import json
import re

from .._version import RELEASES_REPO
from ..core.clock import Clock
from ..core.update_manifest import clean_notes, is_release_page
from ..storage.database import Database

_ALLOWED = {"log_level": ("DEBUG", "INFO", "WARNING", "ERROR"),
            "auto_backup": ("1", "0"),
            "sync_mode": ("manual", "auto"),
            "update_check": ("1", "0"),
            "theme": ("dark", "light"),
            "notify_mode": ("off", "on"),
            "tray_hint_shown": ("0", "1"),
            "notify_interval_min": ("15", "30", "60", "360")}
_DEFAULTS = {"log_level": "INFO", "auto_backup": "1", "sync_mode": "manual", "update_check": "1", "theme": "dark",
             "notify_mode": "off", "tray_hint_shown": "0", "notify_interval_min": "60", "notified_new_total": "0",
             # internas del aviso de versión (no las edita el usuario)
             "update_last_check": "0", "update_known_version": "", "update_known_page": "", "update_known_notes": "",
             "update_known_released": "", "update_prompted_version": "", "update_prompted_at": "0",
             "update_snoozed": "0", "last_seen_version": ""}


def _is_epoch(v: str) -> bool:
    return v.isascii() and v.isdigit() and len(v) <= 12


def _is_version_or_empty(v: str) -> bool:
    return v == "" or (len(v) <= 30 and re.fullmatch(r"\d{1,9}\.\d{1,9}\.\d{1,9}", v) is not None)


def _is_page_or_empty(v: str) -> bool:
    return v == "" or is_release_page(v, RELEASES_REPO)


def _is_notes_or_empty(v: str) -> bool:
    if v == "":
        return True
    if len(v) > 30_000:
        return False
    try:
        obj = json.loads(v)
    except ValueError:
        return False
    return isinstance(obj, dict) and set(obj) <= {"es", "en"} and bool(obj) and all(clean_notes(x) for x in obj.values())


_VALIDATORS = {"notified_new_total": lambda v: v.isascii() and v.isdigit() and len(v) <= 9,
               "update_last_check": _is_epoch, "update_prompted_at": _is_epoch,
               "update_known_version": _is_version_or_empty, "update_prompted_version": _is_version_or_empty,
               "last_seen_version": _is_version_or_empty, "update_known_page": _is_page_or_empty,
               "update_known_notes": _is_notes_or_empty,
               "update_known_released": lambda v: len(v) <= 10 and v.isascii() and all(c.isdigit() or c == "-" for c in v),
               "update_snoozed": lambda v: v in ("0", "1")}


class SettingsService:
    def __init__(self, db: Database, clock: Clock | None = None) -> None:
        self._db, self._clock = db, clock or Clock()

    def get(self, key: str) -> str:
        if key not in _DEFAULTS:
            raise KeyError(key)
        with self._db.connection() as c:
            r = c.execute("SELECT value FROM state_setting WHERE key=?", (key,)).fetchone()
        return r["value"] if r else _DEFAULTS[key]

    def set(self, key: str, value: str) -> None:
        if key in _VALIDATORS:
            ok = isinstance(value, str) and _VALIDATORS[key](value)
        else:
            ok = key in _ALLOWED and value in _ALLOWED[key]
        if not ok:
            raise ValueError("Preferencia inválida")
        with self._db.transaction() as c:
            c.execute("INSERT INTO state_setting(key,value,updated_at) VALUES (?,?,?) "
                      "ON CONFLICT(key) DO UPDATE SET value=excluded.value, updated_at=excluded.updated_at",
                      (key, value, self._clock.iso()))
