// Keep the original bone translations and rotations from the client UKX exports.
import fs from 'node:fs';
import path from 'node:path';
import { NodeIO } from '@gltf-transform/core';
import { ALL_EXTENSIONS } from '@gltf-transform/extensions';
import { dedup, meshopt, resample } from '@gltf-transform/functions';
import { MeshoptEncoder } from 'meshoptimizer';

const [source, output] = process.argv.slice(2);
const combat = /^(?:picitem_|social_dance_|cast|magic|atk\d|spatk\d|shieldatk|damage|dmg|wait_|atkwait_|run_|death_?|deathwait_)/i;
const body = /^(?:[mf](?:darkelf|dwarf|elf|fighter|magic|orc|shaman))(?=_)/i;
await MeshoptEncoder.ready;
const io = new NodeIO().registerExtensions(ALL_EXTENSIONS)
  .registerDependencies({ 'meshopt.encoder': MeshoptEncoder });
fs.mkdirSync(output, { recursive: true });

for (const entry of fs.readdirSync(source, { recursive: true, withFileTypes: true })) {
  if (!entry.isFile() || !entry.name.endsWith('.gltf')) continue;
  const id = body.exec(entry.name)?.[0].toLowerCase();
  if (!id) continue;
  const doc = await io.read(path.join(entry.parentPath, entry.name));
  const root = doc.getRoot();
  for (const animation of root.listAnimations()) {
    if (!combat.test(animation.getName())) animation.dispose();
  }
  for (const node of root.listNodes()) node.setMesh(null).setSkin(null);
  for (const asset of [...root.listMeshes(), ...root.listSkins(), ...root.listMaterials(), ...root.listTextures()]) {
    asset.dispose();
  }
  await doc.transform(dedup({ keepUniqueNames: true }), resample({ tolerance: 1e-6 }), meshopt({ encoder: MeshoptEncoder, level: 'medium' }));
  const clips = root.listAnimations();
  if (!clips.some((clip) => /^magicshot_/i.test(clip.getName()))) throw new Error(`Missing client MagicShot for ${id}`);
  await io.write(path.join(output, `${id}.glb`), doc);
  console.log(id, clips.length, 'native combat clips');
}
