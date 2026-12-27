import { deflateSync } from 'node:zlib';
import { writeFileSync, mkdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', 'src', 'main', 'resources', 'assets', 'captive', 'textures');

const CRC_TABLE = (() => { const t = new Int32Array(256); for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; t[n] = c; } return t; })();
function crc32(buf) { let c = -1; for (let i = 0; i < buf.length; i++) c = CRC_TABLE[(c ^ buf[i]) & 0xff] ^ (c >>> 8); return (c ^ -1) >>> 0; }
function chunk(type, data) { const len = Buffer.alloc(4); len.writeUInt32BE(data.length); const td = Buffer.concat([Buffer.from(type, 'ascii'), data]); const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(td)); return Buffer.concat([len, td, crc]); }
function writePNG(path, w, h, px) {
  const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4); ihdr[8] = 8; ihdr[9] = 6;
  const raw = Buffer.alloc((w * 4 + 1) * h);
  for (let y = 0; y < h; y++) { raw[y * (w * 4 + 1)] = 0; px.copy(raw, y * (w * 4 + 1) + 1, y * w * 4, (y + 1) * w * 4); }
  const png = Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', ihdr), chunk('IDAT', deflateSync(raw, { level: 9 })), chunk('IEND', Buffer.alloc(0))]);
  mkdirSync(dirname(path), { recursive: true }); writeFileSync(path, png); console.log('wrote', path.replace(ROOT, ''));
}
class Canvas {
  constructor(w, h) { this.w = w; this.h = h; this.px = Buffer.alloc(w * h * 4); }
  set(x, y, c) { if (x < 0 || y < 0 || x >= this.w || y >= this.h) return; const i = (y * this.w + x) * 4; this.px[i] = c[0]; this.px[i + 1] = c[1]; this.px[i + 2] = c[2]; this.px[i + 3] = c[3] ?? 255; }
  rect(x, y, w, h, c) { for (let j = 0; j < h; j++) for (let i = 0; i < w; i++) this.set(x + i, y + j, c); }
  save(rel) { writePNG(join(ROOT, rel), this.w, this.h, this.px); }
}
const rgb = (hex, a = 255) => [parseInt(hex.slice(1, 3), 16), parseInt(hex.slice(3, 5), 16), parseInt(hex.slice(5, 7), 16), a];
const shade = (c, f) => [Math.max(0, Math.min(255, c[0] * f)) | 0, Math.max(0, Math.min(255, c[1] * f)) | 0, Math.max(0, Math.min(255, c[2] * f)) | 0, c[3]];
const T = [0, 0, 0, 0];
function box(cv, u, v, w, h, d, faces) {
  const regions = { top: [u + d, v, w, d], bottom: [u + d + w, v, w, d], right: [u, v + d, d, h], front: [u + d, v + d, w, h], left: [u + d + w, v + d, d, h], back: [u + d + w + d, v + d, w, h] };
  for (const [name, [x, y, rw, rh]] of Object.entries(regions)) {
    const f = faces[name]; if (!f) continue;
    for (let j = 0; j < rh; j++) for (let i = 0; i < rw; i++) cv.set(x + i, y + j, typeof f === 'function' ? f(i, j, rw, rh) : f);
  }
}
const solid = (c) => ({ top: c, bottom: shade(c, .8), right: shade(c, .9), front: c, left: shade(c, .9), back: shade(c, .85) });

const GIRLS = {
  mila:  { skin: rgb('#FFE0BD'), hair: rgb('#F2D16B'), eye: rgb('#6B4FA0'), top: rgb('#F48FB1'), bottom: rgb('#5C6BC0'), shoe: rgb('#FAFAFA'), hood: true },
  sonya: { skin: rgb('#FFE0BD'), hair: rgb('#6D4C41'), eye: rgb('#4E342E'), top: rgb('#FAFAFA'), bottom: rgb('#78909C'), shoe: rgb('#F48FB1'), hood: false },
  nika:  { skin: rgb('#FFDBAC'), hair: rgb('#E8965A'), eye: rgb('#43A047'), top: rgb('#80CBC4'), bottom: rgb('#5C6BC0'), shoe: rgb('#FAFAFA'), hood: false },
  alisa: { skin: rgb('#F5D0B0'), hair: rgb('#3E2723'), eye: rgb('#7E57C2'), top: rgb('#B39DDB'), bottom: rgb('#455A64'), shoe: rgb('#263238'), hood: true, longHair: true },
};

function drawFace(cv, p) {
  const x0 = 8, y0 = 8;
  cv.rect(x0, y0, 8, 8, p.skin);
  cv.rect(x0, y0, 8, 2, p.hair);
  cv.set(x0, y0 + 2, p.hair); cv.set(x0 + 7, y0 + 2, p.hair);
  for (const ex of [1, 5]) { cv.rect(x0 + ex, y0 + 3, 2, 2, p.eye); cv.set(x0 + ex, y0 + 3, [255, 255, 255, 255]); cv.set(x0 + ex + 1, y0 + 4, shade(p.eye, .6)); }
  cv.set(x0 + 1, y0 + 2, shade(p.hair, .8)); cv.set(x0 + 6, y0 + 2, shade(p.hair, .8));
  cv.set(x0, y0 + 5, [255, 150, 160, 150]); cv.set(x0 + 7, y0 + 5, [255, 150, 160, 150]);
  cv.rect(x0 + 3, y0 + 6, 2, 1, [201, 123, 99, 255]);
}
// girl skin 64x128: top 64 = player skin, bottom 64 = hood/hair 3D parts UV
function girlSkin(name, p) {
  const cv = new Canvas(64, 128);
  box(cv, 0, 0, 8, 8, 8, { top: p.hair, bottom: shade(p.skin, .8), right: p.hair, front: (i, j) => j < 2 ? p.hair : p.skin, left: p.hair, back: p.hair });
  drawFace(cv, p);
  box(cv, 32, 0, 8, 8, 8, { top: p.hair, bottom: T, right: (i, j) => j < 6 ? p.hair : T, left: (i, j) => j < 6 ? p.hair : T, front: (i, j) => (j < 2 || (j === 2 && i % 2 === 0)) ? shade(p.hair, 1.08) : T, back: (i, j) => j < (p.longHair ? 8 : 5) ? p.hair : T });
  const outfit = (i, j, w, h) => { let c = p.top; if (j >= h - 3 && i >= 2 && i <= w - 3) c = shade(p.top, 1.12); if (j < 2) c = shade(p.top, .92); if ((i === 2 || i === w - 3) && j >= 2 && j <= 4) c = [250, 250, 250, 255]; return c; };
  box(cv, 16, 16, 8, 12, 4, { top: shade(p.top, .95), bottom: shade(p.top, .8), right: shade(p.top, .9), front: outfit, left: shade(p.top, .9), back: (i, j) => p.longHair && j < 7 ? p.hair : shade(p.top, .85) });
  box(cv, 16, 32, 8, 12, 4, { top: shade(p.top, 1.05), bottom: T, right: (i, j) => j < 10 ? shade(p.top, 1.05) : T, front: (i, j) => j < 11 ? shade(p.top, 1.05) : T, left: (i, j) => j < 10 ? shade(p.top, 1.05) : T, back: (i, j) => p.longHair && j < 8 ? shade(p.hair, 1.05) : (j < 10 ? shade(p.top, 1.02) : T) });
  const arm = (u, v) => box(cv, u, v, 3, 12, 4, { top: shade(p.top, .95), bottom: p.skin, right: shade(p.top, .9), front: (i, j) => j >= 9 ? p.skin : p.top, left: shade(p.top, .9), back: shade(p.top, .85) });
  arm(40, 16); arm(32, 48);
  for (const [u, v] of [[40, 32], [48, 48]]) box(cv, u, v, 3, 12, 4, { top: shade(p.top, 1.06), bottom: T, right: (i, j) => j < 9 ? shade(p.top, 1.06) : T, front: (i, j) => j < 9 ? shade(p.top, 1.06) : T, left: (i, j) => j < 9 ? shade(p.top, 1.06) : T, back: (i, j) => j < 9 ? shade(p.top, 1.03) : T });
  const leg = (u, v) => box(cv, u, v, 4, 12, 4, { top: shade(p.bottom, .95), bottom: shade(p.shoe, .8), right: shade(p.bottom, .9), front: (i, j) => j >= 10 ? p.shoe : p.bottom, left: shade(p.bottom, .9), back: shade(p.bottom, .85) });
  leg(0, 16); leg(16, 48);
  for (const [u, v] of [[0, 32], [0, 48]]) box(cv, u, v, 4, 12, 4, { top: T, bottom: T, right: (i, j) => j >= 10 ? shade(p.shoe, 1.1) : T, front: (i, j) => j >= 10 ? shade(p.shoe, 1.1) : T, left: (i, j) => j >= 10 ? shade(p.shoe, 1.1) : T, back: (i, j) => j >= 10 ? shade(p.shoe, 1.05) : T });
  // hood/hair parts in bottom half (y+64)
  if (p.hood) {
    box(cv, 0, 64, 10, 1, 10, solid(p.top));
    box(cv, 0, 76, 10, 8, 1, solid(shade(p.top, .92)));
    box(cv, 24, 76, 1, 8, 9, solid(shade(p.top, .88)));
    box(cv, 0, 94, 1, 8, 9, solid(shade(p.top, .88)));
  }
  box(cv, 44, 64, 8, 2, 1, solid(p.hair));
  box(cv, 44, 68, 1, 6, 3, solid(shade(p.hair, .95)));
  box(cv, 52, 68, 1, 6, 3, solid(shade(p.hair, .95)));
  box(cv, 44, 78, 1, 2, 1, solid(shade(p.hair, 1.1)));
  cv.save(`entity/girl/${name}.png`);
}
for (const [name, p] of Object.entries(GIRLS)) girlSkin(name, p);

// ---------- equipment textures (64x32 armor layout), precise small details ----------
const tape = rgb('#C7C7CF'), tapeHi = rgb('#E2E2EA'), cloth = rgb('#F5F5F5'), blind = rgb('#37474F'), skin = rgb('#FFE0BD'), rope = rgb('#8B5A2B'), ropeHi = rgb('#A9713A');
// Разметка под СТАНДАРТНОЕ лицо игрока: глаза строки 12-13, рот 14-15.
// Второй слой скина (hat, x40) НЕ красим, чтобы не было двойной толщины.
function headBand(cv, rows, c, hi) {
  for (const y of rows) { cv.rect(8, y, 8, 1, c); cv.rect(0, y, 8, 1, shade(c, .9)); cv.rect(16, y, 8, 1, shade(c, .9)); cv.rect(24, y, 8, 1, shade(c, .85)); }
  if (hi) cv.rect(8, rows[0], 8, 1, hi);
}
// Серебристый скотч (тканевая текстура с горизонтальными нитями и светлыми полосами)
function silver(cv, x, y, w, h) {
  for (let j = 0; j < h; j++) for (let i = 0; i < w; i++) {
    let v = 150 + ((y + j) % 2 ? 6 : -6) + (((x + i) * 7 + (y + j) * 13) % 5 - 2);
    if ((y + j) % 7 === 0) v += 25;
    v = Math.max(120, Math.min(215, v));
    cv.set(x + i, y + j, [v, v + 2, v + 4, 255]);
  }
}
// Кусочек скотча на рту (рваные края), без обмотки вокруг головы
function eqGag() {
  const cv = new Canvas(64, 32);
  silver(cv, 8, 14, 8, 2);
  cv.set(8, 14, T); cv.set(15, 15, T); cv.set(8, 15, shade(rgb('#9AA0A6'), .9)); cv.set(15, 14, shade(rgb('#9AA0A6'), .9));
  cv.rect(9, 14, 6, 1, [210, 214, 220, 255]);
  cv.save('entity/wear/gag.png');
}
// Обмотка скотчем вокруг головы (появляется, когда много мычит)
function eqGag2() {
  const cv = new Canvas(64, 32);
  for (const y of [14, 15]) { silver(cv, 8, y, 8, 1); silver(cv, 0, y, 8, 1); silver(cv, 16, y, 8, 1); silver(cv, 24, y, 8, 1); }
  cv.rect(8, 14, 8, 1, [210, 214, 220, 255]);
  cv.save('entity/wear/gag2.png');
}
// Ладонь на рту с пальцами
function eqHand() {
  const cv = new Canvas(64, 32);
  const hs = rgb('#D9A066');                       // телесный, не белый
  cv.rect(9, 14, 6, 2, hs);                        // ладонь на рту
  for (const x of [9, 11, 13]) cv.rect(x, 12, 1, 2, shade(hs, .97)); // пальцы вверх
  cv.rect(14, 14, 1, 2, shade(hs, .95));           // большой палец
  for (const x of [10, 12]) { cv.rect(x, 12, 1, 4, shade(hs, .78)); } // бороздки между пальцами
  cv.rect(9, 12, 5, 1, shade(hs, 1.08));           // костяшки
  cv.save('entity/wear/hand.png');
}
function eqCloth() { const cv = new Canvas(64, 32); cv.rect(9, 13, 6, 3, cloth); cv.rect(9, 13, 6, 1, shade(cloth, .9)); headBand(cv, [14], rgb('#D7CCC8')); cv.rect(10, 14, 3, 2, shade(cloth, .88)); cv.save('entity/wear/cloth.png'); }
function eqBlind() { const cv = new Canvas(64, 32); headBand(cv, [12, 13], blind); silver(cv, 8, 14, 8, 2); cv.rect(8, 14, 8, 1, [210, 214, 220, 255]); cv.rect(16, 12, 2, 2, shade(blind, .7)); cv.save('entity/wear/blind.png'); }
function eqRopes() {
  const cv = new Canvas(64, 32);
  for (const y of [22, 25, 28]) { cv.rect(20, y, 8, 1, (y % 2) ? rope : ropeHi); cv.rect(16, y, 4, 1, shade(rope, .9)); cv.rect(28, y, 4, 1, shade(rope, .9)); cv.rect(32, y, 8, 1, shade(rope, .85)); }
  for (const y of [22, 25, 28]) { cv.rect(44, y, 4, 1, rope); cv.rect(40, y, 4, 1, shade(rope, .9)); cv.rect(48, y, 4, 1, shade(rope, .9)); cv.rect(52, y, 4, 1, shade(rope, .85)); }
  cv.save('entity/wear/ropes.png');
}
eqGag(); eqGag2(); eqHand(); eqCloth(); eqBlind(); eqRopes();

// ---------- first-person overlays (256x256) ----------
function overlayHand() { const cv = new Canvas(256, 256); const palm = rgb('#FFE0BD'), sh = shade(palm, .88); cv.rect(58, 128, 140, 128, palm); for (let f = 0; f < 4; f++) { const x = 66 + f * 32; cv.rect(x, 66 + (f === 0 || f === 3 ? 14 : 0), 26, 80, palm); cv.rect(x + 24, 70, 2, 76, sh); } cv.rect(58, 128, 140, 3, sh); for (let i = 0; i < 6; i++) cv.rect(60 + i * 22, 150 + (i % 2) * 8, 14, 2, shade(palm, .93)); cv.rect(40, 150, 20, 90, palm); cv.save('misc/hand.png'); }
function overlayBlind() { const cv = new Canvas(256, 256); for (let y = 0; y < 256; y++) for (let x = 0; x < 256; x++) { const n = ((x * 7 + y * 13) % 11) - 5; const edge = Math.min(x, y, 255 - x, 255 - y); cv.set(x, y, [38 + n, 50 + n, 56 + n, edge < 10 ? 150 + edge * 9 : 246]); } for (let y = 40; y < 256; y += 52) cv.rect(0, y, 256, 2, [30, 40, 46, 255]); cv.save('misc/blind.png'); }
function overlayCloth() { const cv = new Canvas(256, 256); for (let y = 0; y < 256; y++) for (let x = 0; x < 256; x++) { const n = ((x * 5 + y * 11) % 9) - 4; const edge = Math.min(x, y, 255 - x, 255 - y); cv.set(x, y, [245 + n, 245 + n, 243 + n, edge < 14 ? 120 + edge * 9 : 242]); } cv.save('misc/cloth.png'); }
function overlayRopes() { const cv = new Canvas(256, 256); for (const x0 of [8, 188]) { cv.rect(x0, 176, 60, 80, skin); for (let y = 188; y < 256; y += 14) { cv.rect(x0 - 2, y, 64, 6, rope); cv.rect(x0 - 2, y, 64, 2, shade(rope, 1.25)); } cv.rect(x0 + 26, 176, 3, 80, shade(skin, .9)); } cv.save('misc/ropes.png'); }
function overlayGag() { const cv = new Canvas(256, 256); cv.rect(66, 238, 124, 18, [199, 199, 207, 150]); cv.rect(66, 238, 124, 3, [225, 225, 232, 170]); cv.save('misc/gag.png'); }
overlayHand(); overlayBlind(); overlayCloth(); overlayRopes(); overlayGag();

// ---------- item icons ----------
function itemTape() { const cv = new Canvas(16, 16); for (let y = 0; y < 16; y++) for (let x = 0; x < 16; x++) { const d = Math.hypot(x - 7.5, y - 7.5); if (d < 7) cv.set(x, y, d < 3 ? rgb('#616161') : (d > 6 ? rgb('#757575') : rgb('#9E9E9E'))); if (d < 7 && d >= 3 && x < 8 && y < 8) cv.set(x, y, rgb('#BDBDBD')); } cv.save('item/tape.png'); }
function itemRope() { const cv = new Canvas(16, 16); for (let y = 0; y < 16; y++) for (let x = 0; x < 16; x++) { const d = Math.hypot(x - 7.5, y - 7.5); if (d < 7 && d > 2.5) cv.set(x, y, (x + y) % 3 ? rope : shade(rope, 1.3)); } cv.rect(11, 10, 3, 5, rope); cv.save('item/rope.png'); }
function itemCloth() { const cv = new Canvas(16, 16); cv.rect(2, 3, 12, 11, cloth); cv.rect(2, 3, 12, 2, shade(cloth, .92)); cv.rect(7, 5, 1, 8, shade(cloth, .88)); cv.rect(2, 12, 12, 2, shade(cloth, .9)); cv.save('item/cloth.png'); }
itemTape(); itemRope(); itemCloth();

// ---------- прозрачные equipment-текстуры (убираем выпуклые коробки брони) ----------
for (const n of ['gag', 'gag2', 'hand', 'cloth', 'blind', 'ropes']) new Canvas(64, 32).save(`entity/equipment/humanoid/${n}.png`);

// ---------- PNG decoder (для реальной текстуры скотча) ----------
import { readFileSync } from 'node:fs';
import { inflateSync } from 'node:zlib';
function decodePNG(path) {
  const b = readFileSync(path);
  let off = 8, w = 0, h = 0, bitDepth = 0, colorType = 0, idat = [];
  while (off < b.length) {
    const len = b.readUInt32BE(off); const type = b.toString('ascii', off + 4, off + 8);
    const data = b.subarray(off + 8, off + 8 + len);
    if (type === 'IHDR') { w = data.readUInt32BE(0); h = data.readUInt32BE(4); bitDepth = data[8]; colorType = data[9]; }
    else if (type === 'IDAT') idat.push(data);
    off += 12 + len;
  }
  const raw = inflateSync(Buffer.concat(idat));
  const channels = colorType === 6 ? 4 : colorType === 2 ? 3 : 1;
  const stride = w * channels;
  const px = Buffer.alloc(w * h * 4);
  let pos = 0;
  const prev = Buffer.alloc(stride);
  for (let y = 0; y < h; y++) {
    const filter = raw[pos++];
    const line = Buffer.from(raw.subarray(pos, pos + stride)); pos += stride;
    for (let x = 0; x < stride; x++) {
      const a = x >= channels ? line[x - channels] : 0, bb = prev[x], c = x >= channels ? prev[x - channels] : 0;
      let v = line[x];
      if (filter === 1) v += a; else if (filter === 2) v += bb; else if (filter === 3) v += (a + bb) >> 1;
      else if (filter === 4) { const p = a + bb - c, pa = Math.abs(p - a), pb = Math.abs(p - bb), pc = Math.abs(p - c); v += (pa <= pb && pa <= pc) ? a : (pb <= pc ? bb : c); }
      line[x] = v & 255;
    }
    line.copy(prev);
    for (let x = 0; x < w; x++) {
      const i = (y * w + x) * 4, s = x * channels;
      px[i] = line[s]; px[i + 1] = line[s + (channels > 1 ? 1 : 0)]; px[i + 2] = line[s + (channels > 2 ? 2 : 0)]; px[i + 3] = channels === 4 ? line[s + 3] : 255;
    }
  }
  return { w, h, px };
}
const TAPE = decodePNG(join(dirname(fileURLToPath(import.meta.url)), 'ducttape.png'));
function tapeAt(u, v) { const x = Math.min(TAPE.w - 1, u), y = Math.min(TAPE.h - 1, v); const i = (y * TAPE.w + x) * 4; return [TAPE.px[i], TAPE.px[i + 1], TAPE.px[i + 2], 255]; }
function tapeFill(cv, x, y, w, h, ox = 100, oy = 100) { for (let j = 0; j < h; j++) for (let i = 0; i < w; i++) cv.set(x + i, y + j, tapeAt(ox + i * 8, oy + j * 8)); }

// ---------- атлас плоских wear-декалей (64x64), UV совпадают с WearModel ----------
function buildWear() {
  const cv = new Canvas(64, 64);
  const skinC = rgb('#FFE0BD'), blindC = rgb('#37474F'), clothC = rgb('#F5F5F5'), strapC = rgb('#D7CCC8'), ropeC = rgb('#8B5A2B');
  // piece (0,0) 6x2 d0
  box(cv, 0, 0, 6, 2, 0, { front: (i, j) => tapeAt(100 + i * 8, 100 + j * 8), back: (i, j) => tapeAt(100 + i * 8, 100 + j * 8) });
  cv.set(0, 0, T); cv.set(5, 1, T); // рваные края
  // wrap (0,4) 8x2 d8
  box(cv, 0, 4, 8, 2, 8, { top: (i, j) => tapeAt(100 + i * 8, 100 + j * 8), bottom: (i, j) => tapeAt(100 + i * 8, 180 + j * 8), right: (i, j) => tapeAt(100 + i * 8, 100 + j * 8), front: (i, j) => tapeAt(100 + i * 8, 100 + j * 8), left: (i, j) => tapeAt(100 + i * 8, 100 + j * 8), back: (i, j) => tapeAt(100 + i * 8, 100 + j * 8) });
  // blind (0,16) 8x2 d8
  box(cv, 0, 16, 8, 2, 8, solid(blindC));
  // hand palm (32,0) 6x2 d0 + fingers
  box(cv, 32, 0, 6, 2, 0, { front: (i, j) => (i === 1 || i === 3) ? shade(skinC, .82) : skinC, back: skinC });
  for (const [u, v] of [[44, 0], [46, 0], [48, 0], [50, 0]]) box(cv, u, v, 1, 2, 0, { front: shade(skinC, .97), back: shade(skinC, .97) });
  // cloth (32,4) 6x3 d0 + knot (44,4)
  box(cv, 32, 4, 6, 3, 0, { front: (i, j) => j === 0 ? shade(clothC, .9) : clothC, back: clothC });
  box(cv, 44, 4, 2, 2, 0, { front: shade(clothC, .88), back: shade(clothC, .88) });
  // strap (0,28) 8x1 d8
  box(cv, 0, 28, 8, 1, 8, solid(strapC));
  // ropes (0,40)/(0,46)/(0,52) 8x1 d4
  for (const v of [40, 46, 52]) box(cv, 0, v, 8, 1, 4, { top: ropeC, bottom: shade(ropeC, .8), right: shade(ropeC, .9), front: (i, j) => i % 2 ? shade(ropeC, 1.2) : ropeC, left: shade(ropeC, .9), back: shade(ropeC, .85) });
  cv.save('entity/wear.png');
}
buildWear();
console.log('done');
