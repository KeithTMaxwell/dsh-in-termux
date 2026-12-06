import importlib.util
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('bridge', Path(__file__).parents[1] / 'termux/app-bridge.py')
bridge = importlib.util.module_from_spec(spec)
spec.loader.exec_module(bridge)


class EntryValidation(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.home = Path(self.temp.name)
        self.state = self.home / '.local/state/dsh-phone'
        self.state.mkdir(parents=True)
        config = self.home / '.local/share/dsh-phone/config.json'
        config.parent.mkdir(parents=True)
        config.write_text(json.dumps({'port': 3080}))
        (self.state / 'process.json').write_text(json.dumps({'manager_pid': 12345}))
        self.set_url('http://127.0.0.1:3080/?token=TEST_ONLY')
        self.process = patch.object(Path, 'read_bytes', return_value=str(config.parent / 'manager.py').encode()).start()
        patch.object(bridge.os, 'kill').start()
        self.http = patch.object(bridge.http.client, 'HTTPConnection').start()
        self.http.return_value.getresponse.return_value.status = 401
        self.addCleanup(patch.stopall)

    def set_url(self, value):
        (self.state / 'entry-url').write_text(value)

    def test_live_unauthenticated_backend_returns_current_entry(self):
        result = bridge.read_entry(self.home)
        self.assertEqual(result['port'], 3080)
        self.assertEqual(result['url'], 'http://127.0.0.1:3080/?token=TEST_ONLY')
        self.http.return_value.close.assert_called_once()

    def test_rejects_other_hosts_ports_and_credential_bearing_authorities(self):
        for url in ['http://example.com:3080/?token=x', 'http://127.0.0.1:9999/?token=x',
                    'http://user@127.0.0.1:3080/?token=x', 'https://127.0.0.1:3080/?token=x',
                    'http://127.0.0.1:3080/', 'http://127.0.0.1:3080/other?token=x']:
            with self.subTest(url=url):
                self.set_url(url)
                with self.assertRaises(ValueError): bridge.read_entry(self.home)

    def test_reused_pid_does_not_return_a_stale_token(self):
        self.process.return_value = b'unrelated process'
        with self.assertRaises(ValueError): bridge.read_entry(self.home)

    def test_server_error_is_not_ready(self):
        self.http.return_value.getresponse.return_value.status = 500
        with self.assertRaises(ValueError): bridge.read_entry(self.home)


class InstallerPreservation(unittest.TestCase):
    def test_repeat_install_preserves_properties_and_does_not_back_up_again(self):
        root = Path(__file__).parents[1]
        with tempfile.TemporaryDirectory() as directory:
            home = Path(directory)
            target = home / '.local/share/dsh-phone'
            target.mkdir(parents=True)
            manager = (root / 'docs/deployment/assets/manager.py').read_bytes()
            (target / 'manager.py').write_bytes(manager)
            properties = home / '.termux/termux.properties'
            properties.parent.mkdir()
            original = '# Existing settings\nextra-keys = []\n'
            properties.write_text(original)
            environment = dict(os.environ, HOME=str(home), PREFIX='/data/data/com.termux/files/usr')
            command = [sys.executable, str(root / 'termux/install-bridge.py')]
            subprocess.run(command, env=environment, check=True, capture_output=True)
            installed = properties.read_bytes()
            backups = set(properties.parent.glob('*.before-dsh-app-*'))
            self.assertEqual(len(backups), 1)
            self.assertEqual(next(iter(backups)).read_text(), original)
            subprocess.run(command, env=environment, check=True, capture_output=True)
            self.assertEqual(properties.read_bytes(), installed)
            self.assertEqual(set(properties.parent.glob('*.before-dsh-app-*')), backups)
            self.assertEqual((target / 'manager.py').read_bytes(), manager)


if __name__ == '__main__':
    unittest.main()
