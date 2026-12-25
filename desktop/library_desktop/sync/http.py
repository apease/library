"""HTTP front end for the sync service, run in a background thread."""

import json
import socket
import threading
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Callable

from ..data.pairing import PairingStore
from ..data.repository import BookRepository
from .service import Reply, SyncService

DEFAULT_PORT = 8765
MAX_BODY = 32 * 1024 * 1024
IDLE_TIMEOUT_S = 30


def lan_address() -> str:
    """The address other devices on the network most likely reach this computer at."""
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
        try:
            s.connect(("192.0.2.1", 9))  # TEST-NET-1; connecting a UDP socket sends nothing
            return s.getsockname()[0]
        except OSError:
            return "127.0.0.1"


def pairing_uri(host: str, port: int, token: str, server_id: str) -> str:
    query = urllib.parse.urlencode({"token": token, "server": server_id})
    return f"libsync://{host}:{port}/?{query}"


class SyncServer:
    """Serves ``/api/v1/hello`` and ``/api/v1/sync`` for the library at ``db_path``.

    ``on_change`` is called from the server thread after a request changed the library.
    """

    def __init__(
        self,
        db_path: Path | str,
        device_id: str,
        host: str = "0.0.0.0",
        port: int = DEFAULT_PORT,
        server_name: str | None = None,
        on_change: Callable[[], None] | None = None,
    ):
        self.books = BookRepository(db_path, device_id)
        self.pairing = PairingStore(db_path)
        self.service = SyncService(self.books, self.pairing, server_name or socket.gethostname())
        self._on_change = on_change
        # One thread per connection, so an idle keep-alive connection from one phone can't block another;
        # the lock keeps database work to one request at a time on the shared connections.
        self._lock = threading.Lock()
        self._httpd = ThreadingHTTPServer((host, port), self._handler())
        self._httpd.daemon_threads = True
        self._thread: threading.Thread | None = None

    @property
    def port(self) -> int:
        return self._httpd.server_address[1]

    def start(self) -> None:
        self._thread = threading.Thread(target=self._httpd.serve_forever, name="sync-server", daemon=True)
        self._thread.start()

    def serve_forever(self) -> None:
        self._httpd.serve_forever()

    def stop(self) -> None:
        self._httpd.shutdown()
        self._httpd.server_close()
        if self._thread:
            self._thread.join(timeout=5)
        self.books.close()
        self.pairing.close()

    def _handler(self) -> type[BaseHTTPRequestHandler]:
        server = self

        class Handler(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"
            timeout = IDLE_TIMEOUT_S

            def do_GET(self) -> None:  # noqa: N802 - http.server API
                if self.path == "/api/v1/hello":
                    with server._lock:
                        reply = server.service.hello()
                    self._send(reply)
                else:
                    self._send(Reply(404, {"error": "not_found", "message": self.path}))

            def do_POST(self) -> None:  # noqa: N802 - http.server API
                if self.path != "/api/v1/sync":
                    self._send(Reply(404, {"error": "not_found", "message": self.path}))
                    return
                length = int(self.headers.get("Content-Length") or 0)
                if length > MAX_BODY:
                    self._send(Reply(413, {"error": "bad_request", "message": "Request too large"}))
                    return
                try:
                    request = json.loads(self.rfile.read(length).decode("utf-8"))
                except (UnicodeDecodeError, ValueError):
                    self._send(Reply(400, {"error": "bad_request", "message": "Body is not JSON"}))
                    return
                auth = self.headers.get("Authorization", "")
                token = auth[len("Bearer ") :] if auth.startswith("Bearer ") else None
                with server._lock:
                    reply = server.service.sync(token, request)
                self._send(reply)
                if reply.changed and server._on_change:
                    server._on_change()

            def _send(self, reply: Reply) -> None:
                data = json.dumps(reply.body).encode("utf-8")
                self.send_response(reply.status)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)

            def log_message(self, *args: object) -> None:
                pass

        return Handler
