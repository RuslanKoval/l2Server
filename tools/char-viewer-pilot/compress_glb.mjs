// Meshopt-compress exported scenes (town_mesh/build_scene_glb.py, rift_glb.py) for the battle view: same nodes, extras and textures,
// geometry quantized (positions 16 bit per mesh box) and EXT_meshopt_compression-encoded; the battle view decodes it with MeshoptDecoder.
// usage: node compress_glb.mjs <in.glb> <out.glb>
import fs from 'node:fs';
import { NodeIO } from '@gltf-transform/core';
import { ALL_EXTENSIONS } from '@gltf-transform/extensions';
import { meshopt } from '@gltf-transform/functions';
import { MeshoptEncoder, MeshoptDecoder } from 'meshoptimizer';

const [src, dst] = process.argv.slice(2);
await MeshoptEncoder.ready; await MeshoptDecoder.ready;
const io = new NodeIO().registerExtensions(ALL_EXTENSIONS).registerDependencies({ 'meshopt.encoder': MeshoptEncoder, 'meshopt.decoder': MeshoptDecoder });
const doc = await io.read(src);
await doc.transform(meshopt({ encoder: MeshoptEncoder, level: 'medium', quantizePosition: 16, quantizeNormal: 8, quantizeTexcoord: 14, quantizeColor: 8 }));
await io.write(dst, doc);
console.log(`${dst}: ${(fs.statSync(src).size / 1e6).toFixed(1)} -> ${(fs.statSync(dst).size / 1e6).toFixed(1)} MB`);
