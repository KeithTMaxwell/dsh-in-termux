import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import {spawn} from 'node:child_process';

const home = os.homedir();
const port = Number(process.argv[2] ?? '3080');
if (!Number.isInteger(port) || port < 1024 || port > 65535) {
  throw new Error('Port must be an integer from 1024 to 65535.');
}

// Older deployments may already have a dedicated DeepSeek credential file.
const dedicated = path.join(home, '.config/dsh/deepseek.json');
if (fs.existsSync(dedicated)) {
  const config = JSON.parse(fs.readFileSync(dedicated, 'utf8'));
  const baseUrl = config.baseUrl ?? 'https://api.deepseek.com/anthropic';
  if (baseUrl !== 'https://api.deepseek.com/anthropic') {
    throw new Error('This workflow requires the official DeepSeek endpoint.');
  }
  if (typeof config.apiKey === 'string' && config.apiKey.trim()) {
    process.env.DEEPSEEK_API_KEY = config.apiKey.trim();
    process.env.DEEPSEEK_BASE_URL = baseUrl;
  }
}

for (const key of Object.keys(process.env)) {
  if (/^(https?|all)_proxy$/i.test(key)) delete process.env[key];
}
process.env.DSH_HOME = path.join(home, '.dsh');
process.env.LANG = 'C.UTF-8';
const cache = path.join(home, '.cache/dsh-node-compile');
fs.mkdirSync(cache, {recursive: true, mode: 0o700});
process.env.NODE_COMPILE_CACHE = cache;
const workspace = path.join(home, 'Documents', 'DSH');
fs.mkdirSync(workspace, {recursive: true});
process.chdir(workspace);
console.log('DSH workspace:', process.cwd());

// Run the real CLI entry point: importing bin.js does not invoke its main guard.
const bin = path.join(home, '.local/share/dsh-install/node_modules/@deepseek-ai/dsh/lib/bin.js');
const child = spawn(process.execPath, [
  bin, 'web', '--no-open', '--host', '127.0.0.1', '--port', String(port),
], {stdio: 'inherit', env: process.env});
for (const signal of ['SIGTERM', 'SIGINT']) {
  process.on(signal, () => child.kill(signal));
}
await new Promise((resolve, reject) => {
  child.once('error', reject);
  child.once('exit', code => {
    process.exitCode = code ?? 1;
    resolve();
  });
});
