import struct, sys
src = sys.argv[1]; dst = sys.argv[2]
raw = open(src, 'rb').read()
data = raw[28:len(raw) - 20]
name = src.split('/')[-1]
for cand in (name, name.rsplit('.', 1)[0]):
    key = sum(ord(c.lower()) for c in cand) & 0xFF
    dec = bytes(b ^ key for b in data)
    if struct.unpack('<I', dec[:4])[0] == 0x9E2A83C1:
        open(dst, 'wb').write(dec)
        print('decoded with filename', cand, 'key', hex(key), 'bytes', len(dec))
        break
else:
    print('no candidate produced a valid package magic'); sys.exit(1)
