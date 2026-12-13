// Splits L2J (.l2j) Interlude geodata regions into gzipped chunks of 32x32 blocks (256x256 cells, 4096 world units)
// for the 3D battle view. A chunk keeps the native block encoding, blocks in file order (x-major):
//   0 flat: int16 height | 1 complex: 64 x int16 cell | 2 multilayer: 64 x (uint8 n, n x int16 cell)
// A cell int16 holds the height in bits 4..15 (value >> 1) and the walkable directions E1 W2 S4 N8 in bits 0..3.
// Regions whose .l2j is broken are taken from an optional .l2d (aCis) folder, converted to the same encoding.
// usage: node geo_pack.mjs <dir with *.l2j> <out dir> [dir with *.l2d]
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';

const [src, out, l2dDir] = process.argv.slice(2);
// aCis .l2d: 0xD0 flat int16 | 0xD1 complex 64 x (uint8 nswe, int16 h) | 0xD2 multilayer 64 x (uint8 n, n x (uint8 nswe, int16 h))
function l2dToL2j(buf) {
  const o = Buffer.alloc(buf.length * 2); let p = 0, q = 0;
  const cell = () => { const nswe = buf[p]; const h = buf.readInt16LE(p + 1); p += 3; o.writeInt16LE((((h << 1) & 0xfff0) | (nswe & 0x0f)) << 16 >> 16, q); q += 2; };
  for (let b = 0; b < 65536; b++) {
    const t = buf[p++];
    if (t === 0xd0) { o[q++] = 0; o.writeInt16LE(buf.readInt16LE(p), q); p += 2; q += 2; }
    else if (t === 0xd1) { o[q++] = 1; for (let c = 0; c < 64; c++) cell(); }
    else if (t === 0xd2) { o[q++] = 2; for (let c = 0; c < 64; c++) { const n = buf[p++]; o[q++] = n; for (let l = 0; l < n; l++) cell(); } }
    else throw new Error(`l2d: bad block type ${t} at ${p - 1}`);
  }
  if (p !== buf.length) throw new Error(`l2d: ${buf.length - p} trailing bytes`);
  return o.subarray(0, q);
}
const regions = [];
let total = 0;
for (const f of fs.readdirSync(src).filter((n) => /^\d+_\d+\.l2j$/.test(n)).sort()) {
  const key = f.slice(0, -4);
  const buf = fs.readFileSync(path.join(src, f));
  try { packRegion(key, buf); } catch (e) {
    const alt = l2dDir && path.join(l2dDir, key + '.l2d');
    if (alt && fs.existsSync(alt)) { try { packRegion(key, l2dToL2j(fs.readFileSync(alt))); console.warn('from l2d', key); continue; } catch (e2) { console.warn('l2d failed', key, e2.message); } }
    console.warn('skip', e.message);
  }
}
function packRegion(key, buf) {
  const f = key + '.l2j';
  const off = new Int32Array(65537);
  let p = 0;
  for (let b = 0; b < 65536; b++) {
    off[b] = p;
    const t = buf[p++];
    if (t === 0) p += 2;
    else if (t === 1) p += 128;
    else if (t === 2) { for (let c = 0; c < 64; c++) { const n = buf[p]; if (n <= 0 || n > 125) throw new Error(`${f}: bad layers at ${p}`); p += 1 + n * 2; } }
    else throw new Error(`${f}: bad block type ${t} at ${p - 1}`);
  }
  off[65536] = p;
  if (p !== buf.length) throw new Error(`${f}: ${buf.length - p} trailing bytes`);
  const dir = path.join(out, key); fs.mkdirSync(dir, { recursive: true });
  for (let cx = 0; cx < 8; cx++) for (let cy = 0; cy < 8; cy++) {
    const parts = [];
    for (let bx = cx * 32; bx < cx * 32 + 32; bx++) { const b0 = bx * 256 + cy * 32; parts.push(buf.subarray(off[b0], off[b0 + 32])); }
    const gz = zlib.gzipSync(Buffer.concat(parts), { level: 9 });
    fs.writeFileSync(path.join(dir, `${cx}_${cy}.gz`), gz); total += gz.length;
  }
  regions.push(key);
}
fs.writeFileSync(path.join(out, 'index.json'), JSON.stringify(regions));
console.log(regions.length, 'regions,', (total / 1048576).toFixed(1), 'MB');
