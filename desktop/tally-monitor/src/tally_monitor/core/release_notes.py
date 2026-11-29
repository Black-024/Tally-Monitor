"""Novedades EMPAQUETADAS en la app (`novedades/<versión>.json`): se leen sin red, desarrollo o PyInstaller."""
from __future__ import annotations

import json
import re
import sys
from pathlib import Path

from .update_manifest import clean_notes

_VER = re.compile(r"^\d{1,9}\.\d{1,9}\.\d{1,9}$")


def _package_dir() -> Path:
    bundled = getattr(sys, "_MEIPASS", None)
    return Path(bundled) / "tally_monitor" if bundled else Path(__file__).resolve().parents[1]


def default_dirs() -> list[Path]:
    """Empaquetado: <recursos>/tally_monitor/novedades. Código fuente: <raíz del proyecto>/novedades."""
    return [_package_dir() / "novedades", Path(__file__).resolve().parents[3] / "novedades"]


def load_release_notes(version: str, dirs: list[Path] | None = None) -> dict | None:
    """{"es": (...), "en": (...)} con lo que haya de válido para esa versión, o None si no existe o está mal formado."""
    if not isinstance(version, str) or not _VER.match(version):       # también impide salirse de la carpeta
        return None
    for base in (dirs if dirs is not None else default_dirs()):
        path = Path(base) / f"{version}.json"
        try:
            if not path.is_file() or path.stat().st_size > 65_536:
                continue
            obj = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            continue
        if not isinstance(obj, dict) or obj.get("version") != version:
            continue
        notes = {lang: c for lang in ("es", "en") if (c := clean_notes(obj.get(lang)))}
        if notes:
            return notes
    return None
