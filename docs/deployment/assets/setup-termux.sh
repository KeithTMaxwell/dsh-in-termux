#!/data/data/com.termux/files/usr/bin/bash
# Install new files only. Review existing deployments before updating.
set -euo pipefail
if [[ -z "${PREFIX:-}" || ! -x "$PREFIX/bin/proot-distro" ]]; then
    echo 'Run this script in Termux, outside Ubuntu.' >&2
    exit 1
fi
launcher=${1:?Usage: bash setup-termux.sh /absolute/path/to/ubuntu-launcher [port]}
port=${2:-3080}
assets=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
test -f "$assets/manager.py"
"$PREFIX/bin/python" - "$launcher" "$port" <<'PY'
from pathlib import Path
import json,os,sys
home=Path.home()
launcher=Path(sys.argv[1]).expanduser()
port=int(sys.argv[2])
if not launcher.is_absolute() or not launcher.is_file():
    raise SystemExit('An existing absolute Ubuntu launcher path is required.')
if not 1024<=port<=65535:raise SystemExit('Port must be from 1024 to 65535.')
targets=[home/'.local/share/dsh-phone/config.json',home/'.local/share/dsh-phone/manager.py',
         home/'.local/bin/dsh-phone',home/'.shortcuts/DeepSeek Harness',home/'.shortcuts/停止 DSH']
for p in targets:
    if p.exists() or p.is_symlink():raise SystemExit(f'Existing file; review before updating: {p}')
os.umask(0o077)
targets[0].parent.mkdir(parents=True,exist_ok=True)
with targets[0].open('x') as f:json.dump({'ubuntu_launcher':str(launcher),'port':port},f,indent=2)
PY
mkdir -p "$HOME/.local/bin" "$HOME/.shortcuts"
cp "$assets/manager.py" "$HOME/.local/share/dsh-phone/manager.py"
cat > "$HOME/.local/bin/dsh-phone" <<'ENTRY'
#!/data/data/com.termux/files/usr/bin/bash
exec /data/data/com.termux/files/usr/bin/python "$HOME/.local/share/dsh-phone/manager.py" "$@"
ENTRY
for name in 'DeepSeek Harness' '停止 DSH'; do
    action=run
    [[ "$name" == '停止 DSH' ]] && action=stop
    cat > "$HOME/.shortcuts/$name" <<EOF
#!/data/data/com.termux/files/usr/bin/bash
export HOME="$HOME"
export PREFIX="$PREFIX"
export PATH="\$PREFIX/bin:/system/bin"
exec "\$HOME/.local/bin/dsh-phone" $action
EOF
    chmod 700 "$HOME/.shortcuts/$name"
done
chmod 700 "$HOME/.local/share/dsh-phone" "$HOME/.shortcuts" "$HOME/.local/bin/dsh-phone"
chmod 600 "$HOME/.local/share/dsh-phone/config.json" "$HOME/.local/share/dsh-phone/manager.py"
echo 'Termux launcher installed. Test dsh-phone run before pinning the shortcuts.'
