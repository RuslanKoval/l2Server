"""Bake the Interlude Rift's Light and ZoneInfo actors into an RGB light volume."""

import colorsys
import gzip
import json
import math
import struct
import sys
from pathlib import Path

import numpy as np

from upk import Pkg

STEP = 64
MAX_LIGHT = 2.0


def actor_color(hue, saturation):
    # In Unreal's light properties 255 is white and 0 is fully saturated.
    srgb = np.asarray(colorsys.hsv_to_rgb(hue / 255, 1 - saturation / 255, 1))
    return np.where(srgb <= .04045, srgb / 12.92, ((srgb + .055) / 1.055) ** 2.4)


def bake(package, box):
    low = np.asarray([box[0] - 64, box[1] - 64, -7200])
    high = np.asarray([box[2] + 64, box[3] + 64, -5960])
    size = (np.ceil((high - low) / STEP) + 1).astype(int)
    ambient = None
    lights = []
    for export in package.exports:
        kind = package.clsname(export)
        if kind not in ('Light', 'ZoneInfo'):
            continue
        props = package.props(export)
        if 'teleport_dungeon' not in props.get('Group', '') or 'Location' not in props:
            continue
        if kind == 'ZoneInfo' and 'AmbientVector' in props:
            color = props['AmbientVector']
            if ambient is not None and ambient != color:
                raise ValueError('Rift zones no longer share one ambient color')
            ambient = color
        elif kind == 'Light' and props.get('LightType', 1) != 0:
            lights.append(props)
    if ambient is None or not lights:
        raise ValueError('Rift lights or ambient missing from the client map')

    volume = np.empty((*size[::-1], 3), dtype=np.float32)
    volume[:] = ambient
    for light in lights:
        position = np.asarray(light['Location'])
        # Map the old engine's light radius and brightness to the view's linear exposure.
        radius = light.get('LightRadius', 64) * 25
        brightness = light.get('LightBrightness', 64) / 255 * .83
        if radius <= 0 or brightness <= 0:
            continue
        first = np.clip(np.floor((position - radius - low) / STEP).astype(int), 0, size)
        last = np.clip(np.ceil((position + radius - low) / STEP).astype(int) + 1, 0, size)
        if np.any(last <= first):
            continue
        windows = tuple(slice(a, b) for a, b in zip(first, last))
        dz, dy, dx = [(index * STEP + start - p) for index, start, p in
                      zip(np.ogrid[windows[::-1]], low[::-1], position[::-1])]
        distance = np.sqrt(dx * dx + dy * dy + dz * dz)
        falloff = np.maximum(0, 1 - distance / radius) ** 2
        if light.get('bDirectional'):
            pitch, yaw, _ = np.asarray(light.get('Rotation', (0, 0, 0))) * (math.tau / 65536)
            cosine = (dx * math.cos(pitch) * math.cos(yaw) + dy * math.cos(pitch) * math.sin(yaw)
                      + dz * math.sin(pitch)) / np.maximum(distance, 1)
            edge = math.cos(light.get('LightCone', 128) / 256 * math.pi)
            beam = np.clip((cosine - edge) / max(.08, (1 - edge) * .7), 0, 1)
            falloff *= beam * beam * (3 - 2 * beam)
        rgb = actor_color(light.get('LightHue', 0), light.get('LightSaturation', 255))
        volume[windows[::-1]] += (brightness * falloff)[..., None] * rgb

    rgba = np.full((*size[::-1], 4), 255, dtype=np.uint8)
    rgba[..., :3] = np.rint(np.clip(volume / MAX_LIGHT, 0, 1) * 255).astype(np.uint8)
    header = json.dumps(dict(origin=low.tolist(), size=size.tolist(), step=STEP,
                             ambient=ambient, maxLight=MAX_LIGHT), separators=(',', ':')).encode()
    print(f'{len(lights)} enabled lights, {size.tolist()} samples')
    return gzip.compress(struct.pack('<I', len(header)) + header + rgba.tobytes(), mtime=0)


if __name__ == '__main__':
    map_path, town_index, out_path = map(Path, sys.argv[1:])
    rift = next(entry for entry in json.loads(town_index.read_text()) if entry['n'] == 'rift')
    out_path.write_bytes(bake(Pkg(map_path), rift['box']))
