# Turns a town bake (build_town.py output) plus the map's terrain into one self-contained .glb:
#   - buildings, decor and BSP brushes with their own client textures
#   - terrain (heightmap from T_<map>.utx) with its splat layers baked into one texture
#   - daylight baked in: sun (the map's NMovableSunLight) with a shadow map, plus the zone ambient;
#     vertex colours on meshes, multiplied into the terrain texture; materials are KHR_materials_unlit
#   - L2_NOLIGHT=1: no baked light, ordinary PBR materials (for a scene lit by the engine)
#
# Coordinates: 1 glTF unit = 1 L2 unit. glTF (x, y, z) = (X - AX, Z - AZ, Y - AY), where (AX, AY, AZ) is the anchor on the server
# (node "anchor"; also in scene extras). glTF is Y-up right-handed; L2 X = east (+x), Y = south (+z), Z = up (+y).
#
# usage: python3 build_scene_glb.py <client dir> <umodel export dir> <bake dir>/<town>.bin.gz <map.unr[,map2.unr]> <minX,minY,maxX,maxY> <AX,AY,AZ> <out.glb>
import gzip, io, json, math, os, re, struct, sys
import numpy as np
from PIL import Image
sys.path.insert(0, os.path.dirname(__file__))
from upk import Pkg, R

client, exp, bake, unr, box, anchor, out = sys.argv[1:8]
X0, Y0, X1, Y1 = map(float, box.split(','))
AX, AY, AZ = map(float, anchor.split(','))
LIGHT = not os.environ.get('L2_NOLIGHT')
TEX_MAX = int(os.environ.get('L2_TEX_MAX', '512'))
TERR_RES = int(os.environ.get('L2_TERRAIN_RES', '4096'))

files = {}
for root, _, fs in os.walk(exp):
    for f in fs: files.setdefault(f.lower(), os.path.join(root, f))
def find_png(name): return files.get(name.lower() + '.png')

# ---------------- buildings from the bake
raw = gzip.decompress(open(bake, 'rb').read()); hl = struct.unpack_from('<I', raw)[0]
hdr = json.loads(raw[4:4 + hl]); o = 4 + hl; ox, oy, oz = hdr['origin']
meshes = []
for m in hdr['meshes']:
    v, i = m['v'], m['i']
    P = np.frombuffer(raw, np.float32, v * 3, o).reshape(-1, 3).astype(np.float64) + [ox, oy, oz]; o += v * 12
    N = np.frombuffer(raw, np.int8, v * 4, o).reshape(-1, 4)[:, :3].astype(np.float32) / 127; o += v * 4
    UV = np.frombuffer(raw, np.float32, v * 2, o).reshape(-1, 2).copy(); o += v * 8
    I = np.frombuffer(raw, np.uint32 if m['big'] else np.uint16, i, o).astype(np.uint32); o += i * (4 if m['big'] else 2)
    if not m['big'] and i % 2: o += 2
    meshes.append(dict(m, P=P, N=N, UV=UV, I=I))
print(len(meshes), 'materials,', sum(len(m['I']) for m in meshes) // 3, 'building triangles')

# ---------------- terrain (one patch per map tile the box touches)
def layer_props(mp, raw_):
    rr = R(raw_); res = {}
    while rr.p < len(raw_):
        nm = mp.names[rr.ci()]
        if nm == 'None': break
        info = rr.u8(); t = info & 15; st = (info >> 4) & 7
        if t == 10: rr.ci()
        size = {0: 1, 1: 2, 2: 4, 3: 12, 4: 16}.get(st)
        if st == 5: size = rr.u8()
        elif st == 6: size = rr.u16()
        p0 = rr.p
        if t == 5: res[nm] = mp.fullname(rr.ci())
        elif t == 4: res[nm] = struct.unpack_from('<f', raw_, p0)[0]
        rr.p = p0 + (size or 0)
    return res

def terrain(mp):
    ti = next((e for e in mp.exports if mp.clsname(e) == 'TerrainInfo'), None)
    if ti is None: return None
    tp = mp.props(ti)
    TL = np.array(tp['Location']); TS = np.array(tp['TerrainScale'])
    hm_name = mp.fullname(tp['TerrainMap'])                          # T_20_22.Height.20_22
    cand = [f for f in os.listdir(os.path.join(client, 'textures')) if f.lower() == hm_name.split('.')[0].lower() + '.utx']
    tpk = Pkg(os.path.join(client, 'textures', cand[0]))
    he = next(e for e in tpk.exports if tpk.n(e['name']) == hm_name.split('.')[-1] and tpk.clsname(e) == 'Texture')
    hpr = tpk.props(he); W, H = hpr['USize'], hpr['VSize']
    for skip in (4, 0):   # some packages have 4 more bytes before the mip array
        r = R(tpk.b, hpr['_end'] + skip)
        if r.ci() >= 1:
            r.i32(); n = r.ci()
            if n == W * H * 2: break
    else: raise ValueError('heightmap ' + hm_name)   # G16, first mip
    HM = np.frombuffer(tpk.b, np.uint16, W * H, r.p).reshape(H, W).astype(np.float64)
    hx = lambda ix: TL[0] + (ix - W / 2) * TS[0]
    hy = lambda iy: TL[1] + (iy - H / 2) * TS[1]
    hz = lambda h: TL[2] + (h - 32768) * TS[2] / 256
    ix0 = max(0, int(math.floor((X0 - TL[0]) / TS[0] + W / 2))); ix1 = min(W - 1, int(math.ceil((X1 - TL[0]) / TS[0] + W / 2)))
    iy0 = max(0, int(math.floor((Y0 - TL[1]) / TS[1] + H / 2))); iy1 = min(H - 1, int(math.ceil((Y1 - TL[1]) / TS[1] + H / 2)))
    if ix1 - ix0 < 1 or iy1 - iy0 < 1: return None
    gx, gy = np.meshgrid(np.arange(ix0, ix1 + 1), np.arange(iy0, iy1 + 1))
    TP = np.stack([hx(gx), hy(gy), hz(HM[gy, gx])], -1).reshape(-1, 3)
    nx, ny = ix1 - ix0 + 1, iy1 - iy0 + 1
    q = (np.arange(ny - 1)[:, None] * nx + np.arange(nx - 1)[None, :]).reshape(-1)
    TI = np.stack([q, q + nx, q + 1, q + 1, q + nx, q + nx + 1], 1).reshape(-1).astype(np.uint32)   # winding as the viewer's y/z swap expects
    TX0, TY0, TX1, TY1 = hx(ix0), hy(iy0), hx(ix1), hy(iy1)
    TUV = np.stack([(TP[:, 0] - TX0) / (TX1 - TX0), (TP[:, 1] - TY0) / (TY1 - TY0)], 1).astype(np.float32)
    RW = int(min(TERR_RES, max(256, (TX1 - TX0) / 2))); RH = int(min(TERR_RES, max(256, (TY1 - TY0) / 2)))
    grid = lambda: np.meshgrid((TX0 + (np.arange(RW) + 0.5) / RW * (TX1 - TX0)).astype(np.float32), (TY0 + (np.arange(RH) + 0.5) / RH * (TY1 - TY0)).astype(np.float32))
    WX, WY = grid()
    layers = [layer_props(mp, tp[k][2]) for k in sorted((k for k in tp if k.startswith('Layers')), key=lambda k: int(re.sub(r'\D', '', k) or 0))]
    col = np.zeros((RH, RW, 3), np.float32)
    for L in layers:
        if not L.get('Texture') or not L.get('AlphaMap'): continue
        tpath, apath = find_png(L['Texture'].split('.')[-1]), find_png(L['AlphaMap'].split('.')[-1])
        if not tpath or not apath: print('terrain layer missing', L['Texture'], L['AlphaMap']); continue
        am = Image.open(apath).convert('RGBA').getchannel('A'); aw, ah = am.size
        # alpha texel u spans heightmap x = u * W / aw; crop the patch and resample to the bake resolution
        a = np.asarray(am.crop((ix0 * aw / W, iy0 * ah / H, ix1 * aw / W, iy1 * ah / H)).resize((RW, RH), Image.BILINEAR), np.float32)[..., None] / 255
        tex = np.asarray(Image.open(tpath).convert('RGB'), np.float32) / 255; th, tw = tex.shape[:2]
        us, vs = L.get('UScale', 1) or 1, L.get('VScale', 1) or 1
        u = ((WX / (us * tw)) % 1 * tw).astype(int) % tw; v = ((WY / (vs * th)) % 1 * th).astype(int) % th
        col = col * (1 - a) + tex[v, u] * a
    def height_at(x, y):
        fx = (x - TL[0]) / TS[0] + W / 2; fy = (y - TL[1]) / TS[1] + H / 2
        i, j = int(fx), int(fy)
        if not (0 <= i < W - 1 and 0 <= j < H - 1): return None
        a, b = fx - i, fy - j
        return hz(HM[j, i] * (1 - a) * (1 - b) + HM[j, i + 1] * a * (1 - b) + HM[j + 1, i] * (1 - a) * b + HM[j + 1, i + 1] * a * b)
    print(f'terrain {hm_name}: {nx}x{ny} vertices, texture {RW}x{RH}, {len(layers)} layers')
    return dict(name=hm_name.split('.')[-1], TL=TL, TS=TS, W=W, H=H, HM=HM, hz=hz, TP=TP, TI=TI, TUV=TUV, grid=grid, col=(np.clip(col, 0, 1) * 255).astype(np.uint8), height_at=height_at)   # uint8: big areas span several tiles

maps = [Pkg(u) for u in unr.split(',')]
terrains = [t for t in (terrain(m) for m in maps) if t]
hs = [h for h in (t['height_at'](AX, AY) for t in terrains) if h is not None]
print(f'anchor ground z {hs[0]:.0f} (server {AZ:.0f})' if hs else 'anchor outside terrain')
mp = maps[0]

# ---------------- light
SUN = next((m.props(e) for m in maps for e in m.exports if m.clsname(e) == 'NMovableSunLight'), None)
pitch, yaw = (SUN['Rotation'][0], SUN['Rotation'][1]) if SUN else (-8846, 25324)
k = 2 * math.pi / 65536
Ldir = np.array([math.cos(pitch * k) * math.cos(yaw * k), math.cos(pitch * k) * math.sin(yaw * k), math.sin(pitch * k)])  # light travels along this
Ldir /= np.linalg.norm(Ldir); toSun = -Ldir
AMB = np.array([0.50, 0.52, 0.58]); SUNC = np.array([0.80, 0.74, 0.62])

def shadow_map(tris, res=int(os.environ.get('L2_SHADOW_RES', '8192')), cut=None):
    # orthographic depth from the sun; tris: (n, 3, 3) world; cut: per triangle (uv (3, 2), alpha array) for cut-out textures, else None
    up = np.array([0, 0, 1.0]) if abs(Ldir[2]) < 0.99 else np.array([1.0, 0, 0])
    ax = np.cross(up, Ldir); ax /= np.linalg.norm(ax); ay = np.cross(Ldir, ax)
    B = np.stack([ax, ay, Ldir])
    pts = tris.reshape(-1, 3) @ B.T
    lo, hi = pts[:, :2].min(0), pts[:, :2].max(0); sc = (res - 1) / (hi - lo).max()
    D = np.full((res, res), np.inf, np.float32)
    T = ((tris @ B.T) - [lo[0], lo[1], 0]) * [sc, sc, 1]
    for ti_, t in enumerate(T):
        mn = np.floor(t[:, :2].min(0)).astype(int); mx = np.ceil(t[:, :2].max(0)).astype(int)
        mn = np.clip(mn, 0, res - 1); mx = np.clip(mx, 0, res - 1)
        if (mx - mn).min() < 0: continue
        xs, ys = np.meshgrid(np.arange(mn[0], mx[0] + 1), np.arange(mn[1], mx[1] + 1))
        a, b, c = t
        d = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1])
        if abs(d) < 1e-9: continue
        l1 = ((b[1] - c[1]) * (xs - c[0]) + (c[0] - b[0]) * (ys - c[1])) / d
        l2 = ((c[1] - a[1]) * (xs - c[0]) + (a[0] - c[0]) * (ys - c[1])) / d
        l3 = 1 - l1 - l2; e = -0.01
        ins = (l1 >= e) & (l2 >= e) & (l3 >= e)
        if cut is not None and cut[ti_] is not None and ins.any():   # leaves, fences: only the opaque texels cast shadow
            tuv, al = cut[ti_]; ah_, aw_ = al.shape
            uu = l1 * tuv[0, 0] + l2 * tuv[1, 0] + l3 * tuv[2, 0]; vv = l1 * tuv[0, 1] + l2 * tuv[1, 1] + l3 * tuv[2, 1]
            ins &= al[(np.floor(vv % 1 * ah_).astype(int)) % ah_, (np.floor(uu % 1 * aw_).astype(int)) % aw_] >= 128
        if not ins.any(): continue
        z = (l1 * a[2] + l2 * b[2] + l3 * c[2]).astype(np.float32)
        sub = D[ys[ins], xs[ins]]; D[ys[ins], xs[ins]] = np.minimum(sub, z[ins])
    def lit(p, bias=12.0):
        s = (p @ B.T - [lo[0], lo[1], 0]) * [sc, sc, 1]
        xi = np.clip(np.round(s[:, 0]).astype(int), 0, res - 1); yi = np.clip(np.round(s[:, 1]).astype(int), 0, res - 1)
        acc = np.zeros(len(p))
        for dx in (-1, 0, 1):   # 3x3 PCF
            for dy in (-1, 0, 1):
                acc += s[:, 2] - bias <= D[np.clip(yi + dy, 0, res - 1), np.clip(xi + dx, 0, res - 1)]
        return acc / 9
    return lit

if LIGHT:
    tris, cut = [], []
    for m in meshes:
        if m.get('effect') or not len(m['I']): continue
        f = m['I'].reshape(-1, 3); tris.append(m['P'][f])
        al = None
        if m['mask']:
            base = m['tex'][:-2] if m['tex'].endswith('_m') else m['tex']; pth = find_png(base) or find_png(m['tex'])
            if pth: al = np.asarray(Image.open(pth).convert('RGBA').getchannel('A'))
        cut += [None] * len(f) if al is None else [(uv, al) for uv in m['UV'][f]]
    for t in terrains: f = t['TI'].reshape(-1, 3); tris.append(t['TP'][f]); cut += [None] * len(f)
    lit = shadow_map(np.concatenate(tris), cut=cut)
    print('shadow map done')
    for m in meshes:
        if not len(m['P']): continue
        nd = np.clip(m['N'] @ toSun, 0, 1)
        if m['two']: nd = np.abs(m['N'] @ toSun)
        s_ = lit(m['P'] + m['N'] * 4)
        m['C'] = np.clip(AMB + SUNC * (nd * s_)[:, None], 0, 1).astype(np.float32)
    for t in terrains:   # per-texel normal from the heightmap, per-texel shadow
        TL, TS, W, H, HM, hz = (t[k] for k in ('TL', 'TS', 'W', 'H', 'HM', 'hz')); WX, WY = t['grid']()
        gzr, gzc = np.gradient(hz(HM), TS[1], TS[0])           # d/dy (rows), d/dx (cols)
        fx = (WX - TL[0]) / TS[0] + W / 2; fy = (WY - TL[1]) / TS[1] + H / 2
        i0, j0 = np.clip(fx.astype(int), 0, W - 2), np.clip(fy.astype(int), 0, H - 2); a, b = fx - i0, fy - j0
        bil = lambda G: G[j0, i0] * (1 - a) * (1 - b) + G[j0, i0 + 1] * a * (1 - b) + G[j0 + 1, i0] * (1 - a) * b + G[j0 + 1, i0 + 1] * a * b
        Zt = hz(bil(HM)); dzx, dzy = bil(gzc), bil(gzr)
        Nt = np.stack([-dzx, -dzy, np.ones_like(dzx)], -1); Nt /= np.linalg.norm(Nt, axis=-1, keepdims=True)
        st = lit(np.stack([WX, WY, Zt], -1).reshape(-1, 3) + [0, 0, 6]).reshape(WX.shape)
        t['col'] = (np.clip(t['col'] * np.clip(AMB + SUNC * (np.clip(Nt @ toSun, 0, 1) * st)[..., None], 0, 1.2), 0, 255)).astype(np.uint8)
    print('light baked')

# ---------------- glTF
bin_ = bytearray(); views = []; accs = []
def add_view(b, target=None):
    while len(bin_) % 4: bin_.append(0)
    v = dict(buffer=0, byteOffset=len(bin_), byteLength=len(b));
    if target: v['target'] = target
    bin_.extend(b); views.append(v); return len(views) - 1
def add_acc(arr, ctype, typ, target, minmax=False):
    vi = add_view(arr.tobytes(), target)
    a = dict(bufferView=vi, componentType=ctype, count=len(arr), type=typ)
    if minmax: a['min'] = arr.min(0).tolist(); a['max'] = arr.max(0).tolist()
    accs.append(a); return len(accs) - 1
def to_gl(P): return np.stack([P[:, 0] - AX, P[:, 2] - AZ, P[:, 1] - AY], 1).astype(np.float32)
def to_gl_n(N): return np.stack([N[:, 0], N[:, 2], N[:, 1]], 1).astype(np.float32)

images, textures, materials, gmeshes, nodes = [], [], [], [], []
def add_image(im, alpha, name):
    bio = io.BytesIO()
    if alpha: im.save(bio, 'PNG', optimize=True); mime = 'image/png'
    else: im.convert('RGB').save(bio, 'JPEG', quality=90); mime = 'image/jpeg'
    images.append(dict(name=name, bufferView=add_view(bio.getvalue()), mimeType=mime)); textures.append(dict(source=len(images) - 1, sampler=0)); return len(textures) - 1
def material(name, tex, mask, two, unlit):
    mt = dict(name=name, pbrMetallicRoughness=dict(baseColorTexture=dict(index=tex), metallicFactor=0.0, roughnessFactor=1.0))
    if mask: mt['alphaMode'] = 'MASK'; mt['alphaCutoff'] = 0.35   # a bit low: alpha-tested leaves thin out in the smaller mip levels
    if two: mt['doubleSided'] = True
    if unlit: mt['extensions'] = {'KHR_materials_unlit': {}}
    materials.append(mt); return len(materials) - 1

tex_cache = {}
def tex_for(name, mask):
    base = name[:-2] if mask and name.endswith('_m') else name
    key = (base, mask)
    if key in tex_cache: return tex_cache[key]
    p = find_png(base) or find_png(name)
    if not p: print('texture not found', name); tex_cache[key] = None; return None
    im = Image.open(p).convert('RGBA')
    if max(im.size) > TEX_MAX: im = im.resize((min(TEX_MAX, im.size[0]), min(TEX_MAX, im.size[1])), Image.LANCZOS)
    if not mask: im = im.convert('RGB')   # the client keeps a gloss mask in alpha of opaque textures
    tex_cache[key] = add_image(im, mask, base); return tex_cache[key]

def add_mesh(name, P, N, UV, I, mat, C=None):
    big = P.shape[0] > 65535
    attrs = dict(POSITION=add_acc(to_gl(P), 5126, 'VEC3', 34962, True), NORMAL=add_acc(to_gl_n(N), 5126, 'VEC3', 34962), TEXCOORD_0=add_acc(UV.astype(np.float32), 5126, 'VEC2', 34962))
    if C is not None: attrs['COLOR_0'] = add_acc(C.astype(np.float32), 5126, 'VEC3', 34962)
    ind = add_acc(I.astype(np.uint32 if big else np.uint16), 5125 if big else 5123, 'SCALAR', 34963)
    gmeshes.append(dict(name=name, primitives=[dict(attributes=attrs, indices=ind, material=mat)]))
    nodes.append(dict(name=name, mesh=len(gmeshes) - 1)); return len(nodes) - 1

skipped = 0
building_nodes = []
for m in meshes:
    if m.get('effect') or not len(m['I']): skipped += 1; continue
    t = tex_for(m['tex'], m['mask'])
    if t is None: skipped += 1; continue
    mat = material(m['tex'], t, m['mask'], m['two'], LIGHT)
    building_nodes.append(add_mesh(m['tex'], m['P'], m['N'], m['UV'], m['I'], mat, m.get('C')))

terr_nodes = []
for t in terrains:
    TP, TI = t['TP'], t['TI']
    terr_tex = add_image(Image.fromarray(t['col']), False, 'terrain_' + t['name'])
    tm = material('terrain_' + t['name'], terr_tex, False, False, LIGHT)
    TN = np.zeros_like(TP)   # vertex normals from the faces
    f = TI.reshape(-1, 3); fn = np.cross(TP[f[:, 1]] - TP[f[:, 0]], TP[f[:, 2]] - TP[f[:, 0]])
    for kk in range(3): np.add.at(TN, f[:, kk], fn)
    TN /= np.linalg.norm(TN, axis=1, keepdims=True); TN *= np.sign(TN[:, 2:3]) + (TN[:, 2:3] == 0)
    terr_nodes.append(add_mesh('terrain_' + t['name'], TP, TN, t['TUV'], TI, tm))

anchor_node = len(nodes)
nodes.append(dict(name='anchor', translation=[0, 0, 0], extras=dict(server=[AX, AY, AZ], note='server point of the scene origin')))
nodes.append(dict(name='buildings', children=building_nodes))
nodes.append(dict(name=os.path.splitext(os.path.basename(out))[0], children=terr_nodes + [len(nodes) - 1, anchor_node]))
root = len(nodes) - 1
extras = dict(anchor_server=[AX, AY, AZ], units='1 glTF unit = 1 L2 unit',
              mapping='glTF (x, y, z) = (X - AX, Z - AZ, Y - AY); server (X, Y, Z) = (x + AX, z + AY, y + AZ)',
              box=[X0, Y0, X1, Y1], lighting='baked (sun + ambient, unlit materials)' if LIGHT else 'none (PBR, light it in the engine)',
              sun_direction_gltf=to_gl_n(Ldir[None])[0].tolist())
g = dict(asset=dict(version='2.0', generator='l2Server build_scene_glb.py'), scene=0, scenes=[dict(name=os.path.splitext(os.path.basename(out))[0], nodes=[root], extras=extras)],
         nodes=nodes, meshes=gmeshes, materials=materials, textures=textures, images=images,
         samplers=[dict(magFilter=9729, minFilter=9987, wrapS=10497, wrapT=10497)],
         accessors=accs, bufferViews=views, buffers=[dict(byteLength=0)])
if LIGHT: g['extensionsUsed'] = ['KHR_materials_unlit']
while len(bin_) % 4: bin_.append(0)
g['buffers'][0]['byteLength'] = len(bin_)
js = json.dumps(g, separators=(',', ':')).encode(); js += b' ' * ((-len(js)) % 4)
with open(out, 'wb') as fo:
    fo.write(struct.pack('<III', 0x46546C67, 2, 12 + 8 + len(js) + 8 + len(bin_)))
    fo.write(struct.pack('<II', len(js), 0x4E4F534A)); fo.write(js)
    fo.write(struct.pack('<II', len(bin_), 0x004E4942)); fo.write(bin_)
print(f'{out}: {os.path.getsize(out) / 1e6:.1f} MB, {len(gmeshes)} meshes, {len(images)} images, skipped {skipped}')
