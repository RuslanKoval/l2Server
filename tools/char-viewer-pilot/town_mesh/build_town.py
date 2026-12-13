# Bakes a town's real client buildings (StaticMeshActors from the map .unr + meshes exported by UE Viewer as glTF)
# into one compact file for the 3D battle view: geometry merged per material, positions in world units around an origin.
#
# usage: python3 build_town.py <client dir> <umodel glTF export dir> <town name> <map.unr[,map2.unr]> <minX,minY,maxX,maxY> <out dir>
# out: <out>/<town>.bin.gz  (u32 header length, JSON header, then per mesh: f32 xyz, i8 normal xyz(+pad), f32 uv, u16/u32 index)
#      <out>/tex/<texture>.webp
import gzip, json, math, os, re, struct, sys
from collections import defaultdict
import numpy as np
from PIL import Image
sys.path.insert(0, os.path.dirname(__file__))
from upk import Pkg

client, exp, town, unr, box, out = sys.argv[1:7]
x0, y0, x1, y1 = map(float, box.split(','))
RIFT = town == 'rift' and bool(os.environ.get('L2_RIFT_ROOMS'))
RIFT_Z = (-7136, -6048)
# An extension pack can bake only actors outside the previously exported area.
exclude_box = tuple(map(float, os.environ['L2_EXCLUDE_BOX'].split(','))) if os.environ.get('L2_EXCLUDE_BOX') else None
# furniture inside houses and effects are never seen from the battle camera
SKIP_PKG = re.compile(os.environ.get('L2_SKIP', r'^(interior_|fx_)'), re.I)  # matched against package.group.mesh
os.makedirs(os.path.join(out, 'tex'), exist_ok=True)

# --- placements
pkgs = [Pkg(u) for u in unr.split(',')]; p = pkgs[0]; actors = []
for p, e in ((p, e) for p in pkgs for e in p.exports):
    if p.clsname(e) not in ('StaticMeshActor', 'Mover'): continue
    pr = p.props(e)
    if 'StaticMesh' not in pr or pr.get('bHidden'): continue
    l = pr.get('Location', (0, 0, 0))
    if not (x0 <= l[0] <= x1 and y0 <= l[1] <= y1): continue
    if exclude_box and exclude_box[0] <= l[0] <= exclude_box[2] and exclude_box[1] <= l[1] <= exclude_box[3]: continue
    m = p.fullname(pr['StaticMesh'])
    if RIFT:
        if not RIFT_Z[0] <= l[2] <= RIFT_Z[1]: continue
    elif SKIP_PKG.search(m): continue
    ds = pr.get('DrawScale', 1.0); s3 = pr.get('DrawScale3D', (1.0, 1.0, 1.0))
    actors.append((m, l, pr.get('Rotation', (0, 0, 0)), (ds * s3[0], ds * s3[1], ds * s3[2]), pr.get('PrePivot', (0, 0, 0))))
print(len(actors), 'actors')

# --- index of exported files (case-insensitive)
files = {}
for root, _, fs in os.walk(exp):
    for f in fs: files.setdefault((os.path.basename(root).lower(), f.lower()), os.path.join(root, f))
def find(kind, name):
    hits = [v for (d, f), v in files.items() if d == kind.lower() and f == name.lower()]
    return hits[0] if hits else None

# --- materials: resolve to a diffuse texture + blending
tex_props = {}
def texture_flags(path):
    # bMasked lives on the Texture object in the client package
    pkg = os.path.basename(os.path.dirname(os.path.dirname(path)))
    if pkg not in tex_props:
        tex_props[pkg] = {}
        cand = [f for f in os.listdir(os.path.join(client, 'textures')) if f.lower() == pkg.lower() + '.utx']
        if cand:
            try:
                tp = Pkg(os.path.join(client, 'textures', cand[0]))
                for e in tp.exports:
                    if tp.clsname(e) == 'Texture': tex_props[pkg][tp.n(e['name']).lower()] = tp.props(e)
            except Exception as x: print('tex props', pkg, x)
    return tex_props[pkg].get(os.path.splitext(os.path.basename(path))[0].lower(), {})

alpha_cache = {}
def real_cutout(path, flagged):
    # an alpha channel only means cut-out where it is (nearly) binary; in the client it often carries a gloss mask instead, which would punch holes
    if path not in alpha_cache:
        im = Image.open(path)
        if 'A' not in im.getbands(): alpha_cache[path] = False
        else:
            a = np.asarray(im.getchannel('A'), dtype=np.float32)
            clear = (a < 40).mean(); mid = ((a >= 40) & (a <= 215)).mean()
            alpha_cache[path] = bool(clear > 0.02 and mid < 0.35)
    return flagged and alpha_cache[path] and '_win' not in os.path.basename(path).lower()

SKIP_TEX = re.compile(os.environ.get('L2_SKIPTEX', r'netalpa|ssq_fx|_fx_|glow|flare|beam|statue02'), re.I)  # light shafts / energy sheets: additive effects in the client
mat_cache = {}
def resolve(name, depth=0):
    if name in mat_cache: return mat_cache[name]
    res = None
    if RIFT and name in ('Default_Flame_Final', 'de_fire_glow_shader'):
        texture = 'de_fire_0000' if name == 'Default_Flame_Final' else 'de_fire_glow'
        return dict(tex=find('Texture', texture + '.png'), mask=False, two=True, effect=texture)
    t = find('Texture', name + '.png')
    if t:
        fl = texture_flags(t); res = dict(tex=t, mask=bool(fl.get('bMasked') or fl.get('bAlphaTexture')), two=bool(fl.get('bTwoSided')))
    elif depth < 4:
        for kind in ('Shader', 'FinalBlend', 'Combiner', 'TexEnvMap', 'TexPanner', 'TexOscillator', 'TexRotator', 'TexScaler', 'TexModifier', 'Modifier', 'ColorModifier', 'ConstantColor', 'TexCoordSource', 'MaterialSwitch', 'MaterialSequence'):
            m = find(kind, name + '.mat')
            if not m: continue
            kv = dict(l.strip().split('=', 1) for l in open(m) if '=' in l)
            props = find(kind, name + '.props.txt'); pt = open(props).read() if props else ''
            src = kv.get('Diffuse') or kv.get('Material') or kv.get('Material1')
            if src:
                sub = resolve(src, depth + 1)
                if sub:
                    res = dict(sub)
                    if 'OB_Masked' in pt or 'OB_Brighten' in pt or 'Opacity' in kv or re.search(r'FrameBufferBlending = FB_AlphaBlend|AlphaTest = true', pt): res['mask'] = True
                    if re.search(r'TwoSided = true', pt): res['two'] = True
                    if re.search(r'OB_Brighten|OB_Modulate|FB_Brighten|FB_Translucent', pt): res['skip'] = True  # light glows, decals
            break
    mat_cache[name] = res
    return res

# --- mesh loading (glTF from UE Viewer: right-handed Y-up metres -> back to Unreal local units)
def load_gltf(path):
    g = json.load(open(path)); bins = {}
    def acc(i):
        a = g['accessors'][i]; bv = g['bufferViews'][a['bufferView']]
        uri = g['buffers'][bv['buffer']]['uri']
        if uri not in bins: bins[uri] = open(os.path.join(os.path.dirname(path), uri), 'rb').read()
        dt = {5126: np.float32, 5125: np.uint32, 5123: np.uint16, 5121: np.uint8}[a['componentType']]
        n = {'SCALAR': 1, 'VEC2': 2, 'VEC3': 3, 'VEC4': 4}[a['type']]
        off = bv.get('byteOffset', 0) + a.get('byteOffset', 0); stride = bv.get('byteStride', 0)
        if stride and stride != n * np.dtype(dt).itemsize:
            raw = np.frombuffer(bins[uri], np.uint8, a['count'] * stride, off).reshape(-1, stride)[:, :n * np.dtype(dt).itemsize]
            return np.ascontiguousarray(raw).view(dt).reshape(-1, n)
        return np.frombuffer(bins[uri], dt, a['count'] * n, off).reshape(-1, n)
    prims = []
    for mesh in g['meshes']:
        for pr in mesh['primitives']:
            at = pr['attributes']; pos = acc(at['POSITION']).astype(np.float64)
            nrm = acc(at['NORMAL']).astype(np.float64) if 'NORMAL' in at else np.zeros_like(pos)
            uv = acc(at['TEXCOORD_0']).astype(np.float32) if 'TEXCOORD_0' in at else np.zeros((len(pos), 2), np.float32)
            idx = acc(pr['indices']).reshape(-1).astype(np.int64)
            mname = g['materials'][pr['material']]['name'] if 'material' in pr else None
            prims.append((pos[:, [0, 2, 1]] * 100.0, nrm[:, [0, 2, 1]], uv, idx, mname))
    return prims

mesh_cache = {}
def mesh(full):
    if full in mesh_cache: return mesh_cache[full]
    name = full.split('.')[-1]; pkg = full.split('.')[0].lower()
    hits = [v for (d, f), v in files.items() if f == name.lower() + '.gltf' and pkg in v.lower()] or [v for (d, f), v in files.items() if f == name.lower() + '.gltf']
    mesh_cache[full] = load_gltf(hits[0]) if hits else None
    if not hits: print('missing mesh', full)
    return mesh_cache[full]

def rot_matrix(pitch, yaw, roll):
    # Unreal rotator (65536 = 360 deg) -> rows are the rotated X, Y, Z axes (FRotationMatrix)
    k = math.pi * 2 / 65536; P, Y, R = pitch * k, yaw * k, roll * k
    SP, CP, SY, CY, SR, CR = math.sin(P), math.cos(P), math.sin(Y), math.cos(Y), math.sin(R), math.cos(R)
    return np.array([[CP * CY, CP * SY, SP],
                     [SR * SP * CY - CR * SY, SR * SP * SY + CR * CY, -SR * CP],
                     [-(CR * SP * CY + SR * SY), CY * SR - CR * SP * SY, CR * CP]])

PLANAR = re.compile(os.environ['L2_PLANAR'], re.I) if os.environ.get('L2_PLANAR') else None
def planar_uv(wp, wn):
    ax = np.argmax(np.abs(wn), axis=1)[:, None]
    u = np.where(ax == 0, wp[:, 1:2], wp[:, 0:1]) / 256.0; v = np.where(ax == 2, wp[:, 1:2], wp[:, 2:3]) / 256.0
    return np.concatenate([u, v], axis=1).astype(np.float32)

def fix_stretch(wp, wn, uv, idx):
    # some client meshes carry UVs that are badly stretched along one axis (walls with a lightmap-style unwrap): those get a planar projection,
    # one texture repeat per 256 units, on the axis the surface faces
    t = idx.reshape(-1, 3); a, b, c = wp[t[:, 0]], wp[t[:, 1]], wp[t[:, 2]]; ua, ub, uc = uv[t[:, 0]], uv[t[:, 1]], uv[t[:, 2]]
    area = np.linalg.norm(np.cross(b - a, c - a), axis=1) / 2; uva = np.abs((ub[:, 0] - ua[:, 0]) * (uc[:, 1] - ua[:, 1]) - (uc[:, 0] - ua[:, 0]) * (ub[:, 1] - ua[:, 1])) / 2
    ok = area > 1
    if ok.sum() < 8: return uv
    # edge-wise stretch: world length per uv length along the two uv axes, measured over each triangle
    e1, e2 = b - a, c - a; d1, d2 = ub - ua, uc - ua
    det = d1[:, 0] * d2[:, 1] - d1[:, 1] * d2[:, 0]; good = ok & (np.abs(det) > 1e-9)
    if good.sum() < 8: return uv
    Tu = (e1[good] * d2[good, 1:2] - e2[good] * d1[good, 1:2]) / det[good, None]; Tv = (e2[good] * d1[good, 0:1] - e1[good] * d2[good, 0:1]) / det[good, None]
    su, sv = np.median(np.linalg.norm(Tu, axis=1)), np.median(np.linalg.norm(Tv, axis=1))   # world units per whole texture along u / v
    if max(su, sv) / max(min(su, sv), 1e-6) < 3 and 40 < min(su, sv) and max(su, sv) < 3000: return uv
    ax = np.argmax(np.abs(wn), axis=1)[:, None]
    u = np.where(ax == 0, wp[:, 1:2], wp[:, 0:1]) / 256.0; v = np.where(ax == 2, wp[:, 1:2], wp[:, 2:3]) / 256.0
    return np.concatenate([u, v], axis=1).astype(np.float32)

# --- bake
ox, oy = round((x0 + x1) / 2), round((y0 + y1) / 2)
oz = round(float(np.median([a[1][2] for a in actors]))) if actors else 0
if os.environ.get('L2_OZ'): oz = round(float(os.environ['L2_OZ']))  # the town's own level: a wide area's median sits in the fields below, and brush floors above it would pass for ceilings
def rift_cell(x, y):
    return (int(x // 1536), int(y // 1536)) if RIFT else None

MAXZ = float(os.environ['L2_MAXZ']) if os.environ.get('L2_MAXZ') else None
groups = defaultdict(lambda: dict(p=[], n=[], uv=[], i=[], nv=0))
missing_mat = set()
for m, l, r, s, pp in actors:
    prims = mesh(m)
    if not prims: continue
    M = rot_matrix(*r); S = np.array(s)
    flip = (S[0] * S[1] * S[2]) < 0
    for pos, nrm, uv, idx, mname in prims:
        mt = resolve(mname) if mname else None
        if not mt: missing_mat.add(mname); continue
        if not RIFT and (mt.get('skip') or SKIP_TEX.search(os.path.basename(mt['tex']))): continue
        mode = mt.get('effect') or ('glow' if RIFT and mt.get('skip') else '')
        key = (mt['tex'], real_cutout(mt['tex'], mt['mask']), mt['two'], mode, False, rift_cell(l[0], l[1]))
        wp = ((pos - np.array(pp)) * S) @ M + np.array([l[0] - ox, l[1] - oy, l[2] - oz])
        wn = (nrm / np.where(S == 0, 1, S)) @ M; wn /= np.maximum(np.linalg.norm(wn, axis=1, keepdims=True), 1e-9)
        if not RIFT:
            uv = planar_uv(wp, wn) if PLANAR and PLANAR.search(os.path.basename(mt['tex'])) else fix_stretch(wp, wn, uv, idx)
        gq = groups[key]; ii = idx.reshape(-1, 3)
        if MAXZ is not None:  # cave towns: the rock vault high overhead would hide the whole village from the battle camera
            ii = ii[(wp[ii, 2] + oz).min(axis=1) <= MAXZ]
        if flip: ii = ii[:, [0, 2, 1]]
        gq['p'].append(wp.astype(np.float32)); gq['n'].append(wn); gq['uv'].append(uv); gq['i'].append(ii.reshape(-1) + gq['nv']); gq['nv'] += len(pos)
if missing_mat: print('unresolved materials:', sorted(x for x in missing_mat if x)[:40])

if RIFT:
    from rift_bsp import level_surfaces
    for name, vertices, normal, uv, masked, two_sided in level_surfaces(p, (x0, y0, x1, y1), RIFT_Z):
        texture = find('Texture', name + '.png')
        if not texture:
            raise ValueError(f'Missing Rift BSP texture: {name}')
        with Image.open(texture) as image:
            uv = uv / image.size
        group = groups[(texture, masked, two_sided, '', True, rift_cell(*vertices.mean(0)[:2]))]
        group['p'].append((vertices - [ox, oy, oz]).astype(np.float32))
        group['n'].append(np.tile(normal, (len(vertices), 1)))
        group['uv'].append(uv)
        # The viewer swaps Y and Z. Check each triangle because a BSP
        # polygon can have collinear vertices along a clipped edge.
        tri = np.array([(0, i, i + 1) for i in range(1, len(vertices) - 1)])
        a, b, c = vertices[tri].transpose(1, 0, 2)
        reversed_faces = np.cross(b - a, c - a) @ normal > 0
        tri[reversed_faces] = tri[reversed_faces][:, [0, 2, 1]]
        group['i'].append(tri.reshape(-1) + group['nv'])
        group['nv'] += len(vertices)

# --- BSP brushes of the map (floors, walls, gates that are not static meshes): L2_BRUSHES=1
if not RIFT and os.environ.get('L2_BRUSHES'):
    import brushes
    BRUSH_SKIP = re.compile(r'broken|zoneportal|antiportal|haze|sky|cloud|water|g_01|layer|base$', re.I)
    nb = 0
    for p, q in ((p, q) for p in pkgs for q in brushes.brush_polys(p, (x0, y0, x1, y1))):
        if q['tex'] >= 0: continue
        full = p.fullname(q['tex']); nm = full.split('.')[-1]
        if BRUSH_SKIP.search(nm): continue
        tp = find('Texture', nm + '.png')
        if not tp: continue
        W = q['w'] - np.array([ox, oy, oz]); V = q['loc_verts']
        if q['op'] != 2: W = W[::-1].copy(); V = V[::-1].copy()  # subtractive brush: inside faces point inward
        im = Image.open(tp); tw, th = im.size
        # texture coordinates come from the polygon's own U/V vectors in brush space
        d = V - q['base']
        uv = np.stack([(d @ q['u']) / tw, (d @ q['v']) / th], axis=1).astype(np.float32)
        Ws = W[:, [0, 2, 1]]  # the viewer swaps y/z, so the front side is judged in that space
        ns = np.cross(Ws[1] - Ws[0], Ws[2] - Ws[0]); nrm = np.array([ns[0], ns[2], ns[1]]); ln = np.linalg.norm(nrm)
        if ln < 1e-6: continue
        nrm = nrm / ln; n = len(W)
        if abs(nrm[2]) > 0.9 and W[:, 2].mean() > 150: continue
        if MAXZ is not None and (W[:, 2].max() > MAXZ or np.ptp(W[:, 2]) > 2000): continue
        if nm.lower() == 'ssq_ground01' and nrm[2] > 0.9 and abs(W[:, 2].mean() + 144) < 3: W[:, 2] += 63  # the carpet is drawn level with the cobble floor around it, as the server's flat geodata has it  # ceilings hide the room from a high camera
        gq = groups[(tp, False, False, '', False, None)]
        gq['p'].append(W.astype(np.float32)); gq['n'].append(np.tile(nrm, (n, 1))); gq['uv'].append(uv)
        tri = np.array([[0, i, i + 1] for i in range(1, n - 1)]).reshape(-1) + gq['nv']
        gq['i'].append(tri); gq['nv'] += n; nb += 1
    print(nb, 'brush polygons')

# --- textures (webp, at most 256 px; colour as is: the client keeps gloss in alpha unless the texture is masked)
def save_tex(path, mask):
    name = os.path.splitext(os.path.basename(path))[0] + ('_m' if mask else '')
    name = re.sub(r'[^A-Za-z0-9_-]+', '_', name)  # the web server serves only these characters
    if RIFT:
        name = 'rift35_' + name
    dst = os.path.join(out, 'tex', name + '.webp')
    if not os.path.exists(dst):
        im = Image.open(path)
        im = im.convert('RGBA') if mask else Image.merge('RGB', im.convert('RGBA').split()[:3])
        if RIFT:
            im.save(dst, 'WEBP', lossless=True)
        else:
            if max(im.size) > 256: im = im.resize((min(256, im.size[0]), min(256, im.size[1])), Image.LANCZOS)
            im.save(dst, 'WEBP', quality=80)
    return name

hdr = dict(origin=[ox, oy, oz], meshes=[]); blobs = []
tris = 0
if RIFT:
    rows = re.findall(r'^\(([-\d ,]+)\)', open(os.environ['L2_RIFT_ROOMS']).read(), re.M)
    hdr['rooms'] = [[x0, y0, x1, y1] for area, room, x0, x1, y0, y1, *_ in
                    ([int(part.strip()) for part in row.split(',')] for row in rows) if area or not room]
    assert len(hdr['rooms']) == 55
    frames = [Image.open(find('Texture', f'de_fire_{i:04}.png')).convert('RGB') for i in range(16)]
    width, height = frames[0].size
    atlas = Image.new('RGB', (width * len(frames), height))
    for i, frame in enumerate(frames):
        atlas.paste(frame, (i * width, 0))
    atlas.save(os.path.join(out, 'tex', 'rift35_flame.webp'), 'WEBP', lossless=True)

for (tex, mask, two, effect, bsp, _cell), gq in groups.items():
    P = np.concatenate(gq['p']); N = np.concatenate(gq['n']); UV = np.concatenate(gq['uv']).astype(np.float32); I = np.concatenate(gq['i'])
    n8 = np.zeros((len(N), 4), np.int8); n8[:, :3] = np.clip(np.round(N * 127), -127, 127)
    big = len(P) > 65535; Ia = I.astype(np.uint32 if big else np.uint16)
    meta = dict(tex='rift35_flame' if effect == 'de_fire_0000' else save_tex(tex, mask), mask=mask, two=two, v=len(P), i=len(Ia), big=big)
    if effect: meta['effect'] = effect
    if bsp: meta['bsp'] = True
    hdr['meshes'].append(meta)
    blobs += [P.tobytes(), n8.tobytes(), UV.tobytes(), Ia.tobytes() + (b'\0\0' if (not big and len(Ia) % 2) else b'')]
    tris += len(Ia) // 3
hb = json.dumps(hdr).encode(); hb += b' ' * ((-len(hb)) % 4)
data = struct.pack('<I', len(hb)) + hb + b''.join(blobs)
open(os.path.join(out, town + '.bin.gz'), 'wb').write(gzip.compress(data, 9))
print(f'{len(hdr["meshes"])} materials, {tris} triangles, raw {len(data) / 1e6:.1f} MB, gz {os.path.getsize(os.path.join(out, town + ".bin.gz")) / 1e6:.1f} MB')
