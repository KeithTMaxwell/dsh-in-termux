from pathlib import Path
import fcntl,json,os,re,signal,socket,subprocess,sys,time,urllib.parse
HOME=Path.home()
STATE=HOME/'.local/state/dsh-phone'
STATE.mkdir(parents=True,exist_ok=True,mode=0o700)
STATE.chmod(0o700)
os.umask(0o077)
PID=STATE/'process.json'; URL=STATE/'entry-url'; LOG=STATE/'server.log'
PREFIX=Path(os.environ.get('PREFIX', str(HOME.parent/'usr')))
CONFIG_PATH=HOME/'.local/share/dsh-phone/config.json'
CONFIG=json.loads(CONFIG_PATH.read_text())
LAUNCHER=Path(CONFIG['ubuntu_launcher']).expanduser()
PORT=CONFIG.get('port',3080)
if not LAUNCHER.is_absolute() or not LAUNCHER.is_file():
    raise SystemExit('ubuntu_launcher must name an existing absolute Termux launcher path.')
if type(PORT) is not int or not 1024 <= PORT <= 65535:
    raise SystemExit('port must be an integer from 1024 to 65535.')

def record():
    try:
        data=json.loads(PID.read_text())
        os.kill(data['manager_pid'],0)
        command=Path(f"/proc/{data['manager_pid']}/cmdline").read_bytes()
        if str(Path(__file__).resolve()).encode() not in command: return None
        return data
    except (OSError,ValueError,KeyError): return None

def open_browser():
    for _ in range(180):
        if record() and URL.exists():
            url=URL.read_text().strip()
            parsed=urllib.parse.urlsplit(url)
            if parsed.scheme=='http' and parsed.hostname=='127.0.0.1' and parsed.port==PORT and not parsed.username:
                subprocess.run([str(PREFIX/'bin/termux-open-url'),url],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,check=True)
                print('DSH 已打开。使用结束后可点击“停止 DSH”。',flush=True)
                return
        time.sleep(1)
    raise RuntimeError('DSH 启动超时，请查看 Termux 中的提示。')

def run(open_ui=True):
    lock=(STATE/'lock').open('a+')
    try: fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
    except BlockingIOError:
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
        else:raise RuntimeError('DSH 管理器仍在运行但服务不可用，请检查 Termux 日志。')
    URL.write_text('')
    subprocess.run([str(PREFIX/'bin/termux-wake-lock')],check=False)
    child=None
    def stop(signum,frame):
        if child and child.poll() is None:
            os.killpg(child.pid,signal.SIGTERM)
        raise SystemExit(0)
    signal.signal(signal.SIGTERM,stop);signal.signal(signal.SIGINT,stop)
    try:
        print('正在启动 DeepSeek Harness，请稍候……',flush=True)
        with LOG.open('w') as log:
            child=subprocess.Popen([str(LAUNCHER),'--','/bin/bash','-lc',
                'exec "$HOME/.local/bin/node" "$HOME/.local/share/dsh-phone/start.mjs" "$1"',
                'dsh-phone',str(PORT)],stdout=log,stderr=subprocess.STDOUT,start_new_session=True)
            PID.write_text(json.dumps({'manager_pid':os.getpid(),'proot_pid':child.pid}))
            published=False
            for _ in range(240):
                if child.poll() is not None: raise RuntimeError(f'DSH 启动失败（退出码 {child.returncode}），日志：{LOG}')
                data=LOG.read_text(errors='replace')
                clean=re.sub(r'\x1b\[[0-9;]*[A-Za-z]','',data)
                match=re.search(rf'dsh web:\s*(http://127\.0\.0\.1:{PORT}/[^\s\x1b]*)',clean)
                if match:
                    URL.write_text(match.group(1))
                    if open_ui: open_browser()
                    published=True;break
                time.sleep(1)
            if not published: raise RuntimeError(f'DSH 就绪超时，日志：{LOG}')
            code=child.wait()
            if code: raise RuntimeError(f'DSH 已停止（退出码 {code}）。')
    finally:
        if child and child.poll() is None:
            os.killpg(child.pid,signal.SIGTERM)
            try: child.wait(timeout=15)
            except subprocess.TimeoutExpired:
                os.killpg(child.pid,signal.SIGKILL);child.wait()
        PID.write_text('{}');URL.write_text('')
        subprocess.run([str(PREFIX/'bin/termux-wake-unlock')],check=False)

command=sys.argv[1] if len(sys.argv)>1 else 'run'
try:
    if command in ('run','open'):run()
    elif command=='serve':run(open_ui=False)
    elif command=='stop':
        data=record()
        if data:
            os.kill(data['manager_pid'],signal.SIGTERM)
            print('DSH 已停止。')
        else:print('DSH 当前未运行。')
    elif command=='status': print('DSH 正在运行。' if record() else 'DSH 当前未运行。')
    else:raise ValueError('Usage: dsh-phone run|open|serve|stop|status')
except Exception as error:
    print(str(error),file=sys.stderr);raise SystemExit(1)
