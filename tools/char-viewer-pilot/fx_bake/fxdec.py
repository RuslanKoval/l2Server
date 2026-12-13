"""Decoder for UnrealScript tagged properties of particle emitters (lineageeffect.u)."""
import struct
from upk import R

def read_tagged(p, r, end=None):
    out = {}
    while True:
        if end is not None and r.p >= end: break
        name = p.names[r.ci()]
        if name == 'None': break
        info = r.u8(); t = info & 15; st = (info >> 4) & 7; arr = info & 0x80
        sname = p.names[r.ci()] if t == 10 else None
        size = {0: 1, 1: 2, 2: 4, 3: 12, 4: 16}.get(st)
        if st == 5: size = r.u8()
        elif st == 6: size = r.u16()
        elif st == 7: size = r.i32()
        idx = 0
        if arr and t != 3:
            b = r.u8()
            if b & 0x80 == 0: idx = b
            elif b & 0xC0 == 0x80: idx = ((b & 0x7F) << 8) | r.u8()
            else: idx = ((b & 0x3F) << 24) | (r.u8() << 16) | (r.u8() << 8) | r.u8()
        p0 = r.p
        if t == 3: v = bool(arr)
        elif t == 1: v = r.u8()
        elif t == 2: v = r.i32()
        elif t == 4: v = r.f32()
        elif t in (5, 8): v = ('obj', r.ci())
        elif t == 6: v = p.names[r.ci()]
        elif t == 9:
            try: v = read_array(p, r, p0 + size)
            except Exception: v = None
        elif t == 10:
            try: v = read_struct(p, sname, r, p0 + size)
            except Exception: v = None
        else: v = None
        r.p = p0 + size
        out[name if idx == 0 else '%s[%d]' % (name, idx)] = v
    return out

def read_array(p, r, end):
    n = r.ci(); items = []
    for _ in range(n):
        if r.p >= end: break
        items.append(read_tagged(p, r, end))
    return items

def read_struct(p, sname, r, end):
    if sname == 'Color': return ('rgba', r.b[r.p + 2], r.b[r.p + 1], r.b[r.p], r.b[r.p + 3])
    if sname == 'Vector': return (r.f32(), r.f32(), r.f32())
    if sname == 'Rotator': return (r.i32(), r.i32(), r.i32())
    return read_tagged(p, r, end)

def decode_emitter(p, e):
    r = R(p.b, e['off'])
    if e['flags'] & 0x02000000:
        node = r.ci(); r.ci(); r.p += 12
        if node: r.ci()
    return read_tagged(p, r, e['off'] + e['size'])

def plain(p, v):
    """Turn decoded values into compact JSON-able data."""
    if isinstance(v, tuple) and v and v[0] == 'obj':
        i = v[1]
        try: return p.fullname(i) if i else None
        except Exception: return None
    if isinstance(v, tuple) and v and v[0] == 'rgba': return list(v[1:])
    if isinstance(v, tuple): return [round(x, 4) if isinstance(x, float) else x for x in v]
    if isinstance(v, float): return round(v, 4)
    if isinstance(v, list): return [plain(p, x) for x in v]
    if isinstance(v, dict):
        if set(v) == {'Min', 'Max'}: return [plain(p, v['Min']), plain(p, v['Max'])]
        if set(v) <= {'X', 'Y', 'Z'} and v: return [plain(p, v.get(a, [0, 0])) for a in 'XYZ']
        return {k: plain(p, x) for k, x in v.items()}
    return v
