# Minimal reader for Lineage 2 (Interlude) Unreal Engine 2 packages: decrypts Ver111, reads names/imports/exports and tagged properties.
import os, struct, sys

def load(path):
    b = open(path, 'rb').read()
    hdr = b[:28].decode('utf-16le')
    if hdr.startswith('Lineage2Ver111'):
        b = bytes(x ^ 0xAC for x in b[28:])
    elif hdr.startswith('Lineage2Ver121'):
        # the key comes from the lower-case file name
        k = sum(ord(c) for c in os.path.basename(path).lower()) & 0xFF
        b = bytes(x ^ k for x in b[28:])
    elif hdr.startswith('Lineage2Ver'):
        raise ValueError('unsupported ' + hdr)
    return b

class R:
    def __init__(s, b, p=0): s.b = b; s.p = p
    def u8(s): v = s.b[s.p]; s.p += 1; return v
    def u16(s): v = struct.unpack_from('<H', s.b, s.p)[0]; s.p += 2; return v
    def i32(s): v = struct.unpack_from('<i', s.b, s.p)[0]; s.p += 4; return v
    def u32(s): v = struct.unpack_from('<I', s.b, s.p)[0]; s.p += 4; return v
    def f32(s): v = struct.unpack_from('<f', s.b, s.p)[0]; s.p += 4; return v
    def ci(s):
        b0 = s.u8(); neg = b0 & 0x80; v = b0 & 0x3F
        if b0 & 0x40:
            sh = 6
            while True:
                b = s.u8(); v |= (b & 0x7F) << sh; sh += 7
                if not (b & 0x80): break
        return -v if neg else v
    def fstr(s):
        n = s.ci()
        if n == 0: return ''
        if n > 0: v = s.b[s.p:s.p + n - 1].decode('latin1'); s.p += n; return v
        n = -n; v = s.b[s.p:s.p + 2 * (n - 1)].decode('utf-16le'); s.p += 2 * n; return v

class Pkg:
    def __init__(s, path):
        s.b = load(path); r = R(s.b)
        tag = r.u32(); assert tag == 0x9E2A83C1, hex(tag)
        s.ver = r.u16(); s.lic = r.u16(); r.u32()
        nc, no, ec, eo, ic, io = (r.i32() for _ in range(6))
        r = R(s.b, no); s.names = []
        for _ in range(nc): s.names.append(r.fstr()); r.u32()
        r = R(s.b, io); s.imports = []
        for _ in range(ic): s.imports.append(dict(cpkg=r.ci(), cls=r.ci(), pkg=r.i32(), name=r.ci()))
        r = R(s.b, eo); s.exports = []
        for _ in range(ec):
            e = dict(cls=r.ci(), sup=r.ci(), pkg=r.i32(), name=r.ci(), flags=r.u32(), size=r.ci()); e['off'] = r.ci() if e['size'] > 0 else 0
            s.exports.append(e)
    def n(s, i): return s.names[i]
    def objname(s, ref):
        if ref == 0: return None
        if ref < 0: o = s.imports[-ref - 1]
        else: o = s.exports[ref - 1]
        return s.names[o['name']]
    def fullname(s, ref):
        parts = []
        while ref:
            o = s.imports[-ref - 1] if ref < 0 else s.exports[ref - 1]
            parts.append(s.names[o['name']]); ref = o['pkg']
        return '.'.join(reversed(parts))
    def clsname(s, e):
        return s.objname(e['cls']) if e['cls'] else 'Class'
    def props(s, e):
        r = R(s.b, e['off']); end = e['off'] + e['size']; out = {}
        if e['flags'] & 0x02000000:  # RF_HasStack
            node = r.ci(); r.ci(); r.p += 8 + 4
            if node: r.ci()
        while r.p < end:
            name = s.names[r.ci()]
            if name == 'None': break
            info = r.u8(); t = info & 15; st = (info >> 4) & 7; arr = info & 0x80
            sname = s.names[r.ci()] if t == 10 else None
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
            elif t in (5, 8): v = r.ci()
            elif t == 6: v = s.names[r.ci()]
            elif t == 10 and sname in ('Vector',) and size == 12: v = (r.f32(), r.f32(), r.f32())
            elif t == 10 and sname == 'Rotator' and size == 12: v = (r.i32(), r.i32(), r.i32())
            else: v = ('raw', sname, s.b[p0:p0 + size])
            r.p = p0 + size
            out[name if idx == 0 else f'{name}[{idx}]'] = v
        out['_end'] = r.p
        return out

if __name__ == '__main__':
    p = Pkg(sys.argv[1])
    print('ver', p.ver, 'lic', p.lic, 'names', len(p.names), 'imports', len(p.imports), 'exports', len(p.exports))
    from collections import Counter
    print(Counter(p.clsname(e) for e in p.exports).most_common(25))
