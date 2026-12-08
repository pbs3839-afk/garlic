#!/usr/bin/env node
import { spawn } from 'node:child_process';
import { openSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const [webDir, host, port, logfile, pidfile] = process.argv.slice(2);
if (!webDir || !host || !port || !logfile || !pidfile) {
  console.error('usage: detach-vite.mjs <webDir> <host> <port> <logfile> <pidfile>');
  process.exit(2);
}

const vite = join(webDir, 'node_modules', '.bin', 'vite');
const out = openSync(logfile, 'a');
const child = spawn(vite, ['--mode', 'mock', '--host', host, '--port', port, '--strictPort'], {
  cwd: webDir,
  detached: true,
  stdio: ['ignore', out, out],
  env: process.env,
});
writeFileSync(pidfile, String(child.pid) + '\n');
child.unref();
process.stdout.write(`detached pid=${child.pid}\n`);
