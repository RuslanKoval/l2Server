# Builds a self-contained .glb (and a _nolight variant) for each town: exports the needed client packages with umodel
# (docker image umodel-build), bakes buildings with build_town.py, then terrain + light with build_scene_glb.py.
#
# usage: python3 build_all_glb.py <client dir> <umodel binary> <work dir> <out dir> [town ...]
import json, os, subprocess, sys
from collections import Counter
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from upk import Pkg
import brushes

client, umodel, work, out = sys.argv[1:5]
only = set(sys.argv[5:])
os.makedirs(out, exist_ok=True)
MARGIN = int(os.environ.get("L2_MARGIN", "20000"))  # how far around the town box: fields, roads and hills nearby
print("margin", MARGIN)
# anchor = the town's teleport point on the server (teleporters/*.xml)
ANCHORS = {
    'dion': (15671, 142994, -2704), 'aden': (146705, 25840, -2000), 'giran': (83314, 148012, -3400),
    'darkelf': (9716, 15502, -4500), 'talking_island': (-84141, 244623, -3729), 'elf': (46890, 51531, -2976),
    'orc': (-45186, -112459, -236), 'gludin': (-80749, 149834, -3043), 'dwarf': (115120, -178112, -916),
    'gludio': (-12694, 122776, -3114), 'oren': (83011, 53207, -1470), 'hunter': (117110, 76883, -2670),
    'goddard': (148024, -55281, -2728), 'rune': (43835, -47749, -792), 'heine': (111455, 219400, -3546),
    'schuttgart': (87478, -142297, -1352), 'floran': (17430, 170103, -3506),
}
towns = json.load(open(os.path.join(HERE, '..', 'town', 'index.json')))
maps_dir = os.path.join(client, 'maps')
map_files = {f.lower(): f for f in os.listdir(maps_dir)}

def layer_tex(p, raw):
    # TerrainLayer struct: the object refs it holds (Texture, AlphaMap)
    from upk import R
    rr = R(raw); res = []
    while rr.p < len(raw):
        nm = p.names[rr.ci()]
        if nm == 'None': break
        info = rr.u8(); t = info & 15; st = (info >> 4) & 7
        if t == 10: rr.ci()
        size = {0: 1, 1: 2, 2: 4, 3: 12, 4: 16}.get(st)
        if st == 5: size = rr.u8()
        elif st == 6: size = rr.u16()
        p0 = rr.p
        if t == 5:
            ref = rr.ci()
            if ref: res.append(p.fullname(ref).split('.')[0])
        rr.p = p0 + (size or 0)
    return res

for t in towns:
    name = t['n']
    if name not in ANCHORS or (only and name not in only): continue
    x0, y0, x1, y1 = t['box'][0] - MARGIN, t['box'][1] - MARGIN, t['box'][2] + MARGIN, t['box'][3] + MARGIN
    box = (x0, y0, x1, y1)
    tiles = [f'{tx}_{ty}.unr' for tx in range(int(x0 // 32768) + 20, int(x1 // 32768) + 21) for ty in range(int(y0 // 32768) + 18, int(y1 // 32768) + 19)]
    tiles = [os.path.join(maps_dir, map_files[f]) for f in tiles if f in map_files]
    print(f'== {name}: {[os.path.basename(x) for x in tiles]}', flush=True)
    meshes, texes = Counter(), set()
    for path in tiles:
        p = Pkg(path)
        for e in p.exports:
            c = p.clsname(e)
            if c in ('StaticMeshActor', 'Mover'):
                pr = p.props(e); l = pr.get('Location', (0, 0, 0))
                if 'StaticMesh' in pr and x0 <= l[0] <= x1 and y0 <= l[1] <= y1:
                    pk = p.fullname(pr['StaticMesh']).split('.')[0]
                    if not pk.lower().startswith(('interior_', 'fx_')): meshes[pk] += 1
            elif c == 'TerrainInfo':
                pr = p.props(e)
                texes.add(p.fullname(pr['TerrainMap']).split('.')[0])
                for k, v in pr.items():
                    if k.startswith('Layers') and isinstance(v, tuple) and v[0] == 'raw': texes.update(layer_tex(p, v[2]))
        for q in brushes.brush_polys(p, box):
            if q['tex'] < 0: texes.add(p.fullname(q['tex']).split('.')[0])
    texes.discard('Engine')
    w = os.path.join(work, name); exp = os.path.join(w, 'export'); os.makedirs(exp, exist_ok=True)
    # only the packages not exported yet (a wider box needs more of them)
    todo_m = [m for m in meshes if not os.path.exists(os.path.join(exp, f'log_{m}.txt'))]
    todo_t = [x for x in sorted(texes) if not os.path.exists(os.path.join(exp, f'log_{x}.txt'))]
    print(len(meshes), 'mesh packages,', len(texes), 'texture packages,', len(todo_m) + len(todo_t), 'to export', flush=True)
    if todo_m or todo_t:
        cmd = ' ; '.join([f'/umodel -path=/c -game=l2 -export -gltf -out=/o {m} > /o/log_{m}.txt 2>&1' for m in todo_m] +
                         [f'/umodel -path=/c -game=l2 -export -png -out=/o {x} > /o/log_{x}.txt 2>&1' for x in todo_t])
        subprocess.run(['docker', 'run', '--rm', '--platform', 'linux/amd64', '-v', f'{client}:/c:ro', '-v', f'{exp}:/o', '-v', f'{umodel}:/umodel:ro',
                        'umodel-build', 'bash', '-c', cmd], check=True)
        from PIL import Image
        for root, _, fs in os.walk(exp):
            for f in fs:
                if f.lower().endswith('.tga') and not os.path.exists(os.path.join(root, f[:-4] + '.png')):
                    Image.open(os.path.join(root, f)).save(os.path.join(root, f[:-4] + '.png'))
    b = ','.join(str(int(v)) for v in box); a = ','.join(map(str, ANCHORS[name])); unr = ','.join(tiles)
    env = dict(os.environ, L2_BRUSHES='1', L2_OZ=str(ANCHORS[name][2]))
    subprocess.run([sys.executable, os.path.join(HERE, 'build_town.py'), client, exp, name, unr, b, os.path.join(w, 'bake')], check=True, env=env)
    for suffix, extra in (('', {}), ('_nolight', {'L2_NOLIGHT': '1'})):
        subprocess.run([sys.executable, os.path.join(HERE, 'build_scene_glb.py'), client, exp, os.path.join(w, 'bake', name + '.bin.gz'), unr, b, a,
                        os.path.join(out, name + suffix + '.glb')], check=True, env=dict(os.environ, **extra))
