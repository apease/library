"""Sync server: shared vectors (docs/sync-protocol.md 6.2), HTTP layer and headless command."""

import json
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

import pytest
from conftest import load_vectors

from library_desktop.data import BookDraft, BookRepository, Location
from library_desktop.data.pairing import PairingStore
from library_desktop.sync.http import SyncServer, pairing_uri
from library_desktop.sync.service import SyncService

VECTORS = load_vectors("sync-server")
KEYS = ("id", "updated_at", "updated_by", "deleted", "server_seq")


def load_state(repo: BookRepository, seq: int, rows: list[dict]) -> None:
    """Writes rows with their given server_seq, bypassing the normal sequence numbering."""
    db = repo._db
    for row in rows:
        r = {**VECTORS["defaults"], **row}
        db.execute(
            "INSERT INTO book (id, title, authors, publisher, location, created_at, updated_at, updated_by,"
            " deleted, server_seq) VALUES (?, ?, '[]', '', ?, ?, ?, ?, ?, ?)",
            (
                r["id"],
                r["title"],
                r["location"],
                r["created_at"],
                r["updated_at"],
                r["updated_by"],
                int(r["deleted"]),
                r["server_seq"],
            ),
        )
    db.execute("UPDATE sync_meta SET value = ? WHERE key = 'last_seq'", (str(seq),))
    db.execute("UPDATE sync_meta SET value = ? WHERE key = 'server_id'", (VECTORS["server_id"],))


@pytest.fixture
def store(tmp_path):
    repo = BookRepository(tmp_path / "db", "desk")
    pairing = PairingStore(tmp_path / "db")
    yield repo, pairing
    repo.close()
    pairing.close()


@pytest.mark.parametrize("case", VECTORS["cases"], ids=lambda c: c["name"])
def test_server_vectors(case, store):
    repo, pairing = store
    load_state(repo, case["initial"]["seq"], case["initial"]["rows"])
    token = pairing.pair("phone")
    service = SyncService(repo, pairing, clock=lambda: case["server_time"], page_limit=case.get("page_limit", 500))
    request = {**case["request"], "changes": [{**VECTORS["defaults"], **c} for c in case["request"]["changes"]]}
    reply = service.sync(token, request)
    if "error" in case:
        assert (reply.status, reply.body["error"]) == (case["error"]["status"], case["error"]["error"])
        return
    exp = case["expected"]
    assert reply.status == 200
    body = reply.body
    assert body["accepted"] == exp["accepted"]
    assert body["rejected"] == exp["rejected"]
    assert [c["id"] for c in body["changes"]] == exp["change_ids"]
    assert (body["next_seq"], body["more"]) == (exp["next_seq"], exp["more"])
    stored = sorted(({k: getattr(b, k) for k in KEYS} for b in repo.changed_since(-1, 1000)), key=lambda r: r["id"])
    expected_rows = sorted(
        ({k: {**VECTORS["defaults"], **r}[k] for k in KEYS} for r in exp["rows_after"]), key=lambda r: r["id"]
    )
    assert stored == expected_rows
    assert repo.last_seq == exp["seq_after"]
    assert all("server_seq" in c for c in body["changes"])


def test_unknown_and_revoked_tokens_are_refused(store):
    repo, pairing = store
    service = SyncService(repo, pairing)
    request = {"protocol": 1, "device_id": "p", "server_id": repo.server_id, "since_seq": 0, "changes": []}
    assert service.sync("nope", request).status == 401
    assert service.sync(None, request).status == 401
    token = pairing.pair("Alice's phone")
    assert service.sync(token, request).status == 200
    device = pairing.devices()[0]
    assert (device.label, device.device_id) == ("Alice's phone", "p") and device.last_sync_at
    pairing.revoke(device.token_sha256)
    assert service.sync(token, request).status == 401
    assert pairing.devices() == []


def test_malformed_requests(store):
    repo, pairing = store
    service = SyncService(repo, pairing)
    token = pairing.pair("p")
    assert service.sync(token, []).status == 400
    assert service.sync(token, {"changes": "x"}).status == 400
    bad_since = {"protocol": 1, "device_id": "p", "server_id": repo.server_id, "since_seq": -1, "changes": []}
    assert service.sync(token, bad_since).status == 400
    non_object = {**bad_since, "since_seq": 0, "changes": [42]}
    assert service.sync(token, non_object).body["rejected"] == [{"id": "", "reason": "invalid_id"}]


def test_tokens_are_stored_hashed(store, tmp_path):
    _, pairing = store
    token = pairing.pair("p")
    assert token.encode() not in (tmp_path / "db").read_bytes()


def _call(url, body=None, token=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, headers={"Content-Type": "application/json"})
    if token:
        req.add_header("Authorization", f"Bearer {token}")
    try:
        with urllib.request.urlopen(req, timeout=5) as r:
            return r.status, json.loads(r.read())
    except urllib.error.HTTPError as err:
        return err.code, json.loads(err.read())


def test_http_round_trip_and_change_notification(tmp_path):
    changes = []
    server = SyncServer(tmp_path / "db", "desk", host="127.0.0.1", port=0, on_change=lambda: changes.append(1))
    server.start()
    try:
        base = f"http://127.0.0.1:{server.port}/api/v1"
        status, hello = _call(f"{base}/hello")
        assert status == 200 and hello["protocol"] == 1 and hello["server_id"] == server.books.server_id
        token = server.pairing.pair("phone")
        book = {
            "id": "00000000-0000-4000-8000-000000000001", "title": "Dune", "authors": ["Frank Herbert"],
            "publisher": "", "location": "loaned", "location_detail": "Bob", "created_at": 1, "updated_at": 2,
            "updated_by": "phone-1", "deleted": False,
        }  # fmt: skip
        request = {
            "protocol": 1,
            "device_id": "phone-1",
            "server_id": hello["server_id"],
            "since_seq": 0,
            "changes": [book],
        }
        status, reply = _call(f"{base}/sync", request, token)
        assert status == 200 and reply["accepted"] == [book["id"]] and reply["next_seq"] == 1
        # The server notifies after sending its reply, so the notification may land a moment later.
        deadline = time.monotonic() + 5
        while not changes and time.monotonic() < deadline:
            time.sleep(0.01)
        assert changes == [1]
        assert _call(f"{base}/sync", request, "wrong")[0] == 401
        assert _call(f"{base}/nothing")[0] == 404
        raw = urllib.request.Request(f"{base}/sync", data=b"not json", headers={"Authorization": f"Bearer {token}"})
        with pytest.raises(urllib.error.HTTPError) as err:
            urllib.request.urlopen(raw, timeout=5)
        assert err.value.code == 400
        status, again = _call(f"{base}/sync", {**request, "since_seq": 1}, token)
        assert again["accepted"] == [book["id"]] and len(changes) == 1
    finally:
        server.stop()
    repo = BookRepository(tmp_path / "db", "desk")
    assert repo.get(book["id"]).location_detail == "Bob"
    repo.close()


def test_desktop_edits_reach_phones(tmp_path):
    server = SyncServer(tmp_path / "db", "desk", host="127.0.0.1", port=0)
    server.start()
    gui = BookRepository(tmp_path / "db", "desk")
    try:
        gui.add(BookDraft(title="Emma", location=Location.RANCH))
        token = server.pairing.pair("phone")
        request = {"protocol": 1, "device_id": "p", "server_id": gui.server_id, "since_seq": 0, "changes": []}
        _, reply = _call(f"http://127.0.0.1:{server.port}/api/v1/sync", request, token)
        assert [c["title"] for c in reply["changes"]] == ["Emma"] and reply["changes"][0]["location"] == "ranch"
    finally:
        gui.close()
        server.stop()


def test_pairing_uri():
    assert pairing_uri("192.168.1.5", 8765, "a/b+c", "srv") == "libsync://192.168.1.5:8765/?token=a%2Fb%2Bc&server=srv"


def test_headless_command_pairs_and_serves(tmp_path):
    proc = subprocess.Popen(
        [sys.executable, "-m", "library_desktop.sync", "--db", str(tmp_path / "db"), "--host", "127.0.0.1",
         "--port", "0", "--pair", "test phone", "--device-id", "desk"],
        stdout=subprocess.PIPE, text=True,
    )  # fmt: skip
    try:
        listening = proc.stdout.readline().strip()
        pairing = proc.stdout.readline().strip()
        assert listening.startswith("listening on http://127.0.0.1:")
        uri = urllib.parse.urlsplit(pairing.removeprefix("pairing: "))
        params = urllib.parse.parse_qs(uri.query)
        status, hello = _call(f"http://127.0.0.1:{uri.port}/api/v1/hello")
        assert status == 200 and hello["server_id"] == params["server"][0]
        request = {"protocol": 1, "device_id": "p", "server_id": hello["server_id"], "since_seq": 0, "changes": []}
        assert _call(f"http://127.0.0.1:{uri.port}/api/v1/sync", request, params["token"][0])[0] == 200
    finally:
        proc.terminate()
        proc.wait(timeout=5)


def test_idle_keep_alive_connection_does_not_block_another_phone(tmp_path):
    import http.client

    server = SyncServer(tmp_path / "db", "desk", host="127.0.0.1", port=0)
    server.start()
    try:
        first = http.client.HTTPConnection("127.0.0.1", server.port, timeout=5)
        first.request("GET", "/api/v1/hello")
        assert first.getresponse().read()
        # `first` stays open and idle; a second phone must still be served promptly.
        second = http.client.HTTPConnection("127.0.0.1", server.port, timeout=3)
        second.request("GET", "/api/v1/hello")
        assert second.getresponse().status == 200
        first.close()
        second.close()
    finally:
        server.stop()
