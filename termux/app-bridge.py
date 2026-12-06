"""Return the live DSH entry URL only to the RUN_COMMAND PendingIntent caller.

This command never starts, restarts, or stops DSH. It must run inside Termux.
Do not log its stdout or save it to shared storage: the URL is a credential.
"""
from pathlib import Path
import http.client
import json
import os
import sys
import time
import urllib.parse


def read_entry(home):
    config = json.loads((home / '.local/share/dsh-phone/config.json').read_text())
    port = config.get('port', 3080)
    if type(port) is not int or not 1024 <= port <= 65535:
        raise ValueError('Invalid DSH port')
    state = home / '.local/state/dsh-phone'
    proc = json.loads((state / 'process.json').read_text())
    pid = proc['manager_pid']
    if type(pid) is not int or pid <= 1:
        raise ValueError('Invalid manager PID')
    os.kill(pid, 0)
    cmdline = Path(f'/proc/{pid}/cmdline').read_bytes()
    manager = str(home / '.local/share/dsh-phone/manager.py').encode()
    if manager not in cmdline:
        raise ValueError('DSH manager is not running')
    url = (state / 'entry-url').read_text().strip()
    parsed = urllib.parse.urlsplit(url)
    if (parsed.scheme != 'http' or parsed.hostname != '127.0.0.1'
            or parsed.port != port or parsed.username or parsed.password
            or parsed.path != '/' or not parsed.query):
        raise ValueError('DSH entry URL is not ready')
    # HTTP 401 is expected without the signed browser cookie. A live HTTP
    # response, not a listening socket alone, is required before handing off.
    connection = http.client.HTTPConnection('127.0.0.1', port, timeout=3)
    try:
        connection.request('GET', '/')
        response = connection.getresponse()
        if response.status not in (200, 401, 403):
            raise ValueError('Unexpected DSH response')
    finally:
        connection.close()
    return {'url': url, 'port': port}


def main():
    deadline = time.monotonic() + 210
    while time.monotonic() < deadline:
        try:
            result = read_entry(Path.home())
        except (OSError, ValueError, KeyError, http.client.HTTPException):
            time.sleep(1)
            continue
        print(json.dumps(result), flush=True)
        return 0
    print('DSH 未就绪，请在 Termux 中检查 dsh-phone status 和启动日志。', file=sys.stderr)
    return 1


if __name__ == '__main__':
    raise SystemExit(main())
