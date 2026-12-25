"""Running blocking work off the GTK main loop."""

import threading
from typing import Any, Callable

from gi.repository import GLib


def run_in_thread(work: Callable[[], Any], done: Callable[[Any, BaseException | None], None]) -> None:
    """Runs ``work`` in a daemon thread, then calls ``done(result, error)`` on the main loop."""

    def target() -> None:
        try:
            result, error = work(), None
        except Exception as err:  # noqa: BLE001 - handed to the caller on the main loop
            result, error = None, err

        def deliver() -> bool:
            done(result, error)
            return GLib.SOURCE_REMOVE

        GLib.idle_add(deliver)

    threading.Thread(target=target, daemon=True).start()
