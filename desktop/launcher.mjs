// Starts the bundled FreeLLMAPI server on Windows and Linux.
//
// Keeps its data (database and .env with the ENCRYPTION_KEY) outside the
// program folder, so a new version can be unpacked over or next to the old
// one without losing anything:
//   Windows: %LOCALAPPDATA%\FreeLLMAPI
//   Linux:   $XDG_DATA_HOME/freellmapi (default ~/.local/share/freellmapi)
// FREELLMAPI_DATA_DIR overrides it. PORT and HOST work as in FreeLLMAPI
// (defaults 3001 and 127.0.0.1); they can also go in the .env file.
import { randomBytes } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { homedir } from 'node:os';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));

function defaultDataDir() {
  if (process.platform === 'win32') {
    const base = process.env.LOCALAPPDATA || path.join(homedir(), 'AppData', 'Local');
    return path.join(base, 'FreeLLMAPI');
  }
  const base = process.env.XDG_DATA_HOME || path.join(homedir(), '.local', 'share');
  return path.join(base, 'freellmapi');
}

const dataDir = path.resolve(process.env.FREELLMAPI_DATA_DIR || defaultDataDir());
mkdirSync(dataDir, { recursive: true });

// One ENCRYPTION_KEY per installation: the API keys stored in the database are
// encrypted with it, so it is written once and never replaced.
const envPath = path.join(dataDir, '.env');
if (!existsSync(envPath)) {
  writeFileSync(
    envPath,
    '# FreeLLMAPI settings. Keep ENCRYPTION_KEY: without it the saved API keys cannot be read.\n' +
      `ENCRYPTION_KEY=${randomBytes(32).toString('hex')}\n` +
      '# PORT=3001\n' +
      '# HOST=0.0.0.0 opens the API to your local network: only on trusted networks.\n' +
      '# HOST=127.0.0.1\n',
    { mode: 0o600 },
  );
}

const info = {};
try {
  for (const line of readFileSync(path.join(here, 'BUNDLE_INFO'), 'utf8').split('\n')) {
    const i = line.indexOf('=');
    if (i > 0) info[line.slice(0, i)] = line.slice(i + 1).trim();
  }
} catch {}

const env = process.env;
// Without HOST upstream listens on every interface; keep it on this machine
// unless the environment or the .env file asks for something else.
if (!env.HOST && !/^\s*HOST\s*=/m.test(readFileSync(envPath, 'utf8'))) env.HOST = '127.0.0.1';
env.NODE_ENV = 'production';
env.FREEAPI_ENV_PATH = envPath;
env.FREEAPI_DB_PATH ||= path.join(dataDir, 'freeapi.db');
env.FREELLMAPI_INSTALL_METHOD ||= 'desktop';
if (info.commit) env.FREELLMAPI_COMMIT_SHA ||= info.commit;
if (info.version) env.FREEAPI_VERSION ||= info.version;

console.log(`FreeLLMAPI ${info.version ?? ''} - datos en ${dataDir}`);
console.log('Cierra esta ventana o pulsa Ctrl+C para detener el servidor.');

await import(pathToFileURL(path.join(here, 'server', 'dist', 'index.js')).href);
