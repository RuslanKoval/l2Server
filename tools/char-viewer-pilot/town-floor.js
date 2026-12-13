// Locate the visible floor in an exported scene independently of server
// movement. Index triangles once so actor placement needs no per-frame raycast.
export function createTownFloor(meshes, anchor, scale, { maxBelow = 80, maxAbove = 80, preferHighest = false, referenceZ = null } = {}) {
  const grid = new Map();
  const cellSize = 4;
  for (const { geometry } of meshes) {
    const positions = geometry.attributes.position;
    const index = geometry.index;
    const count = index?.count ?? positions.count;
    for (let i = 0; i + 2 < count; i += 3) {
      const a = index?.getX(i) ?? i;
      const b = index?.getX(i + 1) ?? i + 1;
      const c = index?.getX(i + 2) ?? i + 2;
      const x = positions.getX(a), y = positions.getY(a), z = positions.getZ(a);
      const bx = positions.getX(b), by = positions.getY(b), bz = positions.getZ(b);
      const cx = positions.getX(c), cy = positions.getY(c), cz = positions.getZ(c);
      if (referenceZ !== null
        && (anchor[2] + Math.min(y, by, cy) / scale > referenceZ + maxAbove
          || anchor[2] + Math.max(y, by, cy) / scale < referenceZ - maxBelow)) continue;
      const ux = bx - x, uy = by - y, uz = bz - z;
      const vx = cx - x, vy = cy - y, vz = cz - z;
      const nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
      if (ny < 1e-6 || ny < 0.55 * Math.hypot(nx, ny, nz)) continue;
      const triangle = { x, y, z, ux, uy, uz, vx, vy, vz, area: -ny };
      const left = Math.floor(Math.min(x, bx, cx) / cellSize);
      const right = Math.floor(Math.max(x, bx, cx) / cellSize);
      const bottom = Math.floor(Math.min(z, bz, cz) / cellSize);
      const top = Math.floor(Math.max(z, bz, cz) / cellSize);
      for (let row = bottom; row <= top; row++) for (let col = left; col <= right; col++) {
        const key = `${col},${row}`;
        let cell = grid.get(key);
        if (!cell) grid.set(key, cell = []);
        cell.push(triangle);
      }
    }
  }

  return (worldX, worldY, serverZ) => {
    const x = (worldX - anchor[0]) * scale, z = (worldY - anchor[1]) * scale;
    const expected = serverZ === null ? Infinity : serverZ - 32;
    const cell = grid.get(`${Math.floor(x / cellSize)},${Math.floor(z / cellSize)}`);
    if (!cell) return null;
    let floor = null, distance = Infinity;
    for (const t of cell) {
      const dx = x - t.x, dz = z - t.z;
      const u = (dx * t.vz - dz * t.vx) / t.area;
      const v = (t.ux * dz - t.uz * dx) / t.area;
      if (u < -1e-5 || v < -1e-5 || u + v > 1 + 1e-5) continue;
      const height = anchor[2] + (t.y + u * t.uy + v * t.vy) / scale;
      const delta = preferHighest || serverZ === null ? -height : Math.abs(height - expected);
      if ((serverZ !== null && (height < serverZ - maxBelow || height > serverZ + maxAbove)) || delta >= distance) continue;
      floor = height;
      distance = delta;
    }
    return floor;
  };
}
