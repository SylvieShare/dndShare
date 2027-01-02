"""Exercise the actual shell controller with isolated services, nginx and HTTP probes."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

DEPLOY = Path(__file__).resolve().parent
BASH = shutil.which('bash') if os.name != 'nt' else r'C:\Program Files\Git\bin\bash.exe'
OLD, NEW = 'a' * 40, 'b' * 40
LOADER = 'static/compose-' + 'c' * 24 + '/start.js'


def posix_path(path):
    value = str(path).replace('\\', '/')
    return '/' + value[0].lower() + value[2:] if os.name == 'nt' else value


class BlueGreenTest(unittest.TestCase):
    def test_operator_launcher_is_executable_by_the_service(self):
        with tempfile.TemporaryDirectory(prefix='dndshare-launcher-') as tmp:
            directory = Path(tmp)
            (directory / 'dndshare-deployment/tools').mkdir(parents=True)
            (directory / 'dndshare-run.sh').write_text('new launcher', encoding='utf8')
            script = """
source "$CONTROLLER"
function install() {
    printf '%s\\n' "$@" > arguments
    cp dndshare-run.sh "${!#}"
}
install_launcher
"""
            env = dict(os.environ, DNDSHARE_DEPLOY_HOME=posix_path(directory),
                       CONTROLLER=posix_path(DEPLOY / 'activate-release.sh'),
                       DNDSHARE_DEPLOY_LIBRARY_ONLY='1')
            subprocess.run([BASH, '--noprofile', '--norc', '-c', script], cwd=directory, env=env, check=True)
            tool = directory / 'dndshare-deployment/tools/dndshare-run-systemd.sh'
            self.assertEqual(tool.read_text(encoding='utf8'), 'new launcher')
            args = (directory / 'arguments').read_text(encoding='utf8').splitlines()
            self.assertEqual(args[:2], ['-m', '750'])
            if hasattr(os, 'geteuid') and os.geteuid() == 0:
                self.assertEqual(args[2:6], ['-o', 'sylvieshare', '-g', 'sylvieshare'])
            else:
                self.assertEqual(args[2], 'dndshare-run.sh')

    def rollout(self, failure=None, rollback=False, mode='split', use_tls=True):
        with tempfile.TemporaryDirectory(prefix='dndshare-blue-green-') as temporary:
            home = Path(temporary)
            root, state, system, binary = [home / name for name in ('dndshare-deployment', 'mock', 'etc', 'bin')]
            for folder in (state, binary, root / 'slots', root / 'releases' / OLD, root / 'releases' / NEW,
                           system / 'nginx' / 'conf.d', system / 'nginx' / 'sites-available'):
                folder.mkdir(parents=True, exist_ok=True)
            (root / 'releases' / OLD / 'commit').write_text(OLD, encoding='utf8')
            (root / 'releases' / OLD / 'dndshare').write_text('test-binary', encoding='utf8')
            (root / 'releases' / OLD / 'nginx-dndshare-http.conf').write_text('old site', encoding='utf8')
            (root / 'releases' / NEW / 'commit').write_text(NEW, encoding='utf8')
            (root / 'releases' / NEW / 'nginx-dndshare-http.conf').write_text('new site', encoding='utf8')
            for commit, client in ((OLD, 'split'), (NEW, mode)):
                release = root / 'releases' / commit
                (release / 'nginx-dndshare.conf').write_text(f'{commit} TLS site', encoding='utf8')
                self.write_site(release, client)
            if use_tls:
                for host in ('dndshare.ru', 'new.dndshare.ru', 'legacy.dndshare.ru'):
                    certificate = system / 'letsencrypt/live' / host / 'fullchain.pem'
                    certificate.parent.mkdir(parents=True)
                    certificate.write_text('configured', encoding='utf8')
            (root / 'active').write_text('blue', encoding='utf8')
            (root / 'previous').write_text('green', encoding='utf8')
            (state / 'up-8080').write_text(OLD, encoding='utf8')
            (state / 'proxy').write_text('8080', encoding='utf8')
            (state / 'operations').touch()
            (system / 'nginx' / 'conf.d' / 'dndshare-upstream.conf').write_text('upstream dndshare_backend { server 127.0.0.1:8080; }', encoding='utf8')
            (system / 'nginx' / 'sites-available' / 'dndshare').write_text('old site', encoding='utf8')
            if failure == 'wrong-mode':
                (root / 'releases' / NEW / 'web-client').write_text('vue\n', encoding='utf8')
            elif failure:
                (state / failure).touch()
            controller = home / 'activate.sh'
            controller.write_bytes((DEPLOY / 'activate-release.sh').read_text(encoding='utf8').encode('utf8'))
            mock = home / 'mock.sh'
            mock.write_bytes((DEPLOY / 'tests' / 'mock-blue-green.sh').read_text(encoding='utf8').encode('utf8'))
            for command in ('sudo', 'systemctl', 'nginx', 'curl'):
                wrapper = binary / command
                wrapper.write_bytes(b'#!/usr/bin/env bash\nexec bash "$MOCK_COMMAND" "$0" "$@"\n')
                wrapper.chmod(0o755)
            script = '''
export PATH="$MOCK_BIN:$PATH"
source "$CONTROLLER"
ln -s "$root/releases/$OLD_COMMIT" "$root/slots/blue"
(cd "$root/releases/$OLD_COMMIT"; sha256sum dndshare > binary.sha256)
trap cleanup EXIT
trap restore ERR HUP INT TERM
stage="$DNDSHARE_DEPLOY_HOME/dndshare-deploy.test"
mkdir "$stage"
switch_release "$NEW_COMMIT" "$root/releases/$NEW_COMMIT"
if [[ "$ROLLBACK" == 1 ]]; then
  finished=false
  switched=false
  target_slot=''
  rollback_release
fi
'''
            environment = dict(os.environ, DNDSHARE_DEPLOY_HOME=posix_path(home), DNDSHARE_SYSTEM_ROOT=posix_path(system),
                               DNDSHARE_DEPLOY_LIBRARY_ONLY='1', DNDSHARE_READY_ATTEMPTS='1', DNDSHARE_PROXY_ATTEMPTS='1',
                               CONTROLLER=posix_path(controller), MOCK_BIN=posix_path(binary), MOCK_COMMAND=posix_path(mock), NEW_COMMIT=NEW,
                               OLD_COMMIT=OLD, ROLLBACK='1' if rollback else '0')
            if os.name == 'nt':
                environment['MSYS'] = 'winsymlinks:sys'
            result = subprocess.run([BASH, '--noprofile', '--norc', '-c', script], env=environment, capture_output=True, text=True, timeout=30)
            active = (root / 'active').read_text(encoding='utf8').strip()
            operations = (state / 'operations').read_text(encoding='utf8').splitlines()
            up = [port for port in (8080, 8081) if (state / f'up-{port}').exists()]
            proxy = (state / 'proxy').read_text(encoding='utf8').strip()
            return result, active, operations, up, proxy

    def write_site(self, release, client):
        (release / 'web-client').write_text(client + '\n', encoding='utf8')
        site = {}
        if client != 'vue':
            site.update({'compose.html': f'<script src="/{LOADER}"></script>\n'.encode(),
                         'dnd-worker.js': b'self.bundle="compose"', LOADER: b'load wasm'})
        if client != 'standalone':
            site['legacy.html' if client == 'primary' else 'index.html'] = b'vue entry'
        # Git Bash and Linux can emit different sha256sum filename markers.
        lines = []
        for i, (name, body) in enumerate(site.items()):
            output = release / name
            output.parent.mkdir(parents=True, exist_ok=True)
            output.write_bytes(body)
            marker = '*' if i % 2 else ' '
            lines.append(f'{hashlib.sha256(body).hexdigest()} {marker}./{name}\n')
        (release / 'frontend.sha256').write_bytes(''.join(lines).encode())

    def test_switch_waits_for_readiness_and_recovers_jobs_after_old_process_stops(self):
        result, active, operations, up, proxy = self.rollout()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual((active, up, proxy), ('green', [8081], '8081'))
        self.assertLess(operations.index('reload nginx'), operations.index('stop dndshare@blue'))
        self.assertLess(operations.index('stop dndshare@blue'), operations.index('activate 8081'))
        for host in ('dndshare.ru', 'www.dndshare.ru', 'new.dndshare.ru', 'legacy.dndshare.ru'):
            self.assertLess(operations.index(f'8081 direct {host}/handbook'), operations.index('reload nginx'))
            self.assertLess(operations.index(f'8081 proxy {host}/handbook'), operations.index('stop dndshare@blue'))

    def test_primary_and_standalone_switch_and_rollback(self):
        for mode in ('primary', 'standalone'):
            with self.subTest(mode=mode):
                result, active, operations, up, proxy = self.rollout(rollback=True, mode=mode)
                self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
                self.assertEqual((active, up, proxy), ('blue', [8080], '8080'))
                self.assertIn(f'8081 proxy dndshare.ru/{LOADER}', operations)
                self.assertEqual(f'8081 proxy legacy.dndshare.ru/{LOADER}' in operations, mode == 'standalone')
                self.assertNotIn(f'8080 proxy dndshare.ru/{LOADER}', operations)

    def test_vue_only_release_uses_vue_on_new_host(self):
        result, active, operations, _, _ = self.rollout(mode='vue')
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(active, 'green')
        self.assertIn('8081 proxy new.dndshare.ru/handbook', operations)
        self.assertNotIn('8081 proxy new.dndshare.ru/dnd-worker.js', operations)

    def test_http_bootstrap_checks_both_main_hosts(self):
        result, active, operations, _, _ = self.rollout(use_tls=False)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(active, 'green')
        self.assertIn('8081 proxy www.dndshare.ru/handbook', operations)
        self.assertNotIn('8081 proxy new.dndshare.ru/handbook', operations)

    def test_bad_client_is_rejected_before_switching_nginx(self):
        result, active, operations, up, proxy = self.rollout('wrong-entry')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Release checksum differs: new.dndshare.ru/handbook', result.stderr)
        self.assertNotIn('reload nginx', operations)
        self.assertEqual((active, up, proxy), ('blue', [8080], '8080'))

    def test_inventory_must_match_requested_mode_before_starting_candidate(self):
        result, active, operations, up, proxy = self.rollout('wrong-mode')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Invalid release site inventory for the requested mode', result.stderr)
        self.assertEqual(operations, [])
        self.assertEqual((active, up, proxy), ('blue', [8080], '8080'))

    def test_nginx_wrong_worker_or_redirect_restores_old_routing(self):
        for failure, diagnostic in (('wrong-worker', 'Release checksum differs'), ('redirect-loader', 'HTTP site check failed')):
            with self.subTest(failure=failure):
                result, active, operations, up, proxy = self.rollout(failure)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(diagnostic + ': new.dndshare.ru/', result.stderr)
                self.assertEqual(operations.count('reload nginx'), 2)
                self.assertNotIn('stop dndshare@blue', operations)
                self.assertNotIn('activate 8081', operations)
                self.assertEqual((active, up, proxy), ('blue', [8080], '8080'))

    def test_failed_candidate_or_nginx_keeps_the_previous_release(self):
        for failure in ('fail-health', 'fail-config', 'fail-reload', 'fail-proxy', 'fail-activate'):
            with self.subTest(failure=failure):
                result, active, _, up, proxy = self.rollout(failure)
                self.assertNotEqual(result.returncode, 0, result.stdout + result.stderr)
                self.assertEqual((active, up, proxy), ('blue', [8080], '8080'), result.stdout + result.stderr)

    def test_explicit_rollback_starts_and_checks_previous_slot_before_switching(self):
        result, active, operations, up, proxy = self.rollout(rollback=True)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual((active, up, proxy), ('blue', [8080], '8080'))
        self.assertLess(operations.index('start dndshare@blue'), len(operations)-1)


if __name__ == '__main__':
    unittest.main()
