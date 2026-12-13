// "My character" 3D viewer for the Telegram Mini App. Served from /l2m/viewer.html inside an iframe;
// the Mini App passes the character's look and paperdoll in the URL hash (JSON).
import * as THREE from 'three';
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';
import { OrbitControls } from 'three/addons/controls/OrbitControls.js';
import { MeshoptDecoder } from 'three/addons/libs/meshopt_decoder.module.js';

const $ = (id) => document.getElementById(id);
const setStatus = (t, err) => { const el = $('load'); if (el) { el.textContent = t; el.classList.toggle('err', !!err); } };

let data = {};
try { data = JSON.parse(decodeURIComponent(location.hash.slice(1)) || '{}'); } catch { data = {}; }
const look = data.look || {};
const eq = data.eq || {};

// Body model: Human / Orc mystics use separate skeletons (Magic / Shaman).
const RACE = { HUMAN: (m) => (m ? 'Magic' : 'Fighter'), ELF: () => 'Elf', DARK_ELF: () => 'DarkElf', ORC: (m) => (m ? 'Shaman' : 'Orc'), DWARF: () => 'Dwarf' };
const modelId = (look.female ? 'F' : 'M') + ((RACE[look.race] || RACE.HUMAN)(!!look.mystic));

const renderer = new THREE.WebGLRenderer({ canvas: $('cv'), antialias: true, alpha: true });
renderer.setPixelRatio(Math.min(2, window.devicePixelRatio || 1));
renderer.outputColorSpace = THREE.SRGBColorSpace;
renderer.toneMapping = THREE.ACESFilmicToneMapping;
renderer.toneMappingExposure = 1.05;
const scene = new THREE.Scene();
const camera = new THREE.PerspectiveCamera(32, 1, 0.05, 100);
camera.position.set(0.4, 1.3, 4.6);
const controls = new OrbitControls(camera, $('cv'));
controls.target.set(0, 0.98, 0);
controls.enableDamping = true; controls.enablePan = false;
controls.minDistance = 1.8; controls.maxDistance = 7.5;
controls.minPolarAngle = 0.35; controls.maxPolarAngle = 1.62;
controls.autoRotate = true; controls.autoRotateSpeed = 0.9;
$('cv').addEventListener('pointerdown', () => { controls.autoRotate = false; });

scene.add(new THREE.HemisphereLight(0xdde6ff, 0x2a2018, 1.5));
const keyL = new THREE.DirectionalLight(0xfff1dc, 2.5); keyL.position.set(2.5, 4, 3); scene.add(keyL);
const rimL = new THREE.DirectionalLight(0x8cb4ff, 1.6); rimL.position.set(-3, 2.2, -3); scene.add(rimL);
const fillL = new THREE.DirectionalLight(0xffd9a0, 0.5); fillL.position.set(0, 1, 4); scene.add(fillL);

// Pedestal with a soft glowing ring.
const ped = new THREE.Mesh(new THREE.CylinderGeometry(0.78, 0.9, 0.1, 64), new THREE.MeshStandardMaterial({ color: 0x181b24, roughness: 0.55, metalness: 0.4 }));
ped.position.y = -0.05; scene.add(ped);
const ringMat = new THREE.MeshBasicMaterial({ color: 0xf0c46c, transparent: true, opacity: 0.55 });
const ring = new THREE.Mesh(new THREE.TorusGeometry(0.84, 0.012, 8, 96), ringMat);
ring.rotation.x = Math.PI / 2; ring.position.y = 0.005; scene.add(ring);

const loader = new GLTFLoader().setMeshoptDecoder(MeshoptDecoder);
const texLoader = new THREE.TextureLoader();
const loadGltf = (u) => new Promise((res) => (u ? loader.load(u, res, undefined, () => res(null)) : res(null)));
const tex = (u) => { if (!u) return null; const t = texLoader.load(u); t.flipY = false; t.colorSpace = THREE.SRGBColorSpace; t.anisotropy = 4; return t; };
const mat = (map, { cut = false, metal = 0.15, rough = 0.7 } = {}) => new THREE.MeshStandardMaterial({ map, roughness: rough, metalness: metal, alphaTest: cut ? 0.35 : 0, side: THREE.DoubleSide });

const ARMOR_RE = /armor_(t\d+)_(ul|u|l|g|b)_i\d+/i;
const iconBase = (s) => String(s || '').toLowerCase().replace(/^icon\./, '').replace(/\.(png|webp)$/, '');
const norm = (s) => String(s || '').toLowerCase().replace(/[^a-z0-9]/g, '');

function pickParts(ch) {
  const want = {}; // part key -> texture id
  const take = (it, keys) => {
    const m = it && ARMOR_RE.exec(iconBase(it.icon));
    if (!m) return;
    const t = m[1].toLowerCase(); const p = m[2].toLowerCase();
    const parts = p === 'ul' ? ['u', 'l'] : [p];
    parts.filter((k) => keys.includes(k)).forEach((k) => { want[k] = t; });
  };
  const full = !!(eq.chest && /_ul_i\d+/i.test(iconBase(eq.chest.icon)));
  take(eq.chest, ['u', 'l']); take(eq.legs, ['l']); take(eq.gloves, ['g']); take(eq.feet, ['b']);
  // Missing slots wear the plainest no-grade outfit of this body model.
  const ngIds = Object.keys(ch.sets).filter((t) => ch.sets[t].g === 'NG').sort((a, b) => parseInt(a.slice(1), 10) - parseInt(b.slice(1), 10));
  const fallback = ngIds[0] || Object.keys(ch.sets)[0];
  const out = {}; const used = {};
  for (const k of ['u', 'l', 'g', 'b']) {
    let t = want[k];
    if (k === 'l' && full && t === want.u && ch.sets[t] && ch.sets[t].p.u && !ch.sets[t].p.l) continue; // full-body robe: its upper mesh is the whole outfit
    if (!t || !ch.sets[t] || !ch.sets[t].p[k]) t = fallback;
    const ent = ch.sets[t] && ch.sets[t].p[k];
    if (ent) { out[k] = ent; used[k] = { t, real: t === want[k], name: ch.sets[t].n }; }
  }
  return { parts: out, used };
}
const baseName = (n) => norm(String(n || '').split(' - ')[0].replace(/^(sealed|ancient|shadow item:)\s+/i, ''));
const icStem = (ic) => ic.replace(/_i\d+$/, '').replace(/^time_/, '');
function findByName(list, name) {
  const nm = baseName(name); if (!nm) return null;
  return list.find((w) => norm(w.n) === nm) || list.find((w) => norm(w.n) && nm.startsWith(norm(w.n))) || null;
}
function findItem(list, it) {
  if (!it) return null;
  const ic = iconBase(it.icon);
  const exact = list.find((w) => w.ic && w.ic === ic) || list.find((w) => norm(w.n) === baseName(it.name));
  if (exact) return exact;
  const near = (ic && list.find((w) => w.ic && icStem(w.ic) === icStem(ic))) || findByName(list, it.name);
  return near ? { ...near, approx: true } : null;
}

function enchantStyle(lv) {
  if (lv >= 16) return { c: 0xff2a1a, k: 1.0 };
  if (lv >= 13) return { c: 0xd946ef, k: 0.85 };
  if (lv >= 10) return { c: 0x6366f1, k: 0.7 };
  if (lv >= 7) return { c: 0x22c3ff, k: 0.55 };
  if (lv >= 4) return { c: 0xdbeafe, k: 0.35 };
  return null;
}

const mixers = []; let clips = []; let idleName = null; const current = new Map();
let glowMats = []; let glowLight = null; let glowK = 0;

function play(name) {
  if (!name) return;
  const low = name.toLowerCase();
  const once = /^(atk0|spatk|magic|social)/.test(low);
  for (const mx of mixers) {
    const clip = clips.find((c) => c.name.toLowerCase() === low); if (!clip) continue;
    const a = mx.clipAction(clip);
    a.setLoop(once ? THREE.LoopOnce : THREE.LoopRepeat, once ? 1 : Infinity); a.clampWhenFinished = once;
    const prev = current.get(mx); if (prev && prev !== a) prev.fadeOut(0.18);
    a.reset().fadeIn(0.18).play(); current.set(mx, a);
    if (once) { const back = (e) => { if (e.action === a) { mx.removeEventListener('finished', back); play(idleName); } }; mx.addEventListener('finished', back); }
  }
  document.querySelectorAll('#anims button').forEach((b) => b.classList.toggle('on', b.dataset.n === name));
}

async function main() {
  setStatus('Завантаження моделі…');
  const [ch, items] = await Promise.all([
    fetch(`chars/${modelId}.json`).then((r) => (r.ok ? r.json() : null)),
    fetch('items.json?v=2').then((r) => (r.ok ? r.json() : { weapons: [], shields: [] })),
  ]);
  if (!ch) { setStatus('Модель не знайдено: ' + modelId, true); return; }
  const { parts, used } = pickParts(ch);
  const dualNames = eq.weapon && String(eq.weapon.name || '').includes('*') ? eq.weapon.name.split('*') : null;
  let wpn = dualNames ? findByName(items.weapons, dualNames[0]) : findItem(items.weapons, eq.weapon);
  const wpnL = dualNames ? findByName(items.weapons, dualNames[1]) || wpn : null;
  if (dualNames && wpn) wpn = { ...wpn, grip: 'dual', bone: 'Weapon_R_Bone' };
  const twoHand = wpn && ['2hs', 'pole', 'bow', 'bowgun', 'fist', 'dual'].includes(wpn.grip);
  const shd = !twoHand ? findItem(items.shields, eq.shield) : null;
  const order = ['u', 'l', 'b', 'g'].filter((k) => parts[k]);

  const [armorG, faceG, hairG, hairAG, wpnG, shdG, animG] = await Promise.all([
    Promise.all(order.map((k) => loadGltf(parts[k][0]))),
    loadGltf(ch.face), loadGltf(ch.hair), loadGltf(ch.hairA), loadGltf(wpn && wpn.m), loadGltf(shd && shd.m), loadGltf(ch.anim),
  ]);
  // Second hand gets its own load: a skinned weapon cannot be shared between two bones via clone().
  const offHand = wpnL || (wpn && wpn.grip === 'fist' ? wpn : null);
  const wpnLG = offHand ? await loadGltf(offHand.m) : null;
  setStatus('Збираю персонажа…');
  const body = new THREE.Group();
  const meshes = [];
  order.forEach((k, i) => {
    const g = armorG[i]; if (!g) return;
    const [, t, t2] = parts[k];
    const m1 = mat(tex(t), { cut: /_ori\./.test(t || '') });
    const m2 = t2 && t2 !== '__HIDE__' ? mat(tex(t2), { cut: true }) : null;
    g.scene.traverse((o) => {
      if (!o.isMesh) return;
      const second = /_[12]$/.test((o.material && o.material.name) || '');
      if (second && t2 === '__HIDE__') { o.visible = false; return; }
      o.material = second && m2 ? m2 : m1; o.frustumCulled = false;
    });
    body.add(g.scene); meshes.push(g);
  });
  if (!meshes.length) { setStatus('Не вдалося завантажити броню', true); return; }
  const heads = [[faceG, ch.faceTex, false], [hairG, ch.hairTex, true], [ch.hairTexA ? hairAG : null, ch.hairTexA, true]].filter(([g]) => g); // front hair without its own texture renders as a black patch: skip it
  for (const [g, t, hair] of heads) {
    const m = mat(tex(t), { cut: hair });
    g.scene.traverse((o) => { if (o.isMesh) { o.material = m; o.frustumCulled = false; } });
    body.add(g.scene);
  }
  const box = new THREE.Box3().setFromObject(body);
  body.scale.setScalar(1.9 / Math.max(box.getSize(new THREE.Vector3()).y, 0.01));
  body.updateMatrixWorld(true);
  const upper = meshes[0].scene;
  const headBone = upper.getObjectByName('Bip01_head');
  if (headBone) for (const [g] of heads) { g.scene.traverse((o) => { if (o !== g.scene && o.name) o.name = '__head_' + o.name; }); headBone.attach(g.scene); }
  const b2 = new THREE.Box3().setFromObject(body); const c2 = b2.getCenter(new THREE.Vector3());
  body.position.set(-c2.x, -b2.min.y, -c2.z);
  scene.add(body);

  const ench = enchantStyle((eq.weapon && eq.weapon.enchant) || 0);
  const attach = (g, item, boneName, metal) => {
    if (!g || !item) return;
    const m = mat(tex(item.t), { cut: true, metal, rough: 0.38 });
    if (ench && metal > 0.55) { m.emissive = new THREE.Color(ench.c); m.emissiveMap = m.map; m.emissiveIntensity = ench.k; glowMats.push(m); }
    g.scene.traverse((o) => { if (o.isMesh) { o.material = m; o.frustumCulled = false; } });
    const bone = upper.getObjectByName(boneName) || upper.getObjectByName('Weapon_R_Bone');
    if (bone) bone.add(g.scene);
    return bone;
  };
  if (wpnG) {
    const bone = attach(wpnG, wpn, wpn.bone, 0.62);
    if (wpnLG) { attach(wpnLG, offHand, 'Weapon_L_Bone', 0.62); if (wpn.grip === 'fist') wpnLG.scene.rotation.z = Math.PI; }
    if (ench && bone) { glowLight = new THREE.PointLight(ench.c, 1.6 * ench.k, 2.2); bone.add(glowLight); glowK = ench.k; }
  }
  if (shdG) attach(shdG, shd, shd.bone || 'Shield_L_Bone', 0.56);

  // Animations: every armor part has its own skeleton, all driven by the same clips.
  clips = ((animG && animG.animations) || []);
  for (const g of meshes) mixers.push(new THREE.AnimationMixer(g.scene));
  const grip = (wpn && (wpn.grip === 'fist' ? 'hand' : wpn.grip)) || 'hand';
  const pick = (re) => { const c = clips.find((x) => re.test(x.name)); return c && c.name; };
  const g1 = (p) => pick(new RegExp(`^${p}_${grip}_`, 'i')) || pick(new RegExp(`^${p}_1hs_`, 'i'));
  idleName = (shd && pick(/^wait_shield_/i)) || g1('wait') || (clips[0] && clips[0].name);
  const menu = [['🧍', 'Стійка', idleName], ['⚔️', 'Бойова', g1('atkwait')], ['🏃', 'Біг', g1('run')], ['🗡', 'Удар', g1('atk01')],
    ['💥', 'Скіл', pick(/^spatk01_1hs_/i)], ['✨', 'Каст', pick(/^magicshot_/i)], ['🏆', 'Перемога', pick(/^social_victory_/i)], ['💃', 'Танець', pick(/^social_dance_/i)], ['🙇', 'Уклін', pick(/^social_bow_/i)]];
  const bar = $('anims');
  for (const [i, l, n] of menu) if (n) { const b = document.createElement('button'); b.innerHTML = `<span>${i}</span>${l}`; b.dataset.n = n; b.onclick = () => play(n); bar.appendChild(b); }
  play(idleName);

  // Caption: what the model actually wears (approximations marked).
  const PART = { u: 'Верх', l: 'Низ', g: 'Рукавиці', b: 'Чоботи' };
  const rows = [];
  const wearName = (k, it) => (it ? it.name : null);
  const slotItem = { u: eq.chest, l: eq.legs || eq.chest, g: eq.gloves, b: eq.feet };
  for (const k of ['u', 'l', 'g', 'b']) {
    const u = used[k]; if (!u) continue;
    const real = wearName(k, slotItem[k]);
    rows.push(`<div><b>${PART[k]}</b><span>${real ? escapeHtml(real) + (u.real ? '' : ' <i title="Модель цього предмета не знайдено — показано схожу">≈</i>') : '<i>без броні</i>'}</span></div>`);
  }
  if (eq.weapon) rows.push(`<div><b>Зброя</b><span>${escapeHtml(eq.weapon.name)}${eq.weapon.enchant > 0 ? ` <em>+${eq.weapon.enchant}</em>` : ''}${wpn ? (wpn.approx ? ' <i title="Точної моделі немає — показано схожу">≈</i>' : '') : ' <i>(модель не знайдено)</i>'}</span></div>`);
  if (eq.shield && !twoHand) rows.push(`<div><b>Щит</b><span>${escapeHtml(eq.shield.name)}${shd ? '' : ' <i>(модель не знайдено)</i>'}</span></div>`);
  $('wear').innerHTML = rows.join('');
  $('title').innerHTML = `${escapeHtml(look.name || '')} <small>Lv.${look.level || ''} · ${escapeHtml(ch.label || '')}</small>`;
  setStatus('');
  $('load').remove();
  if (window.parent !== window) window.parent.postMessage({ l2viewer: 'ready' }, '*');
}
function escapeHtml(s) { return String(s || '').replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c])); }

const clock = new THREE.Clock();
function frame() {
  const cv = $('cv'); const w = cv.clientWidth, h = cv.clientHeight;
  if (cv.width !== Math.floor(w * renderer.getPixelRatio()) || cv.height !== Math.floor(h * renderer.getPixelRatio())) { renderer.setSize(w, h, false); camera.aspect = w / h; camera.updateProjectionMatrix(); }
  const dt = clock.getDelta(); const t = clock.elapsedTime;
  for (const m of mixers) m.update(dt);
  ringMat.opacity = 0.4 + Math.sin(t * 1.6) * 0.15;
  if (glowMats.length) { const p = 0.75 + Math.sin(t * 3) * 0.25; glowMats.forEach((m) => { m.emissiveIntensity = 1.4 * glowK * p; }); if (glowLight) glowLight.intensity = 1.6 * glowK * p; }
  controls.update(); renderer.render(scene, camera);
  requestAnimationFrame(frame);
}
frame();
main().catch((e) => setStatus('Помилка: ' + e.message, true));
// The Mini App re-opens the viewer by changing only the hash: rebuild the scene for the new data.
window.addEventListener('hashchange', () => location.reload());
