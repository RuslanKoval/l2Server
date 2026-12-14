import { packRiftRoom } from './rift-batches.js';
import * as THREE from 'three';
import { createTownFloor } from './town-floor.js';

// FarmInstance uses this server height for the Rift halls. In parts of each
// hall the visible tiles and grates are separate from the collision BSP.
const HALL_REFERENCE_Z = -6752;

// The compiled BSP retains the actual wall openings and floor heights even
// when the camera fades a wall or its geometry's draw range changes.
export function createRiftScene(meshes, rooms, origin, scale, limitRendering = false) {
  const material = new THREE.MeshBasicMaterial({ side: THREE.DoubleSide });
  const surfaces = meshes.filter((mesh) => mesh.userData.riftBsp).map((mesh) => {
    const geometry = new THREE.BufferGeometry()
      .setAttribute('position', mesh.geometry.attributes.position)
      .setIndex(mesh.geometry.index);
    geometry.computeBoundingBox();
    return new THREE.Mesh(geometry, material);
  });
  const ray = new THREE.Raycaster();
  const eye = new THREE.Vector3(), end = new THREE.Vector3();
  const sampleFloor = createTownFloor(surfaces, origin, scale, { maxBelow: 112, maxAbove: 48 });
  const sampleHallFloor = createTownFloor(meshes.filter((mesh) => mesh.visible !== false && !mesh.userData.riftEffect),
    origin, scale, { maxBelow: 112, maxAbove: 16, preferHighest: true, referenceZ: HALL_REFERENCE_Z });
  const floorCache = new WeakMap();
  const roomAt = (x, y) => rooms.find(([left, bottom, right, top]) => x >= left && x < right && y >= bottom && y < top);

  const renderMeshes = limitRendering ? meshes.filter((mesh) => mesh.visible) : [];
  const renderGroup = renderMeshes[0]?.parent;
  for (const mesh of renderMeshes) {
    if (!mesh.geometry.boundingBox) mesh.geometry.computeBoundingBox();
  }
  // Keep source indices before the camera installs dynamic visibility masks.
  const sources = renderMeshes.map(mesh => ({ mesh, index: mesh.geometry.index.array }));
  let nearby = surfaces, room, frame = -1, visibleRoomMeshes = null;
  const flame = meshes.find((mesh) => mesh.userData.riftEffect === 'de_fire_0000')?.material.map;

  function meshesNearRoom(list, bounds, padding) {
    const [x0, y0, x1, y1] = bounds;
    const left = (x0 - origin[0]) * scale - padding, right = (x1 - origin[0]) * scale + padding;
    const bottom = (y0 - origin[1]) * scale - padding, top = (y1 - origin[1]) * scale + padding;
    return list.filter(({ geometry: { boundingBox: box } }) =>
      box.max.x >= left && box.min.x <= right && box.max.z >= bottom && box.min.z <= top);
  }

  function update(x, y, now) {
    const next = roomAt(x, y);
    if (next !== room) {
      room = next;
      nearby = room ? meshesNearRoom(surfaces, room, 0) : surfaces;
      if (renderGroup) {
        // Keep just one packed room resident. Floor and movement queries
        // continue to use the complete original geometry.
        for (const mesh of visibleRoomMeshes ?? renderMeshes) {
          renderGroup.remove(mesh);
          if (visibleRoomMeshes) mesh.geometry.dispose();
        }
        const pad = 2.5;
        const nextDrawList = room ? packRiftRoom(sources, [
          (room[0] - origin[0]) * scale - pad, (room[1] - origin[1]) * scale - pad,
          (room[2] - origin[0]) * scale + pad, (room[3] - origin[1]) * scale + pad,
        ]) : null;
        for (const mesh of nextDrawList ?? renderMeshes) renderGroup.add(mesh);
        visibleRoomMeshes = nextDrawList;
      }
    }
    const nextFrame = Math.floor(now / 40) % 16;
    if (flame && nextFrame !== frame) {
      frame = nextFrame;
      flame.offset.x = (frame * 64 + 0.5) / 1024;
    }
  }

  function floorFor(position) {
    const { x, y, z } = position;
    const previous = floorCache.get(position);
    if (previous && previous.x === x && previous.y === y && previous.z === z) return previous.floor;
    const room = roomAt(x, y);
    const hit = (room ? sampleHallFloor(x, y, HALL_REFERENCE_Z) : null) ?? sampleFloor(x, y, z);
    // Reuse a confirmed floor only across small gaps in the same room.
    const confirmed = hit === null ? previous?.confirmed : { x, y, z, room, floor: hit };
    const nearbyFloor = confirmed && room && confirmed.room === room
      && Math.abs(confirmed.z - z) <= 48 && Math.hypot(confirmed.x - x, confirmed.y - y) <= 64;
    const floor = hit ?? (nearbyFloor ? confirmed.floor : null);
    floorCache.set(position, { x, y, z, floor, confirmed: floor === null ? null : confirmed });
    return floor;
  }

  function canMove(from, x, y, floorZ) {
    const startRoom = roomAt(from.x, from.y);
    if (!startRoom || roomAt(x, y) !== startRoom) return false;
    const clearance = 32;
    eye.set((from.x - origin[0]) * scale, (from.z + clearance - origin[2]) * scale, (from.y - origin[1]) * scale);
    end.set((x - origin[0]) * scale, (floorZ + clearance - origin[2]) * scale, (y - origin[1]) * scale).sub(eye);
    ray.far = end.length();
    if (ray.far < 0.05) return true;
    ray.set(eye, end.normalize());
    return !ray.intersectObjects(nearby, false).some((hit) => Math.abs(hit.face.normal.y) < 0.55);
  }

  function dispose() {
    if (visibleRoomMeshes) {
      for (const mesh of visibleRoomMeshes) {
        renderGroup.remove(mesh);
        mesh.geometry.dispose();
      }
      // The town owns these meshes and disposes them when the map unloads.
      for (const mesh of renderMeshes) {
        if (mesh.parent !== renderGroup) renderGroup.add(mesh);
      }
    }
    for (const surface of surfaces) surface.geometry.dispose();
    material.dispose();
  }

  return { update, floorFor, canMove, dispose, visibleRoomMeshes: () => visibleRoomMeshes };
}
