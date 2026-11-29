"""Manifiesto de actualización `update.json` (ya verificado por firma) y novedades. Lógica pura."""
from __future__ import annotations

import json
import re
from dataclasses import dataclass

SUPPORTED_SCHEMA = 1
MAX_MANIFEST_BYTES = 65_536
MAX_NOTES, MAX_NOTE_CHARS = 40, 300
_VER = re.compile(r"^\d{1,9}\.\d{1,9}\.\d{1,9}$")


class ManifestError(ValueError):
    """Manifiesto mal formado (se descarta como error)."""


class ManifestIgnored(Exception):
    """Manifiesto válido pero que no corresponde mostrar (esquema nuevo, versión que no coincide, enlace ajeno...)."""


@dataclass(frozen=True)
class Manifest:
    version: str
    released: str
    notes: dict          # {"es": tuple[str, ...], "en": tuple[str, ...]}: solo los idiomas presentes
    page: str


def release_page_prefix(repo: str) -> str:
    return f"https://github.com/{repo}/"


def is_release_page(url: str, repo: str) -> bool:
    return isinstance(url, str) and len(url) <= 400 and url.startswith(release_page_prefix(repo)) \
        and not any(c.isspace() or ord(c) < 32 for c in url)


def clean_notes(value) -> tuple[str, ...] | None:
    """Lista de 1 a 40 textos (1..300 caracteres) o None si no es válida."""
    if not isinstance(value, list) or not 1 <= len(value) <= MAX_NOTES:
        return None
    out = []
    for item in value:
        if not isinstance(item, str) or not item.strip() or len(item) > MAX_NOTE_CHARS:
            return None
        out.append(item)
    return tuple(out)


def notes_for(notes: dict, lang: str) -> tuple[str, ...]:
    """Novedades en el idioma activo; si falta, el otro."""
    other = "en" if lang == "es" else "es"
    return tuple(notes.get(lang) or notes.get(other) or ())


def tag_to_version(tag: str) -> str | None:
    v = tag[1:] if isinstance(tag, str) and tag.startswith("v") else tag
    return v if isinstance(v, str) and _VER.match(v) else None


def parse_manifest(raw: bytes, *, tag: str, repo: str) -> Manifest:
    """Interpreta los bytes (ya con la firma verificada). ManifestError = defectuoso; ManifestIgnored = se ignora."""
    if not isinstance(raw, (bytes, bytearray)) or len(raw) > MAX_MANIFEST_BYTES:
        raise ManifestError("tamaño")
    try:
        obj = json.loads(bytes(raw).decode("utf-8"))        # un BOM hace fallar la lectura: es lo que pide la especificación
    except (UnicodeDecodeError, ValueError, RecursionError):
        raise ManifestError("json") from None
    if not isinstance(obj, dict):
        raise ManifestError("objeto")
    schema = obj.get("schema")
    if isinstance(schema, bool) or not isinstance(schema, int) or schema < 1:
        raise ManifestError("schema")
    if schema > SUPPORTED_SCHEMA:
        raise ManifestIgnored("schema")
    version = obj.get("version")
    if not isinstance(version, str) or not _VER.match(version) or version != tag_to_version(tag):
        raise ManifestIgnored("version")
    page = obj.get("page")
    if not is_release_page(page, repo):
        raise ManifestIgnored("page")
    raw_notes = obj.get("notes")
    if not isinstance(raw_notes, dict):
        raise ManifestIgnored("notes")
    notes = {}
    for lang in ("es", "en"):
        cleaned = clean_notes(raw_notes.get(lang))
        if cleaned:
            notes[lang] = cleaned
    if not notes:
        raise ManifestIgnored("notes")
    released = obj.get("released")
    return Manifest(version, released[:10] if isinstance(released, str) else "", notes, page)
