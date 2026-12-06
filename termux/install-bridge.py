"""Run inside Termux. Preserve existing configuration and back up patched files."""
from pathlib import Path
import datetime
import os
import re

home = Path.home()
if not os.environ.get('PREFIX', '').startswith('/data/data/com.termux/'):
    raise SystemExit('Run this installer inside Termux, outside Ubuntu.')
os.umask(0o077)
target = home / '.local/share/dsh-phone'
manager = target / 'manager.py'
source = manager.read_text()
changes = [
    ('def run():', 'def run(open_ui=True):'),
    ('        open_browser();return', '        if open_ui: open_browser()\n        return'),
    ('                    open_browser();published=True;break',
     '                    if open_ui: open_browser()\n                    published=True;break'),
    ("    if command in ('run','open'):run()", "    if command in ('run','open'):run()\n    elif command=='serve':run(open_ui=False)"),
    ('Usage: dsh-phone run|open|stop|status', 'Usage: dsh-phone run|open|serve|stop|status'),
]
already_patched = "elif command=='serve':run(open_ui=False)" in source
if not already_patched:
    updated = source
    for before, after in changes:
        if updated.count(before) != 1:
            raise SystemExit('Unrecognised manager.py; inspect its differences before updating.')
        updated = updated.replace(before, after, 1)
    compile(updated, str(manager), 'exec')
else:
    updated = source
    if 'def run(open_ui=True):' not in source or 'if open_ui: open_browser()' not in source:
        raise SystemExit('Incomplete serve mode; inspect manager.py before updating.')
old_lock = '''    except BlockingIOError:
        if open_ui: open_browser()
        return'''
new_lock = '''    except BlockingIOError:
        if open_ui:
            open_browser();return
        # A stopping manager may still own the lock after closing its port.
        # Wait for its cleanup, rather than losing a cold-start request.
        for _ in range(40):
            try:
                with socket.create_connection(('127.0.0.1',PORT),timeout=0.5):return
            except OSError:pass
            time.sleep(0.5)
            try:
                fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
                break
            except BlockingIOError:pass
        else:raise RuntimeError('DSH 管理器仍在运行但服务不可用，请检查 Termux 日志。')'''
if old_lock in updated:
    updated = updated.replace(old_lock, new_lock, 1)
    updated = updated.replace('signal,subprocess,sys,time,urllib.parse', 'signal,socket,subprocess,sys,time,urllib.parse', 1)
elif new_lock not in updated:
    raise SystemExit('Unrecognised manager lock handling; inspect before updating.')
compile(updated, str(manager), 'exec')
bridge = target / 'app-bridge.py'
payload = (Path(__file__).parent / 'app-bridge.py').read_bytes()
if bridge.exists() and bridge.read_bytes() != payload:
    raise SystemExit('Existing app-bridge.py differs; review it before updating.')
properties = home / '.termux/termux.properties'
original = properties.read_text() if properties.exists() else ''
setting = re.compile(r'^[ \t]*allow-external-apps[ \t]*=.*$', re.MULTILINE)
matches = setting.findall(original)
if len(matches) > 1:
    raise SystemExit('Multiple allow-external-apps settings; review Termux configuration first.')
desired = setting.sub('allow-external-apps = true', original) if matches else original.rstrip() + '\n\nallow-external-apps = true\n'
stamp = datetime.datetime.now().strftime('%Y%m%d-%H%M%S-%f')

def replace_with_backup(path, content):
    if path.exists():
        backup = path.with_name(path.name + '.before-dsh-app-' + stamp)
        with backup.open('xb') as out: out.write(path.read_bytes())
        backup.chmod(0o600)
    temporary = path.with_name(path.name + '.staged-' + stamp)
    with temporary.open('x') as out: out.write(content)
    temporary.chmod(0o600)
    temporary.replace(path)

if updated != source: replace_with_backup(manager, updated)
if not bridge.exists():
    with bridge.open('xb') as out: out.write(payload)
    bridge.chmod(0o600)
if desired != original:
    properties.parent.mkdir(exist_ok=True)
    replace_with_backup(properties, desired)
print('DSH app bridge installed. Existing manager processes were not restarted.')
print('Grant com.termux.permission.RUN_COMMAND only to the dedicated DSH app.')
