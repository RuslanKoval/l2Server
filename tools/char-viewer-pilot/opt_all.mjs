// Builds the mobile asset pack for the Mini App character viewer from the extracted l2_v2 library.
// usage: node opt_all.mjs <srcRoot l2_v2> <outRoot l2m>
// Output: <out>/chars/<Model>.json (one small catalog per body model), <out>/items.json (weapons + shields),
// meshopt-compressed .glb models with only the animations the viewer uses, textures as webp.
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';
import { NodeIO } from '@gltf-transform/core';
import { ALL_EXTENSIONS } from '@gltf-transform/extensions';
import { dedup, resample, meshopt } from '@gltf-transform/functions';
import { MeshoptEncoder, MeshoptDecoder } from 'meshoptimizer';
import sharp from 'sharp';

const [src, out] = process.argv.slice(2);
const catalog = JSON.parse(fs.readFileSync(path.join(src, 'catalog.json'), 'utf8'));
await MeshoptEncoder.ready; await MeshoptDecoder.ready;
const io = new NodeIO().registerExtensions(ALL_EXTENSIONS).registerDependencies({ 'meshopt.encoder': MeshoptEncoder, 'meshopt.decoder': MeshoptDecoder });

const KEEP = /^spatk0[1-6]_(1hs|2hs|dual|dual_dagger|pole|bow|hand)_|^(wait|atkwait|run|atk01)_(1hs|2hs|dual|dual_dagger|pole|bow|bowgun|hand|shield|2hb)_|^(social_victory|social_bow|social_dance|magicshot|spatk01_1hs|death|deathwait|castmid|castshort)_/i;
const rel = (u) => u.replace(/^\/l2_v2\//, '');
const fromUrl = (u) => path.join(src, rel(u));
const glbRel = (u) => rel(u).replace(/\.gltf$/i, '.glb');
const texRel = (u) => rel(u).replace(/\.png$/i, '.webp');

const stats = { meshes: 0, tex: 0, failed: [] };
const done = new Map();

async function convertMesh(url, keepAnims) {
  if (!url) return null;
  const key = url + (keepAnims ? '#a' : '');
  if (done.has(key)) return done.get(key);
  const p = (async () => {
    const dst = path.join(out, glbRel(url));
    if (fs.existsSync(dst)) return glbRel(url);
    try {
      const doc = await io.read(fromUrl(url));
      const root = doc.getRoot();
      for (const a of root.listAnimations()) {
        if (!keepAnims || !KEEP.test(a.getName())) {
          const accs = a.listSamplers().flatMap((s) => [s.getInput(), s.getOutput()]).filter(Boolean);
          a.listSamplers().forEach((s) => s.dispose()); a.listChannels().forEach((c) => c.dispose()); a.dispose();
          for (const acc of accs) if (acc.listParents().every((x) => x === root)) acc.dispose();
        }
      }
      for (const a of root.listAnimations()) for (const ch of a.listChannels()) {
        const n = ch.getTargetNode();
        if (ch.getTargetPath() === 'translation' && n && n.getName().toLowerCase() !== 'bip01') {
          const sm = ch.getSampler(); const accs = sm ? [sm.getInput(), sm.getOutput()].filter(Boolean) : [];
          ch.dispose(); if (sm && sm.listParents().every((x) => x === root || x === a)) sm.dispose();
          accs.forEach((ac) => { if (ac.listParents().every((x) => x === root)) ac.dispose(); });
        }
      }
      for (const m of root.listMeshes()) for (const pr of m.listPrimitives()) {
        const pos = pr.getAttribute('POSITION');
        if (!pos || pos.getCount() === 0) { const accs = [...pr.listAttributes(), pr.getIndices()].filter(Boolean); m.removePrimitive(pr); pr.dispose(); accs.forEach((a) => { if (a.listParents().every((x) => x === root)) a.dispose(); }); }
      }
      await doc.transform(dedup(), resample({ tolerance: 1e-4 }), meshopt({ encoder: MeshoptEncoder, level: 'medium' }));
      fs.mkdirSync(path.dirname(dst), { recursive: true });
      await io.write(dst, doc);
      stats.meshes++;
      return glbRel(url);
    } catch (e) {
      stats.failed.push(url + ': ' + e.message);
      return null;
    }
  })();
  done.set(key, p);
  return p;
}

async function convertTex(url) {
  if (!url || url === '__HIDE__') return url || null;
  if (done.has(url)) return done.get(url);
  const p = (async () => {
    const r = texRel(url); const dst = path.join(out, r);
    if (fs.existsSync(dst)) return r;
    if (!fs.existsSync(fromUrl(url))) { stats.failed.push('missing tex ' + url); return null; }
    fs.mkdirSync(path.dirname(dst), { recursive: true });
    if (/\.png$/i.test(url)) await sharp(fromUrl(url)).webp({ quality: 90, alphaQuality: 100 }).toFile(dst);
    else fs.copyFileSync(fromUrl(url), dst);
    stats.tex++;
    return r;
  })();
  done.set(url, p);
  return p;
}

// Small worker pool so thousands of files do not all open at once.
async function pool(items, n, fn) {
  const res = new Array(items.length); let i = 0;
  await Promise.all(Array.from({ length: n }, async () => { while (i < items.length) { const k = i++; res[k] = await fn(items[k], k); } }));
  return res;
}
const N = Math.max(4, os.cpus().length);
fs.mkdirSync(path.join(out, 'chars'), { recursive: true });
const iconBase = (u) => (u || '').split('/').pop().replace(/\.(webp|png)$/i, '').toLowerCase();

for (const ch of catalog.characters) {
  if (/kamael/i.test(ch.id)) continue; // no Kamael in Interlude
  const t0 = Date.now();
  const [face, hair, hairA, anim, faceTex, hairTex, hairTexA] = await Promise.all([
    convertMesh(ch.faceMesh, false), convertMesh(ch.hairMesh, false), convertMesh(ch.hairMeshA, false), convertMesh(ch.animMesh, true),
    convertTex(ch.faceTex), convertTex(ch.hairTex), convertTex(ch.hairTexA),
  ]);
  const sets = {};
  await pool(ch.sets, N, async (s) => {
    const parts = {};
    for (const [k, pt] of Object.entries(s.parts)) {
      const [m, t, t2] = await Promise.all([convertMesh(pt.mesh, false), convertTex(pt.tex), convertTex(pt.tex2)]);
      if (m) parts[k] = t2 ? [m, t, t2] : [m, t];
    }
    // Keep the first set per texture id (texture id = the "tNN" in item icons like armor_t71_ul_i00).
    if (!sets[s.texId]) sets[s.texId] = { g: s.grade, n: s.label.replace(/\s*\(M\d+.*$/, ''), p: parts, ic: iconBase(s.icon) };
  });
  const json = { id: ch.id, label: ch.label, face, hair, hairA, anim, faceTex, hairTex, hairTexA, sets };
  fs.writeFileSync(path.join(out, 'chars', ch.id + '.json'), JSON.stringify(json));
  console.log(ch.id, Object.keys(sets).length, 'sets', ((Date.now() - t0) / 1000).toFixed(1) + 's');
}

const items = { weapons: [], shields: [] };
await pool(catalog.weapons, N, async (w) => {
  const [m, t] = await Promise.all([convertMesh(w.mesh, false), convertTex(w.tex)]);
  if (m) items.weapons.push({ id: w.id, m, t, grip: w.grip, bone: w.bone, g: w.grade, n: w.label, ic: iconBase(w.icon) });
});
await pool(catalog.shields, N, async (w) => {
  const [m, t] = await Promise.all([convertMesh(w.mesh, false), convertTex(w.tex)]);
  if (m) items.shields.push({ id: w.id, m, t, bone: w.bone, g: w.grade, n: w.label, ic: iconBase(w.icon) });
});
fs.writeFileSync(path.join(out, 'items.json'), JSON.stringify(items));
console.log('meshes', stats.meshes, 'textures', stats.tex, 'failed', stats.failed.length);
if (stats.failed.length) fs.writeFileSync(path.join(out, 'failed.txt'), stats.failed.join('\n'));
