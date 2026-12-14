import * as THREE from 'three';

// Rift vertices are already in map space. A GLB mesh can span several rooms,
// so decide on whole triangles, never the mesh centre or a single vertex.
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
      for (let i = 0; i < index.length; i += 3) {
        const a = index[i], b = index[i + 1], c = index[i + 2];
        const ax = position.getX(a), bx = position.getX(b), cx = position.getX(c);
        if (Math.max(ax, bx, cx) < left - extra || Math.min(ax, bx, cx) > right + extra) continue;
        const az = position.getZ(a), bz = position.getZ(b), cz = position.getZ(c);
        if (Math.max(az, bz, cz) < bottom - extra || Math.min(az, bz, cz) > top + extra) continue;
        vertex(a); vertex(b); vertex(c);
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
