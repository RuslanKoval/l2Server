// Plays the client's own skill effects (baked by fx_bake/fx_bake.py from system/lineageeffect.u).
// An effect is a set of sprite and mesh emitters; this is a small interpreter of the Unreal particle emitter settings:
// spawn rate, lifetime, start size / velocity / location, colour and size over life, fades, spin, flipbook frames.
import * as THREE from 'three';
import { skillKey } from './skill-visuals.js';

const K = 0.04; // scene metres per client unit
function rnd(range) {
  if (typeof range === 'number') return range;
  const min = range?.[0] ?? range?.Min ?? 0;
  const max = range?.[1] ?? range?.Max ?? 0;
  return min + (max - min) * Math.random();
}
const rv = (v) => (v ? [rnd(v[0]), rnd(v[1]), rnd(v[2])] : [0, 0, 0]);
const lerp = (a, b, t) => a + (b - a) * t;
const repeatCurve = (t, repeats) => repeats > 1 ? (t * repeats) % 1 : t;
// UE2 emitters default to Translucent. Fully opaque glow maps use black
// as the neutral color, including when the exporter labels them AlphaBlend.
function blendOf({ ds = 3, flat }) {
  if (ds === 2 || ds === 5) {
    return {
      blending: THREE.CustomBlending,
      blendSrc: ds === 5 ? THREE.ZeroFactor : THREE.DstColorFactor,
      blendDst: ds === 5 ? THREE.OneMinusSrcColorFactor : THREE.ZeroFactor,
      blendSrcAlpha: THREE.ZeroFactor,
      blendDstAlpha: THREE.OneFactor,
    };
  }
  return { blending: ds === 0 || ds === 1 ? (flat === 0 ? THREE.AdditiveBlending : THREE.NormalBlending) : THREE.AdditiveBlending };
}

const combine = `
  vec4 blendParticle(vec4 rgba, float style) {
    if (style == 5.0) return vec4(rgba.rgb * rgba.a, rgba.a);
    if (style == 2.0) return vec4(mix(vec3(1.0), rgba.rgb, rgba.a), rgba.a);
    return rgba;
  }
`;

function curve(list, t) { // piecewise linear, list = [[time, v...], ...]
  if (!list || !list.length) return null;
  if (t <= list[0][0]) return list[0];
  for (let i = 1; i < list.length; i++) {
    if (t <= list[i][0]) { const a = list[i - 1], b = list[i], u = (t - a[0]) / Math.max(1e-6, b[0] - a[0]); return a.map((x, k) => (k === 0 ? t : lerp(x, b[k], u))); }
  }
  return list[list.length - 1];
}

export function createFx(scene, camera, renderer, base = '') {
  let DB = null, loading = null;
  const texCache = new Map(), meshCache = new Map(), running = [];
  const tl = new THREE.TextureLoader();
  const load = () => (loading = loading || fetch(base + 'fx/skills.json?v=2').then((r) => r.json()).then((j) => { DB = j; }).catch(() => { DB = {}; }));
  const getTex = (n, mesh = false) => {
    const key = mesh ? `mesh:${n}` : n;
    if (!texCache.has(key)) {
      const texture = tl.load(base + 'fx/tex/' + n + '.webp');
      texture.flipY = !mesh; // Baked mesh UVs use glTF's top-left texture origin.
      texture.colorSpace = THREE.SRGBColorSpace;
      texCache.set(key, texture);
    }
    return texCache.get(key);
  };
  const getMesh = (n) => {
    if (!meshCache.has(n)) {
      const g = new THREE.BufferGeometry(); meshCache.set(n, g);
      fetch(base + 'fx/mesh/' + n + '.json').then((r) => r.json()).then((m) => {
        const p = new Float32Array(m.p.length); for (let i = 0; i < p.length; i++) p[i] = m.p[i] * K; // already (x, up, y) like the scene
        g.setAttribute('position', new THREE.BufferAttribute(p, 3)); g.setAttribute('uv', new THREE.BufferAttribute(new Float32Array(m.uv), 2));
        g.setIndex(m.i); g.computeBoundingSphere();
      }).catch(() => { /* Keep an unavailable mesh hidden. */ });
    }
    return meshCache.get(n);
  };

  const spriteMat = (e, tex) => new THREE.ShaderMaterial({
    uniforms: { uTex: { value: tex }, uPx: { value: 400 }, uSub: { value: new THREE.Vector2(e.su || 1, e.sv || 1) }, uStyle: { value: e.ds ?? 3 } },
    vertexShader: `attribute vec2 aSize; attribute float aAng; attribute float aFrame; attribute vec4 aCol; uniform float uPx;
      varying vec4 vCol; varying vec2 vRatio; varying float vAng; varying float vFrame;
      void main() {
        vCol=aCol; vAng=aAng; vFrame=aFrame;
        float diameter=max(length(aSize), 0.001); vRatio=diameter/max(aSize, vec2(0.001));
        vec4 mv=modelViewMatrix*vec4(position,1.0); gl_Position=projectionMatrix*mv;
        gl_PointSize=clamp(diameter*uPx/max(0.1,-mv.z),1.0,420.0);
      }`,
    fragmentShader: `uniform sampler2D uTex; uniform vec2 uSub; uniform float uStyle;
      varying vec4 vCol; varying vec2 vRatio; varying float vAng; varying float vFrame;
      ${combine}
      void main() {
        vec2 c=gl_PointCoord-0.5; float s=sin(vAng), co=cos(vAng);
        c=vec2(co*c.x-s*c.y, s*c.x+co*c.y)*vRatio+0.5;
        if (any(lessThan(c, vec2(0.0))) || any(greaterThan(c, vec2(1.0)))) discard;
        float f=floor(vFrame); vec2 cell=vec2(mod(f,uSub.x), uSub.y-1.0-floor(f/uSub.x));
        vec2 uv=(vec2(c.x,1.0-c.y)+cell)/uSub;
        vec4 rgba=texture2D(uTex,uv)*vCol;
        if (rgba.a<0.003) discard;
        gl_FragColor=blendParticle(rgba, uStyle);
        #include <colorspace_fragment>
      }`,
    transparent: true, depthWrite: false, ...blendOf(e),
  });

  function meshMat(e, tex) {
    const material = new THREE.MeshBasicMaterial({
      map: tex, transparent: true, depthWrite: false, side: THREE.DoubleSide, ...blendOf(e),
    });
    if (e.ds === 2 || e.ds === 5) {
      material.customProgramCacheKey = () => `particle-${e.ds}`;
      material.onBeforeCompile = (shader) => {
        shader.fragmentShader = combine + shader.fragmentShader.replace(
          '#include <premultiplied_alpha_fragment>',
          `gl_FragColor = blendParticle(gl_FragColor, ${e.ds}.0);`,
        );
      };
    }
    return material;
  }

  function makeEmitter(e, fx) {
    const O = { e, t: -rnd(e.delay), spawned: 0, acc: 0, list: [], total: e.mp || (e.pps >= 500 ? 1 : 24), fx };
    O.resp = !!e.resp; O.pps = Math.max(0.5, e.pps || 10);
    if (e.k === 's') {
      const geo = new THREE.BufferGeometry(); const N = Math.min(O.total + 4, 140); O.N = N;
      for (const [n, s] of [['position', 3], ['aSize', 2], ['aAng', 1], ['aFrame', 1], ['aCol', 4]]) geo.setAttribute(n, new THREE.BufferAttribute(new Float32Array(N * s), s));
      geo.setDrawRange(0, 0);
      O.mat = spriteMat(e, getTex(e.tex)); O.obj = new THREE.Points(geo, O.mat); O.obj.frustumCulled = false;
    } else {
      O.geo = getMesh(e.mesh);
      O.meshes = [];
      for (let i = 0; i < Math.min(O.total + 2, 40); i++) {
        const m = new THREE.Mesh(O.geo, meshMat(e, e.tex ? getTex(e.tex, true) : null));
        m.visible = false; m.frustumCulled = false; fx.group.add(m); O.meshes.push(m);
      }
    }
    if (O.obj) fx.group.add(O.obj);
    return O;
  }

  function spawn(O) {
    const e = O.e, life = Math.max(0.05, rnd(e.life) || 1);
    const sz = e.size ? rv(e.size) : [1, 1, 1];
    const loc = rv(e.loc), off = e.off || [0, 0, 0], vel = rv(e.vel), acc = e.acc || [0, 0, 0];
    let px = off[0] + loc[0], py = off[1] + loc[1], pz = off[2] + loc[2];
    if (e.sph) { const r = rnd(e.sph); const a = Math.random() * 6.283, b = Math.acos(2 * Math.random() - 1); px += r * Math.sin(b) * Math.cos(a); py += r * Math.sin(b) * Math.sin(a); pz += r * Math.cos(b); }
    const cm = e.cm ? rv(e.cm) : [1, 1, 1];
    const frames = (e.su || 1) * (e.sv || 1);
    const firstFrame = Math.max(0, Math.min(frames - 1, e.ss0 || 0));
    const lastFrame = Math.max(firstFrame, Math.min(frames - 1, e.ss1 ?? frames - 1));
    const P = { age: 0, life, px, py, pz, vx: vel[0], vy: vel[1], vz: vel[2], sx: sz[0], sy: sz[1], sz: sz[2], cm,
      ang: rnd(e.spin?.[0]) * 6.283, ax: rnd(e.spin?.[1]) * 6.283, ay: rnd(e.spin?.[2]) * 6.283,
      w: e.sps ? rv(e.sps) : [0, 0, 0], frame0: e.rnd ? firstFrame + Math.floor(Math.random() * (lastFrame - firstFrame + 1)) : firstFrame, lastFrame, acc };
    O.list.push(P); O.spawned++;
  }

  function stepEmitter(O, dt, alive) {
    const e = O.e, before = O.t;
    O.t += dt;
    const drag = e.loss ? [Math.abs(rnd(e.loss[0])), Math.abs(rnd(e.loss[1])), Math.abs(rnd(e.loss[2]))] : null;
    for (let i = O.list.length - 1; i >= 0; i--) {
      const P = O.list[i]; P.age += dt;
      if (P.age >= P.life) { O.list.splice(i, 1); continue; }
      const a = P.acc;
      P.vx += a[0] * dt; P.vy += a[1] * dt; P.vz += a[2] * dt;
      if (drag) { P.vx *= 1 - Math.min(1, drag[0] * dt); P.vy *= 1 - Math.min(1, drag[1] * dt); P.vz *= 1 - Math.min(1, drag[2] * dt); }
      P.px += P.vx * dt; P.py += P.vy * dt; P.pz += P.vz * dt; P.ang += P.w[0] * 6.283 * dt; P.ax += P.w[1] * 6.283 * dt; P.ay += P.w[2] * 6.283 * dt;
    }
    // Each emitter gets its own emission window after its configured delay.
    const emission = Math.min(O.t, O.fx.dur) - Math.max(0, before);
    if (alive && emission > 0 && (O.resp || O.spawned < O.total)) {
      O.acc += emission * O.pps;
      if (e.pps >= 500 && O.spawned === 0) O.acc = Math.max(O.acc, O.total);
      while (O.acc >= 1 && O.list.length < (O.N || 40) - 2 && (O.resp || O.spawned < O.total)) { O.acc -= 1; spawn(O); }
      if (O.acc > 4) O.acc = 0;
    }
    return O.list.length > 0 || (alive && O.t < O.fx.dur && (O.resp || O.spawned < O.total));
  }

  const col = new THREE.Color();
  function drawEmitter(O, uPx) {
    const e = O.e, L = O.list;
    const tx = O.mat ? O.mat.uniforms.uTex.value : (O.meshes && O.meshes[0] && O.meshes[0].material.map);
    if ((e.tex && tx && !tx.image) || (e.k === 'm' && (!O.geo.index))) { if (O.obj) O.obj.geometry.setDrawRange(0, 0); if (O.meshes) O.meshes.forEach((m) => { m.visible = false; }); return; }
    for (let i = 0; i < L.length; i++) {
      const P = L[i], t = P.age / P.life;
      let sc = 1; if (e.uss !== false && e.ss) { const c = curve(e.ss, repeatCurve(t, e.ssr)); sc = c ? c[1] : 1; }
      let r = 1, g = 1, b = 1, al = 1;
      if (e.ucs !== false && e.cs) { const c = curve(e.cs, repeatCurve(t, e.csr)); if (c) { r = c[1] / 255; g = c[2] / 255; b = c[3] / 255; al = c[4] / 255; } }
      al *= e.op == null ? 1 : e.op;
      if (O.fx.flight) {
        al *= 1 - THREE.MathUtils.smoothstep(O.fx.t, O.fx.dur, O.fx.dur + 0.12);
        if (e.ds === 5) al *= 0.15;
      }
      const fadeOutStart = e.fos ?? 0;
      if (e.fi && e.fie > 0 && P.age < e.fie) al *= P.age / e.fie;
      if (e.fo && fadeOutStart < P.life && P.age > fadeOutStart) {
        al *= (P.life - P.age) / (P.life - fadeOutStart);
      }
      r *= P.cm[0]; g *= P.cm[1]; b *= P.cm[2];
      if (e.k === 's') {
        const geo = O.obj.geometry, A = geo.attributes; if (i >= O.N) break;
        A.position.setXYZ(i, P.px * K, P.pz * K, P.py * K);
        const spriteScale = sc * K * O.fx.group.scale.x;
        A.aSize.setXY(i, Math.abs(P.sx * spriteScale), Math.abs((e.uni ? P.sx : P.sy) * spriteScale));
        A.aAng.array[i] = P.ang;
        A.aFrame.array[i] = e.rnd ? P.frame0 : P.frame0 + Math.floor(t * (P.lastFrame - P.frame0 + 1));
        A.aCol.setXYZW(i, r, g, b, al);
      } else {
        const m = O.meshes[i]; if (!m) break; m.visible = true;
        m.position.set(P.px * K, P.pz * K, P.py * K); m.scale.set(P.sx * sc, P.sz * sc, P.sy * sc);
        m.rotation.set(P.ax, P.ang, P.ay); col.setRGB(r, g, b); m.material.color.copy(col); m.material.opacity = Math.min(1, al);
      }
    }
    if (e.k === 's') {
      const geo = O.obj.geometry, A = geo.attributes; geo.setDrawRange(0, Math.min(L.length, O.N));
      for (const k in A) A[k].needsUpdate = true; O.mat.uniforms.uPx.value = uPx;
    } else for (let i = L.length; i < O.meshes.length; i++) O.meshes[i].visible = false;
  }

  // play(): `anchor()` returns {x, y, z, yaw} in scene metres each frame (the effect follows it); `dur` limits looping emitters.
  function effect(skill, phase, category) {
    const key = skillKey(skill);
    const main = DB?.[key]?.[phase];
    if (!category || main?.cat === category) return main;
    return DB?.__variants?.[`${category}_${key}_${phase}`];
  }

  function play(skill, phase, anchor, dur = 2.0, category) {
    const run = (def) => {
      if (!def) return;
      const fx = { group: new THREE.Group(), emitters: [], t: 0, dur, anchor, flight: phase === 'fl' }; fx.group.name = 'fxgroup';
      scene.add(fx.group);
      for (const e of def.em) { try { fx.emitters.push(makeEmitter(e, fx)); } catch (err) { /* skip a broken emitter */ } }
      running.push(fx);
    };
    if (DB) { const d = effect(skill, phase, category); run(d); return Boolean(d); }
    load().then(() => run(effect(skill, phase, category)));
    return null;
  }
  const has = (skill, phase, category) => Boolean(phase ? effect(skill, phase, category) : DB?.[skillKey(skill)]);

  function update(dt) {
    if (!running.length) return;
    const uPx = 0.5 * renderer.domElement.height * camera.projectionMatrix.elements[5];
    for (let i = running.length - 1; i >= 0; i--) {
      const fx = running[i]; fx.t += dt;
      const a = fx.anchor();
      if (a) {
        fx.group.position.set(a.x, a.y, a.z);
        fx.group.rotation.y = a.yaw || 0;
        fx.group.scale.setScalar(a.scale ?? 1);
      }
      const alive = a && !a.stop;
      let any = false;
      for (const O of fx.emitters) { if (stepEmitter(O, dt, alive)) any = true; drawEmitter(O, uPx); }
      if (!any || (fx.flight && fx.t > fx.dur + 0.12)) {
        scene.remove(fx.group);
        for (const O of fx.emitters) { if (O.obj) { O.obj.geometry.dispose(); O.mat.dispose(); } if (O.meshes) O.meshes.forEach((m) => m.material.dispose()); }
        running.splice(i, 1);
      }
    }
  }
  const dbg = () => running.map((fx) => ({ pos: fx.group.position.toArray().map((x) => +x.toFixed(2)), t: +fx.t.toFixed(2), em: fx.emitters.map((O) => ({ k: O.e.k, n: O.e.tex || O.e.mesh, live: O.list.length, p0: O.list[0] && [O.list[0].px, O.list[0].py, O.list[0].pz].map((x) => +x.toFixed(1)), wp: O.meshes && O.meshes[0] ? O.meshes[0].position.toArray().map((x) => +x.toFixed(2)) : null })) }));
  return { play, update, has, load, dbg, count: () => running.length };
}
