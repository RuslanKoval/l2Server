"""Read the compiled BSP in the Interlude Rift map (not its editor brushes)."""

import struct

import numpy as np

from upk import R


def level_surfaces(package, box, z_limits):
    model = max(
        (e for e in package.exports if package.clsname(e) == 'Model'),
        key=lambda e: e['size'],
    )
    # Interlude UModel starts with FBox and FSphere (41 bytes).
    reader = R(package.b, package.props(model)['_end'] + 41)

    def vectors():
        count = reader.ci()
        result = np.frombuffer(reader.b, '<f4', count * 3, reader.p).reshape(-1, 3)
        reader.p += count * 12
        return result

    vectors_by_id, points = vectors(), vectors()
    nodes = []
    for _ in range(reader.ci()):
        plane = struct.unpack_from('<4f', reader.b, reader.p)
        reader.p += 25  # Plane, zone mask and node flags.
        first_vert, surface = reader.ci(), reader.ci()
        for _ in range(5):
            reader.ci()  # Child nodes and bounds.
        reader.p += 34  # Render bounds and the two zone indices.
        vertex_count = reader.u8()
        reader.p += 20  # Collision bounds and leaves.
        nodes.append((first_vert, surface, vertex_count, plane))

    surfaces = []
    for _ in range(reader.ci()):
        material, flags = reader.ci(), reader.u32()
        base, _normal, axis_u, axis_v = [reader.ci() for _ in range(4)]
        reader.ci()  # Lightmap.
        reader.ci()  # Source brush.
        reader.p += 24
        surfaces.append((material, flags, base, _normal, axis_u, axis_v))

    vertex_points = []
    for _ in range(reader.ci()):
        vertex_points.append(reader.ci())
        reader.ci()  # Adjacent vertex.
    vertex_points = np.array(vertex_points)
    x0, y0, x1, y1 = box

    for first, surface, count, plane in nodes:
        if count < 3:
            continue
        material, flags, base, _normal, axis_u, axis_v = surfaces[surface]
        name = package.fullname(material)
        if not name.lower().startswith('ssq_dungeon_t.') or flags & 1:
            continue
        vertices = points[vertex_points[first:first + count]].astype(np.float64)
        x, y, z = vertices.mean(0)
        if not (x0 <= x <= x1 and y0 <= y <= y1 and z_limits[0] <= z <= z_limits[1]):
            continue
        if np.max(np.abs(vertices @ plane[:3] - plane[3])) > 2:
            raise ValueError('BSP polygon does not match its plane')
        direction = np.array(plane[:3])
        # Some ground slabs expose their underside in the compiled model.
        # In the overhead view the same original material covers that surface from above.
        if name.split('.')[-1].lower().startswith('ssq_ground') and abs(z + 6784) <= 8 and direction[2] < -0.9:
            direction *= -1
        uv = (vertices - points[base]) @ vectors_by_id[[axis_u, axis_v]].T
        yield name.split('.')[-1], vertices, direction, uv, bool(flags & 2), bool(flags & 0x100)
