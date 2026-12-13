"""Extract cast animation events and optional run cycle lengths from the client UKX packages."""

import json
from pathlib import Path
import re
import struct
import sys

from upk import Pkg, R


def sequence(package, export, name_index):
    # MeshAnimation stores its sequence table after the compressed bone tracks.
    end = export['off'] + export['size']
    data = package.b[max(export['off'], end - 60_000):end]
    key = bytes([name_index]) if name_index < 64 else bytes([64 | (name_index & 63), name_index >> 6])
    matches = []
    offset = 0
    while (start := data.find(key, offset)) != -1:
        offset = start + len(key)
        reader = R(data, offset)
        try:
            if reader.ci() or reader.i32():  # No animation groups or source frame offset.
                continue
            frames, count = reader.i32(), reader.ci()
            if not (2 <= frames <= 240 and 0 <= count <= 18):
                continue
            events = {}
            for _ in range(count):
                time, function, ref = reader.f32(), reader.ci(), reader.ci()
                if not (0 <= time <= 1 and 0 <= function < len(package.names) and 0 <= ref <= len(package.exports)):
                    raise ValueError('Invalid animation event')
                if ref:
                    event = package.clsname(package.exports[ref - 1])
                    events.setdefault(event, time)
            rate = reader.f32()
            if 1 <= rate <= 60 and data[reader.p:reader.p + 8] == bytes(8):
                matches.append((frames / rate, events))
        except (IndexError, ValueError, struct.error):
            continue
    if len(matches) != 1:
        raise ValueError(f'Expected one sequence for {package.n(name_index)}, found {len(matches)}')
    return matches[0]


source, output = map(Path, sys.argv[1:3])
run_output = Path(sys.argv[3]) if len(sys.argv) > 3 else None
notifies = {}
run_lengths = {}
packages = {'magic', 'fighter', 'elf', 'darkelf', 'dwarf', 'orc', 'shaman'}
for path in sorted(source.iterdir()):
    if path.suffix.lower() != '.ukx' or path.stem.lower() not in packages:
        continue
    package = Pkg(path)
    for export in package.exports:
        body = package.n(export['name']).lower()
        if not re.fullmatch(r'[mf](magic|fighter|elf|darkelf|dwarf|orc|shaman)_anim', body):
            continue
        body = body.removesuffix('_anim')
        for index, name in enumerate(package.names):
            if run_output and re.fullmatch(r'run_(hand|1hs|2hs|dual|pole|bow)_' + body, name, re.I):
                duration, _ = sequence(package, export, index)
                run_lengths[name.lower()] = round(duration, 6)
                continue
            if not re.fullmatch(r'(castshort|castmid|castlong|castend|magicnotarget|magicthrow|magicshot)_' + body, name, re.I):
                continue
            duration, events = sequence(package, export, index)
            timing = {}
            for key, event in [('shot', 'AttackShot'), ('channel', 'Channeling')]:
                time = events.get('AnimNotify_' + event)
                if time is not None:
                    timing[key] = round(time * duration, 5)
            if timing:
                notifies[name.lower()] = timing
output.write_text(json.dumps(notifies, sort_keys=True, indent=2) + '\n')
if run_output:
    run_output.write_text(json.dumps(run_lengths, sort_keys=True, indent=2) + '\n')
