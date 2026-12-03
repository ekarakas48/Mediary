"""Create or verify the two live-demo web logins through the running application."""

import http.cookiejar
import json
import os
import re
import secrets
import shutil
import subprocess
import sys
import time
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import (
    HTTPCookieProcessor, HTTPRedirectHandler, ProxyHandler, Request, build_opener,
)

BASE = "http://127.0.0.1:8081"
ACCOUNTS = {"mediary_live_standard": "Standard", "mediary_live_admin": "Admin"}
APP_UNIT = "mediary-live-demo-app.service"


class RejectRedirects(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def demo_client():
    return build_opener(
        ProxyHandler({}), RejectRedirects(), HTTPCookieProcessor(http.cookiejar.CookieJar()),
    )


def request(client, path, body=None, csrf=None):
    headers = {}
    if csrf:
        headers[csrf[0]] = csrf[1]
    data = None if body is None else json.dumps(body).encode()
    if data is not None:
        headers["Content-Type"] = "application/json"
    try:
        response = client.open(Request(BASE + path, data, headers), timeout=5)
    except HTTPError as error:
        response = error
    with response:
        if 300 <= response.status < 400:
            raise RuntimeError("Unexpected HTTP redirect from the demo application")
        return response.status, response.read().decode()


def socket_rows(*options):
    output = subprocess.check_output(["ss", *options], text=True, timeout=5)
    return [line.split(maxsplit=5) for line in output.splitlines()]


def socket_owners(row):
    return {int(pid) for pid in re.findall(r"\bpid=(\d+),", row[5])} if len(row) == 6 else set()


def loopback_port(address):
    host, _, port = address.rpartition(":")
    if host in ("127.0.0.1", "[::ffff:127.0.0.1]") and port.isdecimal():
        return int(port)
    return None


def verify_listener(root, pid):
    proc = Path("/proc") / str(pid)
    args = (proc / "cmdline").read_bytes().split(b"\0")
    web = root / "web"
    expected = [
        b"-jar", os.fsencode(web / "mediary.jar"),
        b"--spring.config.location=file:./demo-runtime.properties",
        b"--server.address=127.0.0.1", b"--server.port=8081", b"--spring.sql.init.mode=never",
        b"--spring.datasource.url=jdbc:mysql://127.0.0.1:33318/mediary_demo_db?allowPublicKeyRetrieval=true&serverTimezone=UTC",
        b"--spring.datasource.username=mediary_demo_app",
    ]
    java = shutil.which("java")
    if (not java or (proc / "exe").resolve(strict=True) != Path(java).resolve(strict=True)
            or args[1:] != [*expected, b""] or (proc / "cwd").resolve(strict=True) != web):
        raise RuntimeError("Unexpected demo application process or configuration")
    listeners = socket_rows("-Hltnp", "sport = :8081")
    if (len(listeners) != 1 or loopback_port(listeners[0][3]) != 8081
            or socket_owners(listeners[0]) != {pid}):
        raise RuntimeError("Port 8081 is not owned by the expected demo service")


def verify_database_sessions(pid, query):
    # Match the JVM's client ports to connections on the verified private MySQL instance.
    client_ports = {
        loopback_port(row[3]) for row in socket_rows("-Htnp", "dport = :33318")
        if row[0] == "ESTAB" and loopback_port(row[4]) == 33318 and socket_owners(row) == {pid}
    }
    database_ports = {
        int(port) for port in query(
            "SELECT SUBSTRING_INDEX(HOST, ':', -1) FROM information_schema.PROCESSLIST "
            "WHERE DB='mediary_demo_db' AND USER='mediary_demo_app'"
        ).splitlines() if port.isdecimal()
    }
    if not client_ports.intersection(database_ports):
        raise RuntimeError("No verified connection from the demo JVM to mediary_demo_db")


def verify_application(root, query):
    pid = int(subprocess.check_output(
        ["systemctl", "--user", "show", "--property=MainPID", "--value", APP_UNIT],
        text=True, timeout=5,
    ))
    if pid <= 1:
        raise RuntimeError("Demo systemd service has no running main process")
    verify_listener(root, pid)
    verify_database_sessions(pid, query)


def csrf_token(client, path):
    status, page = request(client, path)
    assert status == 200, (path, status)
    return tuple(
        re.search(rf'data-csrf-{part}="([^"]+)"', page)[1]
        for part in ("header", "token")
    )


def main(root):
    # Verify both the selected schema and the private instance before using its administrator.
    mysql = [
        "mysql", f"--defaults-file={root / 'admin.cnf'}", "--protocol=SOCKET",
        f"--socket={root / 'mysql.sock'}", "--database=mediary_demo_db",
        "--batch", "--skip-column-names",
    ]

    def query(statement):
        return subprocess.check_output(mysql + ["-e", statement], text=True, timeout=5).strip()

    identity = query("SELECT CONCAT(@@datadir, '|', @@port, '|', DATABASE())")
    if identity != f"{root / 'data'}/|33318|mediary_demo_db":
        raise RuntimeError("Wrong MySQL instance")

    for _ in range(45):
        try:
            guest = demo_client()
            status, page = request(guest, "/")
            assert status == 200 and page.rstrip().endswith("</html>"), "Incomplete guest catalog"
            status, _ = request(guest, "/api/media?limit=1")
            if status != 200:
                raise RuntimeError("Demo catalog could not open a database connection")
            break
        except (URLError, TimeoutError):
            time.sleep(1)
    else:
        raise RuntimeError("Demo application did not start on port 8081")

    verify_application(root, query)
    path = root / "web-accounts.json"
    if not path.exists():
        with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w") as file:
            json.dump({username: secrets.token_hex(16) for username in ACCOUNTS}, file, indent=2)
            file.write("\n")

    passwords = json.loads(path.read_text())
    for username, role in ACCOUNTS.items():
        client = demo_client()
        email = f"{username}@example.test"
        credentials = {"username": username, "password": passwords[username]}

        def submit(form, body):
            token = csrf_token(client, f"/{form}")
            verify_application(root, query)
            return request(client, f"/api/auth/{form}", body, token)

        status, body = submit("login", credentials)
        if status == 401:
            status, body = submit("register", dict(credentials, email=email))
            assert status == 201, f"Could not register {username} (HTTP {status})"
            status, body = submit("login", credentials)

        assert status == 200, f"Login failed for {username} (HTTP {status})"
        session = json.loads(body)
        stored = query(f"SELECT user_id, role FROM app_user WHERE username='{username}' AND email='{email}'")
        assert stored == f"{session['user_id']}\t{session['role']}", "Web login differs from the demo database"
        if role == "Admin" and session["role"] == "Standard":
            changed = query(f"UPDATE app_user SET role='Admin' WHERE username='{username}' "
                            f"AND email='{email}' AND role='Standard'; SELECT ROW_COUNT();")
            assert changed == "1", "Admin promotion failed"
            status, body = submit("login", credentials)
            assert status == 200, "Admin login failed after promotion"
            session = json.loads(body)
        assert session["role"] == role, f"Unexpected role for {username}"
        health, body = request(client, "/api/health")
        assert health == 200 and json.loads(body)["database"] == "connected", "Database health failed"
        admin_status, _ = request(client, "/admin/media")
        assert admin_status == (200 if role == "Admin" else 403), f"Admin access mismatch for {role}"
        print(f"{role} login and Admin Studio access verified")

    print(f"Private web login credentials: {path}")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
