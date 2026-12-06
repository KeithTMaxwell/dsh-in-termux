from pathlib import Path
import argparse,json
parser=argparse.ArgumentParser(description='Inspect/apply the DSH rc.1 browser handoff workaround.')
parser.add_argument('--apply',action='store_true',help='write the checked patch; default is inspection only')
parser.add_argument('--module',type=Path,default=Path.home()/'.local/share/dsh-install/node_modules/@deepseek-ai/dsh-client-connection/lib/index.js')
args=parser.parse_args()
p=args.module
version=json.loads((p.parent.parent/'package.json').read_text())['version']
if version!='0.2.2-rc.1':raise SystemExit('Only 0.2.2-rc.1 is supported; review newer versions separately.')
s=p.read_text()
old='''\t\t\t\tres.writeHead(303, {
\t\t\t\t\t"cache-control": "no-store",
\t\t\t\t\t"location": "./",
\t\t\t\t\t"referrer-policy": "no-referrer",
\t\t\t\t\t"set-cookie": sessionCookie(cookieName(authority), value, expiresAt, Math.floor(this.maxAgeMilliseconds / 1e3), secure)
\t\t\t\t});
\t\t\t\tres.end();'''
new='''\t\t\t\t// Phone-local compatibility: commit Strict cookie before an in-page navigation.
\t\t\t\tres.writeHead(200, {
\t\t\t\t\t"cache-control": "no-store",
\t\t\t\t\t"content-type": "text/html; charset=utf-8",
\t\t\t\t\t"referrer-policy": "no-referrer",
\t\t\t\t\t"set-cookie": sessionCookie(cookieName(authority), value, expiresAt, Math.floor(this.maxAgeMilliseconds / 1e3), secure)
\t\t\t\t});
\t\t\t\tres.end('<!doctype html><meta charset="utf-8"><meta name="referrer" content="no-referrer"><meta http-equiv="refresh" content="0;url=./"><title>DSH</title><style>body{font-family:SimSun,"Songti SC",serif}</style><a href="./">正在打开 DSH…</a>');'''
if 'Phone-local compatibility' in s:print('Browser handoff patch already applied.')
else:
 if s.count(old)!=1:raise SystemExit('Unexpected installed authentication code; refuse patch')
 if args.apply:
  p.write_text(s.replace(old,new));print('Browser handoff patch applied; SameSite=Strict preserved.')
 else:print('Expected rc.1 code found. Apply only if the external-browser handoff fails: add --apply.')
