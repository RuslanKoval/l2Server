"""Bake the client's skill effects (system/lineageeffect.u) for the 3D battle.
usage: fx_bake.py <client dir> <fxout dir (umodel export)> <out dir>
Effects are named <cat>_<skill>_<phase>: ca/cs/pr/pt = on the caster, fl = flight, ta/ra = on the target."""
import sys, os, re, json, struct, glob, math
import numpy as np
from PIL import Image
from upk import Pkg
import fxdec

client, fxout, out = sys.argv[1:4]
os.makedirs(out + '/tex', exist_ok=True); os.makedirs(out + '/mesh', exist_ok=True)
p = Pkg(os.path.join(client, 'system', 'lineageeffect.u'))
ix = {n: i for i, n in enumerate(p.names)}

CLS = re.compile(r'^([a-z0-9]+)_(.+)_(ca|cs|pr|pt|fl|ta|ra)$', re.I)
def draw_scale(e):
    b = p.b[e['off']:e['off'] + e['size']]; k = b.rfind(bytes([ix['DrawScale'], 0x24]))
    return round(struct.unpack_from('<f', b, k + 2)[0], 4) if k >= 0 else 1.0

files, qualified = {}, {}
for folder in (fxout, *sys.argv[4:]):
    for root, _, fs in os.walk(folder):
        package = os.path.relpath(root, folder).split(os.sep)[0].lower()
        for f in fs:
            path = os.path.join(root, f)
            files.setdefault(f.lower(), path)
            qualified.setdefault((package, f.lower()), path)

def tex_png(name):
    return files.get(name.lower() + '.png')

used_tex, used_mesh = {}, {}
def save_tex(name, source=None):
    if name in used_tex: return used_tex[name]
    src = source or tex_png(name)
    if not src: used_tex[name] = None; return None
    im = Image.open(src).convert('RGBA')
    if max(im.size) > 128: im = im.resize((min(128, im.size[0]), min(128, im.size[1])), Image.LANCZOS)
    a = np.asarray(im)[:, :, 3]
    flat = a.min() > 250  # no real alpha: the picture is meant for additive blending, black = transparent
    im.save(out + '/tex/%s.webp' % name, 'WEBP', quality=75)
    used_tex[name] = 0 if flat else 1
    return used_tex[name]

def save_mesh(name):
    if name in used_mesh: return used_mesh[name]
    src = files.get(name.lower() + '.gltf')
    if not src: used_mesh[name] = None; return None
    g = json.load(open(src)); binf = open(os.path.join(os.path.dirname(src), g['buffers'][0]['uri']), 'rb').read()
    def acc(i):
        a = g['accessors'][i]; bv = g['bufferViews'][a['bufferView']]
        comp = {'SCALAR': 1, 'VEC2': 2, 'VEC3': 3, 'VEC4': 4}[a['type']]
        dt = {5126: np.float32, 5123: np.uint16, 5125: np.uint32, 5121: np.uint8}[a['componentType']]
        off = bv.get('byteOffset', 0) + a.get('byteOffset', 0)
        arr = np.frombuffer(binf, dt, a['count'] * comp, off)
        return arr.reshape(-1, comp) if comp > 1 else arr
    P, U, I, base = [], [], [], 0
    mtex = None
    for m in g['meshes']:
        for pr in m['primitives']:
            if mtex is None and 'material' in pr: mtex = g['materials'][pr['material']].get('name')
            pos = acc(pr['attributes']['POSITION']).astype(np.float32) * 100.0  # metres -> client units
            uv = acc(pr['attributes']['TEXCOORD_0']).astype(np.float32) if 'TEXCOORD_0' in pr['attributes'] else np.zeros((len(pos), 2), np.float32)
            idx = acc(pr['indices']).astype(np.uint32) if 'indices' in pr else np.arange(len(pos), dtype=np.uint32)
            P.append(pos); U.append(uv); I.append(idx + base); base += len(pos)
    if not P: used_mesh[name] = None; return None
    P = np.concatenate(P); U = np.concatenate(U); I = np.concatenate(I)
    ext = (P.max(0) - P.min(0)).round(1).tolist()
    json.dump({'p': np.round(P, 2).flatten().tolist(), 'uv': np.round(U, 4).flatten().tolist(), 'i': I.tolist()}, open(out + '/mesh/%s.json' % name, 'w'), separators=(',', ':'))
    used_mesh[name] = {'ext': ext, 'mtex': mtex}
    return used_mesh[name]

def short(n): return n.split('.')[-1] if isinstance(n, str) else None
KEEP = {'MaxParticles': 'mp', 'InitialParticlesPerSecond': 'pps', 'RespawnDeadParticles': 'resp', 'DrawStyle': 'ds', 'Opacity': 'op',
        'FadeIn': 'fi', 'FadeInEndTime': 'fie', 'FadeOut': 'fo', 'FadeOutStartTime': 'fos', 'LifetimeRange': 'life', 'StartSizeRange': 'size',
        'UniformSize': 'uni', 'UseSizeScale': 'uss', 'SizeScale': 'ss', 'UseColorScale': 'ucs', 'ColorScale': 'cs', 'ColorScaleRepeats': 'csr',
        'ColorMultiplierRange': 'cm', 'StartVelocityRange': 'vel', 'VelocityLossRange': 'loss', 'Acceleration': 'acc', 'StartLocationRange': 'loc',
        'StartLocationOffset': 'off', 'StartLocationShape': 'shape', 'SphereRadiusRange': 'sph', 'StartSpinRange': 'spin', 'SpinsPerSecondRange': 'sps',
        'SpinParticles': 'spinon', 'InitialDelayRange': 'delay', 'TextureUSubdivisions': 'su', 'TextureVSubdivisions': 'sv', 'SubdivisionStart': 'ss0',
        'SubdivisionEnd': 'ss1', 'UseRandomSubdivision': 'rnd', 'UseDirectionAs': 'dir', 'RenderTwoSided': 'two', 'CoordinateSystem': 'cs_sys',
        'UseRegularSizeScale': 'reg', 'MaxAbsVelocity': 'maxv', 'StartLocationPolarRange': 'polar', 'SizeScaleRepeats': 'ssr'}
def emitter(e):
    d = fxdec.plain(p, fxdec.decode_emitter(p, e)); k = p.clsname(e)
    o = {'k': {'SpriteEmitter': 's', 'MeshEmitter': 'm', 'BeamEmitter': 'b', 'VertMeshEmitter': 'v'}.get(k, '?')}
    for a, b in KEEP.items():
        if a in d and d[a] is not None: o[b] = d[a]
    if 'ColorScale' in d: o['cs'] = [[c['RelativeTime'], *c['Color']] for c in d['ColorScale'] if 'Color' in c]
    if 'SizeScale' in d: o['ss'] = [[c['RelativeTime'], c['RelativeSize']] for c in d['SizeScale']]
    if o['k'] == 's' and d.get('Texture'):
        ref = d['Texture']
        t = short(ref)
        if t.isdecimal():
            source = qualified.get((ref.split('.')[0].lower(), t + '.png'))
            if not source: return None
            t = ref.lower().replace('.', '_')
            fl = save_tex(t, source)
        else:
            fl = save_tex(t)
        if fl is None: return None
        o['tex'] = t; o['flat'] = fl
    elif o['k'] == 'm' and d.get('StaticMesh'):
        m = short(d['StaticMesh']); info = save_mesh(m)
        if info is None: return None
        o['mesh'] = m; o['ext'] = info['ext']
        if info['mtex']:
            fl = save_tex(info['mtex'])
            if fl is not None: o['tex'] = info['mtex']; o['flat'] = fl
        if d.get('Skins') or d.get('Texture'): pass
    else: return None
    return o

res, variants = {}, {}
n_em = 0
for ci, e in enumerate(p.exports):
    if p.clsname(e) != 'Class': continue
    name = p.n(e['name']); m = CLS.match(name)
    if not m: continue
    ems = []
    for x in p.exports:
        if x['pkg'] == ci + 1 and p.clsname(x) in ('SpriteEmitter', 'MeshEmitter'):
            o = emitter(x)
            if o: ems.append(o)
    if not ems: continue
    base = m.group(2); ph = m.group(3)
    base, ph, category = base.lower(), ph.lower(), m.group(1).lower()
    entry = {'cat': category, 'ds': draw_scale(e), 'em': ems}
    phases = res.setdefault(base, {})
    if ph in phases and phases[ph]['cat'] != category:
        variants[f'{category}_{base}_{ph}'] = entry
    else:
        phases[ph] = entry
    n_em += len(ems)
print('effects', len(res), 'phases', sum(len(v) for v in res.values()), 'emitters', n_em, 'textures', sum(1 for v in used_tex.values() if v is not None), 'meshes', sum(1 for v in used_mesh.values() if v), 'meshes without texture', sum(1 for v in used_mesh.values() if v and not v['mtex']), 'missing tex', [k for k, v in used_tex.items() if v is None][:8])
res['__variants'] = variants
json.dump(res, open(out + '/skills.json', 'w'), separators=(',', ':'))
