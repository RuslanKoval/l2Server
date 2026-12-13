import * as THREE from 'three';
import surface from './giran-plaza-surfaces.json';

// Walkable surfaces exported from the client's 22_22 map.
const { origin, vertices, triangles } = surface;
const CELL = 256;
const cells = new Map();
const cellKey = (x, y) => `${x},${y}`;
for (let i = 0; i < triangles.length; i += 3) {
  const [a, b, c] = triangles.slice(i, i + 3).map((index) => vertices.slice(index * 3, index * 3 + 3));
  const bx = b[0] - a[0], by = b[1] - a[1], cx = c[0] - a[0], cy = c[1] - a[1];
  const area = bx * cy - by * cx;
  if (Math.abs(area) < 1e-5) continue;
  const face = {
    a, bx, by, cx, cy, area, dz1: b[2] - a[2], dz2: c[2] - a[2],
    x0: Math.min(a[0], b[0], c[0]), x1: Math.max(a[0], b[0], c[0]),
    y0: Math.min(a[1], b[1], c[1]), y1: Math.max(a[1], b[1], c[1]),
  };
  for (let x = Math.floor(face.x0 / CELL); x <= Math.floor(face.x1 / CELL); x++) {
    for (let y = Math.floor(face.y0 / CELL); y <= Math.floor(face.y1 / CELL); y++) {
      const key = cellKey(x, y);
      if (!cells.has(key)) cells.set(key, []);
      cells.get(key).push(face);
    }
  }
}

export function giranPlazaFloor(x, y, serverZ) {
  x -= origin[0];
  y -= origin[1];
  const faces = cells.get(cellKey(Math.floor(x / CELL), Math.floor(y / CELL)));
  if (!faces) return null;
  let floor = -Infinity;
  for (const f of faces) {
    if (x < f.x0 || x > f.x1 || y < f.y0 || y > f.y1) continue;
    const dx = x - f.a[0], dy = y - f.a[1];
    const s = (dx * f.cy - dy * f.cx) / f.area;
    const t = (f.bx * dy - f.by * dx) / f.area;
    if (s < -1e-5 || t < -1e-5 || s + t > 1.00001) continue;
    const z = origin[2] + f.a[2] + s * f.dz1 + t * f.dz2;
    if (Math.abs(z - serverZ) <= 80) floor = Math.max(floor, z);
  }
  return Number.isFinite(floor) ? floor : null;
}

export function giranPlazaCollider(townOrigin, scale) {
  const positions = [];
  for (let i = 0; i < vertices.length; i += 3) {
    positions.push(
      (origin[0] + vertices[i] - townOrigin[0]) * scale,
      (origin[2] + vertices[i + 2] - townOrigin[2]) * scale,
      (origin[1] + vertices[i + 1] - townOrigin[1]) * scale,
    );
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geometry.setIndex(triangles);
  const mesh = new THREE.Mesh(geometry, new THREE.MeshBasicMaterial({ side: THREE.DoubleSide }));
  mesh.visible = false;
  return mesh;
}
