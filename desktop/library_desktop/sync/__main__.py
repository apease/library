"""Headless sync server: ``python3 -m library_desktop.sync [--pair "Alice's phone"]``.

Serves the same library as the desktop app, for computers without a
screen or for testing. Do not run it while the desktop app's own server
is on, since both use the same port by default.
"""

import argparse
import signal
import sys
from pathlib import Path

from ..data.settings import SettingsStore, default_data_dir
from .http import DEFAULT_PORT, SyncServer, lan_address, pairing_uri


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="python3 -m library_desktop.sync", description=__doc__.splitlines()[0])
    parser.add_argument("--db", type=Path, default=default_data_dir() / "library.db", help="library database")
    parser.add_argument("--host", default="0.0.0.0", help="address to listen on")
    parser.add_argument("--port", type=int, default=DEFAULT_PORT, help="port (0 picks a free one)")
    parser.add_argument(
        "--pair",
        metavar="LABEL",
        action="append",
        default=[],
        help="pair a new phone and print its pairing text (repeatable)",
    )
    parser.add_argument("--device-id", help="identity for edits made by this computer (default: from settings)")
    args = parser.parse_args(argv)

    args.db.parent.mkdir(parents=True, exist_ok=True)
    device_id = args.device_id or SettingsStore().device_id()
    server = SyncServer(args.db, device_id, args.host, args.port)
    print(f"listening on http://{args.host}:{server.port}", flush=True)
    host = lan_address() if args.host in ("0.0.0.0", "") else args.host
    for label in args.pair:
        token = server.pairing.pair(label)
        print(f"pairing: {pairing_uri(host, server.port, token, server.books.server_id)}", flush=True)
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(0))
    try:
        server.serve_forever()
    except (KeyboardInterrupt, SystemExit):
        pass
    finally:
        server.stop()
    return 0


if __name__ == "__main__":
    sys.exit(main())
