"""Regression checks for the live-demo filesystem and provisioning boundaries."""

import importlib.util
import json
import os
import subprocess
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from unittest.mock import Mock, patch


SCRIPTS = Path(__file__).resolve().parent
ROOT = SCRIPTS.parent
SPEC = importlib.util.spec_from_file_location("demo_accounts", SCRIPTS / "provision-demo-accounts.py")
demo = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(demo)


class DemoDirectoryTests(unittest.TestCase):
    def run_setup(self, path):
        env = dict(os.environ, MEDIARY_DEMO_DIRECTORY=str(path))
        result = subprocess.run(
            ["bash", str(SCRIPTS / "setup-live-demo.sh"), "--start-only"],
            env=env, capture_output=True, text=True, timeout=5,
        )
        self.assertNotEqual(result.returncode, 0)
        return result.stderr

    def test_direct_path_and_dot_dot_are_rejected_without_creating_directory(self):
        with tempfile.TemporaryDirectory() as scratch:
            candidate = ROOT / Path(scratch).name
            for path in (candidate, ROOT / "scripts" / ".." / candidate.name):
                with self.subTest(path=path):
                    self.assertIn("outside the Git working tree", self.run_setup(path))
                    self.assertFalse(candidate.exists())

    def test_symlink_targeting_checkout_is_rejected(self):
        with tempfile.TemporaryDirectory() as scratch:
            alias = Path(scratch) / "checkout"
            alias.symlink_to(ROOT, target_is_directory=True)
            self.assertIn("outside the Git working tree", self.run_setup(alias / Path(scratch).name))
            self.assertFalse((ROOT / Path(scratch).name).exists())

    def test_external_directory_cannot_link_credentials_into_checkout(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            (root / "admin.cnf").symlink_to(ROOT / root.name)
            self.assertIn("must not be symlinks: admin.cnf", self.run_setup(root))
            self.assertFalse((ROOT / root.name).exists())


class ProvisioningTests(unittest.TestCase):
    def test_rejects_listener_owned_by_another_pid(self):
        root = Path("/test/demo")
        pid = 1234
        proc = Path("/proc") / str(pid)
        argv = [
            "/usr/bin/java", "-jar", str(root / "web/mediary.jar"),
            "--spring.config.location=file:./demo-runtime.properties",
            "--server.address=127.0.0.1", "--server.port=8081", "--spring.sql.init.mode=never",
            "--spring.datasource.url=jdbc:mysql://127.0.0.1:33318/mediary_demo_db?allowPublicKeyRetrieval=true&serverTimezone=UTC",
            "--spring.datasource.username=mediary_demo_app", "",
        ]
        native_resolve = Path.resolve

        def resolve(path, **kwargs):
            if path == proc / "exe" or path == Path("/usr/bin/java"):
                return Path("/test/jdk/bin/java")
            if path == proc / "cwd":
                return root / "web"
            return native_resolve(path, **kwargs)

        listener = 'LISTEN 0 100 127.0.0.1:8081 *:* users:(("other",pid=9876,fd=3))'
        with (
            patch.object(Path, "resolve", resolve),
            patch.object(Path, "read_bytes", return_value="\0".join(argv).encode()),
            patch.object(demo.shutil, "which", return_value="/usr/bin/java"),
            patch.object(demo, "socket_rows", return_value=[listener.split(maxsplit=5)]),
            self.assertRaisesRegex(RuntimeError, "Port 8081"),
        ):
            demo.verify_listener(root, pid)

    def test_requires_jvm_and_mysql_to_report_the_same_live_connection(self):
        connection = 'ESTAB 0 0 [::ffff:127.0.0.1]:41000 [::ffff:127.0.0.1]:33318 users:(("java",pid=1234,fd=7))'
        with patch.object(demo, "socket_rows", return_value=[connection.split(maxsplit=5)]):
            query = Mock(return_value="41999")
            with self.assertRaisesRegex(RuntimeError, "No verified connection"):
                demo.verify_database_sessions(1234, query)
            query.return_value = "41000"
            demo.verify_database_sessions(1234, query)
            self.assertIn("DB='mediary_demo_db' AND USER='mediary_demo_app'", query.call_args.args[0])

    def test_rechecks_identity_before_credential_post(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            (root / "web-accounts.json").write_text(json.dumps(dict.fromkeys(demo.ACCOUNTS, "test-only")))
            with (
                patch.object(demo.subprocess, "check_output",
                             return_value=f"{root / 'data'}/|33318|mediary_demo_db"),
                patch.object(demo, "request", side_effect=[(200, "</html>"), (200, "[]")]) as http,
                patch.object(demo, "csrf_token", return_value=("X-CSRF-TOKEN", "test-only")),
                patch.object(demo, "verify_application",
                             side_effect=[None, RuntimeError("Identity lost")]),
                self.assertRaisesRegex(RuntimeError, "Identity lost"),
            ):
                demo.main(root)
            self.assertEqual([call.args[1:] for call in http.call_args_list], [
                ("/",), ("/api/media?limit=1",),
            ])

    def test_refuses_http_redirect_without_following_it(self):
        seen = []

        class RedirectHandler(BaseHTTPRequestHandler):
            def do_POST(self):
                seen.append(self.path)
                self.send_response(302)
                self.send_header("Location", "/unexpected")
                self.end_headers()

            def do_GET(self):
                seen.append(self.path)
                self.send_response(200)
                self.end_headers()

            def log_message(self, format, *args):
                pass

        with HTTPServer(("127.0.0.1", 0), RedirectHandler) as server:
            worker = threading.Thread(target=server.serve_forever, daemon=True)
            worker.start()
            try:
                with (
                    patch.object(demo, "BASE", f"http://127.0.0.1:{server.server_port}"),
                    self.assertRaisesRegex(RuntimeError, "Unexpected HTTP redirect"),
                ):
                    demo.request(demo.demo_client(), "/api/auth/login", {"username": "test-only"})
            finally:
                server.shutdown()
                worker.join()
        self.assertEqual(seen, ["/api/auth/login"])


if __name__ == "__main__":
    unittest.main()
