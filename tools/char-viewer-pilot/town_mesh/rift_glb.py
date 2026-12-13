# The Dimensional Rift as one self-contained .glb, from the battle view's own bake (build_town.py with L2_RIFT_ROOMS) and
# light volume (bake_rift_light.py): every room's BSP and meshes with their client textures, the map's Light actors baked into
# vertex colours (unlit materials), the fire atlas on its first frame.
#
# Node extras keep what the battle view needs: tex, mask, two, bsp, effect. Scene extras: anchor_server (= scene origin on the
# server), rooms ([x0, y0, x1, y1] per room), kind = "rift".
# Coordinates as in build_scene_glb.py: 1 unit = 1 L2 unit, glTF (x, y, z) = (X - AX, Z - AZ, Y - AY).
#
# usage: [L2_WEBP=1] python3 rift_glb.py <town dir with rift.bin.gz, rift-light.bin.gz, tex/> <out.glb>
import gzip, io, json, os, struct, sys
import numpy as np
from PIL import Image

town, out = sys.argv[1:3]
WEBP = bool(os.environ.get('L2_WEBP'))   # EXT_texture_webp instead of PNG
raw = gzip.decompress(open(os.path.join(town, 'rift.bin.gz'), 'rb').read()); hl = struct.unpack_from('<I', raw)[0]
hdr = json.loads(raw[4:4 + hl]); o = 4 + hl; origin = np.array(hdr['origin'], np.float64)

lv = gzip.decompress(open(os.path.join(town, 'rift-light.bin.gz'), 'rb').read()); lh = struct.unpack_from('<I', lv)[0]
L = json.loads(lv[4:4 + lh]); sx, sy, sz = L['size']
VOL = np.frombuffer(lv, np.uint8, sx * sy * sz * 4, 4 + lh).reshape(sz, sy, sx, 4)[..., :3].astype(np.float32) / 255 * L['maxLight']
LO, STEP, AMB = np.array(L['origin'], np.float64), L['step'], np.array(L['ambient'], np.float32)

def light_at(world):
    # trilinear, as the battle view's 3D texture; a black sample means "outside the lit rooms": zone ambient
    f = (world - LO) / STEP; i0 = np.floor(f).astype(int); t = (f - i0).astype(np.float32)
    acc = np.zeros((len(world), 3), np.float32)
    for dx in (0, 1):
        for dy in (0, 1):
            for dz in (0, 1):
                ix = np.clip(i0[:, 0] + dx, 0, sx - 1); iy = np.clip(i0[:, 1] + dy, 0, sy - 1); iz = np.clip(i0[:, 2] + dz, 0, sz - 1)
                w = (t[:, 0] if dx else 1 - t[:, 0]) * (t[:, 1] if dy else 1 - t[:, 1]) * (t[:, 2] if dz else 1 - t[:, 2])
                acc += VOL[iz, iy, ix] * w[:, None]
    return np.where(acc[:, :1] > 0, acc, AMB)

bin_ = bytearray(); views, accs, images, textures, materials, meshes, nodes = [], [], [], [], [], [], []
def view(b, target=None):
    while len(bin_) % 4: bin_.append(0)
    v = dict(buffer=0, byteOffset=len(bin_), byteLength=len(b))
    if target: v['target'] = target
    bin_.extend(b); views.append(v); return len(views) - 1
def acc(arr, ctype, typ, target, mm=False):
    a = dict(bufferView=view(arr.tobytes(), target), componentType=ctype, count=len(arr), type=typ)
    if mm: a['min'] = arr.min(0).tolist(); a['max'] = arr.max(0).tolist()
    accs.append(a); return len(accs) - 1

tex_idx = {}
def texture(name, alpha):
    if name in tex_idx: return tex_idx[name]
    path = os.path.join(town, 'tex', name + '.webp')
    if WEBP:   # the battle view's copy: the bake's own lossless webp, about half the size of PNG
        images.append(dict(name=name, bufferView=view(open(path, 'rb').read()), mimeType='image/webp'))
        textures.append(dict(sampler=0, extensions={'EXT_texture_webp': {'source': len(images) - 1}}))
    else:
        im = Image.open(path).convert('RGBA' if alpha else 'RGB'); b = io.BytesIO(); im.save(b, 'PNG', optimize=True)
        images.append(dict(name=name, bufferView=view(b.getvalue()), mimeType='image/png'))
        textures.append(dict(source=len(images) - 1, sampler=0))
    tex_idx[name] = len(textures) - 1; return tex_idx[name]

mat_idx = {}
def material(m):
    key = (m['tex'], m['mask'], m['two'], m.get('effect'))
    if key in mat_idx: return mat_idx[key]
    info = dict(index=texture(m['tex'] if m.get('effect') != 'de_fire_0000' else 'rift35_flame', m['mask'] or bool(m.get('effect'))))
    if m.get('effect') == 'de_fire_0000': info['extensions'] = {'KHR_texture_transform': {'scale': [63 / 1024, 1]}}   # first frame of the flame atlas
    mt = dict(name=m['tex'], pbrMetallicRoughness=dict(baseColorTexture=info, metallicFactor=0, roughnessFactor=1), extensions={'KHR_materials_unlit': {}})
    if m['mask']: mt['alphaMode'] = 'MASK'; mt['alphaCutoff'] = 0.5
    if m.get('effect'): mt['alphaMode'] = 'BLEND'   # additive in the game
    if m['two'] or m.get('effect'): mt['doubleSided'] = True
    materials.append(mt); mat_idx[key] = len(materials) - 1; return mat_idx[key]

for k, m in enumerate(hdr['meshes']):
    v, i = m['v'], m['i']
    P = np.frombuffer(raw, np.float32, v * 3, o).reshape(-1, 3).astype(np.float64); o += v * 12
    N = np.frombuffer(raw, np.int8, v * 4, o).reshape(-1, 4)[:, :3].astype(np.float32) / 127; o += v * 4
    UV = np.frombuffer(raw, np.float32, v * 2, o).reshape(-1, 2).copy(); o += v * 8
    I = np.frombuffer(raw, np.uint32 if m['big'] else np.uint16, i, o).copy(); o += i * (4 if m['big'] else 2)
    if not m['big'] and i % 2: o += 2
    if not i: continue
    C = np.ones((v, 3), np.float32) if m.get('effect') else np.clip(light_at(P + origin + N * 11.25), 0, 1)
    attrs = dict(POSITION=acc(P[:, [0, 2, 1]].astype(np.float32), 5126, 'VEC3', 34962, True), NORMAL=acc(N[:, [0, 2, 1]].copy(), 5126, 'VEC3', 34962),
                 TEXCOORD_0=acc(UV, 5126, 'VEC2', 34962), COLOR_0=acc(C.astype(np.float32), 5126, 'VEC3', 34962))
    prim = dict(attributes=attrs, indices=acc(I, 5125 if m['big'] else 5123, 'SCALAR', 34963), material=material(m))
    meshes.append(dict(name=m['tex'], primitives=[prim]))
    nodes.append(dict(name=m['tex'], mesh=len(meshes) - 1, extras={k_: m[k_] for k_ in ('tex', 'mask', 'two', 'bsp', 'effect') if k_ in m}))

nodes.append(dict(name='anchor', extras=dict(server=origin.tolist())))
nodes.append(dict(name='rift', children=list(range(len(nodes)))))
extras = dict(kind='rift', anchor_server=origin.tolist(), rooms=hdr['rooms'], units='1 glTF unit = 1 L2 unit',
              mapping='glTF (x, y, z) = (X - AX, Z - AZ, Y - AY); server (X, Y, Z) = (x + AX, z + AY, y + AZ)',
              lighting='client Light actors baked into vertex colours, unlit materials')
g = dict(asset=dict(version='2.0', generator='l2Server rift_glb.py'), scene=0, scenes=[dict(name='rift', nodes=[len(nodes) - 1], extras=extras)],
         nodes=nodes, meshes=meshes, materials=materials, textures=textures, images=images,
         samplers=[dict(magFilter=9729, minFilter=9987, wrapS=10497, wrapT=10497)], accessors=accs, bufferViews=views, buffers=[dict(byteLength=0)],
         extensionsUsed=['KHR_materials_unlit', 'KHR_texture_transform'] + (['EXT_texture_webp'] if WEBP else []))
if WEBP: g['extensionsRequired'] = ['EXT_texture_webp']
while len(bin_) % 4: bin_.append(0)
g['buffers'][0]['byteLength'] = len(bin_)
js = json.dumps(g, separators=(',', ':')).encode(); js += b' ' * ((-len(js)) % 4)
with open(out, 'wb') as f:
    f.write(struct.pack('<III', 0x46546C67, 2, 28 + len(js) + len(bin_)))
    f.write(struct.pack('<II', len(js), 0x4E4F534A)); f.write(js); f.write(struct.pack('<II', len(bin_), 0x004E4942)); f.write(bin_)
print(f'{out}: {os.path.getsize(out) / 1e6:.1f} MB, {len(meshes)} meshes, {len(images)} images, {sum(a["count"] for a in accs if a["type"] == "SCALAR") // 3} triangles')
