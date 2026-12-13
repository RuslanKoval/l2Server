#!/usr/bin/env python3
"""Decode and re-encode Lineage 2 Ver413 L2.ini files using the l2encdec RSA key."""

import argparse
import re
import struct
import zlib
from pathlib import Path

HEADER = "Lineage2Ver413".encode("utf-16le")
TAIL_SIZE = 20
TAIL_CRC32_OFFSET = 12
BLOCK_SIZE = 128
BLOCK_BODY_SIZE = 124

RSA_MODULUS = int(
    "75b4d6de5c016544068a1acf125869f43d2e09fc55b8b1e289556daf9b875763"
    "5593446288b3653da1ce91c87bb1a5c18f16323495c55d7d72c0890a83f69bfd"
    "1fd9434eb1c02f3e4679edfa43309319070129c267c85604d87bb65bae205de3"
    "707af1d2108881abb567c3b3d069ae67c3a4c6a3aa93d26413d4c66094ae2039",
    16,
)
RSA_PUBLIC_EXP = int(
    "30b4c2d798d47086145c75063c8e841e719776e400291d7838d3e6c4405b504c"
    "6a07f8fca27f32b86643d2649d1d5f124cdd0bf272f0909dd7352fe10a77b34d"
    "831043d9ae541f8263c6fe3d1c14c2f04e43a7253a6dda9a8c1562cbd493c1b6"
    "31a1957618ad5dfe5ca28553f746e2fc6f2db816c7db223ec91e955081c1de65",
    16,
)
RSA_PRIVATE_EXP = 0x1D


def _align4(x: int) -> int:
    return (x + 3) & ~3


def decode_bytes(raw: bytes) -> bytes:
    if not raw.startswith(HEADER):
        raise ValueError("File does not start with Lineage2Ver413 header")
    body = raw[len(HEADER) : len(raw) - TAIL_SIZE]
    if len(body) % BLOCK_SIZE != 0:
        raise ValueError(f"Encrypted body size {len(body)} is not a multiple of {BLOCK_SIZE}")

    out = bytearray()
    for i in range(0, len(body), BLOCK_SIZE):
        blk = int.from_bytes(body[i : i + BLOCK_SIZE], "big")
        dec = pow(blk, RSA_PRIVATE_EXP, RSA_MODULUS).to_bytes(BLOCK_SIZE, "big")
        chunk_size = min(dec[3], BLOCK_BODY_SIZE)
        data_offset = BLOCK_SIZE - _align4(chunk_size)
        out.extend(dec[data_offset : data_offset + chunk_size])

    uncompressed_size = struct.unpack("<I", out[:4])[0]
    decompressed = zlib.decompress(out[4:])
    if len(decompressed) != uncompressed_size:
        raise ValueError(f"Size mismatch: expected {uncompressed_size}, got {len(decompressed)}")
    return decompressed


def encode_bytes(plain: bytes) -> bytes:
    compressed = struct.pack("<I", len(plain)) + zlib.compress(plain, level=9)
    enc = bytearray()
    for i in range(0, len(compressed), BLOCK_BODY_SIZE):
        chunk = compressed[i : i + BLOCK_BODY_SIZE]
        blk = bytearray(BLOCK_SIZE)
        blk[3] = len(chunk)
        data_offset = BLOCK_SIZE - _align4(len(chunk))
        blk[data_offset : data_offset + len(chunk)] = chunk
        val = int.from_bytes(blk, "big")
        enc.extend(pow(val, RSA_PUBLIC_EXP, RSA_MODULUS).to_bytes(BLOCK_SIZE, "big"))

    payload = HEADER + bytes(enc)
    crc = zlib.crc32(payload) & 0xFFFFFFFF
    tail = bytearray(TAIL_SIZE)
    struct.pack_into("<I", tail, TAIL_CRC32_OFFSET, crc)
    return payload + bytes(tail)


def main() -> None:
    parser = argparse.ArgumentParser(description="Lineage 2 Ver413 L2.ini tool")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_dec = sub.add_parser("decode", help="Decode L2.ini to plain text")
    p_dec.add_argument("input", type=Path)
    p_dec.add_argument("output", type=Path)

    p_enc = sub.add_parser("encode", help="Encode plain text to L2.ini")
    p_enc.add_argument("input", type=Path)
    p_enc.add_argument("output", type=Path)

    p_set = sub.add_parser("set-addr", help="Update ServerAddr in L2.ini in-place")
    p_set.add_argument("ini_path", type=Path)
    p_set.add_argument("server_addr")
    p_set.add_argument("--port", type=int, default=7777)

    args = parser.parse_args()
    if args.cmd == "decode":
        args.output.write_bytes(decode_bytes(args.input.read_bytes()))
    elif args.cmd == "encode":
        args.output.write_bytes(encode_bytes(args.input.read_bytes()))
    elif args.cmd == "set-addr":
        raw = args.ini_path.read_bytes()
        bak = args.ini_path.with_suffix(".ini.bak")
        if not bak.exists():
            bak.write_bytes(raw)
        plain = decode_bytes(raw).decode("latin1")
        plain = re.sub(r"(?m)^ServerAddr=[^\r\n]*", f"ServerAddr={args.server_addr}", plain)
        plain = re.sub(r"(?m)^Port=[^\r\n]*", f"Port={args.port}", plain)
        args.ini_path.write_bytes(encode_bytes(plain.encode("latin1")))
        print(f"Updated {args.ini_path} -> ServerAddr={args.server_addr}, Port={args.port}")


if __name__ == "__main__":
    main()
