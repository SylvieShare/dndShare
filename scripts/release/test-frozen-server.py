"""Rehearse two trusted release archives on loopback with an ephemeral PostgreSQL."""
import argparse
import base64
import hashlib
import http.client
import json
import os
import re
import secrets
import subprocess
import sys
import tarfile
import tempfile
import time
from contextlib import contextmanager
from http.cookies import SimpleCookie
from pathlib import Path
from urllib.parse import urlparse

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from test import free_port, postgres


def check(ok, message):
    if not ok:
        raise RuntimeError(message)


def unpack(release, destination):
    sha, expected = (release / "manifest").read_text().split()
    check(re.fullmatch("[a-f0-9]{40}", sha), "Invalid release identity")
    archive = release / "release.tar.gz"
    with archive.open("rb") as stream:
        check(hashlib.file_digest(stream, "sha256").hexdigest() == expected, "Archive hash mismatch")
        stream.seek(0)
        with tarfile.open(fileobj=stream, mode="r:gz") as package:
            # No archive paths, scripts or service definitions are installed.
            binary = package.getmember("dndshare.new")
            check(binary.isfile(), "Expected an embedded Go executable")
            destination.write_bytes(package.extractfile(binary).read())
            info = json.load(package.extractfile("release-info.json"))
    check(info["backend"]["commitSha"] == sha, "Inconsistent build metadata")
    destination.chmod(0o700)
    return info


class Site:
    def __init__(self, port):
        self.port = port

    def request(self, path, host="dndshare.ru", method="GET", body=None, cookie="", expected=200):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=6)
        try:
            headers = {"Host": host, "Connection": "close"}
            if cookie:
                headers["Cookie"] = cookie
            if body is not None:
                headers["Content-Type"] = "application/json"
            conn.request(method, path, None if body is None else json.dumps(body), headers)
            response = conn.getresponse()
            data = response.read()
            allowed = expected if isinstance(expected, tuple) else (expected,)
            check(response.status in allowed, f"{host}{path} returned {response.status}")
            return data, response.headers
        finally:
            conn.close()

    def authenticated(self, cookie, login):
        data = json.loads(self.request("/api/user/checkAuth", cookie=cookie)[0])
        check(data["auth"] and data["user"]["login"] == login, "Session did not survive switch")


@contextmanager
def serve(binary, sha, dsn):
    db = urlparse(dsn)
    check(db.hostname == "127.0.0.1" and db.path == "/dndshare_test_runner", "Unexpected database")
    port = free_port()
    env = dict(APP_ENV="test", HTTP_HOST="127.0.0.1", PORT=str(port), DB_URL=dsn,
               DB_USER=db.username, DB_PASSWORD="ephemeral", SESSION_SECURE_COOKIE="false",
               OBJECT_STORAGE_ENDPOINT="http://127.0.0.1:1", OBJECT_STORAGE_PUBLIC_URL="http://127.0.0.1:1",
               DEPLOYMENT_CANDIDATE="true")
    site = Site(port)
    with subprocess.Popen([binary], cwd=binary.parent, env=env, stdout=subprocess.DEVNULL,
                          stderr=subprocess.DEVNULL) as process:
        try:
            deadline = time.monotonic() + 40
            while time.monotonic() < deadline:
                check(process.poll() is None, "Server exited before readiness")
                try:
                    health = json.loads(site.request("/api/health")[0])
                except OSError:
                    time.sleep(.15)
                    continue
                check(health["status"] == "ok" and health["commitSha"] == sha, "Unexpected health response")
                break
            else:
                raise TimeoutError("Server readiness timed out")
            yield site
        finally:
            if process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=8)
                except subprocess.TimeoutExpired:
                    process.kill()


def check_hosts(site, info):
    build = json.loads(site.request("/api/build-info")[0])
    for key in ("frontend", "backend"):
        check(build[key]["commitSha"] == info[key]["commitSha"], "Wrong embedded " + key)
    mode = info.get("webClient", "split")
    check(mode in ("split", "primary", "standalone"), "Unexpected release mode")
    for host in ("dndshare.ru", "www.dndshare.ru", "legacy.dndshare.ru", "new.dndshare.ru"):
        html = site.request("/char/example?tab=weapons", host)[0]
        preview = (mode == "standalone" or host == "new.dndshare.ru" or
                   (mode == "primary" and host != "legacy.dndshare.ru"))
        check((b'id="dnd-root"' in html) == preview and (b'id="app"' in html) != preview, "Wrong SPA on " + host)
        check(site.request("/index.html", host)[0] == html, "Direct entry differs on " + host)
        for path in ("/compose.html", "/legacy.html"):
            site.request(path, host, expected=404)
        worker, headers = site.request("/dnd-worker.js", host)
        check((b"self.bundle=" in worker) == preview, "Wrong worker on " + host)
        check(headers.get("Cache-Control") == "no-cache", "Worker must revalidate on " + host)
        if preview:
            alternate = {"split": "https://dndshare.ru", "primary": "https://legacy.dndshare.ru", "standalone": ""}[mode]
            check(f'data-alternate="{alternate}"'.encode() in html, "Wrong fallback on " + host)
            script = re.search(rb'src="(/static/compose-[0-9a-f]+/start.js)"', html)
            check(script and b"WebAssembly" in site.request(script[1].decode(), host)[0], "Missing Compose bootstrap")
    return site.request("/api/frontend-updates/latest")[0]


def session(headers):
    cookies = SimpleCookie()
    for item in headers.get_all("Set-Cookie", []):
        cookies.load(item)
    check(len(cookies) == 2, "Expected both session cookies")
    return "; ".join(k+"="+v.value for k, v in cookies.items())


def check_private_copy(site, cookie, path):
    site.request(path, expected=401)
    row = json.loads(site.request(path, cookie=cookie)[0])
    check(row["publicVisible"] is False and row["data"]["values"]["notes"] == "archive",
          "Snapshot was not private or changed after rollback")


def exercise_snapshot(site, cookie):
    created = site.request("/api/chars", method="POST", cookie=cookie,
                           body={"templateId": 1, "sourceVersionId": 1,
                                 "data": {"values": {"name": "Original", "notes": "current"}}})[0]
    source = "/api/char/" + json.loads(created)["uuid"]
    original = json.loads(site.request(source, cookie=cookie)[0])
    body = {"baseVersion": original["version"], "clientActionId": "52000000-0000-4000-8000-000000000022",
            "data": {"values": {"name": "Snapshot", "notes": "archive"}}}
    copies = [json.loads(site.request(source+"/snapshot-copy", method="POST", body=body, cookie=cookie)[0])["uuid"]
              for _ in range(2)]
    check(copies[0] == copies[1] and copies[0] != json.loads(created)["uuid"], "Wrong duplicate command handling")
    check(json.loads(site.request(source, cookie=cookie)[0]) == original, "Source sheet changed")
    path = "/api/char/" + copies[0]
    check_private_copy(site, cookie, path)
    return path


def create_catalogue(site, cookie, dsn):
    subprocess.run(["psql", "-X", "-v", "ON_ERROR_STOP=1", dsn, "-c",
                    "INSERT INTO dndshare.suggest_type(id,name,source_id) VALUES(1,'Languages',1);"
                    "INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES(8,'Origins',1,'[]')"],
                   check=True)
    records = []
    for path, body in [
        ("28a69e20-dd06-4358-9073-5fc80d0192d6/suggest/1", {"value": "Language"}),
        ("04a49e20-451f-4aa3-913e-3c165c72feb4/items", {"name": "Origin", "typeId": 8, "data": {}}),
    ]:
        endpoint = "/api/handbook/creations/" + path
        result = json.loads(site.request(endpoint, method="PUT", cookie=cookie, body=body)[0])
        records.append((endpoint, body, result["id"]))
    return records


def verify_catalogue_rollback(previous, binary, sha, dsn, cookie, records):
    for path, body, _ in records:
        previous.request(path, method="PUT", cookie=cookie, body=body, expected=(404, 405))
    with serve(binary, sha, dsn) as restarted:
        for path, body, expected in records:
            replay = json.loads(restarted.request(path, method="PUT", cookie=cookie, body=body)[0])
            check(replay["id"] == expected, "Duplicate catalogue creation after rollback")
        for path in ("/api/suggest/1", "/api/items?typeId=8"):
            rows = json.loads(restarted.request(path, cookie=cookie)[0])["items"]
            check(len(rows) == 1, "Unexpected catalogue rows after rollback")
    print("Verified catalogue retry through a rollback to a server without keyed creates")


def check_release_pair(previous, candidate, frontend_update=False):
    old, new = previous["frontend"], candidate["frontend"]
    if not frontend_update:
        check(old == new, "Expected the same signed frontend")
        return
    check(new["build"] > old["build"] and new["sourceHash"] != old["sourceHash"],
          "Expected a newer, different frontend")
    for field in ("nativeRuntime", "apiContract", "dataContract"):
        check(old[field] == new[field], "Incompatible frontend " + field)
    check(previous["android"] == candidate["android"], "Android version changed")
    check(previous["publicKey"].strip() == candidate["publicKey"].strip(), "Frontend signing key changed")


def browser_rehearsal(first, second, dsn, cookie, output, candidate_mode):
    data = {"var": {"stats": {str(key): 0 for key in range(1, 7)}},
            "values": {"name": "Аделина", "hp": {"current": 21, "max": 29},
                       "notes": "Проверить карту библиотеки"}}
    created = first.request("/api/chars", method="POST", cookie=cookie,
                            body={"templateId": 1, "sourceVersionId": 1, "data": data})[0]
    hero = json.loads(created)["uuid"]
    check(re.fullmatch(r"[a-f0-9-]{36}", hero), "Invalid fixture UUID")
    path = "/api/char/" + hero
    before = json.loads(first.request(path, cookie=cookie)[0])
    subprocess.run(["node", str(Path(__file__).with_name("frozen-browser-handoff.mjs"))],
                   input=json.dumps({"previous": first.port, "candidate": second.port,
                                     "candidateMode": candidate_mode, "hero": hero, "output": str(output),
                                     "session": {key: value.value for key, value in SimpleCookie(cookie).items()}}),
                   text=True, timeout=240, check=True)
    after = json.loads(first.request(path, cookie=cookie)[0])
    check(after["version"] == before["version"] + 2 and
          after["data"]["values"]["notes"] == "offline note from Vue" and
          after["data"]["values"]["person_origin"] == "Северный следопыт",
          "Expected both offline edits after binary rollback")
    count = subprocess.check_output(
        ["psql", "-X", "-At", "-v", "ON_ERROR_STOP=1", dsn, "-c",
         f"""SELECT count(*) FROM dndshare.character_change h JOIN dndshare."char" c ON c.id=h.char_id
         WHERE c.uuid='{hero}' AND h.author_user_id=c.user_id"""],
        text=True,
    ).strip()
    check(count == "2", "Expected two changes authored by the owner")


def check_update_package(site, info, envelope):
    payload = json.loads(base64.b64decode(json.loads(envelope)["payload"], validate=True))
    check(payload["format"] == 1 and payload["applicationId"] == "ru.dndshare.client",
          "Unexpected frontend package")
    check(all(payload.get(field) == value for field, value in info["frontend"].items()),
          "Update metadata disagrees with the archive")
    digest = payload["bundleSha256"]
    check(isinstance(digest, str) and re.fullmatch(r"[a-f0-9]{64}", digest), "Invalid update archive name")
    bundle = digest + ".zip"
    check(info.get("frozenBundle", bundle) == bundle, "Wrong update archive")
    data = site.request("/api/frontend-updates/" + bundle)[0]
    check(len(data) == payload["bundleBytes"] and hashlib.sha256(data).hexdigest() == digest,
          "Update archive changed")


def rehearse(previous, candidate, snapshots=False, catalogue=False, frontend_update=False, browser_output=None):
    env = dict(os.environ)
    env.pop("DNDSHARE_TEST_DSN", None)
    with tempfile.TemporaryDirectory(prefix="dnd-web-") as directory, postgres(env) as database:
        base = Path(directory)
        old = unpack(previous, base / "old")
        new = unpack(candidate, base / "next")
        check(bool(new.get("frozenBundle")), "Expected the signed bundle in candidate metadata")
        check_release_pair(old, new, frontend_update)
        dsn = database["DNDSHARE_TEST_DSN"]
        with serve(base / "old", old["backend"]["commitSha"], dsn) as first:
            envelope = check_hosts(first, old)
            check_update_package(first, old, envelope)
            # Match the minimum catalogue in internal/web/auth_integration_test.go.
            subprocess.run(["psql", "-X", "-v", "ON_ERROR_STOP=1", dsn, "-c",
                            "INSERT INTO dndshare.source(id,name) VALUES(1,'DND5e');"
                            "INSERT INTO dndshare.source_version(id,source_id,version) VALUES(1,1,'2014')"],
                           check=True)
            if snapshots or browser_output is not None:
                subprocess.run(["psql", "-X", "-v", "ON_ERROR_STOP=1", dsn, "-c",
                                "INSERT INTO dndshare.char_template(id,name) OVERRIDING SYSTEM VALUE VALUES (1,'DND5')"],
                               check=True)
            login = "rehearsal"
            password = secrets.token_hex(12)
            _, headers = first.request("/api/user/registration", method="POST",
                                       body={"login": login, "password": password})
            cookie = session(headers)
            first.authenticated(cookie, login)
            with serve(base / "next", new["backend"]["commitSha"], dsn) as second:
                next_envelope = check_hosts(second, new)
                check((next_envelope != envelope) == frontend_update, "Unexpected change to signed update")
                check_update_package(second, new, next_envelope)
                second.authenticated(cookie, login)
                if browser_output is not None:
                    browser_rehearsal(first, second, dsn, cookie, browser_output, new.get("webClient", "split"))
                if snapshots:
                    copied = exercise_snapshot(second, cookie)
                if catalogue:
                    records = create_catalogue(second, cookie, dsn)
                changed = secrets.token_hex(12)
                _, rotated = second.request("/api/account/password", method="PUT", cookie=cookie,
                                            body={"currentPassword": password, "newPassword": changed}, expected=204)
                updated = session(rotated)
                second.authenticated(updated, login)
                _, logout_headers = second.request("/api/user/auth", method="POST",
                                                  body={"login": login, "password": changed})
                logged_out = session(logout_headers)
                second.authenticated(logged_out, login)
                second.request("/api/user/logout", method="POST", cookie=logged_out)
                check(not json.loads(second.request("/api/user/checkAuth", cookie=logged_out)[0])["auth"],
                      "Candidate accepted a session after logout")
                second.authenticated(updated, login)
            check(not json.loads(first.request("/api/user/checkAuth", cookie=cookie)[0])["auth"],
                  "Rollback restored revoked session")
            check(not json.loads(first.request("/api/user/checkAuth", cookie=logged_out)[0])["auth"],
                  "Rollback restored a session ended by logout")
            first.authenticated(updated, login)
            if catalogue:
                verify_catalogue_rollback(first, base / "next", new["backend"]["commitSha"], dsn, updated, records)
            if snapshots:
                check_private_copy(first, updated, copied)
                print("Verified private snapshot after rollback and duplicate delivery")
            auth = first.request("/api/user/auth", method="POST", body={"login": login, "password": changed})[0]
            check(json.loads(auth)["auth"], "Candidate write did not survive rollback")
            check(check_hosts(first, old) == envelope, "Rollback modified update")
            print("Verified both binaries, four hosts, update, logout and write after rollback",
                  old["backend"]["commitSha"], new["backend"]["commitSha"])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("previous", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("--snapshot-copy", action="store_true")
    parser.add_argument("--catalogue-receipts", action="store_true")
    parser.add_argument("--frontend-update", action="store_true")
    parser.add_argument("--browser-output", type=Path,
                        help="also move a real offline Vue edit through both binaries and save browser screenshots")
    args = parser.parse_args()
    rehearse(args.previous.resolve(), args.candidate.resolve(), snapshots=args.snapshot_copy,
             catalogue=args.catalogue_receipts, frontend_update=args.frontend_update,
             browser_output=args.browser_output.resolve() if args.browser_output else None)
