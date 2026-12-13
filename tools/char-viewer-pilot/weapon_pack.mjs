// Adds weapons missing from the l2_v2 library (exported from the client with UE Viewer) to l2m/items.json.
// usage: node weapon_pack.mjs <umodel wout> <umodel wtex> <server items xml dir> <l2m>
import fs from 'node:fs';
import path from 'node:path';
import { NodeIO } from '@gltf-transform/core';
import { ALL_EXTENSIONS } from '@gltf-transform/extensions';
import { dedup, meshopt } from '@gltf-transform/functions';
import { MeshoptEncoder } from 'meshoptimizer';
import sharp from 'sharp';

const [wout, wtex, xmlDir, l2m] = process.argv.slice(2);
await MeshoptEncoder.ready;
const io = new NodeIO().registerExtensions(ALL_EXTENSIONS).registerDependencies({ 'meshopt.encoder': MeshoptEncoder });
// server weapons by icon stem: name, type, bodypart, grade
const srv = new Map();
for (const f of fs.readdirSync(xmlDir).filter((x) => x.endsWith('.xml'))) {
  const s = fs.readFileSync(path.join(xmlDir, f), 'utf8');
  for (const m of s.matchAll(/<item id="(\d+)"[^>]*type="Weapon"[^>]*name="([^"]+)"[^>]*>([\s\S]*?)<\/item>/g)) {
    const v = (k) => (m[3].match(new RegExp(`name="${k}" val="([^"]+)"`)) || [])[1];
    const ic = (v('icon') || '').replace(/^icon\./, '').toLowerCase(); if (!ic) continue;
    const stem = ic.replace(/_i\d+$/, '').replace(/^time_/, '');
    if (!srv.has(stem) || /Shadow Item/.test(srv.get(stem).n)) srv.set(stem, { n: m[2], ic, type: v('weapon_type'), body: v('bodypart'), g: (v('crystal_type') || 'NONE') });
  }
}
const items = JSON.parse(fs.readFileSync(path.join(l2m, 'items.json'), 'utf8'));
const have = new Set(items.weapons.map((w) => w.id.toLowerCase()));
const dir = path.join(wout, 'Ct1LineageWeapons', 'SkeletalMesh');
const texDir = path.join(wtex, 'LineageWeaponsTex');
fs.mkdirSync(path.join(l2m, 'models/LineageWeapons/SkeletalMesh'), { recursive: true });
fs.mkdirSync(path.join(l2m, 'tex/LineageWeaponsTex/Texture'), { recursive: true });
let added = 0;
for (const f of fs.readdirSync(dir).filter((x) => x.endsWith('.gltf'))) {
  const id = f.replace('.gltf', ''); if (have.has(id.toLowerCase())) continue;
  const base = id.replace(/_m00_wp$/, '').toLowerCase();
  const info = srv.get('weapon_' + base); if (!info) { console.log('no server item', id); continue; }
  const mat = fs.readdirSync(path.join(texDir, 'Shader')).find((x) => x.toLowerCase() === base + '_t00_wp.mat');
  const diff = mat && (fs.readFileSync(path.join(texDir, 'Shader', mat), 'utf8').match(/^Diffuse=(\S+)/m) || [])[1];
  const png = diff && fs.readdirSync(path.join(texDir, 'Texture')).find((x) => x.toLowerCase() === diff.toLowerCase() + '.png');
  const doc = await io.read(path.join(dir, f));
  await doc.transform(dedup(), meshopt({ encoder: MeshoptEncoder, level: 'medium' }));
  const m = `models/LineageWeapons/SkeletalMesh/${id}.glb`; await io.write(path.join(l2m, m), doc);
  let t = null;
  if (png) { t = `tex/LineageWeaponsTex/Texture/${base}_t00_wp.webp`; await sharp(path.join(texDir, 'Texture', png)).resize({ width: 512, height: 512, fit: 'inside', withoutEnlargement: true }).webp({ quality: 85 }).toFile(path.join(l2m, t)); }
  const ty = (info.type || '').toUpperCase(); const two = info.body === 'lrhand';
  const grip = ty === 'BOW' ? 'bow' : ty === 'POLE' ? 'pole' : ty === 'FIST' ? 'fist' : ty === 'DUAL' ? 'dual' : two ? '2hs' : '1hs';
  items.weapons.push({ id, m, t, grip, bone: grip === 'bow' ? 'Weapon_L_Bone' : 'Weapon_R_Bone', g: info.g === 'NONE' ? 'NG' : info.g, n: info.n.replace(/ - .*$/, ''), ic: info.ic });
  added++; console.log('+', id, grip, info.n, t ? 'tex' : 'NO TEX');
}
fs.writeFileSync(path.join(l2m, 'items.json'), JSON.stringify(items));
console.log('added', added);
