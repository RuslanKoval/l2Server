"""Build combat metadata from decoded SkillGrp.dat and the client skill.usk."""
from copy import copy
import json
from pathlib import Path
import re
import struct
import sys
import xml.etree.ElementTree as ET

from upk import Pkg

table_path, actions_path, skills_path, output_path = map(Path, sys.argv[1:5])

class Table:
    def __init__(self, data):
        self.data = data
        self.offset = 0

    def ints(self, count):
        numbers = struct.unpack_from(f'<{count}i', self.data, self.offset)
        self.offset += count * 4
        return numbers

    def text(self):
        length, = self.ints(1)
        value = self.data[self.offset:self.offset + length].decode('utf-16-le')
        self.offset += length
        return value.rstrip('\0')


def action_list(package, value):
    partial = copy(package)
    partial.b = value[2]
    # The array count is compact. Each value is a terminated tagged struct.
    offset = 1
    count = partial.b[0]
    if count >= 64:
        raise ValueError(f'Invalid number of actions: {count}')
    for _ in range(count):
        props = partial.props({'off': offset, 'size': len(partial.b) - offset, 'flags': 0})
        offset = props['_end']
        ref = props.get('Action', 0)
        if ref <= 0:
            continue
        action = package.props(package.exports[ref - 1])
        effect = package.fullname(action.get('EffectClass', 0)).split('.')[-1].lower()
        match = re.fullmatch(r'([a-z0-9]+)_(.+)_(ca|cs|pr|pt|fl|ta|ra)', effect)
        if not match:
            continue
        category, skill, phase = match.groups()
        step = {'skill': skill, 'phase': phase, 'category': category}
        if action.get('SpawnDelay'):
            step['delay'] = max(0, round(action['SpawnDelay'] * 1000))
        if action.get('bSpawnOnTarget'):
            step['target'] = True
        if 'AttachOn' in action:
            step['attach'] = action['AttachOn']
        if action.get('AttachBoneName'):
            step['bone'] = action['AttachBoneName']
        if action.get('bAbsolute'):
            step['absolute'] = True
        if action.get('bUseCharacterRotation'):
            step['rotate'] = True
        if action.get('bSizeScale'):
            step['sizeScale'] = True
        if action.get('offset'):
            step['offset'] = [round(axis, 4) for axis in action['offset']]
            if action.get('bRelativeToCylinder', True):
                step['relative'] = True
        yield step


pkg = Pkg(actions_path)
visuals = {}
for index, visual in enumerate(pkg.exports, 1):
    if pkg.clsname(visual) != 'SkillVisualEffect':
        continue
    props = pkg.props(visual)
    entry = {'prep': [], 'release': [], 'impact': []}
    for key in ('CastingActions', 'ChannelingActions', 'ShotActions', 'ExplosionActions'):
        if key not in props:
            continue
        for action in action_list(pkg, props[key]):
            if action['phase'] == 'fl':
                entry.setdefault('flight', action)
            elif key == 'ChannelingActions':
                entry.setdefault('channel', []).append(action)
            elif key == 'CastingActions':
                entry['prep'].append(action)
            elif action.get('target') or key == 'ExplosionActions':
                entry['impact'].append(action)
            else:
                entry['release'].append(action)
    if 'FlyingTime' in props:
        entry['flightMs'] = max(1, round(props['FlyingTime'] * 1000))
    visuals[pkg.fullname(index).lower()] = entry

# Client aliases can reference the same flight action and omit its duration.
flight_times = {
    (entry['flight']['category'], entry['flight']['skill']): entry['flightMs']
    for entry in visuals.values() if 'flight' in entry and 'flightMs' in entry
}
for entry in visuals.values():
    flight = entry.get('flight')
    if flight and 'flightMs' not in entry:
        flight_ms = flight_times.get((flight['category'], flight['skill']))
        if flight_ms is not None:
            entry['flightMs'] = flight_ms

# The patched heal replaces the caster effect and omits the target action.
# Keep the patch's caster effect and use Interlude's Greater Heal impact.
heal_visual = 'wellinton.bpheal'
heal_with_target = 'wellinton.bpheal.with_target'
if heal_visual in visuals and 'wh.1217' in visuals:
    visuals[heal_with_target] = {**visuals[heal_visual], 'impact': visuals['wh.1217']['impact']}

# Client visuals are named <group>.<skill id>. This client's SkillGrp.dat leaves many spells without a reference
# (Sleep, Dryad Root, Curse Poison, ...) or names a group that does not exist (sp.1069 for Sleep's su.1069):
# such a spell takes the one visual named after its own id, or after the id its reference names.
visuals_by_id = {}
for key in visuals:
    match = re.search(r'\.(\d+)$', key)
    if match:
        visuals_by_id.setdefault(int(match.group(1)), []).append(key)

def by_id(number):
    keys = visuals_by_id.get(number, [])
    return keys[0] if len(keys) == 1 else ''

table = Table(table_path.read_bytes())
count, = table.ints(1)
levels_by_skill = {}
for _ in range(count):
    skill, level, operate, _mp, _range, _style, hit, magic = table.ints(8)
    letter, visual, _icon = (table.text() for _ in range(3))
    table.ints(6)
    effect = visual.lower().removeprefix('skill.')
    if skill == 1177 and not effect:
        # This client patch omits Wind Strike's reference in SkillGrp.dat.
        effect = 'el.1177'
    if skill in (1217, 1401) and effect == heal_visual and heal_with_target in visuals:
        effect = heal_with_target
    if operate != 0 and not effect and not letter:
        continue
    if effect not in visuals:
        named = re.search(r'\.(\d+)$', effect)
        effect = by_id(int(named.group(1))) if named else by_id(skill)
    windup = struct.unpack('<f', struct.pack('<i', hit))[0]
    entry = [level, letter.upper(), effect if effect in visuals else '', round(max(0, windup) * 1000), magic]
    levels_by_skill.setdefault(str(skill), []).append(entry)
assert table.data[table.offset:] == b'\x0cSafePackage\x00'

compiled = {}
used_visuals = set()
for skill, rows in levels_by_skill.items():
    sequence = []
    for row in sorted(rows, key=lambda row: row[0]):
        if not sequence or sequence[-1][1:] != row[1:]:
            sequence.append(row)
        if row[2]:
            used_visuals.add(row[2])
    if any(row[1] or row[2] for row in sequence):
        compiled[skill] = sequence
names = {}
for path in sorted(skills_path.rglob('*.xml')):
    for node in ET.parse(path).iter('skill'):
        skill, name = node.get('id'), node.get('name')
        if name and skill in compiled:
            key = re.sub('[^a-z0-9]+', '_', name.lower()).strip('_')
            names.setdefault(key, int(skill))
output_path.write_text(json.dumps({
    'skills': compiled,
    'names': names,
    'visuals': {key: visuals[key] for key in sorted(used_visuals)},
}, separators=(',', ':')) + '\n')
print(len(compiled), 'skills,', len(used_visuals), 'client visual definitions')
