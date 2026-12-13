import numpy as np, math, struct
import polys
from upk import *
def rotm(pitch, yaw, roll):
    k = math.pi * 2 / 65536; P, Y, R_ = pitch * k, yaw * k, roll * k
    SP, CP, SY, CY, SR, CR = math.sin(P), math.cos(P), math.sin(Y), math.cos(Y), math.sin(R_), math.cos(R_)
    return np.array([[CP * CY, CP * SY, SP], [SR * SP * CY - CR * SY, SR * SP * SY + CR * CY, -SR * CP], [-(CR * SP * CY + SR * SY), CY * SR - CR * SP * SY, CR * CP]])
def brush_polys(p, box):
    out = []; cache = {}
    for e in p.exports:
        if p.clsname(e) != 'Brush': continue
        pr = p.props(e); l = pr.get('Location')
        if not l: continue
        me = p.exports[pr['Brush'] - 1]; r0 = p.props(me)['_end']; r = R(p.b, r0 + 54); pref = r.ci()
        pe = p.exports[pref - 1]
        if pref not in cache: cache[pref] = polys.parse_polys(p, pe)
        pp = pr.get('PrePivot', (0, 0, 0)); rot = pr.get('Rotation', (0, 0, 0))
        ms = pr.get('MainScale'); sc = struct.unpack_from('<3f', ms[2], 3) if ms and ms[0] == 'raw' and len(ms[2]) >= 13 else (1, 1, 1)
        ps = pr.get('PostScale'); sc2 = struct.unpack_from('<3f', ps[2], 3) if ps and ps[0] == 'raw' and len(ps[2]) >= 13 else (1, 1, 1)
        M = rotm(*rot)
        for q in cache[pref]:
            V = np.array(q['verts'])
            W = ((V - np.array(pp)) * np.array(sc) * np.array(sc2)) @ M + np.array(l)
            c = W.mean(0)
            if box[0] <= c[0] <= box[2] and box[1] <= c[1] <= box[3]:
                out.append(dict(loc_verts=V, w=W, tex=q['tex'], op=pr.get('CsgOper', 0), brush=p.n(e['name']), base=np.array(q['base']), u=np.array(q['u']), v=np.array(q['v']), M=M, pp=np.array(pp), sc=np.array(sc) * np.array(sc2), loc=np.array(l)))
    return out
