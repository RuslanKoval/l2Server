// 3D battle view for the Telegram Mini App. Served from /l2m/battle.html inside an iframe.
// The Mini App keeps polling /radar and posts {r: radar, ev: [events]} here; taps are posted back as {l2battle:'pick', id},
// or {l2battle:'move', x, y, z} (L2 world coordinates) when the ground was tapped.
import * as THREE from 'three';
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';
import { MeshoptDecoder } from 'three/addons/libs/meshopt_decoder.module.js';
import * as SkeletonUtils from 'three/addons/utils/SkeletonUtils.js';
import { createFx } from './fxplayer.js';
import { skillVisual } from './skill-visuals.js';
import castNotifies from './native-cast-notifies.json';
import nativeRunLengths from './native-run-lengths.json';
import { createLocalWallFader, createWallFader } from './camera-walls.js';
import { giranPlazaCollider, giranPlazaFloor } from './giran-plaza.js';
import { createRiftBackdrop } from './rift-backdrop.js';
import { createRiftScene } from './rift-scene.js';
import { loadRiftLight } from './rift-light.js';
import { createTownFloor } from './town-floor.js';

const K = 0.04; // metres per L2 world unit: a human (~47 units) is ~1.9 m tall
const TOWN_EDGE_WIDTH = 320;
let MODEL_YAW = 0; // extra yaw so a model's front faces its movement direction
const MAX_MODELS = 14; // players rendered as full models; the rest are markers

const cv = document.getElementById('cv');
const ov = document.getElementById('ov');
const octx = ov.getContext('2d');
const mobile = matchMedia('(pointer: coarse)').matches || /Android|iPhone|iPad|iPod/i.test(navigator.userAgent);
const displayDpr = Math.min(1.5, window.devicePixelRatio || 1);
let activeUntil = performance.now() + 2500;
let interactUntil = performance.now() + 4000;
function wakeBattle() { activeUntil = performance.now() + 2000; }
function wakeInteract() {
  interactUntil = performance.now() + 4000;
  wakeBattle();
  if (!document.hidden && frameTimer) {
    clearTimeout(frameTimer);
    frameTimer = 0;
    if (!frameId) frameId = requestAnimationFrame(frame);
  }
}
for (const type of ['pointerdown', 'wheel']) cv.addEventListener(type, wakeInteract, {passive:true});
window.addEventListener('focus', wakeInteract);
function renderScale() {
  return displayDpr;
}
const sceneDpr = displayDpr;
const renderer = new THREE.WebGLRenderer({
  canvas: cv,
  antialias: false,
  alpha: false,
  stencil: false,
  powerPreference: 'low-power',
});
const worldAniso = mobile ? 1 : Math.min(2, renderer.capabilities.getMaxAnisotropy());
renderer.setPixelRatio(sceneDpr);
// a phone can drop the WebGL context under memory pressure (all surfaces go blank): start over instead of staying blank
cv.addEventListener('webglcontextlost', (event) => { event.preventDefault(); setTimeout(() => location.reload(), 300); });
renderer.outputColorSpace = THREE.SRGBColorSpace;
renderer.toneMapping = THREE.ACESFilmicToneMapping;
renderer.toneMappingExposure = 1.05;
const scene = new THREE.Scene();
const backdrop = createRiftBackdrop(scene, renderer);
scene.background = new THREE.Color(0x7d8fa8);
scene.fog = new THREE.Fog(0x7d8fa8, 32, 85);
const OUTDOOR_NEAR = 0.1;
const RIFT_NEAR = 0.35;
const camera = new THREE.PerspectiveCamera(42, 1, OUTDOOR_NEAR, 95);

const sky = new THREE.HemisphereLight(0xdfe7ff, 0x4a3c2a, 2.1); scene.add(sky);
const sun = new THREE.DirectionalLight(0xfff0d8, 3.0); sun.position.set(20, 40, 14); scene.add(sun);
const rim = new THREE.DirectionalLight(0x7fa8ff, 1.6); rim.position.set(-25, 18, -20); scene.add(rim);

// The outdoor landscape uses a grass colour shaded by the geodata relief.
const tl = new THREE.TextureLoader();
const grass = tl.load('terrain/grass.webp');
grass.colorSpace = THREE.SRGBColorSpace;
grass.wrapS = grass.wrapT = THREE.RepeatWrapping;
grass.anisotropy = worldAniso;
const blank = new THREE.DataTexture(new Uint8Array([90, 40, 0, 255]), 1, 1); blank.needsUpdate = true;
const terrU = {
  tGrass: { value: grass },
  tPave: { value: null }, uPaveTint: { value: new THREE.Vector3(1, 1, 1) }, uSelf: { value: new THREE.Vector2() }, uTrimTownSlopes: { value: 0 },
  tTownEdge: { value: blank }, uTownBounds: { value: new THREE.Vector4() }, uTownScene: { value: 0 },
  fogColor: { value: new THREE.Color() }, fogNear: { value: 1 }, fogFar: { value: 2 },
};
const groundMat = new THREE.ShaderMaterial({
  uniforms: terrU, fog: true,
  vertexShader: `attribute float aRock; attribute float aTown; varying vec2 vXZ; varying vec3 vN; varying float vRock, vTown;
    #include <fog_pars_vertex>
    void main() { vec4 wp = modelMatrix * vec4(position, 1.0); vXZ = wp.xz; vRock = aRock; vTown = aTown; vN = mat3(modelMatrix) * normal; vec4 mvPosition = viewMatrix * wp; gl_Position = projectionMatrix * mvPosition;
    #include <fog_vertex>
    }`,
  fragmentShader: `uniform sampler2D tGrass, tPave, tTownEdge; uniform vec3 uPaveTint; uniform vec2 uSelf; uniform vec4 uTownBounds; uniform float uTrimTownSlopes, uTownScene; varying vec2 vXZ; varying vec3 vN; varying float vRock, vTown;
    #include <fog_pars_fragment>
    float h(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
    float vn(vec2 p) { vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f); return mix(mix(h(i), h(i + vec2(1, 0)), f.x), mix(h(i + vec2(0, 1)), h(i + vec2(1, 1)), f.x), f.y); }
    void main() {
      if (uTrimTownSlopes > 0.5 && vTown > 0.99 && vN.y < 0.55) discard; // Giran's authored steps cover these faces
      vec2 w = uSelf + vXZ / ${K.toFixed(4)};            // L2 world coordinates of this pixel
      vec2 closestTownEdge = clamp(w, uTownBounds.xy, uTownBounds.zw);
      if (uTownScene > 0.5 && all(equal(w, closestTownEdge))) discard;
      float n = vn(w / 700.0);
      vec3 N = normalize(vN);
      vec3 col = texture2D(tGrass, w * ${(K / 4).toFixed(5)}).rgb * (1.1 + 0.2 * n);
      col *= mix(1.0, 0.83, vRock);
      if (uTownScene < 0.5 && vTown > 0.01) col = mix(col, texture2D(tPave, w * ${(K / 3).toFixed(5)}).rgb * uPaveTint * (0.9 + 0.2 * n), smoothstep(0.1, 0.7, vTown)); // town streets: paving
      col *= (0.42 + 0.58 * max(dot(N, vec3(0.351, 0.902, 0.251)), 0.0)) / 0.943; // relief shading (flat ground stays as it was)
      gl_FragColor = vec4(col, 1.0);
      #include <tonemapping_fragment>
      if (uTownScene > 0.5) {
        float blend = 1.0 - smoothstep(0.0, 96.0, distance(w, closestTownEdge));
        vec2 uv = (2.0 * closestTownEdge - w - uTownBounds.xy) / (uTownBounds.zw - uTownBounds.xy);
        gl_FragColor.rgb = mix(gl_FragColor.rgb, texture2D(tTownEdge, uv).rgb, blend);
      }
      #include <colorspace_fragment>
      #include <fog_fragment>
    }`,
});
const ground = new THREE.Mesh(new THREE.PlaneGeometry(240, 240), groundMat);
ground.rotation.x = -Math.PI / 2; scene.add(ground);
// ---------- geodata: real relief and walls around the hero ----------
// geo/<rx>_<ry>/<cx>_<cy>.gz = 256x256 cells (16 world units each) of L2J geodata, see tools/geo_pack.mjs.
const GEO_N = 192; // cells per side of the rebuilt window (~123 m)
const TOWNS = fetch('terrain/towns.json?v=2').then((r) => (r.ok ? r.json() : [])).catch(() => []);
const townTex = (n) => { const t = tl.load(`terrain/town/${n}.webp`); t.wrapS = t.wrapT = THREE.RepeatWrapping; t.colorSpace = THREE.SRGBColorSpace; t.anisotropy = worldAniso; return t; };
const townMat = (n, e) => { const t = townTex(n); return new THREE.MeshLambertMaterial({ map: t, emissiveMap: t, emissive: e, side: THREE.DoubleSide }); };
// Towns baked from the client's own map: every building, wall and tree where the game puts it (town_mesh/build_town.py).
const REAL = fetch('town/index.json?v=30').then((r) => (r.ok ? r.json() : [])).catch(() => []);
const TM = { name: null, entry: null, o: null, group: new THREE.Group(), walls: null, plaza: null, rift: null, busy: false, retryAt: 0 };
const realTex = new Map();
// the ground left between a baked town's own floors gets that town's paving (no lawns in the middle of Giran)
const realPave = (n) => { if (!realTex.has('pave:' + n)) { const t = tl.load(`town/tex/${n}.webp`); t.wrapS = t.wrapT = THREE.RepeatWrapping; t.colorSpace = THREE.SRGBColorSpace; t.anisotropy = worldAniso; realTex.set('pave:' + n, t); } return realTex.get('pave:' + n); };

// Limit the number of in-flight images when a city uses hundreds of maps.
async function prepareTownTextures(meshes, rift) {
  const textures = [...new Map(meshes.map((m) => [m.tex, m])).values()].filter((m) => !realTex.has(m.tex));
  let next = 0;
  await Promise.all(Array.from({ length: Math.min(6, textures.length) }, async () => {
    while (next < textures.length) {
      const { tex: name, effect } = textures[next++];
      const url = `town/tex/${name}.webp`;
      const tex = await tl.loadAsync(url).catch(async () => {
        await new Promise((resolve) => setTimeout(resolve, 150));
        return tl.loadAsync(url).catch(() => null);
      });
      if (!tex) continue;
      tex.flipY = false;
      tex.wrapS = tex.wrapT = THREE.RepeatWrapping;
      if (effect === 'de_fire_0000') {
        tex.wrapS = tex.wrapT = THREE.ClampToEdgeWrapping;
        tex.repeat.x = 63 / 1024;
        tex.generateMipmaps = false;
        tex.minFilter = THREE.LinearFilter;
      }
      tex.colorSpace = THREE.SRGBColorSpace;
      tex.anisotropy = rift && !effect ? worldAniso : worldAniso;
      realTex.set(name, tex);
    }
  }));
}

// Meshopt-compressed scenes keep quantized (normalized integer) attributes: placing them in world space needs plain floats.
function floatGeometry(source) {
  const geometry = new THREE.BufferGeometry();
  for (const [name, attribute] of Object.entries(source.attributes)) {
    const { count, itemSize } = attribute;
    const array = new Float32Array(count * itemSize);
    for (let i = 0; i < count; i++) for (let k = 0; k < itemSize; k++) array[i * itemSize + k] = attribute.getComponent(i, k);
    geometry.setAttribute(name, new THREE.BufferAttribute(array, itemSize));
  }
  if (source.index) geometry.setIndex(source.index.clone());
  return geometry;
}

// a veil over the view while a town scene downloads, so the generic stand-in ground never shows first
const TOWN_NAMES = { giran: 'Гіран', aden: 'Аден', goddard: 'Годдард', dion: 'Діон', gludio: 'Глудіо', oren: 'Орен', heine: 'Гайне', rune: 'Рун',
  schuttgart: 'Шутгарт', talking_island: 'Говорливий острів', gludin: 'Гладін', floran: 'Флоран', hunter: 'Мисливське село', elf: 'Ельфійське село',
  darkelf: 'Село темних ельфів', orc: 'Орківське село', dwarf: 'Гномське село', rift: 'Ріфт' };
function veil(text, frac) {
  const el = document.getElementById('ld'); if (!el) return;
  if (text == null) { el.classList.add('off'); return; }
  el.classList.remove('off');
  document.getElementById('ld-t').textContent = text;
  document.getElementById('ld-b').style.width = `${Math.round((frac || 0) * 100)}%`;
}
setTimeout(() => { if (!TM.veiled && !TM.busy) { TM.veiled = true; veil(null); } }, 15000); // no hero position yet: don't hide the view forever
const sceneProgress = (t) => (e) => { if (e.total) veil(`Завантаження: ${TOWN_NAMES[t.n] || t.n} ${Math.round(e.loaded / e.total * 100)}%`, e.loaded / e.total); };
async function loadTownScene(t) {
  const gltf = await loader.loadAsync(`town/${t.scene}?v=${t.v || 1}`, sceneProgress(t));
  const anchor = gltf.scene.userData.anchor_server;
  if (!Array.isArray(anchor) || anchor.length !== 3 || !anchor.every(Number.isFinite)) {
    throw new Error('Town scene has no valid server anchor');
  }
  const g = new THREE.Group();
  const textures = new Set();
  const sourceGeometry = new Set(), shrunk = new Map();
  const scale = new THREE.Matrix4().makeScale(K, K, K);
  gltf.scene.updateMatrixWorld(true);
  gltf.scene.traverse((object) => {
    if (!object.isMesh) return;
    sourceGeometry.add(object.geometry);
    const geometry = floatGeometry(object.geometry).applyMatrix4(new THREE.Matrix4().multiplyMatrices(scale, object.matrixWorld));
    object.material.toneMapped = false;
    // phones: a 4096 ground map costs ~90 MB of GPU memory and the whole scene's textures ~275 MB, past what a phone's WebGL keeps alive
    if (mobile && object.material.map) object.material.map = shrinkTexture(object.material.map, /^terrain/.test(object.name) ? 2048 : 256, shrunk);
    if (object.material.map) textures.add(object.material.map);
    const mesh = new THREE.Mesh(geometry, object.material);
    mesh.matrixAutoUpdate = false;
    mesh.updateMatrix();
    // one terrain patch per client map tile the scene covers: terrain, terrain_20_22, ...
    mesh.userData.terrain = /^terrain/.test(object.name);
    g.add(mesh);
  });
  sourceGeometry.forEach((geometry) => geometry.dispose());
  g.userData.ownedTextures = textures;
  const terrains = g.children.filter((mesh) => mesh.userData.terrain && mesh.material.map);
  if (!terrains.length) throw new Error('Town scene has no textured terrain');
  const patches = terrains.map((mesh) => {
    mesh.geometry.computeBoundingBox();
    const { min, max } = mesh.geometry.boundingBox;
    return { map: mesh.material.map, box: [anchor[0] + min.x / K, anchor[1] + min.z / K, anchor[0] + max.x / K, anchor[1] + max.z / K] };
  });
  const bounds = [0, 1, 2, 3].map((i) => (i < 2 ? Math.min : Math.max)(...patches.map((p) => p.box[i])));
  const map = patches.length === 1 ? patches[0].map : townEdgeAtlas(patches, bounds);
  if (map !== patches[0].map) textures.add(map);
  const edgeFloor = createTownFloor(terrains, anchor, K);
  const floorAt = createTownFloor(g.children, anchor, K);
  splitTownCells(g);
  return { g, o: anchor, floorAt, terrain: { bounds, map, edgeFloor } };
}

// A scene's meshes are one batch per material over the whole area (km wide with the surroundings). Cut each into square cells
// that share its vertex buffers, so cells beyond the fog are skipped (townCull) and the wall fader only looks at nearby ones.
const TOWN_CELL = 40; // metres
function splitTownCells(g) {
  for (const mesh of [...g.children]) {
    const geometry = mesh.geometry, index = geometry.index;
    if (!index || index.count < 3000) { mesh.userData.cell = true; continue; }
    const pos = geometry.attributes.position.array, idx = index.array, cells = new Map();
    for (let i = 0; i < idx.length; i += 3) {
      const a = idx[i] * 3, b = idx[i + 1] * 3, c = idx[i + 2] * 3;
      const key = Math.floor((pos[a] + pos[b] + pos[c]) / 3 / TOWN_CELL) * 65536 + Math.floor((pos[a + 2] + pos[b + 2] + pos[c + 2]) / 3 / TOWN_CELL);
      let list = cells.get(key); if (!list) cells.set(key, list = []);
      list.push(idx[i], idx[i + 1], idx[i + 2]);
    }
    if (cells.size < 2) { mesh.userData.cell = true; continue; }
    const Index = idx.constructor;
    for (const list of cells.values()) {
      const part = new THREE.BufferGeometry();
      for (const [name, attribute] of Object.entries(geometry.attributes)) part.setAttribute(name, attribute);
      part.setIndex(new THREE.BufferAttribute(new Index(list), 1));
      // bounds of this cell's own vertices (three's compute* would span the whole shared position buffer)
      const box = new THREE.Box3(), v = new THREE.Vector3();
      for (const k of list) box.expandByPoint(v.fromArray(pos, k * 3));
      part.boundingBox = box; part.boundingSphere = box.getBoundingSphere(new THREE.Sphere());
      const piece = new THREE.Mesh(part, mesh.material);
      piece.matrixAutoUpdate = false;
      piece.updateMatrix();
      Object.assign(piece.userData, mesh.userData, { cell: true });
      piece.renderOrder = mesh.renderOrder;
      g.add(piece);
    }
    g.remove(mesh);
  }
}

// hide scene cells wholly past the fog or outside the view frustum
const cullSphere = new THREE.Sphere();
function townCull() {
  const far = scene.fog.far + 2;
  const gx = TM.group.position.x, gy = TM.group.position.y, gz = TM.group.position.z;
  const cx = camera.position.x, cy = camera.position.y, cz = camera.position.z;
  for (const group of TM.group.children) {
    for (const mesh of group.children) {
      const bs = mesh.geometry.boundingSphere;
      if (!mesh.userData.cell || !bs) continue;
      const sx = bs.center.x + gx, sy = bs.center.y + gy, sz = bs.center.z + gz;
      const limit = far + bs.radius;
      const dx = sx - cx, dy = sy - cy, dz = sz - cz;
      if (dx * dx + dy * dy + dz * dz >= limit * limit) {
        mesh.visible = false;
        continue;
      }
      cullSphere.center.set(sx, sy, sz);
      cullSphere.radius = bs.radius;
      mesh.visible = mobView.intersectsSphere(cullSphere);
    }
  }
}

function shrinkTexture(texture, max, done) {
  // materials share textures: shrink each once, then hand out the same copy
  if (done.has(texture)) return done.get(texture);
  const image = texture.image;
  if (!image || Math.max(image.width, image.height) <= max) { done.set(texture, texture); return texture; }
  const f = max / Math.max(image.width, image.height);
  const canvas = document.createElement('canvas');
  canvas.width = Math.round(image.width * f); canvas.height = Math.round(image.height * f);
  canvas.getContext('2d').drawImage(image, 0, 0, canvas.width, canvas.height);
  const small = new THREE.CanvasTexture(canvas);
  for (const k of ['flipY', 'colorSpace', 'wrapS', 'wrapT', 'anisotropy']) small[k] = texture[k];
  small.offset.copy(texture.offset); small.repeat.copy(texture.repeat); small.rotation = texture.rotation;
  texture.dispose(); done.set(texture, small);
  return small;
}

// Several terrain patches -> one texture over their joint bounds, for the ground shader's blend at the scene edge.
function townEdgeAtlas(patches, bounds) {
  const span = [bounds[2] - bounds[0], bounds[3] - bounds[1]];
  const scale = 2048 / Math.max(...span);
  const canvas = document.createElement('canvas');
  canvas.width = Math.max(1, Math.round(span[0] * scale)); canvas.height = Math.max(1, Math.round(span[1] * scale));
  const ctx = canvas.getContext('2d');
  for (const { map, box } of patches) {
    // glTF textures are not flipped: image row 0 is the patch's smallest Y, as canvas row 0 is the bounds' smallest Y
    ctx.drawImage(map.image, (box[0] - bounds[0]) * scale, (box[1] - bounds[1]) * scale, (box[2] - box[0]) * scale, (box[3] - box[1]) * scale);
  }
  const texture = new THREE.CanvasTexture(canvas);
  texture.flipY = false; texture.colorSpace = THREE.SRGBColorSpace;
  return texture;
}

function townEdgeAt(terrain, x, y, floor) {
  const [left, bottom, right, top] = terrain.bounds;
  const edgeX = Math.min(right - 0.01, Math.max(left + 0.01, x));
  const edgeY = Math.min(top - 0.01, Math.max(bottom + 0.01, y));
  const distance = Math.hypot(x - edgeX, y - edgeY);
  if (distance >= TOWN_EDGE_WIDTH) return null;
  const edgeFloor = terrain.edgeFloor(edgeX, edgeY, null);
  if (edgeFloor === null) return null;
  return THREE.MathUtils.lerp(edgeFloor, floor ?? edgeFloor, THREE.MathUtils.smoothstep(distance, 0, TOWN_EDGE_WIDTH));
}

function townActorFloor(x, y, z) {
  const authored = TM.floorAt(x, y, z);
  if (authored !== null) return authored;
  const edge = townEdgeAt(TM.terrain, x, y, z);
  if (edge === null) return null;
  const groundZ = GEO.sceneTerrain === TM.terrain ? GEO.sampleGround?.(x, y) : null;
  return groundZ != null && Math.abs(groundZ - z) <= 96 ? groundZ : edge;
}

async function loadRealTown(t) {
  if (t.scene && t.n === 'rift') {
    try {
      return await loadRiftScene(t);
    } catch (error) {
      console.warn('Could not load exported Rift scene', error);
    }
  } else if (t.scene) {
    try {
      return await loadTownScene(t);
    } catch (error) {
      console.warn('Could not load exported town scene', t.n, error);
    }
  }
  const r = await fetch(`town/${t.n}.bin.gz?v=${t.v || 1}`); if (!r.ok) return null;
  const buf = await new Response(r.body.pipeThrough(new DecompressionStream('gzip'))).arrayBuffer();
  const hl = new DataView(buf).getUint32(0, true); const hdr = JSON.parse(new TextDecoder().decode(new Uint8Array(buf, 4, hl)));
  let off = 4 + hl; const g = new THREE.Group();
  const rift = t.n === 'rift';
  const lighting = rift ? await loadRiftLight(hdr.origin, K).catch((error) => {
    console.warn('Could not load Rift lighting', error);
    return null;
  }) : null;

  await prepareTownTextures(hdr.meshes, rift);
  for (const m of hdr.meshes) {
    const P = new Float32Array(buf, off, m.v * 3); off += m.v * 12;
    const N = new Int8Array(buf, off, m.v * 4); off += m.v * 4;
    const UV = new Float32Array(buf, off, m.v * 2); off += m.v * 8;
    const I = m.big ? new Uint32Array(buf, off, m.i) : new Uint16Array(buf, off, m.i); off += m.i * (m.big ? 4 : 2); off += off % 4;
    const pos = new Float32Array(m.v * 3), nrm = new Float32Array(m.v * 3);
    for (let i = 0; i < m.v; i++) { // Unreal (x, y, z-up) -> scene (x, z-up, y)
      pos[i * 3] = P[i * 3] * K; pos[i * 3 + 1] = P[i * 3 + 2] * K; pos[i * 3 + 2] = P[i * 3 + 1] * K;
      nrm[i * 3] = N[i * 4] / 127; nrm[i * 3 + 1] = N[i * 4 + 2] / 127; nrm[i * 3 + 2] = N[i * 4 + 1] / 127;
    }
    const geo = new THREE.BufferGeometry();
    const uv = new Float32Array(UV);
    geo.setAttribute('position', new THREE.BufferAttribute(pos, 3)); geo.setAttribute('normal', new THREE.BufferAttribute(nrm, 3)); geo.setAttribute('uv', new THREE.BufferAttribute(uv, 2));
    geo.setIndex(new THREE.BufferAttribute(m.big ? new Uint32Array(I) : new Uint16Array(I), 1));
    g.add(bakedTownMesh(t, m, geo, realTex.get(m.tex) ?? null, lighting));
  }
  return { g, o: hdr.origin, rooms: hdr.rooms, lighting };
}

// One mesh of a baked town (bin.gz or the Rift's exported scene): its material as the battle view draws it.
function bakedTownMesh(t, m, geo, map, lighting, materials) {
  const rift = t.n === 'rift';
  {
    const params = { map, alphaTest: m.mask ? 0.5 : 0, side: m.two ? THREE.DoubleSide : THREE.FrontSide };
    // The original wall panels sit almost flush with the BSP. Give the
    // underlying brush a depth bias while keeping the door in its opening.
    const riftBacking = rift && m.bsp && !/main_door/i.test(m.tex);
    // Rift architecture gets its baked map lighting. Fire and glow stay emissive.
    const key = materials && [map?.id, params.alphaTest, params.side, !!m.bsp, riftBacking, m.effect].join(':');
    let mat = materials?.get(key);
    if (!mat) {
      mat = rift
      ? new THREE.MeshBasicMaterial({ ...params, toneMapped: false, fog: false,
        ...(riftBacking ? { polygonOffset: true, polygonOffsetFactor: 1, polygonOffsetUnits: 4 } : {}),
        ...(m.effect ? { transparent: true, depthWrite: false, blending: THREE.AdditiveBlending } : {}),
      })
      : new THREE.MeshLambertMaterial({
        ...params, emissiveMap: map, emissive: t.glow ?? 0x3c3c3c,
        color: /door|fire|flame|chain|steel/i.test(m.tex) ? 0xffffff : (t.tint ?? 0xffffff),
      });
      if (rift && !m.effect) lighting?.shade(mat);
      materials?.set(key, mat);
    }
    const mesh = new THREE.Mesh(geo, mat);
    if (m.effect && !map) mesh.visible = false;
    mesh.frustumCulled = rift;
    if (rift) {
      mesh.userData.riftDoor = /main_door/i.test(m.tex);
      mesh.userData.riftBsp = Boolean(m.bsp);
      mesh.userData.riftEffect = m.effect;
    }
    return mesh;
  }
}

// The Rift exported as one scene (town_mesh/rift_glb.py): same meshes, rooms and node flags as rift.bin.gz, drawn with the same
// materials and light volume; the scene's own baked vertex colours are for other viewers.
async function loadRiftScene(t) {
  const gltf = await loader.loadAsync(`town/${t.scene}?v=${t.v || 1}`, sceneProgress(t));
  const { anchor_server: origin, rooms } = gltf.scene.userData;
  if (!Array.isArray(origin) || origin.length !== 3 || !Array.isArray(rooms)) throw new Error('Rift scene has no anchor or rooms');
  const lighting = await loadRiftLight(origin, K).catch((error) => {
    console.warn('Could not load Rift lighting', error);
    return null;
  });
  const g = new THREE.Group();
  const scale = new THREE.Matrix4().makeScale(K, K, K);
  const owned = new Set(), materials = new Map();
  gltf.scene.updateMatrixWorld(true);
  gltf.scene.traverse((object) => {
    if (!object.isMesh) return;
    const m = object.userData;
    const geo = floatGeometry(object.geometry).applyMatrix4(new THREE.Matrix4().multiplyMatrices(scale, object.matrixWorld));
    geo.deleteAttribute('color');
    object.geometry.dispose();
    const map = object.material.map ?? null;
    object.material.dispose();
    if (map && !owned.has(map)) {
      map.wrapS = map.wrapT = THREE.RepeatWrapping;
      if (m.effect === 'de_fire_0000') {
        map.wrapS = map.wrapT = THREE.ClampToEdgeWrapping;
        map.repeat.set(63 / 1024, 1); map.offset.set(0, 0);
        map.generateMipmaps = false;
        map.minFilter = THREE.LinearFilter;
      }
      map.anisotropy = worldAniso;
      map.needsUpdate = true;
      owned.add(map);
    }
    g.add(bakedTownMesh(t, m, geo, map, lighting, materials));
  });
  g.userData.ownedTextures = owned;
  return { g, o: origin, rooms, lighting };
}
const realAt = (towns, x, y, pad = 0, z) => towns.find((t) =>
  (!t.zbox || (z >= t.zbox[0] && z <= t.zbox[1]))
  && x >= t.box[0] - pad && x <= t.box[2] + pad && y >= t.box[1] - pad && y <= t.box[3] + pad);
async function realTownUpdate(self) {
  if (TM.busy || self.x == null) return;
  const maps = await REAL;
  // a town's exported scene also covers the land around it (sbox): stay in it until another town's own box is reached
  const inScene = (e) => e?.sbox && self.x >= e.sbox[0] && self.x <= e.sbox[2] && self.y >= e.sbox[1] && self.y <= e.sbox[3];
  const t = realAt(maps, self.x, self.y, 0, self.z) || (inScene(TM.entry) ? TM.entry : null) || realAt(maps, self.x, self.y, 3000, self.z)
    || maps.find(inScene); const n = t ? t.n : null;
  if (!t && !TM.veiled) { TM.veiled = true; veil(null); }
  if (TM.busy || (n === TM.name && (TM.entry || !t || performance.now() < TM.retryAt))) return;
  TM.busy = true;
  if (t) veil(`Завантаження: ${TOWN_NAMES[t.n] || t.n}…`, 0);
  try {
    TM.walls?.dispose(); TM.walls = null;
    TM.rift?.dispose(); TM.rift = null;
    TM.lighting?.dispose(); TM.lighting = null;
    for (const o of [...TM.group.children]) {
      TM.group.remove(o);
      o.traverse((c) => { if (c.geometry) { c.geometry.dispose(); c.material.dispose(); } });
      o.userData.ownedTextures?.forEach((texture) => texture.dispose());
    }
    TM.name = n; TM.entry = null; TM.o = null; TM.plaza = null; TM.floorAt = null; TM.terrain = null;
    terrU.uTownScene.value = 0;
    terrU.tTownEdge.value = blank;
    if (!t) return;
    TM.retryAt = performance.now() + 3000;
    const r = await loadRealTown(t);
    if (r && r.g.children.length) {
      const walls = r.g.children.filter((mesh) => !mesh.userData.terrain);
      if (n === 'rift' && r.rooms) TM.rift = createRiftScene(r.g.children, r.rooms, r.o, K, true);
      TM.lighting = r.lighting;
      TM.walls = createLocalWallFader(walls, { includeOverhead: true, indoor: n === 'rift',
        minInterval: n === 'rift' ? (mobile ? 55 : 40) : (mobile ? 50 : 35), indexRays: true, scope: TM.rift?.visibleRoomMeshes });
      if (n === 'giran') {
        TM.plaza = giranPlazaCollider(r.o, K);
        r.g.add(TM.plaza);
      }
      TM.group.add(r.g); TM.o = r.o; TM.entry = t; TM.floorAt = r.floorAt ?? null;
      // upload every texture now, behind the loading veil: cells past the fog would otherwise upload theirs mid-turn
      const uploaded = new Set();
      r.g.traverse((o) => { const map = o.material?.map; if (map && !uploaded.has(map)) { uploaded.add(map); renderer.initTexture(map); } });
      if (r.terrain) {
        TM.terrain = r.terrain;
        terrU.uTownBounds.value.set(...r.terrain.bounds);
        terrU.tTownEdge.value = r.terrain.map;
        terrU.uTownScene.value = 1;
        if (selfWorld3) geoUpdate(selfWorld3);
      }
    }
  } catch (error) {
    console.warn('Could not load battle geometry', n, error);
  } finally { TM.busy = false; TM.veiled = true; veil(null); }
}
scene.add(TM.group);
// a paved plane under baked towns, so no hole in the geodata ever shows the sky or the lawn
const pavePlane = new THREE.Mesh(new THREE.PlaneGeometry(240, 240), new THREE.MeshLambertMaterial({ color: 0xffffff, emissive: 0x2a2a2a }));
pavePlane.rotation.x = -Math.PI / 2; pavePlane.visible = false; scene.add(pavePlane);
// Each town has its own walls, roofs and paving from its client village package (style name in towns.json).
const STYLE = new Map();
const townStyle = (st) => {
  if (!STYLE.has(st)) STYLE.set(st, { wall: townMat(`${st}_wall`, 0x3a3834), roof: townMat(`${st}_roof`, 0x403a34), fence: townMat(`${st}_fence`, 0x55524c), pave: townTex(`${st}_pave`) });
  return STYLE.get(st);
};
const inPoly = (x, y, p) => { let c = false; for (let i = 0, j = p.length - 2; i < p.length; j = i, i += 2) { const xi = p[i], yi = p[i + 1], xj = p[j], yj = p[j + 1]; if ((yi > y) !== (yj > y) && x < ((xj - xi) * (y - yi)) / (yj - yi) + xi) c = !c; } return c; };
const GEO_RIDGE = 56; // how high (world units, ~2.2 m) blocked cells rise as rocky ridges
const GEO = { idx: fetch('geo/index.json?v=1').then((r) => (r.ok ? r.json() : [])).then((l) => new Set(l)).catch(() => new Set()), chunks: new Map(),
  on: false, busy: false, gx: 0, gy: 0, bz: 0, ox: 0, oy: 0, minZ: 0, groundY: 0, group: new THREE.Group(), walls: null };
scene.add(GEO.group);
function geoChunk(rx, ry, cx, cy) {
  const key = `${rx}_${ry}/${cx}_${cy}`;
  if (!GEO.chunks.has(key)) {
    GEO.chunks.set(key, GEO.idx.then((idx) => (idx.has(`${rx}_${ry}`) ? fetch(`geo/${key}.gz`) : null))
      .then((r) => (r && r.ok ? new Response(r.body.pipeThrough(new DecompressionStream('gzip'))).arrayBuffer() : null))
      .then((ab) => (ab ? parseGeoChunk(new DataView(ab)) : null)).catch(() => null));
    if (GEO.chunks.size > 24) GEO.chunks.delete(GEO.chunks.keys().next().value);
  }
  return GEO.chunks.get(key);
}
// -> { off: cell -> index of its first layer, cnt: layers per cell, raw: layer words }, cell = ly * 256 + lx
function parseGeoChunk(dv) {
  const off = new Uint32Array(65536), cnt = new Uint8Array(65536); const raw = []; let p = 0;
  for (let bx = 0; bx < 32; bx++) for (let by = 0; by < 32; by++) {
    const t = dv.getUint8(p++);
    for (let c = 0; c < 64; c++) {
      const cell = (by * 8 + (c & 7)) * 256 + bx * 8 + (c >> 3);
      off[cell] = raw.length;
      if (t === 0) { if (c === 0) raw.push(((dv.getInt16(p, true) << 1) & 0xfff0) | 15); else off[cell] = off[(by * 8) * 256 + bx * 8]; cnt[cell] = 1; }
      else if (t === 1) { raw.push(dv.getInt16(p, true)); p += 2; cnt[cell] = 1; }
      else { const n = dv.getUint8(p++); cnt[cell] = n; for (let l = 0; l < n; l++) { raw.push(dv.getInt16(p, true)); p += 2; } }
    }
    if (t === 0) p += 2;
  }
  return { off, cnt, raw: Int16Array.from(raw) };
}
const geoH = (w) => (w >> 4) * 8; // layer word -> height
async function buildGeo(wx, wy, wz, navOnly) {
  const sceneTerrain = TM.terrain;
  const gx0 = Math.floor((wx + 655360) / 16) - GEO_N / 2, gy0 = Math.floor((wy + 589824) / 16) - GEO_N / 2;
  const need = new Map();
  for (const gx of [gx0, gx0 + GEO_N - 1]) for (const gy of [gy0, gy0 + GEO_N - 1]) { const k = [gx >> 11, gy >> 11, (gx >> 8) & 7, (gy >> 8) & 7]; need.set(k.join(), k); }
  const loaded = new Map(); await Promise.all([...need].map(async ([k, a]) => loaded.set(k, await geoChunk(...a))));
  if (![...loaded.values()].some(Boolean)) return null;
  // Rift already has an authored floor. Its geodata is needed for movement
  // targets, but building an invisible terrain mesh can stall the main thread.
  if (navOnly) return { navChunks: loaded, bz: wz };
  const N = GEO_N, z = new Float32Array(N * N), w = new Uint8Array(N * N), has = new Uint8Array(N * N);
  const pickLayer = (i, j, hint, requiredExit = 0, maxStep = Infinity) => {
    const gx = gx0 + i, gy = gy0 + j; const ch = loaded.get([gx >> 11, gy >> 11, (gx >> 8) & 7, (gy >> 8) & 7].join()); if (!ch) return;
    const cell = (gy & 255) * 256 + (gx & 255); const o = ch.off[cell]; let best = null, bd = Infinity;
    for (let l = 0; l < ch.cnt[cell]; l++) {
      const word = ch.raw[o + l], d = Math.abs(geoH(word) - hint);
      if ((!requiredExit || (word & requiredExit)) && d <= maxStep && d < bd) { bd = d; best = word; }
    }
    if (best === null) return false;
    const k = j * N + i; z[k] = geoH(best); w[k] = best & 15; has[k] = 1;
    return true;
  };
  // Walk outwards from the hero so every cell follows the floor of its neighbour nearer to the hero (bridges, caves, houses).
  const c = N / 2;
  pickLayer(c, c, wz);
  for (let r = 1; r < c; r++) for (let j = c - r; j <= c + r; j++) for (let i = c - r; i <= c + r; i++) {
    if (Math.max(Math.abs(i - c), Math.abs(j - c)) !== r) continue;
    const ni = i - Math.sign(i - c), nj = j - Math.sign(j - c); const nk = nj * N + ni;
    pickLayer(i, j, has[nk] ? z[nk] : wz);
  }
  // Relief: heights lightly smoothed (geodata steps by 8 units) without melting cliffs; cells one cannot walk through
  // (walls, fences, rocks) rise as rocky ridges instead of thin vertical slabs.
  const hz = new Float32Array(N * N), blk = new Float32Array(N * N);
  const blur = (src, pass, ok) => { let a = src; for (let r = 0; r < pass; r++) { const b = new Float32Array(N * N);
    for (let j = 0; j < N; j++) for (let i = 0; i < N; i++) { const k = j * N + i; let s2 = a[k] * 2, c2 = 2;
      for (const [di, dj] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) { const ii = i + di, jj = j + dj; if (ii < 0 || jj < 0 || ii >= N || jj >= N) continue; const q = jj * N + ii; if (ok && !ok(k, q)) continue; s2 += a[q]; c2++; }
      b[k] = s2 / c2; } a = b; } return a; };
  // Towns (server peace / town zones): paved streets, houses where geodata rises well above the street, stone fences.
  const ox = gx0 * 16 - 655360 + 8, oy = gy0 * 16 - 589824 + 8;
  const town = new Uint8Array(N * N); const votes = {};
  for (const [z0, z1, p, st = 'gludio'] of await TOWNS) {
    if (wz < z0 - 1500 || wz > z1 + 1500) continue;
    let ax = Infinity, ay = Infinity, bx = -Infinity, by = -Infinity; for (let q = 0; q < p.length; q += 2) { ax = Math.min(ax, p[q]); bx = Math.max(bx, p[q]); ay = Math.min(ay, p[q + 1]); by = Math.max(by, p[q + 1]); }
    if (bx < ox - 400 || ax > ox + N * 16 + 400 || by < oy - 400 || ay > oy + N * 16 + 400) continue;
    for (let j = 0; j < N; j++) for (let i = 0; i < N; i++) { const x = ox + i * 16, y = oy + j * 16; if (x >= ax - 300 && x <= bx + 300 && y >= ay - 300 && y <= by + 300 && !town[j * N + i] && (inPoly(x, y, p) || inPoly(x + 300, y, p) || inPoly(x - 300, y, p) || inPoly(x, y + 300, p) || inPoly(x, y - 300, p))) { town[j * N + i] = 1; votes[st] = (votes[st] || 0) + 1; } }
  }
  const hasTown = town.some((v) => v);
  // where the client's own buildings are baked in, the ground only fills the gaps: just under their floors, with holes in houses
  const inReal = new Uint8Array(N * N); const reals = (await REAL).filter((t) => realAt([t], ox + N * 8, oy + N * 8, N * 8, wz));
  const giran = new Uint8Array(N * N);
  for (const t of reals) for (let j = 0; j < N; j++) for (let i = 0; i < N; i++) if (realAt([t], ox + i * 16, oy + j * 16, 0, wz)) {
    const cell = j * N + i;
    inReal[cell] = 1;
    if (t.n === 'giran') giran[cell] = 1;
  }
  const hasBakedTown = reals.some(({ n }) => n !== 'rift' && n !== 'giran');
  const connected = new Uint8Array(N * N);
  const center = c * N + c;
  if (hasBakedTown && inReal[center] && w[center]) {
    // A diagonal height sample can jump onto a roof or into a cellar.
    // Follow the geodata exits to keep the floor beneath the character.
    const steps = [[1, 0, 1, 2], [-1, 0, 2, 1], [0, 1, 4, 8], [0, -1, 8, 4]];
    const queue = [center];
    connected[center] = 1;
    for (let head = 0; head < queue.length; head++) {
      const k = queue[head], i = k % N, j = (k / N) | 0;
      for (const [di, dj, exit, entry] of steps) {
        if (!(w[k] & exit)) continue;
        const x = i + di, y = j + dj, next = y * N + x;
        if (x < 0 || x >= N || y < 0 || y >= N || connected[next] || !inReal[next]) continue;
        if (!pickLayer(x, y, z[k], entry, 48)) continue;
        connected[next] = 1;
        queue.push(next);
      }
    }
  }
  for (let k = 0; k < N * N; k++) { hz[k] = has[k] ? Math.min(z[k], wz + 320) : wz; blk[k] = has[k] && w[k] !== 15 ? 1 : 0; }
  const ts = townStyle(Object.entries(votes).sort((a, b) => b[1] - a[1])[0]?.[0] || 'gludio'); // the town this chunk mostly covers
  const raw = new Float32Array(N * N); for (let k = 0; k < N * N; k++) raw[k] = has[k] ? Math.min(z[k], wz + 900) : wz;
  // street level = lowest walkable ground around (separable min filter), a house = a cell standing 4.5 m+ above it
  const street = new Float32Array(N * N), house = new Uint8Array(N * N);
  if (hasTown || reals.length) {
    const R = 22, tmpm = new Float32Array(N * N);
    for (let j = 0; j < N; j++) for (let i = 0; i < N; i++) { let m = Infinity; for (let d = -R; d <= R; d++) { const ii = i + d; if (ii < 0 || ii >= N) continue; const q = j * N + ii; if (has[q] && raw[q] < m) m = raw[q]; } tmpm[j * N + i] = m; }
    for (let j = 0; j < N; j++) for (let i = 0; i < N; i++) { let m = Infinity; for (let d = -R; d <= R; d++) { const jj = j + d; if (jj < 0 || jj >= N) continue; const v = tmpm[jj * N + i]; if (v < m) m = v; } street[j * N + i] = m === Infinity ? raw[j * N + i] : m; }
    for (let k = 0; k < N * N; k++) {
      if (!has[k]) continue;
      if (inReal[k]) {
        if (!connected[k] && (raw[k] - street[k] > 24 && (w[k] !== 15 || !town[k]) || hasBakedTown && (raw[k] > wz + 120 || raw[k] < wz - 120))) has[k] = 0;
      } else if (town[k] && raw[k] - street[k] > 110) {
        house[k] = 1;
        raw[k] = Math.min(raw[k], street[k] + 280);
        hz[k] = Math.min(hz[k], street[k] + 20);
        blk[k] = 0;
      }
    }
    for (let k = 0; k < N * N; k++) if (town[k]) blk[k] = 0;
  }
  const sh = blur(hz, 2, (k, q) => has[k] && has[q] && Math.abs(hz[k] - hz[q]) < 40);
  for (let k = 0; k < N * N; k++) if (inReal[k]) { sh[k] = giran[k] ? hz[k] - 12 : sh[k] - 4; blk[k] = 0; }
  // stairs and ramps: the baked meshes have the real steps, so the geodata slope under them is dropped (it only shows through as crooked ground)
  const slope = new Uint8Array(N * N);
  for (let j = 1; j < N - 1; j++) for (let i = 1; i < N - 1; i++) { const k = j * N + i; if (!giran[k] || !has[k]) continue; let d = 0; for (const q of [k + 1, k - 1, k + N, k - N]) if (has[q]) d = Math.max(d, Math.abs(hz[q] - hz[k])); if (d >= 6 && d < 120) slope[k] = 1; }
  const lowest = sh.slice();
  for (let j = 3; j < N - 3; j++) for (let i = 3; i < N - 3; i++) { const k = j * N + i; if (!slope[k]) continue; let m = Infinity; for (let dj = -3; dj <= 3; dj++) for (let di = -3; di <= 3; di++) { const q = k + dj * N + di; if (has[q] && !slope[q]) m = Math.min(m, lowest[q]); } if (m < Infinity) { sh[k] = m - 12; blk[k] = 0; } else has[k] = 0; }
  if (reals.some((town) => town.n === 'giran')) {
    // The navigation cells sit above some of the original stone treads.
    // Retain their heights for movement and keep the render mesh below the stone.
    for (let j = 0; j < N; j++) for (let i = 0; i < N; i++) {
      const k = j * N + i;
      if (!has[k] || !inReal[k]) continue;
      const x = ox + i * 16, y = oy + j * 16;
      const floor = giranPlazaFloor(x, y, wz) ?? giranPlazaFloor(x, y, z[k]);
      if (floor !== null) sh[k] = Math.min(sh[k], floor - 12);
    }
  }
  // Close holes left when obstacle tops are removed from the town render mesh.
  // Keep navigation on the original cells, which are read from navChunks.
  const fillTown = new Uint8Array(N * N);
  if (hasBakedTown) {
    // Extend the nearest existing height into voids. Using the lowest street
    // in a broad radius creates moats beside walls and on stepped terrain.
    const queue = new Int32Array(N * N);
    let head = 0, tail = 0;
    for (let k = 0; k < N * N; k++) if (has[k]) queue[tail++] = k;
    while (head < tail) {
      const k = queue[head++];
      const i = k % N;
      for (const near of [i > 0 ? k - 1 : -1, i + 1 < N ? k + 1 : -1, k - N, k + N]) {
        if (near < 0 || near >= N * N || !inReal[near] || giran[near] || has[near] || fillTown[near]) continue;
        fillTown[near] = 1;
        sh[near] = sh[k];
        blk[near] = 0;
        queue[tail++] = near;
      }
    }
  }
  if (sceneTerrain) {
    const [left, bottom, right, top] = sceneTerrain.bounds;
    for (let j = 0; j < N; j++) for (let i = 0; i < N; i++) {
      const x = ox + i * 16, y = oy + j * 16;
      if (x > left + 16 && x < right - 16 && y > bottom + 16 && y < top - 16) continue;
      const k = j * N + i;
      const floor = townEdgeAt(sceneTerrain, x, y, has[k] || fillTown[k] ? sh[k] : null);
      if (floor === null) continue;
      sh[k] = floor;
      blk[k] = 0;
      if (!has[k]) fillTown[k] = 1;
    }
  }
  const rock = blur(blk, 3);
  const townSoft = hasTown ? blur(Float32Array.from(town), 3) : null;
  const pos = new Float32Array(N * N * 3), ar = new Float32Array(N * N), at = new Float32Array(N * N); let minZ = Infinity;
  for (let j = 0; j < N; j++) for (let i = 0; i < N; i++) {
    const k = j * N + i; const r = Math.min(1, rock[k] * 1.8);
    pos[k * 3] = i * 16 * K; pos[k * 3 + 1] = has[k] || fillTown[k] ? (sh[k] + r * GEO_RIDGE - wz) * K : -50; pos[k * 3 + 2] = j * 16 * K; ar[k] = r; at[k] = inReal[k] ? 1 : townSoft ? Math.min(1, townSoft[k] * 1.5) : 0;
    if (has[k]) minZ = Math.min(minZ, sh[k]);
  }
  const idx = [], fillIdx = [];
  for (let j = 0; j < N - 1; j++) for (let i = 0; i < N - 1; i++) {
    const a = j * N + i, b = a + 1, d = a + N, e = d + 1;
    if (!(has[a] || fillTown[a]) || !(has[b] || fillTown[b]) || !(has[d] || fillTown[d]) || !(has[e] || fillTown[e])) continue;
    const fill = fillTown[a] || fillTown[b] || fillTown[d] || fillTown[e];
    const heights = fill ? sh : hz;
    if (Math.max(heights[a], heights[b], heights[d], heights[e]) - Math.min(heights[a], heights[b], heights[d], heights[e]) > 900) continue; // another floor, not a slope
    (fill ? fillIdx : idx).push(a, d, b, b, d, e);
  }
  const g = new THREE.BufferGeometry(); g.setAttribute('position', new THREE.BufferAttribute(pos, 3)); g.setAttribute('aRock', new THREE.BufferAttribute(ar, 1)); g.setAttribute('aTown', new THREE.BufferAttribute(at, 1));
  g.setIndex(fillIdx.length ? idx.concat(fillIdx) : idx);
  g.computeVertexNormals();
  let fill;
  if (fillIdx.length) {
    g.setIndex(idx);
    fill = new THREE.BufferGeometry();
    for (const [key, attribute] of Object.entries(g.attributes)) fill.setAttribute(key, attribute);
    fill.setIndex(fillIdx);
  }
  // houses: tiled roofs on top, plastered walls with windows down to the street; fences on blocked town edges
  const extra = [];
  if (hasTown) {
    const H = (v) => (v - wz) * K;
    const mk = () => ({ p: [], uv: [] });
    const walls = mk(), roofs = mk(), fences = mk();
    const quadV = (o, x0, y0, x1, y1, zb, zt, T) => { // vertical wall between world points (x0,y0)-(x1,y1), z from zb to zt
      const a = [(x0 - ox) * K, H(zb), (y0 - oy) * K], b = [(x1 - ox) * K, H(zb), (y1 - oy) * K], c = [(x1 - ox) * K, H(zt), (y1 - oy) * K], d = [(x0 - ox) * K, H(zt), (y0 - oy) * K];
      o.p.push(...a, ...b, ...c, ...a, ...c, ...d);
      const u0 = (x0 + y0) * K / T, u1 = (x1 + y1) * K / T, v0 = zb * K / T, v1 = zt * K / T;
      o.uv.push(u0, v0, u1, v0, u1, v1, u0, v0, u1, v1, u0, v1);
    };
    for (let j = 0; j < N; j++) for (let i = 0; i < N; i++) {
      const k = j * N + i; const x = ox + i * 16, y = oy + j * 16;
      if (inReal[k]) continue;
      if (house[k]) {
        const t = H(raw[k]), x0 = (x - 8 - ox) * K, x1 = (x + 8 - ox) * K, y0 = (y - 8 - oy) * K, y1 = (y + 8 - oy) * K;
        roofs.p.push(x0, t, y0, x1, t, y0, x1, t, y1, x0, t, y0, x1, t, y1, x0, t, y1);
        const T = 3; roofs.uv.push((x - 8) * K / T, (y - 8) * K / T, (x + 8) * K / T, (y - 8) * K / T, (x + 8) * K / T, (y + 8) * K / T, (x - 8) * K / T, (y - 8) * K / T, (x + 8) * K / T, (y + 8) * K / T, (x - 8) * K / T, (y + 8) * K / T);
      }
      for (const [di, dj] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) {
        const ii = i + di, jj = j + dj; if (ii < 0 || jj < 0 || ii >= N || jj >= N) continue; const q = jj * N + ii;
        const ex0 = di ? x + di * 8 : x - 8, ex1 = di ? x + di * 8 : x + 8, ey0 = dj ? y + dj * 8 : y - 8, ey1 = dj ? y + dj * 8 : y + 8;
        if (house[k]) { const zb = house[q] ? raw[q] : hz[q]; if (raw[k] - zb > 8) quadV(walls, ex0, ey0, ex1, ey1, zb - 10, raw[k], 4); }
        else if (town[k] && has[q] && !house[q] && (di > 0 || dj > 0)) {
          const out = di > 0 ? 1 : 4, back = di > 0 ? 2 : 8;
          if (!((w[k] & out) && (w[q] & back))) { const zb = Math.min(hz[k], hz[q]); quadV(fences, ex0, ey0, ex1, ey1, zb - 10, Math.max(hz[k], hz[q]) + 60, 2.5); }
        }
      }
    }
    for (const [o, m] of [[walls, ts.wall], [roofs, ts.roof], [fences, ts.fence]]) {
      if (!o.p.length) continue; const gg = new THREE.BufferGeometry();
      gg.setAttribute('position', new THREE.Float32BufferAttribute(o.p, 3)); gg.setAttribute('uv', new THREE.Float32BufferAttribute(o.uv, 2)); gg.computeVertexNormals(); extra.push([gg, m]);
    }
  }
  const sampleGround = sceneTerrain ? (x, y) => {
    const gx = (x - ox) / 16, gy = (y - oy) / 16;
    const i = Math.floor(gx), j = Math.floor(gy);
    if (i < 0 || j < 0 || i >= N - 1 || j >= N - 1) return null;
    const a = j * N + i, b = a + 1, c = a + N, d = c + 1;
    if (!(has[a] || fillTown[a]) || !(has[b] || fillTown[b]) || !(has[c] || fillTown[c]) || !(has[d] || fillTown[d])) return null;
    const u = gx - i, v = gy - j;
    const h = u + v <= 1
      ? (1 - u - v) * pos[a * 3 + 1] + u * pos[b * 3 + 1] + v * pos[c * 3 + 1]
      : (1 - v) * pos[b * 3 + 1] + (1 - u) * pos[c * 3 + 1] + (u + v - 1) * pos[d * 3 + 1];
    return wz + h / K;
  } : null;
  return { g, fill, extra, sceneTerrain, sampleGround, navChunks: loaded, real: reals.length > 0, pave: reals.length && reals[0].pave ? realPave(reals[0].pave) : ts.pave, ptint: reals.length ? reals[0].ptint : null, gx0, gy0, ox, oy, bz: wz, minZ };
}
function geoUpdate(self) {
  if (self.x == null || self.z == null) return;
  const gx = Math.floor((self.x + 655360) / 16), gy = Math.floor((self.y + 589824) / 16);
  const navOnly = Boolean(TM.rift && TM.entry && realAt([TM.entry], self.x, self.y, 0, self.z));
  if (GEO.busy || (GEO.built && GEO.navOnly === navOnly && GEO.sceneTerrain === TM.terrain
    && Math.max(Math.abs(gx - GEO.gx), Math.abs(gy - GEO.gy)) < 40 && Math.abs(self.z - GEO.bz) < 300)) return;
  GEO.busy = true;
  const sceneTerrain = TM.terrain;
  buildGeo(self.x, self.y, self.z, navOnly).then((r) => {
    GEO.built = true; GEO.gx = gx; GEO.gy = gy; GEO.navOnly = navOnly;
    GEO.walls?.dispose(); GEO.walls = null;
    for (const o of [...GEO.group.children]) { GEO.group.remove(o); o.geometry.dispose(); }
    GEO.surface = null; GEO.fill = null;
    if (!r) { GEO.on = false; return; }
    if (navOnly) {
      Object.assign(GEO, { bz: r.bz, navChunks: r.navChunks, sceneTerrain, real: false, on: true });
      return;
    }
    GEO.real = r.real; GEO.paveTex = r.real ? r.pave : null; GEO.paveTint = r.ptint || [1, 1, 1]; terrU.tPave.value = r.pave; terrU.uPaveTint.value.set(...(r.ptint || [1, 1, 1]));
    GEO.surface = new THREE.Mesh(r.g, groundMat); GEO.group.add(GEO.surface);
    GEO.fill = r.fill ? new THREE.Mesh(r.fill, groundMat) : null;
    if (GEO.fill) GEO.group.add(GEO.fill);
    const walls = [];
    for (const [geometry, material] of r.extra) {
      const mesh = new THREE.Mesh(geometry, material);
      GEO.group.add(mesh);
      walls.push(mesh);
    }
    GEO.walls = createWallFader(walls, { includeOverhead: true });
    Object.assign(GEO, { ox: r.ox, oy: r.oy, bz: r.bz, minZ: r.minZ, navChunks: r.navChunks, sceneTerrain: r.sceneTerrain, sampleGround: r.sampleGround });
    GEO.on = true;
  }).finally(() => {
    GEO.busy = false;
    if (sceneTerrain !== TM.terrain && selfWorld3) geoUpdate(selfWorld3);
  });
}
function navigationHeight(x, y, floorZ, actorOffset) {
  if (!GEO.on || !GEO.navChunks) return null;
  const gx = Math.floor((x + 655360) / 16), gy = Math.floor((y + 589824) / 16);
  const ch = GEO.navChunks.get([gx >> 11, gy >> 11, (gx >> 8) & 7, (gy >> 8) & 7].join());
  if (!ch) return null;
  const cell = (gy & 255) * 256 + (gx & 255);
  const offset = ch.off[cell], hint = floorZ + actorOffset;
  let best = null, distance = Infinity;
  for (let l = 0; l < ch.cnt[cell]; l++) {
    const word = ch.raw[offset + l], height = geoH(word);
    const d = Math.abs(height - hint);
    if (!(word & 15) || Math.abs(height - floorZ) > 80 || d >= distance) continue;
    best = height;
    distance = d;
  }
  return best;
}
let selfWorld3 = null;
// The scene is centred on the hero, and everything glides to its new place after each radar update. The ground, its
// textures and the geodata relief follow this smoothed hero position, the same way, so nothing slides under the feet.
let selfSmooth = null;
let indoorLight = null;
function setBattleLighting(lighting) {
  if (indoorLight === lighting) return;
  indoorLight = lighting;
  if (lighting) {
    sky.color.setRGB(...lighting.ambient);
    sky.groundColor.copy(sky.color).multiplyScalar(0.75);
    scene.background.copy(sky.color).multiplyScalar(0.045);
    // indoors the outdoor grey-blue haze washed every mob a few rooms away to grey: fade into the dark instead, and later
    scene.fog.color.copy(scene.background); scene.fog.near = 50; scene.fog.far = 120;
  } else {
    sky.color.setHex(0xdfe7ff);
    sky.groundColor.setHex(0x4a3c2a);
    scene.background.setHex(0x7d8fa8);
    scene.fog.color.setHex(0x7d8fa8); scene.fog.near = 32; scene.fog.far = 85;
  }
  // Rift geometry uses baked illumination on unlit materials. Keep a softer
  // key and rim on the animated models so their diffuse maps remain readable.
  sky.intensity = lighting ? 3.4 : 2.1;
  sun.intensity = lighting ? 1.7 : 3;
  rim.intensity = lighting ? 0.85 : 1.6;
  const far = lighting ? 130 : 95;
  if (camera.far !== far) {
    camera.far = far;
    camera.updateProjectionMatrix();
  }
}
function smoothSelf(w) {
  if (!selfWorld3 || selfWorld3.z == null) return;
  const active = TM.entry && realAt([TM.entry], w.x, w.y, 0, w.z);
  setBattleLighting(active?.n === 'rift' ? TM.lighting : null);
  terrU.uTrimTownSlopes.value = active?.n === 'giran' ? 1 : 0;
  TM.flat = active?.flat ?? null;
  TM.useBakedFloor = TM.flat != null || !!active?.noground;
  GEO.group.visible = !TM.useBakedFloor;
  const plazaZ = active?.n === 'giran' && TM.plaza ? giranPlazaFloor(w.x, w.y, w.z) : null;
  if (active?.n === 'rift') TM.rift?.update(w.x, w.y, performance.now());
  const riftZ = active?.n === 'rift' ? TM.rift?.floorFor(w) : null;
  const authoredZ = TM.floorAt ? townActorFloor(w.x, w.y, w.z) : null;
  selfSmooth = { x: w.x, y: w.y, z: riftZ ?? authoredZ ?? TM.flat ?? plazaZ ?? w.z };
  terrU.uSelf.value.set(selfSmooth.x, selfSmooth.y);
  if (TM.o) TM.group.position.set((TM.o[0] - selfSmooth.x) * K, (TM.o[2] + (TM.entry.dz || 0) - selfSmooth.z) * K, (TM.o[1] - selfSmooth.y) * K);
  if (GEO.on && !GEO.navOnly) { GEO.group.position.set((GEO.ox - selfSmooth.x) * K, (GEO.bz - selfSmooth.z) * K, (GEO.oy - selfSmooth.y) * K); GEO.groundY = (GEO.minZ - selfSmooth.z) * K - 0.4; }
}

const loader = new GLTFLoader().setMeshoptDecoder(MeshoptDecoder);
const texLoader = new THREE.TextureLoader();
const gltfCache = new Map(); const texCache = new Map();
const gltfQueue = [];
let gltfActive = 0;
function loadQueuedGltf() {
  if (gltfActive >= 4 || !gltfQueue.length) return;
  const { url, resolve } = gltfQueue.shift();
  gltfActive++;
  const finish = (model) => {
    if (!model) gltfCache.delete(url);
    resolve(model);
    gltfActive--;
    loadQueuedGltf();
  };
  loader.load(url, finish, undefined, () => finish(null));
}
function loadGltf(url) {
  if (!url) return Promise.resolve(null);
  if (!gltfCache.has(url)) {
    gltfCache.set(url, new Promise((resolve) => gltfQueue.push({ url, resolve })));
    loadQueuedGltf();
  }
  return gltfCache.get(url);
}
const tex = (u) => { if (!u) return null; if (!texCache.has(u)) { const t = texLoader.load(u); t.flipY = false; t.colorSpace = THREE.SRGBColorSpace; t.anisotropy = 1; texCache.set(u, t); } return texCache.get(u); };
// Model instances share texture assets. Keep the render state immutable so
// one actor's glow or alpha threshold never leaks to another.
const actorMaterials = new Map();
function mat(map, { cut = false, metal = 0.15, alpha = cut ? 0.35 : 0, raid = false, glow = 0 } = {}) {
  const tint = metal > 0.5 ? 0xe6eaf2 : 0xffffff;
  const key = [map?.id, tint, alpha, raid, glow].join(':');
  if (!actorMaterials.has(key)) {
    const material = new THREE.MeshLambertMaterial({
      map, color: tint, alphaTest: alpha, side: THREE.DoubleSide,
    });
    if (glow || raid) {
      material.emissive.set(glow || 0x3b1d6e);
      material.emissiveIntensity = glow ? 0.9 : 0.6;
      if (glow) material.emissiveMap = map;
    }
    actorMaterials.set(key, material);
  }
  return actorMaterials.get(key);
}
const jsonCache = new Map();
const getJson = (u) => { if (!jsonCache.has(u)) jsonCache.set(u, fetch(u).then((r) => (r.ok ? r.json() : null)).catch(() => null)); return jsonCache.get(u); };

const ARMOR_RE = /armor_(t\d+)_(ul|u|l|g|b)_i\d+/i;
const norm = (s) => String(s || '').toLowerCase().replace(/[^a-z0-9]/g, '');
const baseName = (n) => norm(String(n || '').split(' - ')[0].replace(/^(sealed|ancient|shadow item:)\s+/i, ''));
const icStem = (ic) => ic.replace(/_i\d+$/, '').replace(/^time_/, '');
const findByName = (list, name) => { const nm = baseName(name); if (!nm) return null; return list.find((w) => norm(w.n) === nm) || list.find((w) => norm(w.n) && nm.startsWith(norm(w.n))) || null; };
function findItem(list, it) {
  if (!it) return null; const ic = String(it.i || '').toLowerCase();
  return list.find((w) => w.ic && w.ic === ic) || list.find((w) => norm(w.n) === baseName(it.n)) || (ic && list.find((w) => w.ic && icStem(w.ic) === icStem(ic))) || findByName(list, it.n);
}
const RACE = { HUMAN: (m) => (m ? 'Magic' : 'Fighter'), ELF: () => 'Elf', DARK_ELF: () => 'DarkElf', ORC: (m) => (m ? 'Shaman' : 'Orc'), DWARF: () => 'Dwarf' };
function enchantColor(lv) { return lv >= 16 ? 0xff2a1a : lv >= 13 ? 0xd946ef : lv >= 10 ? 0x6366f1 : lv >= 7 ? 0x22c3ff : lv >= 4 ? 0xdbeafe : 0; }

function completeRunLoop(clip) {
  if (!clip) return clip;
  const duration = nativeRunLengths[clip.name.toLowerCase()];
  if (!(duration > clip.duration)) return clip;
  const tracks = clip.tracks.map((source) => {
    const track = source.clone();
    if (track.times.length < 2) return track;
    const size = track.getValueSize();
    const times = Array.from(track.times), values = Array.from(track.values);
    // The export ends at the last key. Use the full UKX period to return to the first pose.
    if (times.at(-1) < clip.duration) {
      times.push(clip.duration);
      values.push(...values.slice(-size));
    }
    times.push(duration);
    values.push(...values.slice(0, size));
    track.times = new Float32Array(times);
    track.values = new Float32Array(values);
    return track;
  });
  return new THREE.AnimationClip(clip.name, duration, tracks);
}

function measureRun(clip, mixers, root, boots, bones) {
  const left = bones.get('bip01ltoe0'), right = bones.get('bip01rtoe0');
  if (!clip?.duration || !left || !right || !boots) return null;
  const steps = 24;
  const sampled = [];
  const box = new THREE.Box3(), leftToe = new THREE.Vector3(), rightToe = new THREE.Vector3();
  const actions = mixers.map((mixer) => mixer.clipAction(clip).play());
  for (let i = 0; i < steps; i++) {
    const time = i * clip.duration / steps;
    actions.forEach((action) => { action.time = time; });
    mixers.forEach((mixer) => mixer.update(0));
    root.updateMatrixWorld(true);
    leftToe.setFromMatrixPosition(left.matrixWorld);
    rightToe.setFromMatrixPosition(right.matrixWorld);
    sampled.push({ sole: box.setFromObject(boots, true).min.y, left: leftToe.clone(), right: rightToe.clone() });
  }
  actions.forEach((action) => action.stop());

  const soleMin = Math.min(...sampled.map((frame) => frame.sole));
  if (!Number.isFinite(soleMin)) return null;
  const toeMin = Math.min(...sampled.map(({ left, right }) => Math.min(left.y, right.y)));
  const contactSpeeds = [];
  for (let i = 0; i < steps; i++) {
    const before = sampled[i], after = sampled[(i + 1) % steps];
    for (const foot of ['left', 'right']) {
      const a = before[foot], b = after[foot];
      if ((a.y + b.y) / 2 > toeMin + 0.14 || a.z <= b.z) continue;
      contactSpeeds.push((a.z - b.z) * steps / clip.duration);
    }
  }
  if (contactSpeeds.length < 3) return null;
  contactSpeeds.sort((a, b) => a - b);
  const speed = contactSpeeds[Math.floor(contactSpeeds.length / 2)];
  if (speed < 1) return null;
  // Keep the original vertical root motion above a fixed contact plane.
  return { speed, groundOffset: -soleMin };
}

// Builds a skinned L2 character from a radar look {r,f,m,c,l,g,b,w,s}. Returns null when the assets are missing.
async function buildChar(lk) {
  const id = (lk.f ? 'F' : 'M') + ((RACE[lk.r] || RACE.HUMAN)(!!lk.m));
  const [ch, items] = await Promise.all([getJson(`chars/${id}.json`), getJson('items.json?v=2')]);
  if (!ch) return null;
  const want = {};
  const take = (it, keys) => { const m = it && ARMOR_RE.exec(String(it.i || '')); if (!m) return; const p = m[2].toLowerCase(); (p === 'ul' ? ['u', 'l'] : [p]).filter((k) => keys.includes(k)).forEach((k) => { want[k] = m[1].toLowerCase(); }); };
  take(lk.c, ['u', 'l']); take(lk.l, ['l']); take(lk.g, ['g']); take(lk.b, ['b']);
  const ng = Object.keys(ch.sets).filter((t) => ch.sets[t].g === 'NG').sort((a, b) => parseInt(a.slice(1), 10) - parseInt(b.slice(1), 10));
  const fb = ng[0] || Object.keys(ch.sets)[0];
  const parts = {};
  const full = !!(lk.c && /_ul_i\d+/i.test(String(lk.c.i || '')));
  for (const k of ['u', 'l', 'g', 'b']) { let t = want[k]; if (k === 'l' && full && t && ch.sets[t] && ch.sets[t].p.u && !ch.sets[t].p.l) continue; if (!t || !ch.sets[t] || !ch.sets[t].p[k]) t = fb; if (ch.sets[t] && ch.sets[t].p[k]) parts[k] = ch.sets[t].p[k]; }
  const W = (items && items.weapons) || []; const SH = (items && items.shields) || [];
  const dual = lk.w && String(lk.w.n || '').includes('*') ? lk.w.n.split('*') : null;
  let wpn = dual ? findByName(W, dual[0]) : findItem(W, lk.w);
  const wpnL = dual ? (findByName(W, dual[1]) || wpn) : null;
  if (dual && wpn) wpn = { ...wpn, grip: 'dual', bone: 'Weapon_R_Bone' };
  const twoHand = wpn && ['2hs', 'pole', 'bow', 'bowgun', 'fist', 'dual'].includes(wpn.grip);
  const shd = !twoHand ? findItem(SH, lk.s) : null;
  const offHand = wpnL || (wpn && wpn.grip === 'fist' ? wpn : null);
  const order = ['u', 'l', 'b', 'g'].filter((k) => parts[k]);
  const firstAnimations = loadGltf(`anims/combat-v1/${id.toLowerCase()}.glb?v=2`)
    .then((asset) => asset || loadGltf(ch.anim && ch.anim + '?v=2'));
  const [armorG, faceG, hairG, hairAG, wpnG, wpnLG, shdG, animG] = await Promise.all([
    Promise.all(order.map((k) => loadGltf(parts[k][0]))), loadGltf(ch.face), loadGltf(ch.hair), ch.hairTexA ? loadGltf(ch.hairA) : null,
    loadGltf(wpn && wpn.m), loadGltf(offHand && offHand.m), loadGltf(shd && shd.m), firstAnimations,
  ]);
  const body = new THREE.Group(); const skins = [];
  let boots;
  order.forEach((k, i) => {
    const g = armorG[i]; if (!g) return;
    const sc = SkeletonUtils.clone(g.scene); const [, t, t2] = parts[k];
    const m1 = mat(tex(t), { cut: /_ori\./.test(t || '') }); const m2 = t2 && t2 !== '__HIDE__' ? mat(tex(t2), { cut: true }) : null;
    sc.traverse((o) => { if (!o.isMesh) return; const second = /_[12]$/.test((o.material && o.material.name) || ''); if (second && t2 === '__HIDE__') { o.visible = false; return; } o.material = second && m2 ? m2 : m1; o.frustumCulled = false; });
    body.add(sc); skins.push(sc);
    if (k === 'b') boots = sc;
  });
  if (!skins.length) return null;
  const heads = [[faceG, ch.faceTex, false], [hairG, ch.hairTex, true], [hairAG, ch.hairTexA, true]].filter(([g]) => g).map(([g, t, h]) => {
    const sc = SkeletonUtils.clone(g.scene); const m = mat(tex(t), { cut: h }); sc.traverse((o) => { if (o.isMesh) { o.material = m; o.frustumCulled = false; } }); body.add(sc); return sc;
  });
  const box = new THREE.Box3().setFromObject(body);
  body.scale.setScalar(1.9 / Math.max(box.getSize(new THREE.Vector3()).y, 0.01));
  body.updateMatrixWorld(true);
  const upper = skins[0];
  const headBone = upper.getObjectByName('Bip01_head');
  if (headBone) for (const sc of heads) { sc.traverse((o) => { if (o !== sc && o.name) o.name = '__head_' + o.name; }); headBone.attach(sc); }
  const b2 = new THREE.Box3().setFromObject(body); const c2 = b2.getCenter(new THREE.Vector3());
  body.position.set(-c2.x, -b2.min.y, -c2.z);
  const ec = enchantColor((lk.w && lk.w.e) || 0);
  const attach = (g, item, boneName, metal) => {
    if (!g || !item) return null;
    const sc = SkeletonUtils.clone(g.scene); const m = mat(tex(item.t), { cut: true, metal, rough: 0.38, glow: metal > 0.55 ? ec : 0 });
    sc.traverse((o) => { if (o.isMesh) { o.material = m; o.frustumCulled = false; } });
    const bone = upper.getObjectByName(boneName) || upper.getObjectByName('Weapon_R_Bone'); if (bone) bone.add(sc); return sc;
  };
  if (wpnG) attach(wpnG, wpn, wpn.bone, 0.62);
  if (wpnLG) { const sc = attach(wpnLG, offHand, 'Weapon_L_Bone', 0.62); if (sc && wpn.grip === 'fist') sc.rotation.z = Math.PI; }
  if (shdG) attach(shdG, shd, shd.bone || 'Shield_L_Bone', 0.56);
  const root = new THREE.Group();
  const stancePivot = new THREE.Group();
  stancePivot.add(body);
  root.add(stancePivot);
  const clips = (animG && animG.animations) || [];
  const grip = (wpn && (wpn.grip === 'fist' ? 'hand' : wpn.grip)) || 'hand';
  const pick = (re) => clips.find((x) => re.test(x.name)) || null;
  const weaponClip = (p) => pick(new RegExp(`^${p}_${grip}_`, 'i'));
  const g1 = (p) => weaponClip(p) || pick(new RegExp(`^${p}_1hs_`, 'i'));
  const anims = {
    idle: (shd && pick(/^wait_shield_/i)) || g1('wait'), fight: g1('atkwait') || g1('wait'), move: completeRunLoop(g1('run')), atk: g1('atk01'),
    cast: pick(/^castmid_/i) || pick(/^magicshot_/i), long: pick(/^castlong_/i),
    short: pick(/^castshort_/i), castEnd: pick(/^castend_/i), shot: pick(/^magicshot_/i),
    selfShot: pick(/^magicnotarget_/i), throw: pick(/^magicthrow_/i),
    skill: pick(new RegExp(`^spatk0[1-5]_${grip}_`, 'i')) || (grip === 'dual_dagger' && pick(/^spatk0[1-6]_dual_/i)) || pick(/^spatk01_1hs_/i), death: pick(/^death_/i), dead: pick(/^deathwait_/i),
  };
  const swings = ['atk01', 'atk02', 'atk03'].map(weaponClip).filter(Boolean);
  for (let i = 0; i < swings.length; i++) anims[`swing_${i}`] = swings[i];
  for (const [i, glyph] of [...'STUVWX'].entries()) {
    const clip = weaponClip(`spatk0${i + 1}`);
    if (clip) anims[`skill_${glyph}`] = clip;
  }
  anims.skill_Y = weaponClip('shieldatk');
  // APawn::SetSkillAnim: M is PicItem, N SpAtk27, Z SpAtk28, MixNN three SpAtk clips in a row.
  // The self buffs (X, SpAtk06) are only exported bare-handed, and this client has no SpAtk27 dance: use the dance emote.
  anims.skill_X ??= pick(/^spatk06_hand_/i);
  anims.skill_M = pick(/^picitem_/i);
  anims.skill_N = weaponClip('spatk27') || pick(/^social_dance_/i);
  anims.skill_Z = weaponClip('spatk28');
  for (const [mix, numbers] of Object.entries(SKILL_MIX)) {
    numbers.map((n) => weaponClip(`spatk${String(n).padStart(2, '0')}`)).filter(Boolean).forEach((clip, i) => { anims[`skill_${mix}_${i}`] = clip; });
  }
  for (const clip of clips) {
    const variant = /^(castmid|castshort|magicshot)_([a-z])_/i.exec(clip.name);
    if (!variant) continue;
    const phase = { castmid: 'cast', castshort: 'short', magicshot: 'shot' }[variant[1].toLowerCase()];
    const key = `${phase}_${variant[2].toUpperCase()}`;
    anims[key] ??= clip;
  }
  // Drive every armor part from the upper body's skeleton: one mixer per character instead of four.
  const byName = new Map(), effectBones = new Map();
  upper.traverse((o) => {
    if (!o.isBone) return;
    byName.set(o.name.toLowerCase(), o);
    effectBones.set(effectBoneName(o.name), o);
  });
  const shared = [upper];
  for (const sc of skins.slice(1)) {
    let ok = true;
    sc.traverse((o) => {
      if (!o.isSkinnedMesh || !ok) return;
      const bones = o.skeleton.bones.map((b) => byName.get(b.name.toLowerCase()));
      if (bones.some((b) => !b)) { ok = false; return; }
      o.bind(new THREE.Skeleton(bones, o.skeleton.boneInverses), o.bindMatrix);
    });
    if (!ok) shared.push(sc);
    else {
      // All skin bindings now use the upper bones. Drop only bone-only subtrees.
      const unused = [];
      sc.traverse((node) => {
        if (!node.isBone || node.parent?.isBone) return;
        let pure = true;
        node.traverse((child) => { if (!child.isBone) pure = false; });
        if (pure) unused.push(node);
      });
      for (const bone of unused) bone.removeFromParent();
    }
  }
  // The animation and armor exports may spell the same bone with different case.
  // Three.js binds tracks by exact name, including the root motion on Bip01.
  const animatedNames = new Map();
  for (const track of anims.move?.tracks || []) {
    const { nodeName } = THREE.PropertyBinding.parseTrackName(track.name);
    if (nodeName) animatedNames.set(nodeName.toLowerCase(), nodeName);
  }
  for (const skin of shared) {
    skin.traverse((object) => {
      if (object.isBone) object.name = animatedNames.get(object.name.toLowerCase()) ?? object.name;
    });
  }
  const mixers = shared.map((s) => new THREE.AnimationMixer(s));
  const stanceGround = new Map();
  const idleUpright = new THREE.Quaternion();
  if (boots) {
    for (const clip of new Set([anims.idle, anims.fight])) {
      if (!clip) continue;
      const pose = mixers.map((mixer) => mixer.clipAction(clip).play());
      mixers.forEach((mixer) => mixer.update(0));
      root.updateMatrixWorld(true);
      const soles = new THREE.Box3().setFromObject(boots, true);
      if (!soles.isEmpty()) {
        if (clip === anims.idle) {
          const center = soles.getCenter(new THREE.Vector3());
          body.position.x -= center.x;
          body.position.z -= center.z;
          if (headBone) {
            // Align the relaxed pose over its footprint without altering any bone tracks.
            center.y = soles.min.y;
            const axis = headBone.getWorldPosition(new THREE.Vector3()).sub(center).normalize();
            const correction = new THREE.Quaternion().setFromUnitVectors(axis, new THREE.Vector3(0, 1, 0));
            idleUpright.rotateTowards(correction, THREE.MathUtils.degToRad(8));
            stancePivot.quaternion.copy(idleUpright);
          }
          root.updateMatrixWorld(true);
          soles.setFromObject(boots, true);
          stancePivot.quaternion.identity();
        }
        stanceGround.set(clip, -soles.min.y);
      }
      pose.forEach((action) => action.stop());
    }
  }
  const runProfile = measureRun(anims.move, mixers, root, boots, effectBones);
  // Label height from the real head position (the bind-pose box includes raised arms and weapons).
  root.updateMatrixWorld(true);
  const hp = headBone ? headBone.getWorldPosition(new THREE.Vector3()).y + 0.28 : 1.95;
  return { root, mixers, anims, effectBones, stanceGround, stancePivot, idleUpright, runProfile, swings: swings.length, height: Math.max(1.2, Math.min(2.3, hp)) };
}

// Placeholder monster until a real model exists for it: hunched beast silhouette with glowing eyes.
const MOB_COL = { mob: 0x7a2f2f, raid: 0x6b3fb5 };
const mobTorsoGeo = new THREE.CapsuleGeometry(0.42, 0.7, 6, 12);
const mobHeadGeo = new THREE.SphereGeometry(0.3, 16, 12);
const mobEyeGeo = new THREE.SphereGeometry(0.05, 8, 6);
const mobArmGeo = new THREE.CapsuleGeometry(0.12, 0.75, 4, 8);
const mobLegGeo = new THREE.CapsuleGeometry(0.15, 0.5, 4, 8);
const mobSkinMat = new THREE.MeshLambertMaterial({ color: MOB_COL.mob });
const raidSkinMat = new THREE.MeshLambertMaterial({ color: MOB_COL.raid });
const mobDarkMat = new THREE.MeshLambertMaterial({ color: 0x241818 });
const mobEyeMat = new THREE.MeshBasicMaterial({ color: 0xffd25a });
const raidEyeMat = new THREE.MeshBasicMaterial({ color: 0xd8b4fe });
function buildMob(en) {
  const raid = en.raid && !en.champ;
  const g = new THREE.Group(); const s = raid ? 1.9 : 1;
  const skin = raid ? raidSkinMat : mobSkinMat;
  const dark = mobDarkMat;
  const torso = new THREE.Mesh(mobTorsoGeo, skin); torso.position.y = 1.05; torso.rotation.x = 0.45; g.add(torso);
  const head = new THREE.Mesh(mobHeadGeo, skin); head.position.set(0, 1.55, 0.42); g.add(head);
  const eyeM = raid ? raidEyeMat : mobEyeMat;
  for (const x of [-0.11, 0.11]) { const e = new THREE.Mesh(mobEyeGeo, eyeM); e.position.set(x, 1.6, 0.68); g.add(e); }
  for (const x of [-0.5, 0.5]) { const a = new THREE.Mesh(mobArmGeo, skin); a.position.set(x, 0.95, 0.15); a.rotation.x = -0.3; a.rotation.z = x > 0 ? 0.25 : -0.25; g.add(a); }
  for (const x of [-0.22, 0.22]) { const l = new THREE.Mesh(mobLegGeo, dark); l.position.set(x, 0.38, -0.05); g.add(l); }
  g.scale.setScalar(s);
  const root = new THREE.Group(); root.add(g);
  return { root, mixers: [], anims: {}, height: 1.9 * s, proc: g, fallPivot: g, fallClearance: 0.49 * s };
}

// Client models are selected by NPC template ID when a specific model is available.
const BEAST = /wolf|hound|dog|jackal|fox|bear|boar|tiger|lion|leopard|panther|cat\b|beast|kookaburra|buffalo|bison|grizzly|cougar|lynx/i;
let MOB_YAW = 0; let focusId = null; let FREEZE = null; const MOB_FWD = { orc_fighter: 0, wolf: 0 }; // model forward axis per mesh let focusId = null;
const MOB_H = { orc_fighter: 2.05, wolf: 1.05 };
const MOB_EQUIPMENT = 'mobs/equipment-v1/';

async function attachMobEquipment(scene, npcId) {
  const index = await getJson(MOB_EQUIPMENT + 'index.json?v=2');
  const equipment = index?.byNpc[npcId];
  if (!equipment) return;
  const bones = new Map();
  scene.traverse((node) => {
    if (node.isBone) bones.set(node.name.toLowerCase().replace(/[ _]/g, ''), node);
  });
  await Promise.all(equipment.map(async ({ item, bone }) => {
    const mount = bones.get(bone);
    const def = index.models[index.byItem[item]];
    if (!mount || !def) return;
    const asset = await loadGltf(MOB_EQUIPMENT + def.m);
    if (!asset) return;
    const part = SkeletonUtils.clone(asset.scene);
    part.name = 'npc-item-' + item;
    part.traverse((node) => {
      if (!node.isMesh) return;
      const slot = node.material?.name;
      const url = def.tex[slot];
      const map = url ? tex(MOB_EQUIPMENT + url) : null;
      if (map) map.wrapS = map.wrapT = THREE.RepeatWrapping;
      node.material = mat(map, { metal: 0.55, rough: 0.42, alpha: def.alphaTest[slot] ?? 0.35 });
      node.frustumCulled = false;
    });
    mount.add(part);
  }));
}

async function buildMobModel(en) {
  let base, def, name, scale;
  if (en.nid) {
    const packs = en.raid ? ['raid-v1', 'rift-v1', 'world-70-80-v1', 'native-rest-v1']
      : ['rift-v1', 'world-70-80-v1', 'native-rest-v1'];
    const indexed = await Promise.all(packs.map((pack) =>
      getJson(`mobs/${pack}/index.json${pack === 'world-70-80-v1' ? '?v=2' : ''}`)));
    for (let i = 0; i < indexed.length; i++) {
      const index = indexed[i];
      def = index?.models?.[index.byNpc?.[en.nid]];
      if (!def) continue;
      base = packs[i] === 'native-rest-v1' ? '' : `mobs/${packs[i]}/`;
      scale = index.scaleByNpc?.[en.nid];
      break;
    }
  }
  if (!def) {
    base = 'mobs/';
    const idx = await getJson(base + 'mobs.json'); if (!idx) return null;
    name = BEAST.test(en.name || '') && idx.wolf ? 'wolf' : 'orc_fighter';
    def = idx[name]; if (!def) return null;
  }
  const g = await loadGltf(base + def.m); if (!g) return null;
  const sc = SkeletonUtils.clone(g.scene);
  if (scale) sc.scale.fromArray(scale);
  sc.traverse((o) => {
    if (!o.isMesh) return; o.frustumCulled = false;
    const slot = o.material?.name || '';
    const t = def.tex[slot];
    const map = t ? tex(base + t) : null;
    if (map && !name) map.wrapS = map.wrapT = THREE.RepeatWrapping;
    o.material = mat(map, { alpha: def.alphaTest?.[slot] ?? 0.35, raid: Boolean(name && en.raid && !en.champ) });
  });
  const body = new THREE.Group(); body.add(sc);
  const box = new THREE.Box3().setFromObject(sc);
  const originalHeight = Math.max(box.getSize(new THREE.Vector3()).y, 0.01);
  const height = def.scale ? originalHeight * def.scale : MOB_H[name] * (en.raid && !en.champ ? 1.8 : 1);
  const k = height / originalHeight;
  body.scale.setScalar(k); body.updateMatrixWorld(true);
  const b2 = new THREE.Box3().setFromObject(body); const c2 = b2.getCenter(new THREE.Vector3());
  body.position.set(-c2.x, -b2.min.y, -c2.z);
  if (!name) await attachMobEquipment(sc, en.nid);
  const root = new THREE.Group(); const fallPivot = new THREE.Group();
  root.add(fallPivot); fallPivot.add(body);
  const clips = new Map((g.animations || []).map((clip) => [clip.name.toLowerCase(), clip]));
  const by = (...names) => names.map((n) => clips.get(n?.toLowerCase())).find(Boolean);
  const idle = by(def.clips?.idle, 'wait'), atk = by(def.clips?.atk, 'atk01');
  const death = by(def.clips?.death, 'death');
  const anims = {
    idle, atk, fight: by(def.clips?.fight, 'atkwait') || idle,
    move: by(def.clips?.move, 'run', 'walk'), cast: by(def.clips?.cast) || atk,
    death: death?.duration > 0 ? death : null, dead: by(def.clips?.dead, 'deathwait'),
  };
  return { root, mixers: [new THREE.AnimationMixer(sc)], anims, fallPivot, fallClearance: (b2.max.x - b2.min.x) / 2,
    height: height + 0.1, mob: true, yaw: def.yaw ?? (MOB_FWD[name] || 0) };
}

// ---------- entities ----------
const ents = new Map(); // id -> entity
let selfId = null; let targetId = 0; let selId = 0; let selfWorld = null;
const ringGeo = new THREE.RingGeometry(0.55, 0.72, 40); ringGeo.rotateX(-Math.PI / 2);
const auraGeo = new THREE.PlaneGeometry(2.2, 2.2); auraGeo.rotateX(-Math.PI / 2);
const auraMap = (() => {
  const canvas = document.createElement('canvas');
  canvas.width = canvas.height = 128;
  const context = canvas.getContext('2d');
  const fade = context.createRadialGradient(64, 64, 0, 64, 64, 64);
  fade.addColorStop(0.35, 'rgba(255,255,255,0)');
  fade.addColorStop(0.56, 'rgba(255,255,255,0.25)');
  fade.addColorStop(0.68, 'rgba(255,255,255,1)');
  fade.addColorStop(0.78, 'rgba(255,255,255,0.4)');
  fade.addColorStop(1, 'rgba(255,255,255,0)');
  context.fillStyle = fade;
  context.fillRect(0, 0, 128, 128);
  return new THREE.CanvasTexture(canvas);
})();
const RING_COL = { self: 0xf0c46c, party: 0x3e83f8, player: 0x4fd18b, mob: 0x9ca3af, champ: 0xff243b, raid: 0xa78bfa, drop: 0xf0c46c };

// A single draw for ordinary mob markers. Selected targets, champions
// and raids keep their own animated rings and materials.
const mobRings = new THREE.InstancedMesh(ringGeo, new THREE.MeshBasicMaterial({
  color: RING_COL.mob, transparent: true, depthWrite: false, opacity: .55,
}), 256);
mobRings.instanceMatrix.setUsage(THREE.DynamicDrawUsage);
mobRings.frustumCulled = false;
mobRings.count = 0;
scene.add(mobRings);
const ringMatrix = new THREE.Matrix4();

function updateRing(en) {
  const style = en.kind !== 'mob' ? en.kind : en.champ ? 'champ' : en.raid ? 'raid' : 'mob';
  if (!en.ring || en.ringStyle === style) return;
  en.ringStyle = style;
  const aura = style === 'champ';
  en.ring.geometry = aura ? auraGeo : ringGeo;
  en.ring.material.map = aura ? auraMap : null;
  en.ring.material.color.setHex(RING_COL[style] ?? 0xffffff);
  en.ring.material.needsUpdate = true;
}
function lookKey(lk) { return lk ? JSON.stringify([lk.r, lk.f, lk.m, lk.c && lk.c.i, lk.l && lk.l.i, lk.g && lk.g.i, lk.b && lk.b.i, lk.w && lk.w.n, lk.w && lk.w.e, lk.s && lk.s.i]) : ''; }

// Interlude's SetSkillAnim uses the SkillGrp letter to select these sequences.
const SKILL_MIX = {
  MIX01: [9, 17, 24], MIX02: [7, 16, 25], MIX03: [7, 13, 20], MIX04: [7, 12, 21], MIX05: [8, 13, 22],
  MIX06: [10, 11, 18], MIX07: [10, 11, 19], MIX08: [7, 14, 23], MIX09: [9, 15, 26],
};
const CAST_STYLES = {
  A: ['short', 'castEnd', 'selfShot'], B: ['short', 'castEnd', 'shot'], C: ['short', 'castEnd', 'throw'],
  D: ['cast', 'castEnd', 'selfShot'], E: ['cast', 'castEnd', 'shot'], F: ['cast', 'castEnd', 'throw'],
  G: ['long', 'castEnd', 'selfShot'], H: ['long', 'castEnd', 'shot'], I: ['long', 'castEnd', 'throw'],
  J: ['castEnd', 'selfShot'], K: ['castEnd', 'shot'], L: ['castEnd', 'throw'],
};

function planCast(en, motion) {
  const { kind, visual, startedAt, releaseAt, target, actor } = motion;
  const anims = en.model?.anims || {};
  const ms = releaseAt - startedAt;
  const self = !target || target === '0' || target === actor;
  const special = `skill_${visual.anim}`;
  const style = CAST_STYLES[visual.anim];
  // Letters past L select weapon attacks, songs and dances, whatever the server calls the skill.
  // A player's SkillGrp letter decides, as in APawn::SetSkillAnim: A-L are casts even for physical skills (Shock Blast).
  const physical = en.kind === 'mob' ? kind === 'p'
    : /^[A-L]$/.test(visual.anim || '') ? false
    : kind === 'p' || /^(?:[M-Z]|MIX\d\d)$/.test(visual.anim || '');
  const mix = [0, 1, 2].map((i) => `skill_${visual.anim}_${i}`).filter((key) => anims[key]);
  const keys = physical ? (mix.length ? mix : [[special, 'skill_S', 'skill', 'atk'].find((key) => anims[key]) || 'atk'])
    : en.kind === 'mob' ? ['cast']
    : style || ['cast', self ? 'selfShot' : 'shot'];
  const clips = keys.filter((key) => anims[key]);
  motion.phases = [];
  motion.channelAt = null;
  if (!clips.length) { motion.until = releaseAt + 1000; return; }
  if (physical || en.kind === 'mob') {
    const recovery = Math.min(380, Math.max(150, ms * 0.35));
    motion.until = releaseAt + recovery;
    const total = clips.reduce((sum, key) => sum + anims[key].duration, 0);
    let from = startedAt;
    for (const key of clips) {
      const to = from + (motion.until - startedAt) * (anims[key].duration / total);
      motion.phases.push({ key, from, to, duration: anims[key].duration });
      from = to;
    }
    return;
  }

  const last = clips.at(-1);
  const notify = castNotifies[anims[last].name.toLowerCase()];
  const shot = notify?.shot ?? anims[last].duration;
  const before = clips.slice(0, -1).reduce((time, key) => time + anims[key].duration, shot);
  const scale = before > 0 && ms > 0 ? ms / before : 1000;
  let from = startedAt;
  for (const key of clips) {
    const clip = anims[key], events = castNotifies[clip.name.toLowerCase()];
    const to = from + clip.duration * scale;
    motion.phases.push({ key, from, to, duration: clip.duration });
    if (events?.channel != null) motion.channelAt = from + events.channel * scale;
    from = to;
  }
  motion.until = from;
}

function castPhase(en, now = performance.now()) {
  return en.castMotion?.phases.find((phase) => now < phase.to);
}

function castClipTime(timing, now) {
  return timing.duration * THREE.MathUtils.clamp((now - timing.from) / (timing.to - timing.from), 0, 1);
}

const FALL_MS = 600, CORPSE_MS = 1800;
const mobFallTime = (en) => en.model?.anims.death ? en.model.anims.death.duration * 1000 : FALL_MS;

function setAnim(en, key, restart = false) {
  if (!en.model || !en.model.mixers.length) return;
  const { anims } = en.model;
  const selected = anims[key] || anims[key.split('_')[0]];
  const clip = selected || anims.idle; if (!clip || ((!restart || !selected) && en.clip === clip)) return;
  const phase = castPhase(en);
  const attack = key.startsWith('swing_') ? en.attackMotion : null;
  const cast = selected && phase?.key === key ? phase : null;
  const once = !!selected && (key === 'death' || cast || attack);
  const mobDeath = key === 'death' && en.deathAt != null;
  const timing = mobDeath ? { from: en.deathAt, to: en.deathAt + mobFallTime(en), duration: clip.duration }
    : cast || (selected && attack
    ? { from: attack.from, to: Math.max(attack.from + 1, attack.until), duration: clip.duration }
    : null);
  const movementFade = !en.model.mob && (key === 'move' ? 0.075
    : en.clip === anims.move && (key === 'idle' || key === 'fight') ? 0.11 : 0);
  const fade = cast ? Math.min(0.08, (cast.to - cast.from) / 2500) : timing ? 0.08 : movementFade || 0.2;
  en.skippedTime = 0;
  en.animTiming = timing;
  en.model.mixers.forEach((mx, i) => {
    const a = mx.clipAction(clip); a.setLoop(once ? THREE.LoopOnce : THREE.LoopRepeat, once ? 1 : Infinity); a.clampWhenFinished = once;
    const prev = en.actions && en.actions[i]; if (prev && prev !== a) prev.fadeOut(fade);
    a.reset().setEffectiveTimeScale(timing || clip.duration === 0 ? 0 : 1).fadeIn(prev && prev !== a ? fade : 0).play();
    if (timing) a.time = castClipTime(timing, performance.now());
    en.actions = en.actions || []; en.actions[i] = a;
  });
  en.clip = clip;
  if (key === 'death' && !mobDeath && anims.dead) { const mx = en.model.mixers[0]; const h = (e) => { if (e.action.getClip() === clip) { mx.removeEventListener('finished', h); if (en.act === 'dead') { en.clip = null; setAnim(en, 'dead'); } } }; mx.addEventListener('finished', h); }
}
function animKey(en) {
  const { anims } = en.model;
  if (en.deathAt != null) {
    if (!anims.death) return null;
    return anims.dead && performance.now() >= en.deathAt + mobFallTime(en) ? 'dead' : 'death';
  }
  if (en.act === 'dead') return en.clip && (en.clip === anims.death || en.clip === anims.dead) ? null : 'death';
  const phase = castPhase(en);
  if (phase) return phase.key;
  if (en.attackMotion && en.act === 'atk') return en.attackMotion.key;
  // Running follows what is drawn: the unit glides a bit behind the game, so it runs while it visibly moves.
  if (en.visMove && en.act !== 'atk' && en.act !== 'cast') return 'move';
  if (en.act === 'move' && en.visMove !== false) return 'move';
  if (en.act === 'atk') return en.lastAttackId ? 'fight' : 'atk';
  // The last radar frame can still say "cast" after its visual motion ended.
  if (en.act === 'cast') return en.beforeCast;
  if (en.act === 'fight') return 'fight';
  return 'idle';
}

const dropGeo = new THREE.OctahedronGeometry(0.22);
const dropMat = new THREE.MeshLambertMaterial({ color: 0xf0c46c, emissive: 0x8a5a10, emissiveIntensity: 0.9 });
let modelCount = 0;
function ensureModel(en) {
  if (en.kind === 'drop') {
    if (!en.obj) { const m = new THREE.Mesh(dropGeo, dropMat); m.position.y = 0.35; en.obj = new THREE.Group(); en.obj.add(m); en.spin = m; scene.add(en.obj); en.height = 0.6; }
    return;
  }
  if (!en.obj) {
    en.obj = new THREE.Group();
    en.ring = new THREE.Mesh(ringGeo, new THREE.MeshBasicMaterial({ transparent: true, depthWrite: false }));
    en.ring.position.y = 0.03;
    en.obj.add(en.ring);
    scene.add(en.obj);
    en.height = 1.9;
  }
  updateRing(en);
  if (en.kind === 'mob') {
    if (!en.model) {
      en.model = buildMob(en); en.obj.add(en.model.root); en.height = en.model.height;
    }
    if (en.model.proc && !en.loading && performance.now() >= (en.modelRetryAt || 0)) {
      en.loading = true;
      buildMobModel(en).then((m) => {
        en.loading = false;
        if (en.removed) return;
        if (!m) { en.modelRetryAt = performance.now() + 2500; return; }
        en.obj.remove(en.model.root); en.model = m; en.clip = null; en.actions = null; en.obj.add(m.root); en.height = m.height;
        if (en.castMotion) planCast(en, en.castMotion);
        const k = animKey(en); if (k) setAnim(en, k);
      }).catch((error) => {
        en.loading = false;
        en.modelRetryAt = performance.now() + 2500;
        console.warn('Could not display NPC model', en.nid, error);
      });
    }
    return;
  }
  const key = lookKey(en.lk);
  if (en.lkKey === key || en.loading) return;
  if (!en.model && modelCount >= MAX_MODELS && en.kind === 'player') return;
  en.loading = true;
  buildChar(en.lk || { r: 'HUMAN' }).then((m) => {
    en.loading = false; if (!m || en.removed) return;
    if (en.model) { en.obj.remove(en.model.root); en.model.mixers.forEach((mx) => mx.stopAllAction()); } else modelCount++;
    en.model = m; en.lkKey = key; en.clip = null; en.actions = null; en.obj.add(m.root); en.height = m.height;
    if (en.castMotion) planCast(en, en.castMotion);
    const k = animKey(en); if (k) setAnim(en, k);
  });
}
function removeEnt(id) { const en = ents.get(id); if (!en) return; en.removed = true; if (en.obj) scene.remove(en.obj); if (en.ring?.material) en.ring.material.dispose(); if (en.model && en.model.mixers.length && !en.model.mob) modelCount--; ents.delete(id); }

function showMobDeath(death, now) {
  const en = ents.get(String(death.oid));
  if (en?.kind !== 'mob' || en.seen || en.deathAt != null) return;
  en.act = 'dead';
  en.hp = 0;
  en.castMotion = null;
  en.castFx = null;
  en.deathAt = now;
  const position = { x: ORIGIN.x + death.dx, y: ORIGIN.y + death.dy, z: ORIGIN.z + death.dz };
  en.wf = en.wt = position;
  en.wc = { ...position };
  en.h = death.h;
  if (en.model) {
    const key = animKey(en);
    if (key) setAnim(en, key);
    else {
      en.model.mixers.forEach((mixer) => mixer.stopAllAction());
      en.animTiming = null;
    }
  }
}

// ---------- floating text, particles, projectiles ----------
const fx = []; const parts = []; const projs = [];
const PMAX = 1200;
const pPos = new Float32Array(PMAX * 3), pCol = new Float32Array(PMAX * 3);
const pGeo = new THREE.BufferGeometry();
pGeo.setAttribute('position', new THREE.BufferAttribute(pPos, 3).setUsage(THREE.DynamicDrawUsage));
pGeo.setAttribute('color', new THREE.BufferAttribute(pCol, 3).setUsage(THREE.DynamicDrawUsage));
const dot = (() => { const c = document.createElement('canvas'); c.width = c.height = 32; const g = c.getContext('2d'); const gr = g.createRadialGradient(16, 16, 0, 16, 16, 16); gr.addColorStop(0, 'rgba(255,255,255,1)'); gr.addColorStop(0.4, 'rgba(255,255,255,.6)'); gr.addColorStop(1, 'rgba(255,255,255,0)'); g.fillStyle = gr; g.fillRect(0, 0, 32, 32); return new THREE.CanvasTexture(c); })();
const pts = new THREE.Points(pGeo, new THREE.PointsMaterial({ size: 0.28, map: dot, vertexColors: true, transparent: true, blending: THREE.AdditiveBlending, depthWrite: false }));
pts.frustumCulled = false; scene.add(pts);
const tmpC = new THREE.Color();
function burst(id, n, cols, opt = {}) {
  const en = ents.get(id); if (!en || !en.obj) return;
  const p0 = en.obj.position; const y0 = p0.y + (en.height || 1.9) * (opt.yk || 0.6);
  for (let i = 0; i < n; i++) {
    const a = Math.random() * Math.PI * 2, u = (Math.random() - 0.3) * (opt.up || 3), sp = (opt.speed || 3) * (0.4 + Math.random());
    tmpC.set(cols[i % cols.length]);
    parts.push({ x: p0.x, y: y0, z: p0.z, vx: Math.cos(a) * sp, vy: u, vz: Math.sin(a) * sp, r: tmpC.r, g2: tmpC.g, b: tmpC.b, t: performance.now() + (opt.delay || 0), life: (opt.life || 600) * (0.6 + Math.random() * 0.6), g: opt.g == null ? -6 : opt.g });
  }
  if (parts.length > PMAX) parts.splice(0, parts.length - PMAX);
}
function addText(id, txt, col, o = {}) { fx.push({ id, txt, col, t: performance.now() + (o.delay || 0), big: !!o.big, sub: o.sub || '', ox: (Math.random() - 0.5) * 40, skill: !!o.skill }); if (fx.length > 40) fx.shift(); }
function shoot(from, to, col, delay, duration) {
  const a = ents.get(from), b = ents.get(to); if (!a || !b || !a.obj || !b.obj) return;
  const m = new THREE.Sprite(new THREE.SpriteMaterial({ map: dot, color: col, transparent: true, blending: THREE.AdditiveBlending, depthWrite: false }));
  m.scale.setScalar(0.9); scene.add(m);
  m.visible = false;
  projs.push({ m, from, to, t: performance.now() + delay, dur: duration, col });
}

// ---------- skill effects ----------
// Colours follow the skill kind from the bridge: m = offensive magic, p = physical skill, b = buff / heal / support.
const FX_COL = { m: [0x8f7bff, 0x9fd8ff, 0xffffff], p: [0xffb25a, 0xfff0c0, 0xffffff], b: [0x7dffa0, 0xfff2a0, 0xffffff] };
const fxKind = (en) => en.ck || (en.lk && !en.lk.m ? 'p' : 'm');
const waves = [];
const waveGeo = new THREE.RingGeometry(0.62, 0.78, 56);
function addWave(id, col, o = {}) { // an expanding ring on the ground (or a ring rising along the body for buffs)
  const en = ents.get(id); if (!en || !en.obj) return;
  const m = new THREE.Mesh(waveGeo, new THREE.MeshBasicMaterial({ color: col, transparent: true, opacity: 0.9, blending: THREE.AdditiveBlending, depthWrite: false, side: THREE.DoubleSide }));
  m.rotation.x = -Math.PI / 2; m.renderOrder = 3; scene.add(m);
  waves.push({ m, id, t: performance.now() + (o.delay || 0), life: o.life || 650, r0: o.r0 || 0.5, r1: o.r1 || 2.4, rise: o.rise || 0 });
}
const FX = createFx(scene, camera, renderer);
FX.setQuality('high');
FX.load();
const effectBoneName = (name) => name.toLowerCase().replace(/[^a-z0-9]/g, '');
const effectBones = { 1: 'weaponrbone', 2: 'weaponlbone', 6: 'bip01rfoot', 7: 'bip01lfoot' };
const effectAliases = { soulshot1: 'weaponrbone', soulshot2: 'weaponlbone' };

const anchorOf = (id, allowDead = false, height = 0) => () => {
  const en = ents.get(id);
  if (!en?.obj) return null;
  const p = en.obj.position;
  return { x: p.x, y: p.y + 0.08 + height * en.height, z: p.z, yaw: en.rot - Math.PI / 2, stop: !allowDead && en.act === 'dead' };
};

function nativeAnchor(recipient, step, caster, target, allowDead) {
  const anchor = anchorOf(recipient.id, allowDead, 0.5);
  const position = new THREE.Vector3();
  const boneName = step.bone && effectBoneName(step.bone);
  const boneKey = effectBones[step.attach] || effectAliases[boneName] || boneName;
  return () => {
    const point = anchor();
    if (!point) return null;
    const bone = recipient.model?.effectBones?.get(boneKey);
    if (bone) {
      bone.getWorldPosition(position);
      Object.assign(point, { x: position.x, y: position.y, z: position.z });
    }
    const victim = ents.get(target);
    if (!step.rotate && victim?.obj && victim !== caster && caster.obj) {
      const from = caster.obj.position, to = victim.obj.position;
      const dx = to.x - from.x, dz = to.z - from.z;
      if (Math.hypot(dx, dz) > 0.05) point.yaw = -Math.atan2(dz, dx);
    }
    const radius = recipient.height * 0.2;
    if (step.offset) {
      const [x, y, z] = step.offset;
      const forward = x * (step.relative ? radius : K);
      const side = y * K;
      const yaw = point.yaw;
      point.x += forward * Math.cos(yaw) + side * Math.sin(yaw);
      point.z += -forward * Math.sin(yaw) + side * Math.cos(yaw);
      point.y += z * (step.relative ? recipient.height / 2 : K);
    }
    if (step.sizeScale && !step.absolute) point.scale = radius / (9 * K);
    return point;
  };
}

async function skillFx(en, { n: name, tgt, ck: kind }, motion) {
  await FX.load();
  const { id } = en;
  const { visual, releaseAt } = motion;
  const valid = () => ents.get(id) === en && en.seen && en.act !== 'dead';
  const remaining = releaseAt - performance.now();
  if (!valid() || remaining < -750) return;
  const target = visual.self || (!tgt || tgt === '0') ? id : tgt;
  const available = (steps, phases) => (steps ?? (visual.native ? [] : phases.map((phase) => `${name}.${phase}`)))
    .map((step) => {
      if (typeof step === 'object' && !Array.isArray(step)) return step;
      const [effect, delay = 0] = typeof step === 'string' ? [step] : step;
      const [skill, phase] = effect.split(/\.(?=[^.]+$)/);
      return { skill, phase, delay };
    }).filter(({ skill, phase, category }) => FX.has(skill, phase, category));
  const prep = available(visual.prep, ['pr', 'pt', 'ca']);
  const channel = available(visual.channel, []);
  const release = available(visual.release, ['cs']);
  const impact = available(visual.impact, ['ta', 'ra']);
  const [flight] = available(visual.flight ? [visual.flight] : visual.self ? [] : undefined, ['fl']);
  const play = (steps, actor, until, hitting = false, delayStart = 0, cancelAtRelease = false) => {
    for (const step of steps) {
      const { skill, phase, category, delay = 0, target: onTarget } = step;
      const spawn = () => {
        const recipient = onTarget ? ents.get(target) : actor;
        if (!recipient || ents.get(recipient.id) !== recipient) return;
        const duration = (until + (cancelAtRelease ? 0 : delay) - performance.now()) / 1000;
        if (duration <= 0 || (cancelAtRelease && !valid())) return;
        const height = !visual.native && hitting && skill === 'aura_flare' ? 0.55 : 0;
        const anchor = visual.native ? nativeAnchor(recipient, step, en, target, hitting)
          : anchorOf(recipient.id, hitting, height);
        FX.play(skill, phase, () => {
          const point = anchor();
          if (point && cancelAtRelease && en.castMotion !== motion) point.stop = true;
          return point;
        }, duration, category);
      };
      const wait = delayStart + delay;
      if (wait > 0) setTimeout(spawn, wait); else spawn();
    }
  };
  if (remaining > 0) {
    if (prep.length) play(prep, en, releaseAt, false, 0, true);
    else if (!visual.native && kind !== 'p') castStart(id, en, kind, Math.max(180, remaining));
    if (channel.length && motion.channelAt != null) {
      play(channel, en, releaseAt, false, Math.max(0, motion.channelAt - performance.now()), true);
    }
  }

  setTimeout(() => {
    if (!valid()) return;
    play(release, en, performance.now() + 360);
    const victim = ents.get(target);
    if (!victim?.seen) return;
    const hit = () => {
      if (ents.get(target) !== victim) return;
      if (impact.length) play(impact, victim, performance.now() + 650, true);
      else if (!visual.native) impactFx(target, kind, false);
    };
    if (target === id) { hit(); return; }
    if (flight && en.obj && victim.obj) {
      const launch = visual.native ? nativeAnchor(en, flight, en, target, false)() : anchorOf(id, false, 0.62)();
      const aim = anchorOf(target, true, visual.native ? 0.5 : 0.54);
      const started = performance.now();
      const flightMs = visual.flightMs ?? (visual.native ? 400 : 330);
      FX.play(flight.skill, flight.phase, () => {
        const end = aim();
        if (!end) return null;
        const u = Math.min(1, (performance.now() - started) / flightMs);
        return {
          x: lerp1(launch.x, end.x, u), y: lerp1(launch.y, end.y, u), z: lerp1(launch.z, end.z, u),
          yaw: -Math.atan2(end.z - launch.z, end.x - launch.x), stop: u >= 1,
        };
      }, flightMs / 1000, flight.category);
      setTimeout(hit, flightMs);
    } else if (!visual.native && !prep.length && !release.length && !impact.length && kind === 'm') {
      shoot(id, target, FX_COL.m[0], 0, 280);
    } else hit();
  }, Math.max(0, remaining));
}
const lerp1 = (a, b, t) => a + (b - a) * t;
function castStart(id, en, k, duration) { // the caster gathers power: ring, a swirl of light and a glow in the hands
  const cols = FX_COL[k] || FX_COL.m;
  addWave(id, cols[0], { life: duration, r0: 1.6, r1: 0.4 });
  en.castFx = { until: performance.now() + duration, cols };
  if (k === 'b') addWave(id, cols[1], { life: duration, r0: 0.9, r1: 0.9, rise: (en.height || 1.9) });
}
function castEmit(en, now, dt) { // called every frame while casting
  const f = en.castFx; if (!f || now > f.until || !en.obj) return;
  const p = en.obj.position, t = now / 220;
  for (let i = 0; i < 2; i++) {
    const a = t * 2.4 + i * Math.PI + Math.random() * 0.4, r = 0.85;
    tmpC.set(f.cols[(Math.random() * f.cols.length) | 0]);
    parts.push({ x: p.x + Math.cos(a) * r, y: p.y + 0.15, z: p.z + Math.sin(a) * r, vx: -Math.cos(a) * 0.9 - Math.sin(a) * 1.2, vy: 1.6 + Math.random() * 1.2, vz: -Math.sin(a) * 0.9 + Math.cos(a) * 1.2, r: tmpC.r, g2: tmpC.g, b: tmpC.b, t: now, life: 520 + Math.random() * 300, g: 0.4 });
  }
  if (parts.length > PMAX) parts.splice(0, parts.length - PMAX);
}
function impactFx(id, k, big) { // what the target sees when the skill lands
  const cols = FX_COL[k] || FX_COL.m;
  addWave(id, cols[0], { life: big ? 700 : 500, r0: 0.3, r1: big ? 3.2 : 2.2 });
  burst(id, big ? 30 : 18, cols, { speed: big ? 5 : 3.6, up: 4, g: -3, life: 700, yk: 0.55 });
}

function playCast(en, event, delay = 0) {
  const start = () => {
    if (ents.get(en.id) !== en || !en.seen || en.act === 'dead') return;
    const now = performance.now();
    const visual = skillVisual(event.n, event.skillId, event.skillLevel);
    const startedAt = now - Math.max(0, event.age) - delay;
    const releaseAt = startedAt + Math.max(0, event.ms);
    const motion = { startedAt, releaseAt, kind: event.ck, target: event.tgt, actor: en.id, visual };
    planCast(en, motion);
    if (motion.until > now) {
      en.castMotion = motion;
      if (en.model?.mixers.length) setAnim(en, animKey(en), true);
    }
    skillFx(en, event, motion);
  };
  if (delay) setTimeout(start, delay);
  else start();
}

function syncCasts(en, events, prevAct, prevCast) {
  if (!Array.isArray(events)) {
    if (en.act === 'cast' && en.cast && (prevAct !== 'cast' || prevCast !== en.cast)) {
      playCast(en, { n: en.cast, tgt: en.tgt, ck: fxKind(en), ms: 650, age: 0, skillId: en.skillId, skillLevel: en.skillLevel });
    }
    return;
  }
  const latest = events.at(-1);
  const first = en.lastCastId == null;
  const fresh = first ? (en.act === 'cast' && latest?.n === en.cast ? [latest] : []) : events.filter((event) => event.id > en.lastCastId);
  if (first || latest?.id > en.lastCastId) en.lastCastId = latest?.id ?? 0;
  if (fresh.length === 0 && en.act === 'cast' && en.cast && (prevAct !== 'cast' || prevCast !== en.cast)) {
    playCast(en, { n: en.cast, tgt: en.tgt, ck: fxKind(en), ms: 650, age: 0, skillId: en.skillId, skillLevel: en.skillLevel });
  }
  fresh.forEach((event, index) => playCast(en, { ...event, tgt: String(event.tgt || 0) }, index * 100));
}

// ---------- ingest ----------
let shake = 0;
function put(o, kind, castUpdates) {
  const id = String(o.oid || o.id || (kind + ':' + o.name));
  let en = ents.get(id);
  if (kind === 'mob' && en?.deathAt != null && o.act !== 'dead') {
    removeEnt(id);
    en = null;
  }
  const isNew = !en;
  const tx = (o.dx || 0) * K, tz = (o.dy || 0) * K, ty = GEO.on ? (o.dz || 0) * K : Math.max(-4, Math.min(4, (o.dz || 0) * K * 0.5));
  const W = { x: ORIGIN.x + (o.dx || 0), y: ORIGIN.y + (o.dy || 0), z: ORIGIN.z + (o.dz || 0) }; // L2 world position
  if (!en) { en = { id, x: tx, y: ty, z: tz, rot: 0, wf: W, wt: W, wc: { ...W }, t0: 0 }; ents.set(id, en); }
  else if (kind !== 'self' || W.x !== en.wt.x || W.y !== en.wt.y || W.z !== en.wt.z || o.act !== en.act) {
    const far = Math.hypot(W.x - en.wc.x, W.y - en.wc.y) > 2500;
    en.wf = far ? W : { ...en.wc };
    en.wt = W;
    en.t0 = performance.now();
    const ownMovement = kind === 'self' && (selfCadence || (en.fastMovement && (en.act === 'move' || en.visMove)));
    en.fastMovement = Boolean(ownMovement);
    en.braking = ownMovement && o.act !== 'move';
    en.moveMs = ownMovement ? (en.braking ? 130 : selfCadence || en.moveMs) : POLL;
  }
  const prevAct = en.act, prevCast = en.cast;
  Object.assign(en, { kind, tx, ty, tz, dz: o.dz || 0, name: o.name, level: o.level, nid: o.nid, hp: o.hp != null ? o.hp : (o.hpPct != null ? o.hpPct : 100), act: o.dead ? 'dead' : (o.act || 'idle'), cast: o.cast || '', skillId: o.skillId, skillLevel: o.skillLevel, ck: o.ck || '', tgt: String(o.tgt || 0), h: o.h, champ: o.champ, raid: o.raid, lk: o.lk || en.lk, count: o.count, seen: true });
  // Keep the rate through the last interpolated segment, even if the server has already stopped.
  if (Number.isFinite(o.moveRate) && o.moveRate > 0) en.moveRate = o.moveRate;
  else if (en.act === 'move') en.moveRate = 1;
  if (en.act === 'cast' && prevAct !== 'cast') {
    en.beforeCast = prevAct === 'fight' || prevAct === 'atk' ? 'fight' : 'idle';
  }
  ensureModel(en);
  if (!isNew && kind !== 'drop') {
    if (prevAct && prevAct !== 'dead' && en.act === 'dead') { burst(id, 26, [0xc9d6ff, 0x8f9bb8, 0xffffff], { speed: 2.4, up: 5, g: -2, life: 1300, size: 0.07 }); if (kind === 'mob') addText(id, '☠', '#d7dbe6', { big: true }); }
  }
  if (o.attack && en.model?.swings && o.attack.id !== en.lastAttackId) {
    const now = performance.now();
    const swing = en.nextSwing ?? 0;
    en.nextSwing = (swing + 1) % en.model.swings;
    en.lastAttackId = o.attack.id;
    en.attackMotion = { key: `swing_${swing}`, from: now + o.attack.left - o.attack.ms, until: now + o.attack.left };
    setAnim(en, animKey(en), true);
  } else if (en.act !== 'atk') en.attackMotion = null;
  if (kind !== 'drop') castUpdates.push([en, o.casts, prevAct, prevCast]);
  if (en.model && en.model.mixers.length) { const k = animKey(en); if (k) setAnim(en, k); }
}
// Units are placed in world coordinates and glide at constant speed from where they are drawn now to the latest
// radar position over one poll interval, so running looks continuous instead of dash-and-stop.
let ORIGIN = { x: 0, y: 0, z: 0 }; let lastIngest = 0, POLL = 700, selfCadence = 0, instanceId = 0;
function ingest(msg) {
  const r = msg.r || {}; const s = r.self || {};
  const nowI = performance.now(); if (lastIngest) POLL = Math.max(140, Math.min(1500, POLL * 0.7 + (nowI - lastIngest) * 0.3)); lastIngest = nowI;
  if (s.instanceId != null && s.instanceId !== instanceId) {
    for (const en of ents.values()) if (en.kind === 'mob') removeEnt(en.id);
    instanceId = s.instanceId;
  }
  selfCadence = Number.isFinite(msg.pollMs) && msg.pollMs > 0 && msg.pollMs <= 350 ? Math.max(100, msg.pollMs) : 0;
  ORIGIN = s.x != null ? { x: s.x, y: s.y, z: s.z || 0 } : { x: 0, y: 0, z: 0 };
  for (const en of ents.values()) en.seen = false;
  selfId = String(s.oid || 'self');
  const castUpdates = [];
  put({ ...s, oid: selfId, dx: 0, dy: 0, dz: 0 }, 'self', castUpdates);
  (r.party || []).forEach((o) => put(o, 'party', castUpdates));
  (r.players || []).forEach((o) => put(o, 'player', castUpdates));
  (r.mobs || []).forEach((o) => put(o, 'mob', castUpdates));
  (r.mobDeaths || []).forEach((death) => showMobDeath(death, nowI));
  (r.drops || []).forEach((o, i) => put({ ...o, oid: 'd:' + o.name + ':' + Math.round((ORIGIN.x + o.dx) / 8) + ':' + Math.round((ORIGIN.y + o.dy) / 8) }, 'drop'));
  for (const [id, en] of [...ents]) {
    if (en.deathAt != null) continue;
    if (en.seen) en.gone = 0;
    else if ((en.gone = (en.gone || 0) + 1) > 1) removeEnt(id);
  }
  for (const update of castUpdates) syncCasts(...update);
  targetId = r.target ? String(r.target.id) : '0';
  if (s.x != null) {
    const w = { x: s.x, y: s.y };
    selfWorld = w;
    selfWorld3 = { x: s.x, y: s.y, z: s.z }; geoUpdate(selfWorld3); realTownUpdate(selfWorld3);
  }
  for (const e of msg.ev || []) {
    if (e.k === 'hit') {
      const col = e.c ? '#ffd54f' : e.s ? '#8cc4ff' : '#ff7a8a';
      burst(String(e.t), e.c ? 22 : 9, e.c ? [0xffd54f, 0xfff3c4, 0xff9f43] : e.s ? [0x8cc4ff, 0xd6e8ff] : [0xff8a8a, 0xffd0c0], { delay: e.i * 120, speed: e.c ? 4.5 : 3, size: e.c ? 0.07 : 0.05 });
      addText(String(e.t), (e.c ? '-' + e.dt + '!' : '-' + e.dt), col, { big: e.c, sub: e.s || 'з руки', delay: e.i * 120 });
      if (e.c) shake = performance.now() + e.i * 120;
      if (e.s) addWave(String(e.t), e.c ? 0xffd54f : 0x8cc4ff, { delay: e.i * 120, life: 500, r0: 0.3, r1: e.c ? 3 : 2 });
    } else if (e.k === 'skill') addText(selfId, '✦ ' + e.n, '#a9d1ff', { skill: true });
  }
}
window.addEventListener('message', (e) => { if (e.data && e.data.r) ingest(e.data); else if (e.data && e.data.sel !== undefined) selId = String(e.data.sel || 0); else if (e.data && e.data.cam) camCmd(e.data.cam); });

// ---------- camera ----------
const cam = { yaw: Math.PI / 2, pitch: 0.72, dist: 23, auto: false };
function camCmd(c) {
  wakeInteract();
  if (c === 'in') cam.dist = Math.max(6, cam.dist * 0.8);
  else if (c === 'out') cam.dist = Math.min(80, cam.dist * 1.25);
  else if (c === 'reset') Object.assign(cam, { yaw: Math.PI / 2, pitch: 0.72, dist: 23 });
  else if (c === 'auto') cam.auto = true; else if (c === 'free') cam.auto = false;
}
const ptrs = new Map(); let moved = 0, pinch = 0;
cv.addEventListener('pointerdown', (e) => { cv.setPointerCapture(e.pointerId); ptrs.set(e.pointerId, [e.clientX, e.clientY]); moved = 0; pinch = 0; });
cv.addEventListener('pointermove', (e) => {
  const p = ptrs.get(e.pointerId); if (!p) return;
  if (ptrs.size === 2) {
    const [a, b] = [...ptrs.values()]; const d0 = Math.hypot(a[0] - b[0], a[1] - b[1]);
    ptrs.set(e.pointerId, [e.clientX, e.clientY]);
    const [c, d] = [...ptrs.values()]; const d1 = Math.hypot(c[0] - d[0], c[1] - d[1]);
    if (d0 > 0) cam.dist = Math.max(6, Math.min(80, cam.dist * (d0 / d1))); pinch = 1; return;
  }
  const dx = e.clientX - p[0], dy = e.clientY - p[1]; moved += Math.abs(dx) + Math.abs(dy);
  cam.yaw -= dx * 0.008; cam.pitch = Math.max(0.15, Math.min(1.45, cam.pitch + dy * 0.006));
  if (cam.auto && Math.abs(dx) > 2) { cam.auto = false; parent.postMessage({ l2battle: 'auto', on: false }, '*'); }
  ptrs.set(e.pointerId, [e.clientX, e.clientY]);
});
const up = (e) => { if (ptrs.size === 1 && moved < 8 && !pinch) pickAt(e); ptrs.delete(e.pointerId); };
cv.addEventListener('pointerup', up); cv.addEventListener('pointercancel', (e) => ptrs.delete(e.pointerId));
cv.addEventListener('wheel', (e) => { e.preventDefault(); cam.dist = Math.max(6, Math.min(80, cam.dist * (e.deltaY > 0 ? 1.12 : 0.89))); }, { passive: false });
const ndc = new THREE.Vector3();
function screenOf(v, w = ov.clientWidth, h = ov.clientHeight) { ndc.copy(v).project(camera); return [(ndc.x + 1) / 2 * w, (1 - ndc.y) / 2 * h, ndc.z]; }
function pickAt(e) {
  const r = cv.getBoundingClientRect(); const mx = e.clientX - r.left, my = e.clientY - r.top;
  let best = 0, bd = 44;
  for (const en of ents.values()) {
    if (!en.obj || en.kind === 'drop' || en.deathAt != null) continue;
    const p = en.obj.position.clone(); p.y += (en.height || 1.9) * 0.55; const [sx, sy, sz] = screenOf(p);
    if (sz > 1) continue; const d = Math.hypot(sx - mx, sy - my); if (d < bd) { bd = d; best = en.id; }
  }
  if (!best && moveTo(mx / r.width * 2 - 1, -(my / r.height) * 2 + 1)) return;
  selId = best === selId ? '0' : (best || '0');
  parent.postMessage({ l2battle: 'pick', id: selId }, '*');
}
// Tap on the ground: the hero runs there (the Mini App sends it to the game). A ring marks the spot until he arrives.
const ray = new THREE.Raycaster();
const moveMark = new THREE.Mesh(new THREE.RingGeometry(0.35, 0.5, 32), new THREE.MeshBasicMaterial({ color: 0x7fe0ff, transparent: true, opacity: 0, depthWrite: false, side: THREE.DoubleSide }));
moveMark.rotation.x = -Math.PI / 2; moveMark.renderOrder = 2; scene.add(moveMark);
let moveWorld = null, moveT = 0;
function moveTo(nx, ny) {
  if (!selfSmooth) return false;
  ray.setFromCamera(new THREE.Vector2(nx, ny), camera);
  let surfaces;
  if (TM.useBakedFloor) {
    surfaces = TM.group.children[0].children;
    if (TM.rift) surfaces = surfaces.filter((mesh) => mesh.userData.riftBsp);
  }
  else {
    TM.plaza?.updateWorldMatrix(true, false);
    surfaces = [TM.plaza, GEO.on && GEO.surface, GEO.on && GEO.fill, ground.visible && ground, pavePlane.visible && pavePlane].filter(Boolean);
    if ((TM.terrain || (GEO.on && GEO.real)) && TM.entry && !TM.plaza) {
      surfaces.push(...TM.group.children[0].children.filter((mesh) => mesh.visible && mesh.material.visible));
    }
  }
  const hits = ray.intersectObjects(surfaces, false);
  for (const hit of hits) {
    if (hit.distance > 120) break;
    if (TM.useBakedFloor && (hit.face.normal.y <= 0.55 || (TM.flat != null && Math.abs(hit.point.y) >= 3))) continue;
    const p = hit.point;
    const x = Math.round(selfSmooth.x + p.x / K), y = Math.round(selfSmooth.y + p.z / K);
    let floorZ = selfSmooth.z + p.y / K;
    let z = Math.round(floorZ);
    const fallback = hit.object === pavePlane || hit.object === ground;
    const generated = fallback || hit.object === GEO.surface || hit.object === GEO.fill;
    if (TM.terrain) {
      const [left, bottom, right, top] = TM.terrain.bounds;
      if (generated && x >= left && x <= right && y >= bottom && y <= top) continue;
    }
    if (TM.rift && TM.useBakedFloor) {
      if (!TM.rift.canMove(selfSmooth, x, y, floorZ)) return false;
      const navZ = navigationHeight(x, y, floorZ, 32);
      z = navZ ?? Math.round(floorZ + 32);
    }
    if (TM.plaza && GEO.on) {
      const authored = hit.object === TM.plaza;
      const navZ = navigationHeight(x, y, fallback ? selfSmooth.z : floorZ, fallback ? 0 : authored ? 32 : 12);
      if (navZ === null) continue;
      if (!authored && giranPlazaFloor(x, y, navZ) !== null) continue;
      z = navZ;
      if (fallback) floorZ = navZ - 12;
    } else if (TM.terrain) {
      if (hit.face.normal.y <= 0.55) continue;
      if (fallback) floorZ = selfSmooth.z;
      const navZ = navigationHeight(x, y, floorZ, 32);
      if (navZ === null && GEO.on) continue;
      z = navZ ?? Math.round(floorZ + 32);
      if (fallback) floorZ = z - 32;
    } else if (GEO.on && GEO.real && !TM.useBakedFloor) {
      if (hit.face.normal.y <= 0.55) continue;
      // The lower paved plane is a render fallback. On it, select the
      // nearby navigable layer instead of sending the plane's Z to the game.
      const navZ = navigationHeight(x, y, fallback ? selfSmooth.z : floorZ, fallback ? 0 : 8);
      if (navZ === null) continue;
      z = navZ;
      if (fallback) floorZ = navZ - 4;
    }
    moveWorld = { x, y, z: Math.round(floorZ) };
    moveT = performance.now();
    parent.postMessage({ l2battle: 'move', x, y, z }, '*');
    return true;
  }
  return false;
}
function drawMoveMark(now) {
  const m = moveMark.material; if (!moveWorld || !selfSmooth) { m.opacity = 0; return; }
  const dx = moveWorld.x - selfSmooth.x, dy = moveWorld.y - selfSmooth.y, age = now - moveT;
  if (age > 8000 || (age > 600 && Math.hypot(dx, dy) < 40)) { moveWorld = null; m.opacity = 0; return; }
  moveMark.position.set(dx * K, (moveWorld.z - selfSmooth.z) * K + 0.06, dy * K);
  const pulse = 1 + 0.15 * Math.sin(now / 120); moveMark.scale.set(pulse, pulse, pulse); m.opacity = 0.85;
}

// ---------- frame ----------
let previousInterval = 0;
const mobView = new THREE.Frustum(), mobVP = new THREE.Matrix4(), mobBounds = new THREE.Sphere();
function battleInterval(timestamp) {
  if (!document.hasFocus() && !ptrs.size) return 1000 / 10;
  if (ptrs.size || timestamp < interactUntil || timestamp < activeUntil) return 1000 / 30;
  return 1000 / 15;
}
let frameId = 0, frameTimer = 0, nextFrameAt = 0, lastFrameAt = null;
const camTarget = new THREE.Vector3(0, 1, 0);
const tmp = new THREE.Vector3();
function scheduleNextFrame(delayMs) {
  if (document.hidden || frameId || frameTimer) return;
  if (delayMs > 6) {
    frameTimer = setTimeout(() => {
      frameTimer = 0;
      if (!document.hidden && !frameId) frameId = requestAnimationFrame(frame);
    }, Math.floor(delayMs - 4));
  } else {
    frameId = requestAnimationFrame(frame);
  }
}
function updateFrameLoop() {
  if (document.hidden) {
    cancelAnimationFrame(frameId);
    frameId = 0;
    clearTimeout(frameTimer);
    frameTimer = 0;
    nextFrameAt = 0;
    lastFrameAt = null;
  } else if (!frameId && !frameTimer) {
    frameId = requestAnimationFrame(frame);
  }
}
document.addEventListener('visibilitychange', updateFrameLoop);

// The hall floor is immutable for the lifetime of its scene. Cache exact
// coordinates only, so a step onto a grate always gets a fresh sample.
function actorRiftFloor(en) {
  const { x, y, z } = en.wc;
  const last = en.floorSample;
  if (last && last.scene === TM.rift.floorFor && last.x === x && last.y === y && last.z === z) return last.value;
  const value = TM.rift.floorFor(en.wc);
  en.floorSample = { scene: TM.rift.floorFor, x, y, z, value };
  return value;
}

function frame(timestamp) {
  frameId = 0;
  if (document.hidden) return;
  // Keep the cadence aligned with vsync, including on 90/120 Hz displays.
  const frameInterval = battleInterval(timestamp);
  if (previousInterval !== frameInterval) {
    previousInterval = frameInterval;
    nextFrameAt = 0;
  }
  if (timestamp + 1 < nextFrameAt) {
    scheduleNextFrame(nextFrameAt - timestamp);
    return;
  }
  nextFrameAt = nextFrameAt && timestamp - nextFrameAt < frameInterval
    ? nextFrameAt + frameInterval
    : timestamp + frameInterval;
  const w = cv.clientWidth, h = cv.clientHeight;
  const pr = renderScale();
  const overlayDpr = displayDpr;
  if (renderer.getPixelRatio() !== pr) renderer.setPixelRatio(pr);
  if (!w || !h) { lastFrameAt = null; scheduleNextFrame(frameInterval); return; }
  if (cv.width !== Math.floor(w * pr) || cv.height !== Math.floor(h * pr)) { renderer.setSize(w, h, false); camera.aspect = w / Math.max(h, 1); camera.updateProjectionMatrix(); }
  if (ov.width !== Math.floor(w * overlayDpr) || ov.height !== Math.floor(h * overlayDpr)) { ov.width = Math.floor(w * overlayDpr); ov.height = Math.floor(h * overlayDpr); }
  const now = performance.now();
  const elapsed = lastFrameAt === null ? 0 : (now - lastFrameAt) / 1000;
  lastFrameAt = now;
  const dt = Math.min(.11, elapsed);
  if (FX.count() || fx.length || waves.length || projs.length || parts.length) wakeBattle();
  for (const en of ents.values()) {
    const progress = Math.min(1, (now - en.t0) / (en.moveMs || POLL));
    const u = en.braking ? progress + 0.55 * progress * (1 - progress) : progress;
    en.pw = en.pw || { ...en.wc };
    en.pw.x = en.wc.x; en.pw.y = en.wc.y;
    en.wc.x = en.wf.x + (en.wt.x - en.wf.x) * u; en.wc.y = en.wf.y + (en.wt.y - en.wf.y) * u; en.wc.z = en.wf.z + (en.wt.z - en.wf.z) * u;
  }
  const me0 = ents.get(selfId); const SW = me0 ? me0.wc : ORIGIN;
  smoothSelf(SW);
  for (const en of ents.values()) {
    if (!en.obj) continue;
    if (en.deathAt != null) {
      if (now >= en.deathAt + mobFallTime(en) + CORPSE_MS) { removeEnt(en.id); continue; }
      if (en.model?.anims.death) {
        const key = animKey(en);
        if (key) setAnim(en, key);
      }
    }
    const floor = TM.plaza ? giranPlazaFloor(en.wc.x, en.wc.y, en.wc.z) : null;
    const riftFloor = TM.rift && TM.useBakedFloor
      ? (en.id === selfId ? selfSmooth.z : actorRiftFloor(en))
      : null;
    const authoredFloor = TM.floorAt
      ? (en.id === selfId ? selfSmooth.z : townActorFloor(en.wc.x, en.wc.y, en.wc.z))
      : null;
    const dzw = TM.flat != null ? 0 : (riftFloor ?? authoredFloor ?? floor ?? en.wc.z) - selfSmooth.z;
    en.x = (en.wc.x - SW.x) * K; en.z = (en.wc.y - SW.y) * K;
    en.y = GEO.on || TM.plaza || TM.rift ? dzw * K : Math.max(-4, Math.min(4, dzw * K * 0.5));
    en.obj.position.set(en.x, en.y, en.z);
    const mvx = (en.wc.x - en.pw.x) * K, mvz = (en.wc.y - en.pw.y) * K;
    const spd = elapsed > 0 ? Math.hypot(mvx, mvz) / elapsed : 0; // metres per second on screen
    const travelling = en.visMove ? spd > 0.35 : spd > 0.9;
    if (travelling) en.lastTravelAt = now;
    const vm = travelling || (en.act === 'move' && now - en.lastTravelAt < 140);
    if ((!en.offscreen || en.id === selfId) && (vm || en.act === 'atk' || en.act === 'cast' || en.attackMotion || en.castMotion || en.deathAt != null)) wakeBattle();
    const attackEnded = en.attackMotion && (now >= en.attackMotion.until || en.act !== 'atk');
    if (attackEnded) en.attackMotion = null;
    const cast = en.castMotion;
    const castEnded = cast && (now >= cast.until || en.act === 'dead');
    if (castEnded) en.castMotion = null;
    else if (cast && en.model?.mixers.length) {
      const phase = castPhase(en, now);
      if (phase && en.animTiming !== phase) setAnim(en, phase.key);
    }
    if (vm !== en.visMove || castEnded || attackEnded) { en.visMove = vm; if (en.model && en.model.mixers.length) { const k2 = animKey(en); if (k2) setAnim(en, k2); } }
    let want = null;
    const facingTarget = en.castMotion?.target ?? en.tgt;
    const tg = ents.get(facingTarget) || (en.kind === 'self' && !en.castMotion && ents.get(targetId));
    if (travelling && !en.castMotion && en.act !== 'atk' && en.act !== 'cast' && en.act !== 'dead') want = Math.atan2(mvx, mvz);
    else if (tg && tg !== en && en.act !== 'move' && en.act !== 'dead' && Math.hypot(tg.x - en.x, tg.z - en.z) > 0.05) want = Math.atan2(tg.x - en.x, tg.z - en.z);
    else if (Math.hypot(mvx, mvz) > 0.004) want = Math.atan2(mvx, mvz);
    else if (en.h != null) { const a = en.h / 65536 * Math.PI * 2; want = Math.atan2(Math.cos(a), Math.sin(a)); }
    if (want != null) {
      const difference = want - en.rot;
      const turn = Math.atan2(Math.sin(difference), Math.cos(difference));
      en.rot += turn * (1 - Math.exp(-elapsed * (vm ? 22 : 12)));
    }
    if (FREEZE != null) en.rot = FREEZE;
    if (en.model) en.model.root.rotation.y = en.rot + (en.model.mob ? en.model.yaw + MOB_YAW : en.model.mixers.length ? MODEL_YAW : 0);
    if (en.animTiming) {
      const time = castClipTime(en.animTiming, now);
      en.actions.forEach((action) => { action.time = time; });
    }
    if (en.model) {
      const { root, mixers, stanceGround, stancePivot, idleUpright, anims, runProfile } = en.model;
      const runAction = anims.move && mixers[0]?.existingAction(anims.move);
      const running = en.kind !== 'mob' && runAction && en.clip === anims.move;
      const animationDt = running ? Math.min(elapsed, 0.15) : dt;
      if (running) {
        const stepTime = runProfile ? Math.hypot(mvx, mvz) / runProfile.speed : 0;
        en.actions?.forEach((action) => {
          action.setEffectiveTimeScale(runProfile ? 0 : en.moveRate ?? 1);
          if (runProfile) action.time = (action.time + stepTime) % anims.move.duration;
        });
      }
      // Keep combat and locomotion at full cadence. Only sample distant
      // idle mobs (or offscreen entities) less often, carrying elapsed time to the next sample.
      const idleMob = en.kind === 'mob' && !vm && en.act === 'idle' && !en.animTiming
        && !en.attackMotion && !en.castMotion && en.deathAt == null
        && !en.raid && en.id !== selId && en.id !== targetId;
      const offscreenThrottle = en.offscreen && en.kind !== 'self' && !en.animTiming;
      const interval = offscreenThrottle ? .4 : !idleMob ? 0 : en.offscreen ? .4 : en.x * en.x + en.z * en.z > 225 ? .095 : 0;
      const step = animationDt + (en.skippedTime || 0);
      if (step >= interval) {
        en.skippedTime = 0;
        for (const mixer of mixers) mixer.update(step);
      } else en.skippedTime = step;
      if (stanceGround?.size) {
        // Follow the animation crossfade so settling onto the floor stays smooth.
        let y = 0, idleWeight = 0;
        for (const [clip, offset] of stanceGround) {
          const action = mixers[0].existingAction(clip);
          if (!action?.isScheduled()) continue;
          const weight = action.getEffectiveWeight();
          y += offset * weight;
          if (clip === anims.idle) idleWeight = weight;
        }
        if (runProfile && runAction?.isScheduled()) y += runProfile.groundOffset * runAction.getEffectiveWeight();
        root.position.y = y;
        stancePivot.quaternion.identity().slerp(idleUpright, idleWeight);
      }
    }
    if (en.deathAt != null && en.model?.fallPivot && !en.model.anims.death) {
      const angle = THREE.MathUtils.smoothstep(now - en.deathAt, 0, FALL_MS) * Math.PI / 2;
      en.model.fallPivot.rotation.z = angle;
      en.model.fallPivot.position.y = Math.sin(angle) * en.model.fallClearance;
    } else if (en.model?.proc) {
      const bob = en.act === 'atk' ? Math.sin(now / 90) * 0.12 : Math.sin(now / 420 + en.x) * 0.03;
      en.model.proc.position.y = Math.max(0, bob);
    }
    if (en.spin) en.spin.rotation.y += dt * 2;
    if (en.ring) {
      const sel = en.id === selId || en.id === targetId;
      en.ring.material.opacity = en.deathAt != null ? 0 : en.act === 'dead' ? 0.2 : sel ? 0.95 : en.ringStyle === 'champ' ? 0.85 : 0.55;
      en.ring.scale.setScalar(sel ? 1.25 + Math.sin(now / 200) * 0.06 : 1);
    }
  }
  FX.update(Math.min(0.25, elapsed)); // use the actual render interval
  for (const en of ents.values()) if (en.castFx) castEmit(en, now, dt);
  for (let i = waves.length - 1; i >= 0; i--) {
    const w = waves[i], en = ents.get(w.id); const age = now - w.t;
    if (age < 0) { w.m.visible = false; continue; }
    if (age > w.life || !en || !en.obj) { scene.remove(w.m); w.m.material.dispose(); waves.splice(i, 1); continue; }
    const u = age / w.life; w.m.visible = true;
    w.m.scale.setScalar(w.r0 + (w.r1 - w.r0) * (1 - Math.pow(1 - u, 2)));
    w.m.position.set(en.obj.position.x, en.obj.position.y + 0.06 + w.rise * u, en.obj.position.z);
    w.m.material.opacity = 0.85 * (1 - u);
  }
  // particles
  let pn = 0;
  for (let i = parts.length - 1; i >= 0; i--) {
    const p = parts[i]; if (now < p.t) continue;
    const age = now - p.t; if (age > p.life) { parts.splice(i, 1); continue; }
    p.vy += p.g * dt; p.x += p.vx * dt; p.y += p.vy * dt; p.z += p.vz * dt;
    const f = 1 - age / p.life; const o = pn * 3;
    pPos[o] = p.x; pPos[o + 1] = p.y; pPos[o + 2] = p.z; pCol[o] = p.r * f; pCol[o + 1] = p.g2 * f; pCol[o + 2] = p.b * f; pn++;
  }
  pGeo.setDrawRange(0, pn);
  if (pn) {
    const posAttr = pGeo.attributes.position, colAttr = pGeo.attributes.color;
    posAttr.clearUpdateRanges(); posAttr.addUpdateRange(0, pn * 3); posAttr.needsUpdate = true;
    colAttr.clearUpdateRanges(); colAttr.addUpdateRange(0, pn * 3); colAttr.needsUpdate = true;
  }
  for (let i = projs.length - 1; i >= 0; i--) {
    const pr2 = projs[i]; const a = ents.get(pr2.from), b = ents.get(pr2.to);
    const u = (now - pr2.t) / pr2.dur; if (!a || !b || u > 1) { if (b && u > 1) { burst(pr2.to, 14, [pr2.col, 0xffffff], { speed: 3, size: 0.06 }); addWave(pr2.to, pr2.col, { life: 520, r0: 0.3, r1: 2.2 }); } scene.remove(pr2.m); pr2.m.material.dispose(); projs.splice(i, 1); continue; }
    pr2.m.visible = u >= 0; if (u < 0) continue;
    const p0 = a.obj.position.clone(); p0.y += 1.3; const p1 = b.obj.position.clone(); p1.y += (b.height || 1.9) * 0.6;
    pr2.m.position.lerpVectors(p0, p1, u); pr2.m.position.y += Math.sin(u * Math.PI) * 1.2;
    pr2.m.scale.setScalar(0.8 + Math.sin(now / 60) * 0.15);
    for (let q = 0; q < 2; q++) { tmpC.set(pr2.col); parts.push({ x: pr2.m.position.x + (Math.random() - 0.5) * 0.15, y: pr2.m.position.y + (Math.random() - 0.5) * 0.15, z: pr2.m.position.z + (Math.random() - 0.5) * 0.15, vx: (Math.random() - 0.5) * 0.4, vy: (Math.random() - 0.5) * 0.4, vz: (Math.random() - 0.5) * 0.4, r: tmpC.r, g2: tmpC.g, b: tmpC.b, t: now, life: 380, g: 0 }); }
  }
  // camera
  const cameraNear = TM.useBakedFloor && TM.rift ? RIFT_NEAR : OUTDOOR_NEAR;
  const cameraFar = indoorLight ? 130 : 95;
  if (!indoorLight) scene.fog.far = 85;
  if (camera.near !== cameraNear || camera.far !== cameraFar) {
    camera.near = cameraNear;
    camera.far = cameraFar;
    camera.updateProjectionMatrix();
  }
  const me = ents.get(focusId || selfId); const mp = me && me.obj ? me.obj.position : new THREE.Vector3();
  if (cam.auto && me) {
    const tg = targetId !== '0' && ents.get(targetId);
    const want = tg ? Math.atan2(tg.x - me.x, tg.z - me.z) : me.rot;
    const behind = Math.atan2(-Math.cos(want), -Math.sin(want)); // camera sits behind the hero, looking where it faces
    const d = Math.atan2(Math.sin(behind - cam.yaw), Math.cos(behind - cam.yaw)); cam.yaw += d * Math.min(1, dt * 1.5);
  }
  tmp.set(mp.x, mp.y + 1.1, mp.z);
  if (camTarget.distanceToSquared(tmp) < 1e-6) camTarget.copy(tmp);
  else camTarget.lerp(tmp, Math.min(1, dt * 6));
  const cp = Math.cos(cam.pitch);
  camera.position.set(camTarget.x + Math.cos(cam.yaw) * cp * cam.dist, camTarget.y + Math.sin(cam.pitch) * cam.dist, camTarget.z + Math.sin(cam.yaw) * cp * cam.dist);
  if (now < shake + 260) { const s = (1 - (now - shake) / 260) * 0.25; camera.position.x += (Math.random() - 0.5) * s; camera.position.y += (Math.random() - 0.5) * s; }
  camera.lookAt(camTarget);
  camera.updateMatrixWorld();
  TM.walls?.update(camera.position, me?.obj ? mp : null, me?.height || 1.9, now, camera);
  GEO.walls?.update(camera.position, GEO.group.visible && me?.obj ? mp : null, me?.height || 1.9, now, camera);
  drawMoveMark(now);
  moveMark.visible = moveMark.material.opacity > 0;
  pavePlane.visible = !!(!TM.useBakedFloor && !TM.terrain && GEO.on && GEO.real && GEO.paveTex);
  if (pavePlane.visible) {
    pavePlane.position.set(mp.x, GEO.groundY + 0.35, mp.z);
    pavePlane.material.color.setRGB(...GEO.paveTint);
    if (pavePlane.material.map !== GEO.paveTex) {
      GEO.paveTex.repeat.set(80, 80);
      pavePlane.material.map = GEO.paveTex;
      pavePlane.material.needsUpdate = true;
    }
  }
  ground.visible = !TM.useBakedFloor && !pavePlane.visible; ground.position.set(mp.x, GEO.on ? Math.min(0, GEO.groundY) : 0, mp.z); terrU.fogColor.value.copy(scene.fog.color); terrU.fogNear.value = scene.fog.near; terrU.fogFar.value = scene.fog.far;
  mobRings.count = 0;
  mobView.setFromProjectionMatrix(mobVP.multiplyMatrices(camera.projectionMatrix, camera.matrixWorldInverse));
  for (const en of ents.values()) {
    if (!en.obj || (en.kind !== 'mob' && en.kind !== 'player' && en.kind !== 'party')) continue;
    const h = en.height || 2;
    mobBounds.center.copy(en.obj.position);
    mobBounds.center.y += h / 2;
    mobBounds.radius = Math.max(3, h * 1.6);
    en.offscreen = en.id !== selfId && !en.raid && en.id !== targetId && en.id !== selId && !mobView.intersectsSphere(mobBounds);
    // Three updates invisible descendants too. Detach hidden rigs until
    // their bounding sphere returns, keeping entity and event state live.
    en.obj.visible = !en.offscreen;
    if (en.ring) {
      const batch = en.kind === 'mob' && en.ringStyle === 'mob' && en.ring.material.opacity === .55
        && mobRings.count < mobRings.instanceMatrix.count;
      en.ring.visible = !batch && en.deathAt == null;
      if (batch && !en.offscreen) {
        const p = en.obj.position;
        mobRings.setMatrixAt(mobRings.count++, ringMatrix.makeTranslation(p.x, p.y + en.ring.position.y, p.z));
      }
    }
    if (en.offscreen && en.obj.parent === scene) scene.remove(en.obj);
    else if (!en.offscreen && !en.obj.parent) scene.add(en.obj);
  }
  mobRings.visible = mobRings.count > 0;
  if (mobRings.visible) {
    mobRings.instanceMatrix.clearUpdateRanges();
    mobRings.instanceMatrix.addUpdateRange(0, mobRings.count * 16);
    mobRings.instanceMatrix.needsUpdate = true;
  }
  townCull();
  backdrop.render(camera, TM.group, TM.useBakedFloor && TM.rift?.visibleRoomMeshes());
  drawOverlay(now, w, h, overlayDpr);
  scheduleNextFrame(Math.max(0, nextFrameAt - performance.now()));
}

// ---------- overlay: names, HP bars, damage numbers ----------
const COLS = { self: '#f0c46c', party: '#6aa6ff', player: '#4fd18b', mob: '#ff7b7f', raid: '#c4a5ff', drop: '#f0c46c' };
const ovPos = new THREE.Vector3();
const overlayList = [];
function drawOverlay(now, w, h, overlayDpr) {
  const c = octx; c.setTransform(overlayDpr, 0, 0, overlayDpr, 0, 0); c.clearRect(0, 0, w, h);
  c.textAlign = 'center'; c.textBaseline = 'alphabetic';
  let lastFont = '';
  const setFont = (f) => { if (f !== lastFont) { c.font = f; lastFont = f; } };
  overlayList.length = 0;
  for (const e of ents.values()) {
    if (!e.obj || e.offscreen || e.deathAt != null) continue;
    ovPos.copy(e.obj.position); ovPos.y += (e.height || 1.9) + 0.15;
    const s = screenOf(ovPos, w, h);
    if (s[2] < 1 && s[0] > -120 && s[0] < w + 120 && s[1] > -60 && s[1] < h + 60) {
      overlayList.push([e, s[0], s[1], s[2]]);
    }
  }
  overlayList.sort((a, b) => b[3] - a[3]);
  for (let i = 0; i < overlayList.length; i++) {
    const [en, x, y, z] = overlayList[i];
    const near = Math.round(Math.max(0.55, Math.min(1.1, 1.5 - z * 0.9)) * 40) / 40;
    const sel = en.id === selId || en.id === targetId;
    if (en.kind === 'drop') { if (cam.dist < 30) { setFont(`600 ${10 * near}px system-ui`); c.fillStyle = 'rgba(240,196,108,.85)'; c.fillText(en.name + (en.count > 1 ? ' ×' + en.count : ''), x, y + 10); } continue; }
    const col = en.kind === 'mob' && en.raid && !en.champ ? COLS.raid : COLS[en.kind];
    const showName = sel || en.kind !== 'mob' || cam.dist < 26;
    const bw = 46 * near, bh = 4.5 * near;
    if (en.act !== 'dead') {
      c.fillStyle = 'rgba(0,0,0,.6)'; c.fillRect(x - bw / 2 - 1, y - 1, bw + 2, bh + 2);
      c.fillStyle = en.kind === 'mob' ? '#e5484d' : '#3fbf6f'; c.fillRect(x - bw / 2, y, bw * Math.max(0, Math.min(100, en.hp)) / 100, bh);
    }
    if (showName) {
      setFont(`${sel ? 800 : 650} ${11.5 * near}px system-ui`); c.lineWidth = 3; c.strokeStyle = 'rgba(0,0,0,.85)';
      const t = (en.kind === 'mob' && en.level ? en.level + ' · ' : '') + (en.name || '');
      c.strokeText(t, x, y - 4); c.fillStyle = en.act === 'dead' ? '#7a8294' : col; c.fillText(t, x, y - 4);
    }
    if (en.cast && en.act === 'cast') { setFont(`600 ${10 * near}px system-ui`); c.fillStyle = '#a9d1ff'; c.fillText('✦ ' + en.cast, x, y - 17 * near); }
  }
  for (let i = fx.length - 1; i >= 0; i--) {
    const f = fx[i]; const age = now - f.t; if (age < 0) continue; const life = f.skill ? 1500 : 1100; if (age > life) { fx.splice(i, 1); continue; }
    const en = ents.get(f.id); if (!en || !en.obj) continue;
    ovPos.copy(en.obj.position); ovPos.y += (en.height || 1.9) + 0.35; const [x, y, z] = screenOf(ovPos, w, h); if (z > 1) continue;
    const u = age / life; const yy = y - 18 - u * 46; const a = u < 0.75 ? 1 : 1 - (u - 0.75) / 0.25;
    c.globalAlpha = a; c.lineWidth = 4; c.strokeStyle = 'rgba(0,0,0,.8)';
    const sz = f.big ? 22 * (1 + Math.max(0, 0.35 - u) * 1.4) : f.skill ? 12.5 : 15;
    setFont(`900 ${sz}px system-ui`); c.strokeText(f.txt, x + f.ox, yy); c.fillStyle = f.col; c.fillText(f.txt, x + f.ox, yy);
    if (f.sub) { setFont('700 9.5px system-ui'); c.lineWidth = 3; c.strokeText(f.sub, x + f.ox, yy + 12); c.fillStyle = 'rgba(230,236,255,.85)'; c.fillText(f.sub, x + f.ox, yy + 12); }
    c.globalAlpha = 1;
  }
}
updateFrameLoop();
parent.postMessage({ l2battle: 'ready' }, '*');
window.__l2b = { FX, ents, cam, GEO, TM, scene, pavePlane, ground, setYaw: (v) => { MODEL_YAW = v; }, setMobYaw: (v) => { MOB_YAW = v; }, freeze: (v) => { FREEZE = v; }, focus: (n) => { const e = [...ents.values()].find((x) => x.name === n); focusId = e ? e.id : null; }, ingest };
