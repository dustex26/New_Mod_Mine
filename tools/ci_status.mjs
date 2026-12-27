import { execSync } from 'node:child_process';
const c = execSync('git credential fill', { input: 'protocol=https\nhost=github.com\n\n' }).toString();
const cred = Object.fromEntries(c.split('\n').filter(Boolean).map(l => { const i = l.indexOf('='); return [l.slice(0, i), l.slice(i + 1)]; }));
const H = { Authorization: 'Bearer ' + cred.password, 'User-Agent': 'qwen', Accept: 'application/vnd.github+json' };
const runId = process.argv[2];
const r = await fetch('https://api.github.com/repos/dustex26/New_Mod_Mine/actions/runs/' + runId, { headers: H });
const j = await r.json();
console.log('RUN', j.id, j.status, j.conclusion);
if (j.status === 'completed') {
  const a = await (await fetch(j.artifacts_url, { headers: H })).json();
  for (const x of a.artifacts) console.log('ARTIFACT', x.id, x.name, x.size_in_bytes, x.archive_download_url);
}
