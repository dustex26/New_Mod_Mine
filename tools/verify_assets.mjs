import { readFileSync, existsSync } from 'node:fs';
import { join } from 'node:path';
const ROOT = join('src', 'main', 'resources', 'assets', 'captive');
const cap = readFileSync(join('src', 'main', 'java', 'com', 'vlad', 'captive', 'Captive.java'), 'utf8');
const entity = readFileSync(join('src', 'main', 'java', 'com', 'vlad', 'captive', 'CaptorEntity.java'), 'utf8');
const refs = [...(cap + entity).matchAll(/knap\("([^"]+)"\)/g)].map(m => m[1]);
const colors = (name) => { const m = cap.match(new RegExp(name + '\\s*=\\s*\\{([^}]*)\\}')); return [...m[1].matchAll(/"([^"]+)"/g)].map(x => x[1]); };
const names = [];
for (const c of colors('TAPE_COLORS')) names.push('knap_tape_' + c);
for (const c of colors('CLOTH_COLORS')) names.push('knap_cloth_' + c);
for (const c of colors('ROPES_COLORS')) names.push('knap_ropes_' + c);
let fail = 0;
for (const r of new Set(refs)) if (!names.includes(r)) { console.log('MISSING REGISTRY', r); fail = 1; }
for (const n of names) {
  for (const p of [join(ROOT, 'textures', 'entity', 'wear', n + '.png'), join(ROOT, 'textures', 'item', n + '.png'), join(ROOT, 'models', 'item', n + '.json'), join(ROOT, 'items', n + '.json')])
    if (!existsSync(p)) { console.log('MISSING FILE', p); fail = 1; }
  for (const lang of ['ru_ru', 'en_us']) { const j = JSON.parse(readFileSync(join(ROOT, 'lang', lang + '.json'), 'utf8')); if (!j['item.captive.' + n]) { console.log('MISSING LANG', lang, n); fail = 1; } }
}
console.log(fail ? 'VERIFY FAIL' : 'VERIFY OK', '| refs:', [...new Set(refs)].join(', '), '| count', names.length);
