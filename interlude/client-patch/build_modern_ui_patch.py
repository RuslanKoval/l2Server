#!/usr/bin/env python3
"""Build, verify, package, and install Wellinton V3 Modern UI + Auto Farm HUD patch."""

from __future__ import annotations

import shutil
import struct
import sys
import zipfile
import zlib
from pathlib import Path

WELLINTON_ROOT = Path(
    "/Users/ruslankoval/.gemini/antigravity/brain/f3151e0d-8cf5-4d44-b934-39de52aed161"
    "/scratch/wellinton_v3/Interface Wellinton V3 - 2020"
)
CLIENT_ROOT = Path("/Users/ruslankoval/Downloads/la2 interlude")
BACKUP_ROOT = CLIENT_ROOT / "_backup_before_modern_ui"

PATCH_ROOT = Path("/Users/ruslankoval/work/l2Server/interlude/client-patch")
STAGED_ROOT = PATCH_ROOT / "modern-ui"
PATCH_ZIP = PATCH_ROOT / "interlude-modern-ui-autofarm-patch.zip"
TOOLS_DIR = Path("/Users/ruslankoval/work/l2Server/tools")

sys.path.insert(0, str(TOOLS_DIR))
import l2ini  # noqa: E402

SAFE_FOOTER = b"\x0cSafePackage\x00"

SYSSTRING_ADDITIONS = [
    (9901, "Farm"),
    (9902, "Auto Farm: ON / OFF"),
    (9903, "Config"),
    (9904, "Auto Farm Settings (.play)"),
    (9905, "Offline"),
    (9906, "Offline Auto Farm (.offlineplay)"),
    (9907, "Alt+B"),
    (9908, "Community Board (Alt+B)"),
    (9909, "Buffs"),
    (9910, "Passive Buffs (.pbuff)"),
    (9911, "Teleport"),
    (9912, "Global Gatekeeper"),
]

HUD_BUTTONS = [
    # (name, x, y, w, h, text_sys_id, tooltip_sys_id, bypass_cmd)
    ("BtnAutoFarm", 5, 4, 52, 22, 9901, 9902, "_bbsvoice;.autofarm toggle"),
    ("BtnFarmMenu", 59, 4, 52, 22, 9903, 9904, "_bbsvoice;.play"),
    ("BtnOffFarm", 113, 4, 52, 22, 9905, 9906, "_bbsvoice;.offlineplay"),
    ("BtnBoard", 5, 28, 52, 22, 9907, 9908, "_bbshome"),
    ("BtnPBuff", 59, 28, 52, 22, 9909, 9910, "_bbsvoice;.pbuff"),
    ("BtnTele", 113, 28, 52, 22, 9911, 9912, "_bbstop;gatekeeper/main.html"),
]

COPY_ASSETS = [
    ("System/NPHRN_Effect.u", "system/NPHRN_Effect.u"),
    ("System/NPHRN_ICO.u", "system/NPHRN_ICO.u"),
    ("System/lineageeffect.u", "system/lineageeffect.u"),
    ("System/SkillGrp.dat", "system/SkillGrp.dat"),
    ("System/Env.int", "system/Env.int"),
    ("Systextures/L2Font-e.utx", "systextures/L2Font-e.utx"),
    ("Systextures/L2Patch.utx", "systextures/L2Patch.utx"),
    ("Systextures/L2UI_CH3.utx", "systextures/L2UI_CH3.utx"),
    ("Systextures/L2UI_Sublimity.utx", "systextures/L2UI_Sublimity.utx"),
    ("Systextures/NPHRN_LET.utx", "systextures/NPHRN_LET.utx"),
    ("Systextures/Was.utx", "systextures/Was.utx"),
    ("Systextures/l2_skilltime.utx", "systextures/l2_skilltime.utx"),
    ("Systextures/l2ui.utx", "systextures/l2ui.utx"),
    ("animations/NPHRN_Skill.usk", "animations/NPHRN_Skill.usk"),
    ("animations/skill.usk", "animations/skill.usk"),
]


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
    assert plain.endswith(SAFE_FOOTER), "Missing SafePackage footer"
    cnt, = struct.unpack("<I", plain[:4])
    pos = 4
    entries: list[tuple[int, str]] = []
    for _ in range(cnt):
        sid, = struct.unpack("<I", plain[pos : pos + 4])
        pos += 4
        strlen, pos = read_ci(plain, pos)
        if strlen < 0:
            byte_len = (-strlen) * 2
            text = plain[pos : pos + byte_len].decode("utf-16le", errors="replace").rstrip("\x00")
            pos += byte_len
        else:
            text = plain[pos : pos + strlen].decode("latin1").rstrip("\x00")
            pos += strlen
        entries.append((sid, text))
    assert pos == len(plain) - len(SAFE_FOOTER), f"Trailing bytes: {len(plain) - len(SAFE_FOOTER) - pos}"
    return entries


def build_sysstring(src: Path, dst: Path) -> None:
    plain = l2ini.decode_bytes(src.read_bytes())
    entries = parse_sysstring_plain(plain)
    assert len(entries) == 2031
    existing_ids = {sid for sid, _ in entries}
    for sid, _ in SYSSTRING_ADDITIONS:
        assert sid not in existing_ids

    out = bytearray(plain[: -len(SAFE_FOOTER)])
    struct.pack_into("<I", out, 0, len(entries) + len(SYSSTRING_ADDITIONS))
    for sid, text in SYSSTRING_ADDITIONS:
        encoded = text.encode("ascii") + b"\x00"
        out.extend(struct.pack("<I", sid))
        out.extend(write_ci(len(encoded)))
        out.extend(encoded)
    out.extend(SAFE_FOOTER)

    patched_raw = l2ini.encode_bytes(bytes(out))

    verify_plain = l2ini.decode_bytes(patched_raw)
    verify_entries = dict(parse_sysstring_plain(verify_plain))
    assert len(verify_entries) == 2031 + len(SYSSTRING_ADDITIONS)
    for sid, text in SYSSTRING_ADDITIONS:
        assert verify_entries[sid] == text

    dst.write_bytes(patched_raw)
    print(f"[sysstring-e.dat] OK: {len(entries)} -> {len(verify_entries)} entries")


def r_xdat_str(buf: bytes, pos: int) -> tuple[str, int]:
    ln = buf[pos]
    if ln == 0:
        return "", pos + 1
    if ln & 0x80:
        strlen, p = read_ci(buf, pos)
        assert strlen < 0
        byte_len = (-strlen) * 2
        s = buf[p : p + byte_len].decode("utf-16le", errors="replace").rstrip("\x00")
        return s, p + byte_len
    raw = buf[pos + 1 : pos + 1 + ln]
    assert raw.endswith(b"\x00"), f"Missing NUL at {hex(pos)}"
    return raw[:-1].decode("latin1"), pos + 1 + ln


def w_xdat_str(s: str) -> bytes:
    if not s:
        return b"\x00"
    enc = s.encode("latin1") + b"\x00"
    assert len(enc) < 0x80
    return bytes([len(enc)]) + enc


def parse_xdat_child(buf: bytes, start: int) -> tuple[str, str, int, int, int]:
    """Return (type, name, w_off, y_off, end_off) for Button or TextBox child."""
    q = start
    ctype, q = r_xdat_str(buf, q)
    name, q = r_xdat_str(buf, q)
    _, q = r_xdat_str(buf, q)  # super
    q += 8
    _, q = r_xdat_str(buf, q)  # parent
    _, q = r_xdat_str(buf, q)
    _, q = r_xdat_str(buf, q)
    q += 12
    w_off = q
    q += 8  # w, h
    has_anc, = struct.unpack("<I", buf[q : q + 4])
    q += 4
    y_off = -1
    if has_anc:
        q += 8
        _, q = r_xdat_str(buf, q)
        y_off = q + 4
        q += 8
    q += 12
    _, q = r_xdat_str(buf, q)  # tooltip type
    q += 4  # tooltip id
    if ctype == "Button":
        _, q = r_xdat_str(buf, q)
        _, q = r_xdat_str(buf, q)
        _, q = r_xdat_str(buf, q)
        _, q = r_xdat_str(buf, q)
        q += 16
    elif ctype == "TextBox":
        _, q = r_xdat_str(buf, q)
        q += 8
        _, q = r_xdat_str(buf, q)
        q += 24
    else:
        raise AssertionError(f"Unexpected child type {ctype} at {hex(start)}")
    return ctype, name, w_off, y_off, q


def make_modern_xdat_button(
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
    out.extend(w_xdat_str("Was.ShortButton"))
    out.extend(w_xdat_str("Was.ShortButton_Down"))
    out.extend(w_xdat_str("Was.ShortButton_Over"))
    out.extend(w_xdat_str("undefined"))
    out.extend(struct.pack("<4i", text_sys_id, -1, -1, -9999))
    return bytes(out)


def build_xdat(src: Path, dst: Path) -> None:
    raw = src.read_bytes()
    header = raw[:28]
    assert header.decode("utf-16le") == "Lineage2Ver121"
    tail = bytearray(raw[-20:])
    assert (zlib.crc32(raw[:-20]) & 0xFFFFFFFF) == struct.unpack("<I", tail[12:16])[0]

    key121 = sum(ord(c) for c in "interface.xdat") & 0xFF
    assert key121 == 0x90
    body = bytearray(b ^ key121 for b in raw[28:-20])

    menu_off = 0x9BB8C
    assert body[menu_off : menu_off + 9] == b"\x08MenuWnd\x00"
    # Locate MenuWnd w, h dynamically (starting at name="MenuWnd": name, super, 8B, parent, u1, u2)
    q = menu_off
    for _ in range(2):
        _, q = r_xdat_str(body, q)
    q += 8
    for _ in range(3):
        _, q = r_xdat_str(body, q)
    q += 12
    mw, mh = struct.unpack("<2i", body[q : q + 8])
    assert (mw, mh) == (170, 46)
    struct.pack_into("<i", body, q + 4, 94)  # height 46 -> 94 (2-row Quick-Dock)

    cc_off = 0x9BCCA
    assert struct.unpack("<i", body[cc_off : cc_off + 4])[0] == 8
    struct.pack_into("<i", body, cc_off, 8 + len(HUD_BUTTONS))

    expected_children = [
        "BtnCharInfo",
        "BtnInventory",
        "BtnMap",
        "BtnSystemMenu",
        "Time",
        "Current",
        "PVP1",
        "Username",
    ]
    cur = 0x9BCCE
    for exp_name in expected_children:
        ctype, cname, _, y_off, cur = parse_xdat_child(body, cur)
        assert cname == exp_name, f"Expected {exp_name}, got {cname}"
        if cname == "BtnCharInfo":
            old_y, = struct.unpack("<i", body[y_off : y_off + 4])
            assert old_y == 8
            struct.pack_into("<i", body, y_off, 54)  # shift 4-icon row down 46px for 2-row dock

    assert cur == 0x9C413
    assert body[cur : cur + 12] == b"\x0bMinimapWnd\x00"

    extra = bytearray()
    for bname, bx, by, bw, bh, btxt, btip, _ in HUD_BUTTONS:
        extra.extend(make_modern_xdat_button(bname, bx, by, bw, bh, btxt, btip))

    new_body = bytes(body[:cur]) + bytes(extra) + bytes(body[cur:])
    enc_payload = bytes(b ^ key121 for b in new_body)
    without_tail = header + enc_payload
    struct.pack_into("<I", tail, 12, zlib.crc32(without_tail) & 0xFFFFFFFF)
    patched_raw = without_tail + bytes(tail)

    # Self-verify CRC32 + all children
    total_children = 8 + len(HUD_BUTTONS)
    assert (zlib.crc32(patched_raw[:-20]) & 0xFFFFFFFF) == struct.unpack("<I", patched_raw[-8:-4])[0]
    v_body = bytes(b ^ key121 for b in patched_raw[28:-20])
    assert struct.unpack("<i", v_body[cc_off : cc_off + 4])[0] == total_children
    v_cur = 0x9BCCE
    parsed_names = []
    for _ in range(total_children):
        _, cname, _, _, v_cur = parse_xdat_child(v_body, v_cur)
        parsed_names.append(cname)
    assert parsed_names == expected_children + [b[0] for b in HUD_BUTTONS]
    assert v_body[v_cur : v_cur + 12] == b"\x0bMinimapWnd\x00"

    dst.write_bytes(patched_raw)
    print(f"[interface.xdat] OK: MenuWnd 170x46->170x94, children {len(parsed_names)} ({parsed_names[8:]})")


def ue2_bytecode_mem_size(code: bytes) -> int:
    pos = 0
    mem = 0
    while pos < len(code):
        op = code[pos]
        if op == 0x05:
            pos += 2
            mem += 2
        elif op in (0x00, 0x1B, 0x1C):
            _, pos = read_ci(code, pos + 1)
            mem += 5
        elif op in (0x06, 0x0A):
            pos += 3
            mem += 3
        elif op == 0x1F:
            nul = code.index(0, pos + 1)
            mem += (nul + 1) - pos
            pos = nul + 1
        elif op in (0x04, 0x0B, 0x16):
            pos += 1
            mem += 1
        else:
            raise AssertionError(f"Unsupported opcode {hex(op)} at {pos}")
    return mem


def build_onclick_bytecode(request_bypass_imp_idx: int) -> tuple[bytes, int]:
    orig_cases = [
        ("BtnCharInfo", bytes.fromhex("1b640f")),
        ("BtnInventory", bytes.fromhex("1b650f")),
        ("BtnMap", bytes.fromhex("1b660f")),
        ("BtnSystemMenu", bytes.fromhex("1b670f")),
    ]
    req_call = b"\x1c" + write_ci(request_bypass_imp_idx)
    switch_hdr = bytes.fromhex("050000645a")
    hdr_mem = ue2_bytecode_mem_size(switch_hdr)
    assert hdr_mem == 7

    case_payloads: list[bytes] = []
    for btn_name, fn_call in orig_cases:
        case_payloads.append(b"\x1f" + btn_name.encode("ascii") + b"\x00" + fn_call + b"\x16")
    for btn_name, _, _, _, _, _, _, bypass_cmd in HUD_BUTTONS:
        case_payloads.append(
            b"\x1f"
            + btn_name.encode("ascii")
            + b"\x00"
            + req_call
            + b"\x1f"
            + bypass_cmd.encode("ascii")
            + b"\x00"
            + b"\x16"
        )

    mem_pos = hdr_mem
    case_next_mem: list[int] = []
    for payload in case_payloads:
        mem_pos += 3 + ue2_bytecode_mem_size(payload) + 3
        case_next_mem.append(mem_pos)
    end_jump_mem = mem_pos
    total_mem = end_jump_mem + 5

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
    body = bytearray(src.read_bytes())
    magic, ver, lic, flags, nc, no, ec, eo, ic, io = struct.unpack("<IHHIIIIIII", body[:36])
    assert magic == 0x9E2A83C1 and ver == 126 and ec == 10379 and eo == 0xF7C0E

    p = no
    names: list[str] = []
    for _ in range(nc):
        l, p = read_ci(body, p)
        s = (
            body[p : p + (-l) * 2].decode("utf-16le", errors="replace")
            if l < 0
            else body[p : p + l].decode("latin1", errors="replace")
        ).rstrip("\x00")
        p += (-l) * 2 if l < 0 else l
        p += 4
        names.append(s)

    p = io
    req_bypass_imp = 0
    for i in range(ic):
        _, p = read_ci(body, p)
        _, p = read_ci(body, p)
        _, = struct.unpack("<i", body[p : p + 4])
        p += 4
        on, p = read_ci(body, p)
        if names[on] == "RequestBypassToServer":
            req_bypass_imp = -(i + 1)
    assert req_bypass_imp == -183

    p = eo
    exports = []
    for i in range(ec):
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
    assert p == len(body)

    target = exports[7717 - 1]
    assert names[target[4]] == "OnClickButton" and target[6] == 130 and target[7] == 0xBC7DE
    orig_func = bytes(body[target[7] : target[7] + target[6]])
    orig_script_len, = struct.unpack("<I", orig_func[19:23])
    assert orig_script_len == 0x6E
    orig_code = orig_func[23 : len(orig_func) - 7]
    assert ue2_bytecode_mem_size(orig_code) == 0x6E

    new_code, new_mem_len = build_onclick_bytecode(req_bypass_imp)
    func_hdr = bytearray(orig_func[:23])
    struct.pack_into("<I", func_hdr, 19, new_mem_len)
    new_func = bytes(func_hdr) + new_code + orig_func[-7:]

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
        new_off = eo + len(exp_bytes)
        if target[7] == new_off:
            break
        target[7] = new_off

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
    assert eo + len(exp_bytes) == target[7]

    patched_raw = bytes(body[:eo]) + bytes(exp_bytes) + new_func

    # Self-verify all 10379 exports
    vp = eo
    for i in range(ec):
        _, vp = read_ci(patched_raw, vp)
        _, vp = read_ci(patched_raw, vp)
        vp += 4
        von, vp = read_ci(patched_raw, vp)
        vp += 4
        vss, vp = read_ci(patched_raw, vp)
        vso = 0
        if vss > 0:
            vso, vp = read_ci(patched_raw, vp)
        if i + 1 == 7717:
            assert names[von] == "OnClickButton"
            assert vss == len(new_func) and vso == target[7]
            assert patched_raw[vso : vso + vss] == new_func
        else:
            orig_ss, orig_so = exports[i][6], exports[i][7]
            if orig_ss > 0:
                assert patched_raw[vso : vso + vss] == body[orig_so : orig_so + orig_ss]
    assert vp + len(new_func) == len(patched_raw)

    dst.write_bytes(patched_raw)
    print(
        f"[interface.u] OK: MenuWnd.OnClickButton {len(orig_func)}B -> {len(new_func)}B "
        f"(mem {orig_script_len} -> {new_mem_len}) at {hex(target[7])}"
    )


def resolve_client_path(rel_dest: str) -> Path:
    parts = rel_dest.split("/")
    cur = CLIENT_ROOT
    for part in parts[:-1]:
        matches = [d for d in cur.iterdir() if d.is_dir() and d.name.lower() == part.lower()]
        cur = matches[0] if matches else (cur / part)
    cur.mkdir(parents=True, exist_ok=True)
    matches = [f for f in cur.iterdir() if f.is_file() and f.name.lower() == parts[-1].lower()]
    return matches[0] if matches else (cur / parts[-1])


def main() -> None:
    (STAGED_ROOT / "system").mkdir(parents=True, exist_ok=True)
    (STAGED_ROOT / "systextures").mkdir(parents=True, exist_ok=True)
    (STAGED_ROOT / "animations").mkdir(parents=True, exist_ok=True)

    build_sysstring(WELLINTON_ROOT / "System/sysstring-e.dat", STAGED_ROOT / "system/sysstring-e.dat")
    build_xdat(WELLINTON_ROOT / "System/interface.xdat", STAGED_ROOT / "system/interface.xdat")
    build_interface_u(WELLINTON_ROOT / "System/interface.u", STAGED_ROOT / "system/interface.u")

    for src_rel, dst_rel in COPY_ASSETS:
        shutil.copy2(WELLINTON_ROOT / src_rel, STAGED_ROOT / dst_rel)

    all_rel_files = [
        "system/sysstring-e.dat",
        "system/interface.xdat",
        "system/interface.u",
        *[dst_rel for _, dst_rel in COPY_ASSETS],
    ]

    # Create one-time backup of overwritten client files
    create_backup = not BACKUP_ROOT.exists()
    if create_backup:
        BACKUP_ROOT.mkdir(parents=True, exist_ok=True)

    for rel in all_rel_files:
        client_dst = resolve_client_path(rel)
        if create_backup and client_dst.exists():
            bak_dst = BACKUP_ROOT / rel
            bak_dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(client_dst, bak_dst)
        shutil.copy2(STAGED_ROOT / rel, client_dst)

    # Build distributable zip
    with zipfile.ZipFile(PATCH_ZIP, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for rel in all_rel_files:
            zf.write(STAGED_ROOT / rel, arcname=rel)
        readme = STAGED_ROOT / "README.txt"
        if readme.exists():
            zf.write(readme, arcname="README.txt")

    print(f"[DONE] Installed {len(all_rel_files)} files to {CLIENT_ROOT}")
    print(f"[DONE] Backup dir: {BACKUP_ROOT} (created_now={create_backup})")
    print(f"[DONE] Zip archive: {PATCH_ZIP}")


if __name__ == "__main__":
    main()
