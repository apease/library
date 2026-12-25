"""Application entry point. M0 placeholder window; real UI arrives in M5."""

import sys


def main() -> int:
    import gi

    gi.require_version("Gtk", "4.0")
    gi.require_version("Adw", "1")
    from gi.repository import Adw, Gtk

    from .data.location import Location

    def on_activate(app: Adw.Application) -> None:
        win = Adw.ApplicationWindow(application=app, title="Home Library")
        win.set_default_size(480, 200)
        label = Gtk.Label(label="Locations: " + ", ".join(loc.value for loc in Location))
        win.set_content(label)
        win.present()

    app = Adw.Application(application_id="org.home.library")
    app.connect("activate", on_activate)
    return app.run(sys.argv)


if __name__ == "__main__":
    sys.exit(main())
