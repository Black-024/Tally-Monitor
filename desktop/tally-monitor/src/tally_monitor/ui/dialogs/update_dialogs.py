"""Ventanas «Versión nueva» y «¿Qué hay de nuevo?». Solo muestran texto; abrir la página es lo único que hacen."""
from __future__ import annotations

from PySide6.QtCore import Qt, QUrl
from PySide6.QtGui import QDesktopServices
from PySide6.QtWidgets import QDialog, QHBoxLayout, QLabel, QPushButton, QVBoxLayout, QWidget

from ... import _version
from ...core.language import current as current_language
from ...core.update_manifest import is_release_page, notes_for
from .. import strings as S


def open_release_page(url: str) -> bool:
    """Abre la página de la versión en el navegador, solo si es del repositorio oficial en GitHub."""
    if not is_release_page(url, _version.RELEASES_REPO):
        return False
    QDesktopServices.openUrl(QUrl(url))
    return True


def _notes_label(items) -> QLabel:
    label = QLabel("\n".join("•  " + t for t in items))
    label.setWordWrap(True)
    label.setTextFormat(Qt.TextFormat.PlainText)       # las novedades son texto: nunca se interpretan como HTML
    return label


class _NotesDialog(QDialog):
    def __init__(self, title: str, heading: str, notes: dict, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.setWindowTitle(title)
        self.setModal(True)
        self.setMinimumWidth(480)
        self.lay = QVBoxLayout(self)
        self.lay.setSpacing(10)
        self.heading = QLabel(heading)
        self.heading.setProperty("role", "section")
        self.heading.setWordWrap(True)
        self.lay.addWidget(self.heading)
        self.items = notes_for(notes, current_language())
        self.notes_label = _notes_label(self.items)
        self.lay.addWidget(self.notes_label)


class NewVersionDialog(_NotesDialog):
    """accept() = «Actualizar» (abre la página); reject() = «Más tarde» (también al cerrar la ventana)."""

    def __init__(self, version: str, page: str, notes: dict, parent: QWidget | None = None) -> None:
        super().__init__(S.UPDATE_DIALOG_TITLE.format(version=version), S.UPDATE_DIALOG_INTRO, notes, parent)
        self.page = page
        hint = QLabel(S.UPDATE_DIALOG_HINT)
        hint.setProperty("role", "muted")
        hint.setWordWrap(True)
        self.lay.addWidget(hint)
        row = QHBoxLayout()
        row.addStretch(1)
        self.later_btn = QPushButton(S.UPDATE_DIALOG_LATER)
        self.later_btn.clicked.connect(self.reject)
        row.addWidget(self.later_btn)
        self.update_btn = QPushButton(S.UPDATE_DIALOG_UPDATE)
        self.update_btn.setProperty("variant", "primary")
        self.update_btn.clicked.connect(self._update)
        row.addWidget(self.update_btn)
        self.lay.addLayout(row)

    def _update(self) -> None:
        open_release_page(self.page)
        self.accept()


class WhatsNewDialog(_NotesDialog):
    def __init__(self, version: str, notes: dict, parent: QWidget | None = None) -> None:
        super().__init__(S.WHATSNEW_WINDOW_TITLE, S.WHATSNEW_HEADING.format(version=version), notes, parent)
        row = QHBoxLayout()
        row.addStretch(1)
        self.close_btn = QPushButton(S.BTN_CLOSE)
        self.close_btn.setProperty("variant", "primary")
        self.close_btn.clicked.connect(self.accept)
        row.addWidget(self.close_btn)
        self.lay.addLayout(row)
