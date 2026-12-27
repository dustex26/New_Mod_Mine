import { execSync } from 'node:child_process';
const c = execSync('git credential fill', { input: 'protocol=https\nhost=github.com\n\n' }).toString();
const cred = Object.fromEntries(c.split('\n').filter(Boolean).map(l => { const i = l.indexOf('='); return [l.slice(0, i), l.slice(i + 1)]; }));
const url = process.argv[2];
const r = await fetch(url, { headers: { Authorization: 'Bearer ' + cred.password, 'User-Agent': 'qwen', Accept: 'application/vnd.github+json' } });
const t = await r.text();
console.log('STATUS', r.status);
console.log(t);
