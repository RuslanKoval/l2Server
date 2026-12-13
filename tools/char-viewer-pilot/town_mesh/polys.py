import struct, math
from upk import *
def _plausible(b, q, end):
    if q == end: return True
    if q + 1 + 48 > end: return False
    nv = b[q]
    if not (3 <= nv <= 24): return False
    f = struct.unpack_from('<12f', b, q + 1)
    if any(not math.isfinite(x) or abs(x) > 1e7 for x in f): return False
    nl = math.sqrt(f[3] ** 2 + f[4] ** 2 + f[5] ** 2)
    return 0.9 < nl < 1.1
def parse_polys(p, e):
    pr = p.props(e); b = p.b; r = R(b, pr['_end']); end = e['off'] + e['size']
    n = r.i32(); r.i32(); out = []
    pos = r.p
    for _ in range(n):
        nv = b[pos]
        f = struct.unpack_from('<%df' % (12 + 3 * nv), b, pos + 1)
        s = pos + 1 + 4 * (12 + 3 * nv)
        verts = [f[12 + 3 * i:15 + 3 * i] for i in range(nv)]
        for L in range(10, 40):
            if _plausible(b, s + L, end): break
        else: raise ValueError('no boundary')
        rr = R(b, s + 4); rr.ci(); tex = rr.ci()
        out.append(dict(base=f[0:3], normal=f[3:6], u=f[6:9], v=f[9:12], verts=verts, tex=tex, flags=struct.unpack_from('<I', b, s)[0], tail=b[s:s + L].hex()))
        pos = s + L
    if pos != end: raise ValueError('end mismatch %d' % (end - pos))
    return out
