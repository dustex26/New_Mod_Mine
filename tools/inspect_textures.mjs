import { readFileSync } from 'node:fs';
import { inflateSync } from 'node:zlib';
import { join } from 'node:path';

const KNAP = 'C:\\Downloads\\mod 1.12.2\\assets\\knapm\\textures';
const WEAR = join('src', 'main', 'resources', 'assets', 'captive', 'textures', 'entity', 'wear');

function decodePNG(path) {
  const b = readFileSync(path);
  let off = 8, w = 0, h = 0, colorType = 0, idat = [];
  while (off < b.length) {
    const len = b.readUInt32BE(off); const type = b.toString('ascii', off + 4, off + 8);
    const data = b.subarray(off + 8, off + 8 + len);
    if (type === 'IHDR') { w = data.readUInt32BE(0); h = data.readUInt32BE(4); colorType = data[9]; }
    else if (type === 'IDAT') idat.push(data);
    off += 12 + len;
  }
  const raw = inflateSync(Buffer.concat(idat));
  const ch = colorType === 6 ? 4 : colorType === 2 ? 3 : 1;
  const stride = w * ch;
  const px = Buffer.alloc(w * h * 4);
  let pos = 0; const prev = Buffer.alloc(stride);
  for (let y = 0; y < h; y++) {
    const f = raw[pos++];
    const line = Buffer.from(raw.subarray(pos, pos + stride)); pos += stride;
    for (let x = 0; x < stride; x++) {
      const a = x >= ch ? line[x - ch] : 0, bb = prev[x], c = x >= ch ? prev[x - ch] : 0;
      let v = line[x];
      if (f === 1) v += a; else if (f === 2) v += bb; else if (f === 3) v += (a + bb) >> 1;
      else if (f === 4) { const p = a + bb - c, pa = Math.abs(p - a), pb = Math.abs(p - bb), pc = Math.abs(p - c); v += (pa <= pb && pa <= pc) ? a : (pb <= pc ? bb : c); }
      line[x] = v & 255;
    }
    line.copy(prev);
    for (let x = 0; x < w; x++) { const i = (y * w + x) * 4, s = x * ch; px[i] = line[s]; px[i + 1] = line[s + (ch > 1 ? 1 : 0)]; px[i + 2] = line[s + (ch > 2 ? 2 : 0)]; px[i + 3] = ch === 4 ? line[s + 3] : 255; }
  }
  return { w, h, px };
}
function map64x32(src) {
  const fx = src.w / 64, fy = src.h / 32;
  const rows = [];
  for (let y = 0; y < 32; y++) {
    let line = '';
    for (let x = 0; x < 64; x++) {
      let best = 0, r = 0, g = 0, b = 0;
      for (let j = Math.floor(y * fy); j < Math.floor((y + 1) * fy); j++) for (let i = Math.floor(x * fx); i < Math.floor((x + 1) * fx); i++) {
        const s = (j * src.w + i) * 4;
        if (src.px[s + 3] > best) { best = src.px[s + 3]; r = src.px[s]; g = src.px[s + 1]; b = src.px[s + 2]; }
      }
      line += best > 100 ? '#' : '.';
    }
    rows.push(String(y).padStart(2) + ' ' + line);
  }
  return rows.join('\n');
}
const files = [
  ['DONOR tape_silver', join(KNAP, 'models', 'kidnapstuff', 'tape', 'tape_silver.png')],
  ['PORTED knap_tape_silver', join(WEAR, 'knap_tape_silver.png')],
  ['DONOR ropes_white', join(KNAP, 'models', 'kidnapstuff', 'ropes', 'ropes_white.png')],
  ['PORTED knap_ropes_white', join(WEAR, 'knap_ropes_white.png')],
  ['DONOR cloth_silver', join(KNAP, 'models', 'kidnapstuff', 'cloth', 'cloth_gag_silver.png')],
  ['DONOR cloth_gray', join(KNAP, 'models', 'kidnapstuff', 'cloth', 'cloth_gag_gray.png')],
];
for (const [label, path] of files) {
  const src = decodePNG(path);
  console.log('==== ' + label + ' (' + src.w + 'x' + src.h + ') ====');
  console.log(map64x32(src));
}
