import * as THREE from 'three';

// Long passage floors can extend across several halls. Cut the boundary
// faces in map space while interpolating both texture and lighting inputs.
function clipEdge(polygon, axis, limit, sign) {
  const out = [];
  let a = polygon.at(-1);
  for (const b of polygon) {
    const da = (a[axis] - limit) * sign, db = (b[axis] - limit) * sign;
    if (da * db < 0) {
      const t = da / (da - db);
      out.push(a.map((value, i) => value + t * (b[i] - value)));
    }
    if (db >= 0) out.push(b);
    a = b;
  }
  return out;
}

// Rift vertices are already in map space. A GLB mesh can span several rooms,
// so a mesh-level bounding box alone cannot separate neighbouring halls.
export function packRiftRoom(sources, [left, bottom, right, top]) {
  const groups = new Map();
  for (const { mesh, index } of sources) {
    const { geometry, material, userData } = mesh;
    const { min, max } = geometry.boundingBox;
    // Door leaves sit in recesses outside the walkable rectangle.
    const extra = userData.riftDoor ? 2.5 : 0;
    if (max.x < left - extra || min.x > right + extra || max.z < bottom - extra || min.z > top + extra) continue;
    // Only batch identical material instances. Keep BSP pick targets separate
    // and preserve the original sorting of translucent flame/glow layers.
    const key = material.transparent ? mesh : material;
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push({ geometry, index, material, userData, extra });
  }

  const result = [];
  for (const parts of groups.values()) {
    const positions = [], normals = [], uvs = [], indices = [];
    for (const { geometry, index, extra } of parts) {
      const { position, normal, uv } = geometry.attributes;
      const remap = new Int32Array(position.count).fill(-1);
      function vertex(i) {
        if (remap[i] < 0) {
          remap[i] = positions.length / 3;
          positions.push(position.getX(i), position.getY(i), position.getZ(i));
          normals.push(normal.getX(i), normal.getY(i), normal.getZ(i));
          uvs.push(uv.getX(i), uv.getY(i));
        }
        indices.push(remap[i]);
      }
      const read = i => [position.getX(i), position.getY(i), position.getZ(i),
        normal.getX(i), normal.getY(i), normal.getZ(i), uv.getX(i), uv.getY(i)];
      const texture = parts[0].material.map?.name;
      const wallTrim = /SSQ_wall02$/i.test(texture);
      const roof = /SSQ_ground01$/i.test(texture) && parts[0].userData.riftBsp;
      for (let i = 0; i < index.length; i += 3) {
        const a = index[i], b = index[i + 1], c = index[i + 2];
        const ax = position.getX(a), bx = position.getX(b), cx = position.getX(c);
        if (Math.max(ax, bx, cx) < left - extra || Math.min(ax, bx, cx) > right + extra) continue;
        const az = position.getZ(a), bz = position.getZ(b), cz = position.getZ(c);
        if (Math.max(az, bz, cz) < bottom - extra || Math.min(az, bz, cz) > top + extra) continue;
        // The top of the BSP ceiling is visible only from outside the room.
        // Retain the inward-facing underside and the actual walkable floor.
        if (roof && Math.min(position.getY(a), position.getY(b), position.getY(c)) > 20 &&
            (bz - az) * (cx - ax) > (bx - ax) * (cz - az)) continue;
        // Two repeated trim shapes in this export have no backing when
        // viewed from outside: the upper wedges and the thin hanging tips.
        if (wallTrim) {
          const spanX = Math.max(ax, bx, cx) - Math.min(ax, bx, cx);
          const spanZ = Math.max(az, bz, cz) - Math.min(az, bz, cz);
          const low = Math.min(position.getY(a), position.getY(b), position.getY(c));
          const high = Math.max(position.getY(a), position.getY(b), position.getY(c));
          if (low > 5 && (Math.abs(high - low - 1.94) < .02 || Math.abs(high - low - 1.16) < .02) &&
              Math.abs(Math.max(spanX, spanZ) - .43) < .02 && Math.abs(Math.min(spanX, spanZ) - .21) < .025) continue;
          if (low > 10 && Math.min(spanX, spanZ) < .01 &&
              Math.abs(spanX + spanZ - 2.56) < .01 && Math.abs(high - low - 5.12) < .01) continue;
        }
        if (Math.min(ax, bx, cx) >= left - extra && Math.max(ax, bx, cx) <= right + extra &&
            Math.min(az, bz, cz) >= bottom - extra && Math.max(az, bz, cz) <= top + extra) {
          vertex(a); vertex(b); vertex(c);
          continue;
        }
        let poly = [read(a), read(b), read(c)];
        poly = clipEdge(poly, 0, left - extra, 1);
        poly = clipEdge(poly, 0, right + extra, -1);
        poly = clipEdge(poly, 2, bottom - extra, 1);
        poly = clipEdge(poly, 2, top + extra, -1);
        if (poly.length < 3) continue;
        const base = positions.length / 3;
        for (const [x, y, z, nx, ny, nz, u, v] of poly) {
          positions.push(x, y, z);
          normals.push(nx, ny, nz);
          uvs.push(u, v);
        }
        for (let j = 2; j < poly.length; j++) indices.push(base, base + j - 1, base + j);
      }
    }
    if (!indices.length) continue;
    const geometry = new THREE.BufferGeometry();
    geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
    geometry.setAttribute('normal', new THREE.Float32BufferAttribute(normals, 3));
    geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
    geometry.setIndex(indices);
    geometry.computeBoundingBox();
    const mesh = new THREE.Mesh(geometry, parts[0].material);
    mesh.userData = { ...parts[0].userData };
    result.push(mesh);
  }
  return result;
}
