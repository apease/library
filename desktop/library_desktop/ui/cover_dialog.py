"""Cover search dialog: photo -> OCR -> search terms -> works -> editions."""

from typing import Callable

from gi.repository import Adw, Gtk
from PIL import Image

from ..data.book import BookDraft
from ..flows import cover
from ..lookup.candidate import Candidate
from ..lookup.cover import CoverQuery
from ..scan.ocr import OcrUnavailable, read_cover
from .background import run_in_thread
from .camera_view import CameraView
from .context import AppContext
from .covers import CoverCache
from .images import choose_image


class CoverDialog(Adw.Dialog):
    def __init__(self, ctx: AppContext, covers: CoverCache, on_found: Callable[[BookDraft], None]):
        super().__init__(title="Photograph Cover", content_width=640, content_height=680)
        self.flow = cover.CoverFlow(ctx.settings, ctx.lookup())
        self._covers = covers
        self._on_found = on_found

        header = Adw.HeaderBar()
        self.back_button = Gtk.Button(icon_name="go-previous-symbolic", tooltip_text="Back")
        self.back_button.connect("clicked", lambda *_: self.flow.back() and self._render())
        header.pack_start(self.back_button)

        self.stack = Gtk.Stack(transition_type=Gtk.StackTransitionType.CROSSFADE)
        self.camera = CameraView()
        capture = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12)
        capture.append(self.camera)
        buttons = Gtk.Box(spacing=12, halign=Gtk.Align.CENTER, margin_bottom=16)
        take = Gtk.Button(label="Take Photo")
        take.add_css_class("suggested-action")
        take.connect("clicked", lambda *_: self.camera.last_frame and self.recognize(self.camera.last_frame))
        open_button = Gtk.Button(label="Open Photo...")
        open_button.connect("clicked", lambda *_: choose_image(self, self.recognize, self._toast))
        buttons.append(take)
        buttons.append(open_button)
        capture.append(
            Gtk.Label(label="Fill the frame with the front cover, in good light.", css_classes=["dim-label"])
        )
        capture.append(buttons)
        self.stack.add_named(capture, "capture")

        self.busy_label = Gtk.Label()
        busy = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12, valign=Gtk.Align.CENTER)
        busy.append(Adw.Spinner() if hasattr(Adw, "Spinner") else Gtk.Spinner(spinning=True, height_request=32))
        busy.append(self.busy_label)
        self.stack.add_named(busy, "busy")

        query_page = Adw.PreferencesPage()
        self.query_group = Adw.PreferencesGroup()
        self.title_row = Adw.EntryRow(title="Title")
        self.author_row = Adw.EntryRow(title="Author (optional)")
        self.query_group.add(self.title_row)
        self.query_group.add(self.author_row)
        search = Gtk.Button(label="Search", halign=Gtk.Align.CENTER, margin_top=12)
        search.add_css_class("suggested-action")
        search.add_css_class("pill")
        search.connect("clicked", lambda *_: self.search())
        self.title_row.connect("entry-activated", lambda *_: self.search())
        self.query_group.add(search)
        query_page.add(self.query_group)
        self.stack.add_named(query_page, "query")

        self.list_page = Adw.PreferencesPage()
        self.list_group: Adw.PreferencesGroup | None = None
        self.stack.add_named(self.list_page, "list")

        self.toasts = Adw.ToastOverlay(child=self.stack)
        view = Adw.ToolbarView(content=self.toasts)
        view.add_top_bar(header)
        self.set_child(view)
        self.camera.stop_when_closing(self)
        self.connect("map", lambda *_: self.flow.state == cover.Capture() and self.camera.start())
        self._render()

    def _toast(self, text: str) -> None:
        self.toasts.add_toast(Adw.Toast(title=text))

    def _busy(self, text: str) -> None:
        self.busy_label.set_label(text)
        self.stack.set_visible_child_name("busy")

    def recognize(self, image: Image.Image) -> None:
        self.camera.stop()
        self._busy("Reading the cover...")

        def done(lines, error) -> None:
            if isinstance(error, OcrUnavailable):
                self._toast(str(error))
                self.flow.on_ocr([])
            else:
                self.flow.on_ocr(lines or [])
            self._render()

        run_in_thread(lambda: read_cover(image), done)

    def search(self) -> None:
        title, author = self.title_row.get_text(), self.author_row.get_text()
        if not title.strip():
            return
        self._busy(f'Searching for "{title.strip()}"...')
        run_in_thread(lambda: self.flow.search(title, author), lambda *_: self._render())

    def choose(self, candidate: Candidate) -> None:
        self._busy(f"Finding editions of {candidate.title}..." if candidate.work_key else "Opening...")
        run_in_thread(lambda: self.flow.choose(candidate), lambda *_: self._render())

    def _manual(self, query: CoverQuery) -> None:
        self.flow.enter_manually(query)
        self._render()

    def _render(self) -> None:
        s = self.flow.state
        self.back_button.set_visible(not isinstance(s, cover.Capture))
        if isinstance(s, cover.Capture):
            self.stack.set_visible_child_name("capture")
            if self.get_mapped():
                self.camera.start()
        elif isinstance(s, cover.Query):
            self.title_row.set_text(s.title)
            self.author_row.set_text(s.author)
            self.query_group.set_description(
                "No title could be read from the photo. Type it instead."
                if s.no_text
                else "Check what was read from the cover, then search."
            )
            self.stack.set_visible_child_name("query")
        elif isinstance(s, cover.Results):
            heading = f'No matches for "{s.query.title}".' if not s.candidates else "Which book is it?"
            self._show_list(heading, s.candidates, ("None of These - Enter by Hand", lambda: self._manual(s.query)))
        elif isinstance(s, cover.Editions):
            self._show_list(
                "Which edition? Check the publisher and year on the copyright page.",
                s.editions,
                (
                    "Not Listed - Enter by Hand",
                    lambda: self._manual(CoverQuery(s.work.title, s.work.authors[0] if s.work.authors else None)),
                ),
            )
        elif isinstance(s, cover.Failed):
            self._toast(f"Couldn't reach the book services: {s.message}")
            self.flow.back()
            self._render()
        elif isinstance(s, cover.Found):
            self.close()
            self._on_found(s.draft)

    def _show_list(self, heading: str, candidates, footer: tuple[str, Callable[[], None]]) -> None:
        if self.list_group is not None:
            self.list_page.remove(self.list_group)
        self.list_group = Adw.PreferencesGroup(title=heading)
        for c in candidates:
            facts = [
                c.publisher or None,
                str(c.published_year) if c.published_year else None,
                f"ISBN {c.isbn13}" if c.isbn13 else None,
            ]
            subtitle = "; ".join(c.authors)
            extra = " - ".join(f for f in facts if f)
            row = Adw.ActionRow(
                title=c.title + (f": {c.subtitle}" if c.subtitle else ""),
                subtitle="\n".join(x for x in (subtitle, extra, "Choose to see editions" if c.work_key else "") if x),
                activatable=True,
                use_markup=False,
            )
            row.add_prefix(self._covers.thumbnail(c.cover_url))
            row.add_suffix(Gtk.Image(icon_name="go-next-symbolic"))
            row.connect("activated", lambda _r, cand=c: self.choose(cand))
            self.list_group.add(row)
        label, action = footer
        button = Gtk.Button(label=label, halign=Gtk.Align.CENTER, margin_top=12)
        button.add_css_class("flat")
        button.connect("clicked", lambda *_: action())
        self.list_group.add(button)
        self.list_page.add(self.list_group)
        self.stack.set_visible_child_name("list")
