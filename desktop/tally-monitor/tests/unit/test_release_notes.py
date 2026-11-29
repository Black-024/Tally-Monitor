import json

from tally_monitor._version import __version__
from tally_monitor.core.release_notes import default_dirs, load_release_notes
from tally_monitor.core.update_manifest import notes_for


def test_packaged_notes_for_current_version_exist_and_are_valid():
    notes = load_release_notes(__version__)
    assert notes and notes["es"] and notes["en"] and len(notes["es"]) == len(notes["en"])


def test_missing_or_unsafe_versions_return_none(tmp_path):
    assert load_release_notes("9.9.9") is None
    for bad in ("../1.0.0", "1.0", "1.0.0/../x", "", "v1.0.0", "1.0.0\n"):
        assert load_release_notes(bad) is None


def test_malformed_file_and_version_mismatch_are_ignored(tmp_path):
    (tmp_path / "2.0.0.json").write_text("{no es json", encoding="utf-8")
    (tmp_path / "2.0.1.json").write_text(json.dumps({"version": "9.9.9", "es": ["x"], "en": ["y"]}), encoding="utf-8")
    (tmp_path / "2.0.2.json").write_text(json.dumps({"version": "2.0.2", "es": [], "en": "texto"}), encoding="utf-8")
    (tmp_path / "2.0.3.json").write_text(json.dumps({"version": "2.0.3", "es": ["solo español"]}), encoding="utf-8")
    for v in ("2.0.0", "2.0.1", "2.0.2"):
        assert load_release_notes(v, [tmp_path]) is None
    notes = load_release_notes("2.0.3", [tmp_path])
    assert notes == {"es": ("solo español",)} and notes_for(notes, "en") == ("solo español",)


def test_default_dirs_cover_bundle_and_source():
    names = [str(p) for p in default_dirs()]
    assert any(n.endswith("novedades") for n in names) and len(names) == 2
