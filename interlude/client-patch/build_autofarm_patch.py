#!/usr/bin/env python3
"""Build and install the Interlude C6 HUD Auto Farm patch (MenuWnd + sysstring + interface.u)."""

from __future__ import annotations

import shutil
import struct
import sys
import zipfile
import zlib
from pathlib import Path

CLIENT_SYSTEM = Path("/Users/ruslankoval/Downloads/Euro-PvP_Client_ru_en/system")
PATCH_ROOT = Path("/Users/ruslankoval/work/l2Server/interlude/client-patch")
PATCH_SYSTEM = PATCH_ROOT / "system"
PATCH_ZIP = PATCH_ROOT / "interlude-autofarm-patch.zip"
TOOLS_DIR = Path("/Users/ruslankoval/work/l2Server/tools")

sys.path.insert(0, str(TOOLS_DIR))
import l2ini  # noqa: E402

SYSSTRING_ADDITIONS = [
    (9901, "AutoFarm"),
    (9902, "Auto Farm: ON / OFF"),
    (9903, "Menu"),
    (9904, "Auto Farm Settings"),
    (9905, "OffFarm"),
    (9906, "Offline Auto Farm"),
]

HUD_BUTTONS = [
    # (name, x, y, w, h, text_sys_id, tooltip_sys_id, bypass_cmd)
    ("BtnAutoFarm", 20, 12, 66, 22, 9901, 9902, "_bbsvoice;.autofarm toggle"),
    ("BtnFarmMenu", 88, 12, 48, 22, 9903, 9904, "_bbsvoice;.play"),
    ("BtnOffFarm", 138, 12, 56, 22, 9905, 9906, "_bbsvoice;.offlineplay"),
]


def get_source_file(filename: str) -> Path:
    bak = CLIENT_SYSTEM / f"{filename}.orig_bak"
    cur = CLIENT_SYSTEM / filename
    if not bak.exists():
        shutil.copy2(cur, bak)
    return bak


def read_ci(buf: bytes, pos: int) -> tuple[int, int]:
    b0 = buf[pos]
    pos += 1
    neg = bool(b0 & 0x80)
    val = b0 & 0x3F
    if b0 & 0x40:
        b1 = buf[pos]
        pos += 1
        val |= (b1 & 0x7F) << 6
        if b1 & 0x80:
            b2 = buf[pos]
            pos += 1
            val |= (b2 & 0x7F) << 13
            if b2 & 0x80:
                b3 = buf[pos]
                pos += 1
                val |= (b3 & 0x7F) << 20
                if b3 & 0x80:
                    b4 = buf[pos]
                    pos += 1
                    val |= b4 << 27
    return (-val if neg else val), pos


def write_ci(val: int) -> bytes:
    neg = val < 0
    v = abs(val)
    out = bytearray()
    b0 = (v & 0x3F) | (0x80 if neg else 0)
    v >>= 6
    if v:
        b0 |= 0x40
    out.append(b0)
    while v:
        b = v & 0x7F
        v >>= 7
        if v:
            b |= 0x80
        out.append(b)
    return bytes(out)


def parse_sysstring_plain(plain: bytes) -> list[tuple[int, str]]:
    cnt, = struct.unpack("<I", plain[:4])
    pos = 4
    entries: list[tuple[int, str]] = []
    for _ in range(cnt):
        sid, = struct.unpack("<I", plain[pos : pos + 4])
        pos += 4
        strlen, pos = read_ci(plain, pos)
        if strlen < 0:
            byte_len = (-strlen) * 2
            text = plain[pos : pos + byte_len].decode("utf-16le").rstrip("\x00")
            pos += byte_len
        else:
            text = plain[pos : pos + strlen].decode("latin1").rstrip("\x00")
            pos += strlen
        entries.append((sid, text))
    assert plain.endswith(b"\x0cSafePackage\x00"), "Missing SafePackage footer in sysstring-e.dat"
    assert pos == len(plain) - 13, f"Trailing bytes before SafePackage in sysstring-e.dat: {len(plain) - 13 - pos}"
    return entries


SAFE_FOOTER = b"\x0cSafePackage\x00"


def build_sysstring(src: Path, dst: Path) -> None:
    raw = src.read_bytes()
    plain = l2ini.decode_bytes(raw)
    entries = parse_sysstring_plain(plain)
    existing_ids = {sid for sid, _ in entries}
    for sid, _ in SYSSTRING_ADDITIONS:
        assert sid not in existing_ids, f"sysstring id {sid} already exists"

    out = bytearray(plain[:-len(SAFE_FOOTER)])
    struct.pack_into("<I", out, 0, len(entries) + len(SYSSTRING_ADDITIONS))
    for sid, text in SYSSTRING_ADDITIONS:
        encoded = text.encode("ascii") + b"\x00"
        out.extend(struct.pack("<I", sid))
        out.extend(write_ci(len(encoded)))
        out.extend(encoded)
    out.extend(SAFE_FOOTER)

    patched_raw = l2ini.encode_bytes(bytes(out))

    # Self-verify round-trip decode
    verify_plain = l2ini.decode_bytes(patched_raw)
    verify_entries = dict(parse_sysstring_plain(verify_plain))
    assert len(verify_entries) == len(entries) + len(SYSSTRING_ADDITIONS)
    for sid, text in SYSSTRING_ADDITIONS:
        assert verify_entries[sid] == text

    dst.write_bytes(patched_raw)
    print(f"[sysstring-e.dat] OK: {len(entries)} -> {len(verify_entries)} entries")


def r_xdat_str(buf: bytes, pos: int) -> tuple[str, int]:
    ln = buf[pos]
    if ln == 0:
        return "", pos + 1
    assert ln < 0x80, f"Unexpected xdat string len {hex(ln)} at {hex(pos)}"
    raw = buf[pos + 1 : pos + 1 + ln]
    assert raw.endswith(b"\x00"), f"Missing NUL at {hex(pos)}"
    return raw[:-1].decode("latin1"), pos + 1 + ln


def w_xdat_str(s: str) -> bytes:
    if not s:
        return b"\x00"
    enc = s.encode("latin1") + b"\x00"
    assert len(enc) < 0x80
    return bytes([len(enc)]) + enc


def parse_xdat_child_geom_offsets(buf: bytes, start: int) -> tuple[str, str, int, int, int]:
    """Return (type, name, w_off, x_off, end_off) for a Texture or Button child."""
    q = start
    ctype, q = r_xdat_str(buf, q)
    name, q = r_xdat_str(buf, q)
    _, q = r_xdat_str(buf, q)  # super
    q += 8  # unk100, unk101
    _, q = r_xdat_str(buf, q)  # parent
    _, q = r_xdat_str(buf, q)  # u1
    _, q = r_xdat_str(buf, q)  # u2
    q += 12  # f0, f1, f2
    w_off = q
    q += 8  # w, h
    has_anc, = struct.unpack("<I", buf[q : q + 4])
    q += 4
    x_off = -1
    if has_anc:
        q += 8  # anchor1, anchor2
        _, q = r_xdat_str(buf, q)  # anchor target
        x_off = q
        q += 8  # x, y
    q += 12  # c1, c2, u3
    _, q = r_xdat_str(buf, q)  # tooltip type
    q += 4  # tooltip id
    if ctype == "Texture":
        _, q = r_xdat_str(buf, q)  # tex
        q += 32
    elif ctype == "Button":
        _, q = r_xdat_str(buf, q)  # normalTex
        _, q = r_xdat_str(buf, q)  # pushedTex
        _, q = r_xdat_str(buf, q)  # highlightTex
        _, q = r_xdat_str(buf, q)  # buttonNameText
        q += 16
    else:
        raise AssertionError(f"Unexpected child type {ctype}")
    return ctype, name, w_off, x_off, q


def make_xdat_button(
    name: str,
    x: int,
    y: int,
    w: int,
    h: int,
    text_sys_id: int,
    tooltip_sys_id: int,
) -> bytes:
    out = bytearray()
    out.extend(w_xdat_str("Button"))
    out.extend(w_xdat_str(name))
    out.extend(w_xdat_str("undefined"))
    out.extend(struct.pack("<2i", -1, -1))
    out.extend(w_xdat_str("MenuWnd"))
    out.extend(w_xdat_str("undefined"))
    out.extend(w_xdat_str("undefined"))
    out.extend(struct.pack("<5i", 1, 1, 1, w, h))
    out.extend(struct.pack("<3i", 1, 1, 1))
    out.extend(w_xdat_str(""))
    out.extend(struct.pack("<5i", x, y, -1, -1, 0))
    out.extend(w_xdat_str("Text"))
    out.extend(struct.pack("<i", tooltip_sys_id))
    out.extend(w_xdat_str("L2UI_CH3.Button.SmallButton2"))
    out.extend(w_xdat_str("L2UI_CH3.Button.SmallButton2_down"))
    out.extend(w_xdat_str("undefined"))
    out.extend(w_xdat_str("undefined"))
    out.extend(struct.pack("<4i", text_sys_id, -1, -1, -9999))
    return bytes(out)


def build_xdat(src: Path, dst: Path) -> None:
    raw = src.read_bytes()
    body = bytearray(raw[:-20])
    tail = bytearray(raw[-20:])
    stored_crc, = struct.unpack("<I", tail[12:16])
    assert tail[:12] == b"\x00\x00\x00\x00\x10\x00\x00\x00\x68\x00\x00\x00"
    assert tail[16:20] == b"\x00\x00\x00\x00"
    assert (zlib.crc32(body) & 0xFFFFFFFF) == stored_crc

    menu_hdr = 0x37619
    assert body[menu_hdr : menu_hdr + 9] == b"\x08MenuWnd\x00"
    assert struct.unpack("<2i", body[0x37658 : 0x37660]) == (173, 46)
    assert struct.unpack("<i", body[0x37752 : 0x37756])[0] == 7

    delta = 180
    struct.pack_into("<i", body, 0x37658, 173 + delta)
    struct.pack_into("<i", body, 0x37752, 7 + len(HUD_BUTTONS))

    # Walk the 7 existing children dynamically and shift geometry
    cur = 0x37756
    expected_names = [
        "MenuWndBackTexLeft",
        "MenuWndBackTexMiddle",
        "MenuWndBackTexRight",
        "BtnCharInfo",
        "BtnInventory",
        "BtnMap",
        "BtnSystemMenu",
    ]
    for exp_name in expected_names:
        ctype, cname, w_off, x_off, cur = parse_xdat_child_geom_offsets(body, cur)
        assert cname == exp_name, f"Expected {exp_name}, got {cname}"
        if cname == "MenuWndBackTexMiddle":
            old_w, = struct.unpack("<i", body[w_off : w_off + 4])
            assert old_w == 129
            struct.pack_into("<i", body, w_off, old_w + delta)
        elif cname == "MenuWndBackTexRight" or ctype == "Button":
            old_x, = struct.unpack("<i", body[x_off : x_off + 4])
            struct.pack_into("<i", body, x_off, old_x + delta)

    assert cur == 0x37DFF
    assert body[cur : cur + 12] == b"\x0bMinimapWnd\x00"

    extra_buttons = bytearray()
    for bname, bx, by, bw, bh, btxt, btip, _ in HUD_BUTTONS:
        extra_buttons.extend(make_xdat_button(bname, bx, by, bw, bh, btxt, btip))

    new_body = bytes(body[:cur]) + bytes(extra_buttons) + bytes(body[cur:])
    new_crc = zlib.crc32(new_body) & 0xFFFFFFFF
    struct.pack_into("<I", tail, 12, new_crc)
    patched_raw = new_body + bytes(tail)

    # Self-verify all 10 MenuWnd children parse cleanly and align on MinimapWnd
    v_body = patched_raw[:-20]
    v_tail = patched_raw[-20:]
    assert (zlib.crc32(v_body) & 0xFFFFFFFF) == struct.unpack("<I", v_tail[12:16])[0]
    assert struct.unpack("<i", v_body[0x37658 : 0x37660][:4])[0] == 353
    assert struct.unpack("<i", v_body[0x37752 : 0x37756])[0] == 10
    v_cur = 0x37756
    parsed_names = []
    for _ in range(10):
        _, cname, _, _, v_cur = parse_xdat_child_geom_offsets(v_body, v_cur)
        parsed_names.append(cname)
    assert parsed_names == expected_names + [b[0] for b in HUD_BUTTONS]
    assert v_body[v_cur : v_cur + 12] == b"\x0bMinimapWnd\x00"
    assert b"\x08MenuWnd\x00" in v_body[0x81E00:]

    dst.write_bytes(patched_raw)
    print(f"[interface.xdat] OK: MenuWnd width 173->353, children {len(parsed_names)} ({parsed_names[-3:]})")


def ue2_bytecode_mem_size(code: bytes) -> int:
    """Compute exact UE2 deserialized in-memory bytecode length for OnClickButton constructs."""
    pos = 0
    mem = 0
    while pos < len(code):
        op = code[pos]
        if op == 0x05:  # EX_Switch: opcode(1) + sizeByte(1) + expr
            pos += 2
            mem += 2
        elif op in (0x00, 0x1B, 0x1C):  # LocalVar / VirtualFunc / FinalFunc: opcode(1) + ci -> 1 + 4
            _, pos = read_ci(code, pos + 1)
            mem += 5
        elif op in (0x06, 0x0A):  # EX_Jump / EX_Case: opcode(1) + uint16
            pos += 3
            mem += 3
        elif op == 0x1F:  # EX_StringConst: opcode(1) + NUL-terminated bytes
            nul = code.index(0, pos + 1)
            mem += (nul + 1) - pos
            pos = nul + 1
        elif op in (0x04, 0x0B, 0x16):  # EX_Return, EX_Nothing, EX_EndFunctionParms
            pos += 1
            mem += 1
        else:
            raise AssertionError(f"Unsupported opcode {hex(op)} at {pos}")
    return mem


def build_onclick_bytecode(request_bypass_imp_idx: int) -> tuple[bytes, int]:
    """Build MenuWnd.OnClickButton bytecode body + return total mem size."""
    orig_cases = [
        ("BtnCharInfo", bytes.fromhex("1b730d")),
        ("BtnInventory", bytes.fromhex("1b720d")),
        ("BtnMap", bytes.fromhex("1b710d")),
        ("BtnSystemMenu", bytes.fromhex("1b700d")),
    ]
    req_call = b"\x1c" + write_ci(request_bypass_imp_idx)
    switch_hdr = bytes.fromhex("0500004747")
    hdr_mem = ue2_bytecode_mem_size(switch_hdr)
    assert hdr_mem == 7

    # Assemble case bodies first (without jump target / next offsets)
    case_payloads: list[bytes] = []
    for btn_name, fn_call in orig_cases:
        b = b"\x1f" + btn_name.encode("ascii") + b"\x00" + fn_call + b"\x16"
        case_payloads.append(b)
    for btn_name, _, _, _, _, _, _, bypass_cmd in HUD_BUTTONS:
        b = (
            b"\x1f"
            + btn_name.encode("ascii")
            + b"\x00"
            + req_call
            + b"\x1f"
            + bypass_cmd.encode("ascii")
            + b"\x00"
            + b"\x16"
        )
        case_payloads.append(b)

    # First pass computes exact memory offset of each case and final default/return
    mem_pos = hdr_mem
    case_next_mem: list[int] = []
    for payload in case_payloads:
        mem_pos += 3 + ue2_bytecode_mem_size(payload) + 3  # EX_Case(3) + payload + EX_Jump(3)
        case_next_mem.append(mem_pos)
    end_jump_mem = mem_pos  # points to EX_Case 0xFFFF
    total_mem = end_jump_mem + 3 + 2  # + EX_Case(FFFF) + EX_Return EX_Nothing

    out = bytearray(switch_hdr)
    for payload, next_mem in zip(case_payloads, case_next_mem):
        out.append(0x0A)
        out.extend(struct.pack("<H", next_mem))
        out.extend(payload)
        out.append(0x06)
        out.extend(struct.pack("<H", end_jump_mem))
    out.extend(b"\x0a\xff\xff\x04\x0b")

    assert ue2_bytecode_mem_size(bytes(out)) == total_mem
    return bytes(out), total_mem


def build_interface_u(src: Path, dst: Path) -> None:
    raw = src.read_bytes()
    header = raw[:28]
    assert header.decode("utf-16le") == "Lineage2Ver111"
    tail = bytearray(raw[-20:])
    assert tail[:12] == b"\x00\x00\x00\x00\x10\x00\x00\x00\x68\x00\x00\x00"
    assert (zlib.crc32(raw[:-20]) & 0xFFFFFFFF) == struct.unpack("<I", tail[12:16])[0]

    body = bytearray(b ^ 0xAC for b in raw[28:-20])
    magic, ver, lic, flags, name_cnt, name_off, exp_cnt, exp_off, imp_cnt, imp_off = struct.unpack(
        "<IHHIIIIIII", body[:36]
    )
    assert magic == 0x9E2A83C1 and exp_cnt == 7044 and exp_off == 0x1C3A1E

    # Parse names
    p = name_off
    names: list[str] = []
    for _ in range(name_cnt):
        l, p = read_ci(body, p)
        if l < 0:
            s = body[p : p + (-l) * 2].decode("utf-16le").rstrip("\x00")
            p += (-l) * 2
        else:
            s = body[p : p + l].decode("latin1").rstrip("\x00")
            p += l
        p += 4
        names.append(s)

    # Parse imports
    p = imp_off
    req_bypass_imp = 0
    for i in range(imp_cnt):
        _, p = read_ci(body, p)
        _, p = read_ci(body, p)
        _, = struct.unpack("<i", body[p : p + 4])
        p += 4
        on, p = read_ci(body, p)
        if names[on] == "RequestBypassToServer":
            req_bypass_imp = -(i + 1)
    assert req_bypass_imp == -285

    # Parse exports
    p = exp_off
    exports = []
    for i in range(exp_cnt):
        cls, p = read_ci(body, p)
        sup, p = read_ci(body, p)
        pkg, = struct.unpack("<i", body[p : p + 4])
        p += 4
        on, p = read_ci(body, p)
        ofl, = struct.unpack("<I", body[p : p + 4])
        p += 4
        ss, p = read_ci(body, p)
        so = 0
        if ss > 0:
            so, p = read_ci(body, p)
        exports.append([i + 1, cls, sup, pkg, on, ofl, ss, so])
    assert p == len(body), f"Unexpected trailing bytes after ExportTable: {len(body) - p}"

    target = exports[4864 - 1]
    assert names[target[4]] == "OnClickButton" and target[6] == 129 and target[7] == 0x3903A
    orig_func = bytes(body[target[7] : target[7] + target[6]])
    orig_script_len, = struct.unpack("<I", orig_func[18:22])
    assert orig_script_len == 0x6E
    orig_code = orig_func[22 : len(orig_func) - 7]
    assert ue2_bytecode_mem_size(orig_code) == 0x6E

    new_code, new_mem_len = build_onclick_bytecode(req_bypass_imp)
    func_hdr = bytearray(orig_func[:22])
    struct.pack_into("<I", func_hdr, 18, new_mem_len)
    new_func = bytes(func_hdr) + new_code + orig_func[-7:]

    # Update export 4864 and solve serialized ExportTable offset fixed-point
    target[6] = len(new_func)
    for _ in range(3):
        exp_bytes = bytearray()
        for e in exports:
            exp_bytes.extend(write_ci(e[1]))
            exp_bytes.extend(write_ci(e[2]))
            exp_bytes.extend(struct.pack("<i", e[3]))
            exp_bytes.extend(write_ci(e[4]))
            exp_bytes.extend(struct.pack("<I", e[5]))
            exp_bytes.extend(write_ci(e[6]))
            if e[6] > 0:
                exp_bytes.extend(write_ci(e[7]))
        new_off = exp_off + len(exp_bytes)
        if target[7] == new_off:
            break
        target[7] = new_off

    # Final serialize with converged target[7]
    exp_bytes = bytearray()
    for e in exports:
        exp_bytes.extend(write_ci(e[1]))
        exp_bytes.extend(write_ci(e[2]))
        exp_bytes.extend(struct.pack("<i", e[3]))
        exp_bytes.extend(write_ci(e[4]))
        exp_bytes.extend(struct.pack("<I", e[5]))
        exp_bytes.extend(write_ci(e[6]))
        if e[6] > 0:
            exp_bytes.extend(write_ci(e[7]))
    assert exp_off + len(exp_bytes) == target[7]

    new_body = bytes(body[:exp_off]) + bytes(exp_bytes) + new_func
    enc_payload = bytes(b ^ 0xAC for b in new_body)
    without_tail = header + enc_payload
    struct.pack_into("<I", tail, 12, zlib.crc32(without_tail) & 0xFFFFFFFF)
    patched_raw = without_tail + bytes(tail)

    # Self-verify patched interface.u
    assert (zlib.crc32(patched_raw[:-20]) & 0xFFFFFFFF) == struct.unpack("<I", patched_raw[-8:-4])[0]
    v_body = bytes(b ^ 0xAC for b in patched_raw[28:-20])
    vp = exp_off
    for i in range(exp_cnt):
        _, vp = read_ci(v_body, vp)
        _, vp = read_ci(v_body, vp)
        vp += 4
        von, vp = read_ci(v_body, vp)
        vp += 4
        vss, vp = read_ci(v_body, vp)
        vso = 0
        if vss > 0:
            vso, vp = read_ci(v_body, vp)
        if i + 1 == 4864:
            assert names[von] == "OnClickButton"
            assert vss == len(new_func) and vso == target[7]
            assert v_body[vso : vso + vss] == new_func
    assert vp == target[7]
    assert vp + len(new_func) == len(v_body)

    dst.write_bytes(patched_raw)
    print(
        f"[interface.u] OK: MenuWnd.OnClickButton {len(orig_func)}B -> {len(new_func)}B "
        f"(mem {orig_script_len} -> {new_mem_len}) at {hex(target[7])}"
    )


def main() -> None:
    PATCH_SYSTEM.mkdir(parents=True, exist_ok=True)

    sys_src = get_source_file("sysstring-e.dat")
    xdat_src = get_source_file("interface.xdat")
    u_src = get_source_file("interface.u")

    build_sysstring(sys_src, PATCH_SYSTEM / "sysstring-e.dat")
    build_xdat(xdat_src, PATCH_SYSTEM / "interface.xdat")
    build_interface_u(u_src, PATCH_SYSTEM / "interface.u")

    # Install into local Interlude client (preserving .orig_bak, untouched l2.ini)
    for fn in ("sysstring-e.dat", "interface.xdat", "interface.u"):
        shutil.copy2(PATCH_SYSTEM / fn, CLIENT_SYSTEM / fn)

    # Package distributable zip archive
    with zipfile.ZipFile(PATCH_ZIP, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for fn in ("sysstring-e.dat", "interface.xdat", "interface.u"):
            zf.write(PATCH_SYSTEM / fn, arcname=f"system/{fn}")
        readme = PATCH_ROOT / "README.txt"
        if readme.exists():
            zf.write(readme, arcname="README.txt")

    print(f"[DONE] Installed to {CLIENT_SYSTEM} and archived to {PATCH_ZIP}")


if __name__ == "__main__":
    main()
