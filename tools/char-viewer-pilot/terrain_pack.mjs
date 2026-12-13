// Packs L2 client terrain splat masks (exported by UE Viewer) into one RGB webp per region:
// R = grass layers (G*), G = soil layers (S*), B = rock/cliff/stone layers (R*, C*, ST*). Plus the tiling layer textures.
// usage: node terrain_pack.mjs <terr export dir> <out l2m/terrain>
import fs from 'node:fs';
import path from 'node:path';
import sharp from 'sharp';

const [src, out] = process.argv.slice(2);
const N = 512;
fs.mkdirSync(path.join(out, 'r'), { recursive: true });
const regions = [];
for (const d of fs.readdirSync(src).filter((x) => /^T_\d+_\d+$/.test(x))) {
  const key = d.slice(2); const dir = path.join(src, d, 'Texture');
  const ch = [new Uint8Array(N * N), new Uint8Array(N * N), new Uint8Array(N * N)];
  let used = 0;
  for (const f of fs.readdirSync(dir)) {
    const n = f.replace(/\.png$/i, '').slice(key.length + 1).toUpperCase();
    const c = /^(G|NG)/.test(n) ? 0 : /^(S(?!T|N|EE|W)|NS|PS)/.test(n) ? 1 : /^(R|NR|C|ST|BASE_C)/.test(n) ? 2 : -1;
    if (c < 0) continue;
    const buf = await sharp(path.join(dir, f)).greyscale().resize(N, N).raw().toBuffer();
    for (let i = 0; i < N * N; i++) if (buf[i] > ch[c][i]) ch[c][i] = buf[i];
    used++;
  }
  if (!used) continue;
  const rgb = Buffer.alloc(N * N * 3);
  for (let i = 0; i < N * N; i++) { rgb[i * 3] = ch[0][i]; rgb[i * 3 + 1] = ch[1][i]; rgb[i * 3 + 2] = ch[2][i]; }
  await sharp(rgb, { raw: { width: N, height: N, channels: 3 } }).webp({ quality: 80 }).toFile(path.join(out, 'r', key + '.webp'));
  regions.push(key);
}
const T = path.join(src, 'T_texture', 'Texture');
for (const [name, file] of [['base', 'Base'], ['grass', 'G'], ['grass2', 'G_06'], ['soil', 'S'], ['rock', 'S_01']]) {
  await sharp(path.join(T, file + '.png')).resize(512, 512).webp({ quality: 82 }).toFile(path.join(out, name + '.webp'));
}
fs.writeFileSync(path.join(out, 'regions.json'), JSON.stringify(regions));
console.log(regions.length, 'regions');
