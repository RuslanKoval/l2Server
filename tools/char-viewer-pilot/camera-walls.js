import * as THREE from 'three';

const HOLD_MS = 150;
const SAMPLES = [[0, 0.5], [0, 0.85], [0, 0.22], [-0.20, 0.58], [0.20, 0.58]];

function root(face) {
  while (face.parent) {
    if (face.parent.parent) face.parent = face.parent.parent;
    face = face.parent;
  }
  return face;
}

function addEdge(edges, a, b, face) {
  const key = a < b ? `${a}|${b}` : `${b}|${a}`;
  const previous = edges.get(key);
  if (!previous) {
    edges.set(key, [face]);
    return;
  }
  for (const other of previous) {
    if (Math.abs(face.normal.dot(other.normal)) > 0.985) {
      const first = root(face);
      const second = root(other);
      if (first !== second) second.parent = first;
    }
  }
  previous.push(face);
}

function findWalls(batches, includeOverhead) {
  const edges = new Map();
  const a = new THREE.Vector3(), ab = new THREE.Vector3(), ac = new THREE.Vector3();
  for (const batch of batches) {
    const positions = batch.mesh.geometry.attributes.position;
    // Shared positions join a wall across UV seams and adjoining material batches.
    const keys = Array.from({ length: positions.count }, (_, i) =>
      [positions.getX(i), positions.getY(i), positions.getZ(i)]
        .map((axis) => Math.round(axis * 100)).join(','));
    const index = batch.index.array;
    for (let i = 0; i < index.length; i += 3) {
      const [ia, ib, ic] = [index[i], index[i + 1], index[i + 2]];
      a.fromBufferAttribute(positions, ia);
      ab.fromBufferAttribute(positions, ib).sub(a);
      ac.fromBufferAttribute(positions, ic).sub(a);
      const normal = ab.cross(ac).normalize();
      if (normal.lengthSq() === 0 || (!includeOverhead && Math.abs(normal.y) > 0.55)) continue;
      const face = { normal: normal.clone(), parent: null };
      batch.faces[i / 3] = face;
      addEdge(edges, keys[ia], keys[ib], face);
      addEdge(edges, keys[ib], keys[ic], face);
      addEdge(edges, keys[ic], keys[ia], face);
    }
  }
  for (const batch of batches) {
    for (let i = 0; i < batch.faces.length; i++) {
      const face = batch.faces[i];
      if (!face) continue;
      const wall = root(face);
      wall.batches ??= new Set();
      wall.batches.add(batch);
      batch.faces[i] = wall;
    }
  }
}

function redrawBatch({ mesh, index, solid, faces }, hidden) {
  let count = 0;
  for (let face = 0; face < faces.length; face++) {
    if (hidden.has(faces[face])) continue;
    const offset = face * 3;
    solid.array[count++] = index.array[offset];
    solid.array[count++] = index.array[offset + 1];
    solid.array[count++] = index.array[offset + 2];
  }
  solid.needsUpdate = true;
  mesh.geometry.setDrawRange(0, count);
}

function indexTriangles({ collider, index, faces }) {
  const position = collider.geometry.attributes.position;
  const triangles = [];
  const vertex = new THREE.Vector3();
  for (let face = 0; face < faces.length; face++) {
    if (!faces[face]) continue;
    const bounds = new THREE.Box3();
    for (let i = 0; i < 3; i++) bounds.expandByPoint(vertex.fromBufferAttribute(position, index.array[face * 3 + i]));
    triangles.push({ face, bounds, center: bounds.getCenter(new THREE.Vector3()) });
  }
  function branch(items) {
    const bounds = new THREE.Box3();
    for (const triangle of items) bounds.union(triangle.bounds);
    if (items.length <= 12) return { bounds, faces: items.map((triangle) => triangle.face) };
    const size = bounds.getSize(new THREE.Vector3());
    const axis = size.x >= size.z && size.x >= size.y ? 'x' : size.z >= size.y ? 'z' : 'y';
    items.sort((a, b) => a.center[axis] - b.center[axis]);
    const middle = items.length >> 1;
    return { bounds, left: branch(items.slice(0, middle)), right: branch(items.slice(middle)) };
  }
  return branch(triangles);
}

export function createWallFader(meshes, { includeOverhead = false, indoor = false, minInterval = 0, indexRays = false } = {}) {
  // Indoor walls must be detected from either side as the camera crosses them.
  const twoSided = indoor ? new THREE.MeshBasicMaterial({ side: THREE.DoubleSide }) : null;
  const batches = meshes.map((mesh) => {
    const { geometry } = mesh;
    if (!geometry.index) geometry.setIndex(Array.from({ length: geometry.attributes.position.count }, (_, i) => i));
    const colliderGeometry = new THREE.BufferGeometry()
      .setAttribute('position', geometry.attributes.position)
      .setIndex(geometry.index);
    colliderGeometry.computeBoundingBox();
    const batch = { mesh, index: geometry.index, faces: new Array(geometry.index.count / 3), bounds: new THREE.Box3() };
    batch.collider = new THREE.Mesh(colliderGeometry, twoSided ?? mesh.material);
    batch.collider.userData.faces = batch.faces;
    return batch;
  });
  findWalls(batches, includeOverhead);

  const colliders = batches.filter((batch) => batch.faces.some(Boolean));
  for (const batch of colliders) {
    batch.solid = batch.index.clone().setUsage(THREE.DynamicDrawUsage);
    batch.mesh.geometry.setIndex(batch.solid);
    if (indexRays) {
      batch.tree = indexTriangles(batch);
      batch.inverse = new THREE.Matrix4();
    }
  }
  const ray = new THREE.Raycaster();
  const hits = [];
  const candidates = [];
  const aim = new THREE.Vector3(), across = new THREE.Vector3();
  const lens = new THREE.Frustum(), lensProjection = new THREE.Matrix4();
  const localLens = new THREE.Frustum(), localProjection = new THREE.Matrix4();
  const corners = [new THREE.Vector3(), new THREE.Vector3(), new THREE.Vector3()];
  const localRay = new THREE.Ray(), hitPoint = new THREE.Vector3();
  const treeStack = [];
  const lastEye = new THREE.Vector3(), lastSubject = new THREE.Vector3();
  const lastBlocked = new Map();
  let hidden = new Set(), holding = false, checkedAt = -Infinity, lastHeight = 0, lastAspect = 0;

  function collectForeground(result, camera, subject, height) {
    // Crop the foreground check to the projected character, with room for
    // shoulders and movement. Surfaces elsewhere in the view stay visible.
    aim.copy(subject);
    aim.y += height * 0.55;
    const near = camera.near;
    aim.applyMatrix4(camera.matrixWorldInverse);
    const depth = -aim.z;
    const far = Math.min(camera.far, depth - 0.12);
    if (far <= near) return;
    aim.applyMatrix4(camera.projectionMatrix);
    lensProjection.copy(camera.projectionMatrix);
    const projection = lensProjection.elements;
    const halfWidth = height * 0.32 * projection[0] / depth;
    const halfHeight = height * 0.56 * projection[5] / depth;
    projection[0] /= halfWidth;
    projection[5] /= halfHeight;
    projection[8] = (projection[8] + aim.x) / halfWidth;
    projection[9] = (projection[9] + aim.y) / halfHeight;
    projection[10] = -(far + near) / (far - near);
    projection[14] = -2 * far * near / (far - near);
    lens.setFromProjectionMatrix(lensProjection.multiply(camera.matrixWorldInverse));

    for (const { collider, faces, index, bounds, tree } of colliders) {
      const { geometry, matrixWorld } = collider;
      if (!lens.intersectsBox(bounds)) continue;
      const position = geometry.attributes.position;
      const checkFace = (i) => {
        const wall = faces[i];
        if (!wall || result.has(wall)) return;
        for (let j = 0; j < 3; j++) corners[j].fromBufferAttribute(position, index.array[i * 3 + j]).applyMatrix4(matrixWorld);
        if (Math.abs(wall.normal.y) > 0.55 && corners.some((point) => point.y <= subject.y + 0.22)) return;
        if (!lens.planes.some((plane) => corners.every((point) => plane.distanceToPoint(point) < 0))) result.add(wall);
      };
      if (!tree) {
        for (let i = 0; i < faces.length; i++) checkFace(i);
        continue;
      }
      localLens.setFromProjectionMatrix(localProjection.multiplyMatrices(lensProjection, matrixWorld));
      treeStack.push(tree);
      while (treeStack.length) {
        const node = treeStack.pop();
        if (!localLens.intersectsBox(node.bounds)) continue;
        if (node.faces) {
          for (const face of node.faces) checkFace(face);
        } else {
          treeStack.push(node.left, node.right);
        }
      }
    }
  }

  function check(eye, subject, height, camera) {
    const result = new Set();
    for (const { mesh, collider, bounds, inverse } of colliders) {
      mesh.updateWorldMatrix(true, false);
      collider.matrixWorld.copy(mesh.matrixWorld);
      bounds.copy(collider.geometry.boundingBox).applyMatrix4(collider.matrixWorld);
      if (inverse) inverse.copy(collider.matrixWorld).invert();
    }
    across.set(eye.z - subject.z, 0, subject.x - eye.x).normalize();
    for (const [side, y] of SAMPLES) {
      aim.copy(subject).addScaledVector(across, side * height);
      aim.y += height * y;
      aim.sub(eye);
      const distance = aim.length();
      if (distance <= 0.3) continue;
      ray.set(eye, aim.multiplyScalar(1 / distance));
      ray.near = camera?.near ?? 0.02;
      ray.far = distance - 0.06;
      candidates.length = 0;
      hits.length = 0;
      for (const batch of colliders) {
        if (!ray.ray.intersectsBox(batch.bounds)) continue;
        if (!batch.tree) {
          candidates.push(batch.collider);
          continue;
        }
        const { collider, tree, inverse, faces, index } = batch;
        const position = collider.geometry.attributes.position;
        localRay.copy(ray.ray).applyMatrix4(inverse);
        treeStack.push(tree);
        while (treeStack.length) {
          const node = treeStack.pop();
          if (!localRay.intersectsBox(node.bounds)) continue;
          if (!node.faces) {
            treeStack.push(node.left, node.right);
            continue;
          }
          for (const face of node.faces) {
            const wall = faces[face];
            if (result.has(wall)) continue;
            for (let i = 0; i < 3; i++) corners[i].fromBufferAttribute(position, index.array[face * 3 + i]);
            if (!localRay.intersectTriangle(corners[0], corners[1], corners[2], false, hitPoint)) continue;
            hitPoint.applyMatrix4(collider.matrixWorld);
            const hitDistance = hitPoint.distanceTo(eye);
            if (hitDistance < ray.near || hitDistance > ray.far) continue;
            if (Math.abs(wall.normal.y) > 0.55 && hitPoint.y <= subject.y + 0.22) continue;
            result.add(wall);
          }
        }
      }
      ray.intersectObjects(candidates, false, hits);
      for (const hit of hits) {
        const wall = hit.object.userData.faces[hit.faceIndex];
        if (!wall) continue;
        // A higher walkway or roof can cover the body, but preserve the floor under it.
        if (Math.abs(wall.normal.y) > 0.55 && hit.point.y <= subject.y + 0.22) continue;
        result.add(wall);
      }
    }
    if (camera?.isPerspectiveCamera) collectForeground(result, camera, subject, height);
    return result;
  }

  function update(eye, subject, height, now, camera) {
    if (!colliders.length) return;
    let blocked;
    if (!subject) {
      blocked = new Set();
      lastBlocked.clear();
      holding = false;
      checkedAt = -Infinity;
    } else if (now - checkedAt >= minInterval && ((holding && now - checkedAt >= 80) || lastEye.distanceToSquared(eye) > 0.0025
      || lastSubject.distanceToSquared(subject) > 0.0025 || height !== lastHeight || camera?.aspect !== lastAspect)) {
      blocked = check(eye, subject, height, camera);
      // Keep adjoining walls clear as the view crosses corners and seams.
      for (const wall of blocked) lastBlocked.set(wall, now);
      holding = false;
      for (const [wall, last] of lastBlocked) {
        if (now - last <= HOLD_MS) {
          if (!blocked.has(wall)) {
            blocked.add(wall);
            holding = true;
          }
        } else lastBlocked.delete(wall);
      }
      checkedAt = now;
      lastEye.copy(eye);
      lastSubject.copy(subject);
      lastHeight = height;
      lastAspect = camera?.aspect;
    } else return;

    const changed = new Set();
    for (const wall of blocked) {
      if (!hidden.has(wall)) for (const batch of wall.batches) changed.add(batch);
    }
    for (const wall of hidden) {
      if (!blocked.has(wall)) for (const batch of wall.batches) changed.add(batch);
    }
    hidden = blocked;
    for (const batch of changed) redrawBatch(batch, hidden);
  }

  function dispose() {
    hidden.clear();
    lastBlocked.clear();
    twoSided?.dispose();
    for (const { mesh, index, collider } of batches) {
      mesh.geometry.setIndex(index);
      mesh.geometry.setDrawRange(0, Infinity);
      collider.geometry.dispose();
    }
  }

  return { update, dispose };
}

export function createLocalWallFader(meshes, options) {
  // Baked level batches all share the map group's coordinates. Index the
  // triangles near the orbit, so distant rooms do not enter the camera checks.
  const map = meshes[0]?.parent;
  const boxes = meshes.map(({ geometry }) => {
    // keep a box set by the loader: a cell that shares a larger vertex buffer knows its own bounds
    if (!geometry.boundingBox) geometry.computeBoundingBox();
    return geometry.boundingBox;
  });
  const center = new THREE.Vector3(), local = new THREE.Vector3();
  let active, scope = null, radius = 0;
  return {
    update(eye, subject, height, now, camera) {
      const nextScope = options.scope?.() ?? null;
      if (scope !== nextScope) {
        active?.dispose();
        active = nextScope ? createWallFader(nextScope, options) : null;
        scope = nextScope;
      }
      if (subject && map && !scope) {
        map.worldToLocal(local.copy(subject));
        const distance = Math.hypot(eye.x - subject.x, eye.z - subject.z);
        const drift = Math.max(Math.abs(local.x - center.x), Math.abs(local.z - center.z));
        if (!active || distance + drift + 3 > radius || radius - distance > 28) {
          center.copy(local);
          radius = Math.max(24, Math.ceil((distance + 10) / 8) * 8);
          active?.dispose();
          active = createWallFader(meshes.filter((_, i) => {
            const box = boxes[i];
            return box.max.x >= center.x - radius && box.min.x <= center.x + radius
              && box.max.z >= center.z - radius && box.min.z <= center.z + radius;
          }), options);
        }
      }
      active?.update(eye, subject, height, now, camera);
    },
    dispose() { active?.dispose(); },
  };
}
