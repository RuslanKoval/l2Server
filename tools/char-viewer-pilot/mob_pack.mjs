// Compresses monster glTFs exported by UE Viewer (with -anim) into meshopt .glb + webp textures for the battle view.
// usage: node mob_pack.mjs <umodel out dir> <out l2m/mobs> <model names ...>
// or:    node mob_pack.mjs <umodel out dir> <out l2m/mobs/pack> --npc-roster <roster.json> [--variants]
import fs from 'node:fs';
import path from 'node:path';
import { NodeIO } from '@gltf-transform/core';
import { ALL_EXTENSIONS } from '@gltf-transform/extensions';
import { dedup, resample, meshopt } from '@gltf-transform/functions';
import { MeshoptEncoder } from 'meshoptimizer';
import sharp from 'sharp';

const [src, out, ...names] = process.argv.slice(2);
await MeshoptEncoder.ready;
const io = new NodeIO().registerExtensions(ALL_EXTENSIONS).registerDependencies({ 'meshopt.encoder': MeshoptEncoder });
fs.mkdirSync(out, { recursive: true });

async function packMesh(file, target, slots) {
  const doc = await io.read(file);
  const root = doc.getRoot();
  if (slots) {
    for (const [i, material] of root.listMaterials().entries()) {
      const original = material.getName();
      const name = slots.has(original) ? `${original}-slot-${i}` : original;
      slots.set(name, { original, i });
      material.setName(name);
    }
  }
  for (const mesh of root.listMeshes()) {
    for (const primitive of mesh.listPrimitives()) {
      if (!primitive.getAttribute('POSITION')?.getCount()) {
        mesh.removePrimitive(primitive);
        primitive.dispose();
      }
    }
  }
  await doc.transform(dedup({ keepUniqueNames: true }), resample({ tolerance: 1e-4 }), meshopt({ encoder: MeshoptEncoder, level: 'medium' }));
  await io.write(target, doc);
  return root;
}

async function packRoster(rosterPath, variants) {
  const roster = JSON.parse(fs.readFileSync(rosterPath, 'utf8'));
  const files = fs.readdirSync(src, { recursive: true, withFileTypes: true })
    .filter((entry) => entry.isFile())
    .map((entry) => path.join(entry.parentPath, entry.name));
  const root = path.resolve(src);
  const exports = new Map(files.map((file) => {
    const [pkg, , name] = path.relative(root, path.resolve(file)).split(path.sep);
    return [`${pkg}.${name}`.toLowerCase(), file];
  }));
  const find = (ref, ext) => exports.get(`${ref.toLowerCase()}.${ext}`);
  const byNpc = {}, models = {}, scaleByNpc = {}, sources = new Map();
  const webp = new Map(), meshes = new Map();
  const materialRefs = new Map();
  for (const key of exports.keys()) {
    const separator = key.indexOf('.');
    const suffix = key.slice(separator + 1);
    if (!suffix.endsWith('.mat') && !suffix.endsWith('.png')) continue;
    const name = suffix.slice(0, -4);
    const refs = materialRefs.get(name) || new Set();
    refs.add(key.slice(0, separator + 1) + name);
    materialRefs.set(name, refs);
  }
  function originalMaterial(slot, visual) {
    const refs = materialRefs.get(slot.toLowerCase());
    const packageName = visual.mesh.split('.')[0].replace(/(monsters|npcs)(.*)$/i, '$1Tex$2').toLowerCase();
    const own = packageName + '.' + slot.toLowerCase();
    if (refs?.has(own)) return own;
    if (refs?.size === 1) return [...refs][0];
  }
  async function texture(ref) {
    ref = ref.toLowerCase().split('.').filter(Boolean).join('.');
    if (webp.has(ref)) return webp.get(ref);
    const shader = find(ref, 'mat');
    const diffuse = shader && /^Diffuse=(.*)$/m.exec(fs.readFileSync(shader, 'utf8'))?.[1].trim();
    const image = find(ref, 'png') || (diffuse && find(`${ref.split('.')[0]}.${diffuse}`, 'png')) || find(`${ref}_wp`, 'png');
    if (!image) throw new Error(`Missing exported diffuse for ${ref}`);
    const propsPath = find(ref, 'props.txt');
    const props = propsPath ? fs.readFileSync(propsPath, 'utf8') : '';
    const alphaRef = /^AlphaRef = (\d+)$/m.exec(props)?.[1];
    const alphaTest = /^AlphaTest = false$/m.test(props) ? 0 : alphaRef ? Number(alphaRef) / 255 : 0.35;
    const file = `${ref}.webp`;
    const pixels = sharp(image);
    // Opaque client materials may use alpha for gloss rather than opacity.
    if (!alphaTest) pixels.removeAlpha();
    await pixels.webp({ quality: 88, alphaQuality: 100 }).toFile(path.join(out, file));
    webp.set(ref, { file, alphaTest });
    return webp.get(ref);
  }
  for (const [npc, visual] of Object.entries(roster)) {
    const key = JSON.stringify([visual.mesh, visual.textures]);
    let name = sources.get(key);
    if (!name) {
      const model = find(visual.mesh, 'gltf');
      if (!model) throw new Error(`Missing exported mesh for ${visual.mesh}`);
      const mesh = visual.mesh.toLowerCase();
      name = mesh;
      if (models[name]) {
        if (!variants) throw new Error(`Multiple appearances need separate names for ${name}`);
        name = mesh + '-' + npc;
      }
      const m = mesh + '.glb';
      if (!meshes.has(mesh)) {
        const slots = new Map();
        const packed = await packMesh(model, path.join(out, m), variants ? slots : undefined);
        meshes.set(mesh, { packed, slots });
      }
      const { packed, slots } = meshes.get(mesh);
      const anims = packed.listAnimations().map((a) => a.getName());
      const animations = new Map(anims.map((clip) => [clip.toLowerCase(), clip]));
      const clips = {};
      const roles = {
        idle: ['wait', 'idle', 'stand'], move: ['run', 'walk'], atk: ['atk01', 'atk', 'attack'],
        fight: ['atkwait'], death: ['death', 'die'], dead: ['deathwait'],
      };
      for (const [role, candidates] of Object.entries(roles)) {
        const clip = variants
          ? candidates.map((candidate) => animations.get(candidate)).find(Boolean)
            || [...animations].find(([candidate]) => candidates.some((stem) => candidate.startsWith(stem + '_')))?.[1]
          : animations.get(candidates[0]);
        if (clip) clips[role] = clip;
        else if (!variants) throw new Error(`Missing ${candidates[0]} in original animations for ${name}`);
      }
      const cast = animations.get('spatk01');
      if (cast) clips.cast = cast;
      const tex = {}, alphaTest = {};
      for (const [i, material] of packed.listMaterials().entries()) {
        const slot = material.getName();
        const source = slots.get(slot);
        const ref = variants
          ? visual.textures[source.i] || originalMaterial(source.original, visual)
          : visual.textures.find((t) => t.split('.').at(-1).toLowerCase() === slot.toLowerCase())
            || (/^dummy_material_\d+$/i.test(slot) && visual.textures[i]);
        if (!ref) throw new Error(`Missing client texture for ${name} material ${slot}`);
        const packedTexture = await texture(ref);
        tex[slot] = packedTexture.file;
        alphaTest[slot] = packedTexture.alphaTest;
      }
      // UE Viewer stores 100 client units per glTF metre. Battle uses 0.04 metres per client unit.
      models[name] = { m, tex, alphaTest, scale: 4, clips };
      sources.set(key, name);
      console.log(name, anims.length, 'clips', Object.keys(tex).length, 'textures');
    }
    byNpc[npc] = name;
    if (visual.meshScale) {
      // UE2 uses Z up. The exporter swaps Y and Z but leaves mesh scale out of the GLB.
      const [x, y, z] = visual.meshScale;
      const scale = [x, z, y].map((axis) => axis * (visual.drawScale ?? 1));
      if (scale.some((axis) => !Number.isFinite(axis) || axis <= 0)) {
        throw new Error(`Invalid client scale for NPC ${npc}`);
      }
      if (scale.some((axis) => axis !== 1)) scaleByNpc[npc] = scale;
    }
  }
  const index = { byNpc, models };
  if (Object.keys(scaleByNpc).length) index.scaleByNpc = scaleByNpc;
  fs.writeFileSync(path.join(out, 'index.json'), JSON.stringify(index));
}

if (names[0] === '--npc-roster') {
  await packRoster(names[1], names.includes('--variants'));
  process.exit(0);
}

const index = {};
for (const name of names) {
  const root = await packMesh(path.join(src, 'LineageMonsters', 'SkeletalMesh', name + '_m00.gltf'), path.join(out, name + '.glb'));
  const tex = {};
  for (const mat of root.listMaterials()) {
    const f = path.join(src, 'lineagemonsterstex', 'Texture', mat.getName() + '.png');
    if (!fs.existsSync(f)) continue;
    await sharp(f).webp({ quality: 88, alphaQuality: 100 }).toFile(path.join(out, mat.getName() + '.webp'));
    tex[mat.getName()] = mat.getName() + '.webp';
  }
  index[name] = { m: name + '.glb', tex, anims: root.listAnimations().map((a) => a.getName()) };
  console.log(name, Object.keys(tex), fs.statSync(path.join(out, name + '.glb')).size);
}
fs.writeFileSync(path.join(out, 'mobs.json'), JSON.stringify(index));
