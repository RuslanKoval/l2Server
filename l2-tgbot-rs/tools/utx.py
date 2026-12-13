import struct

class R:
    def __init__(s, b, p=0): s.b, s.p = b, p
    def u8(s): v = s.b[s.p]; s.p += 1; return v
    def i32(s): v = struct.unpack_from('<i', s.b, s.p)[0]; s.p += 4; return v
    def u32(s): v = struct.unpack_from('<I', s.b, s.p)[0]; s.p += 4; return v
    def ci(s):
        b = s.u8(); neg = b & 0x80; v = b & 0x3F
        if b & 0x40:
            sh = 6
            while True:
                b = s.u8(); v |= (b & 0x7F) << sh; sh += 7
                if not (b & 0x80): break
        return -v if neg else v

def load(path):
    d = open(path, 'rb').read()
    r = R(d, 4)
    ver = struct.unpack_from('<H', d, 4)[0]
    r.p = 12
    nc, no, ec, eo, ic, io = (r.u32() for _ in range(6))
    r.p = no
    names = []
    for _ in range(nc):
        n = r.ci(); s = d[r.p:r.p + n].rstrip(b'\0').decode('latin1'); r.p += n; r.u32(); names.append(s)
    r.p = io
    imports = []
    for _ in range(ic):
        cp = r.ci(); cn = r.ci(); pk = r.i32(); on = r.ci()
        imports.append((names[cp], names[cn], pk, names[on]))
    r.p = eo
    exports = []
    for _ in range(ec):
        cls = r.ci(); sup = r.ci(); pk = r.i32(); on = r.ci(); fl = r.u32(); sz = r.ci()
        off = r.ci() if sz > 0 else 0
        exports.append(dict(cls=cls, pkg=pk, name=names[on], size=sz, off=off))
    return d, names, imports, exports, ver

if __name__ == '__main__':
    d, names, imports, exports, ver = load('/tmp/Icon_dec.utx')
    print('ver', ver, 'names', len(names), 'imports', imports, 'exports', len(exports))
    from collections import Counter
    print(Counter(e['cls'] for e in exports).most_common(5))
    for e in exports[:3]:
        print(e)
    e = exports[0]
    print(d[e['off']:e['off'] + 96].hex(' '))
