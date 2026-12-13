import os, struct, sys
from PIL import Image
from utx import load

def c565(v):
    r = (v >> 11) & 31; g = (v >> 5) & 63; b = v & 31
    return ((r << 3) | (r >> 2), (g << 2) | (g >> 4), (b << 3) | (b >> 2))

def dxt_color(blk, pix, alpha_from_c0c1, a_row=None):
    c0, c1 = struct.unpack_from('<HH', blk, 0)
    p0, p1 = c565(c0), c565(c1)
    if c0 > c1 or not alpha_from_c0c1:
        pal = [p0 + (255,), p1 + (255,),
               tuple((2 * a + b) // 3 for a, b in zip(p0, p1)) + (255,),
               tuple((a + 2 * b) // 3 for a, b in zip(p0, p1)) + (255,)]
    else:
        pal = [p0 + (255,), p1 + (255,),
               tuple((a + b) // 2 for a, b in zip(p0, p1)) + (255,), (0, 0, 0, 0)]
    idx = struct.unpack_from('<I', blk, 4)[0]
    for i in range(16):
        pix[i] = pal[(idx >> (2 * i)) & 3]

def decode(fmt, data, w, h):
    img = Image.new('RGBA', (w, h))
    px = img.load()
    if fmt == 5:  # RGBA8 (BGRA)
        for i in range(w * h):
            b, g, r, a = data[i * 4:i * 4 + 4]
            px[i % w, i // w] = (r, g, b, a)
        return img
    bs = 8 if fmt == 3 else 16
    pix = [None] * 16
    n = 0
    for by in range(0, h, 4):
        for bx in range(0, w, 4):
            blk = data[n:n + bs]; n += bs
            if fmt == 3:
                dxt_color(blk, pix, True)
            else:
                dxt_color(blk[8:], pix, False)
                if fmt == 7:
                    for i in range(16):
                        a4 = (blk[i // 2] >> (4 * (i % 2))) & 15
                        pix[i] = pix[i][:3] + (a4 * 17,)
                else:
                    a0, a1 = blk[0], blk[1]
                    al = [a0, a1]
                    if a0 > a1:
                        al += [((7 - k) * a0 + k * a1) // 7 for k in range(1, 7)]
                    else:
                        al += [((5 - k) * a0 + k * a1) // 5 for k in range(1, 5)] + [0, 255]
                    bits = int.from_bytes(blk[2:8], 'little')
                    for i in range(16):
                        pix[i] = pix[i][:3] + (al[(bits >> (3 * i)) & 7],)
            for i in range(16):
                px[bx + i % 4, by + i // 4] = pix[i]
    return img

def main(src, outdir):
    os.makedirs(outdir, exist_ok=True)
    d, names, imports, exports, ver = load(src)
    ok = skipped = 0
    fmts = {}
    for e in exports:
        if e['cls'] != -2 or e['size'] < 40:
            continue
        o = d[e['off']:e['off'] + e['size']]
        u, v, ub, vb = struct.unpack('<iiBB', o[-10:])
        i = o.find(b'\x06\x01', 0, 140)
        if i < 0 or u < 4 or v < 4 or u != (1 << ub) or v != (1 << vb):
            skipped += 1; continue
        fmt = o[i + 2]
        need = {3: u * v // 2, 7: u * v, 8: u * v, 5: u * v * 4}.get(fmt)
        if need is None or len(o) < 10 + need:
            skipped += 1; fmts[fmt] = fmts.get(fmt, 0) + 1; continue
        img = decode(fmt, o[-10 - need:-10], u, v)
        img.save(os.path.join(outdir, e['name'].lower() + '.png'))
        ok += 1
        fmts[fmt] = fmts.get(fmt, 0) + 1
    print('saved', ok, 'skipped', skipped, 'formats', fmts)

main(sys.argv[1], sys.argv[2])
