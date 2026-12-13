// Pilot: shrink one L2 character's assets for mobile (strip duplicate clips, keep a few animations, meshopt-compress).
// usage: node opt.mjs <srcRoot l2_v2> <outRoot> <charId> <setId> <weaponId>
import fs from 'node:fs';
import path from 'node:path';
import { NodeIO } from '@gltf-transform/core';
import { ALL_EXTENSIONS, EXTMeshoptCompression } from '@gltf-transform/extensions';
import { prune, dedup, resample, quantize, meshopt } from '@gltf-transform/functions';
import { MeshoptEncoder, MeshoptDecoder } from 'meshoptimizer';

const [src, out, charId, setId, weaponId] = process.argv.slice(2);
const catalog = JSON.parse(fs.readFileSync(path.join(src, 'catalog.json'), 'utf8'));
const ch = catalog.characters.find((c) => c.id === charId);
const set = ch.sets.find((s) => s.id === setId);
const wpn = catalog.weapons.find((w) => w.id === weaponId);

await MeshoptEncoder.ready; await MeshoptDecoder.ready;
const io = new NodeIO().registerExtensions(ALL_EXTENSIONS).registerDependencies({ 'meshopt.encoder': MeshoptEncoder, 'meshopt.decoder': MeshoptDecoder });

// Clips the viewer needs: idle / combat idle / run / first attack per weapon grip, plus a few emotes and casting.
const KEEP = /^(wait|atkwait|run|atk01)_(1hs|2hs|dual|dual_dagger|pole|bow|hand|shield|2hb)_|^(social_victory|social_bow|magicshot|spatk01_1hs)_/i;

const fromUrl = (u) => path.join(src, u.replace(/^\/l2_v2\//, ''));
const toOut = (u) => path.join(out, u.replace(/^\/l2_v2\//, '').replace(/\.gltf$/, '.glb'));
const report = [];

async function convert(url, { anims }) {
  const doc = await io.read(fromUrl(url));
  const root = doc.getRoot();
  const before = root.listAnimations().length;
  for (const a of root.listAnimations()) {
    if (anims === 'none' || (anims === 'keep' && !KEEP.test(a.getName()))) {
      const accs = a.listSamplers().flatMap((s) => [s.getInput(), s.getOutput()]).filter(Boolean);
      a.listSamplers().forEach((s) => s.dispose()); a.listChannels().forEach((c) => c.dispose()); a.dispose();
      for (const acc of accs) if (acc.listParents().every((p) => p === root)) acc.dispose();
    }
  }
  // The viewer drops bone translation tracks except the root (Bip01), so do it here and save the bytes.
  for (const a of root.listAnimations()) for (const ch of a.listChannels()) {
    const n = ch.getTargetNode();
    if (ch.getTargetPath() === 'translation' && n && n.getName().toLowerCase() !== 'bip01') {
      const sm = ch.getSampler(); const accs = sm ? [sm.getInput(), sm.getOutput()].filter(Boolean) : [];
      ch.dispose(); if (sm && sm.listParents().every((x) => x === root || x === a)) sm.dispose();
      accs.forEach((ac) => { if (ac.listParents().every((x) => x === root)) ac.dispose(); });
    }
  }
  // Some exported meshes carry empty material slots (0 vertices): meshopt cannot encode those.
  for (const m of root.listMeshes()) for (const pr of m.listPrimitives()) {
    const pos = pr.getAttribute('POSITION');
    if (!pos || pos.getCount() === 0) { const accs = [...pr.listAttributes(), pr.getIndices()].filter(Boolean); m.removePrimitive(pr); pr.dispose(); accs.forEach((a) => { if (a.listParents().every((x) => x === root)) a.dispose(); }); }
  }
  await doc.transform(dedup(), resample({ tolerance: 1e-4 }));
  if (process.env.MESHOPT !== '0') await doc.transform(meshopt({ encoder: MeshoptEncoder, level: 'medium' }));
  const dst = toOut(url);
  fs.mkdirSync(path.dirname(dst), { recursive: true });
  await io.write(dst, doc);
  const srcBytes = fs.statSync(fromUrl(url)).size + (fs.existsSync(fromUrl(url).replace(/\.gltf$/, '.bin')) ? fs.statSync(fromUrl(url).replace(/\.gltf$/, '.bin')).size : 0);
  report.push([url.split('/').pop(), srcBytes, fs.statSync(dst).size, `${root.listAnimations().length}/${before} clips`]);
}
function copy(url) {
  if (!url) return;
  const dst = path.join(out, url.replace(/^\/l2_v2\//, ''));
  fs.mkdirSync(path.dirname(dst), { recursive: true });
  fs.copyFileSync(fromUrl(url), dst);
  report.push([url.split('/').pop(), fs.statSync(dst).size, fs.statSync(dst).size, 'texture']);
}

await convert(ch.faceMesh, { anims: 'none' });
await convert(ch.hairMesh, { anims: 'none' });
await convert(ch.hairMeshA, { anims: 'none' });
await convert(ch.animMesh, { anims: 'keep' });
for (const p of Object.values(set.parts)) { await convert(p.mesh, { anims: 'none' }); copy(p.tex); }
await convert(wpn.mesh, { anims: 'none' }); copy(wpn.tex);
copy(ch.faceTex); copy(ch.hairTex); copy(ch.hairTexA);

const g = (u) => u.replace(/\.gltf$/, '.glb');
const manifest = { char: { ...ch, sets: undefined, faceMesh: g(ch.faceMesh), hairMesh: g(ch.hairMesh), hairMeshA: g(ch.hairMeshA), animMesh: g(ch.animMesh) },
  set: { ...set, parts: Object.fromEntries(Object.entries(set.parts).map(([k, p]) => [k, { mesh: g(p.mesh), tex: p.tex }])) },
  weapon: { ...wpn, mesh: g(wpn.mesh) } };
fs.writeFileSync(path.join(out, 'pilot.json'), JSON.stringify(manifest, null, 1));

let a = 0, b = 0;
for (const [n, s, d, note] of report) { a += s; b += d; console.log(n.padEnd(42), (s / 1e6).toFixed(2).padStart(7), 'MB →', (d / 1e6).toFixed(2).padStart(6), 'MB ', note); }
console.log('TOTAL'.padEnd(42), (a / 1e6).toFixed(2).padStart(7), 'MB →', (b / 1e6).toFixed(2).padStart(6), 'MB');
