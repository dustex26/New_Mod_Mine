import { readFileSync, writeFileSync, mkdirSync, readdirSync } from 'node:fs';
import { inflateSync, deflateSync } from 'node:zlib';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', 'src', 'main', 'resources', 'assets', 'captive');
const KNAP = 'C:\\Downloads\\mod 1.12.2\\assets\\knapm\\textures';

const CRC_TABLE = (() => { const t = new Int32Array(256); for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; t[n] = c; } return t; })();
function crc32(buf) { let c = -1; for (let i = 0; i < buf.length; i++) c = CRC_TABLE[(c ^ buf[i]) & 0xff] ^ (c >>> 8); return (c ^ -1) >>> 0; }
function chunk(type, data) { const len = Buffer.alloc(4); len.writeUInt32BE(data.length); const td = Buffer.concat([Buffer.from(type, 'ascii'), data]); const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(td)); return Buffer.concat([len, td, crc]); }
function writePNG(path, w, h, px) {
  const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4); ihdr[8] = 8; ihdr[9] = 6;
  const raw = Buffer.alloc((w * 4 + 1) * h);
  for (let y = 0; y < h; y++) { raw[y * (w * 4 + 1)] = 0; px.copy(raw, y * (w * 4 + 1) + 1, y * w * 4, (y + 1) * w * 4); }
  mkdirSync(dirname(path), { recursive: true });
  writeFileSync(path, Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', ihdr), chunk('IDAT', deflateSync(raw, { level: 9 })), chunk('IEND', Buffer.alloc(0))]));
}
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
// downscale preserving thin lines: pick the most-opaque source pixel per target cell
function downscale(src, tw, th) {
  const out = Buffer.alloc(tw * th * 4);
  const fx = src.w / tw, fy = src.h / th;
  for (let y = 0; y < th; y++) for (let x = 0; x < tw; x++) {
    let best = -1, br = 0, bg = 0, bb = 0;
    for (let j = Math.floor(y * fy); j < Math.floor((y + 1) * fy); j++) for (let i = Math.floor(x * fx); i < Math.floor((x + 1) * fx); i++) {
      const s = (j * src.w + i) * 4;
      if (src.px[s + 3] > best) { best = src.px[s + 3]; br = src.px[s]; bg = src.px[s + 1]; bb = src.px[s + 2]; }
    }
    const o = (y * tw + x) * 4;
    if (best > 100) { out[o] = br; out[o + 1] = bg; out[o + 2] = bb; out[o + 3] = 255; }
  }
  return out;
}

const TAPE = ['black', 'blue', 'brown', 'caution', 'clear', 'clear_stuff', 'cyan', 'green', 'light_blue', 'lime', 'magenta', 'orange', 'pink', 'purple', 'red', 'silver', 'white', 'yellow'];
const CLOTH = ['black', 'blue', 'brown', 'cyan', 'gray', 'green', 'light_blue', 'lime', 'magenta', 'orange', 'pink', 'purple', 'red', 'silver', 'yellow'];
const ROPES = ['black', 'blue', 'cyan', 'gray', 'green', 'light_blue', 'lime', 'magenta', 'orange', 'pink', 'purple', 'red', 'silver', 'white', 'yellow'];

const names = [];
function port(type, colors, modelDir, modelPrefix, itemDir, itemPrefix) {
  for (const c of colors) {
    const name = `knap_${type}_${c}`;
    const model = decodePNG(join(KNAP, 'models', 'kidnapstuff', modelDir, `${modelPrefix}${c}.png`));
    writePNG(join(ROOT, 'textures', 'entity', 'wear', `${name}.png`), 64, 32, downscale(model, 64, 32));
    const item = decodePNG(join(KNAP, 'items', itemDir, `${itemPrefix}${c}.png`));
    writePNG(join(ROOT, 'textures', 'item', `${name}.png`), item.w, item.h, item.px);
    mkdirSync(join(ROOT, 'models', 'item'), { recursive: true });
    writeFileSync(join(ROOT, 'models', 'item', `${name}.json`), JSON.stringify({ parent: 'minecraft:item/generated', textures: { layer0: `captive:item/${name}` } }));
    mkdirSync(join(ROOT, 'items'), { recursive: true });
    writeFileSync(join(ROOT, 'items', `${name}.json`), JSON.stringify({ model: { type: 'minecraft:model', model: `captive:item/${name}` } }));
    names.push(name);
  }
}
port('tape', TAPE, 'tape', 'tape_', join('tape', 'gag'), 'tape_gag_');
port('cloth', CLOTH, 'cloth', 'cloth_gag_', 'cloth', 'cloth_gag_');
port('ropes', ROPES, 'ropes', 'ropes_', 'ropes', 'ropes_');
// Белый тряпичный кляп (у донора нет белого): осветляем silver до белой тряпки
function lighten(src) {
  for (let i = 0; i < src.px.length; i += 4) if (src.px[i + 3] > 0) {
    const lum = (0.3 * src.px[i] + 0.59 * src.px[i + 1] + 0.11 * src.px[i + 2]) / 255;
    const v = Math.round(205 + lum * 50); // белая тряпка с сохранением теней
    src.px[i] = v; src.px[i + 1] = v; src.px[i + 2] = Math.max(0, v - 4);
  }
  return src;
}
{
  const name = 'knap_cloth_white';
  const model = lighten(decodePNG(join(KNAP, 'models', 'kidnapstuff', 'cloth', 'cloth_gag_silver.png')));
  writePNG(join(ROOT, 'textures', 'entity', 'wear', `${name}.png`), 64, 32, downscale(model, 64, 32));
  const item = lighten(decodePNG(join(KNAP, 'items', 'cloth', 'cloth_gag_silver.png')));
  writePNG(join(ROOT, 'textures', 'item', `${name}.png`), item.w, item.h, item.px);
  mkdirSync(join(ROOT, 'models', 'item'), { recursive: true });
  writeFileSync(join(ROOT, 'models', 'item', `${name}.json`), JSON.stringify({ parent: 'minecraft:item/generated', textures: { layer0: `captive:item/${name}` } }));
  mkdirSync(join(ROOT, 'items'), { recursive: true });
  writeFileSync(join(ROOT, 'items', `${name}.json`), JSON.stringify({ model: { type: 'minecraft:model', model: `captive:item/${name}` } }));
  names.push(name);
}
console.log(names.join(' '));
console.log('count', names.length);
