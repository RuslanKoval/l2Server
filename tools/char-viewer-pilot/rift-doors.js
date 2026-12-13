import * as THREE from 'three';

// The old BSP export kept the solid brush faces in front of the recessed doors.
// Clip those cap faces to the size of each existing door, keeping its surrounds.
export function openRiftDoorways(doors, cap) {
  const doorPoints = doors.geometry.attributes.position;
  if (doorPoints.count % 4 !== 0) return;
  const apertures = [];
  for (let i = 0; i < doorPoints.count; i += 4) {
    const points = Array.from({ length: 4 }, (_, j) => [
      doorPoints.getX(i + j), doorPoints.getY(i + j), doorPoints.getZ(i + j),
    ]);
    const min = [0, 1, 2].map((axis) => Math.min(...points.map((point) => point[axis])));
    const max = [0, 1, 2].map((axis) => Math.max(...points.map((point) => point[axis])));
    const depth = max[0] - min[0] < 0.05 ? 0 : max[2] - min[2] < 0.05 ? 2 : null;
    if (depth !== null) apertures.push({ depth, across: 2 - depth, min, max });
  }
  if (!apertures.length) return;

  const { geometry } = cap;
  const { position, normal, uv } = geometry.attributes;
  const baked = { position: [], normal: [], uv: [] };
  let changed = false;
  for (let i = 0; i < geometry.index.count; i += 3) {
    const triangle = [];
    for (let j = 0; j < 3; j++) {
      const k = geometry.index.array[i + j];
      triangle.push([
        position.getX(k), position.getY(k), position.getZ(k),
        normal.getX(k), normal.getY(k), normal.getZ(k), uv.getX(k), uv.getY(k),
      ]);
    }
    let polygons = [triangle];
    for (const { depth, across, min, max } of apertures) {
      const plane = triangle[0][depth];
      const inset = (min[depth] - plane) * Math.sign(min[depth]);
      if (inset <= 0.01 || inset >= 3.2 || triangle.some((vertex) => Math.abs(vertex[depth] - plane) > 0.06)) continue;
      if (triangle.every((vertex) => vertex[across] <= min[across]) || triangle.every((vertex) => vertex[across] >= max[across])) continue;
      if (triangle.every((vertex) => vertex[1] <= min[1]) || triangle.every((vertex) => vertex[1] >= max[1])) continue;
      polygons = polygons.flatMap((polygon) => outsideOpening(polygon, across, min, max));
      changed = true;
    }
    for (const polygon of polygons) {
      for (let j = 1; j + 1 < polygon.length; j++) {
        for (const vertex of [polygon[0], polygon[j], polygon[j + 1]]) {
          baked.position.push(...vertex.slice(0, 3));
          baked.normal.push(...vertex.slice(3, 6));
          baked.uv.push(...vertex.slice(6));
        }
      }
    }
  }
  if (!changed) return;
  const replacement = new THREE.BufferGeometry();
  replacement.setAttribute('position', new THREE.Float32BufferAttribute(baked.position, 3));
  replacement.setAttribute('normal', new THREE.Float32BufferAttribute(baked.normal, 3));
  replacement.setAttribute('uv', new THREE.Float32BufferAttribute(baked.uv, 2));
  geometry.dispose();
  cap.geometry = replacement;
}

function outsideOpening(polygon, across, min, max) {
  const outside = [];
  let inner = polygon;
  for (const [axis, limit, sign] of [[across, min[across], 1], [across, max[across], -1], [1, min[1], 1], [1, max[1], -1]]) {
    const [insideEdge, outsideEdge] = splitPolygon(inner, axis, limit, sign);
    if (outsideEdge.length >= 3) outside.push(outsideEdge);
    inner = insideEdge;
    if (inner.length < 3) break;
  }
  return outside;
}

function splitPolygon(vertices, axis, limit, sign) {
  const inside = [], outside = [];
  for (let i = 0; i < vertices.length; i++) {
    const a = vertices[i], b = vertices[(i + 1) % vertices.length];
    const da = sign * (a[axis] - limit), db = sign * (b[axis] - limit);
    (da >= 0 ? inside : outside).push(a);
    if (da * db < 0) {
      const t = da / (da - db);
      const vertex = a.map((value, j) => THREE.MathUtils.lerp(value, b[j], t));
      inside.push(vertex);
      outside.push(vertex);
    } else if (da === 0) {
      outside.push(a);
    }
  }
  return [inside, outside];
}
